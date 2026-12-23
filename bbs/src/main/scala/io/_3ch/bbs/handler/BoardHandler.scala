package io._3ch.bbs.handler

import cats.data.Kleisli
import hx4s.annotation.route
import io._3ch.bbs.views.{BoardIndexProps, BoardIndexView}
import io._3ch.bbs.external.hono.{HonoContextFacade, RenderProps}
import io._3ch.bbs.external.hono.HonoContextFacade.*
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.repository.BoardRepository
import io._3ch.common.domain.{BbsSettings, BbsSubjects, BoardId}

import scala.concurrent.Future
import scala.concurrent.ExecutionContext.Implicits.global
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.JSConverters.JSRichFutureNonThenable

/** 依存関係 */
private[handler] final case class BoardIndexEnv(
    settings: BoardId => Future[BbsSettings],
    headText: BoardId => Future[String],
    mergedSubjects: BoardId => Future[BbsSubjects],
    imgurClientId: String,
    nowMillis: () => Double
)

/**
  * 板topハンドラ
  */
object BoardHandler {

  /**
    * 板top
    *
    * 板トップのスレ一覧(subback)画面を描画します。
    * 不正な板名の場合は404
    * @param c コンテキスト
    * @return 描画結果のPromise
    */
  @route("[bbs]/index")
  @JSExportTopLevel("boardIndexHandler", "server")
  def index(c: HonoContextFacade): js.Promise[Response] = {
    val raw = c.req.param("bbs").toString
    BoardId.create(raw) match {
      case Left(_)      => js.Promise.resolve[Response](notFound(s"/$raw/"))
      case Right(board) =>
        val bindings = c.env
        val env = BoardIndexEnv(
          BoardRepository.getBoardSettings(_, bindings),
          BoardRepository.getHeadText(_, bindings),
          BoardRepository.getMergedSubjects(_, bindings),
          imgurClientId = bindings.IMGUR_CLIENT_ID.getOrElse(""),
          nowMillis = () => js.Date.now()
        )
        val query = c.req.query("q").getOrElse("")
        val sort = c.req.query("sort").filter(Set("new", "speed", "res")).getOrElse("new")

        (for {
          props <- load(board, query, sort).run(env)
          res <- {
            val layout = new RenderProps {}
            layout.title = props.title
            c.renderPage(BoardIndexView.Component(props).rawElement, layout).toFuture
          }
        } yield res).toJSPromise
    }
  }

  /**
   * 不正な板名の場合の404画面を返します。
   * 404画面に板名をそのまま出力するので、HTMLエスケープすること
   */
  private def notFound(path: String): Response = Responses.response(
    PublicText.respond404(path.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")),
    404,
    js.Dictionary("content-type" -> "text/html;charset=UTF-8")
  )

  /** 依存を並行取得してpropsを作成します。 */
  private[handler] def load(board: BoardId, query: String, sort: String): Kleisli[Future, BoardIndexEnv, BoardIndexProps] =
    Kleisli { env =>
      val settingsF = env.settings(board)
      val headF = env.headText(board)
      val subjectsF = env.mergedSubjects(board)
      for {
        settings <- settingsF
        head <- headF
        subjects <- subjectsF
      } yield {
        val now = env.nowMillis()
        BoardIndexProps(
          title = settings.value.getOrElse("BBS_TITLE", "???＠3ch掲示板"),
          headText = head,
          bbs = board,
          subjects = subjects,
          settings = settings.value,
          query = query,
          sort = sort,
          time = math.floor(now / 1000).toLong.toString,
          imgurClientId = env.imgurClientId,
          now = now
        )
      }
    }
}
