package io._3ch.ch3.model.posting

import io._3ch.ch3.model.entity.{Post, PosterLog}
import io._3ch.ch3.common.model.{BbsSettings, ThreadTitle}

class ReplyThreadSuite extends munit.FunSuite {
  private val title = ThreadTitle.create("題名").toOption.get
  private def post(resNo: Int, name: String = "名前 </b>(JP.a)<b> </b>(主)<b>"): Post = Post(resNo, name, "", "d", "", "本文", None, 0)
  private def thread(posts: Post*): ThreadSnapshot = ThreadSnapshot(title, posts.toVector, BbsSettings.parse("", "\n"), None)
  private val log = PosterLog(1, Some("aid"), None, None, Some("2001:db8::1"), None, None, None, None, None, None, None, None, 0, 1)

  test("スレが無いかレスが無ければ旧ログのパスを添えて拒否する") {
    val missing = Left(PostingError.ThreadMissing("sample/thread/1699/1699990000.cgi"))
    assertEquals(ReplyThread.open(None, "sample", "1699990000"), missing)
    assertEquals(ReplyThread.open(Some(thread()), "sample", "1699990000"), missing)
  }

  test("次のレス番号は 999 まで受け付ける") {
    assertEquals(ReplyThread.open(Some(thread(post(998))), "b", "1").map(_.nextNumber), Right(999))
    assertEquals(ReplyThread.open(Some(thread(post(999))), "b", "1"), Left(PostingError.ThreadFull))
  }

  test("スレ主は >>1 の識別子と投稿者情報から作り、情報の期限が切れていれば識別子だけにする") {
    assertEquals(thread(post(1), post(2)).owner, Some(ThreadOwner("", "JP.a", "")))
    assertEquals(thread(post(1)).copy(creatorLog = Some(log)).owner, Some(ThreadOwner(KeyIp.of("2001:db8::1"), "JP.a", "aid")))
  }

  test("キャップが立てたスレにはスレ主がいない") {
    assertEquals(thread(post(1, "管理人 ★ </b>(★)<b>")).copy(creatorLog = Some(log)).owner, None)
  }
}
