package io._3ch.ch3.model.posting

import io._3ch.ch3.model.entity.{Post, PosterLog}
import io._3ch.ch3.common.model.{BbsSettings, ThreadTitle}

/**
  * 返信先のスレッド
  *
  * @param title スレッドタイトル
  * @param posts レス番号順のレス
  * @param settings スレッド設定
  * @param creatorLog >>1の投稿者情報（保存期限が切れていればNone）
  * @param stopped 停止中かどうか
  */
final case class ThreadSnapshot(
    title: ThreadTitle,
    posts: Vector[Post],
    settings: BbsSettings,
    creatorLog: Option[PosterLog],
    stopped: Boolean = false
) {

  /**
    * 次のレス番号を返します
    *
    * @return 次のレス番号
    */
  def nextNumber: Int = posts.lastOption.fold(1)(_.resNo + 1)

  /**
    * スレ主の照合値を返します
    *
    * 投稿者情報がなければ内部IDが空になり、スレ主とは一致しない
    * キャップが立てたスレッドではNone
    *
    * @return スレ主の照合値
    */
  def owner: Option[ThreadOwner] = posts.headOption.filterNot(post => PosterName.bypass(post.name).cap).map { post =>
    ThreadOwner(
      creatorLog.flatMap(_.ip).fold("")(KeyIp.of),
      PosterName.shikibetsu(post.name),
      creatorLog.flatMap(_.accountId).getOrElse("")
    )
  }
}
