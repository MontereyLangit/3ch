package io._3ch.bbs.domain.account

import scala.scalajs.js

/** エッジ防御の動作。Log は記録だけして拒否しない（試行モード） */
enum EdgeMode(val code: String) {
  case Log extends EdgeMode("log")
  case On extends EdgeMode("on")
}

/** UA が ua に一致するブラウザの TLS ClientHello の長さとして取り得る範囲 */
final case class TlsRule(ua: js.RegExp, minLength: Int, maxLength: Int) {
  def contradicts(userAgent: String, helloLength: Int): Boolean =
    ua.test(userAgent) && (helloLength < minLength || helloLength > maxLength)
}

/** R2 の edge-rules.json の内容。datacenterAsns はデータセンターの AS 番号の集合、rttMs は国内の接続元を遠いと判定する RTT の閾値 */
final case class EdgeRules(
    mode: EdgeMode = EdgeMode.Log,
    datacenterAsns: Set[String] = Set.empty,
    rttMs: Double = 400,
    tls: Vector[TlsRule] = Vector.empty
)

object EdgeRules {

  /** 規則なしの値。ファイルが無いときや読めないときも、これを使って通す */
  val empty: EdgeRules = EdgeRules()
}

/** エッジ防御で見つけた矛盾。code は記録と拒否に使うコード */
enum EdgeFinding(val code: String) {
  case Datacenter extends EdgeFinding("datacenter")
  case DeclarationMismatch extends EdgeFinding("declaration_mismatch")
}

/** 判定に使う request.cf と UA の値。無い値は None にする */
final case class EdgeSignal(asn: String, country: String, rttMs: Option[Double], tlsHelloLength: Option[Int], userAgent: String)

/** 判定の結果。reject は拒否するかどうか、strict は乱造検知の閾値を半分にするかどうかを表す。どちらも試行モードのときと規則がないときは常に偽になり、記録だけする */
final case class EdgeDecision(findings: Vector[EdgeFinding], reject: Boolean, strict: Boolean) {
  def rejection: Option[EdgeFinding] = findings.headOption.filter(_ => reject)
}

/** request.cf によるエッジ防御（設計書 §3.6）。規則は edge-rules.json に書き、Lv3 以上で作成から7日以上たった認証済みのアカウントは免除する */
object EdgeDefense {
  val exemptionAge: Double = 7d * 86400

  /** 実効 Lv 3 以上で、アカウント作成から7日以上たっているか */
  def exempt(lv: Int, createdAt: Double, now: Double): Boolean = lv >= 3 && createdAt > 0 && now - createdAt >= exemptionAge

  /** browser はブラウザ向けの認証エンドポイントかどうかを表し、その場合は TLS の矛盾と RTT を見る。投稿ではデータセンターだけを見る */
  def check(rules: EdgeRules, signal: EdgeSignal, browser: Boolean, exempted: Boolean): EdgeDecision =
    if (exempted) EdgeDecision(Vector.empty, reject = false, strict = false)
    else {
      val datacenter = Option.when(rules.datacenterAsns.contains(signal.asn))(EdgeFinding.Datacenter)
      val tls = Option.when(
        browser && signal.tlsHelloLength.exists(length => rules.tls.exists(_.contradicts(signal.userAgent, length)))
      )(EdgeFinding.DeclarationMismatch)
      val findings = Vector(datacenter, tls).flatten
      val enforced = rules.mode == EdgeMode.On
      EdgeDecision(
        findings,
        enforced && findings.nonEmpty,
        enforced && browser && signal.country == "JP" && signal.rttMs.exists(_ > rules.rttMs)
      )
    }
}
