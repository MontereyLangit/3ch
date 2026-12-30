package io._3ch.bbs.model.posting

import io._3ch.bbs.model.entity.{Post, PosterLog, RecentPost, Thread, ThreadStatus}
import io._3ch.bbs.model.posting.moderation.{PostRateCheck, ThreadCreationLimit}
import io._3ch.common.model.{BbsSettings, BoardId, ThreadKey, ThreadTitle}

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
  * @param sage スレッドを上げないかどうか
  * @param kind 書き込みの種類
  * @param post レス（レス番号は追記の時点で決まる）
  * @param log 投稿者情報
  * @param userAgent スレ立て規制で照合するUser-Agentヘッダー
  * @param rateLimit 連投規制（判定しない投稿はNone）
  */
final case class ThreadPosting(
    boardId: BoardId,
    threadKey: ThreadKey,
    title: ThreadTitle,
    sage: Boolean,
    kind: ThreadPostingKind,
    post: Post,
    log: PosterLog,
    userAgent: String,
    rateLimit: Option[PostRateCheck]
) {

  /**
    * スレ立てで一覧に載せるスレッドを返します
    *
    * @return スレッド
    */
  def createdThread: Thread = Thread(boardId, threadKey, title, None, 1, 0, 0, ThreadStatus.Active, post.createdAt)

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
    subject = post.subject,
    copipeLevel = None,
    copipeHash = None,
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
