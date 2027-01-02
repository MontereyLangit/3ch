package io._3ch.ch3.common.model

/**
 * スレッドタイトル
 */
final case class ThreadTitle private (
    value: String
) {

  /**
    * 末尾に作成者IDを付けた、表示用のタイトルを返します
    *
    * 登録ユーザーのID（ID:で始まるもの）には★も付ける
    *
    * @param creator 作成者ID（無ければ何も付けない）
    * @return 表示用のタイトル
    */
  def withCreator(creator: Option[String]): ThreadTitle =
    creator.fold(this)(id => ThreadTitle(s"$value [$id${if (id.startsWith("ID:")) " ★" else ""}]"))

  /**
    * 登録ユーザーの作成者IDを除いたタイトルを返します
    *
    * @return withCreatorで付けた [ID:… ★] を除いたタイトル
    */
  def withoutCreator: ThreadTitle = ThreadTitle(value.replaceFirst(" \\[ID:[^\\[\\]\\s]+ ★\\]$", ""))
}

object ThreadTitle {

  /** スレッドタイトルにする。今は検査せず常に Right */
  def create(value: String): Either[String, ThreadTitle] = {
    val isValid = true
    Either.cond(isValid, ThreadTitle(value), "不正な値")
  }
}
