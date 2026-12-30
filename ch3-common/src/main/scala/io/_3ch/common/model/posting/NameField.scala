package io._3ch.common.model.posting

/** 名前・ユーザー ID 表示・識別子を dat の名前欄に連結する。識別子が空でも括弧は残す */
object NameField {
  private val Open = " </b>("
  private val Close = ")<b>"

  /** 名前の後にユーザー ID 表示と、識別子を括弧で囲んで付ける */
  def withIdentity(name: String, userSuffix: String, shikibetsu: String): String = name + userSuffix + Open + shikibetsu + Close

  /**
    * 名前欄から識別子を読み取ります
    *
    * 名前に使われた < は文字参照になっているので、区切りと混同しない
    *
    * @param name [[withIdentity]] で作った名前欄
    * @return 識別子（管理画面で名前を書き換えたレスなど、識別子が無ければNone）
    */
  def shikibetsu(name: String): Option[String] = {
    val start = name.lastIndexOf(Open)
    Option.when(start >= 0 && name.endsWith(Close))(name.substring(start + Open.length, name.length - Close.length))
  }
}
