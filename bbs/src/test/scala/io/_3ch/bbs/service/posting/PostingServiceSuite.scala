package io._3ch.bbs.service.posting

import io._3ch.bbs.domain.posting.{StoredIndex, ArchiveIndexFile, PostRateObservation, ThreadSnapshot}
import io._3ch.bbs.service.posting.ports.{
  EdgeRuleStore, PhoebeRuleStore, ArchiveIndexStore, CapStore, Clock, Hasher, PostRateLog, PostingAccount, PostingAccounts,
  PostingUserSource, Random, RuleStore, SettingsStore, ThreadStore, UserAgentTableStore
}
import io._3ch.bbs.domain.posting.{
  BrokenLogKind, FailureClock, FailureSite, ModerationDenial, PostingError, PostingStage, PostingUser, ThreadOwner, ThreadPosting,
  ThreadWriteResult, UserAgentRule, UserAgentTable
}
import io._3ch.bbs.domain.posting.moderation.{
  PhoebeCapRules, ModerationRuleFile, ModerationRuleSet, ModerationRuleSource, PostRateFinding, PostRateIdentity, PostRateLevel,
  PostRateRejection, ThreadCreationRejection, ThreadCreationRateLimit
}
import io._3ch.bbs.handler.PostingText
import io._3ch.bbs.domain.account.{EdgeDecision, EdgeMode, EdgeRules, EdgeSignal}
import io._3ch.bbs.external.web.TextEncoder
import io._3ch.common.domain.{BbsSettings, BoardId}
import io._3ch.common.domain.account.{AccountRole, Roles}
import io._3ch.common.domain.posting.{CapHandle, PhoebeAdmission, SageInput}
import io._3ch.common.domain.posting.command.{ChangeRule, CommandRejection, ThreadSettingChange, ThreadSettingKey, ThreadSettingValue}
import munit.FunSuite

import scala.collection.immutable.ListMap
import scala.collection.mutable
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.typedarray.Uint8Array

/** メモリ上のポートで、段の順序・拒否後に後段を呼ばないこと・copy で埋まる内容を確かめる */
class PostingServiceSuite extends FunSuite {
  private val Now = 1700000000000d
  private val ExistingDat = "名前<><>日付<> 本文 <>既存スレ\n"

  /** 呼ばれた順に記録するメモリ上のポート */
  private final class Fake(
      boardSettings: String = "BBS_TITLE=看板\n",
      threadDat: String = ExistingDat,
      threadSettings: String = "",
      owner: Option[ThreadOwner] = None,
      rules: Map[ModerationRuleFile, String] = Map.empty,
      caps: Map[String, String] = Map.empty,
      user: Option[PostingUser] = None,
      authSource: Option[PostingAccounts] = None,
      roll: Double = 0.5,
      write: ThreadPosting => Future[ThreadWriteResult] =
        posting => Future.successful(ThreadWriteResult.Written(if (posting.create) 1 else 2)),
      indexWritten: Boolean = true,
      record: PostRateObservation => Unit = _ => (),
      agents: UserAgentTableStore = UserAgentTableStore.empty,
      edge: EdgeRuleStore = EdgeRuleStore.empty,
      phoebe: String = ""
  ) {
    val calls: mutable.Buffer[String] = mutable.Buffer.empty
    val postings: mutable.Buffer[(String, String, ThreadPosting)] = mutable.Buffer.empty
    val writes: mutable.Buffer[(String, String)] = mutable.Buffer.empty
    val sha256Inputs: mutable.Buffer[String] = mutable.Buffer.empty
    val observations: mutable.Buffer[PostRateObservation] = mutable.Buffer.empty
    private def called[A](name: String)(value: => A): Future[A] = { calls += name; Future(value) }

    val ports: PostingPorts = PostingPorts(
      threads = new ThreadStore {
        def datBeforeCreation(board: BoardId, key: String): Future[String] = called(s"threads.datBeforeCreation ${board.value}/$key")("")
        def readForReply(board: BoardId, key: String): Future[ThreadSnapshot] =
          called(s"threads.readForReply ${board.value}/$key")(ThreadSnapshot(
            threadDat,
            BbsSettings.parse(threadSettings, "<>"),
            () => { calls += "owner"; owner }
          ))
        def addRes(board: BoardId, key: String, datLine: String, logLine: String, posting: ThreadPosting): Future[ThreadWriteResult] = {
          calls += s"threads.addRes ${board.value}/$key"
          postings += ((datLine, logLine, posting))
          write(posting)
        }
      },
      settings = new SettingsStore {
        def boardSettings(board: BoardId): Future[BbsSettings] =
          called(s"settings ${board.value}")(BbsSettings.create(Fake.this.boardSettings, board))
      },
      rules = new RuleStore {
        def load(file: ModerationRuleFile): Future[ModerationRuleSource] = called(s"rules ${file.path}") {
          rules.get(file).fold(ModerationRuleSource.Missing)(text =>
            ModerationRuleSource.Loaded(ModerationRuleSet.parse(text).toOption.get)
          )
        }
      },
      caps = new CapStore {
        def find(key: String): Future[Option[CapHandle]] = called(s"caps $key")(caps.get(key).flatMap(CapHandle.fromStored))
      },
      archive = new ArchiveIndexStore {
        def read(file: ArchiveIndexFile): Future[Option[StoredIndex]] = called(s"archive.read $file")(None)
        def write(file: ArchiveIndexFile, value: String, etag: Option[String]): Future[Boolean] = {
          writes += (file.toString -> value)
          called(s"archive.write $file")(indexWritten)
        }
        def readHeadline(): Future[Option[StoredIndex]] = called("archive.readHeadline")(None)
        def writeHeadline(value: String, etag: Option[String]): Future[Unit] = {
          writes += ("headline" -> value)
          called("archive.writeHeadline")(())
        }
      },
      users = new PostingUserSource {
        def current(): Future[Option[PostingUser]] = called("users")(user)
      },
      accounts = authSource,
      agents = agents,
      edge = edge,
      phoebe = () => Future.successful(PhoebeCapRules.parse(phoebe).toOption.get),
      hasher = new Hasher {
        def sha1Base64(value: String): Future[String] = Future.successful(s"s1($value)")
        def sha256Hex(value: String): Future[String] = { sha256Inputs += value; Future.successful(s"s2($value)") }
      },
      clock = new Clock {
        def nowMillis(): Double = Now
        def datDate(unixtime: Double): String = s"date($unixtime)"
      },
      random = new Random {
        def next(): Double = { calls += "random"; roll }
      },
      rateLog = new PostRateLog {
        def record(observation: PostRateObservation): Unit = {
          observations += observation
          Fake.this.record(observation)
        }
      }
    )

    def post(fields: (String, String)*)(headers: PostingRequest => PostingRequest = identity): Future[PostingOutcome] = {
      val values =
        ListMap("FROM" -> "", "mail" -> "", "MESSAGE" -> "本文", "subject" -> "題名", "bbs" -> "sample", "key" -> "", "time" -> "1") ++ fields
      val text = (values.toSeq :+ ("submit" -> "書き込む")).map((k, v) => s"$k=${js.URIUtils.encodeURIComponent(v)}").mkString("&")
      val request = PostingRequest(
        method = "POST",
        contentType = "application/x-www-form-urlencoded",
        referer = "https://www.3ch.io/",
        userAgent = "Mozilla/5.0 (Test)",
        secChUa = "",
        secChUaFullVersionList = None,
        accept = "",
        acceptLanguage = "",
        acceptEncoding = "",
        deviceInformation = "",
        clientIp = "",
        connectingIp = Some("192.0.2.1"),
        forwardedFor = "",
        forwarded = "",
        via = "",
        cookie = "",
        asn = Some("2516"),
        country = Some("JP"),
        region = Some("Tokyo"),
        city = Some("Chiyoda"),
        body = () => { calls += "body"; Future.successful(new TextEncoder().encode(text)) }
      )
      new PostingService(ports, "salt").post(headers(request))
    }
  }

  private def reply(fields: (String, String)*): Seq[(String, String)] = Seq("subject" -> "", "key" -> "1699990000") ++ fields

  private def rejected(outcome: PostingOutcome): PostingOutcome.Rejected = outcome match {
    case r: PostingOutcome.Rejected => r
    case other                      => fail(s"拒否されなかった: $other")
  }

  private val salt = "s2(salt)"
  private val pon = s"PON=s1(s2(192.0.2.1$salt)); Max-Age=63072000; path=/; Secure; HttpOnly"

  private final class AuthSource(
      user: Option[PostingUser] = None,
      failRecord: Boolean = false,
      device: String = "p012345678901234567",
      refreshed: Option[String] = None,
      lv: Int = 1,
      staff: Boolean = false,
      roles: Set[AccountRole] = Set.empty,
      createdAt: Double = 0
  ) extends PostingAccounts {
    var records = 0
    var recordFailures = 0
    val received: mutable.Buffer[(io._3ch.common.domain.posting.MailCommands, Option[String])] = mutable.Buffer.empty
    def authenticate(commands: io._3ch.common.domain.posting.MailCommands, capKey: Option[String], request: PostingRequest, now: Double) = {
      received += (commands -> capKey)
      Future.successful(Right(PostingAccount(
        user,
        if (user.isEmpty) 0 else lv,
        device,
        sessionCookie = Some("auth=present"),
        roles = Roles(if (staff) roles + AccountRole.Delete else roles),
        createdAt = createdAt
      )))
    }
    def posted(
        context: io._3ch.bbs.domain.posting.PostingContext,
        request: PostingRequest,
        account: PostingAccount
    ): Future[Option[String]] = {
      records += 1
      if (failRecord) Future.failed(new IllegalStateException("unavailable")) else Future.successful(refreshed)
    }
    def recordFailed(error: Throwable): Unit = { recordFailures += 1 }
  }

  test("認証未設定の既存利用者ポートは UID ログの互換性を保つ") {
    val fake = Fake(user = Some(PostingUser("account-a", "user_a")))
    fake.post()().map { _ =>
      assert(fake.postings.head._2.contains("UID: IP:"))
      assert(!fake.postings.head._2.contains("UID:user_a"))
    }
  }

  test("認証設定済みの Web 投稿は匿名なら書き込む前に拒否する") {
    val source = new AuthSource()
    val fake = Fake(authSource = Some(source))
    fake.post()().map { outcome =>
      assertEquals(rejected(outcome).error, PostingError.Authentication(io._3ch.bbs.domain.account.AuthenticationFailure.LoginRequired))
      assertEquals(fake.postings.size, 0)
      assertEquals(source.records, 0)
    }
  }

  test("専ブラ匿名投稿は !auth が無ければ認証設定後も書き込める") {
    val source = new AuthSource()
    val fake = Fake(authSource = Some(source))
    fake.post()(r => r.copy(userAgent = "Monazilla/1.00 Test")).map(outcome => assert(outcome.isInstanceOf[PostingOutcome.Posted]))
  }

  test("専ブラの !auth は匿名なら認証を求める") {
    val fake = Fake(authSource = Some(new AuthSource()))
    fake.post("mail" -> "sage!auth")(r => r.copy(userAgent = "Monazilla/1.00 Test")).map { outcome =>
      assertEquals(rejected(outcome).error, PostingError.Authentication(io._3ch.bbs.domain.account.AuthenticationFailure.LoginRequired))
      assertEquals(outcome.context.form.mail, "sage")
    }
  }

  test("認証設定済みのキャップは空白を含むパスワードを従来どおり読み、メール欄からその部分だけを除く") {
    val source = new AuthSource(Some(PostingUser("account-a", "user_a")))
    val fake = Fake(caps = Map("pass word" -> "管理人"), authSource = Some(source))
    fake.post(reply("mail" -> "!#abcdefghij234567abcd sage#!pass word")*)().map { outcome =>
      assertEquals(outcome.context.cap, Some(CapHandle("管理人", strong = false)))
      assertEquals(source.received.map(_._2).toList, List(Option("pass word")))
      assertEquals(source.received.head._1.token, Some("abcdefghij234567abcd"))
      assertEquals(outcome.context.form.mail, " sage")
      assertEquals(fake.postings.head._3.sage.map(_.mailSage), Some(true))
    }
  }

  test("認証済み投稿は UID と端末を記録し PON と認証 Cookie を併記する") {
    val source = new AuthSource(Some(PostingUser("account-a", "user_a")))
    val fake = Fake(authSource = Some(source))
    fake.post()().map { outcome =>
      assert(fake.postings.head._2.contains("UID:user_a"))
      assert(fake.postings.head._2.contains("Device:p012345678901234567"))
      assertEquals(source.records, 1)
      assertEquals(outcome.headers.count(_._1 == "Set-Cookie"), 2)
    }
  }

  test("投稿後に発行し直した Cookie は認証時の Cookie と差し替え、Set-Cookie を重ねない") {
    val source = new AuthSource(Some(PostingUser("account-a", "user_a")), refreshed = Some("auth=refreshed"))
    val fake = Fake(authSource = Some(source))
    fake.post()().map(outcome => assertEquals(outcome.headers.filter(_._1 == "Set-Cookie").map(_._2), Seq(pon, "auth=refreshed")))
  }

  test("端末ハッシュの無い認証投稿と匿名投稿は従来の端末情報を記録する") {
    val source = new AuthSource(device = "")
    val fake = Fake(authSource = Some(source))
    fake.post()(r => r.copy(userAgent = "Monazilla/1.00 Test", deviceInformation = "legacy-device")).map { _ =>
      assert(fake.postings.head._2.contains("Device:legacy-device"), fake.postings.head._2)
    }
  }

  test("dat 保存後のアカウント記録失敗でも成功応答と索引更新を続ける") {
    val source = new AuthSource(Some(PostingUser("account-a", "user_a")), failRecord = true)
    val fake = Fake(authSource = Some(source))
    fake.post()().map { outcome =>
      assert(outcome.isInstanceOf[PostingOutcome.Posted])
      assertEquals(source.recordFailures, 1)
      assert(fake.writes.exists(_._1 == "headline"))
    }
  }

  test("吸い込み投稿はアカウントの期限と成功件数を更新しない") {
    val source = new AuthSource(Some(PostingUser("account-a", "user_a")))
    val fake = Fake(authSource = Some(source), write = _ => Future.successful(ThreadWriteResult.Swallowed(2)))
    fake.post()().map { outcome =>
      assert(outcome.isInstanceOf[PostingOutcome.Swallowed])
      assertEquals(source.records, 0)
    }
  }

  test("スレ立ては段の順にポートを呼び、確定したレス番号と Set-Cookie を返す") {
    val fake = Fake()
    fake.post()().map { outcome =>
      assertEquals(
        fake.calls.toList,
        List(
          "body",
          "settings sample",
          "threads.datBeforeCreation sample/1700000000",
          "users",
          "rules deny.cgi",
          "rules ngwords.cgi",
          "random",
          "threads.addRes sample/1700000000",
          "archive.read ThreadIndex(sample,1700000000)",
          "archive.read BandList(sample)",
          "archive.write BandList(sample)",
          "archive.write ThreadIndex(sample,1700000000)",
          "archive.readHeadline",
          "archive.writeHeadline"
        )
      )
      outcome match {
        case PostingOutcome.Posted(context, headers) =>
          assertEquals(headers, Seq("Set-Cookie" -> pon))
          assertEquals(context.number, 1)
          assertEquals(context.title, "題名")
          assertEquals(context.time, "1700000000000")
          assertEquals(context.unixtime, "1700000000")
          assertEquals(context.form.key, "1700000000")
          assertEquals(context.sage, false)
          assertEquals(context.settings.value.toList, List("BBS_TITLE" -> "看板", "BBS_SHIKIBETSU" -> "off"))
          val shikibetsu = "JP.s1.s1 s1-s2(Mozilla/5.0 ("
          assertEquals(context.shikibetsu, shikibetsu)
          assertEquals(context.form.name, s"名無しさん＠３ちゃんねる </b>($shikibetsu)<b> </b>(主)<b>")
          assertEquals(context.identity.host, "192.0.2.1")
          assertEquals(context.identity.salt, salt)
        case other => fail(s"書けなかった: $other")
      }
    }
  }

  test("スレ立ての addRes には dat・log と、初期スレ設定・スレ立て規制・スレ主を渡す") {
    val fake = Fake()
    fake.post()().map { _ =>
      val (dat, log, posting) = fake.postings.head
      assert(dat.startsWith("名無しさん＠３ちゃんねる </b>(JP."), dat)
      assert(dat.endsWith("<>date(1700000000)<> 本文 <>題名"), dat)
      assert(log.startsWith("1<>UID: IP:192.0.2.1 AS2516-JP,Tokyo,Chiyoda"), log)
      assertEquals(posting.create, true)
      assertEquals(posting.title, Some("題名"))
      assertEquals(posting.maxThreads, Some(700d))
      assertEquals(posting.initialSettings, Some("BBS_TITLE=看板<>BBS_SHIKIBETSU=off<>"))
      assertEquals(posting.creationLimit.map(_.request.identity.ip), Some(s"s2(192.0.2.1:$salt)"))
      assertEquals(posting.creationLimit.map(_.request.identity.networkGroup), Some(s"s2(AS:2516:JP:Tokyo:$salt)"))
      assertEquals(posting.owner.map(_.ip), Some(s"s2(192.0.2.1:$salt)"))
      assertEquals(fake.writes.map(_._1).toList, List("BandList(sample)", "ThreadIndex(sample,1700000000)", "headline"))
      assert(fake.writes.last._2.startsWith("1700000000\nsample<>看板<>1700000000<>1700000000<>本文\n"), fake.writes.last._2)
    }
  }

  test("返信はスレ設定を板設定に重ね、スレ主の照合をしてから書き、過去ログ目次は触らない") {
    val owner = ThreadOwner("other", "", "")
    val fake = Fake(threadSettings = "BBS_TITLE=スレ<>X=1<>", owner = Some(owner))
    fake.post(reply()*)().map { outcome =>
      assertEquals(
        fake.calls.toList,
        List(
          "body",
          "settings sample",
          "threads.readForReply sample/1699990000",
          "users",
          "rules deny.cgi",
          "rules ngwords.cgi",
          "owner",
          "random",
          "threads.addRes sample/1699990000",
          "archive.readHeadline",
          "archive.writeHeadline"
        )
      )
      val context = outcome.context
      assertEquals(context.number, 2)
      assertEquals(context.title, "既存スレ")
      assertEquals(context.settings.value.toList, List("BBS_TITLE" -> "スレ", "X" -> "1", "BBS_SHIKIBETSU" -> "off"))
      val posting = fake.postings.head._3
      assertEquals((posting.create, posting.initialSettings, posting.owner, posting.creationLimit), (false, None, None, None))
    }
  }

  test("返信のスレ主には (主) を付ける") {
    val fake = Fake(owner = Some(ThreadOwner(s"s2(192.0.2.1:$salt)", "", "")))
    fake.post(reply()*)().map(outcome => assert(outcome.context.form.name.endsWith(" </b>(主)<b>"), outcome.context.form.name))
  }

  test("スレ立て (>>1) の投稿者にも (主) を付ける") {
    val fake = Fake()
    fake.post()().map(outcome => assert(outcome.context.form.name.endsWith(" </b>(主)<b>"), outcome.context.form.name))
  }

  test("sage の判定に使う値を Thread DO に渡し、返ってきた sage で headline を書くか決める") {
    val board = "BBS_LIVE=checked\nBBS_FORCE_SAGE=600\n"
    def written(sage: Boolean) = (_: ThreadPosting) => Future.successful(ThreadWriteResult.Written(2, sage = sage))
    val sage = Fake(boardSettings = board, threadSettings = "BBS_LIVE=<>BBS_FORCE_SAGE=60<>", roll = 0.25, write = written(true))
    val age = Fake(write = written(false))
    for {
      sageOutcome <- sage.post(reply("mail" -> "sage")*)()
      ageOutcome <- age.post(reply()*)()
    } yield {
      assertEquals(sage.postings.head._3.sage, Some(SageInput(true, "1700000000", 0.25, Some("600"), Some("checked"))), "板の値だけを渡す")
      assertEquals(sageOutcome.context.sage, true)
      assert(!sage.calls.exists(_.startsWith("archive")))
      assertEquals(age.postings.head._3.sage, Some(SageInput(false, "1700000000", 0.5, None, None)))
      assertEquals(ageOutcome.context.sage, false)
      assert(age.calls.contains("archive.writeHeadline"))
    }
  }

  test("ヘッダの検査で拒否すれば本文を読まず、ホストは検査前の値、Set-Cookie は付けない") {
    val fake = Fake()
    fake.post()(_.copy(method = "GET", forwardedFor = "203.0.113.1")).map { outcome =>
      val r = rejected(outcome)
      assertEquals(r.error, PostingError.MethodNotPost)
      assertEquals(r.headers, Nil)
      assertEquals(r.context.identity.host, "192.0.2.1")
      assertEquals(fake.calls.toList, Nil)
    }
  }

  test("閉鎖中の板はスレを読まず、識別子・規制・書き込みの段に進まない") {
    val fake = Fake(boardSettings = "BBS_HEISA=checked\n")
    fake.post(reply()*)().map { outcome =>
      assertEquals(rejected(outcome).error, PostingError.Closed)
      assertEquals(outcome.headers, Nil)
      assertEquals(fake.calls.toList, List("body", "settings sample"))
    }
  }

  test("スレの検査はスレ設定を重ねる前の拒否を優先し、満杯は閉鎖より先") {
    val full = Fake(threadDat = ExistingDat * 999, threadSettings = "BBS_HEISA=checked<>")
    val broken = Fake(threadDat = "\n")
    for {
      fullOutcome <- full.post(reply()*)()
      brokenOutcome <- broken.post(reply()*)()
    } yield {
      assertEquals(rejected(fullOutcome).error, PostingError.ThreadFull)
      assertEquals(rejected(brokenOutcome).error, PostingError.BrokenLog(BrokenLogKind.Empty))
      assert(!full.calls.contains("owner"))
      assert(!full.calls.contains("users"))
    }
  }

  test("規制で拒否すれば書き込まず、mark 済みのフォームと Set-Cookie を返す") {
    val fake = Fake(rules = Map(ModerationRuleFile.NgWords -> "<><>本文<>deny\n"))
    fake.post()().map { outcome =>
      val r = rejected(outcome)
      assertEquals(r.error, PostingError.Moderated(ModerationDenial.NgWord))
      assertEquals(r.headers, Seq("Set-Cookie" -> pon))
      assert(!fake.calls.exists(_.startsWith("threads.addRes")))
    }
  }

  test("キャップは照合した表示名を名前にし、識別子を ★ にしてスレ主もスレ立て規制も付けない") {
    val fake = Fake(caps = Map("pass" -> "管理人"))
    fake.post("FROM" -> "名前", "mail" -> "#!pass")().map { outcome =>
      assertEquals(fake.calls.head, "body")
      assertEquals(fake.calls(1), "caps pass")
      assertEquals(outcome.context.cap, Some(CapHandle("管理人", strong = false)))
      assertEquals(outcome.context.form.name, "名前＠管理人 ★ </b>(★)<b>")
      val posting = fake.postings.head._3
      assertEquals((posting.owner, posting.creationLimit), (None, None))
    }
  }

  test("スレ立て規制の拒否は ThreadCreation にし、過去ログ目次を書かない") {
    val fake = Fake(write =
      _ => Future.successful(ThreadWriteResult.CreationLimited(ThreadCreationRejection.Narrow(ThreadCreationRateLimit.Reason.Ip)))
    )
    fake.post()().map { outcome =>
      assertEquals(rejected(outcome).error, PostingError.ThreadCreation(ThreadCreationRejection.Narrow(ThreadCreationRateLimit.Reason.Ip)))
      assert(!fake.calls.exists(_.startsWith("archive")))
    }
  }

  test("書き込みの失敗は内部エラーにし、受付時刻と書き込み前のレス番号、空白を入れた本文を残す") {
    val fake = Fake(write = _ => Future.failed(js.JavaScriptException(new js.Error("down"))))
    fake.post("MESSAGE" -> "a\nb")().map { outcome =>
      val r = rejected(outcome)
      assertEquals(
        r.error,
        PostingError.Internal(
          PostingStage.ThreadWrite,
          FailureSite(FailureClock.Unixtime, "1700000000000", "sample", "1700000000", "1"),
          "Error: down"
        )
      )
      assertEquals(r.context.form.message, "a <br> b")
    }
  }

  test("過去ログ目次の競合は時刻を undefined にして拒否する（KB-39）") {
    val fake = Fake(indexWritten = false)
    fake.post()().map { outcome =>
      assertEquals(
        rejected(outcome).error,
        PostingError.ArchiveConflict("kakologList", FailureSite(FailureClock.Unixtime, "undefined", "sample", "1700000000", "1"))
      )
      assert(!fake.calls.contains("archive.readHeadline"))
    }
  }

  test("!id は解決した利用者を名前欄に出す") {
    val fake = Fake(user = Some(PostingUser("account", "alice")))
    fake.post("FROM" -> "名前!id")().map { outcome =>
      assert(outcome.context.form.name.startsWith("名前 </b>(@alice)<b> </b>("), outcome.context.form.name)
      assertEquals(fake.postings.head._3.owner.map(_.account), Some(s"s2(account:$salt)"))
    }
  }

  test("巨大な指数の文字数上限は Infinity として読み、スレ立てと返信を受け付ける") {
    val settings = "BBS_SUBJECT_COUNT=1e2147483648\nBBS_NAME_COUNT=1e2147483648\nBBS_MESSAGE_COUNT=1e2147483648\n"
    for {
      created <- Fake(boardSettings = settings).post("subject" -> "題" * 100, "FROM" -> "名" * 100)()
      replied <- Fake(boardSettings = settings).post(reply("FROM" -> "名" * 100, "MESSAGE" -> "文" * 5000)*)()
    } yield {
      assert(created.isInstanceOf[PostingOutcome.Posted], created.toString)
      assert(replied.isInstanceOf[PostingOutcome.Posted], replied.toString)
    }
  }

  test("BBS_ID_RESET の負のゼロと負数のアンダーフローは同じ識別子の日付窓になる") {
    def seed(reset: String): Future[Seq[String]] = {
      val fake = Fake(boardSettings = s"BBS_ID_RESET=$reset\n")
      fake.post()().map(_ => fake.sha256Inputs.filter(_.startsWith("Mozilla/5.0 (Test)sample-")).toSeq)
    }
    for {
      negativeZero <- seed("-0")
      underflow <- seed("-1e-2147483649")
      positive <- seed("86400")
    } yield {
      assertEquals(negativeZero, Seq("Mozilla/5.0 (Test)sample-Infinitys2(salt)"))
      assertEquals(negativeZero, underflow)
      assertNotEquals(negativeZero, positive)
    }
  }

  test("連投規制の材料は識別子の後に作り、IP と識別子をハッシュにして addRes に渡す") {
    val fake = Fake(boardSettings = "BBS_TITLE=看板\nBBS_SAMBA24=30\ntimecount=5\n")
    fake.post(reply()*)().map { outcome =>
      val check = fake.postings.head._3.rateLimit.getOrElse(fail("rateLimit が無い"))
      assertEquals(check.level, PostRateLevel.Enforce(Some(1)))
      assertEquals(check.identity, PostRateIdentity(s"s2(192.0.2.1:$salt)", s"s2(${outcome.context.shikibetsu}:$salt)", ""))
      assertEquals((check.board.timecount, check.board.timeclose, check.board.samba24, check.board.fr), (5, 10, 30, 1))
      assertEquals((check.thread.count, check.thread.resetSeconds), (40, 3600d))
      assert(outcome.isInstanceOf[PostingOutcome.Posted], outcome.toString)
    }
  }

  test("認証済の投稿者は aid を照合値にする") {
    val fake = Fake(user = Some(PostingUser("account", "alice")))
    fake.post()().map(_ => assertEquals(fake.postings.head._3.rateLimit.map(_.identity.aid), Some(s"s2(account:$salt)")))
  }

  test("板単位の件数と秒数は板設定だけ、スレ単位はスレ設定を優先して読む") {
    val fake = Fake(
      boardSettings = "BBS_SAMBA24=20\nBBS_FR_SECOND=4\nBBS_THREAD_RENTOU=3\n",
      threadSettings = "BBS_SAMBA24=0<>BBS_FR_SECOND=0<>timecount=1<>BBS_THREAD_RENTOU=7<>"
    )
    fake.post(reply()*)().map { _ =>
      val check = fake.postings.head._3.rateLimit.get
      assertEquals((check.board.samba24, check.board.fr, check.board.timecount, check.thread.count), (20, 4, 18, 7))
    }
  }

  test("不正な設定は拒否せず既定値で判定する") {
    val fake = Fake(boardSettings = "BBS_SAMBA24=abc\ntimecount=-3\nBBS_FR_LEVEL=yes\nBBS_RENTOU_KEYS=id\n")
    fake.post()().map { outcome =>
      assert(outcome.isInstanceOf[PostingOutcome.Posted], outcome.toString)
      val check = fake.postings.head._3.rateLimit.get
      assertEquals((check.level, check.board.samba24, check.board.timecount), (PostRateLevel.Enforce(Some(1)), 10, 18))
    }
  }

  test("BBS_FR_LEVEL が 0 か空なら規制したまま、板には広域連投規制を判定しない印を付けて渡す（fr は保持のため板設定のまま）") {
    val cases = Seq(
      "BBS_FR_LEVEL=0\n" -> (PostRateLevel.Enforce(None), (4, false)),
      "BBS_FR_LEVEL=\n" -> (PostRateLevel.Enforce(None), (4, false)),
      "" -> (PostRateLevel.Enforce(Some(1)), (4, true)),
      "BBS_FR_LEVEL=30\n" -> (PostRateLevel.Enforce(Some(30)), (4, true))
    )
    Future.traverse(cases) { case (text, _) =>
      val fake = Fake(boardSettings = text + "BBS_FR_SECOND=4\n")
      fake.post(reply()*)().map { _ =>
        val check = fake.postings.head._3.rateLimit.get
        (check.level, (check.boardSettings.fr, check.boardSettings.checksFr))
      }
    }.map(results => assertEquals(results, cases.map(_._2)))
  }

  test("識別子が checked 以外の板では shiki を照合値にしない（県・市・AS 単位で別人が一致するため）") {
    Future.traverse(Seq("checked", "raw", "ken", "city", "as", "hidden")) { mode =>
      val fake = Fake(boardSettings = s"BBS_ID_SHIKIBETSU=$mode\n")
      fake.post(reply()*)().map(_ => mode -> fake.postings.head._3.rateLimit.map(_.identity.shiki.nonEmpty))
    }.map(results =>
      assertEquals(
        results,
        Seq(
          "checked" -> Some(true),
          "raw" -> Some(false),
          "ken" -> Some(false),
          "city" -> Some(false),
          "as" -> Some(false),
          "hidden" -> Some(false)
        )
      )
    )
  }

  test("キャップを判定するときは識別子（★）を照合値にしない") {
    val fake = Fake(boardSettings = "BBS_RENTOU_PASS=admin\n", caps = Map("pass" -> "管理人"))
    fake.post("mail" -> "#!pass")().map { outcome =>
      assertEquals(outcome.context.shikibetsu, "★")
      assertEquals(fake.postings.head._3.rateLimit.map(_.identity), Some(PostRateIdentity(s"s2(192.0.2.1:$salt)", "", "")))
    }
  }

  test("off・BBS_LIVE・キャップは連投規制を判定しない") {
    val cases = Seq(
      Fake(boardSettings = "BBS_FR_LEVEL=off\n") -> Seq.empty[(String, String)],
      Fake(boardSettings = "BBS_LIVE=checked\n") -> Seq.empty[(String, String)],
      Fake(boardSettings = "BBS_LIVE=1\n") -> Seq.empty[(String, String)],
      Fake(caps = Map("pass" -> "管理人")) -> Seq("mail" -> "#!pass"),
      Fake(boardSettings = "BBS_RENTOU_PASS=login\n", user = Some(PostingUser("account", "alice"))) -> Seq.empty[(String, String)]
    )
    Future.traverse(cases) { case (fake, fields) => fake.post(fields*)().map(_ => fake.postings.head._3.rateLimit) }
      .map(results => assertEquals(results, Seq.fill(cases.size)(None)))
  }

  private val member = Some(PostingUser("account-a", "user_a"))
  private val levelRequired = PostingError.AuthenticationLevel(3)

  test("staff の名無し投稿は deny.cgi・ngwords.cgi・連投規制・スレ立て規制を既定で免除される") {
    val rules = Map(ModerationRuleFile.Access -> "<><><>deny\n", ModerationRuleFile.NgWords -> "<><>本文<>deny\n")
    val staff = Fake(rules = rules, authSource = Some(new AuthSource(member, roles = Set(AccountRole.Regulate))))
    val capRole = Fake(rules = rules, authSource = Some(new AuthSource(member, roles = Set(AccountRole.Cap))))
    for {
      _ <- staff.post()()
      refused <- capRole.post()()
    } yield {
      val posting = staff.postings.head._3
      assertEquals((posting.creationLimit, posting.rateLimit), (None, None))
      assertEquals(rejected(refused).error, PostingError.Moderated(ModerationDenial.Host), "cap 権限は名無しでは免除しない")
    }
  }

  test("cap 権限者はキャップを付けた投稿だけ免除され、上の段階の行と設定には従う") {
    val capRole = Some(new AuthSource(member, roles = Set(AccountRole.Cap)))
    val named = Fake(caps = Map("pass" -> "管理人"), authSource = capRole)
    val plain = Fake(authSource = capRole)
    val strict = Fake(
      boardSettings = "BBS_THREAD_PASS=staff\nBBS_RENTOU_PASS=staff\n",
      caps = Map("pass" -> "管理人"),
      authSource = capRole,
      rules = Map(ModerationRuleFile.Access -> "<><><>mark<>staff\n")
    )
    for {
      _ <- named.post("mail" -> "#!pass")()
      _ <- plain.post()()
      strictOutcome <- strict.post("mail" -> "#!pass")()
    } yield {
      assertEquals((named.postings.head._3.creationLimit, named.postings.head._3.rateLimit), (None, None))
      assert(plain.postings.head._3.creationLimit.isDefined && plain.postings.head._3.rateLimit.isDefined)
      assert(strict.postings.head._3.creationLimit.isDefined && strict.postings.head._3.rateLimit.isDefined)
      assert(strictOutcome.context.form.name.startsWith("</b>[´・ω・｀]<b> "), strictOutcome.context.form.name)
    }
  }

  test("BBS_THREAD_PASS で免除される投稿者はスレ立て規制を判定せず、設定の誤りでも拒否しない") {
    val cases = Seq(
      Fake(boardSettings = "BBS_THREAD_PASS=login\n", authSource = Some(new AuthSource(member))) -> None,
      Fake(boardSettings = "BBS_THREAD_PASS=l10\n", authSource = Some(new AuthSource(member, lv = 10))) -> None,
      Fake(boardSettings = "BBS_THREAD_PASS=l10\n", authSource = Some(new AuthSource(member, lv = 9))) -> Some(true),
      Fake(
        boardSettings = "BBS_THREAD_PASS=admin\nBBS_THREAD_TATESUGI=bad\n",
        authSource = Some(new AuthSource(member, roles = Set(AccountRole.Admin)))
      ) -> None,
      Fake(boardSettings = "BBS_THREAD_PASS=unknown\n", caps = Map("pass" -> "管理人")) -> None
    )
    Future.traverse(cases) { case (fake, _) =>
      fake.post("mail" -> (if (fake eq cases.last._1) "#!pass" else ""))().map(_ =>
        fake.postings.headOption.map(_._3.creationLimit.isDefined)
      )
    }
      .map(results => assertEquals(results, cases.map(_._2.orElse(Some(false)))))
  }

  test("BBS_RENTOU_PASS は認証を有効にした環境で実効 Lv と役割を見る") {
    val cases = Seq(
      Fake(boardSettings = "BBS_RENTOU_PASS=l10\n", authSource = Some(new AuthSource(member, lv = 10))) -> false,
      Fake(boardSettings = "BBS_RENTOU_PASS=l10\n", authSource = Some(new AuthSource(member, lv = 9))) -> true,
      Fake(boardSettings = "BBS_RENTOU_PASS=admin\n", authSource = Some(new AuthSource(member, roles = Set(AccountRole.Delete)))) -> true,
      Fake(boardSettings = "BBS_RENTOU_PASS=admin\n", authSource = Some(new AuthSource(member, roles = Set(AccountRole.Admin)))) -> false
    )
    Future.traverse(cases) { case (fake, _) => fake.post()().map(_ => fake.postings.head._3.rateLimit.isDefined) }
      .map(results => assertEquals(results, cases.map(_._2)))
  }

  test("BBS_PHOEBE は Lv が足りない認証済の投稿を書き込む前に拒否する") {
    val fake = Fake(boardSettings = "BBS_PHOEBE=3\n", authSource = Some(new AuthSource(member, lv = 2)))
    fake.post(reply()*)().map { outcome =>
      assertEquals(rejected(outcome).error, levelRequired)
      assertEquals(fake.postings.size, 0)
    }
  }

  test("BBS_PHOEBE は板とスレの高いほうで判定し、不正な値は 0 として通す") {
    val cases = Seq(
      ("BBS_PHOEBE=3\n", "BBS_PHOEBE=0<>", 1, false),
      ("BBS_PHOEBE=5\n", "BBS_PHOEBE=3<>", 4, false),
      ("BBS_PHOEBE=4\n", "BBS_PHOEBE=3<>", 4, true),
      ("BBS_PHOEBE=0\n", "BBS_PHOEBE=5<>", 4, false),
      ("BBS_PHOEBE=abc\n", "", 1, true),
      ("BBS_PHOEBE=11\n", "", 1, true),
      ("BBS_PHOEBE=3\n", "", 3, true)
    )
    Future.traverse(cases) { case (board, thread, lv, admitted) =>
      val fake = Fake(boardSettings = board, threadSettings = thread, authSource = Some(new AuthSource(member, lv = lv)))
      fake.post(reply()*)().map(outcome => (outcome.isInstanceOf[PostingOutcome.Rejected], admitted))
    }.map(results => results.foreach { case (refused, admitted) => assertEquals(refused, !admitted) })
  }

  test("BBS_PHOEBE は staff の投稿者を免除する") {
    val fake = Fake(boardSettings = "BBS_PHOEBE=10\n", authSource = Some(new AuthSource(member, lv = 0, staff = true)))
    fake.post(reply()*)().map(outcome => assert(!outcome.isInstanceOf[PostingOutcome.Rejected]))
  }

  test("専ブラの未ログインは BBS_PHOEBE が 0 なら書け、1 以上ならログインを求める") {
    val monazilla: PostingRequest => PostingRequest = _.copy(userAgent = "Monazilla/1.00 Test/1.0")
    for {
      open <- Fake(authSource = Some(new AuthSource())).post(reply()*)(monazilla)
      closed <- Fake(boardSettings = "BBS_PHOEBE=1\n", authSource = Some(new AuthSource())).post(reply()*)(monazilla)
    } yield {
      assert(!open.isInstanceOf[PostingOutcome.Rejected])
      assertEquals(rejected(closed).error, PostingError.Authentication(io._3ch.bbs.domain.account.AuthenticationFailure.LoginRequired))
    }
  }

  private def edgeRules(mode: EdgeMode): EdgeRuleStore = new EdgeRuleStore {
    def load(): Future[EdgeRules] = Future.successful(EdgeRules(mode, Set("2516")))
    def report(endpoint: String, signal: EdgeSignal, decision: EdgeDecision): Unit = ()
  }

  test("エッジ防御はデータセンターの AS からの投稿を拒否し、試行モードと Lv3 以上で作成から7日以上の認証済みは通す") {
    val old = Now / 1000 - 8 * 86400
    for {
      denied <- Fake(authSource = Some(new AuthSource(member, lv = 2, createdAt = old)), edge = edgeRules(EdgeMode.On)).post(reply()*)()
      fresh <- Fake(
        authSource = Some(new AuthSource(member, lv = 10, createdAt = Now / 1000 - 86400)),
        edge = edgeRules(EdgeMode.On)
      ).post(reply()*)()
      logged <- Fake(authSource = Some(new AuthSource(member, lv = 1)), edge = edgeRules(EdgeMode.Log)).post(reply()*)()
      trusted <- Fake(authSource = Some(new AuthSource(member, lv = 3, createdAt = old)), edge = edgeRules(EdgeMode.On)).post(reply()*)()
      other <-
        Fake(authSource = Some(new AuthSource(member, lv = 1)), edge = edgeRules(EdgeMode.On)).post(reply()*)(_.copy(asn = Some("17676")))
      disabled <- Fake(edge = edgeRules(EdgeMode.On)).post(reply()*)()
    } yield {
      assertEquals(rejected(denied).error, PostingError.Authentication(io._3ch.bbs.domain.account.AuthenticationFailure.Datacenter))
      assertEquals(rejected(fresh).error.code, "auth:edge:datacenter")
      Seq(logged, trusted, other, disabled).foreach(outcome => assert(!outcome.isInstanceOf[PostingOutcome.Rejected], outcome.toString))
    }
  }

  test("エッジ防御は役割の保持者とキャップ付きの投稿を免除し、Lv3 の免除は phoebe.cgi の上限をかける前の Lv で判定する") {
    val old = Now / 1000 - 8 * 86400
    for {
      staff <- Fake(authSource = Some(new AuthSource(member, lv = 1, staff = true)), edge = edgeRules(EdgeMode.On)).post(reply()*)()
      capRole <- Fake(
        authSource = Some(new AuthSource(member, lv = 1, roles = Set(AccountRole.Cap))),
        edge = edgeRules(EdgeMode.On)
      ).post(reply()*)()
      signed <- Fake(
        caps = Map("pass" -> "管理人"),
        authSource = Some(new AuthSource(member, lv = 1)),
        edge = edgeRules(EdgeMode.On)
      ).post(reply("mail" -> "#!pass")*)()
      beforeCap <- Fake(
        phoebe = "<>1\n",
        authSource = Some(new AuthSource(member, lv = 10, createdAt = old)),
        edge = edgeRules(EdgeMode.On)
      ).post(reply()*)()
    } yield {
      assertEquals(
        rejected(capRole).error,
        PostingError.Authentication(io._3ch.bbs.domain.account.AuthenticationFailure.Datacenter),
        "cap だけの役割は免除しない"
      )
      Seq(staff, signed, beforeCap).foreach(outcome => assert(!outcome.isInstanceOf[PostingOutcome.Rejected], outcome.toString))
    }
  }

  test("phoebe.cgi の上限ルールは当てはまる投稿の実効 Lv を抑え、BBS_PHOEBE と識別子の D に使う") {
    for {
      capped <- Fake(
        boardSettings = "BBS_PHOEBE=3\n",
        phoebe = "# 上限\nAS2516-<>2\n",
        authSource = Some(new AuthSource(member, lv = 5))
      ).post(reply()*)()
      other <-
        Fake(boardSettings = "BBS_PHOEBE=3\n", phoebe = "AS9999-<>2\n", authSource = Some(new AuthSource(member, lv = 5))).post(reply()*)()
      lowest = Fake(
        boardSettings = "BBS_ID_SHIKIBETSU=phoebe\n",
        phoebe = "UID:user_a <>7\n<>4\n",
        authSource = Some(new AuthSource(member, lv = 10))
      )
      _ <- lowest.post(reply()*)()
      disabled <- Fake(boardSettings = "BBS_PHOEBE=3\n", phoebe = "<>0\n").post(reply()*)()
    } yield {
      assertEquals(rejected(capped).error, PostingError.AuthenticationLevel(3))
      assert(!other.isInstanceOf[PostingOutcome.Rejected])
      assert(lowest.postings.head._1.contains("4)"), lowest.postings.head._1)
      assert(!disabled.isInstanceOf[PostingOutcome.Rejected])
    }
  }

  private val ownedThread = Some(ThreadOwner("", "", "s2(account-a:s2(salt))"))
  private def changesOf(fake: Fake): List[ThreadSettingChange] = fake.postings.head._3.settingChanges
  private def phoebe(level: Int, rule: ChangeRule = ChangeRule.Raise, board: Option[String] = None) =
    ThreadSettingChange(ThreadSettingKey.Phoebe, ThreadSettingValue.Level(level), rule, board)
  private val live = ThreadSettingChange(ThreadSettingKey.Live, ThreadSettingValue.Flag(true), ChangeRule.Raise, None)

  test("スレ立て人のコマンドは板の値を添えた変更にし、本文はそのまま書き込む") {
    val several = Fake(boardSettings = "BBS_PHOEBE=1\n", owner = ownedThread, authSource = Some(new AuthSource(member, lv = 3)))
    val legacy = Fake(owner = ownedThread, authSource = Some(new AuthSource(member)))
    for {
      _ <- several.post(reply("MESSAGE" -> "!SETTING:BBS_PHOEBE=3\n!SETTING:BBS_LIVE=checked\n\n説明")*)()
      _ <- legacy.post(reply("MESSAGE" -> "!SETTING:BBS_PHOEBE:0\n下げたい")*)()
    } yield {
      assertEquals(changesOf(several), List(phoebe(3, board = Some("1")), live))
      assert(several.postings.head._1.contains("!SETTING:BBS_PHOEBE=3 <br> !SETTING:BBS_LIVE=checked"), several.postings.head._1)
      assertEquals(changesOf(legacy), List(phoebe(0)))
    }
  }

  test("廃止した !バルサン は、スレ立て人と staff が書いても普通の本文にする") {
    val cases = Seq(
      Fake(owner = ownedThread, authSource = Some(new AuthSource(member, lv = 3))),
      Fake(authSource = Some(new AuthSource(member, staff = true)))
    )
    Future.traverse(cases)(fake =>
      fake.post(reply("MESSAGE" -> "!バルサン !SETTING:BBS_PHOEBE=3")*)().map { _ =>
        assert(fake.postings.head._1.contains(" !バルサン "), fake.postings.head._1)
        assertEquals(changesOf(fake), Nil)
      }
    ).map(_ => ())
  }

  test("スレ立て人でない投稿者・未ログイン・スレ主の無いスレ・スレ主表示を止めた板では、誤ったコマンドも無視して通常の投稿にする") {
    val other = Some(ThreadOwner("s2(192.0.2.1:s2(salt))", "", "s2(account-b:s2(salt))"))
    def cases = Seq(
      Fake(owner = other, authSource = Some(new AuthSource(member))),
      Fake(owner = None, authSource = Some(new AuthSource(member))),
      Fake(owner = Some(ThreadOwner("s2(192.0.2.1:s2(salt))", "", "")), authSource = Some(new AuthSource(member))),
      Fake(owner = ownedThread, authSource = Some(new AuthSource())),
      Fake(boardSettings = "BBS_DISABLE_NUSI=checked\n", owner = ownedThread, authSource = Some(new AuthSource(member))),
      Fake(threadSettings = "BBS_DISABLE_NUSI=checked<>", owner = ownedThread, authSource = Some(new AuthSource(member))),
      Fake(owner = ownedThread, user = member)
    )
    val monazilla: PostingRequest => PostingRequest = _.copy(userAgent = "Monazilla/1.00 Test/1.0")
    val messages = Seq("!SETTING:BBS_PHOEBE=3", "!SETTING:BBS_PHOEBE=11", "!SETTING:BBS_SLIP=vvv", "!SETTING:")
    Future.traverse(messages.flatMap(message => cases.map(message -> _))) { case (message, fake) =>
      fake.post(reply("MESSAGE" -> message)*)(monazilla).map { outcome =>
        assert(!outcome.isInstanceOf[PostingOutcome.Rejected], message)
        assertEquals(changesOf(fake), Nil, message)
      }
    }.map(_ => ())
  }

  test("staff はスレ立て人でなくても BBS_PHOEBE を下げられ、ログインしたスレ立てではスレ立て人として扱う") {
    val staff = Fake(owner = None, authSource = Some(new AuthSource(member, staff = true)))
    val creator = Fake(authSource = Some(new AuthSource(member, lv = 4)))
    val capped = Fake(caps = Map("pass" -> "管理人"), authSource = Some(new AuthSource(member, lv = 4)))
    for {
      _ <- staff.post(reply("MESSAGE" -> "!SETTING:BBS_PHOEBE:0")*)()
      _ <- creator.post("MESSAGE" -> "!SETTING:BBS_PHOEBE:4")()
      _ <- capped.post("MESSAGE" -> "!SETTING:BBS_LIVE=checked", "mail" -> "#!pass")()
    } yield {
      assertEquals(changesOf(staff), List(phoebe(0, ChangeRule.Assign)))
      assertEquals(changesOf(creator), List(phoebe(4)))
      assertEquals(capped.postings.head._3.owner, None)
      assertEquals(changesOf(capped), List(live), "キャップのスレ立ては、スレ主を保存しなくてもコマンドは当てる")
    }
  }

  test("スレ立て人と staff の誤ったコマンドは、正しい語が混ざっていても Thread DO を呼ばずに拒否する") {
    def owned = Fake(owner = ownedThread, authSource = Some(new AuthSource(member, lv = 5)))
    def staff = Fake(authSource = Some(new AuthSource(member, staff = true)))
    val cases = Seq(
      (owned, "!SETTING:BBS_PHOEBE:11", CommandRejection.InvalidValue(ThreadSettingKey.Phoebe, "11")),
      (owned, "!SETTING:BBS_PHOEBE:3abc", CommandRejection.InvalidValue(ThreadSettingKey.Phoebe, "3abc")),
      (owned, "!SETTING:BBS_LIVE=checked !SETTING:BBS_FOO:1", CommandRejection.UnknownSetting("BBS_FOO")),
      (owned, "!SETTING:BBS_PHOEBE:3 !SETTING:BBS_PHOEBE:5", CommandRejection.Conflict(ThreadSettingKey.Phoebe)),
      (owned, "!SETTING:bbs_phoebe=3", CommandRejection.Malformed),
      (owned, "!SETTING:BBS_LIVE=checked\n" * 11, CommandRejection.TooMany),
      (staff, "!SETTING:BBS_LIVE=checked", CommandRejection.StaffUnavailable(ThreadSettingKey.Live)),
      (staff, "!SETTING:BBS_ID=1", CommandRejection.UnknownSetting("BBS_ID"))
    )
    Future.traverse(cases) { case (fake, message, expected) =>
      fake.post(reply("MESSAGE" -> message)*)().map { outcome =>
        assertEquals(rejected(outcome).error, PostingError.Command(expected), message)
        assertEquals(rejected(outcome).error.code, expected.code)
        assertEquals(fake.postings.size, 0, message)
        assert(!fake.calls.exists(_.startsWith("archive")), message)
      }
    }.map(_ => ())
  }

  test("!newthread で立てるスレの 2 行目のコマンドはスレ立て人のコマンドにし、スレ主表示を止めた板では読まない") {
    val fields = Seq("subject" -> "", "key" -> "9123", "MESSAGE" -> "!newthread題名\n!SETTING:BBS_PHOEBE:2 本文")
    val enabled = Fake(authSource = Some(new AuthSource(member, lv = 3)))
    val disabled = Fake(boardSettings = "BBS_DISABLE_NUSI=checked\n", authSource = Some(new AuthSource(member, lv = 3)))
    for {
      _ <- enabled.post(fields*)()
      _ <- disabled.post(fields*)()
    } yield {
      assertEquals(changesOf(enabled), List(phoebe(2)))
      assertEquals(changesOf(disabled), Nil)
    }
  }

  test("スレ立て人が求められる Lv は自分の Lv までで、それ以上の指定は自分の Lv にする") {
    val setting = Fake(owner = ownedThread, authSource = Some(new AuthSource(member, lv = 2)))
    val creator = Fake(authSource = Some(new AuthSource(member, lv = 1)))
    for {
      _ <- setting.post(reply("MESSAGE" -> "!SETTING:BBS_PHOEBE:9")*)()
      _ <- creator.post("MESSAGE" -> "!SETTING:BBS_PHOEBE:5")()
    } yield {
      assertEquals(changesOf(setting), List(phoebe(2)))
      assertEquals(changesOf(creator), List(phoebe(1)))
    }
  }

  test("スレ設定の BBS_LIVE だけでは連投規制を免除しない") {
    val fake = Fake(threadSettings = "BBS_LIVE=checked<>")
    fake.post(reply()*)().map(_ => assert(fake.postings.head._3.rateLimit.isDefined))
  }

  test("Lv の判定条件を Thread DO に渡し、認証を有効にしていない環境には渡さない") {
    val member3 = Fake(boardSettings = "BBS_PHOEBE=2\n", authSource = Some(new AuthSource(member, lv = 3)))
    val staff = Fake(authSource = Some(new AuthSource(member, lv = 0, staff = true)))
    val plain = Fake()
    for {
      _ <- member3.post(reply()*)()
      _ <- staff.post(reply()*)()
      _ <- plain.post(reply()*)()
    } yield {
      assertEquals(member3.postings.head._3.admission, Some(PhoebeAdmission(3, exempt = false, boardLevel = 2)))
      assertEquals(staff.postings.head._3.admission, Some(PhoebeAdmission(0, exempt = true, boardLevel = 0)))
      assertEquals(plain.postings.head._3.admission, None)
    }
  }

  test("Thread DO が書き込む直前に Lv 不足と判定したら、通常の Lv 不足と同じ拒否にする") {
    val level = Fake(authSource = Some(new AuthSource(member, lv = 2)), write = _ => Future.successful(ThreadWriteResult.LevelRequired(3)))
    val login = Fake(authSource = Some(new AuthSource()), write = _ => Future.successful(ThreadWriteResult.LevelRequired(1)))
    val monazilla: PostingRequest => PostingRequest = _.copy(userAgent = "Monazilla/1.00 Test/1.0")
    for {
      byLevel <- level.post(reply()*)()
      byLogin <- login.post(reply()*)(monazilla)
    } yield {
      assertEquals(rejected(byLevel).error, levelRequired)
      assertEquals(rejected(byLogin).error, PostingError.Authentication(io._3ch.bbs.domain.account.AuthenticationFailure.LoginRequired))
    }
  }

  private val phoebeBoard = "BBS_ID_SHIKIBETSU=phoebe\n"
  private val windowsTable: UserAgentTableStore = () =>
    Future.successful(UserAgentTable(
      UserAgentRule.create("\\(Test\\)", "", "Windows 11").toSeq,
      Nil,
      UserAgentRule.create("Mozilla", "", "PC").toSeq
    ))
  private def seed(value: String, axis: String): String = s"$value|${axis}sample19676s2(salt)"
  private def nameOf(fake: Fake): String = fake.postings.head._1.split("<>")(0)

  test("phoebe 書式の未ログインは UA 解析表と UA・Client Hints・言語から5軸を作り、取れない軸は 000、D は 0") {
    val fake = Fake(boardSettings = phoebeBoard, agents = windowsTable)
    fake.post(reply()*)(_.copy(secChUa = "\"Chromium\";v=\"130\"", acceptLanguage = "ja")).map { _ =>
      val axis = "s1("
      assertEquals(nameOf(fake), s"名無しさん＠３ちゃんねる </b>(JP.s1 s1-${axis}000${axis}${axis}${axis}0)<b>")
      assert(fake.sha256Inputs.contains(seed("Windows 11", "E")))
      assert(fake.sha256Inputs.contains(seed("PC", "G")))
      assert(fake.sha256Inputs.contains(seed("Mozilla/5.0 (Test)", "Z")))
      assert(fake.sha256Inputs.contains(seed("\"Chromium\";v=\"130\"|ja", "X")))
      assert(!fake.sha256Inputs.exists(_.contains("|F")))
    }
  }

  test("phoebe 書式の認証済は端末ハッシュを軸に分け、D に Lv を出して 10 は *") {
    val fake = Fake(
      boardSettings = phoebeBoard,
      agents = () => Future.failed(new IllegalStateException("表は読まない")),
      authSource = Some(new AuthSource(member, device = "p0123456789abcdef01", lv = 10))
    )
    fake.post(reply()*)().map { _ =>
      assert(nameOf(fake).endsWith("*)<b>"), nameOf(fake))
      assertEquals(
        Seq("0123" -> "E", "456789" -> "F", "abcd" -> "G", "ef" -> "Z", "01" -> "X").count { case (v, a) =>
          fake.sha256Inputs.contains(seed(v, a))
        },
        5
      )
    }
  }

  test("phoebe 書式で端末ハッシュの無い認証済は UA 解析で埋め、キャップは ★ のまま") {
    val keyed = Fake(boardSettings = phoebeBoard, authSource = Some(new AuthSource(member, device = "", lv = 4)))
    val capped = Fake(boardSettings = phoebeBoard, caps = Map("cap" -> "管理人"))
    for {
      _ <- keyed.post(reply()*)()
      _ <- capped.post(reply("mail" -> "#!cap")*)()
    } yield {
      assertEquals(nameOf(keyed), "名無しさん＠３ちゃんねる </b>(JP.s1 s1-000000000s1(0004)<b>")
      assert(nameOf(capped).contains("(★)"), nameOf(capped))
    }
  }

  test("認証を有効にしていない環境は BBS_PHOEBE を見ない") {
    Fake(boardSettings = "BBS_PHOEBE=10\n").post(reply()*)().map(outcome => assert(!outcome.isInstanceOf[PostingOutcome.Rejected]))
  }

  test("スレ立て時のスレ設定に連投規制の新しいキーと BBS_PHOEBE を書き写さない") {
    val fake = Fake(boardSettings = "BBS_TITLE=看板\nBBS_SAMBA24=5\nBBS_FR_SECOND=2\nBBS_FR_LEVEL=log\ntimecount=3\nBBS_PHOEBE=3\n")
    fake.post()().map(_ => assertEquals(fake.postings.head._3.initialSettings, Some("BBS_TITLE=看板<>timecount=3<>BBS_SHIKIBETSU=off<>")))
  }

  test("連投規制の拒否は PostRate にし、文言は待ち秒数を出し、過去ログ目次と headline を書かない") {
    val fake = Fake(write = _ => Future.successful(ThreadWriteResult.RateLimited(PostRateRejection.Samba24(7))))
    fake.post(reply()*)().map { outcome =>
      val r = rejected(outcome)
      assertEquals(r.error, PostingError.PostRate(PostRateRejection.Samba24(7)))
      assertEquals(r.error.code, "post-rate:board:samba24:7")
      assertEquals(PostingText.message(r.error), "Samba24 で規制中です。(あと 7 秒) しばらく待ってから投稿してください。")
      assertEquals(PostingText.message(PostingError.PostRate(PostRateRejection.Gontakure)), "連続投稿ですか？？ しばらく待ってから投稿してください。")
      assertEquals(PostingError.PostRate(PostRateRejection.Fr(1)).code, "post-rate:board:fr:1")
      assertEquals(PostingText.message(PostingError.PostRate(PostRateRejection.Fr(1))), "広域連投規制中です。(あと 1 秒) しばらく待ってから投稿してください。")
      assertEquals(PostingText.message(PostingError.PostRate(PostRateRejection.ThreadRentou)), "このスレッドへの連続投稿が多すぎます。しばらく待ってから投稿してください。")
      assertEquals(r.headers, Seq("Set-Cookie" -> pon))
      assert(!fake.calls.exists(_.startsWith("archive")))
    }
  }

  test("試行モードの判定は拒否せずに書き、ハッシュ済みの値だけを記録する") {
    val findings = Seq(PostRateFinding.Rejected(PostRateRejection.Fr(1)), PostRateFinding.Copipe)
    val fake = Fake(write = _ => Future.successful(ThreadWriteResult.Written(2, findings)))
    fake.post(reply()*)().map { outcome =>
      assert(outcome.isInstanceOf[PostingOutcome.Posted], outcome.toString)
      assertEquals(
        fake.observations.toList,
        List(PostRateObservation("sample", "1699990000", 2, findings, s"s2(192.0.2.1:$salt)", s"s2(${outcome.context.shikibetsu}:$salt)"))
      )
      assert(fake.calls.contains("archive.writeHeadline"))
    }
  }

  test("吸い込みは成功として採番予定の番号を返し、headline を書かない") {
    val fake = Fake(write = _ => Future.successful(ThreadWriteResult.Swallowed(2)))
    fake.post(reply()*)().map { outcome =>
      outcome match {
        case PostingOutcome.Swallowed(context, headers) =>
          assertEquals(context.number, 2)
          assertEquals(headers, Seq("Set-Cookie" -> pon))
        case other => fail(s"吸い込まなかった: $other")
      }
      assert(!fake.calls.exists(_.startsWith("archive")))
      assertEquals(fake.observations.toList, Nil)
    }
  }

  test("試行モードの記録先が壊れても確定した投稿を失敗にせず、後続の目次を更新する") {
    val findings = Seq(PostRateFinding.Rejected(PostRateRejection.Samba24(3)))
    val fake = Fake(
      boardSettings = "BBS_FR_LEVEL=log\n",
      write = _ => Future.successful(ThreadWriteResult.Written(1, findings)),
      record = _ => throw new IllegalStateException("log unavailable")
    )
    fake.post()().map { outcome =>
      assert(outcome.isInstanceOf[PostingOutcome.Posted], outcome.toString)
      assertEquals(outcome.context.number, 1)
      assertEquals(fake.postings.size, 1)
      assertEquals(fake.observations.size, 1)
      assertEquals(fake.writes.map(_._1).toList, List("BandList(sample)", "ThreadIndex(sample,1700000000)", "headline"))
    }
  }
}
