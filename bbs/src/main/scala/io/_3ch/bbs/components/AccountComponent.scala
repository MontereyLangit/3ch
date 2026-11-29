package io._3ch.bbs.components

import io._3ch.bbs.components.layout.{FooterComponent, HeaderComponent, HeaderProps}
import io._3ch.bbs.generated.IslandComponents
import io._3ch.common.domain.account.{AccountKind, Roles, SessionView}
import io._3ch.common.domain.device.DeviceGranularity
import io._3ch.common.islands
import io._3ch.common.text.JstTime
import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

final case class AccountPostProps(t: Double, bbs: String, key: String, title: String, resNum: Int, excerpt: String, network: String)
final case class AccountTokenWarningProps(t: Double, uaLabel: String)
final case class AccountTokenProps(
    id: String,
    label: String,
    issuedAt: Double = 0,
    expiresAt: Double = 0,
    boundAt: Option[Double] = None,
    lastUsedAt: Option[Double] = None,
    revokedAt: Option[Double] = None,
    revokeReason: Option[String] = None,
    replacedTokenAt: Option[Double] = None,
    recentPosts: Seq[AccountPostProps] = Nil,
    warnings: Seq[AccountTokenWarningProps] = Nil
)

/** 本人のキャップ。照合値とパスワードは持たない */
final case class AccountCapProps(
    id: String,
    name: String,
    strong: Boolean,
    issuedAt: Double,
    revokedAt: Option[Double] = None,
    recentPosts: Seq[AccountPostProps] = Nil
)

/** アカウント設定画面の表示情報。device は、この端末の Cookie にある端末ハッシュの粒度。roles はキャップの発行欄を出し分けるのに使う */
final case class AccountProps(
    uid: String,
    lv: Int,
    tokens: Seq[AccountTokenProps] = Nil,
    activeCount: Int = 0,
    nowSeconds: Double = js.Date.now() / 1000,
    kind: AccountKind = AccountKind.Client,
    expiresAt: Option[Double] = None,
    device: Option[DeviceGranularity] = None,
    deviceCount: Int = 0,
    caps: Seq[AccountCapProps] = Nil,
    roles: Roles = Roles(),
    email: Option[String] = None,
    pendingEmail: Option[String] = None,
    mailEnabled: Boolean = false,
    notice: String = "",
    google: Boolean = false
)

/** アカウントの表示情報を示し、専ブラ用キーとログアウトを操作する画面 */
object AccountComponent {
  private def postProps(p: AccountPostProps): islands.AccountPostItemProps = new islands.AccountPostItemProps {
    val t = p.t
    val bbs = p.bbs
    val key = p.key
    val title = p.title
    val resNum = p.resNum
    val excerpt = p.excerpt
    val network = p.network
  }
  private def capProps(cap: AccountCapProps): islands.AccountCapItemProps = new islands.AccountCapItemProps {
    val id = cap.id
    val name = cap.name
    val strong = cap.strong
    val issuedAt = cap.issuedAt
    val recentPosts = cap.recentPosts.map(postProps).toJSArray
    val revokedAt = cap.revokedAt.orUndefined
  }
  private def warningProps(w: AccountTokenWarningProps): islands.AccountTokenWarningProps = new islands.AccountTokenWarningProps {
    val t = w.t
    val uaLabel = w.uaLabel
  }
  private def tokenProps(token: AccountTokenProps): islands.AccountTokenItemProps = new islands.AccountTokenItemProps {
    val id = token.id
    val label = token.label
    val issuedAt = token.issuedAt
    val expiresAt = token.expiresAt
    val recentPosts = token.recentPosts.map(postProps).toJSArray
    val warnings = token.warnings.map(warningProps).toJSArray
    val boundAt = token.boundAt.orUndefined
    val lastUsedAt = token.lastUsedAt.orUndefined
    val revokedAt = token.revokedAt.orUndefined
    val replacedTokenAt = token.replacedTokenAt.orUndefined
    val revokeReason = token.revokeReason.orUndefined
  }
  private def kindLabel(kind: AccountKind): String = kind match {
    case AccountKind.Client   => "かんたん登録（クライアントID）"
    case AccountKind.Password => "ID・パスワード"
    case AccountKind.Google   => "Google"
  }
  private def deviceLabel(device: Option[DeviceGranularity]): String = device match {
    case Some(DeviceGranularity.Personal) => "準個体（p）"
    case Some(DeviceGranularity.Class)    => "機種クラス（g）"
    case Some(DeviceGranularity.Unknown)  => "不明（u）"
    case None                             => "端末情報なし"
  }
  private val term = "font-bold text-[#697785]"
  final val Component = ScalaFnComponent[AccountProps] { props =>
    <.div(
      ^.className := "min-h-screen bg-[#fafafa] text-sm text-[#333]",
      HeaderComponent.AuthComponent(HeaderProps(true, Some(SessionView(props.uid, props.lv)), "/auth/account")),
      <.main(
        ^.className := "mx-auto max-w-3xl p-4",
        <.h1(^.className := "mb-3 text-lg font-bold", "アカウント設定"),
        if props.notice.nonEmpty then <.p(^.role := "alert", ^.className := "mb-3 text-[#f00]", props.notice) else EmptyVdom,
        <.section(
          ^.className := "border border-[#d6dce3] bg-white p-4",
          <.h2(^.className := "mb-2 font-bold", "■ アカウント"),
          <.dl(
            ^.className := "grid grid-cols-[7em_minmax(0,1fr)] gap-x-3 gap-y-2",
            <.dt(^.className := term, "ユーザーID"),
            <.dd(<.b(s"@${props.uid}"), <.small(^.className := "ml-2 text-[#697785]", "名前欄に!idと書くと表示されます")),
            <.dt(^.className := term, "登録方法"),
            <.dd(
              kindLabel(props.kind),
              props.expiresAt.filter(_ => props.kind == AccountKind.Client).fold(EmptyVdom)(at =>
                <.small(^.className := "ml-2 text-[#697785]", s"${JstTime.date(at)}まで有効（最後の書き込みから1年。書き込むたびに延びます）")
              )
            ),
            <.dt(^.className := term, "Lv"),
            <.dd(if props.lv >= 10 then "Lv*" else s"Lv${props.lv}"),
            <.dt(^.className := term, "この端末"),
            <.dd(deviceLabel(props.device), <.small(^.className := "ml-2 text-[#697785]", s"登録した端末${props.deviceCount}台"))
          )
        ),
        if props.kind == AccountKind.Client then
          <.section(
            ^.id := "upgrade",
            ^.className := "my-4 border border-[#d6dce3] bg-white p-4",
            <.h2(^.className := "mb-2 font-bold", "■ 登録方法の切り替え"),
            <.p(^.className := "mb-2", "ID・パスワードかGoogleに切り替えると、ほかの端末からもログインでき、失効しなくなります。Lvと書き込み履歴は引き継ぎます。ユーザーIDは登録したIDに変わります。"),
            <.a(
              ^.className := "inline-block border border-[#d6dce3] bg-white px-3 py-1 text-[#333]",
              ^.href := "/auth/?upgrade=1&return=/auth/account/",
              "ID・パスワードかGoogleに切り替える"
            ),
            <.p(^.className := "mt-2 text-xs text-[#697785]", "切り替えると、ほかの端末のかんたん登録はログアウトされます。元には戻せません。")
          )
        else EmptyVdom,
        if props.kind == AccountKind.Password then
          IslandComponents.AccountCredentialsJs(new islands.AccountCredentialsProps {
            val email = props.email.getOrElse("")
            val pendingEmail = props.pendingEmail.getOrElse("")
            val mailEnabled = props.mailEnabled
          })
        else EmptyVdom,
        IslandComponents.AccountMenuJs(new islands.AccountMenuProps {
          val tokens = props.tokens.map(tokenProps).toJSArray
          val activeCount = props.activeCount
          val nowSeconds = props.nowSeconds
        }),
        IslandComponents.AccountCapJs(new islands.AccountCapProps {
          val caps = props.caps.map(capProps).toJSArray
          val admin = props.roles.admin
          val canIssue = props.roles.values.nonEmpty
        }),
        IslandComponents.AccountLogoutJs(new islands.AccountLogoutProps {
          val simple = props.kind == AccountKind.Client
          val kind = props.kind.code
          val google = props.google
        })
      ),
      FooterComponent.Component()
    )
  }
}
