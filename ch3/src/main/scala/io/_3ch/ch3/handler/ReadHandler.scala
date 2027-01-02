package io._3ch.ch3.handler

import io._3ch.ch3.di.ServiceDependencies
import cats.data.Kleisli
import hx4s.annotation.route
import io._3ch.ch3.external.hono.{HonoContextFacade, RenderProps}
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.external.web.{Response, URL}
import io._3ch.ch3.model.posting.GlobalThread
import io._3ch.ch3.model.entity.{BoardMenuEntry, Post, ThreadSettings, ThreadStatus}
import io._3ch.ch3.middleware.ErrorResponses
import io._3ch.ch3.service.MenuService
import io._3ch.ch3.views.{ThreadPageProps, ThreadPageView}
import io._3ch.ch3.views.components.subback.PostingFormProps
import io._3ch.ch3.common.model.{BoardId, ThreadKey}
import io._3ch.ch3.common.model.federation.Threadiverse

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel
import scala.scalajs.js.JSConverters.*

/**
  * スレッド表示ハンドラ
  */
object ReadHandler {

  /**
    * スレッド画面の依存
    *
    * @param settings 板設定とスレ設定の取得
    * @param posts レス一覧の取得
    * @param menu 左メニューに出す板の取得
    * @param form 返信フォームの設定
    */
  private final case class Env(
      settings: (BoardId, ThreadKey) => Future[Option[ThreadSettings]],
      posts: (BoardId, ThreadKey) => Future[Vector[Post]],
      menu: () => Future[Vector[BoardMenuEntry]],
      form: PostingFormProps
  )

  /**
    * 全レス表示
    *
    * スレッドの全レスを表示します
    * 板IDかスレッドキーの形式が不正か、表示するレスが無い -> 404
    * 取得失敗 -> 500
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> スレッド画面 | 失敗 -> エラー)
    */
  @route("test/read.cgi/[bbs]/[key]/index")
  @JSExportTopLevel("readThreadHandler", "server")
  def index(c: HonoContextFacade): js.Promise[Response] = serve(c, "")

  /**
    * レス範囲指定表示
    *
    * 指定した範囲のレスを表示します
    * 板ID・スレッドキー・範囲の指定が不正か、表示するレスが無い -> 404
    * 取得失敗 -> 500
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 指定した範囲のスレッド画面 | 失敗 -> エラー)
    */
  @route("test/read.cgi/[bbs]/[key]/[selection]/index")
  @JSExportTopLevel("readRangeHandler", "server")
  def range(c: HonoContextFacade): js.Promise[Response] = serve(c, c.req.param("selection").getOrElse(""))

  /** 末尾から件数を指定する範囲（l50 など） */
  private val latest = "l([1-9][0-9]{0,8})".r

  /** レス番号1件の指定 */
  private val single = "([1-9][0-9]{0,8})".r

  /** 開始と終了の番号の指定（終了は省略可） */
  private val interval = "([1-9][0-9]{0,8})-([1-9][0-9]{0,8})?".r

  private def bounds(selection: String): Option[Int => (Int, Int)] = selection match {
    case ""                                                         => Some(size => (0, size))
    case latest(count)                                              => Some(size => (math.max(0, size - count.toInt), size))
    case single(n)                                                  => Some(_ => (n.toInt - 1, n.toInt))
    case interval(from, to) if to == null || from.toInt <= to.toInt =>
      Some(size => (from.toInt - 1, Option(to).fold(size)(_.toInt)))
    case _ => None
  }

  private def serve(c: HonoContextFacade, selection: String): js.Promise[Response] = {
    val path = new URL(c.request.url).pathname
    val target = for {
      raw <- c.req.param("bbs").toOption
      key <- c.req.param("key").toOption.filter(_.matches("[0-9]{10}"))
      board <- BoardId.create(raw).toOption
      owner <- BoardId.create(if GlobalThread.kindOf(key).isDefined then GlobalThread.board else raw).toOption
      thread <- ThreadKey.parse(key).toOption
      select <- bounds(selection)
    } yield (board, owner, thread, key, select)

    ErrorResponses.guard(path) {
      target match {
        case None                                      => Future.successful(ErrorResponses.notFound(path))
        case Some((board, owner, thread, key, select)) =>
          val time = math.floor(js.Date.now() / 1000).toLong.toString
          val form = PostingFormProps(board, time, Some(thread), c.env.IMGUR_CLIENT_ID.getOrElse(""))
          val deps = ServiceDependencies.replyThread(c.env)
          val env = Env(deps.findSettings, deps.listPosts, () => MenuService.boards(ServiceDependencies.menu(c.env)), form)
          load(
            owner,
            thread,
            s"/test/read.cgi/${board.value}/$key/",
            select,
            selection.isEmpty || selection.startsWith("l") || selection.endsWith("-")
          ).run(env).flatMap {
            case None        => Future.successful(ErrorResponses.notFound(path))
            case Some(props) =>
              val layout = new RenderProps {}
              layout.title = props.title
              c.renderPage(ThreadPageView.Component(props).rawElement, layout).toFuture
          }
      }
    }.toJSPromise
  }

  private def load(
      owner: BoardId,
      thread: ThreadKey,
      url: String,
      select: Int => (Int, Int),
      follows: Boolean
  ): Kleisli[Future, Env, Option[ThreadPageProps]] = Kleisli { env =>
    env.settings(owner, thread).flatMap {
      case Some(info) if info.status != ThreadStatus.Deleted =>
        env.posts(owner, thread).zip(env.menu()).map { (posts, menu) =>
          val (start, end) = select(posts.size)
          val shown = posts.slice(start, end)
          val settings = info.boardSettingTxt.merged(info.threadSettingTxt)
          val visible = List("BBS_NONAME_NAME", "BBS_ID", "BBS_SLIP", "BBS_PHOEBE", "BBS_DISABLE_NUSI", Threadiverse.SettingName)
          val boardTitle = if owner == env.form.bbs then info.boardSettingTxt.orElse("BBS_TITLE", owner.value) else env.form.bbs.value
          Option.when(shown.nonEmpty)(ThreadPageProps(
            posts.headOption.flatMap(_.datLine.split("<>", 5).lift(4)).getOrElse(""),
            shown.map(_.datLine + "\n").mkString,
            start + 1,
            follows,
            url,
            env.form,
            boardTitle,
            posts.headOption.flatMap(_.datLine.split("<>", 5).lift(3)).getOrElse(""),
            visible.flatMap(key => settings.get(key).map(value => s"$key=$value")),
            menu
          ))
        }
      case _ => Future.successful(None)
    }
  }
}
