package io._3ch.bbs.handler

import munit.FunSuite
import io._3ch.bbs.`do`.DurableTestKit
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.model.entity.ThreadStatus
import io._3ch.bbs.repository.impl.PostRepository
import scala.collection.mutable
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** 管理画面の認証と、Origin / Fetch Metadata によらず認証済み変更を受け付ける仕様を検証する */
class AdminHandlerSuite extends FunSuite {
  import HandlerTestKit.*

  private def admin(req: io._3ch.bbs.external.web.Request, env: js.Dynamic): Future[js.Dynamic] =
    fut[js.Dynamic](AdminHandler.dispatch(req, env.asInstanceOf[WorkerEnv]))

  private def basic(credentials: String): String =
    "Basic " + js.Dynamic.global.Buffer.from(credentials).applyDynamic("toString")("base64").asInstanceOf[String]

  private def settingsOf(env: DurableTestKit.Env): String = env.board("sample").settingTxt.toString
  private def headOf(env: DurableTestKit.Env): String = env.board("sample").headTxt

  private def newAdminEnv(): DurableTestKit.Env = {
    val env = DurableTestKit.newEnv()
    env.worker.asInstanceOf[js.Dynamic].ADMIN_PASSWORD = "test"
    env
  }

  /** 書き込みを受け付けるかを決める、Thread DO 側の状態 */
  private def writeStatus(env: DurableTestKit.Env, bbs: String): Future[ThreadStatus] =
    PostRepository.findMeta(env.worker)(DurableTestKit.boardId(bbs), DurableTestKit.threadKey(key)).map(_.status)

  private def thread(env: DurableTestKit.Env, bbs: String, key: String, fields: (String, String)*): Future[(Int, String)] = {
    val body = fields.map((k, v) => s"$k=${js.URIUtils.encodeURIComponent(v)}").mkString("&")
    val url = s"https://example.test/admin/thread?bbs=$bbs&key=$key"
    val auth = Seq("authorization" -> basic("admin:test"))
    val req = if (fields.isEmpty) request(url, auth) else request(url, auth, method = "POST", body = body)
    admin(req, env.worker.asInstanceOf[js.Dynamic]).flatMap(res => text(res).map(status(res) -> _))
  }

  private val key = "1800000000"
  private val dat = "名前A<><>日付A<> 本文A <>題名\n名前B<><>日付B<> 本文B <>\n"

  test("スレの編集とあぼーんは dat に反映し、無いレス番号は拒否する") {
    val env = newAdminEnv()
    for {
      _ <- env.putThread("sample", key, "題名", dat)
      edited <- thread(
        env,
        "sample",
        key,
        "action" -> "editRes",
        "number" -> "1",
        "name" -> "<b>\"新\"</b>",
        "mail" -> "a&b",
        "message" -> "1行目\r\n2行目"
      )
      deleted <- thread(env, "sample", key, "action" -> "deleteRes", "number" -> "2")
      missing <- thread(env, "sample", key, "action" -> "deleteRes", "number" -> "3")
      invalid <- thread(env, "sample", key, "action" -> "unknown")
      stored <- env.dat("sample", key)
      page <- thread(env, "sample", key)
    } yield {
      assertEquals((edited._1, deleted._1, missing._1, invalid._1), (303, 303, 400, 400))
      assert(missing._2.contains("レス番号が不正です。"), missing._2)
      assertEquals(
        stored,
        "&lt;b&gt;&quot;新&quot;&lt;/b&gt;<>a&amp;b<>日付A<> 1行目 <br> 2行目 <>題名\nあぼーん<>あぼーん<>あぼーん<>あぼーん<>\n"
      )
      assertEquals(page._1, 200)
      assert(page._2.contains("状態: 公開中"), page._2)
      assert(page._2.contains("1行目\n2行目</textarea>"), page._2)
    }
  }

  test("過去ログ目次への載せ直しは、無いスレと削除したスレを拒否する") {
    val env = newAdminEnv()
    def repair(target: String): Future[Int] = thread(env, "sample", target, "action" -> "repairArchiveIndex").map(_._1)
    for {
      _ <- env.putThread("sample", key, "題名", dat)
      page <- thread(env, "sample", key)
      repaired <- repair(key)
      missing <- repair("1800000009")
      _ <- thread(env, "sample", key, "action" -> "delete")
      deleted <- repair(key)
      removed <- thread(env, "sample", key)
    } yield {
      assertEquals((repaired, missing, deleted), (303, 400, 400))
      assertEquals((page._2.contains("過去ログ目次に載せ直す"), removed._2.contains("過去ログ目次に載せ直す")), (true, false))
      assert(env.r2Text("sample/thread/1800/subject.txt").exists(_.contains(s"\n$key<>題名<>名前A<>")))
    }
  }

  test("停止と再開と削除は一覧と管理画面の状態に反映し、削除したスレは再開しても戻らない") {
    val env = newAdminEnv()
    for {
      _ <- env.putThread("sample", key, "題名", dat)
      _ <- thread(env, "sample", key, "action" -> "stop")
      stopped <- thread(env, "sample", key)
      listed <- env.subject("sample")
      threads <- admin(
        request("https://example.test/admin/threads?bbs=sample", Seq("authorization" -> basic("admin:test"))),
        env.worker.asInstanceOf[js.Dynamic]
      ).flatMap(text)
      _ <- thread(env, "sample", key, "action" -> "resume")
      relisted <- env.subject("sample")
      resumed <- thread(env, "sample", key)
      _ <- thread(env, "sample", key, "action" -> "delete")
      _ <- thread(env, "sample", key, "action" -> "resume")
      removed <- thread(env, "sample", key)
      rest <- env.subject("sample")
      list <- admin(
        request("https://example.test/admin/threads?bbs=sample", Seq("authorization" -> basic("admin:test"))),
        env.worker.asInstanceOf[js.Dynamic]
      ).flatMap(text)
    } yield {
      assert(stopped._2.contains("状態: 停止中"), stopped._2)
      assertEquals(listed, "")
      assert(threads.contains(s"停止中</h2><ul><li><a href=\"/admin/thread?bbs=sample&amp;key=$key\">"), threads)
      assertEquals(relisted, s"$key.dat<>題名 (2)\n")
      assert(resumed._2.contains("状態: 公開中"), resumed._2)
      assert(removed._2.contains("状態: 削除・移動済み"), removed._2)
      assert(removed._2.contains("本文A"), removed._2)
      assertEquals(rest, "")
      assert(list.contains(s">$key</a>"), list)
    }
  }

  test("移動は dat とスレ設定を移して元のスレを削除済みにし、使用済みの移動先と同じ場所は拒否する") {
    val env = newAdminEnv()
    val target = "1800000009"
    def move(bbs: String, to: String) =
      thread(env, "sample", key, "action" -> "move", "targetBoard" -> bbs, "targetKey" -> to)
    for {
      _ <- env.putThread("sample", key, "題名", dat, settings = "BBS_NONAME_NAME=移動<>")
      _ <- env.putThread("other", "1800000001", "先客", dat.replace("本文A", "別"))
      same <- move("sample", key)
      used <- move("other", "1800000001")
      kept <- thread(env, "sample", key)
      badKey <- move("other", "123")
      moved <- move("other", target)
      again <- move("other", "1800000008")
      back <- thread(env, "other", target, "action" -> "move", "targetBoard" -> "sample", "targetKey" -> key)
      stored <- env.dat("other", target)
      settings <- env.threadSettings("other", target)
      from <- env.subject("sample")
      to <- env.subject("other")
    } yield {
      assert(same._2.contains("移動元と移動先が同じです。"), same._2)
      assert(used._2.contains("移動先のkeyは使用済みです。"), used._2)
      assert(kept._2.contains("状態: 公開中"), kept._2)
      assert(badKey._2.contains("keyは10桁の数字で指定してください。"), badKey._2)
      assertEquals(moved._1, 303)
      assert(again._2.contains("削除・移動済みスレッドは移動できません。"), again._2)
      assert(back._2.contains("移動先のkeyは使用済みです。"), back._2)
      assertEquals(stored, dat)
      assertEquals(settings, "BBS_NONAME_NAME=移動\n")
      assertEquals(from, "")
      assertEquals(to, s"$target.dat<>題名 (2)\n1800000001.dat<>先客 (2)\n")
    }
  }

  test("移動の途中で失敗しても、同じ移動先で再実行すれば完了する") {
    val env = newAdminEnv()
    def move() = thread(env, "sample", key, "action" -> "move", "targetBoard" -> "other", "targetKey" -> key)
    for {
      _ <- env.putThread("sample", key, "題名", dat)
      _ = env.failSql("INSERT INTO threads", "D1 write failed")
      _ <- move().recover { case _ => (500, "") }
      _ = env.restore()
      half <- env.subject("sample")
      moved <- move()
      stored <- env.dat("other", key)
      from <- env.subject("sample")
    } yield {
      assertEquals(half, s"$key.dat<>題名 (2)\n")
      assertEquals(moved._1, 303)
      assertEquals(stored, dat)
      assertEquals(from, "")
    }
  }

  test("移動先に写す前に失敗したら、移動元を元の状態に戻す") {
    val env = newAdminEnv()
    def move() = thread(env, "sample", key, "action" -> "move", "targetBoard" -> "other", "targetKey" -> key)
    for {
      _ <- env.putThread("sample", key, "題名", dat)
      _ = env.failThread("getPosts", "getPosts failed")
      failed <- move()
      _ = env.restore()
      status <- writeStatus(env, "sample")
      stored <- env.dat("other", key)
      moved <- move()
    } yield {
      assertNotEquals(failed._1, 303)
      assertEquals(status, ThreadStatus.Active)
      assertEquals(stored, "")
      assertEquals(moved._1, 303)
    }
  }

  test("移動先に写した応答が失われても、写した内容を確かめて完了する") {
    val env = newAdminEnv()
    for {
      _ <- env.putThread("sample", key, "題名", dat)
      _ = env.loseThreadReply("importPosts")
      moved <- thread(env, "sample", key, "action" -> "move", "targetBoard" -> "other", "targetKey" -> key)
      stored <- env.dat("other", key)
      from <- env.subject("sample")
    } yield {
      assertEquals(moved._1, 303)
      assertEquals(stored, dat)
      assertEquals(from, "")
    }
  }

  test("移動先のレスが同じでも、別のスレなら使用済みとして拒否し、移動元を元に戻す") {
    val env = newAdminEnv()
    for {
      _ <- env.putThread("sample", key, "題名", dat, at = Some(1700000000000L))
      _ <- env.putThread("other", key, "題名", dat, at = Some(1700000000000L))
      used <- thread(env, "sample", key, "action" -> "move", "targetBoard" -> "other", "targetKey" -> key)
      status <- writeStatus(env, "sample")
      from <- env.subject("sample")
    } yield {
      assert(used._2.contains("移動先のkeyは使用済みです。"), used._2)
      assertEquals(status, ThreadStatus.Active)
      assertEquals(from, s"$key.dat<>題名 (2)\n")
    }
  }

  test("無いスレ、不正な板名は管理画面でも拒否する") {
    val env = newAdminEnv()
    for {
      missing <- thread(env, "sample", key)
      board <- thread(env, "bad_board", key)
    } yield {
      assert(missing._2.contains("スレッドがありません。"), missing._2)
      assert(board._2.contains("板名が不正です。"), board._2)
    }
  }

  test("スレ立て規制の管理フォームは既存設定を保持し、不正なASNを保存しない") {
    val env = DurableTestKit.newEnv()
    val raw = env.worker.asInstanceOf[js.Dynamic]
    raw.ADMIN_PASSWORD = "test"
    env.putSettings("sample", "BBS_TITLE=残す板名\nBBS_THREAD_TATESUGI=3/86400\n")
    env.putHead("sample", "残す案内")
    val url = "https://example.test/admin/board?bbs=sample"
    val auth = Seq("authorization" -> basic("admin:test"))
    def save(asn: String): Future[js.Dynamic] = {
      val fields = Seq(
        "action" -> "saveCreationLimit",
        "BBS_THREAD_TATESUGI" -> "5",
        "BBS_THREAD_TATESUGI_RESET" -> "120",
        "BBS_THREAD_JUNBAN_AS_ONLY" -> asn
      )
      val body = fields.map((k, v) => s"$k=${js.URIUtils.encodeURIComponent(v)}").mkString("&")
      admin(request(url, auth, method = "POST", body = body), raw)
    }
    for {
      page <- admin(request(url, auth), raw)
      html <- text(page)
      _ = assert(html.contains("saveCreationLimit"))
      _ = assert(html.contains("value=\"86400\""))
      saved <- save("AS2516, 4713")
      _ = assertEquals(status(saved), 303)
      settings = settingsOf(env)
      _ = assert(settings.contains("BBS_TITLE=残す板名"))
      _ = assert(settings.contains("BBS_THREAD_TATESUGI=5\n"), settings)
      _ = assertEquals(headOf(env), "残す案内")
      bad <- save("invalid-AS")
      _ = assertEquals(status(bad), 400)
      _ = assertEquals(settingsOf(env), settings)
      unauthorized <- admin(request(url, method = "POST", body = "action=saveCreationLimit"), raw)
      _ = assertEquals(status(unauthorized), 401)
      _ = assertEquals(settingsOf(env), settings)
    } yield ()
  }

  test("規制ルールの書式の誤りは行番号付きで示し、保存しない") {
    val env = DurableTestKit.newEnv()
    val raw = env.worker.asInstanceOf[js.Dynamic]
    raw.ADMIN_PASSWORD = "test"
    env.putR2("deny.cgi", "<><><>deny")
    def save(path: String, rules: String): Future[(Int, String)] = {
      val req = request(
        s"https://example.test$path",
        Seq("authorization" -> basic("admin:test")),
        method = "POST",
        body = s"rules=${js.URIUtils.encodeURIComponent(rules)}"
      )
      admin(req, raw).flatMap(res => text(res).map(status(res) -> _))
    }
    for {
      format <- save("/admin/access", "# ok\nbad")
      action <- save("/admin/access", "<><><>unknown")
      pattern <- save("/admin/ngwords", "<><>[<>deny")
    } yield {
      assertEquals(format._1, 400)
      assert(format._2.contains("2行目: 板&lt;&gt;対象&lt;&gt;NGワード&lt;&gt;動作 の形式で入力してください。"), format._2)
      assert(action._2.contains("1行目: 動作が不正です。"), action._2)
      assert(pattern._2.contains("1行目: 正規表現が不正です。"), pattern._2)
      assertEquals(env.r2Text("deny.cgi"), Some("<><><>deny"))
      assertEquals(env.r2Text("ngwords.cgi"), None)
    }
  }

  test("規制ルールの 5 列目の回避レベルを検証し、正しい値と 4 列の行は保存する") {
    val env = DurableTestKit.newEnv()
    val raw = env.worker.asInstanceOf[js.Dynamic]
    raw.ADMIN_PASSWORD = "test"
    def save(path: String, rules: String): Future[(Int, String)] = {
      val req = request(
        s"https://example.test$path",
        Seq("authorization" -> basic("admin:test")),
        method = "POST",
        body = s"rules=${js.URIUtils.encodeURIComponent(rules)}"
      )
      admin(req, raw).flatMap(res => text(res).map(status(res) -> _))
    }
    val accepted = "<><><>deny\n<>AS1-<><>deny<>staff\n<><>語<>mark<>admin\n<><><>TateDame<>"
    for {
      invalid <- save("/admin/access", "<><><>deny\n<><><>deny<>everyone")
      _ = assertEquals(invalid._1, 400)
      _ = assert(invalid._2.contains("2行目: 回避レベルは admin・staff・privileged・l10・login のいずれかにしてください。"), invalid._2)
      _ = assertEquals(env.r2Text("deny.cgi"), None)
      saved <- save("/admin/ngwords", accepted)
    } yield {
      assertEquals(saved._1, 303)
      assertEquals(env.r2Text("ngwords.cgi"), Some(accepted))
    }
  }

  test("スレ立て規制の専用フォームは読込後に他操作で更新されたSETTING.TXTを上書きしない") {
    val env = DurableTestKit.newEnv()
    val raw = env.worker.asInstanceOf[js.Dynamic]
    raw.ADMIN_PASSWORD = "test"
    env.putSettings("sample", "BBS_TITLE=旧板名\n")
    val concurrent = "BBS_TITLE=新板名\n"
    var injected = false
    env.beforeSql("UPDATE boards") { () =>
      if (!injected) { injected = true; env.putSettings("sample", concurrent) }
    }
    val body =
      "action=saveCreationLimit&BBS_THREAD_TATESUGI=5&BBS_THREAD_TATESUGI_RESET=120&BBS_THREAD_JUNBAN_AS_ONLY="
    for {
      res <- admin(
        request("https://example.test/admin/board?bbs=sample", Seq("authorization" -> basic("admin:test")), method = "POST", body = body),
        raw
      )
      html <- text(res)
    } yield {
      assertEquals(status(res), 400)
      assert(html.contains("他の操作で板設定が更新されました。"), html)
      assertEquals(settingsOf(env), concurrent)
    }
  }

  test("スレ立て規制の専用フォームは各入力のCR・LFを拒否し板設定と案内を保持する") {
    val env = DurableTestKit.newEnv()
    val raw = env.worker.asInstanceOf[js.Dynamic]
    raw.ADMIN_PASSWORD = "test"
    val settings = "BBS_TITLE=残す板名\nBBS_THREAD_TATESUGI=3/86400\n"
    env.putSettings("sample", settings)
    env.putHead("sample", "残す案内")
    val fields = Seq(
      "BBS_THREAD_TATESUGI" -> "5",
      "BBS_THREAD_TATESUGI_RESET" -> "120",
      "BBS_THREAD_JUNBAN_AS_ONLY" -> "2516"
    )
    val cases = for ((name, _) <- fields; separator <- Seq("\r", "\n", "\r\n")) yield (name, separator)
    cases.foldLeft(Future.unit) { case (previous, (target, separator)) =>
      previous.flatMap { _ =>
        val body =
          (("action" -> "saveCreationLimit") +: fields.map { (name, value) =>
            name -> (if (name == target) value + separator + "BBS_TITLE=書換" else value)
          }).map((name, value) => s"$name=${js.URIUtils.encodeURIComponent(value)}").mkString("&")
        admin(
          request("https://example.test/admin/board?bbs=sample", Seq("authorization" -> basic("admin:test")), method = "POST", body = body),
          raw
        ).map { result =>
          assertEquals(status(result), 400, s"$target: ${js.JSON.stringify(separator)}")
          assertEquals(settingsOf(env), settings)
          assertEquals(headOf(env), "残す案内")
        }
      }
    }
  }

  test("板設定の通常保存も規制設定が不正ならhead.txtを書き換える前に拒否する") {
    val env = DurableTestKit.newEnv()
    val raw = env.worker.asInstanceOf[js.Dynamic]
    raw.ADMIN_PASSWORD = "test"
    val settings = "BBS_TITLE=残す板名\n"
    env.putSettings("sample", settings)
    env.putHead("sample", "残す案内")
    val body = Seq("action" -> "save", "head" -> "書換後の案内", "settings" -> "BBS_THREAD_TATESUGI=invalid\n")
      .map((name, value) => s"$name=${js.URIUtils.encodeURIComponent(value)}").mkString("&")
    admin(
      request("https://example.test/admin/board?bbs=sample", Seq("authorization" -> basic("admin:test")), method = "POST", body = body),
      raw
    ).map { result =>
      assertEquals(status(result), 400)
      assertEquals(settingsOf(env), settings)
      assertEquals(headOf(env), "残す案内")
    }
  }

  test("管理認証は未設定・誤認証を拒否し、UTF-8資格情報を受け付ける") {
    val env = js.Dynamic.literal(ADMIN_USER = "管理者", ADMIN_PASSWORD = "テスト用パスワード")
    val authorization = basic("管理者:テスト用パスワード")
    for {
      unset <- admin(request("https://example.test/admin/"), js.Dynamic.literal())
      _ = assertEquals(status(unset), 503)
      unauthorized <- admin(request("https://example.test/admin/"), env)
      _ = assertEquals(status(unauthorized), 401)
      ok <- admin(request("https://example.test/admin/", Seq("authorization" -> authorization)), env)
      _ = assertEquals(status(ok), 200)
      _ = assertEquals(header(ok, "cache-control"), Some("no-store"))
      _ = assert(header(ok, "content-security-policy").exists(_.contains("frame-ancestors 'none'")))
      deleted <- admin(request("https://example.test/admin/", Seq("authorization" -> authorization), method = "DELETE"), env)
      _ = assertEquals(status(deleted), 405)
    } yield ()
  }

  test("認証済みの管理変更はOriginとFetch Metadataによらず受け付ける") {
    val writes = mutable.ListBuffer.empty[String]
    val env = js.Dynamic.literal(
      ADMIN_PASSWORD = "test",
      ch3www = js.Dynamic.literal(
        put = ((key: String) => { writes += key; js.Promise.resolve[js.Any](js.undefined) }): js.Function1[String, js.Promise[js.Any]]
      )
    )
    val authorization = basic("admin:test")
    def post(headers: (String, String)*): Future[Int] =
      admin(
        request("https://example.test/admin/access", Seq("authorization" -> authorization) ++ headers, method = "POST", body = "rules="),
        env
      ).map(status)
    for {
      noOrigin <- post()
      _ = assertEquals(noOrigin, 303)
      crossOrigin <- post("origin" -> "https://other.test")
      _ = assertEquals(crossOrigin, 303)
      nullOrigin <- post("origin" -> "null", "sec-fetch-site" -> "same-origin")
      _ = assertEquals(nullOrigin, 303)
      sameSite <- post("sec-fetch-site" -> "same-site")
      _ = assertEquals(sameSite, 303)
      _ = assertEquals(writes.length, 4)
      fetchMetadata <- post("sec-fetch-site" -> "same-origin")
      _ = assertEquals(fetchMetadata, 303)
      origin <- post("origin" -> "https://example.test")
      _ = assertEquals(origin, 303)
      _ = assertEquals(writes.toList, List.fill(6)("deny.cgi"))
    } yield ()
  }

  test("末尾スラッシュ付きパスは付かないパスと同じ画面・処理になる") {
    val kit = DurableTestKit.newEnv()
    val env = kit.worker.asInstanceOf[js.Dynamic]
    env.updateDynamic("ADMIN_PASSWORD")("test")
    val authorization = basic("admin:test")
    def get(path: String): Future[(Int, String)] =
      admin(request("https://example.test" + path, Seq("authorization" -> authorization)), env).flatMap(res =>
        text(res).map(status(res) -> _)
      )
    def check(plain: String, slashed: String): Future[Unit] =
      for {
        a <- get(plain)
        b <- get(slashed)
      } yield {
        assertEquals(a._1, 200, plain)
        assertEquals(b, a, slashed)
      }
    for {
      _ <- check("/admin", "/admin/")
      _ <- check("/admin/access", "/admin/access/")
      _ <- check("/admin/ngwords", "/admin/ngwords/")
      _ <- check("/admin/board?bbs=sample", "/admin/board/?bbs=sample")
      post <- admin(
        request("https://example.test/admin/access/?x=1", Seq("authorization" -> authorization), method = "POST", body = "rules="),
        env
      )
      _ = assertEquals(status(post), 303)
      _ = assertEquals(header(post, "location"), Some("/admin/access?x=1"))
      _ = assertEquals(kit.r2Text("deny.cgi"), Some(""))
    } yield ()
  }
}
