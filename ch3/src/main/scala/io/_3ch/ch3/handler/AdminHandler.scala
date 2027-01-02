package io._3ch.ch3.handler

import hx4s.annotation.route
import io._3ch.ch3.di.{AuthDependencies, FederationDependencies, ServiceDependencies}
import io._3ch.ch3.external.cloudflare.*
import io._3ch.ch3.external.hono.HonoContextFacade
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.external.web.{Request, Response, TextEncoder, URL}
import io._3ch.ch3.middleware.{RequestOrigin, SessionCookie}
import io._3ch.ch3.model.auth.AdminOperation
import io._3ch.ch3.model.entity.{Role, ThreadStatus}
import io._3ch.ch3.model.posting.moderation.{ModerationRuleSet, ThreadCreationSettings, ThreadModeration, ThreadModerationError}
import io._3ch.ch3.service.auth.AdminAccess.Target
import io._3ch.ch3.service.auth.{AdminAccess, SessionService}
import io._3ch.ch3.service.federation.{FederationPublishService, FederationRelationService}
import io._3ch.ch3.service.posting.ArchiveIndexService
import io._3ch.ch3.service.{BoardAdminService, BoardService, ThreadAdminService}
import io._3ch.ch3.util.{Responses, WebHash}
import io._3ch.ch3.views.{AdminText, PostingText}
import io._3ch.ch3.common.model.posting.SettingNote
import io._3ch.ch3.common.model.{BbsSettings, BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * 管理画面用ハンドラ
  */
object AdminHandler {
  import AdminText.escape

  /** 操作の本文の最大のバイト数 */
  private val MaxBodyLength = 262144

  private def str(v: js.Any): String = js.Dynamic.global.String(v).asInstanceOf[String]
  private def truth(v: js.Any): Boolean = js.Dynamic.global.Boolean(v).asInstanceOf[Boolean]
  private def blank(v: js.Any): String = if truth(v) then str(v) else ""
  private def fail(message: String): Nothing = throw js.JavaScriptException(new js.Error(message))
  private def board(v: js.Any): BoardId = BoardId.create(blank(v)).fold(_ => fail("板名が不正です。"), identity)
  private def key(v: js.Any): ThreadKey = {
    val text = blank(v)
    ThreadKey.parse(text).toOption.filter(_ => text.length == 10).getOrElse(fail("keyは10桁の数字で指定してください。"))
  }
  private def input(name: String, value: String, label: String): String =
    s"""<label>$label <input name="$name" value="${escape(value)}" required></label>"""
  private def area(name: String, value: String, label: String): String =
    s"""<label>$label<textarea name="$name" rows="16">${escape(value)}</textarea></label>"""
  private def form(body: String, action: String, label: String = "保存"): String =
    s"""<form method="post">$body<button name="action" value="$action">$label</button></form>"""
  private def text(e: WorkerEnv, file: String): Future[String] =
    e.ch3www.get(file).toFuture.flatMap(o => if o == null then Future.successful("") else o.text().toFuture)

  /** スレ立て規制の設定キーと入力欄の名前 */
  private val creationSettingFields = List(
    "BBS_THREAD_TATESUGI" -> "照合するスレ立ての件数",
    "BBS_THREAD_TATESUGI_RESET" -> "照合する期間（秒）",
    "BBS_THREAD_JUNBAN_AS_ONLY" -> "県で分けずAS全体を対象にするASN（空白・カンマ区切り）"
  )
  private def saved(result: Future[Either[BoardAdminService.Rejection, Unit]]): Future[Unit] = result.map(_.fold(
    {
      case BoardAdminService.Rejection.InvalidSettings(reason) => fail(PostingText.creationSettingsMessage(reason))
      case BoardAdminService.Rejection.Conflict                => fail("他の操作で板設定が更新されました。画面を開き直してから保存してください。")
    },
    identity
  ))

  /**
    * 入力した文字列を、datに入れる形に変換します
    *
    * @param v 入力した文字列
    * @return エスケープ済みの文字列
    */
  private def escapePost(v: js.Any): String = escape(blank(v)).replaceAll("\r?\n", " <br> ")

  /**
    * 板から外部Actorへのフォローとブロックを変更します
    *
    * @param e Workersの実行環境
    * @param access 認証した管理者
    * @param bbs 板ID
    * @param data 入力
    */
  private def saveFederation(e: WorkerEnv, access: AdminAccess, bbs: BoardId, data: js.Dynamic): Future[Unit] = {
    val action = str(data.action) match {
      case "followActor"   => FederationRelationService.Action.Follow
      case "unfollowActor" => FederationRelationService.Action.Unfollow
      case "blockActor"    => FederationRelationService.Action.Block
      case _               => FederationRelationService.Action.Unblock
    }
    val target = blank(data.actor).trim
    for {
      _ <- access.authorize(
        AdminOperation.SaveFederation,
        boardTarget(bbs).copy(details = Map("action" -> str(data.action), "actor" -> target))
      )
      deps = FederationDependencies.from(e).getOrElse(fail("連合が設定されていません。"))
      result <- FederationRelationService.change(deps.relations).run(FederationRelationService.Input(bbs, target, action))
    } yield result.fold(rejection => fail(AdminText.federationError(rejection)), identity)
  }

  private def federationSection(e: WorkerEnv, bbs: BoardId): Future[String] =
    FederationDependencies.from(e).fold(Future.successful("")) { deps =>
      FederationRelationService.list(deps.relations).run(bbs).map(_.fold("") { relations =>
        AdminText.federation(relations) +
          form(input("actor", "", "外部のアカウント（@user@example.com か ActorのURI）"), "followActor", "フォロー") +
          form(input("actor", "", "外部のアカウント"), "unfollowActor", "フォロー解除") +
          form(input("actor", "", "外部のアカウント"), "blockActor", "ブロック") +
          form(input("actor", "", "外部のアカウント"), "unblockActor", "ブロック解除")
      })
    }

  private def moderation(data: js.Dynamic): ThreadModeration = {
    def number: Int = blank(data.number).trim.toIntOption.getOrElse(fail(AdminText.moderationError(ThreadModerationError.PostMissing)))
    str(data.action) match {
      case "delete"    => ThreadModeration.Delete
      case "stop"      => ThreadModeration.Stop
      case "resume"    => ThreadModeration.Resume
      case "editRes"   => ThreadModeration.EditPost(number, escapePost(data.name), escapePost(data.mail), escapePost(data.message))
      case "deleteRes" => ThreadModeration.DeletePost(number)
      case "move"      => ThreadModeration.Move(board(data.targetBoard), key(data.targetKey))
      case _           => fail("操作が不正です。")
    }
  }
  private def boardTarget(bbs: BoardId): Target = Target(Seq(Some(bbs)), "board", bbs.value)

  /**
    * スレッドの操作の対象を生成します
    *
    * 移動は移動先の板の権限も要る
    *
    * @param input スレッドの操作の入力
    * @return 操作の対象
    */
  private def threadTarget(input: ThreadAdminService.ModerationInput): Target = {
    val (boards, details) = input.action match {
      case ThreadModeration.Move(bbs, k)              => (Seq(Some(bbs)), Map("to" -> s"${bbs.value}/${k.value}"))
      case ThreadModeration.EditPost(number, _, _, _) => (Nil, Map("res" -> number.toString))
      case ThreadModeration.DeletePost(number)        => (Nil, Map("res" -> number.toString))
      case ThreadModeration.Delete | ThreadModeration.Stop | ThreadModeration.Resume => (Nil, Map.empty[String, String])
    }
    Target(Some(input.board) +: boards, "thread", s"${input.board.value}/${input.key.value}", details)
  }
  private def creationForm(settings: BbsSettings): String = {
    val parsed = ThreadCreationSettings.fromSettings(settings)
    val values = parsed.toOption.map { p =>
      Map(
        "BBS_THREAD_TATESUGI" -> p.tatesugi.toString,
        "BBS_THREAD_TATESUGI_RESET" -> p.reset.toString,
        "BBS_THREAD_JUNBAN_AS_ONLY" -> p.asOnly.toList.sorted.mkString(" ")
      )
    }.getOrElse(settings.value)
    val fields = creationSettingFields.map { (name, label) =>
      s"""<label>$label <input name="$name" value="${escape(values.getOrElse(name, ""))}"></label>"""
    }.mkString
    "<h2>スレ立て規制</h2><p>直近の指定件数・期間内に、同じアカウント・IP・回線（AS、県。海外は海外全体）・端末からスレが立っていれば拒否します。件数0で無効にします。</p>" +
      parsed.left.toOption.fold("")(reason => s"<p>${escape(PostingText.creationSettingsMessage(reason))}</p>") +
      form(fields, "saveCreationLimit", "スレ立て規制を保存")
  }
  private def editable(v: String): String = {
    val entities = Map("&lt;" -> "<", "&gt;" -> ">", "&quot;" -> "\"", "&apos;" -> "'", "&amp;" -> "&")
    val replace: js.Function1[String, String] = s => entities(s)
    v.asInstanceOf[js.Dynamic].replace(
      new js.RegExp(" ?<br\\s*/?>(?: )?", "gi"),
      "\n"
    ).replace(new js.RegExp("&(?:lt|gt|quot|apos|amp);", "g"), replace).asInstanceOf[String]
  }

  /**
    * 管理画面
    *
    * 管理者を認証し、URLに対応する画面を表示します
    * 権限を付与されたアカウントのセッションか、サーバーの管理者のBasic認証を受け付ける
    * 管理者パスワードも認証の設定も無い -> 503
    * どちらの認証にも失敗 -> 401
    * 権限の無い画面と、対象外の板の画面 -> 403
    * 存在しない画面 -> 404
    * 入力の誤りや処理の失敗 -> 400
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 管理画面 | 失敗 -> エラー)
    */
  @route("admin/index")
  @route("admin/[page]/index")
  @JSExportTopLevel("adminPageHandler", "server")
  def page(c: HonoContextFacade): js.Promise[Response] = withAccess(c.request, c.env)(show(c.request, c.env, _, _))

  /**
    * 管理画面の操作
    *
    * 管理者を認証し、URLに対応する画面の操作を行います
    * 認証の方法とエラーは page と同じ
    * アカウントのセッションがある状態での、自サイト以外からの操作 -> 403
    *
    * POSTは末尾のスラッシュを補う転送の対象外なので、スラッシュの有無の両方を受け付ける
    *
    * @param c リクエストコンテキスト
    * @return Promise(成功 -> 元の画面への303 | 失敗 -> エラー)
    */
  @route("admin/[...page]", "POST")
  @JSExportTopLevel("adminSaveHandler", "server")
  def save(c: HonoContextFacade): js.Promise[Response] = withAccess(c.request, c.env)(operate(c.request, c.env, _, _))

  /**
    * 管理者を認証してから処理します
    *
    * @param r リクエスト
    * @param e Workersの実行環境
    * @param f 操作する人の権限と応答のヘッダーを受け取る処理
    * @return Promise(成功 -> 処理の応答 | 失敗 -> エラー)
    */
  private def withAccess(r: Request, e: WorkerEnv)(f: (AdminAccess, js.Dictionary[String]) => Future[Response]): js.Promise[Response] = {
    val env = e.asInstanceOf[js.Dynamic]
    val headers = js.Dictionary(
      "content-type" -> "text/html; charset=utf-8",
      "cache-control" -> "no-store",
      "x-content-type-options" -> "nosniff",
      "referrer-policy" -> "no-referrer",
      "content-security-policy" ->
        "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'"
    )
    val hasPassword = truth(env.ADMIN_PASSWORD)
    if !hasPassword && AuthDependencies.from(e).isEmpty then js.Promise.resolve(Responses.response("管理者パスワードが未設定です。", 503, headers))
    else
      (for {
        isOperator <- if hasPassword then verifyBasic(r, env) else Future.successful(false)
        access <- AdminAccess.resolve(ServiceDependencies.adminAccess(e)).run(AdminAccess.Input(
          SessionService.Attempt(SessionCookie.read(r), SessionCookie.client(r)),
          isOperator
        ))
        response <- if access.isAllowed then {
          // アカウントのセッションの操作では Origin を確かめるので、フォームの送信で Origin が null にならないようにする
          if access.member.nonEmpty then headers("referrer-policy") = "same-origin"
          f(access, headers).recover(failed(headers))
        } else {
          if hasPassword then headers("www-authenticate") = "Basic realm=\"3ch admin\", charset=\"UTF-8\""
          Future.successful(Responses.response("管理者認証が必要です。権限のあるアカウントでログインしてから開き直してください。", 401, headers))
        }
      } yield response).toJSPromise
  }

  /**
    * サーバーの管理者のBasic認証を確かめます
    *
    * @param r リクエスト
    * @param env Workersの実行環境
    * @return 認証できたか
    */
  private def verifyBasic(r: Request, env: js.Dynamic): Future[Boolean] = {
    val username = if truth(env.ADMIN_USER) then str(env.ADMIN_USER) else "admin"
    val credentialBytes = new TextEncoder().encode(s"$username:${str(env.ADMIN_PASSWORD)}")
    val credentials = (0 until credentialBytes.length).map(i => credentialBytes(i).toChar).mkString
    val expected = "Basic " + js.Dynamic.global.btoa(credentials).asInstanceOf[String]
    for {
      left <- WebHash.hash("SHA-256", expected).toFuture
      right <- WebHash.hash("SHA-256", Option(r.headers.get("authorization")).getOrElse("")).toFuture
    } yield left == right
  }

  /**
    * ページ全体の権限を確かめます
    *
    * 権限が無ければ403のページにする
    *
    * @param allowed 権限があるか
    * @throws AdminAccess.Denied 権限が無い
    */
  private def require(allowed: Boolean): Unit = if !allowed then throw new AdminAccess.Denied

  private def html(content: String, status: Int, headers: js.Dictionary[String]): Response =
    Responses.response(AdminText.page(content), status, headers)

  private def failed(headers: js.Dictionary[String]): PartialFunction[Throwable, Response] = {
    case ex: AdminAccess.Denied => html(s"<h1>権限がありません</h1><p>${escape(ex.getMessage)}</p>", 403, headers)
    case ex                     =>
      val message = ex match {
        case x: js.JavaScriptException => blank(x.exception.asInstanceOf[js.Dynamic].message)
        case _                         => ex.getMessage
      }
      html(
        s"<h1>処理できませんでした</h1><p>${escape(message)}</p><p>ブラウザーで戻り、入力内容を確認してください。</p>",
        400,
        headers
      )
  }

  private def show(r: Request, e: WorkerEnv, access: AdminAccess, headers: js.Dictionary[String]): Future[Response] = {
    val url = new URL(r.url)
    Future.unit.flatMap(_ => render(url.pathname.stripSuffix("/"), url, e, access))
      .map { case (content, status) => html(content, status, headers) }
  }

  private def operate(r: Request, e: WorkerEnv, access: AdminAccess, headers: js.Dictionary[String]): Future[Response] = {
    val url = new URL(r.url)
    val path = url.pathname.stripSuffix("/")
    Future.unit.flatMap { _ =>
      // Cookie のセッションが別のサイトから使われないようにする
      // Basic認証だけの操作は従来どおり Origin を問わない
      if access.member.nonEmpty && !RequestOrigin.isSame(r) then throw new AdminAccess.Denied
      if Option(r.headers.get("content-length")).flatMap(_.toDoubleOption).exists(_ > MaxBodyLength) then fail("入力が大きすぎます。")
      r.text().toFuture
    }.flatMap { body =>
      if new TextEncoder().encode(body).length > MaxBodyLength then fail("入力が大きすぎます。")
      val data = js.Dynamic.global.Object.fromEntries(js.Dynamic.newInstance(js.Dynamic.global.URLSearchParams)(body))
      val save: Future[Unit] = path match {
        case "/admin/board" =>
          val bbs = board(url.searchParams.get("bbs"))
          str(data.action) match {
            case "save" =>
              val input = BoardAdminService.SaveInput(bbs, blank(data.settings), blank(data.head))
              access.authorize(AdminOperation.SaveBoard, boardTarget(bbs)).flatMap { _ =>
                saved(BoardAdminService.save(ServiceDependencies.boardAdmin(e)).run(input))
              }
            case "saveCreationLimit" =>
              val fields = creationSettingFields.map { (name, _) =>
                val value = blank(data.selectDynamic(name))
                if (value.contains('\r') || value.contains('\n')) fail("スレ立て規制の入力に改行は使用できません。")
                name -> value.trim
              }
              val input = BoardAdminService.CreationLimitInput(bbs, fields)
              access.authorize(AdminOperation.SaveCreationLimit, boardTarget(bbs)).flatMap { _ =>
                saved(BoardAdminService.saveCreationLimit(ServiceDependencies.boardAdmin(e)).run(input))
              }
            case "followActor" | "unfollowActor" | "blockActor" | "unblockActor" => saveFederation(e, access, bbs, data)
            case _                                                               => fail("操作が不正です。")
          }
        case "/admin/access" | "/admin/ngwords" =>
          ModerationRuleSet.parse(blank(data.rules)).left.foreach(error => fail(AdminText.ruleError(error)))
          val (operation, file) =
            if path.endsWith("access") then (AdminOperation.SaveAccessRules, "deny.cgi")
            else (AdminOperation.SaveNgWords, "ngwords.cgi")
          access.authorize(operation, Target(Seq(None), "rules", file))
            .flatMap(_ => e.ch3www.put(file, blank(data.rules)).toFuture).map(_ => ())
        case "/admin/thread" =>
          val bbs = board(url.searchParams.get("bbs")); val k = key(url.searchParams.get("key"))
          if str(data.action) == "repairArchiveIndex" then
            access.authorize(AdminOperation.RepairArchiveIndex, Target(Seq(Some(bbs)), "thread", s"${bbs.value}/${k.value}"))
              .flatMap(_ => ArchiveIndexService.repair(ServiceDependencies.archiveIndex(e)).run((bbs, k)))
              .map(found => if !found then fail(AdminText.moderationError(ThreadModerationError.ThreadMissing)))
          else {
            val input = ThreadAdminService.ModerationInput(bbs, k, moderation(data))
            access.authorize(AdminOperation.of(input.action), threadTarget(input))
              .flatMap(_ => ThreadAdminService.moderate(ServiceDependencies.threadAdmin(e)).run(input))
              .map(_.fold(error => fail(AdminText.moderationError(error)), identity))
              .flatMap { _ =>
                FederationDependencies.moderate(e)(FederationPublishService.ModerationInput(input.board, input.key, input.action))
              }
          }
        case _ => fail("操作先が不正です。")
      }
      save.map { _ =>
        headers("location") = path + url.search
        Responses.response(null, 303, headers)
      }
    }
  }

  private def render(path: String, url: URL, e: WorkerEnv, access: AdminAccess): Future[(String, Int)] = {
    val html: PartialFunction[String, Future[String]] = {
      case "/admin" =>
        Future.successful("<h1>管理画面top</h1>" + AdminText.principal(access) + "<p>板名を指定して管理対象を開いてください。</p><form action=\"/admin/board\">" +
          input("bbs", "", "板名") +
          "<button>板管理</button></form><form action=\"/admin/threads\">" + input("bbs", "", "板名") + "<button>スレ管理</button></form>")
      case "/admin/board" =>
        val bbs = board(url.searchParams.get("bbs"))
        require(access.permits(Role.Regulater, Some(bbs)))
        for {
          found <- BoardService.board(ServiceDependencies.board(e)).run(bbs)
          federation <- federationSection(e, bbs)
        } yield {
          s"<h1>板管理: ${bbs.value}</h1>" + creationForm(found.settingTxt) +
            form(area("head", found.headTxt, "head.txt") + area("settings", found.settingTxt.toString, "SETTING.TXT"), "save") + federation
        }
      case "/admin/threads" =>
        val bbs = board(url.searchParams.get("bbs"))
        require(access.covers(bbs))
        val deps = ServiceDependencies.board(e)
        for {
          subjects <- BoardService.subjects(deps).map(_.subjects).run(bbs)
          stopped <- BoardService.threadKeys(deps).run((bbs, ThreadStatus.Stopped))
          removed <- BoardService.threadKeys(deps).run((bbs, ThreadStatus.Deleted))
        } yield {
          val name = bbs.value
          val out = new StringBuilder(s"""<h1>スレ管理: $name</h1><form action="/admin/thread">${input(
              "bbs",
              name,
              "板名"
            )}${input("key", "", "key")}<button>開く</button></form><h2>公開中</h2><ul>""")
          subjects.value.foreach { subject =>
            out.append(s"""<li><a href="/admin/thread?bbs=$name&amp;key=${subject.key.value}">${escape(subject.toString)}</a></li>""")
          }
          Seq("停止中" -> stopped, "削除・移動済み（ログ保持）" -> removed).foreach { (heading, keys) =>
            out.append(s"</ul><h2>$heading</h2><ul>")
            keys.map(_.value).foreach(k => out.append(s"""<li><a href="/admin/thread?bbs=$name&amp;key=$k">$k</a></li>"""))
          }
          out.append("</ul>").toString
        }
      case "/admin/thread" =>
        val bbs = board(url.searchParams.get("bbs")); val k = key(url.searchParams.get("key"))
        require(access.covers(bbs))
        val canModerate = access.permits(Role.Deleter, Some(bbs))
        val canInspect = access.permits(Role.Inspector, Some(bbs))
        val audited =
          if canInspect && access.member.nonEmpty then
            access.authorize(AdminOperation.InspectPosters, Target(Seq(Some(bbs)), "thread", s"${bbs.value}/${k.value}"))
          else Future.unit
        audited.flatMap(_ => ThreadAdminService.inspect(ServiceDependencies.threadAdmin(e)).run((bbs, k))).map(_.fold(
          fail(AdminText.moderationError(ThreadModerationError.ThreadMissing))
        ) { found =>
          val stopped = found.thread.status == ThreadStatus.Stopped
          val state = found.thread.status match {
            case ThreadStatus.Deleted => "削除・移動済み"
            case ThreadStatus.Stopped => "停止中"
            case ThreadStatus.Active  => "公開中"
          }
          val (name, number) = (bbs.value, k.value.toString)
          val out = new StringBuilder(
            s"""<h1>スレ管理: $name/$number</h1><p><a href="/admin/threads?bbs=$name">一覧へ</a></p><p>状態: $state</p>"""
          )
          if canModerate then {
            out.append(form("", if stopped then "resume" else "stop", if stopped then "スレ停止解除" else "スレ停止"))
            if found.thread.status != ThreadStatus.Deleted then
              out.append(form("", "repairArchiveIndex", "過去ログ目次に載せ直す"))
            out.append("<details><summary>スレッド削除（本文・投稿者ログは保持）</summary>" + form("", "delete", "公開一覧とdatから削除") + "</details>")
            out.append("<details><summary>スレッド移動（板移動 / key変更）</summary>" +
              form(input("targetBoard", name, "移動先の板") + input("targetKey", number, "移動先key"), "move", "移動する") + "</details>")
          }
          out.append(if canModerate then "<h2>レス一覧・編集・削除</h2>" else "<h2>レス一覧</h2>")
          found.posts.foreach { post =>
            out.append(
              s"<details><summary>${post.resNo}: ${escape(post.name)} ${escape(post.date)}</summary><pre>${escape(post.message)}</pre>"
            )
            if canModerate then {
              val hidden = s"""<input type="hidden" name="number" value="${post.resNo}">"""
              out.append(form(
                hidden + input("name", editable(post.name), "名前") +
                  s"""<label>メール<input name="mail" value="${escape(editable(post.mail))}"></label>""" +
                  area("message", editable(SettingNote.split(post.message)._1), "本文（テキスト入力）"),
                "editRes",
                "レスを編集"
              ))
              out.append(form(hidden, "deleteRes", "レスをあぼーん化"))
            }
            out.append("</details>")
          }
          val log =
            if canInspect then s"<pre>${escape(found.logs.map(AdminText.posterLog(_) + "\n").mkString)}</pre>"
            else "<p>この板の投稿者情報を閲覧する権限がありません。</p>"
          val dat = found.posts.map(_.datLine + "\n").mkString
          out.append(s"<h2>投稿者ログ（削除後も保持）</h2>$log<h2>datログ</h2><pre>${escape(dat)}</pre>")
          out.toString
        })
      case "/admin/access" | "/admin/ngwords" =>
        require(access.permits(Role.Regulater, None))
        val isAccess = path.endsWith("access")
        text(e, if isAccess then "deny.cgi" else "ngwords.cgi").map(rules =>
          AdminText.rules(isAccess) + form(area("rules", rules, "規制ルール"), "save")
        )
    }
    html.lift(path).fold(Future.successful(("<h1>ページがありません。</h1>", 404)))(_.map(_ -> 200))
  }
}
