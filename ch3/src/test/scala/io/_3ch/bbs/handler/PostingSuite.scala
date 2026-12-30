package io._3ch.bbs.handler

import munit.FunSuite
import io._3ch.bbs.domain.posting.PostingUser
import io._3ch.bbs.domain.posting.moderation.ThreadCreationSettings
import io._3ch.bbs.durable.DurableTestKit
import io._3ch.bbs.durable.DurableTestKit.Env
import io._3ch.bbs.external.web.{Request, TextEncoder}
import io._3ch.bbs.hash.WebHash
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
 * 投稿パイプライン（`Posting.bbscgi`）の特性テスト (characterization tests)。
 * 「現在の実際の動作」を凍結するものであり、正しさを検証するものではない。既知の不具合
 * （docs/現行システム仕様書.md 11章、docs/既知不具合台帳.md）もそのまま凍結し、修正しない。
 */
class PostingSuite extends FunSuite {
  import HandlerTestKit.*

  private final case class Posted(res: js.Dynamic, text: String)

  /** 連投規制を外した板設定を置く。同じ投稿者が続けて書くテストで連投規制に当たらないようにする */
  private def withoutPostRate(env: Env, bbs: String = "sample", settings: String = PostingText.settingTxtDefault): Unit =
    env.putR2(s"$bbs/SETTING.TXT", settings + "BBS_FR_LEVEL=off\n")

  private def sjisPercentEncode(str: String): String =
    sjisBytes(str).map(b => "%" + f"$b%02X").mkString

  private def buildBody(fields: Seq[(String, String)], sjisMode: Boolean = false): String =
    fields.map { (k, v) => s"$k=${if sjisMode then sjisPercentEncode(v) else js.URIUtils.encodeURIComponent(v)}" }.mkString("&")

  /** JS の `{...base, ...over}` と同じ並びにする（既存のキーは位置を保って上書きし、新規のキーは末尾に置く） */
  private def merge(base: Seq[(String, String)], over: Seq[(String, String)]): Seq[(String, String)] = {
    val overrides = over.toMap
    val keys = base.map(_._1).toSet
    base.map { (k, v) => k -> overrides.getOrElse(k, v) } ++ over.filterNot((k, _) => keys.contains(k))
  }

  private def makeRequest(
      method: String = "POST",
      headers: Seq[(String, String)] = Nil,
      cf: Seq[(String, String)] = Nil,
      body: String = ""
  ): Request = {
    val lowered = headers.map((k, v) => k.toLowerCase -> v).toMap
    js.Dynamic.literal(
      url = "https://www.3ch.io/test/bbs.cgi",
      method = method,
      cf = js.Dictionary(cf*),
      headers = js.Dynamic.literal(get = ((name: String) => lowered.getOrElse(name.toLowerCase, null)): js.Function1[String, String]),
      arrayBuffer = (() => js.Promise.resolve[js.Any](new TextEncoder().encode(body).buffer)): js.Function0[js.Promise[js.Any]]
    ).asInstanceOf[Request]
  }

  private val DefaultHeaders: Seq[(String, String)] = Seq(
    "content-type" -> "application/x-www-form-urlencoded",
    "referer" -> "https://www.3chbbs.com/test/read.cgi/sample/1/",
    "user-agent" -> "Mozilla/5.0 (TestBrowser)",
    "CF-Connecting-IP" -> "192.0.2.1"
  )
  private val DefaultCf: Seq[(String, String)] = Seq("country" -> "JP", "asn" -> "2516", "region" -> "Tokyo", "city" -> "Tokyo")
  private val DefaultFields: Seq[(String, String)] = Seq(
    "FROM" -> "",
    "mail" -> "",
    "MESSAGE" -> "テスト本文",
    "subject" -> "テストスレ",
    "bbs" -> "sample",
    "key" -> "",
    "time" -> "9999999999"
  )

  private def entry(
      env: Env,
      req: Request,
      resolveUser: PostingUserResolver.Resolver = PostingUserResolver.unresolved
  ): Future[js.Dynamic] =
    fut[js.Dynamic](Posting.bbscgi(req, env.worker, resolveUser))

  /** フィールドを与えて POST リクエストを投稿エントリへ渡す。submit は既定でWebブラウザ相当(UTF-8) */
  private def post(
      env: Env,
      fields: Seq[(String, String)] = Nil,
      headers: Seq[(String, String)] = Nil,
      cf: Seq[(String, String)] = Nil,
      sjisMode: Boolean = false,
      submitText: String = "書き込む",
      user: Option[PostingUser] = None
  ): Future[Posted] = {
    val submit = if sjisMode then sjisPercentEncode(submitText) else js.URIUtils.encodeURIComponent(submitText)
    val body = buildBody(merge(DefaultFields, fields), sjisMode) + s"&submit=$submit"
    val req = makeRequest(headers = merge(DefaultHeaders, headers), cf = merge(DefaultCf, cf), body = body)
    for {
      res <- entry(env, req, (_, _) => Future.successful(user))
      body <- if header(res, "content-type").exists(_.contains("Shift_JIS")) then sjisText(res) else text(res)
    } yield Posted(res, body)
  }

  private def errorMessage(body: String): Option[String] = {
    val open = "<b>ERROR: "
    val start = body.indexOf(open)
    if start < 0 then None
    else {
      val from = start + open.length
      val end = body.indexOf("</b></font>", from)
      if end < 0 then None else Some(body.substring(from, end))
    }
  }

  private def threadKey(p: Posted): String = header(p.res, "x-threadkey").get

  test("新旧ドメインの投稿を許可しPONを応答hostに保存、偽装ホストは拒否する") {
    Future.traverse(Seq("https://www.3ch.io/", "http://www.3chbbs.com/")) { referer =>
      post(DurableTestKit.newEnv(), headers = Seq("referer" -> referer)).map { p =>
        assert(!p.text.contains("Referer is invalid."))
        val cookie = header(p.res, "set-cookie").get
        assert(cookie.contains("PON="))
        assert(!cookie.toLowerCase.contains("domain="))
      }
    }.flatMap { _ =>
      Future.traverse(Seq(
        "https://www.3ch.io.evil.example/",
        "https://www.3chbbs.com.evil.example/",
        "https://www.3ch.io:443@evil.example/"
      )) { referer =>
        post(DurableTestKit.newEnv(), headers = Seq("referer" -> referer)).map(p => assert(p.text.contains("Referer is invalid.")))
      }
    }
  }
  private def dat(env: Env, bbs: String, key: String): Future[String] = env.thread(s"$bbs/$key").getDat().toFuture
  private def fieldsOf(dat: String): Array[String] = dat.split("\n", -1)(0).split("<>", -1)

  test("スレ立て: BoardIdの制約外の板名は新規作成を拒否し、datを作らない") {
    val env = DurableTestKit.newEnv()
    for {
      posted <- withFixedTime(1700000000000d)(post(env, Seq("bbs" -> "foo_bar")))
      created <- dat(env, "foo_bar", "1700000000")
    } yield {
      assertEquals(status(posted.res), 200)
      assert(posted.text.contains("<!-- 2ch_X:error -->"))
      assertEquals(errorMessage(posted.text), Some("板の指定が不正です。<br>\nThe board directory is incorrect..."))
      assertEquals(created, "")
    }
  }

  test("スレ立て設定: 旧形式・明示RESET・既定値・不正値を検証する") {
    val parsed = ThreadCreationSettings.parse(Map(
      "BBS_THREAD_TATESUGI" -> "3/86400",
      "BBS_THREAD_TATESUGI_RESET" -> "60",
      "BBS_THREAD_JUNBAN_AS_ONLY" -> "AS2516, 0123"
    )).toOption.get
    assertEquals(parsed.limits.threadTatesugi, 3)
    assertEquals(parsed.limits.threadTatesugiResetSeconds, 60d)
    assertEquals(parsed.asOnly, Set("2516", "123"))
    assertEquals(ThreadCreationSettings.parse(Map.empty).toOption.get.limits.threadJunban, 1)
    assertEquals(ThreadCreationSettings.parse(Map.empty).toOption.get.limits.threadTatesugi, 1)
    assertEquals(ThreadCreationSettings.parse(Map.empty).toOption.get.limits.threadTatesugiResetSeconds, 3600d)
    assertEquals(ThreadCreationSettings.parse(Map.empty).toOption.get.limits.threadJunbanResetSeconds, 3600d)
    assertEquals(
      ThreadCreationSettings.parse(Map("BBS_THREAD_TATESUGI" -> "3/86400")).toOption.get.limits.threadTatesugiResetSeconds,
      86400d
    )
    List("-1", "1001", "3/no", "1/2/3", "NaN").foreach { value =>
      assert(ThreadCreationSettings.parse(Map("BBS_THREAD_TATESUGI" -> value)).isLeft)
    }
    assert(ThreadCreationSettings.parseAsOnly("2516,garbage").isLeft)
  }

  private def atSecond(second: Double)(f: => Future[Posted]): Future[Posted] = withFixedTime(second * 1000)(f)

  for (
    (label, secondHeaders, secondCf, sameTitle) <- Seq(
      ("IP", Seq("user-agent" -> "Mozilla/5.0 Other"), Seq("region" -> "Osaka"), false),
      ("タイトル", Seq("CF-Connecting-IP" -> "192.0.2.2", "user-agent" -> "Mozilla/5.0 Other"), Seq("region" -> "Osaka"), true),
      ("UA（Client Hints変更でも回避不可）", Seq("CF-Connecting-IP" -> "192.0.2.2", "sec-ch-ua" -> "changed"), Seq("region" -> "Osaka"), false),
      ("AS＋県", Seq("CF-Connecting-IP" -> "192.0.2.2", "user-agent" -> "Mozilla/5.0 Other"), Nil, false)
    )
  ) {
    test(s"スレ立て規制: 同一$label を拒否し返信は許可する") {
      val env = DurableTestKit.newEnv()
      withoutPostRate(env)
      for {
        first <- atSecond(1700000000d)(post(env, Seq("subject" -> "original")))
        rejected <-
          atSecond(1700000001d)(post(env, Seq("subject" -> (if (sameTitle) "original" else "different")), secondHeaders, secondCf))
        reply <- atSecond(1700000002d)(post(env, Seq("key" -> threadKey(first), "subject" -> "")))
        rejectedDat <- dat(env, "sample", "1700000001")
      } yield {
        assertEquals(header(first.res, "x-resnum"), Some("1"))
        assertEquals(status(rejected.res), 200)
        assert(rejected.text.contains("<!-- 2ch_X:error -->"))
        assert(!rejected.text.contains("運用情報板"))
        assertEquals(header(rejected.res, "x-resnum"), None)
        assertEquals(rejectedDat, "")
        assertEquals(header(reply.res, "x-resnum"), Some("2"))
      }
    }
  }

  test("スレ立て規制: キャップ(★)は判定されない") {
    val env = DurableTestKit.newEnv()
    env.putCap("weakpass", "キャップ")
    for {
      first <- atSecond(1700000000d)(post(env, Seq("subject" -> "original")))
      capped <- atSecond(1700000001d)(post(env, Seq("subject" -> "original", "mail" -> "#!weakpass")))
    } yield {
      assertEquals(header(first.res, "x-resnum"), Some("1"))
      assertEquals(header(capped.res, "x-resnum"), Some("1"))
    }
  }

  test("スレ立て規制: キャップ(★)のスレ立ては履歴に残らず、後続の通常スレ立てを妨げない") {
    val env = DurableTestKit.newEnv()
    env.putCap("weakpass", "キャップ")
    for {
      capped <- atSecond(1700000000d)(post(env, Seq("subject" -> "original", "mail" -> "#!weakpass")))
      normal <- atSecond(1700000001d)(post(env, Seq("subject" -> "original")))
    } yield {
      assertEquals(header(capped.res, "x-resnum"), Some("1"))
      assertEquals(header(normal.res, "x-resnum"), Some("1"))
    }
  }

  test("スレ立て規制: 設定不正でも通常キャップ・強キャップは作成できる") {
    val env = DurableTestKit.newEnv()
    env.putCap("weakpass", "キャップ")
    env.putCap("strongpass", "つよいキャップ★")
    env.putR2("sample/SETTING.TXT", "BBS_THREAD_TATESUGI=invalid\n")
    for {
      weak <- atSecond(1700000000d)(post(env, Seq("mail" -> "#!weakpass")))
      strong <- atSecond(1700000001d)(post(env, Seq("mail" -> "#!strongpass")))
      normal <- atSecond(1700000002d)(post(env))
    } yield {
      assertEquals(header(weak.res, "x-resnum"), Some("1"))
      assertEquals(header(strong.res, "x-resnum"), Some("1"))
      assert(normal.text.contains("<!-- 2ch_X:error -->"))
    }
  }

  test("スレ立て規制: 名前欄の★や誤ったキャップパスワードでは回避できない") {
    val env = DurableTestKit.newEnv()
    env.putCap("weakpass", "キャップ")
    for {
      first <- atSecond(1700000000d)(post(env, Seq("subject" -> "original")))
      fakeName <- atSecond(1700000001d)(post(env, Seq("subject" -> "original", "FROM" -> "偽 ★")))
      wrongPass <- atSecond(1700000002d)(post(env, Seq("subject" -> "original", "mail" -> "#!wrongpass")))
    } yield {
      assertEquals(header(first.res, "x-resnum"), Some("1"))
      assert(fakeName.text.contains("<!-- 2ch_X:error -->"))
      assert(wrongPass.text.contains("<!-- 2ch_X:error -->"))
    }
  }

  test("スレ立て: キャップでもBoardIdの制約外の板名は新規作成を拒否する") {
    val env = DurableTestKit.newEnv()
    env.putCap("weakpass", "キャップ")
    for {
      posted <- atSecond(1700000000d)(post(env, Seq("bbs" -> "foo_bar", "mail" -> "#!weakpass")))
      created <- dat(env, "foo_bar", "1700000000")
    } yield {
      assertEquals(errorMessage(posted.text), Some("板の指定が不正です。<br>\nThe board directory is incorrect..."))
      assertEquals(created, "")
    }
  }

  test("スレ立て規制: RESET経過後は同一IPとUAでも再度作成できる") {
    val env = DurableTestKit.newEnv()
    withoutPostRate(env, settings = "BBS_THREAD_TATESUGI_RESET=2\nBBS_THREAD_JUNBAN_RESET=2\n")
    for {
      first <- atSecond(1700000000d)(post(env))
      next <- atSecond(1700000003d)(post(env))
    } yield {
      assertEquals(header(first.res, "x-resnum"), Some("1"))
      assertEquals(header(next.res, "x-resnum"), Some("1"))
    }
  }

  test("スレ立て規制: 同じ国内ASでも県が異なり他の識別情報も異なれば許可する") {
    val env = DurableTestKit.newEnv()
    for {
      first <- atSecond(1700000000d)(post(env))
      next <- atSecond(1700000001d)(post(
        env,
        Seq("subject" -> "other"),
        Seq("CF-Connecting-IP" -> "192.0.2.2", "user-agent" -> "Mozilla/5.0 Other"),
        Seq("region" -> "Osaka")
      ))
    } yield {
      assertEquals(header(first.res, "x-resnum"), Some("1"))
      assertEquals(header(next.res, "x-resnum"), Some("1"))
    }
  }

  test("スレ立て規制: IPv6の圧縮・大文字表記を変えても同じIPとして拒否する") {
    val env = DurableTestKit.newEnv()
    env.putR2("sample/SETTING.TXT", "BBS_THREAD_JUNBAN=0\n")
    for {
      first <- atSecond(1700000000d)(post(env, headers = Seq("CF-Connecting-IP" -> "2001:DB8:0:0:0:0:0:1")))
      next <- atSecond(1700000001d)(post(env, Seq("subject" -> "other"), Seq("CF-Connecting-IP" -> "2001:db8::1")))
    } yield {
      assertEquals(header(first.res, "x-resnum"), Some("1"))
      assert(next.text.contains("<!-- 2ch_X:error -->"))
    }
  }

  test("スレ立て規制: 海外は国とASが異なっても同一広域グループ") {
    val env = DurableTestKit.newEnv()
    for {
      first <- atSecond(1700000000d)(post(env, cf = Seq("country" -> "US")))
      next <- atSecond(1700000001d)(post(
        env,
        Seq("subject" -> "other"),
        Seq("CF-Connecting-IP" -> "192.0.2.2", "user-agent" -> "Mozilla/5.0 Other"),
        Seq("country" -> "GB", "asn" -> "123")
      ))
    } yield {
      assertEquals(header(first.res, "x-resnum"), Some("1"))
      assert(next.text.contains("<!-- 2ch_X:error -->"))
    }
  }

  test("スレ立て規制: 指定ASは国内の県をまたいで拒否する") {
    val env = DurableTestKit.newEnv()
    env.putR2("sample/SETTING.TXT", "BBS_THREAD_JUNBAN_AS_ONLY=2516\n")
    for {
      first <- atSecond(1700000000d)(post(env))
      next <- atSecond(1700000001d)(post(
        env,
        Seq("subject" -> "other"),
        Seq("CF-Connecting-IP" -> "192.0.2.2", "user-agent" -> "Mozilla/5.0 Other"),
        Seq("region" -> "Osaka")
      ))
    } yield {
      assertEquals(header(first.res, "x-resnum"), Some("1"))
      assert(next.text.contains("<!-- 2ch_X:error -->"))
    }
  }

  test("スレ立て規制: 設定不正は作成を拒否するが既存スレへの返信は妨げない") {
    val env = DurableTestKit.newEnv()
    withoutPostRate(env)
    for {
      first <- atSecond(1700000000d)(post(env))
      _ = withoutPostRate(env, settings = "BBS_THREAD_TATESUGI=invalid\n")
      next <- atSecond(1700000001d)(post(env))
      reply <- atSecond(1700000002d)(post(env, Seq("key" -> threadKey(first))))
    } yield {
      assert(next.text.contains("<!-- 2ch_X:error -->"))
      assertEquals(header(reply.res, "x-resnum"), Some("2"))
    }
  }

  test("スレ立て規制: 設定キーの前後空白は管理画面と同じく無視する") {
    val env = DurableTestKit.newEnv()
    withoutPostRate(env, settings = " BBS_THREAD_TATESUGI =0\n BBS_THREAD_JUNBAN =0\n")
    for {
      first <- atSecond(1700000000d)(post(env))
      next <- atSecond(1700000001d)(post(env))
    } yield {
      assertEquals(header(first.res, "x-resnum"), Some("1"))
      assertEquals(header(next.res, "x-resnum"), Some("1"))
    }
  }

  test("スレ立て設定: 値は最初の=以降の全体、重複キーは前後空白によらず後勝ちで読む") {
    assert(ThreadCreationSettings.parseText("BBS_THREAD_TATESUGI=0=invalid\n").isLeft)
    assertEquals(
      ThreadCreationSettings.parseText("BBS_THREAD_TATESUGI=invalid\r\n BBS_THREAD_TATESUGI =0\r\n").map(_.limits.threadTatesugi),
      Right(0)
    )
    assert(ThreadCreationSettings.parseText(" BBS_THREAD_TATESUGI =0\nBBS_THREAD_TATESUGI=invalid\n").isLeft)
  }

  test("スレ立て規制: 値に=を含む不正設定は管理画面と同じく作成を拒否する") {
    val env = DurableTestKit.newEnv()
    env.putR2("sample/SETTING.TXT", "BBS_THREAD_TATESUGI=0=invalid\n")
    atSecond(1700000000d)(post(env)).map { posted =>
      assert(posted.text.contains("<!-- 2ch_X:error -->"))
      assertEquals(header(posted.res, "x-resnum"), None)
    }
  }

  /** スレ立て（既定フィールド＋`fields`）を投稿し、`sample` 板の先頭行の `<>` 区切りフィールドを返す */
  private def firstRow(env: Env, fields: (String, String)*): Future[Array[String]] =
    for {
      p <- post(env, fields)
      d <- dat(env, "sample", threadKey(p))
    } yield fieldsOf(d)

  // ==================== 1. checkRequest ====================

  test("checkRequest: POSTでない場合は最初にエラーになる") {
    val env = DurableTestKit.newEnv()
    val req = makeRequest(method = "GET", headers = DefaultHeaders, cf = DefaultCf, body = "a=b")
    for {
      res <- entry(env, req)
      body <- text(res)
    } yield {
      assertEquals(status(res), 200)
      assertEquals(errorMessage(body), Some("POST メソッドを使ってください。<br>\nRecieve GET METHOD"))
    }
  }

  test("checkRequest: Content-Typeが不正な場合のエラー") {
    val env = DurableTestKit.newEnv()
    post(env, headers = Seq("content-type" -> "text/plain")).map { p =>
      assertEquals(status(p.res), 200)
      assertEquals(errorMessage(p.text), Some("送信された内容が破損しています。->text/plain<br>\nBroken request body. "))
    }
  }

  test("KB-24: checkRequest: Refererが不正な場合のエラー（メッセージ自体にERROR:が含まれ二重表示になる既知の癖）") {
    val env = DurableTestKit.newEnv()
    post(env, headers = Seq("referer" -> "https://evil.example.com/")).map { p =>
      assertEquals(status(p.res), 200)
      // dispError に渡す文字列そのものが "ERROR: " から始まっているため、respondError が付ける
      // "ERROR: " と重複して "ERROR: ERROR: ..." になる。これは仕様書には明記されていない実装上の癖。
      assertEquals(errorMessage(p.text), Some("ERROR: あなた騙されてますよ？->https://evil.example.com/<br>\nReferer is invalid."))
    }
  }

  test("checkRequest: ローカル開発用の Referer は 127.0.0.1:8787 と 8788 を許可し、他のポートは拒否する") {
    val accepted = List("http://127.0.0.1:8787/", "http://127.0.0.1:8788/sample/")
    Future.traverse(accepted)(referer => post(DurableTestKit.newEnv(), headers = Seq("referer" -> referer))).flatMap { results =>
      results.foreach(p => assertEquals(header(p.res, "x-resnum"), Some("1")))
      post(DurableTestKit.newEnv(), headers = Seq("referer" -> "http://127.0.0.1:8789/")).map { p =>
        assertEquals(errorMessage(p.text), Some("ERROR: あなた騙されてますよ？->http://127.0.0.1:8789/<br>\nReferer is invalid."))
      }
    }
  }

  test("KB-24: checkRequest: UserAgentが7バイト未満の場合のエラー（同様に二重ERROR:）") {
    val env = DurableTestKit.newEnv()
    post(env, headers = Seq("user-agent" -> "abc")).map { p =>
      assertEquals(errorMessage(p.text), Some("ERROR: ブラウザ変ですよん。(ua)<br>UserAgent: abc<br>\nUserAgent is invalid."))
    }
  }

  test("checkRequest: UserAgentが384バイトを超える場合のエラー") {
    val env = DurableTestKit.newEnv()
    val ua = "a" * 385
    post(env, headers = Seq("user-agent" -> ua)).map { p =>
      assertEquals(errorMessage(p.text), Some(s"ERROR: ブラウザ変ですよん。(ua)<br>UserAgent: $ua<br>\nUserAgent is invalid."))
    }
  }

  test("checkRequest: UserAgentに非ASCII文字が含まれる場合のエラー") {
    val env = DurableTestKit.newEnv()
    val ua = "Mozilla/5.0 日本語UA"
    post(env, headers = Seq("user-agent" -> ua)).map { p =>
      assertEquals(errorMessage(p.text), Some(s"ERROR: ブラウザ変ですよん。(ua)<br>UserAgent: $ua<br>\nUserAgent is invalid."))
    }
  }

  test("checkRequest: client-ipヘッダがあると簡易Proxyチェックで拒否される") {
    val env = DurableTestKit.newEnv()
    post(env, headers = Seq("client-ip" -> "1.2.3.4")).map { p =>
      assertEquals(errorMessage(p.text), Some("変な情報が送られて来ました。<br>Client_IP: 1.2.3.4"))
    }
  }

  test("checkRequest: 複数の不正が同時にあってもソースコード上の記述順で最初のチェックが勝つ") {
    val env = DurableTestKit.newEnv()
    // POST以外、Content-Typeの不正、Refererの不正、UAの不正、client-ip を同時に混在させ、methodの判定が最優先されることを確認する
    val req = makeRequest(
      method = "GET",
      headers =
        Seq("content-type" -> "text/plain", "referer" -> "https://evil.example.com/", "user-agent" -> "x", "client-ip" -> "9.9.9.9"),
      cf = DefaultCf,
      body = buildBody(Seq(
        "FROM" -> "",
        "mail" -> "",
        "MESSAGE" -> "x",
        "subject" -> "x",
        "bbs" -> "sample",
        "key" -> "",
        "time" -> "1",
        "submit" -> "書き込む"
      ))
    )
    for {
      res <- entry(env, req)
      body <- text(res)
    } yield assertEquals(errorMessage(body), Some("POST メソッドを使ってください。<br>\nRecieve GET METHOD"))
  }

  // ==================== 2. エラー時のレスポンス形式 ====================

  test("エラーレスポンスはHTTP 200で返り、<!-- 2ch_X:error --> マーカーとERROR:表記を含む（専ブラ互換のための仕様）") {
    val env = DurableTestKit.newEnv()
    post(env, Seq("MESSAGE" -> "")).map { p =>
      assertEquals(status(p.res), 200)
      assertEquals(header(p.res, "content-type"), Some("text/html;charset=UTF-8"))
      assert(p.text.contains("<!-- 2ch_X:error -->"))
      assertEquals(errorMessage(p.text), Some("本文がありません！"))
    }
  }

  // ==================== 3. 成功時のレスポンス形式 ====================

  test("成功レスポンスはHTTP 200でx-threadkey/x-resnumヘッダとmeta refreshを含む") {
    val env = DurableTestKit.newEnv()
    post(env, Seq("FROM" -> "nm", "mail" -> "ml", "MESSAGE" -> "hello", "subject" -> "sb")).map { p =>
      assertEquals(status(p.res), 200)
      assertEquals(header(p.res, "content-type"), Some("text/html;charset=UTF-8"))
      val key = threadKey(p)
      assert(key.nonEmpty && key.forall(_.isDigit), key)
      assertEquals(header(p.res, "x-resnum"), Some("1"))
      // Preserve the refresh target and delay across React attribute formatting.
      assert(p.text.contains(s"""content="5;URL=/test/read.cgi/sample/$key/""""))
      assert(p.text.contains("http-equiv=\"refresh\""))
    }
  }

  // ==================== 4. dat行フォーマット ====================

  test("dat行フォーマット: スレ立て(>>1)は<>5フィールド、本文前後に半角スペース、末尾フィールドにスレタイ") {
    // 識別子は現在時刻に依存するため時刻を固定し、文字クラス・長さだけでなく実測した
    // 具体的な文字列そのもの(ハッシュ値込み)を検証する。文字クラスチェックだけでは、ハッシュの
    // 入力順序・ソルト・時刻窓が変わる移植ミスを検知できない。
    // また、mailに""(空文字)を渡すとKB-10(メール欄は常に空)の検証にならない
    // (「メールを保存する実装」でも空入力なら偶然一致してしまう)ため、あえて非空の'sage'を渡す。
    // さらに行数だけを数えるとdat全体の末尾改行の有無や余分な空行の混入を検知できないため、
    // dat文字列全体を(末尾改行込みで)厳密に比較する。
    withFixedTime(1700000000d * 1000) {
      val env = DurableTestKit.newEnv()
      for {
        p <- post(env, Seq("FROM" -> "名前太郎", "mail" -> "sage", "MESSAGE" -> "テスト本文", "subject" -> "たておき"))
        key = threadKey(p)
        _ = assertEquals(key, "1700000000")
        d <- dat(env, "sample", key)
      } yield {
        // 実測値(salt='test-salt-12345', IP=192.0.2.1, asn=2516, country=JP, region=Tokyo, city=Tokyo,
        // unixtime=1700000000固定)。末尾の改行1つも含めdat全体を厳密一致させる。
        assertEquals(
          d,
          "名前太郎 </b>(JP.Tw.oT wA-4bf50373e5a55843)<b> </b>(主)<b><><>2023/11/15(水) 07:13:20<> テスト本文 <>たておき\n"
        )
        val fields = d.stripSuffix("\n").split("<>", -1)
        assertEquals(fields.length, 5)
        assertEquals(fields(1), "") // メールは常に空(KB-10)。mail='sage'という非空入力でも保存されない。
      }
    }
  }

  test("dat行フォーマット: 返信(>>2)はメールと5番目フィールド(タイトル)が空") {
    // ここでもmailに非空の'sage'を渡し、KB-10(メール欄は常に空)がたまたま空入力で一致している
    // だけではないことを検証する。dat全体を末尾改行込みで厳密一致させ、余分な空行や
    // 改行の欠落も検知できるようにする。
    withFixedTime(1700000000d * 1000) {
      val env = DurableTestKit.newEnv()
      withoutPostRate(env)
      for {
        p1 <- post(env, Seq("subject" -> "たておき2"))
        key = threadKey(p1)
        p2 <- post(env, Seq("key" -> key, "subject" -> "", "mail" -> "sage", "MESSAGE" -> "2番目の返信"))
        _ = assertEquals(header(p2.res, "x-resnum"), Some("2"))
        d <- dat(env, "sample", key)
      } yield {
        // 実測値。同じIPからの返信なので名前欄の末尾に (主) が付く。1行目・2行目とも末尾に改行が1つずつ入り、2行目のメール欄(fields[1])とタイトル欄
        // (fields[4])はどちらも空文字になる。
        assertEquals(
          d,
          "名無しさん＠３ちゃんねる </b>(JP.Tw.oT wA-4bf50373e5a55843)<b> </b>(主)<b><><>2023/11/15(水) 07:13:20<> テスト本文 <>たておき2\n" +
            "名無しさん＠３ちゃんねる </b>(JP.Tw.oT wA-4bf50373e5a55843)<b> </b>(主)<b><><>2023/11/15(水) 07:13:20<> 2番目の返信 <>\n"
        )
        val lines = d.stripSuffix("\n").split("\n", -1)
        assertEquals(lines.length, 2)
        val fields = lines(1).split("<>", -1)
        assertEquals(fields.length, 5)
        assertEquals(fields(1), "") // メール欄は常に空(KB-10)。mail='sage'という非空入力でも保存されない。
        assertEquals(fields(3), " 2番目の返信 ")
        assertEquals(fields(4), "") // 2レス目以降はタイトルなし
      }
    }
  }

  // ==================== 5. readForm: 文字コード判定・サニタイズ ====================

  test("readForm: submit=書のUTF-8バイト列が無いと専ブラ(Monazilla)以外はSJIS扱いにされ拒否される") {
    val env = DurableTestKit.newEnv()
    val expected =
      "書き込みボタンを押忍べし<br>2ch専用ブラウザからの書き込みでこのエラーが出た場合、お使いの専用ブラウザはMonazilla/1.00で始まるUserAgentを使用していません。<br>認証時の問題などもありますので、2ch専用ブラウザではMonazilla/1.00で始まるUserAgentを使用してください。<br>(Monazilla/1.00以外のUserAgentでsubmit=%E6%9B%B8…でない場合にこのエラーが出ます。)<br>\n&apos;Submit&apos; must require &apos;書&apos; with Web browser&apos;s post."
    // このエラー画面自体はSJISでエンコードされるため、生バイトから復号して比較する。
    val req = makeRequest(
      headers = merge(DefaultHeaders, Seq("user-agent" -> "Mozilla/5.0 NotMona")),
      cf = DefaultCf,
      body = buildBody(
        Seq("FROM" -> "", "mail" -> "", "MESSAGE" -> "x", "subject" -> "x", "bbs" -> "sample", "key" -> "", "time" -> "9999999999"),
        sjisMode = true
      ) + "&submit=" + sjisPercentEncode("書き込む")
    )
    for {
      res <- entry(env, req)
      decoded <- sjisText(res)
    } yield {
      assert(decoded.contains("ＥＲＲＯＲ！"))
      assert(decoded.contains(expected))
    }
  }

  test("readForm: Monazilla + Shift_JISエンコードされたPOSTは正しく復号される") {
    val env = DurableTestKit.newEnv()
    for {
      p <- post(
        env,
        Seq("FROM" -> "名無し", "MESSAGE" -> "日本語の本文です", "subject" -> "SJISテスト"),
        headers = Seq("user-agent" -> "Monazilla/1.00"),
        sjisMode = true,
        submitText = "書き込む"
      )
      _ = assertEquals(header(p.res, "x-resnum"), Some("1"))
      d <- dat(env, "sample", threadKey(p))
    } yield assert(d.contains(" 日本語の本文です "))
  }

  test("readForm: HTML特殊文字のエスケープ (& \" < > ')") {
    val env = DurableTestKit.newEnv()
    firstRow(env, "FROM" -> "a&b\"c<d>e'f", "MESSAGE" -> "msg&<>\"'", "subject" -> "esc").map { fields =>
      assertEquals(fields(0).split(" </b>", -1)(0), "a&amp;b&quot;c&lt;d&gt;e&apos;f")
      assertEquals(fields(3), " msg&amp;&lt;&gt;&quot;&apos; ")
    }
  }

  test("readForm: タブは半角スペースに、制御文字は除去される") {
    val env = DurableTestKit.newEnv()
    firstRow(env, "MESSAGE" -> "a\tb\u0001\u0002c", "subject" -> "tabtest").map { fields =>
      assertEquals(fields(3), " a bc ") // タブは半角スペースになり、\x01\x02は除去される
    }
  }

  test("readForm: ★→☆, ◆→◇, ＃→#の偽キャップ・偽トリップ変換") {
    val env = DurableTestKit.newEnv()
    firstRow(env, "FROM" -> "★fake◆trip＃hash", "MESSAGE" -> "x", "subject" -> "sub2").map { fields =>
      // FROM先頭が "☆fake◇trip" になり、"＃hash" 以降はトリップキーとして捨てられる
      assert(fields(0).startsWith("☆fake◇trip </b>("), fields(0))
      assert(!fields(0).contains("hash"), fields(0))
    }
  }

  // ==================== 6. <br>整形の既知バグ ====================

  test("KB-03: 既知の不具合: MESSAGE.replace(\"<br>\",\" <br> \")は最初の1箇所のみ整形される（複数行本文で凍結）") {
    val env = DurableTestKit.newEnv()
    firstRow(env, "FROM" -> "名前太郎", "MESSAGE" -> "1行目\n2行目\n3行目", "subject" -> "brbug").map { fields =>
      // 本来なら全ての<br>前後にスペースが入るべきだが、String.prototype.replaceが第1引数に文字列(非グローバル正規表現)を
      // 渡されているため最初の1箇所しか置換されない。2つ目以降の<br>は前後スペース無しのまま凍結する。
      assertEquals(fields(3), " 1行目 <br> 2行目<br>3行目 ")
    }
  }

  // ==================== 7. checkFieldSize ====================

  test("checkFieldSize: subject/name/mailの文字数上限エラー") {
    val env = DurableTestKit.newEnv()
    for {
      subject <- post(env, Seq("subject" -> ("あ" * 65)))
      _ = assertEquals(errorMessage(subject.text), Some("サブジェクトが長すぎます！(65/64)"))
      from <- post(env, Seq("FROM" -> ("あ" * 65), "subject" -> "x"))
      _ = assertEquals(errorMessage(from.text), Some("名前が長すぎます！(65/64)"))
      mail <- post(env, Seq("mail" -> ("a" * 65), "subject" -> "x"))
      _ = assertEquals(errorMessage(mail.text), Some("メールアドレスが長すぎます！(65/64)"))
    } yield ()
  }

  test("checkFieldSize: >>2以降の本文は4096文字まで、超えるとエラー") {
    val env = DurableTestKit.newEnv()
    for {
      p <- post(env, Seq("subject" -> "msgcap"))
      over <- post(env, Seq("key" -> threadKey(p), "subject" -> "", "MESSAGE" -> ("a" * 4097)))
    } yield assertEquals(errorMessage(over.text), Some("本文が長すぎます！(4097/4096)"))
  }

  test("checkFieldSize: >>1の本文は65536文字まで拡張される（4097文字以上でも>>1なら通る）") {
    for {
      t1 <- post(DurableTestKit.newEnv(), Seq("bbs" -> "boardone", "subject" -> "bigmsg1", "MESSAGE" -> ("a" * 65536)))
      _ = assert(!t1.text.contains("ERROR"))
      t2 <- post(DurableTestKit.newEnv(), Seq("bbs" -> "boardtwo", "subject" -> "bigmsg2", "MESSAGE" -> ("a" * 65537)))
    } yield assertEquals(errorMessage(t2.text), Some("本文が長すぎます！(65537/65536)"))
  }

  test("checkFieldSize: 行数チェックは>>2以降のみ適用される (BBS_LINE_NUMBER=30のとき<br>分割数60まで許可)") {
    val env = DurableTestKit.newEnv()
    withoutPostRate(env)
    val ok = (0 until 60).map(i => s"l$i").mkString("\n") // 59個の<br> -> split長60
    val bad = (0 until 61).map(i => s"l$i").mkString("\n") // 60個の<br> -> split長61
    for {
      p <- post(env, Seq("subject" -> "linecap"))
      key = threadKey(p)
      tOk <- post(env, Seq("key" -> key, "subject" -> "", "MESSAGE" -> ok))
      _ = assert(!tOk.text.contains("ERROR"))
      tBad <- post(env, Seq("key" -> key, "subject" -> "", "MESSAGE" -> bad))
      _ = assertEquals(errorMessage(tBad.text), Some("改行が多すぎます！(61/60)"))
      // >>1(スレ立て)では行数チェック自体が適用されない
      tNewThreadManyLines <- post(env, Seq("bbs" -> "linecapboard", "subject" -> "linecapnew", "MESSAGE" -> bad))
    } yield assert(!tNewThreadManyLines.text.contains("ERROR"))
  }

  test("checkFieldSize: 名無し補完は板設定BBS_NONAME_NAME、無ければ既定値") {
    val env = DurableTestKit.newEnv()
    for {
      r1 <- post(env, Seq("FROM" -> "", "subject" -> "defaultnoname"))
      dat1 <- dat(env, "sample", threadKey(r1))
      _ = assert(fieldsOf(dat1)(0).startsWith("名無しさん＠３ちゃんねる "))
      _ = env.putR2("sample2/SETTING.TXT", "BBS_NONAME_NAME=カスタム名無し\n")
      r2 <- post(env, Seq("bbs" -> "sample2", "FROM" -> "", "subject" -> "customnoname"))
      dat2 <- dat(env, "sample2", threadKey(r2))
    } yield assert(fieldsOf(dat2)(0).startsWith("カスタム名無し "))
  }

  // ==================== 8. トリップ廃止 ====================

  test("トリップ廃止: 名前#キー は名前だけが残り、キーは保存されない") {
    firstRow(DurableTestKit.newEnv(), "FROM" -> "名前#abcdefghijklmnop", "subject" -> "triptest1").map { fields =>
      assert(fields(0).startsWith("名前 </b>("), fields(0))
      assert(!fields(0).contains("abcdefghijklmnop") && !fields(0).contains("◆"), fields(0))
    }
  }

  test("トリップ廃止: 全角＃のキーも捨てられる") {
    firstRow(DurableTestKit.newEnv(), "FROM" -> "名前＃secretkey", "subject" -> "triptest2").map { fields =>
      assert(fields(0).startsWith("名前 </b>("), fields(0))
      assert(!fields(0).contains("secretkey"), fields(0))
    }
  }

  test("トリップ廃止: #+16桁16進数も捨てられる") {
    firstRow(DurableTestKit.newEnv(), "FROM" -> "名前##0123456789abcdef", "subject" -> "triptest3").map { fields =>
      assert(fields(0).startsWith("名前 </b>("), fields(0))
      assert(!fields(0).contains("0123456789abcdef"), fields(0))
    }
  }

  test("トリップ廃止: キーが1023バイトを超えてもエラーにならず捨てられる") {
    for {
      p <- post(DurableTestKit.newEnv(), Seq("FROM" -> ("名前#" + "a" * 1024), "subject" -> "triptest5"))
      _ = assertEquals(errorMessage(p.text), None)
    } yield assertEquals(header(p.res, "x-resnum"), Some("1"))
  }

  // ==================== 9. processCap ====================

  test("processCap: 旧仕様(!接頭辞)の弱キャップは \"ハンドル ★\" になり、識別ID:★になる") {
    val env = DurableTestKit.newEnv()
    env.putCap("weakpass", "ワイズハンドル")
    firstRow(env, "mail" -> "#!weakpass", "FROM" -> "", "subject" -> "captest1").map { fields =>
      assertEquals(fields(0), "ワイズハンドル ★ </b>(★)<b>")
      assert(!fields(2).contains("ID"), fields(2))
    }
  }

  test("processCap: 名前を入れていると \"名前＠ハンドル ★\" になる") {
    val env = DurableTestKit.newEnv()
    env.putCap("weakpass2", "ハンドル２")
    firstRow(env, "mail" -> "#!weakpass2", "FROM" -> "名前です", "subject" -> "captest2").map { fields =>
      assertEquals(fields(0), "名前です＠ハンドル２ ★ </b>(★)<b>")
    }
  }

  test("processCap: 末尾★の強キャップはcheckFieldSizeの文字数制限をバイパスする") {
    val env = DurableTestKit.newEnv()
    env.putCap("strongpass", "つよいてすと★")
    val longName = "a" * 100 // 既定のBBS_NAME_COUNT(64)を超える
    for {
      p <- post(env, Seq("mail" -> "#!strongpass", "FROM" -> longName, "subject" -> "captest3"))
      _ = assert(!p.text.contains("ERROR"))
      d <- dat(env, "sample", threadKey(p))
    } yield assertEquals(fieldsOf(d)(0), s"$longName＠つよいてすと ★ </b>(★)<b>")
  }

  test("processCap: mail欄の＃(全角)も#に変換されキャップとして認識される") {
    val env = DurableTestKit.newEnv()
    env.putCap("weakpass3", "ゼンカクハンドル")
    firstRow(env, "mail" -> "＃!weakpass3", "FROM" -> "", "subject" -> "captest4").map { fields =>
      assert(fields(0).startsWith("ゼンカクハンドル ★ "), fields(0))
    }
  }

  // これまでのキャップの例はすべて旧仕様(!接頭辞)の弱キャップだった。!が無い通常パス
  // (SHA-1(SHA-256(pass+SHA-256(salt)))を27文字に切り詰めてKVキーにする)は一度も通っておらず、
  // このロジックを移植で丸ごと落とした/間違えた場合でもテストが検知できなかった。
  test("processCap: !接頭辞が無い通常パスは SHA-1(SHA-256(pass+SHA-256(salt))) の先頭27文字がKVキーになる") {
    val env = DurableTestKit.newEnv()
    val rawPass = "mynormalpass"
    // salt='test-salt-12345' の下で sha1Base64(sha256hex(rawPass + sha256hex(salt))) (27文字)。
    for {
      saltHash <- WebHash.hash("SHA-256", "test-salt-12345").toFuture
      capHash <- WebHash.hash("SHA-256", rawPass + saltHash).toFuture
      capPass <- WebHash.sha1Base64(capHash).toFuture
      _ = assertEquals(capPass.length, 27)
      _ = env.putCap(capPass, "通常キャップハンドル")
      env2 = DurableTestKit.newEnv()
      _ = env2.putCap(capPass, "通常キャップハンドル")
      fields <- firstRow(env, "mail" -> ("#" + rawPass), "FROM" -> "", "subject" -> "capnormal")
      _ = assertEquals(fields(0), "通常キャップハンドル ★ </b>(★)<b>")
      _ = assert(!fields(2).contains("ID"), fields(2))
      // rawPassが1文字でも違えばKVキーも変わり、キャップとして認識されないことも合わせて確認する
      // (通常パスが本当にハッシュ計算を行っていることの反証)。
      fields2 <- firstRow(env2, "mail" -> ("#" + rawPass + "x"), "FROM" -> "", "subject" -> "capnormal2")
    } yield assert(!fields2(0).contains("通常キャップハンドル"), fields2(0))
  }

  // ==================== 10. ID・識別ID生成 ====================

  test("日付欄にIDは付かず、日付だけになる") {
    withFixedTime(1700000000d * 1000) {
      firstRow(DurableTestKit.newEnv(), "subject" -> "idfreetest").map { fields =>
        assertEquals(fields(2), "2023/11/15(水) 07:13:20")
        assertEquals(fields(4), "idfreetest") // スレタイにも[ID:...★]が付かない
      }
    }
  }

  test("BBS_ID/BBS_ID_LV は読まれず、日付欄は変わらない") {
    val env = DurableTestKit.newEnv()
    env.putR2("sample/SETTING.TXT", "BBS_ID=siberia\nBBS_ID_LV=checked\n")
    withFixedTime(1700000000d * 1000) {
      firstRow(env, "subject" -> "idsettingignored").map { fields =>
        assertEquals(fields(2), "2023/11/15(水) 07:13:20")
      }
    }
  }

  test("makeIdAndShikibetuId: BBS_ID_SHIKIBETSU=d では識別IDは空文字だが、名前欄には空の\" </b>()<b>\"が残る（既知の癖）") {
    val env = DurableTestKit.newEnv()
    env.putR2("sample/SETTING.TXT", "BBS_ID_SHIKIBETSU=d\n")
    firstRow(env, "subject" -> "iddtest").map { fields =>
      assertEquals(fields(0), "名無しさん＠３ちゃんねる </b>()<b> </b>(主)<b>")
    }
  }

  test("makeShikibetsu: 同じ入力(AS・地域・UA・時刻窓)なら同じ識別IDが再現される（決定性）、かつ実測した具体的な値と一致する") {
    // 単純な「2回実行して一致するか」だけの比較では、ハッシュの入力順序やソルト、時刻窓の取り方が
    // 違う実装(同じ入力に対して決定論的でありさえすれば良い実装)でも通ってしまい、移植の検証に
    // ならない。時刻を固定し、実測した具体的な文字列と一致することまで確認する。
    // また、時刻を固定しない元のテストは、2回のpostがBBS_ID_RESETの日付境界を跨ぐと
    // (滅多に起きないが)IDが変わってしまい、テストがフレーキーになる問題があった。
    withFixedTime(1700000000d * 1000) {
      val headers = Seq("CF-Connecting-IP" -> "203.0.113.9")
      val cf = Seq("country" -> "US", "asn" -> "999", "region" -> "CA", "city" -> "LA")
      for {
        f1 <- firstRowWith(DurableTestKit.newEnv(), Seq("subject" -> "dettest1", "FROM" -> "samename"), headers, cf)
        f2 <- firstRowWith(DurableTestKit.newEnv(), Seq("subject" -> "dettest2", "FROM" -> "samename"), headers, cf)
      } yield {
        assertEquals(f1(0), f2(0)) // 名前欄(識別ID込み)が一致
        // 実測値(salt='test-salt-12345', asn=999, country=US, region=CA, city=LA,
        // unixtime=1700000000固定)。
        assertEquals(f1(0), "samename </b>(US.9E.K6 oL-4bf50373e5a55843)<b> </b>(主)<b>")
      }
    }
  }

  private def firstRowWith(
      env: Env,
      fields: Seq[(String, String)],
      headers: Seq[(String, String)],
      cf: Seq[(String, String)],
      bbs: String = "sample"
  ): Future[Array[String]] =
    for {
      p <- post(env, fields, headers, cf)
      d <- dat(env, bbs, threadKey(p))
    } yield fieldsOf(d)

  test("makeShikibetsu: BBS_ID_RESETの日付境界(JST)を1秒跨ぐと識別IDが変わる") {
    // BBS_ID_RESET(既定86400秒)による時刻窓は Math.floor((unixtime+32400)/BBS_ID_RESET) で計算され、
    // 32400(=9時間, JSTオフセット)が加算されるためJST日付境界で切り替わる。
    // unixtime ≡ 54000 (mod 86400) が窓の切り替わり瞬間で、その1秒前(1699973999)と(1699974000)を比較する。
    // 板名・スレキーは BoardId（英数字16文字以内）・ThreadKey（9〜10桁）の制約内に収める。
    def at(t: Long): Future[Array[String]] =
      withFixedTime(t.toDouble * 1000) {
        val bbs = s"bb$t"
        firstRowWith(DurableTestKit.newEnv(), Seq("FROM" -> "boundary", "subject" -> "boundarytest", "bbs" -> bbs), Nil, Nil, bbs)
      }
    for {
      before <- at(1699973999L)
      after <- at(1699974000L)
    } yield {
      // 実測値。窓が変わるため、識別ID(地域/AS由来ハッシュ)が変化する。
      assertEquals(before(0), "boundary </b>(JP.Qn.GW xr-bb2f33323f65d785)<b> </b>(主)<b>")
      assertEquals(after(0), "boundary </b>(JP.c3.rK gL-a3e7001d7faa5a50)<b> </b>(主)<b>")
      assertNotEquals(before(0), after(0))
    }
  }

  test("makeShikibetsu: BBS_ID_GROUP/BBS_ID_RESETを明示指定した場合の実測値") {
    // BBS_ID_GROUPが空の場合はbbs名がグループとして使われるが、明示指定すると板名の代わりに使われる。
    // BBS_ID_RESETも既定の86400(1日)から変更できる。両方を明示指定した場合の実際の出力値を固定する。
    withFixedTime(1700000000d * 1000) {
      val env = DurableTestKit.newEnv()
      env.putR2("idsettingsboard/SETTING.TXT", "BBS_ID_GROUP=customgroup\nBBS_ID_RESET=3600\n")
      firstRowWith(
        env,
        Seq("FROM" -> "settingstest", "subject" -> "settingstest", "bbs" -> "idsettingsboard"),
        Nil,
        Nil,
        "idsettingsboard"
      ).map { fields =>
        // 実測値(BBS_ID_GROUP=customgroup, BBS_ID_RESET=3600, unixtime=1700000000固定)。
        assertEquals(fields(0), "settingstest </b>(JP.DF.Qa TU-2f375863c0fe791c)<b> </b>(主)<b>")
      }
    }
  }

  // ==================== 12. !id・!no・スレ主表示 ====================

  private val Alice = Some(PostingUser("aid1", "alice"))
  private val OtherHeaders = Seq("CF-Connecting-IP" -> "192.0.2.2", "user-agent" -> "Mozilla/5.0 Other")
  private val OtherCf = Seq("region" -> "Osaka", "city" -> "Osaka")
  private val Shiki = "(JP.Tw.oT wA-4bf50373e5a55843)"

  /** 識別子(Shiki)の実測値は時刻に依存するため、時刻を固定して実行する */
  private def fixed[A](body: => Future[A]): Future[A] = withFixedTime(1700000000d * 1000)(body)

  private def nameOf(d: String, n: Int): String = d.split("\n", -1)(n - 1).split("<>", -1)(0)

  private def firstRowAs(env: Env, user: Option[PostingUser], fields: (String, String)*): Future[Array[String]] =
    for {
      p <- post(env, fields, user = user)
      d <- dat(env, "sample", threadKey(p))
    } yield fieldsOf(d)

  /** スレを立て、返信し、返信行(>>2)の名前欄を返す。`before` は返信の直前に実行する */
  private def replyName(
      env: Env,
      create: Seq[(String, String)] = Nil,
      createHeaders: Seq[(String, String)] = Nil,
      createUser: Option[PostingUser] = None,
      before: String => Future[Unit] = _ => Future.unit,
      reply: Seq[(String, String)] = Nil,
      replyHeaders: Seq[(String, String)] = Nil,
      replyCf: Seq[(String, String)] = Nil,
      replyUser: Option[PostingUser] = None
  ): Future[String] = {
    withoutPostRate(env)
    for {
      p1 <- post(env, merge(Seq("subject" -> "nusi"), create), createHeaders, user = createUser)
      key = threadKey(p1)
      _ <- before(key)
      p2 <- post(env, merge(Seq("key" -> key, "subject" -> "", "MESSAGE" -> "返信"), reply), replyHeaders, replyCf, user = replyUser)
      _ = assertEquals(errorMessage(p2.text), None)
      d <- dat(env, "sample", key)
    } yield nameOf(d, 2)
  }

  test("!id: 未認証では取り除くだけで何も付けない") {
    fixed(firstRow(DurableTestKit.newEnv(), "FROM" -> "名前 !id", "subject" -> "idcmd1")).map { fields =>
      assertEquals(fields(0), s"名前 </b>$Shiki<b> </b>(主)<b>")
    }
  }

  test("!id: 認証済なら名前の直後・識別子の前に </b>(@ユーザーID)<b> が付く") {
    fixed(firstRowAs(DurableTestKit.newEnv(), Alice, "FROM" -> "名前!id", "subject" -> "idcmd2")).map { fields =>
      assertEquals(fields(0), s"名前 </b>(@alice)<b> </b>$Shiki<b> </b>(主)<b>")
    }
  }

  test("!id: フォームのshowidが空でなければ !id と同じ扱い、空なら付かない") {
    for {
      on <- fixed(firstRowAs(DurableTestKit.newEnv(), Alice, "FROM" -> "名前", "showid" -> "on", "subject" -> "idcmd3"))
      off <- fixed(firstRowAs(DurableTestKit.newEnv(), Alice, "FROM" -> "名前", "showid" -> "", "subject" -> "idcmd3b"))
    } yield {
      assertEquals(on(0), s"名前 </b>(@alice)<b> </b>$Shiki<b> </b>(主)<b>")
      assertEquals(off(0), s"名前 </b>$Shiki<b> </b>(主)<b>")
    }
  }

  test("!id: 表示IDはHTMLエスケープされる") {
    firstRowAs(DurableTestKit.newEnv(), Some(PostingUser("aid2", "<b>\"x\"&'")), "FROM" -> "名前!id", "subject" -> "idcmd4").map { fields =>
      assert(fields(0).startsWith("名前 </b>(@&lt;b&gt;&quot;x&quot;&amp;&apos;)<b> "), fields(0))
    }
  }

  test("!id: キャップ投稿では付かない") {
    val env = DurableTestKit.newEnv()
    env.putCap("idcap", "キャップ")
    firstRowAs(env, Alice, "mail" -> "#!idcap", "FROM" -> "!id", "subject" -> "idcmd5").map { fields =>
      assertEquals(fields(0), "キャップ ★ </b>(★)<b>")
    }
  }

  test("!id: 直後が英数字・_ なら対象外（!idol は名前に残る）") {
    fixed(firstRowAs(DurableTestKit.newEnv(), Alice, "FROM" -> "!idol !id_x", "subject" -> "idcmd6")).map { fields =>
      assertEquals(fields(0), s"!idol !id_x </b>$Shiki<b> </b>(主)<b>")
    }
  }

  test("!id: BBS_NAME_COUNT の検査は付ける前の名前で行う") {
    val env = DurableTestKit.newEnv()
    env.putR2("sample/SETTING.TXT", "BBS_NAME_COUNT=5\n")
    for {
      p <- post(env, Seq("FROM" -> "12345!id", "subject" -> "idcmd7"), user = Alice)
      _ = assertEquals(errorMessage(p.text), None)
      d <- dat(env, "sample", threadKey(p))
    } yield assert(fieldsOf(d)(0).startsWith("12345 </b>(@alice)<b> "), fieldsOf(d)(0))
  }

  test("!no: 常に取り除かれる") {
    fixed(firstRow(DurableTestKit.newEnv(), "FROM" -> "名前!no", "subject" -> "nocmd1")).map { fields =>
      assertEquals(fields(0), s"名前 </b>$Shiki<b>")
    }
  }

  test("主: 同じIP・同じ識別子の返信には (主) が付く") {
    fixed(replyName(DurableTestKit.newEnv())).map { name =>
      assertEquals(name, s"名無しさん＠３ちゃんねる </b>$Shiki<b> </b>(主)<b>")
    }
  }

  test("主: IPが違っても識別子が同じなら (主) が付く") {
    fixed(replyName(DurableTestKit.newEnv(), replyHeaders = Seq("CF-Connecting-IP" -> "192.0.2.2"))).map { name =>
      assertEquals(name, s"名無しさん＠３ちゃんねる </b>$Shiki<b> </b>(主)<b>")
    }
  }

  test("主: IPも識別子も違うがユーザーIDが同じなら (主) が付く") {
    fixed(replyName(DurableTestKit.newEnv(), createUser = Alice, replyUser = Alice, replyHeaders = OtherHeaders, replyCf = OtherCf)).map {
      name =>
        assert(name.endsWith("<b> </b>(主)<b>"), name)
        assert(!name.contains(Shiki), name)
    }
  }

  test("主: 識別子もユーザーIDも違うが同じIPなら (主) が付く") {
    fixed(replyName(DurableTestKit.newEnv(), replyHeaders = Seq("user-agent" -> "Mozilla/5.0 Other"), replyCf = OtherCf)).map { name =>
      assert(name.endsWith("<b> </b>(主)<b>"), name)
      assert(!name.contains(Shiki), name)
    }
  }

  test("主: 何も一致しなければ付かない") {
    fixed(replyName(
      DurableTestKit.newEnv(),
      createUser = Alice,
      replyUser = Some(PostingUser("aid9", "bob")),
      replyHeaders = OtherHeaders,
      replyCf = OtherCf
    )).map { name =>
      assert(!name.contains("(主)"), name)
    }
  }

  test("主: IPv6は先頭4ブロック(/64)が同じなら (主) が付く") {
    fixed(replyName(
      DurableTestKit.newEnv(),
      createHeaders = Seq("CF-Connecting-IP" -> "2001:db8:85a3:0:1111:2222:3333:4444", "user-agent" -> "Mozilla/5.0 First"),
      replyHeaders = Seq("CF-Connecting-IP" -> "2001:DB8:85A3::9", "user-agent" -> "Mozilla/5.0 Other"),
      replyCf = OtherCf
    )).map { name =>
      assert(name.endsWith("<b> </b>(主)<b>"), name)
    }
  }

  test("主: !no があれば付かず、!no も dat に残らない") {
    fixed(replyName(DurableTestKit.newEnv(), reply = Seq("FROM" -> "名前!no"))).map { name =>
      assertEquals(name, s"名前 </b>$Shiki<b>")
    }
  }

  test("主: >>1 でも !no があれば付かず、!no は dat に残らない") {
    fixed(firstRow(DurableTestKit.newEnv(), "FROM" -> "名前!no", "subject" -> "nofirst")).map { fields =>
      assertEquals(fields(0), s"名前 </b>$Shiki<b>")
    }
  }

  test("主: >>1 でも板のBBS_DISABLE_NUSI=checkedなら付かない") {
    val env = DurableTestKit.newEnv()
    env.putR2("sample/SETTING.TXT", "BBS_DISABLE_NUSI=checked\n")
    fixed(firstRow(env, "subject" -> "disablefirst")).map { fields =>
      assert(!fields(0).contains("(主)"), fields(0))
    }
  }

  test("主: 板のBBS_DISABLE_NUSI=checkedなら付かない（スレ設定が空でも板設定を見る）") {
    val env = DurableTestKit.newEnv()
    fixed(replyName(env, before = _ => Future.successful(withoutPostRate(env, settings = "BBS_DISABLE_NUSI=checked\n")))).map { name =>
      assert(!name.contains("(主)"), name)
    }
  }

  test("主: スレ設定のBBS_DISABLE_NUSI=checkedなら付かない") {
    val env = DurableTestKit.newEnv()
    fixed(replyName(env, before = key => env.thread(s"sample/$key").setSettings("BBS_DISABLE_NUSI=checked").toFuture)).map { name =>
      assert(!name.contains("(主)"), name)
    }
  }

  test("主: キャップの返信には付かない") {
    val env = DurableTestKit.newEnv()
    env.putCap("nusicap", "キャップ")
    fixed(replyName(env, reply = Seq("mail" -> "#!nusicap"))).map { name =>
      assertEquals(name, "キャップ ★ </b>(★)<b>")
    }
  }

  test("主: キャップが立てたスレにはownerが保存されず、同じIPの返信にも付かない") {
    val env = DurableTestKit.newEnv()
    env.putCap("nusicap2", "キャップ")
    fixed(for {
      p1 <- post(env, Seq("subject" -> "capthread", "mail" -> "#!nusicap2"))
      key = threadKey(p1)
      owner <- env.thread(s"sample/$key").getOwner().toFuture
      _ = assert(owner == null || js.isUndefined(owner), "capのスレはownerを保存しない")
      _ <- post(env, Seq("key" -> key, "subject" -> "", "MESSAGE" -> "返信"))
      d <- dat(env, "sample", key)
    } yield assert(!nameOf(d, 2).contains("(主)"), nameOf(d, 2)))
  }

  test("主: >>1 にも付き、ownerにはIP・アカウントのハッシュと識別子が保存される") {
    val env = DurableTestKit.newEnv()
    fixed(for {
      p1 <- post(env, Seq("subject" -> "ownerstore"), user = Alice)
      key = threadKey(p1)
      d <- dat(env, "sample", key)
      owner <- env.thread(s"sample/$key").getOwner().toFuture
    } yield {
      assert(nameOf(d, 1).endsWith("<b> </b>(主)<b>"), nameOf(d, 1))
      val o = owner.asInstanceOf[js.Dynamic]
      assertEquals(o.shikibetsu.asInstanceOf[String], "JP.Tw.oT wA-4bf50373e5a55843")
      assertEquals(o.ip.asInstanceOf[String].length, 64)
      assertEquals(o.account.asInstanceOf[String].length, 64)
      assert(!o.ip.asInstanceOf[String].contains("192.0.2.1"))
    })
  }

  test("主: 未認証のスレ立てではaccountが空で保存される") {
    val env = DurableTestKit.newEnv()
    fixed(for {
      p1 <- post(env, Seq("subject" -> "ownerstore2"))
      owner <- env.thread(s"sample/${threadKey(p1)}").getOwner().toFuture
    } yield assertEquals(owner.asInstanceOf[js.Dynamic].account.asInstanceOf[String], ""))
  }

  test("主: ownerが無い既存スレには付かない") {
    val env = DurableTestKit.newEnv()
    fixed(replyName(env, before = key => env.threadInstance(s"sample/$key").state.storage.delete("owner").toFuture.map(_ => ()))).map {
      name =>
        assert(!name.contains("(主)"), name)
    }
  }

  // ==================== 11. 特殊ルーティング ====================

  test("特殊ルーティング: !newthread コマンドで9始まりkeyからスレ立てに変換される") {
    val env = DurableTestKit.newEnv()
    for {
      p <- post(env, Seq("bbs" -> "sample", "key" -> "9", "subject" -> "", "MESSAGE" -> "!newthread議題ですね\n本文本文"))
      _ = assertEquals(header(p.res, "x-resnum"), Some("1"))
      d <- dat(env, "sample", threadKey(p))
    } yield {
      val fields = fieldsOf(d)
      assertEquals(fields(3), " 本文本文 ") // 題名直後の改行は本文に残さない
      assertEquals(fields(4), "議題ですね")
    }
  }

  test("特殊ルーティング: !newthread は CRLF・CR・参照の改行や Shift_JIS の専ブラからでも題名直後の改行を除き、空行は残す") {
    // スレ立て規制を避けるため、投稿ごとに環境を分ける
    def created(message: String, sjisMode: Boolean = false): Future[String] = {
      val env = DurableTestKit.newEnv()
      val headers = if sjisMode then Seq("user-agent" -> "Monazilla/1.00") else Nil
      for {
        p <- post(env, Seq("key" -> "9", "subject" -> "", "MESSAGE" -> message), headers = headers, sjisMode = sjisMode)
        d <- dat(env, "sample", threadKey(p))
      } yield fieldsOf(d)(3)
    }
    for {
      crlf <- created("!newthread題名\r\n本文")
      cr <- created("!newthread題名\r本文")
      references <- Seq("&#10;", "&#13;&#10;", "&#x0D;&#x0A;", "&#13;\n").foldLeft(Future.successful(Seq.empty[String])) { (done, text) =>
        done.flatMap(acc => created(s"!newthread題名${text}本文").map(acc :+ _))
      }
      sjisReference <- created("!newthread題名&#13;&#10;本文", sjisMode = true)
      sjis <- created("!newthread題名\n本文", sjisMode = true)
      blank <- created("!newthread題名\n\n本文")
    } yield {
      assertEquals(crlf, " 本文 ")
      assertEquals(cr, " 本文 ")
      references.foreach(assertEquals(_, " 本文 "))
      assertEquals(sjisReference, " 本文 ")
      assertEquals(sjis, " 本文 ")
      assertEquals(blank, "  <br> 本文 ") // 2 つ目の改行は残る（dat では <br> の前後に空白が付く）
    }
  }

  test("使えない数値文字参照は、!newthread・スレ立て・返信とも、Web・専ブラのどちらでも拒否し、何も書かない") {
    val message = "本文に使えない文字参照（&amp;#…;）が含まれています。取り除いてから書き込んでください。"
    def rejected(sjisMode: Boolean, key: String, body: String): Future[Unit] = {
      val env = DurableTestKit.newEnv()
      val headers = if sjisMode then Seq("user-agent" -> "Monazilla/1.00") else Nil
      val clue = s"$sjisMode $key $body"
      def stored(): Future[(String, String, String, Option[String])] = for {
        thread <- dat(env, "sample", "1700000000")
        other <- dat(env, "sample", "1700000100")
        subject <- env.board("sample").getSubject().toFuture
      } yield (thread, other, subject, env.r2Text("headline.txt"))
      for {
        _ <- atSecond(1700000000d)(post(env))
        before <- stored()
        p <- atSecond(1700000100d)(post(env, Seq("key" -> key, "MESSAGE" -> body), headers = headers, sjisMode = sjisMode))
        after <- stored()
      } yield {
        assert(before._1.contains("テスト本文"), clue)
        assertEquals(status(p.res), 200, clue)
        assert(p.text.contains("<!-- 2ch_X:error -->"), clue)
        assertEquals(errorMessage(p.text), Some(message), clue)
        assertEquals(after, before, clue)
      }
    }
    val cases = for {
      sjisMode <- Seq(false, true)
      (key, body) <- Seq(
        "9" -> "!newthread題&#11;名\n本文",
        "9" -> "!newthread題名\n本&#x2028;文",
        "" -> "a&#133;b",
        "1700000000" -> "a&#xD800;b"
      )
    } yield (sjisMode, key, body)
    // 時刻を固定する間に他の投稿を重ねないよう、1 件ずつ送る
    cases.foldLeft(Future.unit) { case (done, (sjisMode, key, body)) => done.flatMap(_ => rejected(sjisMode, key, body)) }
  }

  test("使えない数値文字参照の拒否画面に、メール欄のキャップのパスワードを出さない") {
    Future.traverse(for {
      sjisMode <- Seq(false, true)
      mail <- Seq("#!weakpass", "sage#!weakpass", "sage＃!weakpass")
    } yield (sjisMode, mail)) { (sjisMode, mail) =>
      val headers = if sjisMode then Seq("user-agent" -> "Monazilla/1.00") else Nil
      post(DurableTestKit.newEnv(), Seq("mail" -> mail, "MESSAGE" -> "a&#11;b"), headers = headers, sjisMode = sjisMode).map { p =>
        assert(errorMessage(p.text).exists(_.contains("使えない文字参照")), mail)
        assert(p.text.contains("E-mail： " + mail.takeWhile(c => c != '#' && c != '＃') + "<"), p.text)
        assert(!p.text.contains("weakpass"), mail)
      }
    }.map(_ => ())
  }

  test("特殊ルーティング: !newthread の題名直後が改行 1 つだけなら「本文がありません！」で、スレは立たない") {
    def rejected(message: String): Future[Unit] = {
      val env = DurableTestKit.newEnv()
      for {
        p <- atSecond(1700000000d)(post(env, Seq("key" -> "9", "subject" -> "", "MESSAGE" -> message)))
        d <- dat(env, "sample", "1700000000")
      } yield {
        assertEquals(errorMessage(p.text), Some("本文がありません！"), message)
        assertEquals(d, "", message)
      }
    }
    for {
      _ <- rejected("!newthread題名\n")
      _ <- rejected("!newthread題名\r\n")
      _ <- rejected("!newthread題名&#13;&#10;")
    } yield ()
  }

  test("特殊ルーティング: !newthread の題名直後の改行が 2 つなら 1 つ残り、本文が空とみなされずスレが立つ") {
    val env = DurableTestKit.newEnv()
    for {
      p <- atSecond(1700000000d)(post(env, Seq("key" -> "9", "subject" -> "", "MESSAGE" -> "!newthread題名\n\n")))
      d <- dat(env, "sample", "1700000000")
    } yield {
      assertEquals(header(p.res, "x-threadkey"), Some("1700000000"))
      assertEquals(fieldsOf(d)(3), "  <br>  ")
    }
  }

  test("特殊ルーティング: 9 で始まらないスレへの返信の !newthread は変換せず、改行も除かずに普通のレスにする") {
    val env = DurableTestKit.newEnv()
    for {
      created <- atSecond(1700000000d)(post(env, Seq("subject" -> "通常スレ", "MESSAGE" -> "本文")))
      key = header(created.res, "x-threadkey").get
      reply <- atSecond(1700000100d)(post(env, Seq("key" -> key, "subject" -> "", "MESSAGE" -> "!newthread題名\n本文")))
      d <- dat(env, "sample", key)
    } yield {
      assert(!key.startsWith("9"), key)
      assertEquals(header(reply.res, "x-resnum"), Some("2"))
      assertEquals(d.split("\n").lift(1).map(_.split("<>", -1)(3)), Some(" !newthread題名 <br> 本文 "))
    }
  }

  test("特殊ルーティング: ★でない投稿者も 924 始まりのキーへの返信の !newthread で投稿先の板に通常スレを立てられる") {
    val env = DurableTestKit.newEnv()
    env.putCap("weakpass", "キャップ")
    for {
      seeded <- atSecond(1600000000d)(post(env, Seq("subject" -> "共通スレ", "mail" -> "#!weakpass", "MESSAGE" -> "!924 本文")))
      sourceKey = header(seeded.res, "x-threadkey").get
      before <- dat(env, "924", sourceKey)
      p <- atSecond(1700000000d)(post(env, Seq("bbs" -> "sample", "key" -> sourceKey, "subject" -> "", "MESSAGE" -> "!newthread題名\n本文")))
      d <- dat(env, "sample", "1700000000")
      after <- dat(env, "924", sourceKey)
    } yield {
      assert(sourceKey.startsWith("924"), sourceKey)
      assert(before.nonEmpty)
      assertEquals(header(p.res, "x-threadkey"), Some("1700000000"))
      assertEquals(fieldsOf(d)(3), " 本文 ")
      assertEquals(fieldsOf(d)(4), "題名")
      assertEquals(after, before) // 元スレにはレスを付けない
    }
  }

  test("特殊ルーティング: !newthread の 2 行目の !924 / !900 は★なら共通スレを立て、★以外は拒否して dat を作らない") {
    def check(prefix: String): Future[Unit] = {
      val env = DurableTestKit.newEnv()
      env.putCap("weakpass", "キャップ")
      val key = prefix + "0000000"
      val fields = Seq("key" -> "9", "subject" -> "", "MESSAGE" -> s"!newthread共通スレ\n!$prefix 本文")
      for {
        denied <- atSecond(1700000000d)(post(env, fields))
        none <- dat(env, "924", key)
        capped <- atSecond(1700000000d)(post(env, fields :+ ("mail" -> "#!weakpass")))
        d <- dat(env, "924", key)
      } yield {
        assertEquals(errorMessage(denied.text), Some(PostingText.globalThreadCreateCapOnly), prefix)
        assertEquals(none, "", prefix)
        assertEquals(header(capped.res, "x-threadkey"), Some(key), prefix)
        assertEquals(fieldsOf(d)(3), " 本文 ", prefix)
        assert(fieldsOf(d)(4).startsWith("共通スレ"), fieldsOf(d)(4))
      }
    }
    for {
      _ <- check("924")
      _ <- check("900")
    } yield ()
  }

  test("特殊ルーティング: keyが924または900始まりだと板名が強制的に\"924\"へ書き換えられる") {
    val env = DurableTestKit.newEnv()
    env.putCap("weakpass", "キャップ")
    for {
      open <- post(env, Seq("bbs" -> "othername", "key" -> "9000000005", "subject" -> ""))
      capOnly <- post(env, Seq("bbs" -> "othername", "key" -> "9240000005", "subject" -> "", "mail" -> "#!weakpass"))
    } yield {
      // 投稿されたbbs="othername"は無視され、"924"板のスレッドとして扱われるため該当スレ無しエラーのパスに"924"が現れる
      assertEquals(errorMessage(open.text), Some("該当するスレッドがありません。924/thread/9000/9000000005.cgi"))
      assertEquals(errorMessage(capOnly.text), Some("該当するスレッドがありません。924/thread/9240/9240000005.cgi"))
    }
  }

  test("特殊ルーティング: 禁止された板名は拒否される") {
    val env = DurableTestKit.newEnv()
    List("", "test", "js", "css", "html", "images").foldLeft(Future.unit) { (acc, bbs) =>
      acc.flatMap { _ =>
        post(env, Seq("bbs" -> bbs, "key" -> "", "subject" -> "x")).map { p =>
          assertEquals(errorMessage(p.text), Some("板の指定が不正です。<br>\nThe board directory is incorrect..."), s"""bbs="$bbs"""")
        }
      }
    }
  }

  // ==================== 11b. 全板共通スレ (docs/global-thread.md) ====================

  private def subjectOf(env: Env, bbs: String): Future[String] = env.board(bbs).getSubject().toFuture

  test("全板共通スレ: ★が本文先頭の!924でスレ立てすると、キー先頭3桁が924になり板924に保存される") {
    val env = DurableTestKit.newEnv()
    env.putCap("weakpass", "キャップ")
    for {
      p <- atSecond(1700000000d)(post(env, Seq("bbs" -> "sample", "subject" -> "共通スレ", "mail" -> "#!weakpass", "MESSAGE" -> "!924\n本文")))
      d <- dat(env, "924", "9240000000")
      own <- dat(env, "sample", "1700000000")
      global <- subjectOf(env, "924")
      sample <- subjectOf(env, "sample")
    } yield {
      assertEquals(header(p.res, "x-resnum"), Some("1"))
      assertEquals(header(p.res, "x-threadkey"), Some("9240000000"))
      val fields = fieldsOf(d)
      assertEquals(fields(3), " 本文 ") // 命令と直後の改行は本文から取り除かれる
      assert(fields(4).startsWith("共通スレ"), fields(4))
      assertEquals(own, "")
      assert(global.startsWith("9240000000.dat<>共通スレ"), global)
      assertEquals(sample, "")
    }
  }

  test("全板共通スレ: !900 はキー先頭3桁が900になる") {
    val env = DurableTestKit.newEnv()
    env.putCap("weakpass", "キャップ")
    for {
      p <- atSecond(1700000000d)(post(env, Seq("subject" -> "共通スレ", "mail" -> "#!weakpass", "MESSAGE" -> "!900 本文")))
      d <- dat(env, "924", "9000000000")
    } yield {
      assertEquals(header(p.res, "x-threadkey"), Some("9000000000"))
      assertEquals(fieldsOf(d)(3), " 本文 ")
    }
  }

  test("全板共通スレ: ★以外が !924 / !900 でスレ立てすると拒否され、datは作られない") {
    val env = DurableTestKit.newEnv()
    for {
      a <- atSecond(1700000000d)(post(env, Seq("subject" -> "共通スレ", "MESSAGE" -> "!924 本文")))
      b <- atSecond(1700000000d)(post(env, Seq("subject" -> "共通スレ", "MESSAGE" -> "!900 本文")))
      d1 <- dat(env, "924", "9240000000")
      d2 <- dat(env, "924", "9000000000")
      own <- dat(env, "sample", "1700000000")
    } yield {
      assertEquals(errorMessage(a.text), Some(PostingText.globalThreadCreateCapOnly))
      assertEquals(errorMessage(b.text), Some(PostingText.globalThreadCreateCapOnly))
      assertEquals(d1, "")
      assertEquals(d2, "")
      assertEquals(own, "")
    }
  }

  test("全板共通スレ: 命令だけで本文が無ければ「本文がありません！」") {
    val env = DurableTestKit.newEnv()
    env.putCap("weakpass", "キャップ")
    post(env, Seq("subject" -> "共通スレ", "mail" -> "#!weakpass", "MESSAGE" -> "!924\n")).map { p =>
      assertEquals(errorMessage(p.text), Some("本文がありません！"))
    }
  }

  test("全板共通スレ: !9240 のように数字が続くものは命令にならず通常のスレ立てになる") {
    val env = DurableTestKit.newEnv()
    for {
      p <- atSecond(1700000000d)(post(env, Seq("subject" -> "ふつう", "MESSAGE" -> "!9240 本文")))
      d <- dat(env, "sample", "1700000000")
    } yield {
      assertEquals(header(p.res, "x-threadkey"), Some("1700000000"))
      assertEquals(fieldsOf(d)(3), " !9240 本文 ")
    }
  }

  test("全板共通スレ: 924スレは★のみ書き込め、★以外は拒否される") {
    val env = DurableTestKit.newEnv()
    env.putCap("weakpass", "キャップ")
    for {
      created <- atSecond(1700000000d)(post(env, Seq("subject" -> "共通スレ", "mail" -> "#!weakpass", "MESSAGE" -> "!924 本文")))
      key = threadKey(created)
      denied <- post(env, Seq("bbs" -> "sample", "key" -> key, "subject" -> "", "MESSAGE" -> "レス"))
      allowed <- post(env, Seq("bbs" -> "sample", "key" -> key, "subject" -> "", "MESSAGE" -> "レス", "mail" -> "#!weakpass"))
      d <- dat(env, "924", key)
    } yield {
      assertEquals(errorMessage(denied.text), Some(PostingText.globalThreadCapOnly))
      assertEquals(header(allowed.res, "x-resnum"), Some("2"))
      assertEquals(d.split("\n", -1).count(_.nonEmpty), 2)
    }
  }

  test("全板共通スレ: 900スレは誰でも書き込め、どの板のURLから投稿しても板924のスレに追記される") {
    val env = DurableTestKit.newEnv()
    withoutPostRate(env, bbs = "924")
    env.putCap("weakpass", "キャップ")
    for {
      created <- atSecond(1700000000d)(post(env, Seq("subject" -> "共通スレ", "mail" -> "#!weakpass", "MESSAGE" -> "!900 本文")))
      key = threadKey(created)
      first <- post(env, Seq("bbs" -> "sample", "key" -> key, "subject" -> "", "MESSAGE" -> "レス1"))
      second <- post(env, Seq("bbs" -> "othername", "key" -> key, "subject" -> "", "MESSAGE" -> "レス2"))
      d <- dat(env, "924", key)
      global <- subjectOf(env, "924")
    } yield {
      assertEquals(header(first.res, "x-resnum"), Some("2"))
      assertEquals(header(second.res, "x-resnum"), Some("3"))
      assertEquals(d.split("\n", -1).count(_.nonEmpty), 3)
      assert(global.startsWith(s"$key.dat<>共通スレ"), global)
      assert(global.contains("(3)"), global)
    }
  }

  test("特殊ルーティング: `-` `_` を含む・17文字以上の板名は返信でも拒否される") {
    val env = DurableTestKit.newEnv()
    List("bad-name", "bad_name", "a" * 17).foldLeft(Future.unit) { (acc, bbs) =>
      acc.flatMap { _ =>
        post(env, Seq("bbs" -> bbs, "key" -> "1800000001", "MESSAGE" -> "返信")).map { p =>
          assertEquals(errorMessage(p.text), Some("板の指定が不正です。<br>\nThe board directory is incorrect..."), s"""bbs="$bbs"""")
        }
      }
    }
  }

  // ==================== 12. スレッド上限 ====================

  test("既知の不具合: dat行数が1000以上で拒否されるため実質999レスで書き込み不能になる") {
    val env = DurableTestKit.newEnv()
    withoutPostRate(env)
    def loop(key: String, i: Int, last: Option[String]): Future[(Option[String], Option[String])] =
      if i > 1001 then Future.successful((last, None))
      else
        post(env, Seq("key" -> key, "subject" -> "", "MESSAGE" -> s"res$i")).flatMap { p =>
          header(p.res, "x-resnum").filter(_.nonEmpty) match {
            case Some(n) => loop(key, i + 1, Some(n))
            case None    => Future.successful((last, Some(p.text)))
          }
        }
    for {
      p <- post(env, Seq("subject" -> "capthread"))
      (lastResnum, failureText) <- loop(threadKey(p), 2, None)
    } yield {
      assertEquals(lastResnum, Some("999")) // 1000レス目で拒否されるため実際は999レスで打ち止め
      assertEquals(failureText.flatMap(errorMessage), Some("このスレッドは1000を超えたのでもう書けません。"))
    }
  }

  // ==================== 13. R2条件付きput(updateSubback)の実際のAPI形状 ====================

  test("KB-25: updateSubback: onlyIf.doesNotExistは実際のR2Conditionalに存在せず無視されるため、初回作成時の重複防止ガードが効かない") {
    val env = DurableTestKit.newEnv()
    // これから立てるスレのキー(=現在unixtime)のprefixを先読みし、そこにすでに"他者の書き込み"が
    // あったことにする。updateSubback は subbackObj===null(=このprefixでの初回作成)の時、
    // onlyIf.doesNotExist を使って「まだ無ければ作る」つもりで put しているが、実際のR2はこの
    // プロパティを認識せず無条件putになるため、既存の内容があっても構わず上書きしてしまう。
    val nowPrefix = math.floor(js.Date.now() / 1000).toLong.toString.take(4)
    val subbackFile = s"sample/thread/$nowPrefix/subject.txt"
    val kakologFile = "sample/thread/subject.txt"
    env.putR2Raw(subbackFile, "foreign-writer-was-here\n", "etag-foreign")
    env.putR2Raw(kakologFile, "foreign-kakolog\n", "etag-foreign-kakolog")
    post(env, Seq("subject" -> "firstpost")).map { p =>
      // 実際にonlyIf.doesNotExistが機能していれば「既にファイルがある」と判定されエラーになるはずだが、
      // 現行仕様はエラーにならず、そのまま上書きに成功してしまう。
      assertEquals(status(p.res), 200)
      assertEquals(errorMessage(p.text), None)
      assertEquals(header(p.res, "x-resnum"), Some("1"))
      // 上書きされ、"foreign-writer-was-here" は跡形もなく消えている。
      assert(!env.r2Text(subbackFile).get.contains("foreign-writer-was-here"))
      assert(env.r2Text(subbackFile).get.contains("firstpost"))
    }
  }

  test("updateSubback: onlyIf.etagMatchesの競合注入時は実際にエラーになる（コンディショナルputが機能していることの検証）") {
    val env = DurableTestKit.newEnv()
    withoutPostRate(env, settings = "BBS_THREAD_TATESUGI=0\nBBS_THREAD_JUNBAN=0\n")
    for {
      // 1本目のスレ立て。同一4桁key帯のsubbackFileが作成される。
      p1 <- post(env, Seq("subject" -> "conflict1"))
      key1 = threadKey(p1)
      _ = assertEquals(header(p1.res, "x-resnum"), Some("1"))
      subbackFile = s"sample/thread/${key1.take(4)}/subject.txt"
      _ = assert(env.r2Text(subbackFile).isDefined)
      // 秒境界を跨いで2本目のスレのkeyをkey1と異ならせる（同一keyだと後続の投稿がスレッド重複エラーに
      // なってしまい、updateSubbackのetagMatches分岐(=subbackObjが既に存在する場合)まで到達しない）。
      _ <- sleep(1100)
      // 2本目の投稿がsubbackFileを読んだ直後に、別プロセスが同じファイルを書き換えたことを模す。
      // (readとputの間で実際にetagがズレる状況を注入する)
      _ = {
        var hijacked = false
        env.onR2Get { key =>
          if key == subbackFile && !hijacked then {
            hijacked = true
            env.replaceR2Etag(key, "etag-conflict-injected")
          }
        }
      }
      p2 <- post(env, Seq("subject" -> "conflict2"))
    } yield {
      // respondErrorはx-threadkeyヘッダを付けないため、実際に使われたkey(=2本目のgb.unixtime)は
      // エラー文言中から取り出す。事前にDate.now()から予測せず、実際の出力から確認する。
      val errMsg = errorMessage(p2.text)
      val at = errMsg.map(_.indexOf("key:")).getOrElse(-1)
      val key2 = if at < 0 then "" else errMsg.get.substring(at + 4, at + 14)
      assert(key2.length == 10 && key2.forall(_.isDigit), s"key2が取得できなかった: $errMsg")
      assertNotEquals(key2, key1) // 秒境界を跨いでkeyが変わっていること
      // onlyIf.etagMatchesが実際に機能していれば、読んだ後にetagが変わっているためputが失敗しエラーになる。
      // このアサーションを外して条件付きロジックを取り除くと（常に無条件putにすると）この投稿は
      // 成功してしまう。つまりここでの失敗は、コンディショナルputが確かに機能している証拠になる。
      assertEquals(status(p2.res), 200)
      assertEquals(header(p2.res, "x-resnum"), None)
      assertEquals(
        errMsg,
        Some(
          s"updateSubback error. 板飛びそうなので、またの機会にどうぞ。。。(unixtime:undefined bbs:sample key:$key2 number:1 errmsg:updateSubback->SubbackFIle_update_conflicted!)"
        )
      )
    }
  }

  // ==================== 14. BBS_LIVE (実況板の強制sage) ====================

  // preparePosting: `BBS_LIVE=checked` の板では `Math.random() * 10 >= 1` (=Math.random() >= 0.1)
  // のときに強制sageされる(10分の9の確率)。乱数を差し替えていないと、テストがどちらの分岐を
  // 通ったか制御できず、実質この分岐は未検証のまま(実行するたびランダムに通ったり通らなかったり)
  // になってしまう。ここではMath.randomを両側の値に固定し、sage時は板の並び順が変わらず
  // headlineも更新されないこと、age時は先頭に移動しheadlineが更新されることを実測して固定する。
  test("preparePosting: BBS_LIVEのランダムsage分岐をMath.randomを固定して両側とも検証する") {
    withFixedTime(1700000000d * 1000) {
      val env = DurableTestKit.newEnv()
      env.putR2("livetest/SETTING.TXT", "BBS_LIVE=checked\nBBS_THREAD_TATESUGI=0\nBBS_THREAD_JUNBAN=0\n")
      def subject(): Future[String] = env.board("livetest").getSubject().toFuture
      def reply(ms: Double, random: Double, key: String, message: String): Future[Posted] =
        withFixedTime(ms * 1000) {
          withRandom(random) {
            post(env, Seq("bbs" -> "livetest", "key" -> key, "MESSAGE" -> message))
          }
        }
      for {
        pa <- post(env, Seq("bbs" -> "livetest", "subject" -> "ThreadA", "MESSAGE" -> "first"))
        keyA = threadKey(pa)
        keyB <- withFixedTime(1700000001d * 1000) {
          post(env, Seq("bbs" -> "livetest", "subject" -> "ThreadB", "MESSAGE" -> "first")).map(threadKey)
        }
        // 実測値: スレ立て直後は新しい方(ThreadB)が先頭に来る。
        s1 <- subject()
        _ = assertEquals(s1, "1700000001.dat<>ThreadB (1)\n1700000000.dat<>ThreadA (1)\n")
        _ = assertEquals(env.r2Text("headline.txt"), Some("1700000001\nlivetest<>undefined<>1700000001<>1700000001<>first\n"))

        // 閾値以上(0.5 >= 0.1) -> 強制sage。板の並び順は変わらず(indexそのまま更新)、headlineも更新されない。
        high <- reply(1700000002d, 0.5, keyA, "reply-high")
        _ = assertEquals(header(high.res, "x-resnum"), Some("2"))
        s2 <- subject()
        _ = assertEquals(s2, "1700000001.dat<>ThreadB (1)\n1700000000.dat<>ThreadA (2)\n")
        _ = assertEquals(
          env.r2Text("headline.txt"),
          Some("1700000001\nlivetest<>undefined<>1700000001<>1700000001<>first\n"),
          "sage時はheadlineが更新されない"
        )

        // 閾値未満(0.05 < 0.1) -> 通常age。ThreadAが先頭に移動し、headlineも更新される。
        low <- reply(1700000003d, 0.05, keyA, "reply-low")
        _ = assertEquals(header(low.res, "x-resnum"), Some("3"))
        s3 <- subject()
        _ = assertEquals(s3, "1700000000.dat<>ThreadA (3)\n1700000001.dat<>ThreadB (1)\n")
        _ = assertEquals(
          env.r2Text("headline.txt"),
          Some("1700000003\nlivetest<>undefined<>1700000003<>1700000000<>reply-low\n"),
          "age時はheadlineが更新される"
        )

        // ちょうど閾値(Math.random()===0.1)は `0.1*10=1 >= 1` が真になるため、sage側(閾値含む)に入る。
        boundary <- reply(1700000004d, 0.1, keyB, "reply-boundary")
        _ = assertEquals(header(boundary.res, "x-resnum"), Some("2"))
        s4 <- subject()
      } yield assertEquals(
        s4,
        "1700000000.dat<>ThreadA (3)\n1700000001.dat<>ThreadB (2)\n",
        "Math.random()===0.1はsage側(閾値ぴったりでも強制sage)"
      )
    }
  }

  // ==================== 15. 板のSETTING.TXTが boardSettings / スレ初期設定に効く ====================

  test("boardSettings: 板のBBS_TITLEがheadlineに反映される") {
    withFixedTime(1700000000d * 1000) {
      val env = DurableTestKit.newEnv()
      env.putR2("titletest/SETTING.TXT", "BBS_TITLE=<DIR_NAME>の看板\n")
      post(env, Seq("bbs" -> "titletest", "subject" -> "T", "MESSAGE" -> "first")).map { p =>
        assertEquals(header(p.res, "x-resnum"), Some("1"))
        assert(env.r2Text("headline.txt").exists(_.contains("\ntitletest<>titletestの看板<>")), env.r2Text("headline.txt").toString)
      }
    }
  }

  test("boardSettings: 板のBBS_MAX_MENU_THREADがsubjectの最大スレッド数に効く") {
    val env = DurableTestKit.newEnv()
    withoutPostRate(env, "maxtest", "BBS_MAX_MENU_THREAD=2\nBBS_THREAD_TATESUGI=0\nBBS_THREAD_JUNBAN=0\n")
    def create(ms: Double, subject: String): Future[Posted] =
      withFixedTime(ms * 1000)(post(env, Seq("bbs" -> "maxtest", "subject" -> subject)))
    for {
      _ <- create(1700000000d, "S1")
      _ <- create(1700000001d, "S2")
      _ <- create(1700000002d, "S3")
      subject <- env.board("maxtest").getSubject().toFuture
    } yield {
      assertEquals(subject.split("\n").length, 2)
      assert(subject.contains("S3") && subject.contains("S2") && !subject.contains("S1"), subject)
    }
  }

  test("updateThread: スレ初期設定のキー順はSETTING.TXTの記載順") {
    withFixedTime(1700000000d * 1000) {
      val env = DurableTestKit.newEnv()
      env.putR2("ordertest/SETTING.TXT", "Z_LAST=1\nA_FIRST=2\nMID=3\nBBS_TITLE=t\nB_KEY=4\nY_KEY=5\n")
      for {
        p <- post(env, Seq("bbs" -> "ordertest", "subject" -> "O"))
        settings <- env.thread(s"ordertest/${threadKey(p)}").getSettings().toFuture
      } yield assertEquals(
        settings,
        "Z_LAST=1<>A_FIRST=2<>MID=3<>BBS_TITLE=t<>B_KEY=4<>Y_KEY=5<>BBS_SHIKIBETSU=off<>"
      ) // 末尾のBBS_SHIKIBETSUは、投稿処理が未設定のときに補う値
    }
  }

  test("threadSettings: 返信時はスレ初期設定を板設定と同じ規則で読む（値の = を保持）") {
    val env = DurableTestKit.newEnv()
    withoutPostRate(env, "eqtest", "BBS_NONAME_NAME=a=b\n")
    for {
      p <- post(env, Seq("bbs" -> "eqtest", "FROM" -> "", "subject" -> "EQ"))
      _ = withoutPostRate(env, "eqtest", "BBS_NONAME_NAME=板側\n")
      r <- post(env, Seq("bbs" -> "eqtest", "key" -> threadKey(p), "FROM" -> "", "subject" -> ""))
      d <- dat(env, "eqtest", threadKey(p))
    } yield {
      assertEquals(header(r.res, "x-resnum"), Some("2"))
      assert(fieldsOf(d)(0).startsWith("a=b "), fieldsOf(d)(0))
      val reply = d.split("\n", -1)(1).split("<>", -1)(0)
      assert(reply.startsWith("a=b "), reply)
    }
  }
}
