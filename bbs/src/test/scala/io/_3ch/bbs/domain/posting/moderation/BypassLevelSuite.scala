package io._3ch.bbs.domain.posting.moderation

import munit.FunSuite

class BypassLevelSuite extends FunSuite {
  test("admin と staff は誰も免除せず、ほかの段階はキャップを付けた投稿だけを免除する") {
    val exempted = BypassLevel.values.toSeq.map(level => level -> (level.exempts(BypassPoster()), level.exempts(BypassPoster(cap = true))))
    assertEquals(
      exempted,
      Seq(
        BypassLevel.Admin -> (false, false),
        BypassLevel.Staff -> (false, false),
        BypassLevel.Privileged -> (false, true),
        BypassLevel.L10 -> (false, true),
        BypassLevel.Login -> (false, true)
      )
    )
  }

  test("設定の値を前後の空白を除いて読み、知らない値は None") {
    assertEquals(BypassLevel.values.toSeq.map(level => BypassLevel.parse(s" ${level.value} ")), BypassLevel.values.toSeq.map(Some(_)))
    assertEquals(BypassLevel.parse("Admin"), None)
    assertEquals(BypassLevel.parse(""), None)
    assertEquals(BypassLevel.Default, BypassLevel.Privileged)
  }
}
