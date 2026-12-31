package io._3ch.common.model.posting

/**
  * datの名前欄の書式
  */
object NameField {

  /** 識別子の前に置く区切り */
  private val Open = " </b>("

  /** 識別子の後に置く区切り */
  private val Close = ")<b>"

  /**
    * 名前、ユーザーID表示、識別子を連結した名前欄を返します
    *
    * 識別子が空なら括弧を付けない
    *
    * @param name 名前
    * @param userSuffix ユーザーID表示
    * @param shikibetsu 識別子
    * @return 名前欄
    */
  def withIdentity(name: String, userSuffix: String, shikibetsu: String): String =
    name + userSuffix + (if (shikibetsu.isEmpty) "" else Open + shikibetsu + Close)

  /**
    * 名前欄から識別子を読み取ります
    *
    * 名前に使われた < は文字参照になっているので、区切りと混同しない
    * 管理画面で名前を書き換えたレスなど、識別子が無い名前欄ではNone
    *
    * @param name [[withIdentity]] で作った名前欄
    * @return 識別子
    */
  def shikibetsu(name: String): Option[String] = {
    val start = name.lastIndexOf(Open)
    Option.when(start >= 0 && name.endsWith(Close))(name.substring(start + Open.length, name.length - Close.length))
  }
}
