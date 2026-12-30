package io._3ch.bbs.repository.impl

import io._3ch.bbs.`do`.DurableTestKit
import munit.FunSuite

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class CapRepositorySuite extends FunSuite {
  test("登録したキャップを読み、未登録と空の表示名は None") {
    val env = DurableTestKit.newEnv()
    env.putCap("pass", "ハンドル★")
    env.putCap("empty", "")
    for {
      found <- CapRepository.find(env.worker)("pass")
      missing <- CapRepository.find(env.worker)("none")
      empty <- CapRepository.find(env.worker)("empty")
    } yield {
      assertEquals(found.map(cap => (cap.name, cap.strong)), Some(("ハンドル", true)))
      assertEquals((missing, empty), (None, None))
    }
  }
}
