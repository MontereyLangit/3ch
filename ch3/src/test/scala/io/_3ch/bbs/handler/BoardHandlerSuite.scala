package io._3ch.bbs.handler

import io._3ch.bbs.di.ServiceDependencies
import cats.data.Kleisli
import cats.instances.future.*
import io._3ch.bbs.{BuildInfo, Main}
import io._3ch.bbs.`do`.DurableTestKit
import io._3ch.bbs.model.entity.{Board, BoardMenuEntry, Thread, ThreadStatus}
import io._3ch.bbs.service.{BoardService, MenuService}
import io._3ch.bbs.views.BoardIndexProps
import io._3ch.common.model.{BbsSettings, BbsSubjects, BoardId, ThreadKey, ThreadTitle}
import io._3ch.bbs.handler.HandlerTestKit.*

import scala.collection.immutable.ListMap
import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** 板top (`BoardHandler.index`) と スレッド一覧のテスト */
class BoardHandlerSuite extends munit.FunSuite {

  private def board(value: String): BoardId = BoardId.create(value).toOption.get

  private val testBoard = board("test")
  private val settings = BbsSettings(ListMap("BBS_TITLE" -> "test"))
  private val subjects = BbsSubjects(Nil)
  private val found = Board(testBoard, "test", settings, "test", None, 0, 0, 0)
  private val menu = Vector(BoardMenuEntry(1, "雑談", testBoard, "test"))
  private val recent = Vector(Thread(
    testBoard,
    ThreadKey.parse("1800000001").toOption.get,
    ThreadTitle.create("題名").toOption.get,
    None,
    1,
    0,
    0,
    ThreadStatus.Active,
    1L
  ))
  private val loadEnv = BoardIndexEnv(
    _ => Future.successful(found),
    _ => Future.successful(subjects),
    getNavigation = () => Future.successful(MenuService.Navigation(menu, recent)),
    imgurClientId = "client",
    getNowMillis = () => 12345.0
  )
  private val load = BoardHandler.load(testBoard, "query", "speed")

  test("load: 板の取得の完了前に一覧も要求し、同じ処理を別の環境でも実行できる") {
    val pending = Promise[Board]()
    val requested = Promise[BoardId]()
    val first = load.run(loadEnv.copy(
      getBoard = _ => pending.future,
      getMergedSubjects = id => {
        requested.success(id)
        Future.successful(subjects)
      }
    ))
    assert(requested.isCompleted)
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
      menu = menu,
      recent = recent
    )
    for {
      id <- requested.future
      second <- load.run(loadEnv)
      _ = assertEquals(id, testBoard)
      _ = assertEquals(second, expected)
      _ = pending.success(found.copy(headTxt = "first-test"))
      result <- first
    } yield assertEquals(result, expected.copy(headText = "first-test"))
  }

  test("load: 合成した処理は同じ環境を使い、失敗時は後続を実行しない") {
    val failure = new RuntimeException("head")
    val read = Kleisli[Future, BoardIndexEnv, String](_.getBoard(testBoard).map(_.headTxt))
    val composed = for {
      index <- load
      head <- read
    } yield (index.headText, head)
    val failed = load.flatMap(_ => fail("unexpected continuation"))
    for {
      pair <- composed.run(loadEnv.copy(getBoard = _ => Future.successful(found.copy(headTxt = "fake"))))
      error <- failed.run(loadEnv.copy(getBoard = _ => Future.failed(failure))).failed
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

  test("板top: BBS_TITLEをtitleとh1に出し、head.txtはエスケープせず埋め込む") {
    val env = DurableTestKit.newEnv()
    env.putSettings("news", "BBS_NONAME_NAME=x\nBBS_TITLE=ニュース <板>\n")
    env.putHead("news", "<b>rules</b> & <a href=\"/x\">link</a>")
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
    env.putSettings("abc", "BBS_TITLE=<DIR_NAME>の板\n")
    render(env, "/abc/").map(html => assert(html.contains("<title>abcの板</title>"), html))
  }

  private def putThread(env: DurableTestKit.Env, bbs: String, key: String, title: String, resNum: Int) =
    env.putThread(bbs, key, title, resnum = Some(resNum))

  test("mergedSubjects: 全板共通スレを 924 -> 900 -> 板固有 の順で先頭に載せ、板924自身は並べ替えだけ行う") {
    val env = DurableTestKit.newEnv()
    def merged(bbs: String) = BoardService.mergedSubjects(ServiceDependencies.board(env.worker)).map(_.subjects).run(board(bbs))
    for {
      _ <- putThread(env, "924", "9000000001", "open", 2)
      _ <- putThread(env, "924", "9240000002", "cap-only", 5)
      _ <- putThread(env, "news", "1800000010", "own", 3)
      news <- merged("news")
      empty <- merged("empty")
      global <- merged("924")
    } yield {
      assertEquals(news.toString, "9240000002.dat<>cap-only (5)\n9000000001.dat<>open (2)\n1800000010.dat<>own (3)\n")
      assertEquals(empty.toString, "9240000002.dat<>cap-only (5)\n9000000001.dat<>open (2)\n")
      assertEquals(global.toString, "9240000002.dat<>cap-only (5)\n9000000001.dat<>open (2)\n")
    }
  }

  test("板top: 他の板でも全板共通スレがSSRのsubjectTextに入る") {
    val env = DurableTestKit.newEnv()
    for {
      _ <- putThread(env, "924", "9240000002", "cap-only", 5)
      _ <- putThread(env, "news", "1800000010", "own", 3)
      html <- render(env, "/news/")
    } yield {
      assert(html.contains("9240000002.dat&lt;&gt;cap-only (5)"), html)
      assert(html.contains("1800000010.dat&lt;&gt;own (3)"), html)
    }
  }
}
