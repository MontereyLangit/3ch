package io._3ch.ch3.service.federation

import io._3ch.ch3.model.entity.{Actor, ActorFollow, ActorType, FederatedObject, Post}
import io._3ch.ch3.model.federation.*
import io._3ch.ch3.model.federation.FederationTestKit.*
import io._3ch.ch3.model.posting.moderation.ModerationDecision
import io._3ch.ch3.model.posting.{ThreadPosting, ThreadPostingKind, ThreadSnapshot, ThreadWriteResult}
import io._3ch.ch3.common.model.posting.ThreadWriteRejection
import io._3ch.ch3.common.model.{BbsSettings, ThreadTitle}

import scala.collection.mutable
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** 受信したActivityの反映と、受け付けない条件を、メモリ上の依存で確かめる */
class FederationInboxServiceSuite extends munit.FunSuite {
  private val alice = remoteActor("alice", display = Some("Alice"))
  private val mallory = remoteActor("mallory", "evil.example")
  private val community = remoteActor("community", "lemmy.example")
  private val title = ThreadTitle.create("既存スレ").toOption.get
  private val head = FederatedObject("https://3ch.example/ap/objects/news/1797724800/1/", group.id, news, key, Some(1), None, T, None)

  private def post(resNo: Int) = Post(resNo, "名前", "", "日付", "", s"本文$resNo", Option.when(resNo == 1)(title), 0)

  private final class Fake(
      settings: String = "",
      following: Set[String] = Set.empty,
      blocked: Set[String] = Set.empty,
      recent: Int = 0,
      remote: Map[String, RemoteObject] = Map.empty,
      gone: Boolean = false,
      duplicates: Int = 0
  ) {
    val objects: mutable.Map[String, FederatedObject] = mutable.Map(head.id -> head)
    val postings: mutable.Buffer[ThreadPosting] = mutable.Buffer.empty
    val replaced: mutable.Buffer[Post] = mutable.Buffer.empty
    val sent: mutable.Buffer[(OutboundActivity, Vector[String])] = mutable.Buffer.empty
    val follows: mutable.Buffer[ActorFollow] = mutable.Buffer.empty
    val log: mutable.Buffer[String] = mutable.Buffer.empty
    private val actors = Vector(alice, mallory, community, group).map(actor => actor.id -> actor).toMap
    private def noted[A](text: String, value: A): Future[A] = { log += text; Future.successful(value) }

    val deps: FederationInboxService.Dependencies = FederationInboxService.Dependencies(
      imports = FederationImportService.Dependencies(
        actors = RemoteActorService.Dependencies(
          site,
          id => Future.successful(actors.get(id)),
          _ => Future.successful(None),
          (_, _) => Future.successful(false),
          () => T
        ),
        fetchObject = id => noted(s"fetch $id", remote.get(id)),
        findObject = id => Future.successful(objects.get(id)),
        claimObject = (stored, _) => { objects(stored.id) = stored; Future.successful(Some(stored)) },
        completeObject = (id, k, number) => { objects(id) = objects(id).copy(threadKey = k, resNo = Some(number)); Future.unit },
        releaseObject = id => { objects.remove(id); Future.unit },
        suspendObject = _ => Future.unit,
        countByActor = (_, _, _) => Future.successful(recent),
        listFollowerBoards = id => Future.successful(if (following.contains(id)) Vector(group) else Vector.empty),
        isBlocked = (_, id) => Future.successful(blocked.contains(id)),
        hasCap = _ => Future.successful(false),
        boardSettings = _ => Future.successful(BbsSettings.create(settings, news)),
        findThread = (_, _) => Future.successful(Some(ThreadSnapshot(title, Vector(post(1), post(2)), BbsSettings.create("", news), None))),
        writeThread = posting => {
          postings += posting
          Future.successful(
            if (postings.length <= duplicates) ThreadWriteResult.Refused(ThreadWriteRejection.DuplicateKey)
            else ThreadWriteResult.Written(posting.post.resNo)
          )
        },
        replacePost = (_, _, next) => { replaced += next; Future.successful(true) },
        checkModeration = input => Future.successful(ModerationDecision.Pass(input.form)),
        datDate = _ => "日付"
      ),
      insertFollow = follow => { follows += follow; Future.successful(true) },
      answerFollow = (id, by, status, _) => noted(s"answer $id $by ${status.code}", true),
      deleteFollow = (from, to) => noted(s"unfollow $from $to", true),
      deleteFollows = id => noted(s"unfollow $id", ()),
      insertBlock = (from, to, _) => noted(s"block $from $to", true),
      deleteBlock = (from, to) => noted(s"unblock $from $to", true),
      isGone = _ => Future.successful(gone),
      updateDeleted = (id, now) => { objects(id) = objects(id).copy(deletedAt = Some(now)); Future.successful(true) },
      findPost = (_, _, number) => Future.successful(Some(post(number))),
      listInboxes = _ => Future.successful(Vector("https://remote.example/inbox")),
      send = (activity, inboxes) => { sent += (activity -> inboxes); Future.unit },
      newId = () => "id"
    )

    def receive(signer: Actor, activity: InboundActivity): Future[FederationInboxService.Result] =
      FederationInboxService.receive(deps).run(FederationInboxService.Input(signer, activity, "{}"))

    def create(signer: Actor, value: RemoteObject): Future[FederationInboxService.Result] =
      receive(signer, InboundActivity.Create(signer.id, ObjectReference(value.id, Some(value))))
  }

  private val thread = note(alice, "https://remote.example/1", "<p>本文</p>", Some("題名"))
  private val reply = note(alice, "https://remote.example/2", "<p>返信</p>", inReplyTo = Some(head.id))

  test("フォローを承認し、ブロックしたActorには答えない") {
    val follow = InboundActivity.Follow(alice.id, "https://remote.example/f", group.id)
    val (fake, blocking) = (Fake(), Fake(blocked = Set(alice.id)))
    for {
      result <- fake.receive(alice, follow)
      _ <- blocking.receive(alice, follow)
    } yield {
      assertEquals(result, FederationInboxService.Result.Accepted)
      assertEquals(fake.follows.map(_.followerId).toList, List(alice.id))
      assertEquals(
        fake.sent.map(_._1).toList,
        List(
          OutboundActivity.Accept(site.activity("id"), group.id, "https://remote.example/f", alice.id)
        )
      )
      assert(blocking.follows.isEmpty && blocking.sent.isEmpty)
    }
  }

  test("署名したActorと操作したActorが違えば拒否する") {
    val fake = Fake()
    fake.receive(mallory, InboundActivity.Create(alice.id, ObjectReference(thread.id, Some(thread)))).map { result =>
      assertEquals(result, FederationInboxService.Result.Forbidden)
      assert(fake.postings.isEmpty)
    }
  }

  test("板宛ての投稿はスレッドになり、フォロワーに中継と共有を送る。再送は書き込まない") {
    val fake = Fake()
    for {
      _ <- fake.create(alice, thread)
      _ <- fake.create(alice, thread)
    } yield {
      assertEquals(fake.postings.length, 1)
      val posting = fake.postings.head
      assertEquals((posting.title.value, posting.post.name, posting.post.id), ("題名", "Alice", "ID:@alice@remote.example"))
      assertEquals(posting.createrId, Some("ID:@alice@remote.example"))
      assertEquals(posting.post.subject.map(_.value), Some("題名 [ID:@alice@remote.example ★]"))
      assertEquals((posting.log.actorId, posting.log.ip, posting.rateLimit), (Some(alice.id), None, None))
      assert(posting.kind.isInstanceOf[ThreadPostingKind.Create])
      assertEquals(
        fake.sent.map(_._1).toList,
        List(
          OutboundActivity.RelayReceived(site.activity("id"), group.id, "{}"),
          OutboundActivity.Share(site.activity("id"), group.id, thread.id)
        )
      )
    }
  }

  test("返信は返信先のスレッドの次のレスになり、返信先が分からなければ受け付けない") {
    val fake = Fake()
    for {
      _ <- fake.create(alice, reply)
      _ <- fake.create(alice, reply.copy(id = "https://remote.example/3", inReplyTo = Some("https://remote.example/unknown")))
    } yield {
      assertEquals(fake.postings.map(p => (p.threadKey, p.post.resNo)).toList, List((key, 3)))
      assertEquals(fake.objects.get(reply.id).flatMap(_.resNo), Some(3))
    }
  }

  test("他のサーバの投稿は埋め込みを信用せず、元のサーバの内容を使う") {
    val forged = thread.copy(content = "<p>偽物</p>")
    val fake = Fake(following = Set(mallory.id), remote = Map(thread.id -> thread))
    for {
      _ <- fake.receive(
        mallory,
        InboundActivity.Announce(mallory.id, Right(InboundActivity.Create(alice.id, ObjectReference(thread.id, Some(forged)))))
      )
      direct = Fake(remote = Map(thread.id -> thread))
      _ <- direct.create(mallory, forged)
    } yield {
      assertEquals(fake.postings.map(_.post.message).toList, List("本文"))
      assert(fake.sent.isEmpty)
      assert(direct.postings.isEmpty)
    }
  }

  test("フォローしていないActorの共有は取り込まない") {
    val fake = Fake(remote = Map(thread.id -> thread))
    fake.receive(mallory, InboundActivity.Announce(mallory.id, Left(thread.id))).map { _ =>
      assert(fake.postings.isEmpty && fake.log.isEmpty)
    }
  }

  test("外部のGroupから届いたスレッドは、そのGroupに属する") {
    val shared = thread.copy(recipients = Vector(RemoteObject.Public, community.id))
    val fake = Fake(following = Set(community.id), remote = Map(thread.id -> shared), duplicates = 1)
    fake.receive(community, InboundActivity.Announce(community.id, Left(thread.id))).map { _ =>
      val stored = fake.objects(thread.id)
      assertEquals((stored.community, stored.resNo), (Some(community.id), Some(1)))
      assertEquals(stored.threadKey.value, key.value + 1)
    }
  }

  test("非公開、設定で閉じた板、ブロック、件数の上限では書き込まない") {
    val closed = Fake(settings = "THREADIVERSE=off\n")
    val blocking = Fake(blocked = Set(alice.id))
    val busy = Fake(recent = 10)
    val hidden = Fake()
    for {
      _ <- closed.create(alice, thread)
      _ <- blocking.create(alice, thread)
      _ <- hidden.create(alice, thread.copy(recipients = Vector(group.id)))
      limited <- busy.create(alice, thread)
    } yield {
      assertEquals(limited, FederationInboxService.Result.Forbidden)
      Seq(closed, blocking, busy, hidden).foreach(fake => assert(fake.postings.isEmpty && !fake.objects.contains(thread.id)))
    }
  }

  test("編集と削除は投稿者だけに許し、削除はあぼーんにして中継する") {
    val fake = Fake()
    val edited = reply.copy(content = "<p>編集後</p>")
    for {
      _ <- fake.create(alice, reply)
      _ = fake.objects(reply.id) = fake.objects(reply.id).copy(resNo = Some(2))
      _ = fake.sent.clear()
      _ <- fake.receive(mallory, InboundActivity.Update(mallory.id, ObjectReference(reply.id, Some(edited))))
      _ <- fake.receive(mallory, InboundActivity.Delete(mallory.id, reply.id))
      _ = assert(fake.replaced.isEmpty)
      _ <- fake.receive(alice, InboundActivity.Update(alice.id, ObjectReference(reply.id, Some(edited))))
      _ <- fake.receive(alice, InboundActivity.Delete(alice.id, reply.id))
    } yield {
      assertEquals(fake.replaced.map(_.message).toList.take(1), List("編集後"))
      assert(fake.replaced.last.isAboned)
      assertEquals(fake.objects(reply.id).deletedAt, Some(T))
      assertEquals(fake.sent.length, 2)
    }
  }

  test("このサイトの投稿は外部から削除できない") {
    val fake = Fake(gone = true)
    fake.receive(alice, InboundActivity.Delete(alice.id, head.id)).map(_ => assert(fake.replaced.isEmpty))
  }

  test("フォローへの回答は回答したActorを添えて反映し、ブロックでは双方のフォローを解く") {
    val fake = Fake()
    for {
      _ <- fake.receive(alice, InboundActivity.Answer(alice.id, "f", accepted = true))
      _ <- fake.receive(alice, InboundActivity.Block(alice.id, group.id))
    } yield assertEquals(
      fake.log.toList,
      List(
        s"answer f ${alice.id} accepted",
        s"unfollow ${alice.id} ${group.id}",
        s"unfollow ${group.id} ${alice.id}",
        s"block ${alice.id} ${group.id}"
      )
    )
  }
}
