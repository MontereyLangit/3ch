package io._3ch.bbs.domain.entity

import io._3ch.common.domain.{BoardId, ThreadKey}
import io._3ch.common.domain.posting.ThreadWriteRejection
import munit.FunSuite

class EntitySuite extends FunSuite {
  private val news = BoardId.create("news").toOption.get
  private val live = BoardId.create("live").toOption.get

  private def thread(key: Long, resnum: Int, postedAt: Long, status: ThreadStatus = ThreadStatus.Active): Thread =
    Thread(news, ThreadKey.create(key).toOption.get, s"題名$key", None, resnum, 0, 0, status, postedAt)

  test("一覧は最終書き込みの新しい順に並べ替え、上限を超えた分を除く") {
    val a = thread(1700000001L, 1, 10)
    val b = thread(1700000002L, 1, 20)
    val bumped = a.copy(resnum = 2, lastPostedAt = 30)
    assertEquals(Thread.updateList(Vector(b, a), bumped, 10), Vector(bumped, b))
    val c = thread(1700000003L, 1, 40)
    assertEquals(Thread.updateList(Vector(bumped, b), c, 2), Vector(c, bumped))
  }

  test("一覧は遅れて届いた古い内容を反映せず、削除したスレッドを除く") {
    val current = Vector(thread(1700000001L, 5, 50))
    assertEquals(Thread.updateList(current, thread(1700000001L, 4, 60), 10), current)
    assertEquals(Thread.updateList(current, thread(1700000001L, 5, 50, ThreadStatus.Deleted), 10), Vector.empty)
  }

  test("追記の拒否は、停止・削除、スレ立ての重複、返信先の不在の順に判定する") {
    val active = ThreadMeta(0, ThreadStatus.Active)
    assertEquals(active.writeRejection(1, creating = true), None)
    assertEquals(active.writeRejection(2, creating = false), None)
    assertEquals(active.writeRejection(2, creating = true), Some(ThreadWriteRejection.DuplicateKey))
    assertEquals(active.writeRejection(1, creating = false), Some(ThreadWriteRejection.Missing))
    for (status <- Seq(ThreadStatus.Stopped, ThreadStatus.Deleted))
      assertEquals(ThreadMeta(0, status).writeRejection(2, creating = true), Some(ThreadWriteRejection.Unavailable))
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
