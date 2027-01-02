package io._3ch.ch3.model.posting

import io._3ch.ch3.model.entity.{Post, PosterLog, RecentPost, RecentPoster, Thread, ThreadStatus}
import io._3ch.ch3.model.posting.moderation.{PostRateCheck, ThreadCreationLimit}
import io._3ch.ch3.common.model.{BbsSettings, BoardId, ThreadKey, ThreadTitle}

/**
  * スレッドへの書き込みの種類
  */
enum ThreadPostingKind {

  /**
    * スレ立て
    *
    * @param settings 保存するスレッド設定
    * @param limit スレ立て規制（免除される投稿者はNone）
    */
  case Create(settings: BbsSettings, limit: Option[ThreadCreationLimit])

  /**
    * 返信
    *
    * @param thread 返信先のスレッド
    */
  case Reply(thread: ThreadSnapshot)
}

/**
  * スレッドに書き込む1レス分の内容
  *
  * @param boardId 板ID
  * @param threadKey スレッドキー
  * @param title スレッドタイトル
  * @param createrId スレッドタイトルの後ろに付く作成者ID（返信ならNone）
  * @param sage スレッドを上げないかどうか
  * @param kind 書き込みの種類
  * @param post レス（レス番号は追記の時点で決まる。>>1のタイトルは作成者IDを付けたもの）
  * @param log 投稿者情報
  * @param userAgent User-Agentヘッダー
  * @param rateLimit 連投規制（判定しない投稿はNone）
  * @param starred 停止中のスレッドにも書き込める、★の出る投稿か
  */
final case class ThreadPosting(
    boardId: BoardId,
    threadKey: ThreadKey,
    title: ThreadTitle,
    createrId: Option[String],
    sage: Boolean,
    kind: ThreadPostingKind,
    post: Post,
    log: PosterLog,
    userAgent: String,
    rateLimit: Option[PostRateCheck],
    starred: Boolean = false
) {

  /**
    * スレ立てで一覧に載せるスレッドを返します
    *
    * @return スレッド
    */
  def createdThread: Thread = Thread(boardId, threadKey, title, createrId, 1, 0, 0, ThreadStatus.Active, post.createdAt)

  /** 規制の履歴に残すタイトル。同名のスレ立てを見つけるため、作成者IDは付けない */
  private def plainSubject: Option[ThreadTitle] = post.subject.map(_ => title)

  /**
    * 規制の判定で照合する投稿者を返します
    *
    * @return 直近書込の投稿者
    */
  def poster: RecentPoster =
    RecentPoster(
      boardId,
      post.name,
      plainSubject,
      log.accountId,
      log.ip,
      log.asn,
      log.country,
      log.region,
      log.devicesId,
      post.createdAt
    )

  /**
    * 保存済みのレスが、この書き込みを前に送ったときのものかを判定します
    *
    * 書き込み時刻と日付は送り直すたびに変わるので比べない
    *
    * @param stored 保存済みのレス
    * @param storedLog 保存済みの投稿者情報
    * @return 判定結果
    */
  def isResubmissionOf(stored: Post, storedLog: PosterLog): Boolean =
    stored.copy(resNo = post.resNo, date = post.date, createdAt = post.createdAt) == post &&
      (storedLog.accountId, storedLog.ip, storedLog.userAgent) == (log.accountId, log.ip, log.userAgent)

  /**
    * 全板の直近書き込みに記録する内容を返します
    *
    * @param number 確定したレス番号
    * @return 直近書き込み
    */
  def recentPost(number: Int): RecentPost = RecentPost(
    boardId = boardId,
    threadKey = threadKey,
    resNo = number,
    name = post.name,
    mail = post.mail,
    date = post.date,
    id = post.id,
    message = post.message,
    subject = plainSubject,
    copipeLevel = rateLimit.flatMap(_.copipe).map(_.level),
    copipeHash = rateLimit.flatMap(_.copipe).map(_.hash),
    accountId = log.accountId,
    actorId = log.actorId,
    ip = log.ip,
    clientPort = log.clientPort,
    serverIp = log.serverIp,
    serverPort = log.serverPort,
    asn = log.asn,
    country = log.country,
    region = log.region,
    devicesId = log.devicesId,
    userAgent = Some(userAgent),
    createdAt = log.createdAt,
    expiresAt = log.expiresAt
  )
}
