package io._3ch.bbs.repository.impl

import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.model.auth.AuthContext
import io._3ch.bbs.util.AuthCrypto
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** 焼解除時刻の照会。KVのキーに生のIPやアカウントIDを使わない */
object PostingBanRepository {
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
