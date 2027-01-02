package io._3ch.ch3.service.posting

import io._3ch.ch3.di.ServiceDependencies
import io._3ch.ch3.`do`.DurableTestKit
import io._3ch.ch3.model.entity.{Post, PosterLog, ThreadStatus}
import io._3ch.ch3.model.posting.{ThreadPosting, ThreadPostingKind, ThreadSnapshot, ThreadWriteResult}
import io._3ch.ch3.model.posting.moderation.{
  BypassLevel, Copipe, PostRateCheck, PostRateIdentity, PostRateLevel, PostRateSettings, PostRateRejection, ThreadCreationLimit,
  ThreadCreationRejection, ThreadCreationSettings
}
import io._3ch.ch3.repository.impl.{PostRepository, RecentPostRepository, ThreadRepository}
import io._3ch.ch3.common.model.{BoardId, BbsSettings, ThreadTitle}
import io._3ch.ch3.common.model.posting.ThreadWriteRejection
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** 同時の書き込みと、途中の保存の失敗を、DO と D1 をつないで確かめる */
class ThreadWriteServiceSuite extends FunSuite {
  private val Now = 1700000000000L
  private val board = DurableTestKit.boardId("sample")
  private val key = "1700000000"

  private def title(text: String): ThreadTitle = ThreadTitle.create(text).toOption.get

  private def post(ip: String, message: String, subject: Option[ThreadTitle], at: Long): (Post, PosterLog) = (
    Post(0, "名無し", "", s"日付$at", "", message, subject, at),
    PosterLog(0, None, None, None, Some(ip), None, None, None, None, None, None, None, Some("UA"), at, at + 1000000000L)
  )

  private def creation(key: String, subject: String, ip: String = "192.0.2.1", at: Long = Now, limited: Boolean = false): ThreadPosting = {
    val (first, log) = post(ip, "本文", Some(title(subject)), at)
    val limit = ThreadCreationLimit(
      ThreadCreationSettings.parse(Map.empty).toOption.get,
      BypassLevel.Default,
      0
    )
    val kind = ThreadPostingKind.Create(BbsSettings.parse("", "\n"), Option.when(limited)(limit))
    ThreadPosting(board, DurableTestKit.threadKey(key), title(subject), None, sage = false, kind, first, log, "UA", None)
  }

  /** 今のスレを読んだ直後の返信。settings を渡すと、その設定で連投を規制する */
  private def reply(env: DurableTestKit.Env, message: String, ip: String = "192.0.2.1", settings: Option[String] = None)
      : Future[ThreadPosting] =
    PostRepository.listPosts(env.worker)(board, DurableTestKit.threadKey(key)).map { posts =>
      val (next, log) = post(ip, message, None, Now + 1000)
      val check = settings.map { values =>
        val parsed = BbsSettings.parse(values, "\n")
        val rate = PostRateSettings.from(parsed, parsed)
        PostRateCheck(PostRateLevel.Enforce(None), BypassLevel.Default, PostRateIdentity(ip), rate.board, rate.thread)
      }
      ThreadPosting(
        board,
        DurableTestKit.threadKey(key),
        title("題名"),
        None,
        sage = false,
        ThreadPostingKind.Reply(ThreadSnapshot(title("題名"), posts, BbsSettings.parse("", "\n"), None)),
        next,
        log,
        "UA",
        check
      )
    }

  private def write(env: DurableTestKit.Env, posting: ThreadPosting): Future[ThreadWriteResult] =
    ThreadWriteService.write(ServiceDependencies.threadWrite(env.worker, _ => ())).run(posting)

  private def written(result: ThreadWriteResult): Option[Int] = result match {
    case ThreadWriteResult.Written(number, _) => Some(number)
    case _                                    => None
  }

  private def lines(count: Int): String = (1 to count).map(n => s"名無し<><>日付<> 本文$n <>${if (n == 1) "題名" else ""}\n").mkString

  test("998レスのスレへの同時の返信は1件だけ成功し、999レスを超えない") {
    val env = DurableTestKit.newEnv()
    for {
      _ <- env.putThread("sample", key, "題名", lines(998))
      postings <- Future.traverse((1 to 5).toVector)(n => reply(env, s"同時$n", s"192.0.2.$n"))
      results <- Future.traverse(postings)(write(env, _))
      dat <- env.dat("sample", key)
    } yield {
      assertEquals(results.flatMap(written), Vector(999))
      assertEquals(results.count(_ == ThreadWriteResult.Full), 4)
      assertEquals(dat.linesIterator.size, 999)
    }
  }

  test("書き込んだら、板の最終投稿時刻を投稿時刻で更新する") {
    val env = DurableTestKit.newEnv()
    val deps = ServiceDependencies.threadWrite(env.worker, _ => ())
    var advanced = Vector.empty[(BoardId, Long)]
    for {
      _ <- env.putThread("sample", key, "題名", lines(1))
      posting <- reply(env, "本文", "192.0.2.1")
      result <- ThreadWriteService.write(deps.copy(advanceBoard = (board, at) => {
        advanced = advanced :+ (board, at)
        deps.advanceBoard(board, at)
      })).run(posting)
    } yield {
      assertEquals(written(result), Some(2))
      assertEquals(advanced, Vector((posting.boardId, posting.post.createdAt)))
    }
  }

  test("規制に当たらない同時の返信は、すべて別のレス番号で書き込む") {
    val env = DurableTestKit.newEnv()
    for {
      _ <- env.putThread("sample", key, "題名", lines(1))
      postings <- Future.traverse((1 to 10).toVector)(n => reply(env, s"同時$n", s"192.0.2.$n"))
      results <- Future.traverse(postings)(write(env, _))
      subject <- env.subject("sample")
    } yield {
      assertEquals(results.flatMap(written).sorted, (2 to 11).toVector)
      assertEquals(subject, s"$key.dat<>題名 (11)\n")
    }
  }

  for (
    (label, settings) <- Seq(
      "板単位の連投" -> "BBS_SAMBA24=60\n",
      "スレ内の連投" -> "BBS_SAMBA24=0\nBBS_THREAD_RENTOU=1\n"
    )
  )
    test(s"同じIPからの同時の返信は、$label の規制で1件だけ通る") {
      val env = DurableTestKit.newEnv()
      for {
        _ <- env.putThread("sample", key, "題名", lines(1))
        postings <- Future.traverse((1 to 3).toVector)(n => reply(env, s"同時$n", settings = Some(settings)))
        results <- Future.traverse(postings)(write(env, _))
        dat <- env.dat("sample", key)
      } yield {
        assertEquals(results.flatMap(written), Vector(2))
        assertEquals(results.count { case ThreadWriteResult.RateLimited(_) => true; case _ => false }, 2)
        assertEquals(dat.linesIterator.size, 2)
      }
    }

  test("同じIPから異なるキーへの同時のスレ立ては1件だけ通る") {
    val env = DurableTestKit.newEnv()
    val postings = (0 to 2).toVector.map(n => creation(s"170000000$n", s"題名$n", limited = true))
    for {
      results <- Future.traverse(postings)(write(env, _))
      subject <- env.subject("sample")
    } yield {
      assertEquals(results.flatMap(written), Vector(1))
      assertEquals(results.count { case ThreadWriteResult.CreationLimited(_) => true; case _ => false }, 2)
      assertEquals(subject.linesIterator.size, 1)
    }
  }

  test("停止中のスレには★の出る投稿だけを書き込み、読んだ後に停止・再開しても書き直す") {
    val env = DurableTestKit.newEnv()
    def status(value: ThreadStatus): Future[Unit] = for {
      _ <- ThreadRepository.updateStatus(env.worker)(board, DurableTestKit.threadKey(key), value)
      _ <- PostRepository.updateStatus(env.worker)(board, DurableTestKit.threadKey(key), value)
    } yield ()
    for {
      _ <- env.putThread("sample", key, "題名", lines(1))
      plain <- reply(env, "一般")
      starred <- reply(env, "★").map(_.copy(starred = true))
      _ <- status(ThreadStatus.Stopped)
      refused <- write(env, plain)
      first <- write(env, starred)
      listed <- env.subject("sample")
      stopped = starred.kind match {
        case ThreadPostingKind.Reply(thread) => starred.copy(kind = ThreadPostingKind.Reply(thread.copy(stopped = true)))
        case other                           => fail(other.toString)
      }
      _ <- status(ThreadStatus.Active)
      second <- write(env, stopped)
    } yield {
      assertEquals(refused, ThreadWriteResult.Refused(ThreadWriteRejection.Unavailable))
      assertEquals((written(first), written(second)), (Some(2), Some(3)))
      assertEquals(listed, "")
    }
  }

  test("同時の同名のスレ立ては1件だけ通り、立った後も期間内は拒否する") {
    val env = DurableTestKit.newEnv()
    def named(n: Int): ThreadPosting = creation(s"170000000$n", "同じ題名", ip = s"192.0.2.$n", at = Now + n * 1000, limited = true)
    for {
      results <- Future.traverse(Vector(0, 1))(n => write(env, named(n)))
      later <- write(env, named(2))
    } yield {
      assertEquals(results.flatMap(written), Vector(1))
      assertEquals(later, ThreadWriteResult.CreationLimited(ThreadCreationRejection.Title))
    }
  }

  test("スレ立ての回線グループは、直近書き込みの記録が消えた後も板の履歴で照合する") {
    val env = DurableTestKit.newEnv()
    def from(n: Int, region: String): ThreadPosting = {
      val posting = creation(s"170000000$n", s"題名$n", ip = s"192.0.2.$n", at = Now + n * 1000, limited = true)
      posting.copy(log = posting.log.copy(asn = Some(2516L + n), country = Some("JP"), region = Some(region)))
    }
    for {
      first <- write(env, from(0, "Tokyo"))
      _ <- RecentPostRepository.deleteExpired(env.worker)(Long.MaxValue / 2)
      same <- write(env, from(1, "Tokyo"))
      other <- write(env, from(2, "Osaka"))
    } yield {
      assertEquals((written(first), written(other)), (Some(1), Some(1)))
      assertEquals(same, ThreadWriteResult.CreationLimited(ThreadCreationRejection.Network))
    }
  }

  test("通常の連投規制に掛かると別リストに残り、同じ回線の別人もLv10を除いて補助規制で拒否する") {
    val env = DurableTestKit.newEnv()
    val settings = "BBS_SAMBA24=60\ntimecount=10\ntimeclose=2\n"
    def sent(message: String, ip: String, lv: Int = 0): Future[ThreadWriteResult] =
      reply(env, message, ip, Some(settings)).flatMap { posting =>
        write(
          env,
          posting.copy(
            log = posting.log.copy(asn = Some(2516), country = Some("JP"), region = Some("Tokyo")),
            rateLimit = posting.rateLimit.map(_.copy(lv = lv))
          )
        )
      }
    for {
      _ <- env.putThread("sample", key, "題名", lines(1))
      first <- sent("一", "192.0.2.1")
      waiting <- sent("二", "192.0.2.1")
      again <- sent("三", "192.0.2.1")
      stranger <- sent("四", "192.0.2.2")
      trusted <- sent("五", "192.0.2.3", lv = 10)
      records <- RecentPostRepository.listRateRecords(env.worker)(board, 0)
    } yield {
      assertEquals(written(first), Some(2))
      assertEquals(waiting, ThreadWriteResult.RateLimited(PostRateRejection.Samba24(60)))
      // 1件の書き込みと別リストの1件で補助規制に掛かり、補助規制は別リストに足さない
      assertEquals(again, ThreadWriteResult.RateLimited(PostRateRejection.Violation(1, 1, 2, 10, 36000)))
      assertEquals(written(stranger), Some(3))
      assertEquals(written(trusted), Some(4))
      assertEquals(records.map(record => (record.asn, record.region)), Vector((Some(2516L), Some("Tokyo"))))
    }
  }

  test("ほかの板の別人が書いた本文と同じ本文は、Lv10を除いて1時間は拒否する") {
    val env = DurableTestKit.newEnv()
    def sent(message: String, ip: String, lv: Int = 0, settings: String = ""): Future[ThreadWriteResult] =
      reply(env, message, ip, Some(settings)).flatMap { posting =>
        val parsed = BbsSettings.parse(settings, "\n")
        val copipe = PostRateSettings.from(parsed, parsed).copipeLevel.map(Copipe.key(_, message))
        write(env, posting.copy(rateLimit = posting.rateLimit.map(_.copy(lv = lv, copipe = copipe))))
      }
    for {
      _ <- env.putThread("sample", key, "題名", lines(1))
      first <- sent("同じ本文 https://a.example/", "192.0.2.1")
      copied <- sent("同じ本文https://b.example/x", "192.0.2.2")
      changed <- sent("違う本文", "192.0.2.3")
      _ <- sent("また違う本文", "192.0.2.6")
      trusted <- sent("同じ本文 https://a.example/", "192.0.2.4", lv = 10)
      disabled <- sent("同じ本文 https://a.example/ ", "192.0.2.5", settings = "BBS_COPIPE=\n")
    } yield {
      assertEquals((written(first), written(changed), written(trusted), written(disabled)), (Some(2), Some(3), Some(5), Some(6)))
      assertEquals(
        copied match { case ThreadWriteResult.RateLimited(rejection) => rejection.code; case other => other.toString },
        "post-rate:smb48:copipe"
      )
    }
  }

  test("補助規制はLv2以下でもASと県の組だけで照合し、ASだけ・県だけ・端末だけの一致では拒否しない") {
    val env = DurableTestKit.newEnv()
    def sent(ip: String, asn: Long, region: String, device: Option[String] = Some("dev")): Future[ThreadWriteResult] =
      reply(env, ip, ip, Some("BBS_SAMBA24=0\ntimecount=10\ntimeclose=1\n")).flatMap { posting =>
        write(
          env,
          posting.copy(log = posting.log.copy(asn = Some(asn), country = Some("JP"), region = Some(region), devicesId = device))
        )
      }
    for {
      _ <- env.putThread("sample", key, "題名", lines(1))
      first <- sent("192.0.2.1", 2516, "Tokyo")
      refused <- sent("192.0.2.1", 2516, "Tokyo")
      both <- sent("192.0.2.2", 2516, "Tokyo", None)
      asnOnly <- sent("192.0.2.3", 2516, "Osaka", None)
      regionOnly <- sent("192.0.2.4", 9605, "Tokyo", None)
      deviceOnly <- sent("192.0.2.5", 9605, "Osaka")
    } yield {
      assertEquals(written(first), Some(2))
      assertEquals(refused, ThreadWriteResult.RateLimited(PostRateRejection.Caution(1)))
      assertEquals(both, ThreadWriteResult.RateLimited(PostRateRejection.Violation(0, 1, 1, 10, 36000)))
      assertEquals(Seq(asnOnly, regionOnly, deviceOnly).map(written), Seq(Some(3), Some(4), Some(5)))
    }
  }

  test("拒否された投稿と失敗した投稿は投稿枠を残さない") {
    val env = DurableTestKit.newEnv()
    for {
      _ <- env.putThread("sample", key, "題名", lines(1))
      _ = env.failThread("append", "append failed")
      first <- reply(env, "一", settings = Some("BBS_SAMBA24=60\n"))
      failed <- write(env, first).map(_ => false).recover { case _ => true }
      _ = env.restore()
      second <- write(env, first)
    } yield {
      assert(failed)
      assertEquals(written(second), Some(2))
    }
  }

  test("返信の保存後に一覧へ反映できなくても成功にし、次の書き込みで反映する") {
    val env = DurableTestKit.newEnv()
    for {
      _ <- env.putThread("sample", key, "題名", lines(1))
      _ = env.failSql("UPDATE threads SET resnum", "D1 write failed")
      first <- reply(env, "一").flatMap(write(env, _))
      _ = env.restore()
      second <- reply(env, "二").flatMap(write(env, _))
      subject <- env.subject("sample")
    } yield {
      assertEquals((written(first), written(second)), (Some(2), Some(3)))
      assertEquals(subject, s"$key.dat<>題名 (3)\n")
    }
  }

  test("DO保存直後の一覧への登録の失敗は、その場で繰り返して登録する") {
    val env = DurableTestKit.newEnv()
    var failures = 0
    env.beforeSql("INSERT INTO threads") { () =>
      failures += 1
      if (failures == 1) throw js.JavaScriptException(new js.Error("D1 write failed"))
    }
    for {
      result <- write(env, creation(key, "題名"))
      dat <- env.dat("sample", key)
      subject <- env.subject("sample")
    } yield {
      assertEquals(written(result), Some(1))
      assertEquals(failures, 2)
      assertEquals(dat.linesIterator.size, 1)
      assertEquals(subject, s"$key.dat<>題名 (1)\n")
    }
  }

  test("一覧への登録が失敗し続けたスレ立ては、同じ書き込みの再試行だけが登録から再開する") {
    val env = DurableTestKit.newEnv()
    env.failSql("INSERT INTO threads", "D1 write failed")
    for {
      failed <- write(env, creation(key, "題名")).map(_ => false).recover { case _ => true }
      hidden <- env.subject("sample")
      _ = env.restore()
      other <- write(env, creation(key, "題名", ip = "192.0.2.9"))
      retitled <- write(env, creation(key, "別の題名"))
      resumed <- write(env, creation(key, "題名", at = Now + 500))
      again <- write(env, creation(key, "題名", at = Now + 600))
      dat <- env.dat("sample", key)
      subject <- env.subject("sample")
    } yield {
      val duplicated = ThreadWriteResult.Refused(ThreadWriteRejection.DuplicateKey)
      assert(failed)
      assertEquals(hidden, "")
      assertEquals((other, retitled, again), (duplicated, duplicated, duplicated))
      assertEquals(written(resumed), Some(1))
      assertEquals(dat.linesIterator.size, 1)
      assertEquals(subject, s"$key.dat<>題名 (1)\n")
    }
  }
}
