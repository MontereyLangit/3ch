package io._3ch.bbsclient.storage

/**
  * スレごとの既読レス数
  *
  * キーは板IDとスレキーをスラッシュでつないだ文字列
  */
private[bbsclient] object SeenThreads {

  /** 保存キーの接頭辞 */
  private val Prefix = "3ch:threadSeen:"

  /**
    * 保存した既読レス数を返します
    *
    * @param keys スレのキー
    * @return 保存値のあるキーごとの既読レス数
    */
  def load(keys: Seq[String]): Map[String, String] = keys.flatMap(key => BrowserStorage.read(s"$Prefix$key").map(key -> _)).toMap

  /**
    * 既読レス数を保存します
    *
    * @param key スレのキー
    * @param count 既読レス数
    */
  def save(key: String, count: Int): Unit = BrowserStorage.write(s"$Prefix$key", count.toString)

  /**
    * 他のタブでの変更を反映します
    *
    * @param seen 表示中の既読レス数
    * @param storageKey 変更された保存キー（すべて消去された場合はnull）
    * @param value 変更後の値（削除された場合はnull）
    * @return 変更後の既読レス数
    */
  def updated(seen: Map[String, String], storageKey: String, value: String): Map[String, String] =
    if storageKey == null then Map.empty
    else if !storageKey.startsWith(Prefix) then seen
    else {
      val key = storageKey.substring(Prefix.length)
      if value == null then seen - key else seen.updated(key, value)
    }
}
