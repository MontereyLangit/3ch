package io._3ch.ch3.model.entity

import io._3ch.ch3.common.model.{BoardId, ThreadKey, ThreadTitle}
import io._3ch.ch3.common.model.posting.DatLineFormatter

/**
  * レス
  *
  * @param resNo レス番号
  * @param name 名前欄
  * @param mail メール欄
  * @param date 日付欄の表示文字列
  * @param id ID欄の表示文字列
  * @param message 本文
  * @param subject スレッドタイトル（>>1のみ）
  * @param createdAt 書き込み時刻（Unixミリ秒）
  * @param objectId 連合から届いた投稿のActivityPubのObject ID（このサイトの投稿はNone）
  * @param isRevised 保存した後に表示内容を変えたか
  */
final case class Post(
    resNo: Int,
    name: String,
    mail: String,
    date: String,
    id: String,
    message: String,
    subject: Option[ThreadTitle],
    createdAt: Long,
    objectId: Option[String] = None,
    isRevised: Boolean = false
) {

  /**
    * datの1行で返します
    *
    * 削除済のレスは本文の前後に空白を付けない（専ブラが判別できるように）
    *
    * @return dat1行分（改行は含まない）
    */
  def datLine: String = {
    val title = subject.fold("")(_.value)
    if (isAboned) s"$name<>$mail<>$date<>$message<>$title"
    else DatLineFormatter.datLine(name, mail, Seq(date, id).filter(_.nonEmpty).mkString(" "), message, title)
  }

  /**
    * 削除したレスを返します
    *
    * スレッドタイトルと書き込み時刻は残す
    *
    * @return 該当レス
    */
  def aboned: Post = copy(name = Post.Abone, mail = Post.Abone, date = Post.Abone, id = "", message = Post.Abone)

  /**
    * 削除済のレスかを判定します
    *
    * @return 判定結果
    */
  def isAboned: Boolean = this == aboned
}

object Post {

  /** 削除レス挿入用文言 */
  private val Abone = "あぼーん"
}

/**
  * 投稿者情報
  *
  * @param resNo レス番号
  * @param accountId 内部アカウントID
  * @param sessionsId セッションID
  * @param actorId ActivityPubのActor URI
  * @param ip 接続元IP（連合からの投稿はNone）
  * @param clientPort 接続元ポート
  * @param serverIp 接続先IP
  * @param serverPort 接続先ポート
  * @param asn 自律システム番号
  * @param country 国
  * @param region 都道府県
  * @param devicesId 端末ID
  * @param userAgent User-Agent
  * @param createdAt 書き込み時刻（Unixミリ秒）
  * @param expiresAt 保存期限（Unixミリ秒）
  */
final case class PosterLog(
    resNo: Int,
    accountId: Option[String],
    sessionsId: Option[String],
    actorId: Option[String],
    ip: Option[String],
    clientPort: Option[Int],
    serverIp: Option[String],
    serverPort: Option[Int],
    asn: Option[Long],
    country: Option[String],
    region: Option[String],
    devicesId: Option[String],
    userAgent: Option[String],
    createdAt: Long,
    expiresAt: Long
)

/**
  * スレッド内の直近の書き込み数
  *
  * @param total 全体の件数
  * @param byAccount 同じアカウントの件数
  * @param byIp 同じIPの件数
  */
final case class ThreadPostCount(total: Int, byAccount: Int, byIp: Int)

/**
  * 全板の直近書き込み
  *
  * @param boardId 板ID
  * @param threadKey スレッドキー
  * @param resNo レス番号
  * @param name 名前欄
  * @param mail メール欄
  * @param date 日付欄の表示文字列
  * @param id ID欄の表示文字列
  * @param message 本文
  * @param subject スレッドタイトル（>>1のみ）
  * @param copipeLevel copipeHashを求めた畳み込みレベル
  * @param copipeHash 畳み込んだ本文のMD5
  * @param accountId 内部アカウントID
  * @param actorId ActivityPubのActor URI
  * @param ip 接続元IP（連合からの投稿はNone）
  * @param clientPort 接続元ポート
  * @param serverIp 接続先IP
  * @param serverPort 接続先ポート
  * @param asn 自律システム番号
  * @param country 国
  * @param region 都道府県
  * @param devicesId 端末ID
  * @param userAgent User-Agent
  * @param createdAt 書き込み時刻（Unixミリ秒）
  * @param expiresAt 保存期限（Unixミリ秒）
  */
final case class RecentPost(
    boardId: BoardId,
    threadKey: ThreadKey,
    resNo: Int,
    name: String,
    mail: String,
    date: String,
    id: String,
    message: String,
    subject: Option[ThreadTitle],
    copipeLevel: Option[Int],
    copipeHash: Option[String],
    accountId: Option[String],
    actorId: Option[String],
    ip: Option[String],
    clientPort: Option[Int],
    serverIp: Option[String],
    serverPort: Option[Int],
    asn: Option[Long],
    country: Option[String],
    region: Option[String],
    devicesId: Option[String],
    userAgent: Option[String],
    createdAt: Long,
    expiresAt: Long
)

/**
  * 直近書込の投稿者
  *
  * 連投規制とスレ立て規制で照合する
  *
  * @param boardId 板ID
  * @param name 名前欄
  * @param subject スレッドタイトル（>>1のみ）
  * @param accountId 内部アカウントID
  * @param ip 接続元IP（連合からの投稿はNone）
  * @param asn 自律システム番号
  * @param country 国
  * @param region 都道府県
  * @param devicesId 端末情報ID
  * @param createdAt 書き込み時刻（Unixミリ秒）
  */
final case class RecentPoster(
    boardId: BoardId,
    name: String,
    subject: Option[ThreadTitle],
    accountId: Option[String],
    ip: Option[String],
    asn: Option[Long],
    country: Option[String],
    region: Option[String],
    devicesId: Option[String],
    createdAt: Long
)

/**
  * 板に確保した投稿枠
  *
  * 同時の投稿が互いを見落とさないように、規制の判定より先に確保する
  *
  * @param id 投稿枠のID
  * @param earlier 先に投稿枠を確保し、まだ直近書込に記録されていない投稿者
  */
final case class PostReservation(id: Long, earlier: Vector[RecentPoster]) {

  /**
    * 先に投稿枠を確保したスレ立ての投稿者を返します
    *
    * @return スレ立ての投稿者
    */
  def creators: Vector[RecentPoster] = earlier.filter(_.subject.isDefined)

  /**
    * 記録済みの投稿者に、先に投稿枠を確保した投稿者を加えます
    *
    * 投稿枠の解放前に記録された投稿は、二重に数えない
    *
    * @param recorded 直近書込の投稿者
    * @return 新しい順の投稿者
    */
  def history(recorded: Vector[RecentPoster]): Vector[RecentPoster] = (earlier.diff(recorded) ++ recorded).sortBy(-_.createdAt)
}

/**
  * 全板の直近の書き込み数
  *
  * @param total 全体の件数
  * @param byAccount 同じアカウントの件数
  * @param byIp 同じIPの件数
  * @param byMessage 同じ本文（畳み込み後）の件数
  */
final case class RecentPostCount(total: Int, byAccount: Int, byIp: Int, byMessage: Int)
