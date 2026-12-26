package io._3ch.bbs.durable.codec

import io._3ch.common.domain.BbsSettings
import io._3ch.common.domain.posting.command.ThreadSettingChange

/** スレ設定の保存形式（キー=値<> の列）の一項目の読み書き */
object ThreadSettingsCodec {

  /** 項目の値を返す。同じキーが複数あれば、後のほうの値を返す */
  def value(settings: String, name: String): Option[String] = BbsSettings.parse(settings, "<>").get(name)

  /** 項目を末尾に置き直す。ほかの項目は書かれたまま残す */
  def updated(settings: String, name: String, value: String): String =
    (settings.split("<>", -1).filter(entry => entry.nonEmpty && !entry.startsWith(name + "=")) :+ s"$name=$value").map(_ + "<>").mkString

  /** 変更を書かれた順に当てる。値が変わらない変更は飛ばし、何も変わらなければ None を返す */
  def applied(settings: String, changes: List[ThreadSettingChange]): Option[String] = {
    val result = changes.foldLeft(settings) { (current, change) =>
      change.next(value(current, change.key.name)).fold(current)(next => updated(current, change.key.name, next.encoded))
    }
    Option.when(result != settings)(result)
  }
}
