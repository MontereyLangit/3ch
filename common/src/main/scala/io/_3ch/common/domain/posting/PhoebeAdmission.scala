package io._3ch.common.domain.posting

import io._3ch.common.domain.account.Phoebe

/** Thread DO が書き込む直前に BBS_PHOEBE を判定し直すときに使う、投稿者側の条件。boardLevel は板設定が求める Lv */
final case class PhoebeAdmission(lv: Int, exempt: Boolean, boardLevel: Int) {

  /** 保存されたスレ設定の値と板の値の高いほうに Lv が足りなければ、必要な Lv を返す。書き込める場合は None */
  def refusal(threadValue: Option[String]): Option[Int] = {
    val required = math.max(boardLevel, Phoebe.required(threadValue))
    Option.when(!Phoebe.admits(lv, required, exempt))(required)
  }
}

object PhoebeAdmission {
  private val Prefix = "thread-write:level:"

  /** Thread DO が Lv 不足の拒否として返す文字列 */
  def code(required: Int): String = s"$Prefix$required"

  /** RPC の文字列から必要 Lv を読む。Lv 不足の拒否でなければ None */
  def requiredOf(code: String): Option[Int] =
    Option.when(code.startsWith(Prefix))(code.drop(Prefix.length)).filter(rest =>
      rest.nonEmpty && rest.length <= 2 && rest.forall(c => c >= '0' && c <= '9')
    )
      .map(_.toInt).filter(_ <= Phoebe.MaxLevel)
}
