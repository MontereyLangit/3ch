package io._3ch.ch3.handler

import io._3ch.ch3.di.ServiceDependencies
import cats.data.Kleisli
import cats.instances.future.*
import io._3ch.ch3.{BuildInfo, Main}
import io._3ch.ch3.`do`.DurableTestKit
import io._3ch.ch3.model.entity.{Board, BoardMenuEntry, Thread, ThreadStatus}
import io._3ch.ch3.service.{BoardService, MenuService}
import io._3ch.ch3.views.{BoardIndexProps, SubbackProps}
import io._3ch.ch3.common.model.{BbsSettings, BbsSubjects, BoardId, FeedTab, ThreadKey, ThreadTitle}
import io._3ch.ch3.handler.HandlerTestKit.*

import scala.collection.immutable.ListMap
import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** 板トップ（`BoardHandler.index`）とスレッド一覧（`BoardHandler.subback`）のテスト */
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
    getMenu = () => Future.successful(menu),
    imgurClientId = "client",
    getNowMillis = () => 12345.0
  )
  private val load = BoardHandler.load(testBoard, "query", "speed", FeedTab.Trend)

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
      title = "test",
      headText = "test",
      bbs = testBoard,
      subjects = subjects,
      query = "query",
      sort = "speed",
      tab = FeedTab.Trend,
      time = "12",
      imgurClientId = "client",
      now = 12345.0,
      postCount = 3,
      menu = menu,
      titlePicture = None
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

  test("load: レスの件数は1〜100の設定値を使い、それ以外は3件にする") {
    def postCount(value: String) = load.run(loadEnv.copy(
      getBoard = _ => Future.successful(found.copy(settingTxt = BbsSettings(ListMap("BBS_CONTENTS_NUMBER" -> value))))
    )).map(_.postCount)
    Future.traverse(List("1", "100", "0", "101", "x"))(postCount).map(assertEquals(_, List(1, 100, 3, 3, 3)))
  }

  test("loadSubback: 板の設定と右サイドバーのスレッドを渡す") {
    val env = SubbackEnv(
      loadEnv.getBoard,
      loadEnv.getMergedSubjects,
      getNavigation = () => Future.successful(MenuService.Navigation(menu, recent)),
      imgurClientId = "client",
      getNowMillis = () => 12345.0
    )
    BoardHandler.loadSubback(testBoard, "query", "speed").run(env).map(assertEquals(
      _,
      SubbackProps(
        title = "test",
        headText = "test",
        bbs = testBoard,
        subjects = subjects,
        settings = settings.value,
        query = "query",
        sort = "speed",
        time = "12",
        imgurClientId = "client",
        now = 12345.0,
        menu = menu,
        recent = recent
      )
    ))
  }

  private def render(env: DurableTestKit.Env, path: String) = {
    val app = new RenderApp()
    app.use("*", ReactRendererMiddleware(props => Main.renderLayout(props.children, props.title, "/static/client.js")))
    app.get("/:bbs/", context => BoardHandler.index(context))
    app.get("/:bbs/subback/", context => BoardHandler.subback(context))
    app.request(path, js.Dynamic.literal().asInstanceOf[js.Object], env.worker.asInstanceOf[js.Object]).toFuture.flatMap(res =>
      text(res.asInstanceOf[js.Dynamic])
    )
  }

  test("板top: 板名が[a-zA-Z0-9]{1,16}でなければ404を返し、板名はエスケープして本文へ出す") {
    val env = DurableTestKit.newEnv()
    val app = new RenderApp()
    app.use("*", ReactRendererMiddleware(props => Main.renderLayout(props.children, props.title, "/static/client.js")))
    app.get("/:bbs/", context => BoardHandler.index(context))
    app.get("/:bbs/subback/", context => BoardHandler.subback(context))
    def get(path: String) = app.request(path, js.Dynamic.literal().asInstanceOf[js.Object], env.worker.asInstanceOf[js.Object]).toFuture
    for {
      dash <- get("/ab-c/")
      long <- get("/" + "a" * 17 + "/")
      script <- get("/%3Cscript%3E/")
      scriptHtml <- text(script.asInstanceOf[js.Dynamic])
      ok <- get("/" + "a" * 16 + "/")
      subback <- get("/ab-c/subback/")
    } yield {
      assertEquals(status(subback.asInstanceOf[js.Dynamic]), 404)
      assertEquals(status(dash.asInstanceOf[js.Dynamic]), 404)
      assertEquals(status(long.asInstanceOf[js.Dynamic]), 404)
      assertEquals(status(script.asInstanceOf[js.Dynamic]), 404)
      assert(!scriptHtml.contains("<script>"), scriptHtml)
      assert(scriptHtml.contains("https://github.com/MontereyLangit/3ch"), scriptHtml)
      assert(scriptHtml.contains(s"3ch</a> ver ${BuildInfo.version} ${BuildInfo.updatedDate}"), scriptHtml)
      assertEquals(status(ok.asInstanceOf[js.Dynamic]), 200)
    }
  }

  test("スレッド一覧: BBS_TITLEをtitleとh1に出し、head.txtはエスケープせず埋め込む") {
    val env = DurableTestKit.newEnv()
    env.putSettings("news", "BBS_NONAME_NAME=x\nBBS_TITLE=ニュース <板>\n")
    env.putHead("news", "<b>rules</b> & <a href=\"/x\">link</a>")
    render(env, "/news/subback/").map { html =>
      assert(html.startsWith("<!DOCTYPE html>"), html)
      assert(html.contains("<title>ニュース &lt;板&gt;</title>"), html)
      assert("<h1[^>]*>ニュース &lt;板&gt;</h1>".r.findFirstIn(html).isDefined, html)
      assert(html.contains("<b>rules</b> & <a href=\"/x\">link</a>"), html)
    }
  }

  test("スレッド一覧: SETTING.TXTが無ければ既定のタイトルになる") {
    val env = DurableTestKit.newEnv()
    render(env, "/sample/subback/").map { html =>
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

  test("板トップはフィード、subback はスレッド一覧を表示し、以前の ?type=feed も板トップを開く") {
    val env = DurableTestKit.newEnv()
    for {
      index <- render(env, "/news/")
      old <- render(env, "/news/?type=feed&sort=new")
      subback <- render(env, "/news/subback/")
    } yield {
      for (html <- List(index, old)) {
        assert(html.contains("class=\"feed-header "), html)
        assert(!html.contains("id=\"thread-list\""), html)
      }
      assert(subback.contains("id=\"thread-list\""), subback)
      assert(!subback.contains("feed-header"), subback)
    }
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
