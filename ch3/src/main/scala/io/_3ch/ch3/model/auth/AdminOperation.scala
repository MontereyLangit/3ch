package io._3ch.ch3.model.auth

import io._3ch.ch3.model.entity.Role
import io._3ch.ch3.model.posting.moderation.ThreadModeration

/**
  * 管理画面の操作
  *
  * @param code 監査ログに保存する値
  * @param role 操作に要る権限
  */
enum AdminOperation(val code: String, val role: Role) {

  /** 板設定とhead.txtの保存 */
  case SaveBoard extends AdminOperation("board.save", Role.Regulater)

  /** スレ立て規制の保存 */
  case SaveCreationLimit extends AdminOperation("board.save_creation_limit", Role.Regulater)

  /** 板から外部Actorへのフォローとブロックの変更 */
  case SaveFederation extends AdminOperation("board.save_federation", Role.Regulater)

  /** アクセス規制の保存（全板） */
  case SaveAccessRules extends AdminOperation("rules.save_access", Role.Regulater)

  /** NGワードの保存（全板） */
  case SaveNgWords extends AdminOperation("rules.save_ngwords", Role.Regulater)

  /** スレッドの削除 */
  case DeleteThread extends AdminOperation("thread.delete", Role.Deleter)

  /** スレッドの停止 */
  case StopThread extends AdminOperation("thread.stop", Role.Deleter)

  /** スレッドの停止解除 */
  case ResumeThread extends AdminOperation("thread.resume", Role.Deleter)

  /**
    * スレッドの移動
    *
    * 移動元と移動先の両方の権限が必要
    */
  case MoveThread extends AdminOperation("thread.move", Role.Deleter)

  /** スレッドの過去ログ目次への登録 */
  case RepairArchiveIndex extends AdminOperation("thread.repair_archive_index", Role.Deleter)

  /** レスの編集 */
  case EditPost extends AdminOperation("post.edit", Role.Deleter)

  /** レスのあぼーん */
  case DeletePost extends AdminOperation("post.delete", Role.Deleter)

  /** 投稿者情報の閲覧 */
  case InspectPosters extends AdminOperation("thread.inspect_posters", Role.Inspector)
}

/**
  * 管理画面の操作の対応付け
  */
object AdminOperation {

  /**
    * スレッドへの操作に対応する管理操作を求めます
    *
    * @param action スレッドへの操作
    * @return 管理操作
    */
  def of(action: ThreadModeration): AdminOperation = action match {
    case ThreadModeration.Delete               => DeleteThread
    case ThreadModeration.Stop                 => StopThread
    case ThreadModeration.Resume               => ResumeThread
    case ThreadModeration.Move(_, _)           => MoveThread
    case ThreadModeration.EditPost(_, _, _, _) => EditPost
    case ThreadModeration.DeletePost(_)        => DeletePost
  }
}
