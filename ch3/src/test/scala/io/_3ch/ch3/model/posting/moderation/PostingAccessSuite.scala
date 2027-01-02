package io._3ch.ch3.model.posting.moderation

import munit.FunSuite

class PostingAccessSuite extends FunSuite {
  import PostingAccess.*

  import io._3ch.ch3.model.entity.AccountStatus

  test("アクセス規制、アカウント停止、焼規制の順で拒否する") {
    assertEquals(check(true, Some(AccountStatus.Suspended), List(11L), 10L), Some(Rejection.AccessDenied))
    assertEquals(check(false, Some(AccountStatus.Deleted), List(11L), 10L), Some(Rejection.InactiveAccount))
    assertEquals(check(false, Some(AccountStatus.Suspended), Nil, 10L), Some(Rejection.InactiveAccount))
  }

  test("複数の規制の最後の解除時刻で失効する") {
    val limits = List(8L, 10L)
    assertEquals(check(false, None, limits, 9L), Some(Rejection.Burned))
    assertEquals(check(false, Some(AccountStatus.Active), limits, 10L), None)
    assertEquals(check(false, None, limits, 11L), None)
  }
}
