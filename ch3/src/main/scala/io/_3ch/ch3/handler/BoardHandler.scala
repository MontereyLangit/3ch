package io._3ch.ch3.handler

import cats.data.Kleisli
import cats.instances.future.*
import cats.syntax.apply.*
import hx4s.annotation.route
import io._3ch.ch3.di.ServiceDependencies
import io._3ch.ch3.external.cloudflare.WorkerEnv
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.external.hono.{HonoContextFacade, RenderProps}
import io._3ch.ch3.external.web.{Response, URL}
import io._3ch.ch3.middleware.ErrorResponses
import io._3ch.ch3.model.entity.{Board, BoardMenuEntry}
import io._3ch.ch3.service.{BoardService, MenuService}
import io._3ch.ch3.views.{BoardIndexProps, BoardIndexView, SubbackProps, SubbackView}
import io._3ch.ch3.common.model.{BbsSubjects, BoardId, FeedTab}
import japgolly.scalajs.react.vdom.html_<^.VdomElement

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.Future
import scala.scalajs.js
import scala.scalajs.js.JSConverters.JSRichFutureNonThenable
import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * 板トップの依存関係
  *
  * @param getBoard 板の取得
  * @param getMergedSubjects 全板共通スレを含むスレッド一覧の取得
  * @param getMenu 左メニューに出す板の取得
  * @param imgurClientId ImgurのクライアントID（設定時のみ）
  * @param getNowMillis 現在時刻（ミリ秒）の取得
  */
private[handler] final case class BoardIndexEnv(
    getBoard: BoardId => Future[Board],
    getMergedSubjects: BoardId => Future[BbsSubjects],
    getMenu: () => Future[Vector[BoardMenuEntry]],
    imgurClientId: String,
    getNowMillis: () => Double
)

/**
  * スレッド一覧の依存関係
  *
  * @param getBoard 板の取得
  * @param getMergedSubjects 全板共通スレを含むスレッド一覧の取得
  * @param getNavigation 左メニューに出す板と、右サイドバーに出すスレッドの取得
  * @param imgurClientId ImgurのクライアントID（設定時のみ）
  * @param getNowMillis 現在時刻（ミリ秒）の取得
  */
private[handler] final case class SubbackEnv(
    getBoard: BoardId => Future[Board],
    getMergedSubjects: BoardId => Future[BbsSubjects],
    getNavigation: () => Future[MenuService.Navigation],
    imgurClientId: String,
    getNowMillis: () => Double
)

/**
  * 板のハンドラ
  */
object BoardHandler {

  /** 1スレッドに表示する最新レスの既定の件数 */
  private val DefaultPostCount = 3

  /**
    * 板トップ
    *
    * 板のフィードを描画します
    * 不正な板名の場合は404
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 板トップ画面 | 失敗 -> エラー)
    */
  @route("[bbs]/index")
  @JSExportTopLevel("boardIndexHandler", "server")
  def index(c: HonoContextFacade): js.Promise[Response] = withBoard(c) { board =>
    val deps = ServiceDependencies.board(c.env)
    val env = BoardIndexEnv(
      getBoard = BoardService.board(deps).run,
      getMergedSubjects = BoardService.mergedSubjects(deps).map(_.subjects).run,
      getMenu = () => MenuService.boards(ServiceDependencies.menu(c.env)),
      imgurClientId = imgurClientId(c.env),
      getNowMillis = () => js.Date.now()
    )
    for {
      props <- load(board, c.req.query("q").getOrElse(""), sort(c), FeedTab.parse(c.req.query("tab").getOrElse(""))).run(env)
      res <- render(c, props.title, BoardIndexView.Component(props))
    } yield res
  }

  /**
    * スレッド一覧
    *
    * 板のスレッド一覧を描画します
    * 不正な板名の場合は404
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> スレッド一覧画面 | 失敗 -> エラー)
    */
  @route("[bbs]/subback/index")
  @JSExportTopLevel("subbackHandler", "server")
  def subback(c: HonoContextFacade): js.Promise[Response] = withBoard(c) { board =>
    val deps = ServiceDependencies.board(c.env)
    val env = SubbackEnv(
      getBoard = BoardService.board(deps).run,
      getMergedSubjects = BoardService.mergedSubjects(deps).map(_.subjects).run,
      getNavigation = () => MenuService.navigation(ServiceDependencies.menu(c.env)),
      imgurClientId = imgurClientId(c.env),
      getNowMillis = () => js.Date.now()
    )
    for {
      props <- loadSubback(board, c.req.query("q").getOrElse(""), sort(c)).run(env)
      res <- render(c, props.title, SubbackView.Component(props))
    } yield res
  }

  /** パスの板IDを検証し、不正な場合は404にする */
  private def withBoard(c: HonoContextFacade)(f: BoardId => Future[Response]): js.Promise[Response] =
    c.req.param("bbs").toOption.flatMap(BoardId.create(_).toOption)
      .fold(Future.successful(ErrorResponses.notFound(new URL(c.request.url).pathname)))(f).toJSPromise

  private def sort(c: HonoContextFacade): String = c.req.query("sort").filter(Set("new", "speed", "res")).getOrElse("new")

  private def imgurClientId(env: WorkerEnv): String = env.IMGUR_CLIENT_ID.getOrElse("")

  private def render(c: HonoContextFacade, title: String, page: VdomElement): Future[Response] = {
    val layout = new RenderProps {}
    layout.title = title
    c.renderPage(page.rawElement, layout).toFuture
  }

  private def title(board: Board): String = board.settingTxt.value.getOrElse("BBS_TITLE", "???＠3ch掲示板")

  private def formTime(now: Double): String = math.floor(now / 1000).toLong.toString

  /**
    * 板トップの表示に必要なデータを取得し、画面のpropsを生成します
    *
    * 板、スレッド一覧、左メニューの板を並行して取得
    * いずれかの取得に失敗した場合はFutureの失敗
    *
    * @param board 板ID
    * @param query スレッドの検索語
    * @param sort 並び順（new、speed、res）
    * @param tab 表示するタブ
    * @return 依存から板トップpropsへのKleisli射
    */
  private[handler] def load(
      board: BoardId,
      query: String,
      sort: String,
      tab: FeedTab
  ): Kleisli[Future, BoardIndexEnv, BoardIndexProps] = Kleisli { env =>
    (env.getBoard(board), env.getMergedSubjects(board), env.getMenu()).mapN { (found, subjects, menu) =>
      val now = env.getNowMillis()
      BoardIndexProps(
        title = title(found),
        headText = found.headTxt,
        bbs = board,
        subjects = subjects,
        query = query,
        sort = sort,
        tab = tab,
        time = formTime(now),
        imgurClientId = env.imgurClientId,
        now = now,
        postCount = found.settingTxt.value.get("BBS_CONTENTS_NUMBER").flatMap(_.toIntOption)
          .filter(n => n > 0 && n <= 100).getOrElse(DefaultPostCount),
        menu = menu,
        titlePicture = found.titlePicture
      )
    }
  }

  /**
    * スレッド一覧の表示に必要なデータを取得し、画面のpropsを生成します
    *
    * 板、スレッド一覧、左メニューの板と右サイドバーのスレッドを並行して取得
    * いずれかの取得に失敗した場合はFutureの失敗
    *
    * @param board 板ID
    * @param query スレッドの検索語
    * @param sort 並び順（new、speed、res）
    * @return 依存からスレッド一覧propsへのKleisli射
    */
  private[handler] def loadSubback(board: BoardId, query: String, sort: String): Kleisli[Future, SubbackEnv, SubbackProps] =
    Kleisli { env =>
      (env.getBoard(board), env.getMergedSubjects(board), env.getNavigation()).mapN { (found, subjects, navigation) =>
        val now = env.getNowMillis()
        SubbackProps(
          title = title(found),
          headText = found.headTxt,
          bbs = board,
          subjects = subjects,
          settings = found.settingTxt.value,
          query = query,
          sort = sort,
          time = formTime(now),
          imgurClientId = env.imgurClientId,
          now = now,
          menu = navigation.boards,
          recent = navigation.recent
        )
      }
    }
}
