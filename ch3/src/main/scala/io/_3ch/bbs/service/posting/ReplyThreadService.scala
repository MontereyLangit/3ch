package io._3ch.bbs.service.posting

import cats.data.Kleisli
import cats.instances.future.*
import cats.syntax.apply.*
import io._3ch.bbs.model.entity.{Post, PosterLog, ThreadSettings, ThreadStatus}
import io._3ch.bbs.model.posting.ThreadSnapshot
import io._3ch.common.model.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 返信先のスレッドの取得サービス
  */
object ReplyThreadService {

  /**
    * 依存関係
    *
    * @param findSettings 板設定とスレッド設定の取得処理
    * @param findPosts レス番号順のレスの取得処理
    * @param findPosterLog レスの投稿者情報の取得処理
    */
  final case class Dependencies(
      findSettings: (BoardId, ThreadKey) => Future[Option[ThreadSettings]],
      findPosts: (BoardId, ThreadKey) => Future[Vector[Post]],
      findPosterLog: (BoardId, ThreadKey, Int) => Future[Option[PosterLog]]
  )

  /**
    * 返信先のスレッドを取得します
    *
    * 停止中のスレッドには BBS_HEISA=checked を加える
    *
    * @param deps 依存関係
    * @return 板IDとスレッドキーから返信先のスレッドへのKleisli射（スレッドが無いか削除済みならNone）
    */
  def find(deps: Dependencies): Kleisli[Future, (BoardId, ThreadKey), Option[ThreadSnapshot]] = Kleisli { (board, key) =>
    deps.findSettings(board, key).flatMap {
      case Some(found) if found.status != ThreadStatus.Deleted =>
        (deps.findPosts(board, key), deps.findPosterLog(board, key, 1)).mapN { (posts, creatorLog) =>
          val settings =
            if (found.status == ThreadStatus.Stopped) found.threadSettingTxt.updated("BBS_HEISA", "checked") else found.threadSettingTxt
          Some(ThreadSnapshot(found.subject, posts, settings, creatorLog))
        }
      case _ => Future.successful(None)
    }
  }
}
