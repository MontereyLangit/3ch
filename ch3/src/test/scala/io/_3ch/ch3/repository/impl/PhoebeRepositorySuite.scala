package io._3ch.ch3.repository.impl

import io._3ch.ch3.model.entity.*
import io._3ch.ch3.`do`.SqliteTestKit
import io._3ch.ch3.common.model.BoardId
import io._3ch.ch3.external.cloudflare.WorkerEnv
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * PHOEBE・ACTIVITYPUB・LOGGING D1 のリポジトリのテスト
  *
  * migrations/ を適用した SQLite で確かめる
  */
class PhoebeRepositorySuite extends FunSuite {
  private val T = 1797724800000L
  private val news = BoardId.create("news").toOption.get
  private val live = BoardId.create("live").toOption.get

  test("端末は同じフィンガープリントなら登録済みの端末IDを返し、アカウントへの紐づけは最初の1台だけ") {
    val env = SqliteTestKit.databaseEnv("phoebe")
    val devices = DeviceRepository
    val accounts = AccountRepository
    val device = Device("d1", "fp", Some("Win32"), None, Some(8), None, None, T)
    for {
      first <- devices.register(env)(device)
      again <- devices.register(env)(device.copy(id = "d2"))
      _ <- devices.register(env)(device.copy(id = "d3", fingerprint = "fp3"))
      _ <- accounts.create(env)("a", None, T)
      bound <- accounts.bindDevice(env)("a", "d1", T + 1)
      rebound <- accounts.bindDevice(env)("a", "d3", T + 2)
      found <- accounts.listByDevice(env)("d1")
    } yield {
      assertEquals((first, again), (Some("d1"), Some("d1")))
      assertEquals((bound, rebound), (true, false))
      assertEquals(found.map(_.id), Vector("a"))
    }
  }

  test("アカウントは未認証からClient-ID、メール登録へ移行し、Client-IDへは戻れない") {
    val env = SqliteTestKit.databaseEnv("phoebe")
    val accounts = AccountRepository
    for {
      _ <- accounts.create(env)("a", None, T)
      initial <- accounts.findAuthState(env)("a")
      client <- accounts.authenticateClient(env)("a", "UA", T + 1)
      clientState <- accounts.findAuthState(env)("a")
      upgraded <- accounts.register(env)("a", "Alice", "a@example.com", T + 2)
      downgraded <- accounts.authenticateClient(env)("a", "UA", T + 3)
      account <- accounts.find(env)("a")
      state <- accounts.findAuthState(env)("a")
      _ <- accounts.create(env)("b", None, T)
      usedName <- accounts.register(env)("b", "ALICE", "b@example.com", T + 3)
      usedEmail <- accounts.register(env)("b", "bob", "a@example.com", T + 3)
      taken <- accounts.existsUsername(env)("alice")
      byEmail <- accounts.findByVerifiedEmail(env)("a@example.com")
      searched <- accounts.searchByUsername(env)("ali", 10)
    } yield {
      assert(initial.exists(_.isUnauthenticated))
      assertEquals((client, clientState.map(_.hasClientId)), (true, Some(true)))
      assertEquals((upgraded, downgraded), (true, false))
      assertEquals(
        account,
        Some(Account(
          "a",
          Some("Alice"),
          None,
          None,
          Some("a@example.com"),
          Some(T + 2),
          None,
          0,
          5,
          5,
          2,
          AccountStatus.Active,
          None,
          T,
          T + 2
        ))
      )
      assertEquals(state.map(s => (s.hasEmail, s.hasClientId, s.isRegistered)), Some((true, false, true)))
      assertEquals((usedName, usedEmail), (false, false))
      assert(taken)
      assertEquals(byEmail.map(_.id), Some("a"))
      assertEquals(searched.map(_.id), Vector("a"))
    }
  }

  test("Lvは変更前の値が一致するときだけ変え、停止したアカウントは移行しない") {
    val env = SqliteTestKit.databaseEnv("phoebe")
    val accounts = AccountRepository
    for {
      _ <- accounts.create(env)("a", None, T)
      raised <- accounts.updateLv(env)("a", 0, 1, T)
      stale <- accounts.updateLv(env)("a", 0, 2, T)
      limits <- accounts.updateLimits(env)("a", 1, 2, 3, T)
      suspended <- accounts.updateStatus(env)("a", AccountStatus.Suspended, T)
      unchanged <- accounts.updateStatus(env)("a", AccountStatus.Suspended, T)
      upgraded <- accounts.register(env)("a", "alice", "a@example.com", T)
      email <- accounts.updateEmail(env)("a", "b@example.com", T)
      account <- accounts.find(env)("a")
    } yield {
      assertEquals((raised, stale, limits, suspended, unchanged, upgraded, email), (true, false, true, true, false, false, false))
      assertEquals(account.map(a => (a.lv, a.sessionLimit, a.clientTokenLimit, a.clientTokenPerUaLimit)), Some((1, 1, 2, 3)))
    }
  }

  test("確認コードは期限・試した回数・使用済みかどうかを確かめて一度だけ使え、送信回数を制限する") {
    val env = SqliteTestKit.databaseEnv("phoebe")
    val verifications = EmailVerificationRepository
    val verification = EmailVerification("v", "a", "a@example.com", EmailVerificationPurpose.Register, 0, T, T + 100, None)
    val limits = Vector(50L -> 1, 1000L -> 2)
    def confirm(id: String, hash: String, now: Long) = verifications.confirm(env)(id, hash, now, 2)
    for {
      _ <- AccountRepository.create(env)("a", None, T)
      _ <- AccountRepository.create(env)("b", None, T)
      saved <- verifications.insert(env)(verification, "h1", limits)
      soon <- verifications.insert(env)(verification.copy(id = "v2", createdAt = T + 1), "h2", limits)
      sameAddress <- verifications.insert(env)(verification.copy(id = "v3", accountsId = "b", createdAt = T + 1), "h3", limits)
      later <- verifications.insert(env)(verification.copy(id = "v4", createdAt = T + 60), "h4", limits)
      third <- verifications.insert(env)(verification.copy(id = "v5", createdAt = T + 90, expiresAt = T + 200), "h5", limits)
      late <- confirm("v", "h1", T + 100)
      wrong <- confirm("v", "x", T + 1)
      right <- confirm("v", "h1", T + 1)
      twice <- confirm("v", "h1", T + 1)
      _ <- confirm("v4", "x", T + 61)
      _ <- confirm("v4", "x", T + 61)
      exhausted <- confirm("v4", "h4", T + 61)
      removed <- verifications.deleteExpired(env)(T + 100, 10)
    } yield {
      assertEquals((saved, soon, sameAddress, later, third), (true, false, false, true, false))
      assertEquals(late, None)
      assertEquals(wrong, Some(verification.copy(attempts = 1)))
      assertEquals(right, Some(verification.copy(attempts = 2, consumedAt = Some(T + 1))))
      assertEquals((twice, exhausted), (None, None))
      assertEquals(removed, 2)
    }
  }

  test("OAuthの認証情報は最後の認証手段なら解除できず、信頼度は有効なプロバイダの最大値になる") {
    val env = SqliteTestKit.databaseEnv("phoebe")
    val accounts = AccountRepository
    val oauth = OAuthRepository
    val google = OAuthProvider("google", "Google", "https://accounts.example", 10, isEnabled = true, T, T)
    val identity = OAuthIdentity("i1", "a", "google", "sub", None, T)
    for {
      _ <- accounts.create(env)("a", None, T)
      _ <- oauth.insertProvider(env)(google)
      _ <- oauth.insertProvider(env)(google.copy(id = "off", issuer = "https://off.example", trustLevel = 9, isEnabled = false))
      provider <- oauth.findProvider(env)(google.issuer)
      linked <- oauth.linkIdentity(env)(identity, create = false)
      duplicate <- oauth.linkIdentity(env)(identity.copy(id = "i9", accountsId = "z"), create = true)
      orphan <- accounts.find(env)("z")
      account <- oauth.findAccount(env)("google", "sub")
      last <- oauth.deleteIdentity(env)("i1", "a", Vector(google.issuer, "https://off.example"))
      _ <- oauth.linkIdentity(env)(identity.copy(id = "i2", oauthProvidersId = "off", createdAt = T + 1), create = false)
      disabled <- oauth.deleteIdentity(env)("i1", "a", Vector(google.issuer, "https://off.example"))
      state <- accounts.findAuthState(env)("a")
      _ <- oauth.insertProvider(env)(google.copy(id = "on", issuer = "https://on.example", trustLevel = 1))
      _ <- oauth.linkIdentity(env)(identity.copy(id = "i3", oauthProvidersId = "on", createdAt = T + 2), create = false)
      unset <- oauth.deleteIdentity(env)("i1", "a", Vector(google.issuer))
      others <- oauth.deleteIdentity(env)("i1", "b", Vector(google.issuer, "https://off.example"))
      deleted <- oauth.deleteIdentity(env)("i1", "a", Vector(google.issuer, "https://on.example"))
      rest <- oauth.listIdentities(env)("a")
    } yield {
      assertEquals(provider, Some(google))
      assertEquals((linked, duplicate, orphan), (true, false, None))
      assertEquals(account.map(_.id), Some("a"))
      assertEquals(state.map(s => (s.oauthCount, s.oauthTrust)), Some((2, Some(10))))
      assertEquals((disabled, unset), (false, false), "使えない連携は残る認証手段に数えない")
      assertEquals((last, others, deleted), (false, false, true))
      assertEquals(rest.map(_.id), Vector("i2", "i3"))
    }
  }

  test("権限は対象の板だけで行使でき、同じ範囲の付与は重複できない") {
    val env = SqliteTestKit.databaseEnv("phoebe")
    val roles = RoleRepository
    val scoped = AccountRole("r1", "a", Role.Deleter, Vector(live, news), T)
    for {
      _ <- AccountRepository.create(env)("a", None, T)
      _ <- roles.grant(env)(scoped)
      duplicated <- roles.grant(env)(scoped.copy(id = "r2", targetBoards = Vector(news, live))).failed
      _ <- roles.grant(env)(AccountRole("r3", "a", Role.Inspector, Vector.empty, T))
      allowed <- Future.sequence(Seq(
        roles.isAllowed(env)("a", Role.Deleter, news),
        roles.isAllowed(env)("a", Role.Deleter, BoardId.create("new").toOption.get),
        roles.isAllowed(env)("a", Role.Regulater, news),
        roles.isAllowed(env)("a", Role.Inspector, news)
      ))
      owned <- roles.listByAccount(env)("a")
      revoked <- roles.revoke(env)("r1")
      holders <- roles.listByRole(env)(Role.Deleter)
    } yield {
      assert(duplicated.toString.contains("UNIQUE"))
      assertEquals(allowed, Seq(true, false, false, true))
      assertEquals(owned.toSet, Set(scoped, AccountRole("r3", "a", Role.Inspector, Vector.empty, T)))
      assertEquals((revoked, holders), (true, Vector.empty))
    }
  }

  private def actor(id: String, kind: ActorType, account: Option[String], board: Option[BoardId], username: String): Actor = Actor(
    id,
    kind,
    account,
    board,
    Some(username),
    None,
    s"$id/inbox",
    None,
    None,
    None,
    None,
    None,
    None,
    T,
    T
  )

  test("ActorはWebFinger・板・アカウントから取得でき、外部Actorの保存でローカルActorは変わらない") {
    val env = SqliteTestKit.databaseEnv("activitypub")
    val actors = ActorRepository
    val alice = actor("https://3ch.example/a", ActorType.Public, Some("a"), None, "Alice")
    val group = actor("https://3ch.example/news", ActorType.BoardGroup, None, Some(news), "bbs_news")
    val remote = actor("https://remote.example/a", ActorType.External, None, None, "Alice").copy(fetchedAt = Some(T))
    for {
      _ <- actors.insert(env)(alice)
      _ <- actors.insert(env)(group)
      saved <- actors.upsertExternal(env)(remote)
      refreshed <- actors.upsertExternal(env)(remote.copy(name = Some("改名"), updatedAt = T + 1, createdAt = T + 1))
      hijacked <- actors.upsertExternal(env)(remote.copy(id = alice.id))
      local <- actors.findLocal(env)("ALICE")
      byBoard <- actors.findByBoard(env)(news, ActorType.BoardGroup)
      byAccount <- actors.findByAccount(env)("a")
      external <- actors.find(env)(remote.id)
      granted <- actors.grantCap(env)(remote.id, T)
      localCap <- actors.grantCap(env)(alice.id, T)
      starred <- actors.hasCap(env)(remote.id)
      caps <- actors.listCaps(env)("", 10)
      revoked <- actors.revokeCap(env)(remote.id)
      after <- actors.hasCap(env)(remote.id)
    } yield {
      assertEquals((saved, refreshed, hijacked), (true, true, false))
      assertEquals((local, byBoard, byAccount), (Some(alice), Some(group), Some(alice)))
      assertEquals(external, Some(remote.copy(name = Some("改名"), updatedAt = T + 1)))
      assertEquals((granted, localCap, starred, revoked, after), (true, false, true, true, false))
      assertEquals(caps, Vector(ExternalActorCap(remote.id, Some("改名"), T)))
    }
  }

  test("署名鍵は失効していない最新のものを使い、秘密鍵のバイト列を保つ") {
    val env = SqliteTestKit.databaseEnv("activitypub")
    val keys = ActorKeyRepository
    val owner = actor("https://3ch.example/a", ActorType.Public, Some("a"), None, "alice")
    val first = ActorKey("k1", owner.id, "pem", Some(Vector[Byte](0, 127, -128, -1)), T, None)
    for {
      _ <- ActorRepository.insert(env)(owner)
      _ <- keys.insert(env)(first)
      _ <- keys.insert(env)(first.copy(id = "k2", createdAt = T + 1))
      active <- keys.findActive(env)(owner.id)
      revoked <- keys.revoke(env)("k2", T + 2)
      next <- keys.findActive(env)(owner.id)
      found <- keys.find(env)("k2")
    } yield {
      assertEquals((active.map(_.id), revoked, next), (Some("k2"), true, Some(first)))
      assertEquals(found.flatMap(_.revokedAt), Some(T + 2))
    }
  }

  test("フォローは承認後に配送先になり、sharedInboxは重複しない") {
    val env = SqliteTestKit.databaseEnv("activitypub")
    val actors = ActorRepository
    val relations = ActorRelationRepository
    val group = actor("https://3ch.example/news", ActorType.BoardGroup, None, Some(news), "bbs_news")
    val followers = Vector("x", "y").map(name =>
      actor(s"https://remote.example/$name", ActorType.External, None, None, name).copy(sharedInbox = Some("https://remote.example/inbox"))
    )
    def follow(follower: Actor): ActorFollow = ActorFollow(follower.id, group.id, Some(follower.id + "#f"), FollowStatus.Pending, T, T)
    for {
      _ <- actors.insert(env)(group)
      _ <- Future.sequence(followers.map(actors.upsertExternal(env)))
      inserted <- Future.sequence(followers.map(f => relations.insertFollow(env)(follow(f))))
      again <- relations.insertFollow(env)(follow(followers(0)))
      pending <- relations.listInboxes(env)(group.id)
      _ <- Future.sequence(followers.map(f => relations.answerFollow(env)(f.id + "#f", group.id, FollowStatus.Accepted, T + 1)))
      foreign <- relations.answerFollow(env)(followers(0).id + "#f", followers(1).id, FollowStatus.Rejected, T + 2)
      answered <- relations.answerFollow(env)(followers(0).id + "#f", group.id, FollowStatus.Rejected, T + 2)
      inboxes <- relations.listInboxes(env)(group.id)
      readers <- relations.listReaderInboxes(env)(group.id)
      following <- relations.listFollowing(env)(followers(0).id)
      unfollowed <- relations.deleteFollow(env)(followers(0).id, group.id)
      blocked <- relations.insertBlock(env)(group.id, followers(0).id, T)
      isBlocked <- relations.isBlocked(env)(group.id, followers(0).id)
      reverse <- relations.isBlocked(env)(followers(0).id, group.id)
    } yield {
      assertEquals((inserted, again), (Vector(true, true), false))
      assertEquals((pending, inboxes), (Vector.empty, Vector("https://remote.example/inbox")))
      assertEquals(readers, Vector(followers.map(_.inbox).min))
      assert(!foreign && !answered)
      assertEquals(following, Vector(follow(followers(0)).copy(status = FollowStatus.Accepted, updatedAt = T + 1)))
      assertEquals((unfollowed, blocked, isBlocked, reverse), (true, true, true, false))
    }
  }

  test("接続元ごとの記録は、IPv4はそのまま、IPv6は/64で数え、インデックスで引く") {
    val database = SqliteTestKit.open(SqliteTestKit.migrations("logging"))
    val d1 = SqliteTestKit.d1(database)
    val statements = scala.collection.mutable.ListBuffer.empty[String]
    val env = js.Dynamic.literal(LOGGING_DB = js.Dynamic.literal(prepare = { (sql: String) =>
      statements += sql
      d1.prepare(sql)
    }: js.Function1[String, js.Any])).asInstanceOf[WorkerEnv]
    val logs = AuditLogRepository
    val ips =
      Vector("192.0.2.1", "192.0.2.10", "2001:db8:0:1:0:0:0:1", "2001:db8:0:1:a:b:c:d", "2001:db8:0:10:0:0:0:1", "2001:db8:0:2:0:0:0:1")
    def add(ip: String, at: Long): Future[Unit] = for {
      _ <- logs.add(env)(AuthFailedLog(s"$ip-$at", None, None, ip, None, "password", "mismatch", at))
      _ <- logs.add(env)(SessionLog(s"$ip-$at", None, None, "issued", Some("password"), Some(ip), None, at))
      _ <- logs.add(env)(ClientTokenLog(s"$ip-$at", None, None, None, LogResult.Failure, None, Some(ip), None, at))
    } yield ()
    def count(keyIp: String): Future[(Int, Int, Int)] = for {
      failures <- logs.countFailuresByIp(env)(keyIp, T - 1, Vector("other"))
      sessions <- logs.countSessionLogsByIp(env)(keyIp, "issued", "password", T - 1)
      tokens <- logs.countClientTokenFailuresByIp(env)(keyIp, T - 1)
    } yield (failures, sessions, tokens)
    for {
      _ <- Future.traverse(ips)(ip => add(ip, T).flatMap(_ => add(ip, T - 1)))
      _ = statements.clear()
      v4 <- count("192.0.2.1")
      v6 <- count("2001:db8:0:1")
    } yield {
      assertEquals((v4, v6), ((1, 1, 1), (2, 2, 2)))
      val plans = statements.toVector.flatMap(sql => database.prepare(s"EXPLAIN QUERY PLAN $sql").all().map(_("detail").toString))
      assert(plans.nonEmpty && !plans.exists(_.startsWith("SCAN")), plans.mkString("\n"))
    }
  }

  test("記録は同じIDの再送を無視し、新しい順に取得でき、古いものをまとめて消せる") {
    val env = SqliteTestKit.databaseEnv("logging")
    val logs = AuditLogRepository
    val session = SessionLog("s1", Some("a"), Some("ses"), "issued", Some("password"), Some("ip"), None, T)
    val token = ClientTokenLog("c1", Some("a"), Some("tok"), None, LogResult.Failure, Some("expired"), None, None, T)
    val account = AccountLog("l1", Some("a"), "lv_changed", Some(3), Some(4), None, T)
    val mail = MailSendLog("m1", Some("v"), Some("a"), None, LogResult.Success, None, T)
    val failed = AuthFailedLog("f1", Some("a"), None, "ip", None, "password", "mismatch", T)
    val audit = AdminAudit("x1", "a", "[]", "suspend", Some("account"), Some("b"), None, T)
    for {
      _ <- logs.add(env)(session)
      _ <- logs.add(env)(session)
      _ <- logs.add(env)(session.copy(id = "s2", createdAt = T + 1))
      _ <- logs.add(env)(token)
      _ <- logs.add(env)(account)
      _ <- logs.add(env)(mail)
      _ <- logs.add(env)(failed)
      _ <- logs.add(env)(audit)
      sessions <- logs.listSessionLogs(env)("a", 10)
      tokens <- logs.listClientTokenLogs(env)("tok", 10)
      accounts <- logs.listAccountLogs(env)("a", 10)
      mails <- logs.listMailSendLogs(env)("v", 10)
      audits <- logs.listAdminAudits(env)(T + 1, 10)
      targets <- logs.listAdminAuditsOf(env)("account", "b", 10)
      byIp <- logs.countFailuresByIp(env)("ip", T - 1, Vector("other"))
      byAccount <- logs.countFailuresByAccount(env)("a", T)
      _ <- logs.deleteOld(env)(T + 1, 10)
      rest <- logs.listSessionLogs(env)("a", 10)
      restAudits <- logs.listAdminAudits(env)(T + 1, 10)
    } yield {
      assertEquals(sessions, Vector(session.copy(id = "s2", createdAt = T + 1), session))
      assertEquals((tokens, accounts, mails), (Vector(token), Vector(account), Vector(mail)))
      assertEquals((audits, targets), (Vector(audit), Vector(audit)))
      assertEquals((byIp, byAccount), (1, 0))
      assertEquals((rest.map(_.id), restAudits), (Vector("s2"), Vector.empty))
    }
  }
}
