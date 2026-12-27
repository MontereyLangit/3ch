package io._3ch.bbs.handler

import cats.data.Kleisli
import hx4s.annotation.route
import io._3ch.bbs.views.{BoardIndexProps, BoardIndexView}
import io._3ch.bbs.external.hono.{HonoContextFacade, RenderProps}
import io._3ch.bbs.external.hono.HonoContextFacade.*
import io._3ch.bbs.external.web.Response
import io._3ch.bbs.repository.BoardRepository
import io._3ch.bbs.handler.auth.{AuthEnv, SessionReader}
import io._3ch.common.domain.{BbsSettings, BbsSubjects, BoardId}
import io._3ch.common.domain.account.SessionView

import scala.concurrent.Future
import scala.concurrent.ExecutionContext.Implicits.global
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.JSConverters.JSRichFutureNonThenable

/**
 * 板トップの描画に必要な依存
 *
 * @param settings 板設定の取得処理
 * @param headText 板の案内文（head.txt）の取得処理
 * @param mergedSubjects 全板共通スレを含むスレッド一覧の取得処理
 * @param session ログイン中のセッションの取得処理
 * @param authEnabled 認証機能が有効かどうか
 * @param imgurClientId ImgurのクライアントID（未設定時は空文字列）
 * @param nowMillis 現在時刻（ミリ秒）の取得処理
 */
private[handler] final case class BoardIndexEnv(
    settings: BoardId => Future[BbsSettings],
    headText: BoardId => Future[String],
    mergedSubjects: BoardId => Future[BbsSubjects],
    session: () => Future[Option[SessionView]],
    authEnabled: Boolean,
    imgurClientId: String,
    nowMillis: () => Double
)

/** 板topハンドラ */
object BoardHandler {

  /**
   * 板トップ
   *
   * 板トップのスレッド一覧（subback）画面を描画します
   * 不正な板名が指定された場合は404を返す
   *
   * @param c リクエストコンテキスト
   * @return スレッド一覧画面または404レスポンスを返すPromise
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
          session = () => SessionReader.fromRequest(c).map(_.map(_.view)),
          authEnabled = AuthEnv.settings(bindings).isDefined,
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
            layout.authModal = props.authEnabled
            c.renderPage(BoardIndexView.Component(props).rawElement, layout).toFuture
          }
        } yield {
          if props.authEnabled then {
            res.headers.set("Cache-Control", "private, no-cache")
            res.headers.append("Vary", "Cookie")
          }
          res
        }).toJSPromise
    }
  }

  /**
   * 不正な板名に対する404レスポンスを生成します
   *
   * 404画面に板名をそのまま出力するため、HTMLエスケープを実施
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
   * 板設定、案内文、スレッド一覧、セッションを並行して取得
   * いずれかの取得に失敗した場合はFutureの失敗
   *
   * @param board 板ID
   * @param query スレッドの検索語
   * @param sort 並び順（new、speed、res）
   * @return 依存を受け取って板トップのpropsを返す処理
   */
  private[handler] def load(board: BoardId, query: String, sort: String): Kleisli[Future, BoardIndexEnv, BoardIndexProps] =
    Kleisli { env =>
      val settingsF = env.settings(board)
      val headF = env.headText(board)
      val subjectsF = env.mergedSubjects(board)
      val sessionF = env.session()
      for {
        settings <- settingsF
        head <- headF
        subjects <- subjectsF
        session <- sessionF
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
          now = now,
          authEnabled = env.authEnabled,
          session = session,
          returnPath = s"/${board.value}/"
        )
      }
    }
}
