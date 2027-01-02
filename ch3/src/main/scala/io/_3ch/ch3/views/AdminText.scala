package io._3ch.ch3.views

import io._3ch.ch3.service.auth.AdminAccess
import io._3ch.ch3.model.entity.{FollowStatus, PosterLog, Role}
import io._3ch.ch3.model.posting.moderation.{ModerationRuleError, ModerationRuleProblem, ThreadModerationError}
import io._3ch.ch3.service.federation.FederationRelationService
import io._3ch.ch3.common.model.posting.{DatLineFormatter, UserInfo}

/**
  * 管理画面の文言とHTML
  */
object AdminText {

  /**
    * HTMLに埋め込む値をエスケープします
    *
    * @param value 値
    * @return エスケープ済みの文字列（nullの場合は空文字列）
    */
  def escape(value: String): String = Option(value).getOrElse("")
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

  /**
    * 規制ルールの書式の誤りを、行番号付きの文言にします
    *
    * @param error 書式の誤り
    * @return 文言
    */
  def ruleError(error: ModerationRuleError): String = s"${error.line}行目: " +
    (error.problem match {
      case ModerationRuleProblem.Format  => "板<>対象<>NGワード<>動作 の形式で入力してください。"
      case ModerationRuleProblem.Action  => "動作が不正です。"
      case ModerationRuleProblem.Pattern => "正規表現が不正です。"
      case ModerationRuleProblem.Bypass  => "回避レベルは admin・staff・privileged・l10・login のいずれかにしてください。"
    })

  /**
    * スレッド操作を受け付けない理由の文言を返します
    *
    * @param error スレッド操作を受け付けない理由
    * @return 文言
    */
  def moderationError(error: ThreadModerationError): String = error match {
    case ThreadModerationError.ThreadMissing  => "スレッドがありません。"
    case ThreadModerationError.PostMissing    => "レス番号が不正です。"
    case ThreadModerationError.SameThread     => "移動元と移動先が同じです。"
    case ThreadModerationError.TargetUsed     => "移動先のkeyは使用済みです。"
    case ThreadModerationError.AlreadyRemoved => "削除・移動済みスレッドは移動できません。"
  }

  /**
    * 投稿者情報を1行で返します
    *
    * 保存していない市区町村と端末情報は空
    *
    * @param log 投稿者情報
    * @return 投稿者情報1行分（改行は含まない）
    */
  def posterLog(log: PosterLog): String = DatLineFormatter.logLine(
    log.resNo,
    UserInfo(
      uid = log.accountId.getOrElse(""),
      host = log.ip.getOrElse(""),
      asn = log.asn.fold("")(_.toString),
      country = log.country.getOrElse(""),
      region = log.region.getOrElse(""),
      city = "",
      device = "",
      userAgent = log.userAgent.getOrElse("")
    ).text
  )

  /**
    * 操作する人と権限の文言を返します
    *
    * @param access 操作する人の権限
    * @return 操作する人の権限のHTML
    */
  def principal(access: AdminAccess): String = {
    val operator = if (access.isOperator) "<p>サーバーの管理者として認証しています。すべての板を操作できます。</p>" else ""
    access.member.fold(operator) { context =>
      val roles = context.profile.roles.map { granted =>
        val boards = if (granted.targetBoards.isEmpty) "全板" else granted.targetBoards.map(_.value).mkString("、")
        s"<li>${role(granted.rolesId)}: $boards</li>"
      }.mkString
      // ユーザー名は小文字の英数字と _ だけなので、エスケープは要らない
      s"$operator<p>アカウント: ${context.profile.account.username.fold("ユーザーID未設定")(name => s"@$name")}</p><ul>$roles</ul>"
    }
  }

  /**
    * 板の外部Actorとのフォローとブロックを返します
    *
    * @param relations フォローとブロック
    * @return HTML
    */
  def federation(relations: FederationRelationService.Relations): String = {
    val following = relations.following.map { follow =>
      val state = follow.status match {
        case FollowStatus.Pending  => "承認待ち"
        case FollowStatus.Accepted => "承認済み"
        case FollowStatus.Rejected => "拒否"
      }
      s"<li>${escape(follow.followingId)}（$state）</li>"
    }.mkString
    s"<h2>連合</h2><p>板のアカウント: ${escape(relations.handle)}</p><h3>フォロー中</h3><ul>$following</ul>" +
      s"<h3>ブロック中</h3><ul>${relations.blocked.map(id => s"<li>${escape(id)}</li>").mkString}</ul>"
  }

  /**
    * フォローとブロックを変更できない理由を返します
    *
    * @param rejection 理由
    * @return エラーの本文
    */
  def federationError(rejection: FederationRelationService.Rejection): String = rejection match {
    case FederationRelationService.Rejection.BoardMissing     => "板のアカウントがありません。"
    case FederationRelationService.Rejection.ActorUnavailable => "外部のアカウントを取得できませんでした。"
  }

  private def role(role: Role): String = role match {
    case Role.Regulater => "規制（板設定・スレ立て規制。全板の権限ならアクセス規制・NGワード）"
    case Role.Deleter   => "削除（スレッドの停止・削除・移動、レスの編集・あぼーん）"
    case Role.Inspector => "投稿者情報の閲覧"
  }

  /**
    * 規制ルール画面の見出しと書式の説明を生成します
    *
    * @param access アクセス規制の画面か（falseはNGワードの画面）
    * @return HTML
    */
  def rules(access: Boolean): String = "<h1>" + (if access then "アクセス規制登録" else "NGワード設定") +
    "</h1><p>1行に「板の正規表現&lt;&gt;投稿者情報の正規表現&lt;&gt;NGワードの正規表現&lt;&gt;動作」。空欄は全対象。# で始まる行はコメントです。</p><p>動作: deny（拒否）、mark（注意表示）、TateDame（スレ立て禁止）、md5（拒否）。5列目に回避レベル（admin・staff・privileged・l10・login）を書くと、その投稿者にはこの行を適用しません。省略すると privileged（権限者とキャップ）です。対象例: IP:192\\.0\\.2\\.1(?: |$)、AS1234-。NGは名前・メール・本文・タイトルに適用します。</p><p>例: " +
    (if access then "^test$&lt;&gt;IP:192\\.0\\.2\\.1(?: |$)&lt;&gt;&lt;&gt;deny" else "^test$&lt;&gt;&lt;&gt;禁止語&lt;&gt;deny") + "</p>"

  /**
    * 管理画面のページを生成します
    *
    * @param content 本文のHTML
    * @return ページ全体のHTML
    */
  def page(content: String): String =
    "<!doctype html><html lang=\"ja\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\"><title>3ch 管理画面</title><style>body{font:16px sans-serif;max-width:1100px;margin:2rem auto;padding:0 1rem;color:#172435;background:#f6f8fb}nav{display:flex;gap:1rem;flex-wrap:wrap}form,details{background:white;padding:1rem;margin:1rem 0;border:1px solid #ccd4de;border-radius:6px}label{display:block;margin:.5rem 0}textarea{display:block;width:100%;box-sizing:border-box;font:14px monospace}input{padding:.4rem}button{padding:.6rem 1rem;cursor:pointer}pre{white-space:pre-wrap;overflow-wrap:anywhere}summary{cursor:pointer}</style><nav><a href=\"/admin/\">管理画面top</a><a href=\"/admin/access\">アクセス規制</a><a href=\"/admin/ngwords\">NGワード</a></nav><hr>" +
      content + "</html>"
}
