package io._3ch.bbs.service.auth

import io._3ch.bbs.service.auth.ports.{AbuseReviewLog, AccountManagementStore, AuthenticationKeys}
import io._3ch.common.domain.account.*
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/** 本人認証・キー発行を続けられない理由。文言と HTTP 状態はハンドラで決める */
enum AuthServiceFailure(val code: String) {
  case Invalid extends AuthServiceFailure("auth:invalid")
  case RateLimited extends AuthServiceFailure("auth:rate")
  case Unavailable extends AuthServiceFailure("auth:unavailable")

  /** ユーザー ID がすでに使われているか、予約語か、予約中である */
  case Taken extends AuthServiceFailure("auth:id:taken")

  /** メールアドレスが他のアカウントで使われている */
  case EmailTaken extends AuthServiceFailure("auth:email:taken")

  /** 確認メールを送れなかった */
  case MailFailed extends AuthServiceFailure("auth:mail:failed")
}

/** AuthServiceFailure を Future の失敗として運ぶ */
final case class AuthServiceException(failure: AuthServiceFailure) extends RuntimeException(failure.code)

/** 投稿同意、Turnstile、端末申告を確認した後に、認証要求を数えてアカウントを登録する */
final class ClientAuthentication(
    accounts: AccountManagementStore,
    keys: AuthenticationKeys,
    agreementVersion: String,
    review: AbuseReviewLog = AbuseReviewLog.none
) {

  /** 既存の本人なら端末と同意だけを更新し、未登録なら UID を予約して作成する。strict なら乱造検知の閾値を半分にする */
  def verify(
      deviceHash: String,
      keyIp: String,
      now: Double,
      existing: Option[AccountDescription] = None,
      strict: Boolean = false
  ): Future[AccountDescription] =
    Future.unit.flatMap { _ =>
      if (
        !AccountProfile.validTime(now) || !DedicatedBrowserTokens.validHash(keyIp) || agreementVersion.isEmpty ||
        (deviceHash.nonEmpty && !deviceHash.matches("[pgu](?:[0-9a-f]{18}|[0-9a-f]{16})"))
      ) {
        throw AuthServiceException(AuthServiceFailure.Invalid)
      }
      val counted =
        accounts.rate(keyIp, if (deviceHash.isEmpty) AuthRateHistory.anonymousDevice else "deviceHash:" + deviceHash, now).map(_ => ())
      for {
        _ <- counted
        counts <- accounts.rate(keyIp, "verify", now)
        _ <- flagged(keyIp, AbuseReason.ofVerify(counts, strict), counts, now)
        account <- existing match {
          case None          => createClient(deviceHash, keyIp, now, 8)
          case Some(account) => for {
              _ <- accounts.bindDevice(account.aid, deviceHash, keyIp, now)
              _ <- accounts.agree(account.aid, agreementVersion, now)
            } yield account.copy(agreedAt = now, agreementVersion = agreementVersion)
        }
      } yield account
    }

  /** 閾値を超えていれば「要確認」に載せてから拒否する。自動では規制しない */
  private def flagged(keyIp: String, reasons: Vector[AbuseReason], counts: AuthRateCounts, now: Double): Future[Unit] =
    if (reasons.isEmpty) Future.unit
    else Future.traverse(reasons)(review.flag(keyIp, _, counts, now).recover { case NonFatal(_) => () })
      .flatMap(_ => Future.failed(AuthServiceException(AuthServiceFailure.RateLimited)))

  private def createClient(deviceHash: String, keyIp: String, now: Double, attempts: Int): Future[AccountDescription] = {
    if (attempts <= 0) Future.failed(AuthServiceException(AuthServiceFailure.Unavailable))
    else Future.unit.flatMap { _ =>
      val aid = keys.aid()
      val uid = keys.uid()
      keys.index("uid", uid).flatMap {
        case None       => Future.failed(AuthServiceException(AuthServiceFailure.Unavailable))
        case Some(hash) => accounts.reserve("uid", hash, aid, now).recoverWith { case NonFatal(error) =>
            accounts.remove("uid", hash, aid).recover { case NonFatal(_) => () }.flatMap(_ => Future.failed(error))
          }.flatMap {
            case false => createClient(deviceHash, keyIp, now, attempts - 1)
            case true  =>
              (for {
                created <- accounts.create(
                  AccountProfile(
                    aid,
                    uid,
                    AccountKind.Client,
                    now,
                    Some(now + AccountProfile.clientLifetime),
                    now,
                    agreementVersion
                  ),
                  now
                )
                _ <- accounts.bindDevice(aid, deviceHash, keyIp, now)
                _ <- accounts.confirm("uid", hash, aid, now)
              } yield created).recoverWith { case NonFatal(error) =>
                accounts.remove("uid", hash, aid).recover { case NonFatal(_) => () }.flatMap(_ => Future.failed(error))
              }
          }
      }
    }
  }
}
