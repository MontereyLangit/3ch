package io._3ch.ch3.service

import cats.data.Kleisli
import io._3ch.ch3.model.entity.Board
import io._3ch.ch3.model.posting.moderation.{ThreadCreationSettingError, ThreadCreationSettings}
import io._3ch.ch3.common.model.{BbsSettings, BoardId}

import scala.collection.immutable.ListMap
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 管理画面からの板設定の変更サービス
  */
object BoardAdminService {

  /**
    * 依存関係
    *
    * @param findBoard 板の取得
    * @param insertBoard 板の追加（既にあれば何もしない）
    * @param updateSettings 板名、設定、head.txtの更新
    * @param replaceSettings 板名と設定の更新（読み込んだ後に更新されていない場合だけ）
    * @param nowMillis 現在時刻（Unixミリ秒）の取得
    */
  final case class Dependencies(
      findBoard: BoardId => Future[Option[Board]],
      insertBoard: Board => Future[Boolean],
      updateSettings: (BoardId, String, BbsSettings, String, Long) => Future[Boolean],
      replaceSettings: (Board, String, BbsSettings, Long) => Future[Boolean],
      nowMillis: () => Double
  )

  /**
    * 板設定を保存しない理由
    */
  enum Rejection {

    /**
      * スレ立て規制の設定が不正
      *
      * @param error 設定の誤り
      */
    case InvalidSettings(error: ThreadCreationSettingError)

    /**
      * 読み込んだ後に、他の操作で更新された
      */
    case Conflict
  }

  /**
    * 板設定とhead.txtの入力
    *
    * @param board 板ID
    * @param settings SETTING.TXTの本文
    * @param head head.txtの本文
    */
  final case class SaveInput(board: BoardId, settings: String, head: String)

  /**
    * スレ立て規制の設定の入力
    *
    * @param board 板ID
    * @param values 差し替える設定名と値の組
    */
  final case class CreationLimitInput(board: BoardId, values: Seq[(String, String)])

  /**
    * 板設定とhead.txtを保存します
    *
    * @param deps 依存関係
    * @return 入力から保存の結果へのKleisli射
    */
  def save(deps: Dependencies): Kleisli[Future, SaveInput, Either[Rejection, Unit]] = Kleisli { input =>
    val settings = BbsSettings.create(input.settings, input.board)
    ThreadCreationSettings.fromSettings(settings) match {
      case Left(error) => Future.successful(Left(Rejection.InvalidSettings(error)))
      case Right(_)    =>
        val board = Board.create(input.board, settings, input.head, deps.nowMillis().toLong)
        deps.insertBoard(board).flatMap { inserted =>
          if (inserted) Future.successful(Right(()))
          else deps.updateSettings(board.boardId, board.title, settings, board.headTxt, board.updatedAt).map(_ => Right(()))
        }
    }
  }

  /**
    * スレ立て規制の設定だけを差し替えます
    *
    * 他の設定とhead.txtは変えない
    *
    * @param deps 依存関係
    * @return 入力から保存の結果へのKleisli射
    */
  def saveCreationLimit(deps: Dependencies): Kleisli[Future, CreationLimitInput, Either[Rejection, Unit]] = Kleisli { input =>
    val now = deps.nowMillis().toLong
    deps.findBoard(input.board).flatMap { found =>
      val board = found.getOrElse(Board.initial(input.board, now))
      val names = input.values.map { case (name, _) => name }.toSet
      val kept = board.settingTxt.value.filterNot { case (name, _) => names.contains(name.trim) }
      val settings = BbsSettings(kept ++ ListMap.from(input.values))
      ThreadCreationSettings.fromSettings(settings) match {
        case Left(error) => Future.successful(Left(Rejection.InvalidSettings(error)))
        case Right(_)    =>
          val saved = if (found.isDefined) deps.replaceSettings(board, Board.titleOf(input.board, settings), settings, now)
          else deps.insertBoard(board.copy(settingTxt = settings))
          saved.map(Either.cond(_, (), Rejection.Conflict))
      }
    }
  }
}
