package io._3ch.bbs.repository.impl

import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.model.auth.AuthContext
import io._3ch.bbs.util.AuthCrypto
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 焼規制の解除時刻のリポジトリ
  *
  * KVのキーに生のIPやアカウントIDを使わない
  */
object PostingBanRepository {

  /**
    * アカウントと接続元IPにかかる焼規制の解除時刻を取得します
    *
    * IPが空か、Lv10のアカウントでは、IPの焼規制を照会しない
    * POSTING_BANSが未設定なら空
    * KVの読み込みに失敗するか、値が数値でなければFutureの失敗
    *
    * @param env Workersの実行環境
    * @param crypto KVのキーに使う鍵付きハッシュの計算
    * @param ip 接続元IP
    * @param auth 認証したアカウントとセッション
    * @return 解除時刻（Unixミリ秒）
    */
  def expiries(env: WorkerEnv, crypto: AuthCrypto, ip: String, auth: AuthContext): Future[Vector[Long]] =
    env.POSTING_BANS.toOption.fold(Future.successful(Vector.empty[Long])) { kv =>
      val targets = Vector("account" -> auth.accountId) ++ Option.when(ip.nonEmpty && auth.lv != 10)("ip" -> ip)
      Future.traverse(targets) { (kind, value) =>
        crypto.mac("burn-" + kind, value).flatMap { digest =>
          kv.get(kind + ":" + digest).toFuture.map(raw => raw.toOption.flatMap(Option(_)).map(_.toLong))
        }
      }.map(_.flatten)
    }
}
