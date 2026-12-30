package io._3ch.bbs.repository

import io._3ch.bbs.domain.posting.ThreadSnapshot
import io._3ch.bbs.service.posting.ports.ThreadStore
import io._3ch.bbs.domain.posting.{ThreadPosting, ThreadWriteResult}
import io._3ch.bbs.domain.posting.moderation.{PostRateFinding, PostRateRejection, ThreadCreationRejection}
import io._3ch.bbs.durable.codec.{PostingCodec, ThreadOwnerCodec}
import io._3ch.bbs.external.cloudflare.{ThreadDoStub, WorkerEnv}
import io._3ch.common.domain.{BbsSettings, BoardId}
import io._3ch.common.domain.posting.{PhoebeAdmission, ThreadWriteRejection}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * スレッドリポジトリ
  */
object ThreadRepository {

  /**
    * スレッドに対応するThread DOのスタブを取得します
    *
    * @param board 板ID
    * @param key スレッドキー
    * @param e Workersの実行環境
    * @return Thread DOのスタブ
    */
  def stub(board: BoardId, key: String, e: WorkerEnv): ThreadDoStub = e.THREAD_DO.get(e.THREAD_DO.idFromName(s"${board.value}/$key"))

  /**
    * スレッド設定を取得します
    *
    * @param board 板ID
    * @param key スレッドキー
    * @param e Workersの実行環境
    * @return スレッド設定
    */
  def readSettings(board: BoardId, key: String, e: WorkerEnv): Future[BbsSettings] =
    stub(board, key, e).getSettings().toFuture.map(BbsSettings.parse(_, "<>"))

  /**
    * datと投稿ログに1レス分を追記します
    *
    * スレッドの状態、必要Lv、スレ立て規制、連投規制による拒否は戻り値で表現
    * それ以外の障害はFutureの失敗
    *
    * @param board 板ID
    * @param key スレッドキー
    * @param datLine 追記するdatの行
    * @param logLine 追記する投稿ログの行
    * @param posting 書き込み時の判定に使う投稿情報
    * @param e Workersの実行環境
    * @return 追記の結果（書き込めた場合は確定したレス番号を含む）
    */
  def addRes(
      board: BoardId,
      key: String,
      datLine: String,
      logLine: String,
      posting: ThreadPosting,
      e: WorkerEnv
  ): Future[ThreadWriteResult] =
    stub(board, key, e).addRes(datLine, logLine, PostingCodec.encode(posting)).toFuture
      .map { result =>
        if (result.swallowed) ThreadWriteResult.Swallowed(result.count)
        else ThreadWriteResult.Written(result.count, result.observed.toSeq.flatMap(PostRateFinding.fromCode))
      }
      .recover { case Refusal(result) => result }

  /**
    * 投稿処理で使うスレッドストアを生成します
    *
    * @param e Workersの実行環境
    * @return スレッドストア
    */
  def store(e: WorkerEnv): ThreadStore = new ThreadStore {
    def readDatBeforeCreation(board: BoardId, key: String): Future[String] = stub(board, key, e).getDat().toFuture

    def readForReply(board: BoardId, key: String): Future[ThreadSnapshot] = {
      val thread = stub(board, key, e)
      val dat = thread.getDat(board.value, key).toFuture
      val settings = readSettings(board, key, e)
      val owner = thread.getOwner().toFuture
      dat.zip(settings).zip(owner).map { case ((d, s), o) =>
        ThreadSnapshot(
          d,
          s,
          () =>
            if (js.DynamicImplicits.truthValue(o.asInstanceOf[js.Dynamic])) Some(ThreadOwnerCodec.decode(o.asInstanceOf[js.Dynamic]))
            else None
        )
      }
    }

    def addRes(board: BoardId, key: String, datLine: String, logLine: String, posting: ThreadPosting): Future[ThreadWriteResult] =
      ThreadRepository.addRes(board, key, datLine, logLine, posting, e)
  }

  /**
    * Thread DOのエラーから拒否結果を抽出するオブジェクト
    */
  private object Refusal {
    def unapply(error: Throwable): Option[ThreadWriteResult] = {
      val text = error match {
        case x: js.JavaScriptException => String.valueOf(x.exception)
        case other                     => other.toString
      }
      val code = text.stripPrefix("Error: ")
      ThreadWriteRejection.fromCode(code).map(ThreadWriteResult.Refused(_))
        .orElse(PhoebeAdmission.requiredOf(code).map(ThreadWriteResult.LevelRequired(_)))
        .orElse(ThreadCreationRejection.fromCode(code).map(ThreadWriteResult.CreationLimited(_)))
        .orElse(PostRateRejection.fromCode(code).map(ThreadWriteResult.RateLimited(_)))
    }
  }
}
