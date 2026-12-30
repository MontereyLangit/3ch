package io._3ch.bbs.domain.entity

import io._3ch.common.domain.BoardId
import io._3ch.common.domain.posting.ThreadWriteRejection
import munit.FunSuite

class EntitySuite extends FunSuite {
  private val news = BoardId.create("news").toOption.get
  private val live = BoardId.create("live").toOption.get

  test("追記の拒否は、停止・削除、スレ立ての重複、返信先の不在の順に判定する") {
    val active = ThreadState(ThreadStatus.Active, exists = true)
    assertEquals(active.writeRejection(creating = false), None)
    assertEquals(active.writeRejection(creating = true), Some(ThreadWriteRejection.DuplicateKey))
    assertEquals(active.copy(exists = false).writeRejection(creating = true), None)
    assertEquals(active.copy(exists = false).writeRejection(creating = false), Some(ThreadWriteRejection.Missing))
    for (status <- Seq(ThreadStatus.Stopped, ThreadStatus.Deleted))
      assertEquals(ThreadState(status, exists = true).writeRejection(creating = true), Some(ThreadWriteRejection.Unavailable))
  }

  test("追記できる状態は writable だけで、それ以外は必ず拒否の理由がある") {
    for {
      creating <- Seq(true, false)
      status <- ThreadStatus.values
      exists <- Seq(true, false)
    } {
      val state = ThreadState(status, exists)
      assertEquals(state.writeRejection(creating).isEmpty, state == ThreadState.writable(creating))
    }
  }

  test("権限は対象の板だけで行使でき、対象が空なら全板で行使できる") {
    val scoped = AccountRole("r", "a", Role.Deleter, Vector(news), 0)
    assert(scoped.covers(news))
    assert(!scoped.covers(live))
    assert(scoped.copy(targetBoards = Vector.empty).covers(live))
  }

  test("セッションと専ブラトークンは期限と失効で無効になる") {
    val session = Session("s", "a", None, SessionType.Web, None, isDisabled = false, None, 0, 100, None)
    assert(session.isActive(99))
    assert(!session.isActive(100))
    assert(!session.copy(isDisabled = true).isActive(0))
    val token = ClientToken("t", "a", None, "post", 0, 100, None, None)
    assert(token.isBindable(99))
    assert(!token.isBindable(100))
    assert(!token.copy(boundAt = Some(1)).isBindable(2))
    assert(!token.copy(revokedAt = Some(1)).isBindable(2))
  }

  test("認証手段が無いアカウントは未認証とする") {
    val none = AccountAuthState("a", AccountStatus.Active, 0, None, hasClientId = false, hasPassword = false, 0, None)
    assert(none.isUnauthenticated)
    assert(!none.copy(hasClientId = true).isUnauthenticated)
    assert(!none.copy(oauthCount = 1).isUnauthenticated)
  }
}
