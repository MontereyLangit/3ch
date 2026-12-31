package io._3ch.common.model.identity

import io._3ch.common.model.BbsSettings

/**
  * 板・スレごとのASN表示名
  */
object AsnNickname {

  /** 板とスレに使える設定が無いときの候補 */
  private val defaults = Vector("赤座", "歳納", "船見", "吉川", "杉浦", "池田", "大室", "古谷", "松本", "西垣", "なもり")

  private def parse(settings: BbsSettings): Option[Vector[String]] =
    settings.get("BBS_ASN_NICKNAMES").filter(_.length <= 8192).flatMap { raw =>
      val names = raw.split(",", -1).iterator.map(_.trim).filter(_.nonEmpty).toVector.distinct
      Option.when(names.nonEmpty && names.sizeIs <= 256 && names.forall(_.matches("[A-Za-z0-9ぁ-んァ-ヶー一-龯々]{1,16}")))(names)
    }

  /**
    * 表示名の候補をスレ、板、既定値の順で解決します
    *
    * 空欄と重複は除く
    * 不正な候補を含む設定は全体を無視する
    *
    * @param board 板設定
    * @param thread スレ設定
    * @return 空でない候補の一覧
    */
  def resolve(board: BbsSettings, thread: Option[BbsSettings]): Vector[String] =
    thread.flatMap(parse).orElse(parse(board)).getOrElse(defaults)

  /**
    * 鍵付きハッシュの入力を組み立てます
    *
    * 戻り値は内部計算用で、画面やログに出力しないこと
    *
    * @param boardId 実板の正規ID
    * @param epochSeconds 投稿日時（Unix秒）
    * @param asn 自律システム番号
    * @return ハッシュの入力
    */
  def input(boardId: String, epochSeconds: Long, asn: Long): String = {
    val day = Math.floorDiv(epochSeconds + 32400L, 86400L)
    s"asn-nickname:v1:${boardId.length}:$boardId:$day:$asn"
  }

  /**
    * 鍵付きハッシュに対応する表示名を選びます
    *
    * @param pool resolveの返り値
    * @param digest ハッシュの先頭32ビット
    * @return 公開用の表示名
    */
  def select(pool: Vector[String], digest: Int): String =
    pool(((digest.toLong & 0xffffffffL) % pool.size).toInt)
}
