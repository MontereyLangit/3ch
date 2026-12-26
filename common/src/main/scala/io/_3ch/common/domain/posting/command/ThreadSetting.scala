package io._3ch.common.domain.posting.command

/** コマンドで変えられるスレ設定のキー */
enum ThreadSettingKey(val name: String) {
  case Phoebe extends ThreadSettingKey("BBS_PHOEBE")
  case Live extends ThreadSettingKey("BBS_LIVE")
  case ForceSage extends ThreadSettingKey("BBS_FORCE_SAGE")
}

/** 検証済みの設定値 */
enum ThreadSettingValue {

  /** 必要 Lv（0〜10） */
  case Level(value: Int)

  /** checked か空 */
  case Flag(on: Boolean)

  /** スレの key からの秒数 */
  case Seconds(value: Long)

  /** スレ設定に保存する文字列。区切りの <> と = と改行は含まない */
  def encoded: String = this match {
    case Level(value)   => value.toString
    case Flag(on)       => if (on) "checked" else ""
    case Seconds(value) => value.toString
  }

  /** 同じキーの値どうしを比べる大きさ。Flag は偽 < 真 */
  private[command] def rank: Long = this match {
    case Level(value)   => value.toLong
    case Flag(on)       => if (on) 1L else 0L
    case Seconds(value) => value
  }
}

/** 変更の向き。Assign は常に書き、Raise と Lower は向きに合わなければ何もしない。code は RPC で渡す名前 */
enum ChangeRule(val code: String) {
  case Assign extends ChangeRule("assign")
  case Raise extends ChangeRule("raise")
  case Lower extends ChangeRule("lower")
}

/** 1 つのキーへの変更。board は、投稿処理が読んだ板設定の値 */
final case class ThreadSettingChange(key: ThreadSettingKey, value: ThreadSettingValue, rule: ChangeRule, board: Option[String]) {

  /**
    * 保存されたスレ設定の値から、書き込む値を決める。何も変えなければ None。
    * Assign は保存された値と、Raise と Lower は板とスレから決まる効く値と比べる
    */
  def next(stored: Option[String]): Option[ThreadSettingValue] = {
    val effective = ThreadSettingRegistry.effective(key, board, stored).rank
    val writes = rule match {
      case ChangeRule.Assign => !stored.contains(value.encoded)
      case ChangeRule.Raise  => value.rank > effective
      case ChangeRule.Lower  => value.rank < effective
    }
    Option.when(writes)(value)
  }
}
