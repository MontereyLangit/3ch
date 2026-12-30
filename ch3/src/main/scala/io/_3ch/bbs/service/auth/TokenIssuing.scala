package io._3ch.bbs.service.auth

import io._3ch.bbs.service.auth.ports.{AccountManagementStore, AuthenticationKeys}
import io._3ch.common.domain.account.{AbuseThresholds, AccountDescription, AccountProfile, DedicatedBrowserTokens}
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/**
  * 発行直後の専ブラキー
  *
  * 平文のキーは発行時に一度だけ返し、永続化やログ出力をしないこと
  *
  * @param tokenId 専ブラキーのID
  * @param token 平文の専ブラキー
  */
final case class IssuedToken(tokenId: String, token: String)

/**
  * 専ブラキーの発行サービス
  *
  * @param accounts アカウントと索引の操作ポート
  * @param keys 専ブラキーと索引キーの生成ポート
  */
final class TokenIssuing(accounts: AccountManagementStore, keys: AuthenticationKeys) {

  /**
    * 専ブラキーを発行します
    *
    * アカウントごとの1日の発行回数が上限を超えた場合は、AuthServiceExceptionによるFutureの失敗
    * 発行の途中で失敗した場合は、キーの失効と索引の削除を試行
    *
    * @param account 発行対象のアカウント
    * @param now 現在時刻（秒）
    * @return 発行した専ブラキー
    */
  def issue(account: AccountDescription, now: Double): Future[IssuedToken] = for {
    key <- keys.index("token-issue", account.aid).map(_.getOrElse(throw AuthServiceException(AuthServiceFailure.Unavailable)))
    counts <- accounts.rate(key, "token", now)
    _ = if (!AbuseThresholds.tokenIssue(counts)) throw AuthServiceException(AuthServiceFailure.RateLimited)
    issued <- issueCounted(account, now)
  } yield issued

  private def issueCounted(account: AccountDescription, now: Double): Future[IssuedToken] = Future.unit.flatMap { _ =>
    val token = keys.token()
    val id = keys.tokenId()
    if (!AccountProfile.validTime(now) || !token.matches("[a-z2-7]{20}") || !DedicatedBrowserTokens.validId(id)) {
      throw AuthServiceException(AuthServiceFailure.Invalid)
    }
    keys.index("token", token).flatMap {
      case None       => Future.failed(AuthServiceException(AuthServiceFailure.Unavailable))
      case Some(hash) => accounts.reserve("token", hash, account.aid, now, Some(id)).recoverWith { case NonFatal(error) =>
          accounts.remove("token", hash, account.aid).recover { case NonFatal(_) => () }.flatMap(_ => Future.failed(error))
        }.flatMap {
          case false => Future.failed(AuthServiceException(AuthServiceFailure.Unavailable))
          case true  =>
            (for {
              _ <- accounts.issueToken(account.aid, id, hash, now)
              _ <- accounts.confirm("token", hash, account.aid, now)
            } yield IssuedToken(id, token)).recoverWith { case NonFatal(error) =>
              for {
                _ <- accounts.revokeToken(account.aid, id, now).recover { case NonFatal(_) => () }
                _ <- accounts.remove("token", hash, account.aid).recover { case NonFatal(_) => () }
                result <- Future.failed[IssuedToken](error)
              } yield result
            }
        }
    }
  }
}
