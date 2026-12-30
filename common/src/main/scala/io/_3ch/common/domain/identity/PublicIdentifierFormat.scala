package io._3ch.common.domain.identity

/**
  * 公開識別子の文字列の組み立て
  */
object PublicIdentifierFormat {

  /** ニックネームの一覧を指定しない板の表示名 */
  val DefaultName: String = "ﾜｯﾁｮｲ"

  /** コアの文字数 */
  val CoreLength: Int = 8

  /**
    * 専ブラの印を返します
    *
    * @param monazilla 専ブラからの投稿か
    * @return 印
    */
  def marker(monazilla: Boolean): String = if (monazilla) "W" else ""

  /**
    * 16 桁スリップ RR-DDDDDDDDDDDDDDDL を作ります
    *
    * @param region 県の 2 文字
    * @param axes 端末の 5 軸。並びの順に 3 文字ずつ
    * @param lv 投稿者の Lv
    * @return 16 桁スリップ
    */
  def sixteen(region: String, axes: Seq[String], lv: Int): String = s"$region-${axes.mkString}${ShikibetsuFormat.levelMark(lv)}"

  /**
    * ID 欄を作ります
    *
    * コアが無ければ ??? にする
    *
    * @param core コア
    * @param suffix 末尾
    * @return ID 欄
    */
  def id(core: Option[String], suffix: String): String = s"ID:${core.getOrElse("???")}$suffix"
}
