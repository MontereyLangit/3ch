package io._3ch.common.domain.posting.command

import io._3ch.common.domain.ThreadCommand
import io._3ch.common.domain.account.Phoebe
import io._3ch.common.text.JsNumber

/** コマンドで変えられるスレ設定の一覧。規制や受付を緩める設定は載せない */
object ThreadSettingRegistry {

  /**
    * キーごとの規則。
    * owner はスレ立て人の変更の向き。staff は staff の変更の向きで、None なら staff としては変えられない。
    * helper はスレ立てフォームのボタンで、無ければ出さない
    */
  final case class Definition(key: ThreadSettingKey, owner: ChangeRule, staff: Option[ChangeRule], helper: Option[ThreadCommand])

  /** キーの規則 */
  def definition(key: ThreadSettingKey): Definition = key match {
    case ThreadSettingKey.Phoebe => Definition(
        key,
        ChangeRule.Raise,
        Some(ChangeRule.Assign),
        Some(ThreadCommand("!SETTING:BBS_PHOEBE=3", "Lv3以上限定", "MESSAGE", "このスレに書き込めるのをLv3以上に限ります（スレ立て人のLvまで）"))
      )
    case ThreadSettingKey.Live => Definition(
        key,
        ChangeRule.Raise,
        None,
        Some(ThreadCommand("!SETTING:BBS_LIVE=checked", "実況", "MESSAGE", "実況スレにします（多くの書き込みがsageになります）"))
      )
    case ThreadSettingKey.ForceSage => Definition(key, ChangeRule.Lower, None, None)
  }

  /** スレ立てフォームのボタン */
  val helpers: List[ThreadCommand] = ThreadSettingKey.values.toList.flatMap(definition(_).helper)

  /** 名前からキーを引く。大文字小文字は区別する */
  def key(name: String): Option[ThreadSettingKey] = ThreadSettingKey.values.find(_.name == name)

  /** コマンドに書かれた値を検証する。前後の空白は認めない */
  def parseValue(key: ThreadSettingKey, raw: String): Option[ThreadSettingValue] = key match {
    case ThreadSettingKey.Phoebe    => digits(raw, 2).filter(_ <= Phoebe.MaxLevel).map(n => ThreadSettingValue.Level(n.toInt))
    case ThreadSettingKey.Live      => Option.when(raw.isEmpty || raw == Checked)(ThreadSettingValue.Flag(raw.nonEmpty))
    case ThreadSettingKey.ForceSage => digits(raw, 10).map(ThreadSettingValue.Seconds(_))
  }

  /** 板とスレの設定値から決まる、実際に効く値 */
  def effective(key: ThreadSettingKey, board: Option[String], thread: Option[String]): ThreadSettingValue = key match {
    case ThreadSettingKey.Phoebe    => ThreadSettingValue.Level(Phoebe.effective(board, thread))
    case ThreadSettingKey.Live      => ThreadSettingValue.Flag(live(board, thread))
    case ThreadSettingKey.ForceSage => ThreadSettingValue.Seconds(forceSageSeconds(board, thread))
  }

  /** 実況スレか。スレの値があれば板の値より優先する */
  def live(board: Option[String], thread: Option[String]): Boolean = thread.orElse(board).contains(Checked)

  /**
    * 強制 sage になるまでの秒数。板とスレの値のうち、数として読めるものの短いほう。
    * 空はどちらも [[DefaultForceSage]] と読み、数として読める値が 1 つも無ければ強制 sage にならない秒数を返す
    */
  def forceSageSeconds(board: Option[String], thread: Option[String]): Long = {
    val values = List(board, thread).flatten
    if (values.isEmpty) DefaultForceSage
    else values.map(value => if (value.isEmpty) DefaultForceSage.toDouble else JsNumber.parseInt(value))
      .filterNot(_.isNaN).map(_.toLong).minOption.getOrElse(Long.MaxValue)
  }

  /** BBS_FORCE_SAGE が空か無いときの秒数 */
  val DefaultForceSage: Long = 9999999999L

  private val Checked = "checked"

  private def digits(raw: String, maxLength: Int): Option[Long] =
    Option.when(raw.nonEmpty && raw.length <= maxLength && raw.forall(c => c >= '0' && c <= '9'))(raw.toLong)
}
