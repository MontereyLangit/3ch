package io._3ch.bbs.handler

import cats.data.Kleisli
import cats.instances.future.*
import cats.syntax.apply.*
import hx4s.annotation.route
import io._3ch.bbs.views.{BoardIndexProps, BoardIndexView}
import io._3ch.bbs.ServiceDependencies
import io._3ch.bbs.external.hono.{HonoContextFacade, RenderProps}
import io._3ch.bbs.external.hono.HonoContextFacade.*
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.model.entity.Board
import io._3ch.bbs.service.{BoardService, MenuService}
import io._3ch.common.model.{BbsSubjects, BoardId}

import scala.concurrent.Future
import scala.concurrent.ExecutionContext.Implicits.global
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.JSConverters.JSRichFutureNonThenable

/**
  * 依存関係
  *
  * @param getBoard 板の取得
  * @param getMergedSubjects 全板共通スレを含むスレッド一覧の取得
  * @param getNavigation 左メニューに出す板と、右サイドバーに出すスレッドの取得
  * @param imgurClientId ImgurのクライアントID（設定時のみ）
  * @param getNowMillis 現在時刻（ミリ秒）の取得
  */
private[handler] final case class BoardIndexEnv(
    getBoard: BoardId => Future[Board],
    getMergedSubjects: BoardId => Future[BbsSubjects],
    getNavigation: () => Future[MenuService.Navigation],
    imgurClientId: String,
    getNowMillis: () => Double
)

/**
  * 板topハンドラ
  */
object BoardHandler {

  /**
    * 板top
    *
    * 板トップのスレッド一覧またはフィードを描画します
    * 不正な板名の場合は404
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> スレッド一覧画面 | 失敗 -> エラー)
    */
  @route("[bbs]/index")
  @JSExportTopLevel("boardIndexHandler", "server")
  def index(c: HonoContextFacade): js.Promise[Response] = {
    val raw = c.req.param("bbs").toString
    BoardId.create(raw) match {
      case Left(_)      => js.Promise.resolve[Response](notFound(s"/$raw/"))
      case Right(board) =>
        val bindings = c.env
        val deps = ServiceDependencies.board(bindings)
        val env = BoardIndexEnv(
          getBoard = BoardService.board(deps).run,
          getMergedSubjects = BoardService.mergedSubjects(deps).map(_.subjects).run,
          getNavigation = () => MenuService.navigation(ServiceDependencies.menu(bindings)),
          imgurClientId = bindings.IMGUR_CLIENT_ID.getOrElse(""),
          getNowMillis = () => js.Date.now()
        )
        val query = c.req.query("q").getOrElse("")
        val tab = c.req.query("tab").filter(Set("recommended", "trend")).getOrElse("latest")
        val feed = c.req.query("type").getOrElse("") == "feed"
        val sort = c.req.query("sort").filter(Set("new", "speed", "res")).getOrElse("new")

        (for {
          props <- load(board, query, sort).run(env)
          res <- {
            val layout = new RenderProps {}
            layout.title = props.title
            c.renderPage(BoardIndexView.Component(props.copy(feed = feed, tab = tab)).rawElement, layout).toFuture
          }
        } yield res).toJSPromise
    }
  }

  /**
    * 不正な板名に対する404レスポンスを生成します
    *
    * 404画面に板名をそのまま出力するため、HTMLエスケープを行う
    *
    * @param path リクエストされたパス
    * @return 404レスポンス
    */
  private def notFound(path: String): Response = Responses.response(
    PublicText.respond404(path.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")),
    404,
    js.Dictionary("content-type" -> "text/html;charset=UTF-8")
  )

  /**
    * 板トップの表示に必要なデータを取得し、画面のpropsを生成します
    *
    * 板、スレッド一覧、左メニューの板と右サイドバーのスレッドを並行して取得
    * いずれかの取得に失敗した場合はFutureの失敗
    *
    * @param board 板ID
    * @param query スレッドの検索語
    * @param sort 並び順（new、speed、res）
    * @return 依存から板トップpropsへのKleisli射
    */
  private[handler] def load(board: BoardId, query: String, sort: String): Kleisli[Future, BoardIndexEnv, BoardIndexProps] =
    Kleisli { env =>
      (
        env.getBoard(board),
        env.getMergedSubjects(board),
        env.getNavigation()
      ).mapN { (found, subjects, navigation) =>
        val now = env.getNowMillis()
        BoardIndexProps(
          title = found.settingTxt.value.getOrElse("BBS_TITLE", "???＠3ch掲示板"),
          headText = found.headTxt,
          bbs = board,
          subjects = subjects,
          settings = found.settingTxt.value,
          query = query,
          sort = sort,
          time = math.floor(now / 1000).toLong.toString,
          imgurClientId = env.imgurClientId,
          now = now,
          menu = navigation.boards,
          recent = navigation.recent,
          titlePicture = found.titlePicture
        )
      }
    }
}
