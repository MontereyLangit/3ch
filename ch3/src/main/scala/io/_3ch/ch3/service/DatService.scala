package io._3ch.ch3.service

import cats.data.Kleisli
import io._3ch.ch3.model.entity.{Post, Thread}
import io._3ch.ch3.common.model.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * datの取得サービス
  */
object DatService {

  /**
    * 依存関係
    *
    * @param findThread スレッドの取得
    * @param listPosts レス番号順のレスの取得
    */
  final case class Dependencies(
      findThread: (BoardId, ThreadKey) => Future[Option[Thread]],
      listPosts: (BoardId, ThreadKey) => Future[Vector[Post]]
  )

  /**
    * スレッドのdat
    *
    * @param text datの本文
    * @param postedAt 最後のレスの書き込み時刻（Unixミリ秒）
    * @param rewritten レスの削除や編集で既存の行が変わっているかどうか
    */
  final case class Dat(text: String, postedAt: Long, rewritten: Boolean)

  /**
    * スレッドのdatを取得します
    *
    * スレッドが無いか削除済みならNone
    *
    * @param deps 依存関係
    * @return 板IDとスレッドキーからdatへのKleisli射
    */
  def show(deps: Dependencies): Kleisli[Future, (BoardId, ThreadKey), Option[Dat]] = Kleisli { (board, key) =>
    // 存在しないスレッドの要求でThread DOを作らないように、先に一覧情報で確かめる
    deps.findThread(board, key).flatMap {
      case Some(thread) if !thread.isDeleted =>
        deps.listPosts(board, key).map(posts =>
          posts.lastOption.map(last =>
            Dat(posts.map(_.datLine + "\n").mkString, last.createdAt, posts.exists(post => post.isAboned || post.isRevised))
          )
        )
      case _ => Future.successful(None)
    }
  }
}
