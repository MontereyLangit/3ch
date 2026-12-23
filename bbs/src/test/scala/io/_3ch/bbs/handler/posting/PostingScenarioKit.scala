package io._3ch.bbs.handler.posting

import io._3ch.bbs.domain.posting.PostingUser
import io._3ch.bbs.durable.DurableTestKit
import io._3ch.bbs.durable.DurableTestKit.Env
import io._3ch.bbs.external.web.{Request, TextEncoder}
import io._3ch.bbs.handler.{HandlerTestKit, Posting, PostingUserResolver}
import io._3ch.bbs.util.SjisEncoding
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.annotation.JSImport
import scala.scalajs.js.typedarray.{ArrayBuffer, Uint8Array}

/** 1 回の投稿シナリオの入力。extraThreads は板から決まるスレッドの他に観測するスレッド（`<板>/<key>`） */
final case class Scenario(
    name: String,
    fields: Seq[(String, String)] = Nil,
    headers: Seq[(String, String)] = Nil,
    removeHeaders: Set[String] = Set.empty,
    cf: Option[Seq[(String, String)]] = None,
    sjis: Boolean = false,
    submit: Option[String] = Some("書き込む"),
    method: String = "POST",
    random: Double = 0.5,
    user: Option[PostingUser] = None,
    setup: Env => Future[Unit] = _ => Future.unit,
    boards: Seq[String] = Seq("sample"),
    extraThreads: Seq[String] = Nil
)

/** 応答。content-type の charset に従って本文を復号した text と、元のバイト列を持つ */
final case class ProtocolResponse(status: Int, headers: Vector[(String, String)], bytes: Vector[Byte], text: String) {

  /** 名前の大文字・小文字を区別せずにヘッダを引く */
  def header(name: String): Option[String] = headers.collectFirst { case (k, v) if k.equalsIgnoreCase(name) => v }
}

/**
 * 応答だけから読み取る、専ブラから見た投稿の結果。保存の成否は表さない
 * （コピペ吸い込みは完了応答でも保存しない。内部エラーでも保存済みの場合がある）
 */
enum PostingOutcome {

  /** x-threadkey・x-resnum が付いた完了応答 */
  case CompletionResponse(threadKey: String, resNum: Int)

  /** `<!-- 2ch_X:error -->` 付きの拒否。message はマーカーを除いた本文 */
  case Rejected(message: String)

  /** どちらでもない応答 */
  case Other
}

/** Thread DO の観測値。datText は getDat() が返した文字列そのもの（末尾改行の有無を含む） */
final case class ThreadObservation(datText: String) {

  /** datText を "\n" で区切った行。末尾が改行のときの最後の空要素は含めず、空文字列は 0 行 */
  def datLines: Vector[String] = PostingScenarioKit.lines(datText)
}

/**
 * シナリオの実行結果。response が Left なら Posting.entry が例外で終わった（値は例外のメッセージ）。
 * datBefore は setup 後・実行前の dat（スレッドごと）
 */
final case class Observation(
    response: Either[String, ProtocolResponse],
    datBefore: Map[String, String],
    threads: Map[String, ThreadObservation],
    subjects: Map[String, Vector[String]],
    r2: Map[String, Option[String]]
)

/** dat の保存についての期待。応答の分類（PostingOutcome）とは独立に確かめる */
enum DatExpectation {

  /**
   * 実行前の dat の後ろに count 行だけ追記された。count = 0 は実行前後の datText の完全一致、
   * count > 0 は実行前の datText が空か改行で終わり、実行後の datText がそれで始まり、残りが改行で終わる count 行であること
   */
  case Appended(count: Int)
}

@js.native
@JSImport("node:fs", JSImport.Namespace)
private[handler] object PostingFs extends js.Object {
  def readFileSync(path: String, encoding: String): String = js.native
  def writeFileSync(path: String, data: String, encoding: String): Unit = js.native
  def existsSync(path: String): Boolean = js.native
  def mkdirSync(path: String, options: js.Dynamic): Unit = js.native
  def readdirSync(path: String): js.Array[String] = js.native
  def unlinkSync(path: String): Unit = js.native
}

@js.native
@JSImport("node:path", JSImport.Namespace)
private[handler] object PostingPath extends js.Object {
  def join(paths: String*): String = js.native
  def resolve(paths: String*): String = js.native
}

/** 固定時刻・固定乱数で Posting.entry を通し、応答と保存結果を観測するテスト支援（旧 PostingSnapshotSuite の準備と実行部分） */
object PostingScenarioKit {
  import HandlerTestKit.*

  val Now: Double = 1700000000d
  val NowKey = "1700000000"
  val ExistingKey = "1699990000"
  val OtherKey = "1699980000"

  val DefaultHeaders: Seq[(String, String)] = Seq(
    "content-type" -> "application/x-www-form-urlencoded",
    "referer" -> "https://www.3chbbs.com/test/read.cgi/sample/1/",
    "user-agent" -> "Mozilla/5.0 (TestBrowser)",
    "CF-Connecting-IP" -> "192.0.2.1"
  )
  val MonazillaUa: Seq[(String, String)] = Seq("user-agent" -> "Monazilla/1.00 (TestNavi/1.0)")
  val DefaultCf: Seq[(String, String)] = Seq("country" -> "JP", "asn" -> "2516", "region" -> "Tokyo", "city" -> "Chiyoda")
  val CreateFields: Seq[(String, String)] = Seq(
    "FROM" -> "",
    "mail" -> "",
    "MESSAGE" -> "テスト本文",
    "subject" -> "テストスレ",
    "bbs" -> "sample",
    "key" -> "",
    "time" -> "1699999000"
  )
  val ReplyFields: Seq[(String, String)] = Seq("subject" -> "", "key" -> ExistingKey, "MESSAGE" -> "返信本文")

  val ThreadSettings = "BBS_TITLE=sample＠3ch掲示板<>BBS_NONAME_NAME=名無しさん＠３ちゃんねる<>BBS_SHIKIBETSU=off<>"
  val ExistingDat = "名無しさん＠３ちゃんねる </b>(JP.ab.cd ef-0123456789abcdef)<b><><>2023/11/14(火) 19:26:40<> 最初の本文 <>既存スレ\n"
  val ExistingLog = "1<>UID: IP:192.0.2.100 AS2516-JP,Tokyo,ChiyodaDevice: UA:Mozilla/5.0\n"

  val Alice: Option[PostingUser] = Some(PostingUser("aid1", "alice"))
  val OtherClient: Seq[(String, String)] = Seq("CF-Connecting-IP" -> "192.0.2.77", "user-agent" -> "Mozilla/5.0 (OtherBrowser)")

  /** IP だけが違い、識別子は既定の投稿者と同じになる */
  val SameShikiClient: Seq[(String, String)] = Seq("CF-Connecting-IP" -> "192.0.2.78")

  /** base の値を over で上書きし、base に無いキーを後ろに足す（キーの大文字・小文字は区別しない） */
  def merge(base: Seq[(String, String)], over: Seq[(String, String)]): Seq[(String, String)] = {
    val overrides = over.toMap
    val keys = base.map(_._1.toLowerCase).toSet
    base.map((k, v) => k -> overrides.getOrElse(k, v)) ++ over.filterNot((k, _) => keys.contains(k.toLowerCase))
  }

  // ---- シナリオの組み立て ----

  /** 既定のフォームでのスレ立て */
  def create(name: String, f: Scenario => Scenario = identity): Scenario = f(Scenario(name))

  /** 既存スレ ExistingKey への返信 */
  def reply(name: String, f: Scenario => Scenario = identity): Scenario = f(Scenario(name, fields = ReplyFields, setup = existing()))

  def withFields(s: Scenario, fields: (String, String)*): Scenario = s.copy(fields = merge(s.fields, fields))

  private def sjisPercentEncode(text: String): String = sjisBytes(text).map(b => "%" + f"$b%02X").mkString

  private def encode(value: String, sjis: Boolean): String =
    if sjis then sjisPercentEncode(value) else js.URIUtils.encodeURIComponent(value)

  def makeRequest(s: Scenario): Request = {
    val headers = merge(DefaultHeaders, s.headers).filterNot((k, _) => s.removeHeaders.contains(k.toLowerCase))
    val lowered = headers.map((k, v) => k.toLowerCase -> v).toMap
    val form = merge(CreateFields, s.fields).map((k, v) => s"$k=${encode(v, s.sjis)}").mkString("&")
    val body = form + s.submit.map(v => s"&submit=${encode(v, s.sjis)}").getOrElse("")
    js.Dynamic.literal(
      url = "https://www.3ch.io/test/bbs.cgi",
      method = s.method,
      cf = js.Dictionary(s.cf.getOrElse(DefaultCf)*),
      headers = js.Dynamic.literal(get = ((name: String) => lowered.getOrElse(name.toLowerCase, null)): js.Function1[String, String]),
      arrayBuffer = (() => js.Promise.resolve[js.Any](new TextEncoder().encode(body).buffer)): js.Function0[js.Promise[js.Any]]
    ).asInstanceOf[Request]
  }

  private def resolver(s: Scenario): PostingUserResolver.Resolver = (_, _) => Future.successful(s.user)

  // ---- 準備 ----

  def seedThread(env: Env, name: String, entries: (String, js.Any)*): Future[Unit] =
    DurableTestKit.seed(env.threadInstance(name), entries*)

  /** スレ key に dat・log・settings を置き、板に key（既存スレ）と OtherKey（別スレ）を登録する */
  def existing(
      settings: String = ThreadSettings,
      dat: String = ExistingDat,
      bbs: String = "sample",
      extra: Seq[(String, js.Any)] = Nil,
      key: String = ExistingKey
  ): Env => Future[Unit] = env =>
    for {
      _ <- seedThread(env, s"$bbs/$key", (Seq[(String, js.Any)]("dat" -> dat, "log" -> ExistingLog, "settings" -> settings) ++ extra)*)
      _ <- env.board(bbs).updateThread(js.Dynamic.literal(key = key, title = "既存スレ", resNum = 1)).toFuture
      _ <- env.board(bbs).updateThread(js.Dynamic.literal(key = OtherKey, title = "別スレ", resNum = 5)).toFuture
    } yield ()

  def boardSetting(text: String, bbs: String = "sample"): Env => Future[Unit] =
    env => Future.successful(env.putR2(s"$bbs/SETTING.TXT", text))

  def r2(key: String, text: String): Env => Future[Unit] = env => Future.successful(env.putR2(key, text))

  def caps: Env => Future[Unit] = env =>
    Future.successful {
      env.putCap("weakpass", "キャップ")
      env.putCap("strongpass", "つよいキャップ★")
      env.putCap("+3470EAMAflrDvV5NQgr8kedQTI", "通常キャップ")
    }

  def all(steps: (Env => Future[Unit])*): Env => Future[Unit] = env =>
    steps.foldLeft(Future.unit)((acc, step) => acc.flatMap(_ => step(env)))

  /** 準備として at 秒に投稿処理を通し、スレ立て規制の履歴を作る */
  def priorPost(at: Double, s: Scenario): Env => Future[Unit] = env =>
    withFixedTime(at * 1000)(fut[js.Dynamic](Posting.entry(makeRequest(s), env.worker, resolver(s)))).map(_ => ())

  /** 以後の THREAD_DO.get(...) が返すスタブの method を失敗させる */
  def failThread(method: String, message: String): Env => Future[Unit] = env =>
    Future.successful {
      val worker = env.worker.asInstanceOf[js.Dynamic]
      val original = worker.THREAD_DO
      worker.THREAD_DO = js.Dynamic.literal(
        idFromName = ((name: String) => original.idFromName(name)): js.Function1[String, js.Any],
        get = ((id: js.Any) => {
          val proxy = js.Object.create(original.get(id).asInstanceOf[js.Object]).asInstanceOf[js.Dynamic]
          proxy.updateDynamic(method)((() => js.Promise.reject(new js.Error(message))): js.Function0[js.Promise[js.Any]])
          proxy
        }): js.Function1[js.Any, js.Any]
      )
    }

  def failR2Get(key: String): Env => Future[Unit] = env =>
    Future.successful {
      env.onR2Get(k => if k == key then throw js.JavaScriptException(new js.Error(s"R2 get failed: $k")))
    }

  def conflictOnR2Get(key: String): Env => Future[Unit] = env =>
    Future.successful {
      var done = false
      env.onR2Get(k => if k == key && !done then { done = true; env.replaceR2Etag(k, "etag-conflict") })
    }

  /** 準備として at 秒に ExistingKey へ返信し、連投規制の履歴を作る */
  def priorReply(at: Double, headers: Seq[(String, String)] = Nil, fields: Seq[(String, String)] = Nil): Env => Future[Unit] =
    priorPost(at, Scenario("prior", fields = merge(ReplyFields, fields), headers = headers))

  /** 準備としてスレ ExistingKey を投稿処理で立て、スレ主の情報を残す */
  def ownThread(headers: Seq[(String, String)] = Nil, user: Option[PostingUser] = None): Env => Future[Unit] =
    priorPost(Now - 10000, Scenario("prior", headers = headers, user = user))

  /** 板 924 に共通スレ key を置く */
  def globalThread(key: String): Env => Future[Unit] =
    existing(bbs = "924", key = key)

  // ---- 実行 ----

  /** 観測するスレッド（`<板>/<key>`）。板ごとに NowKey と ExistingKey、板 924 では全板共通スレのキーも見る */
  def threadNames(s: Scenario): Seq[String] =
    s.boards.flatMap(b =>
      Seq(s"$b/$NowKey", s"$b/$ExistingKey") ++
        (if b == "924" then Seq("924/9240000000", "924/9000000000", s"924/924${NowKey.drop(3)}", s"924/900${NowKey.drop(3)}")
         else Nil)
    ) ++ s.extraThreads

  /** 観測する R2 のキー */
  def r2Keys(s: Scenario): Seq[String] =
    s.boards.flatMap(b =>
      Seq(s"$b/thread/1700/subject.txt", s"$b/thread/1699/subject.txt", s"$b/thread/subject.txt") ++
        (if b == "924" then Seq("924/thread/9240/subject.txt", "924/thread/9000/subject.txt") else Nil)
    ) :+ "headline.txt"

  /**
   * 固定時刻・固定乱数のもとで setup・before・Posting.entry・after の順に実行する。
   * after には Posting.entry の応答（例外で終わったときはそのメッセージ）を渡す。after の前に R2 の get の障害注入を外す
   */
  def execute[B, A](s: Scenario)(before: Env => Future[B])(after: (Env, B, Either[String, js.Dynamic]) => Future[A]): Future[A] =
    withFixedTime(Now * 1000) {
      withRandom(s.random) {
        val env = DurableTestKit.newEnv()
        for {
          _ <- s.setup(env)
          b <- before(env)
          response <- fut[js.Dynamic](Posting.entry(makeRequest(s), env.worker, resolver(s))).transformWith {
            case scala.util.Success(res) => Future.successful(Right(res))
            case scala.util.Failure(e)   => Future.successful(Left(DurableTestKit.messageOf(e)))
          }
          _ = env.onR2Get(_ => ())
          result <- after(env, b, response)
        } yield result
      }
    }

  /** 固定時刻・固定乱数で Posting.entry を実行し、応答と保存結果を観測する */
  def run(s: Scenario): Future[Observation] = {
    val names = threadNames(s)
    execute(s) { env =>
      Future.traverse(names)(n => readDat(env, n).map(n -> _))
    } { (env, before, response) =>
      for {
        protocol <- response.fold(e => Future.successful(Left(e)), res => protocolResponse(res).map(Right(_)))
        threads <- Future.traverse(names)(n => readDat(env, n).map(dat => n -> ThreadObservation(dat)))
        subjects <- Future.traverse(s.boards)(b => env.board(b).getSubject().toFuture.map(text => b -> lines(text)))
      } yield Observation(
        response = protocol,
        datBefore = before.toMap,
        threads = threads.toMap,
        subjects = subjects.toMap,
        r2 = r2Keys(s).map(k => k -> env.r2Text(k)).toMap
      )
    }
  }

  /** "\n" で区切った行。末尾が改行のときの最後の空要素は含めず、空文字列は 0 行 */
  def lines(text: String): Vector[String] =
    if text.isEmpty then Vector.empty else text.stripSuffix("\n").split("\n", -1).toVector

  /** 引数なしの getDat()。引数を渡すと過去ログ取り込みが走るので渡さない */
  private def readDat(env: Env, name: String): Future[String] = env.threadInstance(name).getDat().toFuture

  /** 応答の status・ヘッダ（Headers の列挙順）・本文を読む。本文は content-type が Shift_JIS なら SjisEncoding で、それ以外は UTF-8 で復号する */
  def protocolResponse(res: js.Dynamic): Future[ProtocolResponse] =
    fut[ArrayBuffer](res.arrayBuffer()).map { buffer =>
      val headers = Vector.newBuilder[(String, String)]
      res.headers.forEach(((value: String, name: String) => { headers += name -> value; () }): js.Function2[String, String, Unit])
      val contentType = Option(res.headers.get("content-type").asInstanceOf[String]).getOrElse("")
      val array = new Uint8Array(buffer)
      val text = if contentType.contains("Shift_JIS") then SjisEncoding.decode(array)
      else js.Dynamic.newInstance(js.Dynamic.global.TextDecoder)("utf-8").decode(array).asInstanceOf[String]
      ProtocolResponse(res.status.asInstanceOf[Int], headers.result(), (0 until array.length).map(i => array(i).toByte).toVector, text)
    }

  /** バイト列の Base64 表現 */
  def base64(bytes: Vector[Byte]): String = {
    val array = js.Array(bytes.map(b => b & 0xff)*)
    js.Dynamic.global.Buffer.from(array).applyDynamic("toString")("base64").asInstanceOf[String]
  }

  // ---- 判定とアサーション ----

  val ErrorMarker = "<!-- 2ch_X:error -->"

  /** 応答を専ブラから見た結果に分類する。マーカーとヘッダだけを見て、HTML の他の部分には依存しない */
  def outcome(response: ProtocolResponse): PostingOutcome =
    if response.text.contains(ErrorMarker) then PostingOutcome.Rejected(response.text.replace(ErrorMarker, ""))
    else
      (response.header("x-threadkey"), response.header("x-resnum").flatMap(_.toIntOption)) match {
        case (Some(key), Some(num)) => PostingOutcome.CompletionResponse(key, num)
        case _                      => PostingOutcome.Other
      }

  /** content-length ヘッダがあり、値が response.bytes の長さと一致することを確かめる */
  def assertContentLength(response: ProtocolResponse)(using munit.Location): Unit =
    response.header("content-length") match {
      case Some(value) => munit.Assertions.assertEquals(value, response.bytes.length.toString, "content-length と実際の応答バイト数")
      case None        => munit.Assertions.fail("content-length ヘッダが無い")
    }

  /** スレッド thread の dat が期待どおり保存された（または保存されなかった）ことを、応答の分類とは別に確かめる */
  def assertDat(observation: Observation, thread: String, expected: DatExpectation)(using munit.Location): Unit = {
    val after = observation.threads.get(thread).map(_.datText).getOrElse(munit.Assertions.fail(s"$thread を観測していない"))
    val before = observation.datBefore.getOrElse(thread, "")
    expected match {
      case DatExpectation.Appended(0) =>
        munit.Assertions.assertEquals(after, before, s"$thread の dat が変わらないこと")
      case DatExpectation.Appended(count) =>
        munit.Assertions.assert(before.isEmpty || before.endsWith("\n"), s"$thread の実行前の dat が改行で終わらない")
        munit.Assertions.assert(after.startsWith(before), s"$thread の dat が実行前の dat で始まらない")
        val added = after.drop(before.length)
        munit.Assertions.assert(added.endsWith("\n"), s"$thread の追記が改行で終わらない: $added")
        munit.Assertions.assertEquals(lines(added).length, count, s"$thread に追記された行数")
    }
  }

  /** dat の 1 行を 5 つの欄（名前・メール・日付と ID・本文・題名）に分ける */
  def datFields(line: String): Vector[String] = line.split("<>", -1).toVector

  /** tests/ の親（リポジトリのルート）を探す。sbt の作業ディレクトリによらない */
  lazy val repositoryRoot: String = {
    var dir = PostingPath.resolve(".")
    var depth = 0
    while depth < 8 && !PostingFs.existsSync(PostingPath.join(dir, "tests", "golden")) do {
      dir = PostingPath.resolve(PostingPath.join(dir, ".."))
      depth += 1
    }
    dir
  }
}
