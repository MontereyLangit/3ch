package io._3ch.bbs.handler

import cats.data.Kleisli
import cats.instances.future.*
import io._3ch.bbs.{BuildInfo, Main}
import io._3ch.bbs.durable.DurableTestKit
import io._3ch.bbs.repository.BoardRepository
import io._3ch.bbs.views.BoardIndexProps
import io._3ch.common.domain.account.SessionView
import io._3ch.common.domain.{BbsSettings, BbsSubjects, BoardId}
import io._3ch.bbs.handler.HandlerTestKit.*

import scala.collection.immutable.ListMap
import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** 板top (`BoardHandler.index`) と `BoardRepository` のテスト */
class BoardHandlerSuite extends munit.FunSuite {

  private def board(value: String): BoardId = BoardId.create(value).toOption.get

  private val testBoard = board("test")
  private val settings = BbsSettings(ListMap("BBS_TITLE" -> "test"))
  private val subjects = BbsSubjects(Nil)
  private val loadEnv = BoardIndexEnv(
    _ => Future.successful(settings),
    id => Future.successful(id.value),
    _ => Future.successful(subjects),
    getSession = () => Future.successful(None),
    authEnabled = true,
    imgurClientId = "client",
    getNowMillis = () => 12345.0
  )
  private val load = BoardHandler.load(testBoard, "query", "speed")

  test("load: 設定の完了前に全件を要求し、同じ処理を別の環境でも実行できる") {
    val pending = Promise[BbsSettings]()
    val requested = Promise[BoardId]()
    val session = Promise[Option[SessionView]]()
    val first = load.run(loadEnv.copy(
      getSession = () => session.future,
      getSettings = _ => pending.future,
      getHeadText = id => Future.successful(s"first-${id.value}"),
      getMergedSubjects = id => {
        requested.success(id)
        Future.successful(subjects)
      }
    ))
    assert(requested.isCompleted)
    val signedIn = SessionView("user", 2)
    session.success(Some(signedIn))
    val expected = BoardIndexProps(
      "test",
      "test",
      testBoard,
      subjects,
      settings.value,
      "query",
      "speed",
      "12",
      "client",
      now = 12345.0,
      authEnabled = true,
      returnPath = "/test/"
    )
    for {
      id <- requested.future
      second <- load.run(loadEnv)
      _ = assertEquals(id, testBoard)
      _ = assertEquals(second, expected)
      _ = pending.success(settings)
      result <- first
    } yield assertEquals(result, expected.copy(headText = "first-test", session = Some(signedIn)))
  }

  test("load: 合成した処理は同じ環境を使い、失敗時は後続を実行しない") {
    val failure = new RuntimeException("head")
    val read = Kleisli[Future, BoardIndexEnv, String](_.getHeadText(testBoard))
    val composed = for {
      index <- load
      head <- read
    } yield (index.headText, head)
    val failed = load.flatMap(_ => fail("unexpected continuation"))
    for {
      pair <- composed.run(loadEnv.copy(getHeadText = _ => Future.successful("fake")))
      error <- failed.run(loadEnv.copy(getHeadText = _ => Future.failed(failure))).failed
    } yield {
      assertEquals(pair, ("fake", "fake"))
      assertEquals(error, failure)
    }
  }

  private def render(env: DurableTestKit.Env, path: String) = {
    val app = new RenderApp()
    app.use("*", ReactRendererMiddleware(props => Main.renderLayout(props.children, props.title, "/static/client.js")))
    app.get("/:bbs/", context => BoardHandler.index(context))
    app.request(path, js.Dynamic.literal().asInstanceOf[js.Object], env.worker.asInstanceOf[js.Object]).toFuture.flatMap(res =>
      text(res.asInstanceOf[js.Dynamic])
    )
  }

  test("板top: 板名が[a-zA-Z0-9]{1,16}でなければ404を返し、板名はエスケープして本文へ出す") {
    val env = DurableTestKit.newEnv()
    val app = new RenderApp()
    app.use("*", ReactRendererMiddleware(props => Main.renderLayout(props.children, props.title, "/static/client.js")))
    app.get("/:bbs/", context => BoardHandler.index(context))
    def get(path: String) = app.request(path, js.Dynamic.literal().asInstanceOf[js.Object], env.worker.asInstanceOf[js.Object]).toFuture
    for {
      dash <- get("/ab-c/")
      long <- get("/" + "a" * 17 + "/")
      script <- get("/%3Cscript%3E/")
      scriptHtml <- text(script.asInstanceOf[js.Dynamic])
      ok <- get("/" + "a" * 16 + "/")
    } yield {
      assertEquals(status(dash.asInstanceOf[js.Dynamic]), 404)
      assertEquals(status(long.asInstanceOf[js.Dynamic]), 404)
      assertEquals(status(script.asInstanceOf[js.Dynamic]), 404)
      assert(!scriptHtml.contains("<script>"), scriptHtml)
      assert(scriptHtml.contains("https://github.com/MontereyLangit/3ch"), scriptHtml)
      assert(scriptHtml.contains(s"3ch</a> ver ${BuildInfo.version} ${BuildInfo.updatedDate}"), scriptHtml)
      assertEquals(status(ok.asInstanceOf[js.Dynamic]), 200)
    }
  }

  test("getBoardSettings: 板のSETTING.TXTを返し、無ければ既定値を返す") {
    val env = DurableTestKit.newEnv()
    env.putR2("news/SETTING.TXT", "BBS_TITLE=ニュース\n")
    for {
      found <- BoardRepository.readBoardSettings(board("news"), env.worker)
      missing <- BoardRepository.readBoardSettings(board("other"), env.worker)
    } yield {
      assertEquals(found, BbsSettings.create("BBS_TITLE=ニュース\n", board("news")))
      assertEquals(missing, BbsSettings.create(PostingText.settingTxtDefault, board("other")))
    }
  }

  test("getHeadText: 板のhead.txtを返し、無ければ空文字列を返す") {
    val env = DurableTestKit.newEnv()
    env.putR2("news/head.txt", "<b>ルール</b>")
    for {
      found <- BoardRepository.readHeadText(board("news"), env.worker)
      missing <- BoardRepository.readHeadText(board("other"), env.worker)
    } yield {
      assertEquals(found, "<b>ルール</b>")
      assertEquals(missing, "")
    }
  }

  test("板top: BBS_TITLEをtitleとh1に出し、head.txtはエスケープせず埋め込む") {
    val env = DurableTestKit.newEnv()
    env.putR2("news/SETTING.TXT", "BBS_NONAME_NAME=x\nBBS_TITLE=ニュース <板>\n")
    env.putR2("news/head.txt", "<b>rules</b> & <a href=\"/x\">link</a>")
    render(env, "/news/").map { html =>
      assert(html.startsWith("<!DOCTYPE html>"), html)
      assert(html.contains("<title>ニュース &lt;板&gt;</title>"), html)
      assert("<h1[^>]*>ニュース &lt;板&gt;</h1>".r.findFirstIn(html).isDefined, html)
      assert(html.contains("<b>rules</b> & <a href=\"/x\">link</a>"), html)
    }
  }

  test("板top: SETTING.TXTが無ければ既定のタイトルになる") {
    val env = DurableTestKit.newEnv()
    render(env, "/sample/").map { html =>
      assert(html.contains("<title>sample＠3ch掲示板</title>"), html)
      assert("<h1[^>]*>sample＠3ch掲示板</h1>".r.findFirstIn(html).isDefined, html)
    }
  }

  test("板top: IMGUR_CLIENT_ID は設定時だけフォームへ渡す") {
    val env = DurableTestKit.newEnv()
    render(env, "/sample/").flatMap { html =>
      assert(!html.contains("data-imgur-upload"), html)
      env.worker.asInstanceOf[js.Dynamic].updateDynamic("IMGUR_CLIENT_ID")("cid-test")
      render(env, "/sample/").map { withId =>
        assert(withId.contains("data-imgur-client-id=\"cid-test\""), withId)
        assert(withId.contains("data-imgur-upload"), withId)
      }
    }
  }

  test("板top: BBS_TITLE内の<DIR_NAME>を板ディレクトリ名に置換する") {
    val env = DurableTestKit.newEnv()
    env.putR2("abc/SETTING.TXT", "BBS_TITLE=<DIR_NAME>の板\n")
    render(env, "/abc/").map(html => assert(html.contains("<title>abcの板</title>"), html))
  }

  private def updateThread(env: DurableTestKit.Env, bbs: String, key: String, title: String, resNum: Int) =
    env.board(bbs).updateThread(js.Dynamic.literal(key = key, title = title, resNum = resNum), false, 700).toFuture

  test("getMergedSubjects: 全板共通スレを 924 -> 900 -> 板固有 の順で先頭に載せ、板924自身は並べ替えだけ行う") {
    val env = DurableTestKit.newEnv()
    for {
      _ <- updateThread(env, "924", "9000000001", "open", 2)
      _ <- updateThread(env, "924", "9240000002", "cap-only", 5)
      _ <- updateThread(env, "news", "1800000010", "own", 3)
      news <- BoardRepository.readMergedSubjects(board("news"), env.worker)
      empty <- BoardRepository.readMergedSubjects(board("empty"), env.worker)
      global <- BoardRepository.readMergedSubjects(board("924"), env.worker)
    } yield {
      assertEquals(news.toString, "9240000002.dat<>cap-only (5)\n9000000001.dat<>open (2)\n1800000010.dat<>own (3)\n")
      assertEquals(empty.toString, "9240000002.dat<>cap-only (5)\n9000000001.dat<>open (2)\n")
      assertEquals(global.toString, "9240000002.dat<>cap-only (5)\n9000000001.dat<>open (2)\n")
    }
  }

  test("板top: 他の板でも全板共通スレがSSRのsubjectTextに入る") {
    val env = DurableTestKit.newEnv()
    for {
      _ <- updateThread(env, "924", "9240000002", "cap-only", 5)
      _ <- updateThread(env, "news", "1800000010", "own", 3)
      html <- render(env, "/news/")
    } yield {
      assert(html.contains("9240000002.dat&lt;&gt;cap-only (5)"), html)
      assert(html.contains("1800000010.dat&lt;&gt;own (3)"), html)
    }
  }
}
