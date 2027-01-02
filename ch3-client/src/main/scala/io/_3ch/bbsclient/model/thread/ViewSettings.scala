package io._3ch.bbsclient.model.thread

/**
  * スレッド画面の閲覧設定
  *
  * @param tree 返信を返信先の下に並べる
  * @param hideDuplicates ツリーに並べたレスを、元の位置には出さない
  * @param autoUpdate 新着レスを自動で読み込む
  * @param autoScroll 新着レスの位置までスクロールする
  * @param fixForm 返信するときに書き込み欄を画面の下に固定する
  */
private[bbsclient] final case class ViewSettings(
    tree: Boolean = true,
    hideDuplicates: Boolean = true,
    autoUpdate: Boolean = true,
    autoScroll: Boolean = false,
    fixForm: Boolean = true
)
