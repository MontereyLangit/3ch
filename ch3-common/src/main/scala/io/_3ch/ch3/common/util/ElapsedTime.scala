package io._3ch.ch3.common.util

/**
  * 経過時間の表示
  */
object ElapsedTime {

  /**
    * 経過時間を表示用に整えます
    *
    * @param from 起点の時刻（Unixミリ秒）
    * @param now 現在時刻（Unixミリ秒）
    * @return 分・時間・日のうち、1以上になる最も大きい単位の経過時間
    */
  def format(from: Double, now: Double): String = {
    val minutes = ((now - from) / 60000).toInt.max(0)
    if (minutes < 60) s"${minutes}分" else if (minutes < 1440) s"${minutes / 60}時間" else s"${minutes / 1440}日"
  }
}
