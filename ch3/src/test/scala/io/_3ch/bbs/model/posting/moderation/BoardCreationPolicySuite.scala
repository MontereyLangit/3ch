package io._3ch.bbs.model.posting.moderation

import munit.FunSuite

class BoardCreationPolicySuite extends FunSuite {
  import BoardCreationPolicy.*

  import io._3ch.bbs.model.entity.ThreadTatesugiMatch

  private val group = ThreadTatesugiMatch(false, true, true, false)

  test("通常レスには適用せず、スレ立ては同名、本人、広域の順に拒否する") {
    assertEquals(check(false, true, true, Some(group), true), None)
    assertEquals(check(true, true, true, Some(group), true), Some(Rejection.DuplicateTitle))
    assertEquals(check(true, false, true, Some(group), true), Some(Rejection.Junban))
    assertEquals(check(true, false, false, Some(group), true), Some(Rejection.Tatesugi))
    assertEquals(check(true, false, false, None, true), None)
  }

  test("別々の行でASNと地域が一致しても同じ組とはみなさない") {
    assertEquals(check(true, false, false, Some(group), false), None)
    assertEquals(check(true, false, false, Some(group.copy(byIspRange = true)), false), Some(Rejection.Tatesugi))
    assertEquals(check(true, false, false, Some(group.copy(byDevice = true)), false), Some(Rejection.Tatesugi))
  }
}
