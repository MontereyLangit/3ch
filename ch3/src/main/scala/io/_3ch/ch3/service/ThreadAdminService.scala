package io._3ch.ch3.service

import cats.data.{EitherT, Kleisli}
import cats.instances.future.*
import io._3ch.ch3.common.model.posting.SettingNote
import io._3ch.ch3.model.entity.{Board, Post, PosterLog, Thread, ThreadSettings, ThreadStatus}
import io._3ch.ch3.model.posting.moderation.{ThreadModeration, ThreadModerationError}
import io._3ch.ch3.common.model.{BbsSettings, BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/**
  * 管理画面からのスレッド操作サービス
  */
object ThreadAdminService {

  /**
    * 依存関係
    *
    * @param findThread スレッドの取得
    * @param findSettings 板設定とスレッド設定の取得
    * @param listPosts レス番号順のレスの取得
    * @param listPosterLogs 全レスの投稿者情報の取得
    * @param replacePost レスの表示内容の差し替え
    * @param updateListedStatus 一覧情報の状態の更新
    * @param updateWriteStatus スレッド本体の状態の更新（書き込みの可否を決める）
    * @param insertBoard 板の追加（既にあれば何もしない）
    * @param insertThread スレッドの追加
    * @param importPosts 移動元のレスと投稿者情報の取り込み（同じ移動元から取り込み済みならtrue）
    * @param updateList 板のスレッド一覧のキャッシュへの反映
    * @param nowMillis 現在時刻（Unixミリ秒）の取得
    */
  final case class Dependencies(
      findThread: (BoardId, ThreadKey) => Future[Option[Thread]],
      findSettings: (BoardId, ThreadKey) => Future[Option[ThreadSettings]],
      listPosts: (BoardId, ThreadKey) => Future[Vector[Post]],
      listPosterLogs: (BoardId, ThreadKey) => Future[Vector[PosterLog]],
      replacePost: (BoardId, ThreadKey, Post) => Future[Boolean],
      updateListedStatus: (BoardId, ThreadKey, ThreadStatus) => Future[Boolean],
      updateWriteStatus: (BoardId, ThreadKey, ThreadStatus) => Future[Unit],
      insertBoard: Board => Future[Boolean],
      insertThread: (Thread, BbsSettings) => Future[Boolean],
      importPosts: ((BoardId, ThreadKey), BoardId, ThreadKey, Vector[Post], Vector[PosterLog]) => Future[Boolean],
      updateList: Thread => Future[Unit],
      nowMillis: () => Double
  )

  /**
    * 管理画面に出すスレッドの内容
    *
    * @param thread スレッド
    * @param posts レス番号順のレス
    * @param logs レス番号順の投稿者情報
    */
  final case class Inspection(thread: Thread, posts: Vector[Post], logs: Vector[PosterLog])

  /**
    * スレッドへの操作の入力
    *
    * @param board 板ID
    * @param key スレッドキー
    * @param action 操作
    */
  final case class ModerationInput(board: BoardId, key: ThreadKey, action: ThreadModeration)

  /**
    * スレッドの内容を取得します
    *
    * 停止済みと削除済みのスレッドも取得する
    *
    * @param deps 依存関係
    * @return 板IDとスレッドキーからスレッドの内容へのKleisli射
    */
  def inspect(deps: Dependencies): Kleisli[Future, (BoardId, ThreadKey), Option[Inspection]] = Kleisli { (board, key) =>
    deps.findThread(board, key).flatMap(_.fold(Future.successful(Option.empty[Inspection])) { thread =>
      for {
        posts <- deps.listPosts(board, key)
        logs <- deps.listPosterLogs(board, key)
      } yield Some(Inspection(thread, posts, logs))
    })
  }

  /**
    * スレッドを操作します
    *
    * @param deps 依存関係
    * @return 入力から操作の結果へのKleisli射
    */
  def moderate(deps: Dependencies): Kleisli[Future, ModerationInput, Either[ThreadModerationError, Unit]] = Kleisli { input =>
    deps.findThread(input.board, input.key).flatMap(_.fold(rejected(ThreadModerationError.ThreadMissing)) { thread =>
      input.action match {
        case ThreadModeration.Delete => updateStatus(deps, thread, ThreadStatus.Deleted).map(Right(_))
        // 削除済みのスレッドを停止・解除しても、一覧には戻さない
        case ThreadModeration.Stop | ThreadModeration.Resume if thread.isDeleted => Future.successful(Right(()))
        case ThreadModeration.Stop                                  => updateStatus(deps, thread, ThreadStatus.Stopped).map(Right(_))
        case ThreadModeration.Resume                                => updateStatus(deps, thread, ThreadStatus.Active).map(Right(_))
        case ThreadModeration.EditPost(number, name, mail, message) =>
          replacePost(deps, thread, number) { post =>
            // >>1に足した設定の変更内容は編集の対象にしない
            post.copy(name = name, mail = mail, message = message + SettingNote.split(post.message)._2)
          }
        case ThreadModeration.DeletePost(number) => replacePost(deps, thread, number)(_.aboned)
        case ThreadModeration.Move(board, key)   => move(deps, thread, board, key)
      }
    })
  }

  private def rejected(error: ThreadModerationError): Future[Either[ThreadModerationError, Unit]] = Future.successful(Left(error))

  /**
    * スレッドの状態を更新します
    *
    * 途中で失敗しても削除したスレッドが一覧に戻らないように、一覧情報を先に更新する
    *
    * @param deps 依存関係
    * @param thread スレッド
    * @param status 更新後の状態
    */
  private def updateStatus(deps: Dependencies, thread: Thread, status: ThreadStatus): Future[Unit] = for {
    _ <- deps.updateListedStatus(thread.boardId, thread.threadKey, status)
    _ <- deps.updateWriteStatus(thread.boardId, thread.threadKey, status)
    _ <- deps.updateList(thread.copy(status = status))
  } yield ()

  private def replacePost(deps: Dependencies, thread: Thread, number: Int)(change: Post => Post): Future[Either[
    ThreadModerationError,
    Unit
  ]] = (for {
    posts <- EitherT.liftF(deps.listPosts(thread.boardId, thread.threadKey))
    post <- EitherT.fromOption[Future](posts.find(_.resNo == number), ThreadModerationError.PostMissing)
    _ <- EitherT.liftF[Future, ThreadModerationError, Boolean](deps.replacePost(thread.boardId, thread.threadKey, change(post)))
  } yield ()).value

  /**
    * 移動先に内容を写してから、移動元を削除済みにします
    *
    * 写している間の書き込みを失わないように、先に移動元の書き込みだけを止める
    * 途中で失敗しても、同じ移動先で再実行すれば続きから完了する
    *
    * @param deps 依存関係
    * @param source 移動元のスレッド
    * @param board 移動先の板ID
    * @param key 移動先のスレッドキー
    * @return 操作の結果
    */
  private def move(
      deps: Dependencies,
      source: Thread,
      board: BoardId,
      key: ThreadKey
  ): Future[Either[ThreadModerationError, Unit]] = {
    val target = source.copy(boardId = board, threadKey = key, lastPostedAt = deps.nowMillis().toLong)
    if (source.boardId == board && source.threadKey == key) rejected(ThreadModerationError.SameThread)
    else if (source.isDeleted) rejected(ThreadModerationError.AlreadyRemoved)
    else deps.findThread(board, key).flatMap {
      // 移動元へ戻す操作は、写した内容が同じでも再実行ではない
      case Some(used) if used.isDeleted => rejected(ThreadModerationError.TargetUsed)
      case _                            => copyAndRemove(deps, source, target)
    }
  }

  /**
    * 移動元の内容を移動先に写し、移動元を削除済みにします
    *
    * 写す前に失敗した場合は、移動元の状態を元に戻す
    * 写した後に失敗した場合は、写した内容と食い違わないように移動元を止めたままにし、再実行で続きから完了する
    *
    * @param deps 依存関係
    * @param source 移動元のスレッド
    * @param target 移動先のスレッド
    * @return 操作の結果
    */
  private def copyAndRemove(deps: Dependencies, source: Thread, target: Thread): Future[Either[ThreadModerationError, Unit]] = {
    val (board, key) = (target.boardId, target.threadKey)
    def restore(): Future[Unit] = deps.updateWriteStatus(source.boardId, source.threadKey, source.status)
    for {
      settings <- deps.findSettings(source.boardId, source.threadKey)
      (posts, logs) <- stopAndRead(deps, source).recoverWith { case error =>
        restore().transformWith(_ => Future.failed(error))
      }
      importing = () => deps.importPosts((source.boardId, source.threadKey), board, key, posts, logs)
      // 応答を受け取れず、写せたか分からない場合は、もう一度呼んで確かめる
      imported <- importing().recoverWith { case NonFatal(_) => importing() }
      copied <- if (imported) deps.listPosts(board, key) else Future.successful(Vector.empty)
      // 移動先の公開後に付いたレスは残し、写した後に移動元が変わっていれば続きとはみなさない
      result <- if (imported && copied.startsWith(posts)) {
        val moved = target.copy(resnum = copied.lastOption.fold(source.resnum)(_.resNo))
        for {
          _ <- deps.updateWriteStatus(board, key, source.status)
          _ <- deps.insertBoard(Board.initial(board, moved.lastPostedAt))
          _ <- deps.insertThread(moved, settings.fold(BbsSettings.parse("", "\n"))(_.threadSettingTxt))
          _ <- deps.updateList(moved)
          _ <- updateStatus(deps, source, ThreadStatus.Deleted)
        } yield Right(())
      } else restore().map(_ => Left(ThreadModerationError.TargetUsed))
    } yield result
  }

  private def stopAndRead(deps: Dependencies, source: Thread): Future[(Vector[Post], Vector[PosterLog])] = for {
    _ <- deps.updateWriteStatus(source.boardId, source.threadKey, ThreadStatus.Stopped)
    posts <- deps.listPosts(source.boardId, source.threadKey)
    logs <- deps.listPosterLogs(source.boardId, source.threadKey)
  } yield (posts, logs)
}
