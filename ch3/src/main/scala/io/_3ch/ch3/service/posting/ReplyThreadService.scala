package io._3ch.ch3.service.posting

import cats.data.Kleisli
import cats.instances.future.*
import cats.syntax.apply.*
import io._3ch.ch3.model.entity.{Post, PosterLog, ThreadSettings, ThreadStatus}
import io._3ch.ch3.model.posting.ThreadSnapshot
import io._3ch.ch3.common.model.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 返信先のスレッドの取得サービス
  */
object ReplyThreadService {

  /**
    * 依存関係
    *
    * @param findSettings 板設定とスレッド設定の取得
    * @param listPosts レス番号順のレスの取得
    * @param findPosterLog レスの投稿者情報の取得
    */
  final case class Dependencies(
      findSettings: (BoardId, ThreadKey) => Future[Option[ThreadSettings]],
      listPosts: (BoardId, ThreadKey) => Future[Vector[Post]],
      findPosterLog: (BoardId, ThreadKey, Int) => Future[Option[PosterLog]]
  )

  /**
    * 返信先のスレッドを取得します
    *
    * スレッドが無いか削除済みならNone
    *
    * @param deps 依存関係
    * @return 板IDとスレッドキーから返信先のスレッドへのKleisli射
    */
  def find(deps: Dependencies): Kleisli[Future, (BoardId, ThreadKey), Option[ThreadSnapshot]] = Kleisli { (board, key) =>
    deps.findSettings(board, key).flatMap {
      case Some(found) if found.status != ThreadStatus.Deleted =>
        (deps.listPosts(board, key), deps.findPosterLog(board, key, 1)).mapN { (posts, creatorLog) =>
          Some(ThreadSnapshot(found.subject, posts, found.threadSettingTxt, creatorLog, found.status == ThreadStatus.Stopped))
        }
      case _ => Future.successful(None)
    }
  }
}
