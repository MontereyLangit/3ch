package io._3ch.bbsclient.islands.thread

import io._3ch.bbsclient.islands.BrowserStorage

/**
  * スレッド画面の閲覧設定
  *
  * @param tree 返信を返信先の下に並べる
  * @param hideDuplicates ツリーに並べたレスを、元の位置には出さない
  * @param autoUpdate 新着レスを自動で読み込む
  * @param autoScroll 新着レスの位置までスクロールする
  * @param fixForm 返信するときに書き込み欄を画面の下に固定する
  */
private[islands] final case class ViewSettings(
    tree: Boolean = true,
    hideDuplicates: Boolean = true,
    autoUpdate: Boolean = true,
    autoScroll: Boolean = false,
    fixForm: Boolean = true
)

/**
  * 閲覧設定の項目と保存処理
  */
private[islands] object ViewSettings {

  /**
    * 閲覧設定の項目
    *
    * @param key 保存先のキー
    * @param label 画面に出す名前
    * @param get 値
    * @param set 値を変えた設定
    */
  final case class Item(key: String, label: String, get: ViewSettings => Boolean, set: (ViewSettings, Boolean) => ViewSettings)

  /** 画面に出す順の項目 */
  val items: List[Item] = List(
    Item("3ch:view:tree", "ツリー表示", _.tree, (settings, value) => settings.copy(tree = value)),
    Item(
      "3ch:view:hideDuplicates",
      "ツリー表示で重複したレスを非表示",
      _.hideDuplicates,
      (settings, value) => settings.copy(hideDuplicates = value)
    ),
    Item("3ch:view:autoUpdate", "10秒間隔で自動更新する", _.autoUpdate, (settings, value) => settings.copy(autoUpdate = value)),
    Item("3ch:view:autoScroll", "新着レスの位置まで自動スクロール", _.autoScroll, (settings, value) => settings.copy(autoScroll = value)),
    Item("3ch:view:fixForm", "返信時の書き込み欄の位置固定", _.fixForm, (settings, value) => settings.copy(fixForm = value))
  )

  /**
    * 保存した設定を読みます
    *
    * @return 保存が無い項目を既定値にした設定
    */
  def load(): ViewSettings = items.foldLeft(ViewSettings()) { (settings, item) =>
    BrowserStorage.read(item.key).fold(settings)(value => item.set(settings, value == "1"))
  }

  /**
    * 設定を保存します
    *
    * @param settings 閲覧設定
    */
  def save(settings: ViewSettings): Unit =
    items.foreach(item => BrowserStorage.write(item.key, if item.get(settings) then "1" else "0"))
}
