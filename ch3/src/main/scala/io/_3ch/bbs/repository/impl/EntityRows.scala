package io._3ch.bbs.repository.impl

import io._3ch.bbs.model.entity.*
import io._3ch.bbs.external.sql.{SqlColumn, SqlRow}
import io._3ch.common.model.{BbsSettings, BoardId, ThreadKey, ThreadTitle}

/**
  * ドメインモデルと行の変換
  *
  * D1の表と、Durable ObjectのRPCで受け渡す行の両方に使う
  */
object EntityRows {

  given SqlColumn[BoardId] = SqlColumn.of[BoardId](_.value)(Function.unlift {
    case text: String => BoardId.create(text).toOption
    case _            => None
  })

  given SqlColumn[ThreadKey] = SqlColumn.of[ThreadKey](_.value)(Function.unlift {
    case number: Double => ThreadKey.create(number.toLong).toOption
    case _              => None
  })

  given SqlColumn[ThreadTitle] = SqlColumn.of[ThreadTitle](_.value)(Function.unlift {
    case text: String => ThreadTitle.create(text).toOption
    case _            => None
  })

  /**
    * 板設定もスレ設定もSETTING.TXTの形式で保存する
    *
    * <DIR_NAME> は保存前に BbsSettings.create で置き換えておく
    */
  given SqlColumn[BbsSettings] = SqlColumn.of[BbsSettings](_.toString) { case text: String => BbsSettings.parse(text, "\n") }

  given SqlColumn[ThreadStatus] = SqlColumn.coded(ThreadStatus.values)(_.code)
  given SqlColumn[AccountStatus] = SqlColumn.coded(AccountStatus.values)(_.code)
  given SqlColumn[EmailVerificationPurpose] = SqlColumn.coded(EmailVerificationPurpose.values)(_.code)
  given SqlColumn[Role] = SqlColumn.coded(Role.values)(_.code)
  given SqlColumn[ActorType] = SqlColumn.coded(ActorType.values)(_.code)
  given SqlColumn[FollowStatus] = SqlColumn.coded(FollowStatus.values)(_.code)
  given SqlColumn[SessionType] = SqlColumn.coded(SessionType.values)(_.code)
  given SqlColumn[LogResult] = SqlColumn.coded(LogResult.values)(_.code)

  /**
    * コンマ区切りの板ID
    *
    * NULLは全板を表す空の並び
    * 同じ組が同じ文字列になるように並べ替えて保存する
    */
  given SqlColumn[Vector[BoardId]] = SqlColumn.of[Vector[BoardId]](boards =>
    Option.when(boards.nonEmpty)(boards.map(_.value).distinct.sorted.mkString(","))
  ) {
    case null         => Vector.empty
    case text: String => text.split(",").toVector.flatMap(BoardId.create(_).toOption)
  }

  given SqlRow[Category] = SqlRow.derived
  given SqlRow[Board] = SqlRow.derived
  given SqlRow[BoardMenuEntry] = SqlRow.derived
  given SqlRow[Thread] = SqlRow.derived
  given SqlRow[ThreadSettings] = SqlRow.derived
  given SqlRow[ThreadCreationCount] = SqlRow.derived
  given SqlRow[ThreadMeta] = SqlRow.derived
  given SqlRow[ThreadState] = SqlRow.derived
  given SqlRow[Post] = SqlRow.derived
  given SqlRow[PosterLog] = SqlRow.derived
  given SqlRow[ThreadPostCount] = SqlRow.derived
  given SqlRow[RecentPost] = SqlRow.derived
  given SqlRow[RecentPostCount] = SqlRow.derived
  given SqlRow[RecentPoster] = SqlRow.derived
  given SqlRow[FeedPost] = SqlRow.derived
  given SqlRow[NewPost] = SqlRow.derived
  given SqlRow[ThreadTatesugi] = SqlRow.derived
  given SqlRow[ThreadTatesugiMatch] = SqlRow.derived
  given SqlRow[Device] = SqlRow.derived
  given SqlRow[Account] = SqlRow.derived
  given SqlRow[AccountCredential] = SqlRow.derived
  given SqlRow[AccountAuthState] = SqlRow.derived
  given SqlRow[AccountSummary] = SqlRow.derived
  given SqlRow[EmailVerification] = SqlRow.derived
  given SqlRow[OAuthProvider] = SqlRow.derived
  given SqlRow[OAuthIdentity] = SqlRow.derived
  given SqlRow[AccountRole] = SqlRow.derived
  given SqlRow[Actor] = SqlRow.derived
  given SqlRow[ActorKey] = SqlRow.derived
  given SqlRow[ActorFollow] = SqlRow.derived
  given SqlRow[ExternalActorCap] = SqlRow.derived
  given SqlRow[Session] = SqlRow.derived
  given SqlRow[ClientToken] = SqlRow.derived
  given SqlRow[AccountExp] = SqlRow.derived
  given SqlRow[AccountPostAudit] = SqlRow.derived
  given SqlRow[LatestPost] = SqlRow.derived
  given SqlRow[SessionLog] = SqlRow.derived
  given SqlRow[ClientTokenLog] = SqlRow.derived
  given SqlRow[AccountLog] = SqlRow.derived
  given SqlRow[MailSendLog] = SqlRow.derived
  given SqlRow[AuthFailedLog] = SqlRow.derived
  given SqlRow[AdminAudit] = SqlRow.derived
}
