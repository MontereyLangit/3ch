package io._3ch.ch3.service.posting

import io._3ch.ch3.model.auth.AuthContext
import io._3ch.ch3.model.entity.{ActorType, Post, PosterLog}
import io._3ch.ch3.model.federation.LocalPost
import io._3ch.ch3.repository.impl.{PostActivityRepository, AccountRepository, AuditLogRepository}
import io._3ch.ch3.service.auth.AuthTestKit
import io._3ch.ch3.service.posting.ports.Admission
import io._3ch.ch3.service.posting.ports.{ArchiveIndexStore, CapStore, Clock, Hasher, PostRateLog, PostingUserSource, Random, RuleStore}
import io._3ch.ch3.model.posting.{
  ArchiveIndexFile, FailureClock, FailureSite, ModerationDenial, PostField, PostRateObservation, PostingError, PostingStage,
  PosterName, PostingUser, StoredIndex, ThreadPosting, ThreadPostingKind, ThreadSnapshot, ThreadWriteResult
}
import io._3ch.ch3.model.posting.moderation.{
  ModerationRuleFile, ModerationRuleSet, ModerationRuleSource, PostRateFinding, PostRateIdentity, PostRateLevel,
  BypassPoster, PostRateRejection, ThreadCreationLimit, ThreadCreationRejection
}
import io._3ch.ch3.views.PostingText
import io._3ch.ch3.external.web.TextEncoder
import io._3ch.ch3.util.WebHasher
import io._3ch.ch3.common.model.{BbsSettings, BoardId, ThreadKey, ThreadTitle}
import io._3ch.ch3.common.model.posting.CapHandle
import munit.FunSuite

import scala.collection.immutable.ListMap
import scala.collection.mutable
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.typedarray.Uint8Array

/**
  * 投稿処理のテスト
  *
  * メモリ上のポートで、処理の順序、拒否した後に後続の処理を呼ばないこと、copy で埋まる内容を確かめる
  */
class PostingServiceSuite extends FunSuite {
  private val Now = 1700000000000d
  private val ExistingTitle = ThreadTitle.create("既存スレ").toOption.get

  private def post(resNo: Int): Post = Post(resNo, "名前", "", "日付", "", "本文", Option.when(resNo == 1)(ExistingTitle), 0)

  private def creatorLog(ip: String): PosterLog =
    PosterLog(1, None, None, None, Some(ip), None, None, None, None, None, None, None, None, 0, 1)

  private def limitOf(posting: ThreadPosting): Option[ThreadCreationLimit] = posting.kind match {
    case ThreadPostingKind.Create(_, limit) => limit
    case ThreadPostingKind.Reply(_)         => None
  }

  private def initialSettings(posting: ThreadPosting): Option[String] = posting.kind match {
    case ThreadPostingKind.Create(settings, _) => Some(settings.toString)
    case ThreadPostingKind.Reply(_)            => None
  }

  /**
    * 呼ばれた順に記録するメモリ上のポート
    */
  private final class Fake(
      boardSettings: String = "BBS_TITLE=看板\n",
      existing: Vector[Post] = Vector(post(1)),
      threadSettings: String = "",
      creator: Option[PosterLog] = None,
      rules: Map[ModerationRuleFile, String] = Map.empty,
      caps: Map[String, String] = Map.empty,
      user: Option[PostingUser] = None,
      activity: Option[PostingActivity] = None,
      auth: Option[AuthContext] = None,
      confirmation: Boolean = false,
      roll: Double = 0.5,
      write: ThreadPosting => Future[ThreadWriteResult] =
        posting => Future.successful(ThreadWriteResult.Written(posting.post.resNo)),
      indexWritten: Boolean = true,
      headline: => Future[Unit] = Future.unit,
      record: PostRateObservation => Unit = _ => (),
      hash: Option[Hasher] = None,
      secret: String = "salt",
      stopped: Boolean = false
  ) {
    val calls: mutable.Buffer[String] = mutable.Buffer.empty
    val postings: mutable.Buffer[ThreadPosting] = mutable.Buffer.empty
    val writes: mutable.Buffer[(String, String)] = mutable.Buffer.empty
    val sha256Inputs: mutable.Buffer[String] = mutable.Buffer.empty
    val published: mutable.Buffer[LocalPost] = mutable.Buffer.empty
    val observations: mutable.Buffer[PostRateObservation] = mutable.Buffer.empty
    private def called[A](name: String)(value: => A): Future[A] = { calls += name; Future(value) }

    val ports: PostingPorts = PostingPorts(
      boardSettings = board => called(s"settings ${board.value}")(BbsSettings.create(Fake.this.boardSettings, board)),
      findThread = (board, key) =>
        called(s"thread ${board.value}/${key.value}")(Option.when(key.value == 1699990000L)(
          ThreadSnapshot(ExistingTitle, existing, BbsSettings.parse(threadSettings, "<>"), creator, stopped)
        )),
      changeSettings = (_, _, _, next) => called("setting " + next.value.map { case (k, v) => s"$k=$v" }.mkString(","))(true),
      appendToFirstPost = (_, _, text) => called("note" + text)(true),
      stopThread = (_, _, stop) => called(s"stop $stop")(()),
      writeThread = posting => {
        calls += s"write ${posting.boardId.value}/${posting.threadKey.value}"
        postings += posting
        write(posting)
      },
      publish = post => { published += post; Future.unit },
      rules = new RuleStore {
        def read(file: ModerationRuleFile): Future[ModerationRuleSource] = called(s"rules ${file.path}") {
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
          called("archive.writeHeadline")(()).flatMap(_ => headline)
        }
      },
      users = new PostingUserSource {
        def admit(
            ctx: io._3ch.ch3.model.posting.PostingContext,
            board: BbsSettings,
            token: Option[String]
        ): Future[Admission] =
          called("users")(if (confirmation) Admission.Confirm("confirm=value") else Admission.Allowed(ctx.copy(auth = auth), user))
      },
      generatedSalt = month => called(s"salt $month")("generated"),
      hasher = hash.getOrElse(new Hasher {
        def sha1Base64(value: String): Future[String] = Future.successful(s"s1($value)")
        def sha256Hex(value: String): Future[String] = { sha256Inputs += value; Future.successful(s"s2($value)") }
      }),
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
        asn = Some("2516"),
        country = Some("JP"),
        region = Some("Tokyo"),
        city = Some("Chiyoda"),
        body = () => { calls += "body"; Future.successful(new TextEncoder().encode(text)) }
      )
      new PostingService(ports, secret, activity).createPost(headers(request))
    }
  }

  private def reply(fields: (String, String)*): Seq[(String, String)] = Seq("subject" -> "", "key" -> "1699990000") ++ fields

  private def rejected(outcome: PostingOutcome): PostingOutcome.Rejected = outcome match {
    case r: PostingOutcome.Rejected => r
    case other                      => fail(s"拒否されなかった: $other")
  }

  private val salt = "s2(salt)"
  private val pon = s"PON=s1(s2(192.0.2.1$salt)); Max-Age=63072000; path=/; Secure; HttpOnly"

  test("使えない数値文字参照はキャップ付きでも、ほかの読み書きや予約の前に拒否する") {
    Future.traverse(Seq(
      Seq("MESSAGE" -> "a&#11;b") -> PostField.Message,
      reply("FROM" -> "&#9733;") -> PostField.Name,
      // 禁止板・本文なしより先に出る
      Seq("subject" -> "&#11;", "bbs" -> "test", "MESSAGE" -> "") -> PostField.Subject
    )) { (fields, field) =>
      val fake = Fake()
      fake.post((fields :+ ("mail" -> "#pass"))*)().map { outcome =>
        assertEquals(rejected(outcome).error, PostingError.ForbiddenReference(field))
        assertEquals(fake.calls.toList, List("body"))
      }
    }.map(_ => ())
  }

  test("スレ立ては処理の順にポートを呼び、確定したレス番号と Set-Cookie を返す") {
    val fake = Fake()
    fake.post()().map { outcome =>
      assertEquals(
        fake.calls.toList,
        List(
          "body",
          "settings sample",
          "thread sample/1700000000",
          "users",
          "rules deny.cgi",
          "rules ngwords.cgi",
          "write sample/1700000000",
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
          val shikibetsu = "ﾜｯﾁｮｲ s1-s2(s2(salt)s2(s2"
          assertEquals(context.shikibetsu, shikibetsu)
          assertEquals(context.form.name, s"名無しさん＠３ちゃんねる </b>($shikibetsu)<b>")
          assertEquals(context.identity.host, "192.0.2.1")
          assertEquals(context.identity.salt, salt)
        case other => fail(s"書けなかった: $other")
      }
    }
  }

  test("スレ立ての書き込みには、レス・投稿者情報と、初期スレ設定・スレ立て規制を渡す") {
    val fake = Fake()
    fake.post()().map { outcome =>
      val posting = fake.postings.head
      assertEquals(posting.title.value, "題名")
      assert(posting.createrId.exists(_.length == 9), posting.createrId.toString)
      assertEquals(posting.post.subject.map(_.value), posting.createrId.map(id => s"題名 [$id]"))
      assertEquals((posting.poster.subject, posting.recentPost(1).subject), (Some(posting.title), Some(posting.title)))
      assertEquals(
        posting.post,
        Post(
          1,
          outcome.context.form.name,
          "",
          "date(1700000000)",
          outcome.context.posterId,
          "本文",
          posting.post.subject,
          Now.toLong
        )
      )
      assertEquals(
        (posting.log.ip, posting.log.asn, posting.log.country, posting.log.region, posting.log.accountId),
        (Some("192.0.2.1"), Some(2516L), Some("JP"), Some("Tokyo"), None)
      )
      assertEquals(posting.userAgent, "Mozilla/5.0 (Test)")
      assertEquals(initialSettings(posting), Some("BBS_TITLE=看板\nBBS_SHIKIBETSU=off\n"))
      assertEquals(posting.poster.ip, Some("192.0.2.1"))
      assertEquals(limitOf(posting).map(_.lv), Some(0))
      assertEquals(fake.writes.map(_._1).toList, List("BandList(sample)", "ThreadIndex(sample,1700000000)", "headline"))
      assert(fake.writes.last._2.startsWith("1700000000\nsample<>看板<>1700000000<>1700000000<>本文\n"), fake.writes.last._2)
    }
  }

  test("返信はスレ設定を板設定に重ねて書き、過去ログ目次は触らない") {
    val fake = Fake(threadSettings = "BBS_TITLE=スレ<>X=1<>", creator = Some(creatorLog("203.0.113.9")))
    fake.post(reply()*)().map { outcome =>
      assertEquals(
        fake.calls.toList,
        List(
          "body",
          "settings sample",
          "thread sample/1699990000",
          "users",
          "rules deny.cgi",
          "rules ngwords.cgi",
          "write sample/1699990000",
          "archive.readHeadline",
          "archive.writeHeadline"
        )
      )
      val context = outcome.context
      assertEquals(context.number, 2)
      assertEquals(context.title, "既存スレ")
      assertEquals(context.settings.value.toList, List("BBS_TITLE" -> "スレ", "X" -> "1", "BBS_SHIKIBETSU" -> "off"))
      val posting = fake.postings.head
      assertEquals((initialSettings(posting), limitOf(posting), posting.post.subject), (None, None, None))
    }
  }

  test("返信のスレ主には (主) を付ける") {
    val fake = Fake(
      user = Some(PostingUser("a", "alice")),
      creator = Some(creatorLog("192.0.2.1").copy(accountId = Some("a"), expiresAt = Now.toLong + 1))
    )
    fake.post(reply()*)().map(outcome => assert(outcome.context.form.name.endsWith(" </b>(主)<b>"), outcome.context.form.name))
  }

  test("スレ立て (>>1) の投稿者にも (主) を付ける") {
    val fake = Fake(user = Some(PostingUser("a", "alice")))
    fake.post()().map(outcome => assert(outcome.context.form.name.endsWith(" </b>(主)<b>"), outcome.context.form.name))
  }

  test("登録済みの投稿は書き込んだ後に配送し、sageと拒否された投稿は配送しない") {
    val kit = new AuthTestKit
    def fake(auth: AuthContext, write: ThreadPosting => Future[ThreadWriteResult]): Fake =
      Fake(boardSettings = "THREADIVERSE_774_POST=allowed\n", auth = Some(auth), write = write)
    for {
      profile <- kit.clientAccount()
      guest <- kit.signIn(profile).map(_.context)
      auth = guest.copy(profile = profile.copy(state = profile.state.copy(hasEmail = true)))
      stored = fake(auth, _ => Future.successful(ThreadWriteResult.Written(7)))
      _ <- stored.post(reply()*)()
      opted <- Future.traverse(Seq("sage", "SAGE", "foo sage", "nosage")) { mail =>
        val posted = fake(auth, _ => Future.successful(ThreadWriteResult.Written(7)))
        posted.post(reply("mail" -> mail)*)().map(_ => mail -> posted.published.nonEmpty)
      }
      full = fake(auth, _ => Future.successful(ThreadWriteResult.Full))
      _ <- full.post()()
      unregistered = fake(guest, _ => Future.successful(ThreadWriteResult.Written(1)))
      _ <- unregistered.post()()
    } yield {
      assertEquals(
        stored.published.toList.map(p => (p.boardId.value, p.threadKey.value, p.post.resNo, p.authorType, p.accountId)),
        List(("sample", 1699990000L, 7, ActorType.BoardAnonymous, auth.accountId))
      )
      assertEquals(opted, Seq("sage" -> false, "SAGE" -> false, "foo sage" -> false, "nosage" -> true))
      assertEquals((full.published.toList, unregistered.published.toList), (Nil, Nil))
    }
  }

  test("sage の判定は BBS_LIVE のときだけ乱数を読み、sage なら headline を書かない") {
    val live = Fake(boardSettings = "BBS_LIVE=checked\n", roll = 0.5)
    val plain = Fake()
    for {
      liveOutcome <- live.post(reply()*)()
      plainOutcome <- plain.post(reply()*)()
    } yield {
      assertEquals(liveOutcome.context.sage, true)
      assert(live.calls.contains("random"))
      assert(!live.calls.exists(_.startsWith("archive")))
      assertEquals(live.postings.head.sage, true)
      assertEquals(plainOutcome.context.sage, false)
      assert(!plain.calls.contains("random"))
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

  test("閉鎖中の板はスレを読まず、識別子・規制・書き込みの処理に進まない") {
    val fake = Fake(boardSettings = "BBS_HEISA=checked\n")
    fake.post(reply()*)().map { outcome =>
      assertEquals(rejected(outcome).error, PostingError.Closed)
      assertEquals(outcome.headers, Nil)
      assertEquals(fake.calls.toList, List("body", "settings sample"))
    }
  }

  test("スレの検査はスレ設定を重ねる前の拒否を優先し、満杯は閉鎖より先") {
    val full = Fake(existing = Vector.tabulate(999)(index => post(index + 1)), threadSettings = "BBS_HEISA=checked<>")
    val empty = Fake(existing = Vector.empty)
    for {
      fullOutcome <- full.post(reply()*)()
      emptyOutcome <- empty.post(reply()*)()
    } yield {
      assertEquals(rejected(fullOutcome).error, PostingError.ThreadFull)
      assertEquals(rejected(emptyOutcome).error, PostingError.ThreadMissing("sample/thread/1699/1699990000.cgi"))
      assert(!full.calls.contains("users"))
    }
  }

  test("規制で拒否すれば書き込まず、mark 済みのフォームと Set-Cookie を返す") {
    val fake = Fake(rules = Map(ModerationRuleFile.NgWords -> "<><>本文<>deny\n"))
    fake.post()().map { outcome =>
      val r = rejected(outcome)
      assertEquals(r.error, PostingError.Moderated(ModerationDenial.NgWord))
      assertEquals(r.headers, Seq("Set-Cookie" -> pon))
      assert(!fake.calls.exists(_.startsWith("write")))
    }
  }

  test("キャップは照合した表示名を名前にし、識別子を ★ にして(主) もスレ立て規制も付けない") {
    val fake = Fake(caps = Map("pass" -> "管理人"))
    fake.post("FROM" -> "名前", "mail" -> "#!pass")().map { outcome =>
      assertEquals(fake.calls.head, "body")
      assertEquals(fake.calls(1), "caps pass")
      assertEquals(outcome.context.cap, Some(CapHandle("管理人", strong = false)))
      assertEquals(outcome.context.form.name, "名前＠管理人 ★ </b>(★)<b>")
      val posting = fake.postings.head
      assertEquals(limitOf(posting), None)
    }
  }

  test("スレ立て規制の拒否は ThreadCreation にし、過去ログ目次を書かない") {
    val fake = Fake(write =
      _ => Future.successful(ThreadWriteResult.CreationLimited(ThreadCreationRejection.Ip))
    )
    fake.post()().map { outcome =>
      assertEquals(rejected(outcome).error, PostingError.ThreadCreation(ThreadCreationRejection.Ip))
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

  test("書き込み後に過去ログ目次とheadlineを更新できなくても、投稿は成功にして監査記録に残す") {
    val events = mutable.Buffer.empty[String]
    val sink = new PostingActivity(
      _ => Future.successful(None),
      (_, _, _) => Future.unit,
      (_, _) => Future.failed(new IllegalStateException("exp")),
      (_, _, _, _) => Future.successful(false),
      (_, _) => Future.unit,
      log => { events += log.event; Future.unit },
      _ => Future.successful(None),
      () => "id",
      _ => ()
    )
    val fake = Fake(indexWritten = false, headline = Future.failed(js.JavaScriptException(new js.Error("down"))), activity = Some(sink))
    fake.post()().map { outcome =>
      assert(outcome.isInstanceOf[PostingOutcome.Posted], outcome.toString)
      assertEquals((outcome.context.number, outcome.context.form.key), (1, "1700000000"))
      assertEquals(
        events.toList,
        List("post_archive_index_failed:sample/1700000000", "post_headline_failed:sample/1700000000")
      )
      assertEquals(fake.calls.count(_ == "archive.write BandList(sample)"), 3)
    }
  }

  test("!id は解決した利用者をIDに出す") {
    val fake = Fake(user = Some(PostingUser("account", "alice")))
    fake.post("FROM" -> "名前!id")().map { outcome =>
      assertEquals((outcome.context.posterId, outcome.context.createrId), ("ID:@alice", Some("ID:@alice")))
      assert(outcome.context.form.name.startsWith("名前 </b>("), outcome.context.form.name)
      assertEquals(fake.postings.head.log.accountId, Some("account"))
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

  test("salt が未設定なら、月ごとに生成したソルトで ID と識別子を作る") {
    val poster = Some(PostingUser("account", ""))
    val fake = Fake(secret = "", hash = Some(WebHasher), user = poster)
    for {
      daily <- fake.post(reply()*)()
      configured <- Fake(hash = Some(WebHasher), user = poster).post(reply()*)()
    } yield {
      assert(fake.calls.contains("salt 2023-11"), fake.calls.toString)
      assert(daily.context.posterId.matches("ID:.{10}"), daily.context.posterId)
      assertNotEquals(daily.context.posterId, configured.context.posterId)
    }
  }

  test("連投規制の判定に使う値は識別子の後に作り、IP と識別子を書き込みに渡す") {
    val fake = Fake(boardSettings = "BBS_TITLE=看板\nBBS_SAMBA24=30\ntimecount=5\n", hash = Some(WebHasher))
    fake.post(reply()*)().map { outcome =>
      val check = fake.postings.head.rateLimit.getOrElse(fail("rateLimit が無い"))
      assertEquals(check.level, PostRateLevel.Enforce(Some(1)))
      assertEquals(check.identity, PostRateIdentity("192.0.2.1", outcome.context.shikibetsu.stripPrefix("ﾜｯﾁｮｲ "), ""))
      assertEquals((check.board.amount.timecount, check.board.amount.timeclose, check.board.samba24, check.board.fr), (5, 40, 30, 1))
      assertEquals((check.thread.count, check.thread.resetSeconds), (40, 3600d))
      assert(outcome.isInstanceOf[PostingOutcome.Posted], outcome.toString)
    }
  }

  test("認証済の投稿者は aid を照合値にする") {
    val fake = Fake(user = Some(PostingUser("account", "alice")))
    fake.post()().map(_ => assertEquals(fake.postings.head.rateLimit.map(_.identity.aid), Some("account")))
  }

  test("板単位の件数と秒数は板設定だけ、スレ単位はスレ設定を優先して読む") {
    val fake = Fake(
      boardSettings = "BBS_SAMBA24=20\nBBS_FR_SECOND=4\nBBS_THREAD_RENTOU=3\n",
      threadSettings = "BBS_SAMBA24=0<>BBS_FR_SECOND=0<>timecount=1<>BBS_THREAD_RENTOU=7<>"
    )
    fake.post(reply()*)().map { _ =>
      val check = fake.postings.head.rateLimit.get
      assertEquals((check.board.samba24, check.board.fr, check.board.amount.timecount, check.thread.count), (20, 4, 200, 7))
    }
  }

  test("不正な設定は拒否せず既定値で判定する") {
    val fake = Fake(boardSettings = "BBS_SAMBA24=abc\ntimecount=-3\nBBS_FR_LEVEL=yes\nBBS_RENTOU_KEYS=id\n")
    fake.post()().map { outcome =>
      assert(outcome.isInstanceOf[PostingOutcome.Posted], outcome.toString)
      val check = fake.postings.head.rateLimit.get
      assertEquals((check.level, check.board.samba24, check.board.amount.timecount), (PostRateLevel.Enforce(Some(1)), 10, 200))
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
        val check = fake.postings.head.rateLimit.get
        (check.level, (check.boardSettings.fr, check.boardSettings.checksFr))
      }
    }.map(results => assertEquals(results, cases.map(_._2)))
  }

  test("shiki は 16 桁の識別子がある表示方式だけで照合値にする（ニックネームや AS 単位で別人が一致するため）") {
    Future.traverse(Seq("vvv", "none", "checked", "verbose")) { mode =>
      val fake = Fake(boardSettings = s"BBS_SLIP=$mode\n", hash = Some(WebHasher))
      fake.post(reply()*)().map(_ => mode -> fake.postings.head.rateLimit.map(_.identity.shiki.nonEmpty))
    }.map(results =>
      assertEquals(results, Seq("vvv", "none", "checked", "verbose").map(mode => mode -> Some(mode == "vvv")))
    )
  }

  test("キャップを判定するときは識別子（★）を照合値にしない") {
    val fake = Fake(boardSettings = "BBS_RENTOU_PASS=admin\n", caps = Map("pass" -> "管理人"))
    fake.post("mail" -> "#!pass")().map { outcome =>
      assertEquals(outcome.context.shikibetsu, "★")
      assertEquals(fake.postings.head.rateLimit.map(_.identity), Some(PostRateIdentity("192.0.2.1", "", "")))
    }
  }

  test("off・BBS_LIVE・キャップは連投規制を判定しない") {
    val cases = Seq(
      Fake(boardSettings = "BBS_FR_LEVEL=off\n") -> Seq.empty[(String, String)],
      Fake(boardSettings = "BBS_LIVE=checked\n") -> Seq.empty[(String, String)],
      Fake(boardSettings = "BBS_LIVE=1\n") -> Seq.empty[(String, String)],
      Fake(caps = Map("pass" -> "管理人")) -> Seq("mail" -> "#!pass")
    )
    Future.traverse(cases) { case (fake, fields) => fake.post(fields*)().map(_ => fake.postings.head.rateLimit) }
      .map(results => assertEquals(results, Seq.fill(cases.size)(None)))
  }

  test("BBS_THREAD_PASS で免除される投稿者はスレ立て規制を判定せず、設定の誤りでも拒否しない") {
    val cases = Seq(
      Fake(boardSettings = "BBS_THREAD_PASS=login\nBBS_THREAD_TATESUGI=bad\n", caps = Map("pass" -> "管理人")) -> false,
      Fake(boardSettings = "BBS_THREAD_PASS=unknown\n", caps = Map("pass" -> "管理人")) -> false,
      Fake(boardSettings = "BBS_THREAD_PASS=admin\n", caps = Map("pass" -> "管理人")) -> true
    )
    Future.traverse(cases) { case (fake, _) =>
      fake.post("mail" -> "#!pass")().map(_ => fake.postings.headOption.map(limitOf(_).isDefined))
    }
      .map(results => assertEquals(results, cases.map(c => Some(c._2))))
  }

  test("スレ立て時のスレ設定に連投規制の新しいキーを書き写さない") {
    val fake = Fake(boardSettings = "BBS_TITLE=看板\nBBS_SAMBA24=5\nBBS_FR_SECOND=2\nBBS_FR_LEVEL=log\ntimecount=3\n")
    fake.post()().map(_ => assertEquals(initialSettings(fake.postings.head), Some("BBS_TITLE=看板\ntimecount=3\nBBS_SHIKIBETSU=off\n")))
  }

  test("連投規制の拒否は PostRate にし、文言は待ち秒数を出し、過去ログ目次と headline を書かない") {
    val fake = Fake(write = _ => Future.successful(ThreadWriteResult.RateLimited(PostRateRejection.Samba24(7))))
    fake.post(reply()*)().map { outcome =>
      val r = rejected(outcome)
      assertEquals(r.error, PostingError.PostRate(PostRateRejection.Samba24(7)))
      assertEquals(r.error.code, "post-rate:board:samba24:7")
      assertEquals(PostingText.message(r.error), "Samba24 で規制中です。(あと 7 秒) しばらく待ってから投稿してください。")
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
        List(PostRateObservation("sample", "1699990000", 2, findings, s"s2(192.0.2.1:$salt)", ""))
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

  test("確認・拒否は履歴だけを残し、成功したレスで一度だけ昇格する") {
    val kit = new AuthTestKit
    val env = kit.env
    val failures = mutable.Buffer.empty[String]
    val sink = new PostingActivity(
      PostActivityRepository.findPostAudit(env),
      PostActivityRepository.recordPost(env),
      PostActivityRepository.findExp(env),
      AccountRepository.updateLv(env),
      PostActivityRepository.resetExp(env),
      log => AuditLogRepository.add(env)(log),
      _ => Future.successful(None),
      kit.sessions.newId,
      target => { failures += target; () }
    )
    for {
      profile <- kit.clientAccount()
      _ <- AccountRepository.updateLv(env)(profile.account.id, 0, 3, kit.now)
      issued <- kit.signIn(profile.copy(account = profile.account.copy(lv = 3)))
      id = issued.context.accountId
      source = Some(PostingUser(id, ""))
      _ <- PostActivityRepository.findExp(env)(id, Now.toLong - 23 * 3600000L)
      _ = kit.sqlite.state(id).db.exec("UPDATE account_exps SET post_count = 22")
      prompt <- Fake(activity = Some(sink), confirmation = true).post("mail" -> "sage!#private")()
      denied <- Fake(
        activity = Some(sink),
        auth = Some(issued.context),
        user = source,
        write = _ => Future.successful(ThreadWriteResult.Full)
      ).post()()
      before <- PostActivityRepository.findExp(env)(id, Now.toLong)
      accepted = Fake(activity = Some(sink), auth = Some(issued.context), user = source)
      result <- accepted.post()()
      _ <- accepted.post()()
      after <- PostActivityRepository.findExp(env)(id, Now.toLong)
      account <- AccountRepository.find(env)(id)
      recent <- PostActivityRepository.listLatestPosts(env)(id, 10, Some(issued.context.session.id))
      events = kit.column("account_logs", "event")
      _ = kit.sqlite.state(id).db.exec("DROP TABLE latest_posts")
      _ = kit.sqlite.logging.exec("DROP TABLE account_logs")
      saved <- accepted.post(reply()*)()
      refused <- Fake(activity = Some(sink), confirmation = true).post()()
    } yield {
      assert(prompt.isInstanceOf[PostingOutcome.Confirmation])
      assert(prompt.headers.contains("Set-Cookie" -> "confirm=value"))
      assertEquals(prompt.context.form.mail, "sage")
      assertEquals(rejected(denied).error, PostingError.ThreadFull)
      assertEquals(before.postCount, 22)
      assert(result.isInstanceOf[PostingOutcome.Posted])
      assertEquals(accepted.postings.head.log.sessionsId, Some(issued.context.session.id))
      assertEquals(after.postCount, 0)
      assertEquals(account.map(_.lv), Some(4))
      assertEquals(recent.map(_.resNo), Vector(1))
      assertEquals(events.takeRight(3), Vector("post_confirmation", "post_rejected:thread:full", "lv_changed"))
      assert(saved.isInstanceOf[PostingOutcome.Posted])
      assert(refused.isInstanceOf[PostingOutcome.Confirmation])
      assertEquals(failures.toList, List("post_activity", "account_logs"))
    }
  }

  test("本人の別セッションでだけスレ設定を変更し、拒否と期限切れでは変更しない") {
    val kit = new AuthTestKit
    for {
      profile <- kit.clientAccount()
      owner = profile.copy(account = profile.account.copy(lv = 3))
      first <- kit.signIn(owner)
      second <- kit.signIn(owner)
      poster = Some(PostingUser(owner.account.id, ""))
      creation = Fake(auth = Some(first.context), user = poster)
      _ <- creation.post("MESSAGE" -> "!バルサン")()
      log = creation.postings.head.log
      replyByOwner = Fake(
        boardSettings = "BBS_PHOEBE=4",
        threadSettings = "BBS_PHOEBE=2",
        auth = Some(second.context),
        user = poster,
        creator = Some(log)
      )
      _ <- replyByOwner.post(reply("MESSAGE" -> "!SETTING:BBS_PHOEBE:9\n!SETTING:BBS_FR_LEVEL=off")*)()
      _ <- replyByOwner.post(reply("MESSAGE" -> "!SETTING:BBS_PHOEBE=0")*)()
      _ <- replyByOwner.post(reply("MESSAGE" -> "!SETTING:BBS_PHOEBE=2")*)()
      disabled = Fake(boardSettings = "BBS_THREAD_SETTINGS=off", auth = Some(second.context), user = poster, creator = Some(log))
      _ <- disabled.post(reply("MESSAGE" -> "!SETTING:BBS_LIVE=checked")*)()
      denied = Fake(auth = Some(second.context), user = poster, creator = Some(log), write = _ => Future.successful(ThreadWriteResult.Full))
      _ <- denied.post(reply("MESSAGE" -> "!バルサン")*)()
      _ <- Future.traverse(List(log.copy(accountId = None), log.copy(accountId = Some("other")), log.copy(expiresAt = Now.toLong))) { old =>
        val stranger = Fake(auth = Some(second.context), user = poster, creator = Some(old))
        stranger.post(reply("MESSAGE" -> "!SETTING:BBS_PHOEBE=2")*)().map(_ => assert(!stranger.calls.exists(_.startsWith("setting "))))
      }
    } yield {
      assert(initialSettings(creation.postings.head).exists(_.contains("BBS_PHOEBE=3")))
      assertEquals(
        replyByOwner.calls.filter(_.startsWith("setting ")).toList,
        List("setting BBS_PHOEBE=9,BBS_FR_LEVEL=off", "setting BBS_PHOEBE=0")
      )
      assertEquals(
        replyByOwner.calls.filter(_.startsWith("note")).toList,
        List(
          "note<hr><font color=\"red\">※設定変更 &gt;&gt;2 BBS_PHOEBE=9 <br> ※設定変更 &gt;&gt;2 BBS_FR_LEVEL=off</font>",
          "note<hr><font color=\"red\">※設定変更 &gt;&gt;2 BBS_PHOEBE=0</font>"
        )
      )
      assertEquals(creation.postings.head.post.message, "!バルサン<hr><font color=\"red\">※設定変更 &gt;&gt;1 BBS_PHOEBE=3</font>")
      assert(!creation.calls.exists(_.startsWith("note")))
      assert(!denied.calls.exists(_.startsWith("note")))
      assert(replyByOwner.postings.head.rateLimit.nonEmpty, "コマンドを書いた投稿自体は規制を判定する")
      assert(!disabled.calls.exists(_.startsWith("setting ")))
      assert(!denied.calls.exists(_.startsWith("setting ")))
    }
  }

  test("未認証の ID はセッションから、認証済みの ID はアカウントから作る") {
    val kit = new AuthTestKit
    for {
      profile <- kit.clientAccount()
      session <- kit.signIn(profile)
      guest = session.context.copy(profile =
        profile.copy(state =
          profile.state.copy(username = None, hasClientId = false, hasEmail = false, oauthCount = 0, oauthTrust = None)
        )
      )
      ids <- Future.traverse(Seq(session.context, guest).flatMap(auth => Seq(auth, auth.copy(session = auth.session.copy(id = "other"))))) {
        auth =>
          Fake(auth = Some(auth), user = Some(PostingUser(auth.accountId, "")), hash = Some(WebHasher)).post()().map(_.context.posterId)
      }
    } yield {
      assert(!guest.isAuthenticated)
      assertEquals(ids(0), ids(1))
      assertEquals(ids.distinct.size, 3)
    }
  }

  /** sample板の権限を持つアカウントの認証状態と投稿者 */
  private def moderator(kit: AuthTestKit): Future[(io._3ch.ch3.model.auth.AuthContext, Option[PostingUser])] = for {
    profile <- kit.clientAccount()
    session <- kit.signIn(profile)
  } yield {
    val role = io._3ch.ch3.model.entity.AccountRole(
      "r",
      profile.account.id,
      io._3ch.ch3.model.entity.Role.Inspector,
      Vector(BoardId.create("sample").toOption.get),
      kit.now
    )
    (session.context.copy(profile = profile.copy(roles = Vector(role))), Some(PostingUser(profile.account.id, "alice")))
  }

  test("公開名の星は投稿先のRoleで決まり、星が出る投稿だけが規制を免除され、コマンドを使える") {
    for {
      (context, poster) <- moderator(new AuthTestKit)
      fake = Fake(auth = Some(context), user = poster)
      public <- fake.post("FROM" -> "test!id")()
      anonymous <- fake.post()()
      other <- fake.post("FROM" -> "test!id", "bbs" -> "other")()
      _ <- fake.post(reply("MESSAGE" -> "!バルサン")*)()
      silent = fake.calls.count(_.startsWith("setting "))
      _ <- fake.post(reply("MESSAGE" -> "!バルサン", "FROM" -> "test!id")*)()
    } yield {
      assert(public.context.form.name.startsWith("test ★"), public.context.form.name)
      assert(public.context.cap.isEmpty)
      assert(!anonymous.context.form.name.contains("★"))
      assert(!other.context.form.name.contains("★"))
      assertEquals(fake.postings.take(3).map(limitOf(_).isDefined).toList, List(false, true, true))
      assertEquals(fake.postings.take(3).map(_.rateLimit.isDefined).toList, List(false, true, true))
      assertEquals(PosterName.bypass(public.context.form.name), BypassPoster(role = true))
      assertEquals((silent, fake.calls.count(_.startsWith("setting "))), (0, 1))
    }
  }

  test("停止中のスレには星が出る投稿だけが書き込め、!stop で停止と解除をする") {
    val cap = Map("pass" -> "管理人")
    for {
      (context, poster) <- moderator(new AuthTestKit)
      closed = Fake(auth = Some(context), user = poster, stopped = true)
      hidden <- closed.post(reply("MESSAGE" -> "!stop")*)()
      forged <- Fake(stopped = true).post(reply("FROM" -> "★!id")*)()
      shown <- closed.post(reply("MESSAGE" -> "!stop", "FROM" -> "!id")*)()
      capped = Fake(caps = cap, stopped = true)
      _ <- capped.post(reply("mail" -> "#!pass")*)()
      running = Fake(caps = cap)
      _ <- running.post(reply("mail" -> "#!pass", "MESSAGE" -> "!stop")*)()
      _ <- running.post("mail" -> "#!pass", "MESSAGE" -> "!stop")()
    } yield {
      assertEquals((rejected(hidden).error, rejected(forged).error), (PostingError.Closed, PostingError.Closed))
      assert(shown.isInstanceOf[PostingOutcome.Posted], shown.toString)
      assert(closed.postings.forall(_.starred))
      assertEquals(closed.calls.filter(_.startsWith("stop")).toList, List("stop false"))
      assertEquals((capped.postings.size, capped.calls.exists(_.startsWith("stop"))), (1, false))
      assertEquals(running.calls.filter(_.startsWith("stop")).toList, List("stop true"), "スレ立てでは使えない")
    }
  }

  test("!add は>>1の末尾に設定の変更内容に続けて足し、スレ主の機能が無効なスレではスレ主のコマンドを使わない") {
    val kit = new AuthTestKit
    val command = "!idchange\n!add 次スレ\n2行目"
    for {
      profile <- kit.clientAccount()
      session <- kit.signIn(profile)
      poster = Some(PostingUser(profile.account.id, ""))
      creation = Fake(auth = Some(session.context), user = poster, boardSettings = "BBS_DISABLE_NUSI=checked")
      _ <- creation.post("MESSAGE" -> command)()
      log = Some(creation.postings.head.log)
      owner = Fake(auth = Some(session.context), user = poster, creator = log)
      _ <- owner.post(reply("MESSAGE" -> command)*)()
      disabled = Seq(
        Fake(auth = Some(session.context), user = poster, creator = log, boardSettings = "BBS_DISABLE_NUSI=checked"),
        Fake(auth = Some(session.context), user = poster, creator = log, threadSettings = "BBS_DISABLE_NUSI=checked<>")
      )
      _ <- Future.traverse(disabled)(_.post(reply("MESSAGE" -> command)*)())
      starred = Fake(threadSettings = "BBS_DISABLE_NUSI=checked<>", caps = Map("pass" -> "管理人"))
      _ <- starred.post(reply("mail" -> "#!pass", "MESSAGE" -> "!SETTING:BBS_DISABLE_NUSI=")*)()
    } yield {
      assert(initialSettings(creation.postings.head).exists(_.contains("BBS_IDCHANGE=checked")))
      assert(!creation.calls.exists(_.startsWith("note")))
      assertEquals(
        owner.calls.filter(_.startsWith("note")).toList,
        List(
          "note<hr><font color=\"red\">※設定変更 &gt;&gt;2 BBS_IDCHANGE=checked</font> <br> ※追記 &gt;&gt;2 <br> 次スレ<br>2行目"
        )
      )
      disabled.foreach(fake => assert(!fake.calls.exists(call => call.startsWith("setting ") || call.startsWith("note"))))
      assertEquals(starred.calls.filter(_.startsWith("setting ")).toList, List("setting BBS_DISABLE_NUSI="))
    }
  }
}
