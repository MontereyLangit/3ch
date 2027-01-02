package io._3ch.ch3.model.entity

import io._3ch.ch3.common.model.{BoardId, ThreadTitle}
import io._3ch.ch3.common.model.posting.ThreadWriteRejection
import munit.FunSuite

class EntitySuite extends FunSuite {
  private val news = BoardId.create("news").toOption.get
  private val live = BoardId.create("live").toOption.get

  test("追記の拒否は、停止・削除、スレ立ての重複、返信先の不在の順に判定する") {
    val active = ThreadState(ThreadStatus.Active, lastResNo = 1)
    assertEquals(active.writeRejection(creating = false), None)
    assertEquals(active.writeRejection(creating = true), Some(ThreadWriteRejection.DuplicateKey))
    assertEquals(active.copy(lastResNo = 0).writeRejection(creating = true), None)
    assertEquals(active.copy(lastResNo = 0).writeRejection(creating = false), Some(ThreadWriteRejection.Missing))
    for (status <- Seq(ThreadStatus.Stopped, ThreadStatus.Deleted))
      assertEquals(ThreadState(status, lastResNo = 1).writeRejection(creating = true), Some(ThreadWriteRejection.Unavailable))
  }

  test("停止中は★の出る投稿だけが追記でき、削除済みには誰も追記できない") {
    assertEquals(ThreadState(ThreadStatus.Stopped, 1).writeRejection(creating = false, starred = true), None)
    assertEquals(
      ThreadState(ThreadStatus.Deleted, 1).writeRejection(creating = false, starred = true),
      Some(ThreadWriteRejection.Unavailable)
    )
  }

  test("writable の状態には拒否の理由が無い") {
    assertEquals(ThreadState.writable(0).writeRejection(creating = true), None)
    assertEquals(ThreadState.writable(5).writeRejection(creating = false), None)
  }

  test("先に投稿枠を確保した投稿者を履歴に加え、記録済みなら二重に数えない") {
    val first = RecentPoster(BoardId.create("sample").toOption.get, "a", None, None, Some("ip"), None, None, None, None, 10)
    val second = first.copy(createdAt = 20)
    val created = first.copy(subject = ThreadTitle.create("題名").toOption, createdAt = 15)
    val reservation = PostReservation(1, Vector(first, created))
    assertEquals(reservation.history(Vector(second, first)), Vector(second, created, first))
    assertEquals(reservation.creators, Vector(created))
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
    val none = AccountAuthState("a", AccountStatus.Active, 0, None, hasClientId = false, hasEmail = false, 0, None)
    assert(none.isUnauthenticated)
    assert(!none.copy(hasClientId = true).isUnauthenticated)
    assert(!none.copy(oauthCount = 1).isUnauthenticated)
  }
}
