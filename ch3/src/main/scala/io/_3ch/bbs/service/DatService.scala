package io._3ch.bbs.service

import cats.data.Kleisli
import io._3ch.bbs.model.entity.{Post, Thread}
import io._3ch.common.model.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * datの取得サービス
  */
object DatService {

  /**
    * 依存関係
    *
    * @param findThread スレッドの取得処理
    * @param findPosts レス番号順のレスの取得処理
    */
  final case class Dependencies(
      findThread: (BoardId, ThreadKey) => Future[Option[Thread]],
      findPosts: (BoardId, ThreadKey) => Future[Vector[Post]]
  )

  /**
    * スレッドのdat
    *
    * @param text datの本文
    * @param postedAt 最後のレスの書き込み時刻（Unixミリ秒）
    * @param rewritten あぼーんで既存の行が変わっているか
    */
  final case class Dat(text: String, postedAt: Long, rewritten: Boolean)

  /**
    * スレッドのdatを取得します
    *
    * @param deps 依存関係
    * @return 板IDとスレッドキーからdatへのKleisli射（スレッドが無いか削除済みならNone）
    */
  def show(deps: Dependencies): Kleisli[Future, (BoardId, ThreadKey), Option[Dat]] = Kleisli { (board, key) =>
    // 存在しないスレッドの要求でThread DOを作らないように、先に一覧情報で確かめる
    deps.findThread(board, key).flatMap {
      case Some(thread) if thread.isListed =>
        deps.findPosts(board, key).map(posts =>
          posts.lastOption.map(last => Dat(posts.map(_.datLine + "\n").mkString, last.createdAt, posts.exists(_.isAboned)))
        )
      case _ => Future.successful(None)
    }
  }
}
