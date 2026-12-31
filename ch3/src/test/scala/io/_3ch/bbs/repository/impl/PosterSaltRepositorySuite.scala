package io._3ch.bbs.repository.impl

import io._3ch.bbs.`do`.DurableTestKit
import munit.FunSuite

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class PosterSaltRepositorySuite extends FunSuite {
  test("ソルトは月ごとに1回だけ生成して KV に残し、同じ月なら同じ値を返す") {
    val env = DurableTestKit.newEnv()
    for {
      first <- PosterSaltRepository.resolve(env.worker)("2026-12")
      next <- PosterSaltRepository.resolve(env.worker)("2027-01")
      again <- PosterSaltRepository.resolve(env.worker)("2026-12")
      stored <- env.worker.CAP.get("poster_salt:2026-12").toFuture
    } yield {
      assert(first.matches("[0-9a-f]{64}"), first)
      assertEquals((again, stored.toOption), (first, Some(first)))
      assertNotEquals(next, first)
    }
  }
}
