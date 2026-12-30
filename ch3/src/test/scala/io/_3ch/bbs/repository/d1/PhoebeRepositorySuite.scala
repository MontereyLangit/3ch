package io._3ch.bbs.repository.d1

import io._3ch.bbs.domain.entity.*
import io._3ch.bbs.durable.SqliteTestKit
import io._3ch.common.domain.BoardId
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** PHOEBE・ACTIVITYPUB・LOGGING D1 のリポジトリを、migrations/ を適用した SQLite で確かめる */
class PhoebeRepositorySuite extends FunSuite {
  private val T = 1797724800000L
  private val news = BoardId.create("news").toOption.get
  private val live = BoardId.create("live").toOption.get

  test("端末は同じフィンガープリントなら登録済みの端末IDを返し、アカウントへの紐づけは最初の1台だけ") {
    val sql = SqliteTestKit.migratedD1("phoebe")
    val devices = new DeviceRepository(sql)
    val accounts = new AccountRepository(sql)
    val device = Device("d1", "fp", Some("Win32"), None, Some(8), None, None, T)
    for {
      first <- devices.register(device)
      again <- devices.register(device.copy(id = "d2"))
      _ <- devices.register(device.copy(id = "d3", fingerprint = "fp3"))
      _ <- accounts.create("a", None, T)
      bound <- accounts.bindDevice("a", "d1", T + 1)
      rebound <- accounts.bindDevice("a", "d3", T + 2)
      found <- accounts.findByDevice("d1")
    } yield {
      assertEquals((first, again), (Some("d1"), Some("d1")))
      assertEquals((bound, rebound), (true, false))
      assertEquals(found.map(_.id), Vector("a"))
    }
  }

  test("アカウントは未認証からClient-ID、ID/PASSへ移行し、Client-IDへは戻れない") {
    val accounts = new AccountRepository(SqliteTestKit.migratedD1("phoebe"))
    for {
      _ <- accounts.create("a", None, T)
      initial <- accounts.findAuthState("a")
      client <- accounts.authenticateClient("a", "UA", T + 1)
      clientState <- accounts.findAuthState("a")
      upgraded <- accounts.upgrade("a", "Alice", "hash", "a@example.com", T + 2)
      downgraded <- accounts.authenticateClient("a", "UA", T + 3)
      account <- accounts.find("a")
      credential <- accounts.findCredential("ALICE")
      taken <- accounts.existsUsername("alice")
      byEmail <- accounts.findByVerifiedEmail("a@example.com")
      searched <- accounts.searchByUsername("ali", 10)
      removed <- accounts.removePassword("a", T + 4)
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
      assertEquals(credential, Some(AccountCredential("a", Some("hash"), AccountStatus.Active, 0)))
      assert(taken)
      assertEquals(byEmail.map(_.id), Some("a"))
      assertEquals(searched.map(_.id), Vector("a"))
      assert(!removed, "最後の認証手段は解除しない")
    }
  }

  test("Lvは変更前の値が一致するときだけ変え、停止したアカウントは移行しない") {
    val accounts = new AccountRepository(SqliteTestKit.migratedD1("phoebe"))
    for {
      _ <- accounts.create("a", None, T)
      raised <- accounts.updateLv("a", 0, 1, T)
      stale <- accounts.updateLv("a", 0, 2, T)
      limits <- accounts.updateLimits("a", 1, 2, 3, T)
      suspended <- accounts.updateStatus("a", AccountStatus.Suspended, T)
      unchanged <- accounts.updateStatus("a", AccountStatus.Suspended, T)
      upgraded <- accounts.upgrade("a", "alice", "hash", "a@example.com", T)
      email <- accounts.updateEmail("a", "b@example.com", T)
      account <- accounts.find("a")
    } yield {
      assertEquals((raised, stale, limits, suspended, unchanged, upgraded, email), (true, false, true, true, false, false, false))
      assertEquals(account.map(a => (a.lv, a.sessionLimit, a.clientTokenLimit, a.clientTokenPerUaLimit)), Some((1, 1, 2, 3)))
    }
  }

  test("メール認証は期限・失敗回数・使用済みを確かめて一度だけ使える") {
    val sql = SqliteTestKit.migratedD1("phoebe")
    val verifications = new EmailVerificationRepository(sql)
    val verification = EmailVerification("v", "a", "a@example.com", EmailVerificationPurpose.Register, 0, T, T + 100, None)
    for {
      _ <- new AccountRepository(sql).create("a", None, T)
      _ <- verifications.insert(verification, "hash")
      found <- verifications.findByToken("hash")
      issued <- verifications.countIssued("a", T - 1)
      _ <- verifications.addFailure("v")
      limited <- verifications.consume("v", T + 1, 1)
      late <- verifications.consume("v", T + 100, 5)
      consumed <- verifications.consume("v", T + 1, 5)
      twice <- verifications.consume("v", T + 2, 5)
      removed <- verifications.deleteExpired(T + 100, 10)
    } yield {
      assertEquals((found, issued), (Some(verification), 1))
      assertEquals((limited, late, twice), (None, None, None))
      assertEquals(consumed, Some(verification.copy(attempts = 1, consumedAt = Some(T + 1))))
      assertEquals(removed, 1)
    }
  }

  test("OAuthの認証情報は最後の認証手段なら解除できず、信頼度は有効なプロバイダの最大値になる") {
    val sql = SqliteTestKit.migratedD1("phoebe")
    val accounts = new AccountRepository(sql)
    val oauth = new OAuthRepository(sql)
    val google = OAuthProvider("google", "Google", "https://accounts.example", 10, isEnabled = true, T, T)
    val identity = OAuthIdentity("i1", "a", "google", "sub", None, T)
    for {
      _ <- accounts.create("a", None, T)
      _ <- oauth.insertProvider(google)
      _ <- oauth.insertProvider(google.copy(id = "off", issuer = "https://off.example", trustLevel = 9, isEnabled = false))
      provider <- oauth.findProvider(google.issuer)
      _ <- oauth.insertIdentity(identity)
      account <- oauth.findAccount("google", "sub")
      last <- oauth.deleteIdentity("i1", "a")
      _ <- oauth.insertIdentity(identity.copy(id = "i2", oauthProvidersId = "off", createdAt = T + 1))
      state <- accounts.findAuthState("a")
      others <- oauth.deleteIdentity("i1", "b")
      deleted <- oauth.deleteIdentity("i1", "a")
      rest <- oauth.findIdentities("a")
    } yield {
      assertEquals(provider, Some(google))
      assertEquals(account.map(_.id), Some("a"))
      assertEquals(state.map(s => (s.oauthCount, s.oauthTrust)), Some((2, Some(10))))
      assertEquals((last, others, deleted), (false, false, true))
      assertEquals(rest.map(_.id), Vector("i2"))
    }
  }

  test("権限は対象の板だけで行使でき、同じ範囲の付与は重複できない") {
    val sql = SqliteTestKit.migratedD1("phoebe")
    val roles = new RoleRepository(sql)
    val scoped = AccountRole("r1", "a", Role.Deleter, Vector(live, news), T)
    for {
      _ <- new AccountRepository(sql).create("a", None, T)
      _ <- roles.grant(scoped)
      duplicated <- roles.grant(scoped.copy(id = "r2", targetBoards = Vector(news, live))).failed
      _ <- roles.grant(AccountRole("r3", "a", Role.Inspector, Vector.empty, T))
      allowed <- Future.sequence(Seq(
        roles.isAllowed("a", Role.Deleter, news),
        roles.isAllowed("a", Role.Deleter, BoardId.create("new").toOption.get),
        roles.isAllowed("a", Role.Regulater, news),
        roles.isAllowed("a", Role.Inspector, news)
      ))
      owned <- roles.findByAccount("a")
      revoked <- roles.revoke("r1")
      holders <- roles.findByRole(Role.Deleter)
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

  test("ActorはWebFinger・板・アカウントから引け、外部Actorの保存でローカルActorは変わらない") {
    val actors = new ActorRepository(SqliteTestKit.migratedD1("activitypub"))
    val alice = actor("https://3ch.example/a", ActorType.Public, Some("a"), None, "Alice")
    val group = actor("https://3ch.example/news", ActorType.BoardGroup, None, Some(news), "bbs_news")
    val remote = actor("https://remote.example/a", ActorType.External, None, None, "Alice").copy(fetchedAt = Some(T))
    for {
      _ <- actors.insert(alice)
      _ <- actors.insert(group)
      saved <- actors.upsertExternal(remote)
      refreshed <- actors.upsertExternal(remote.copy(name = Some("改名"), updatedAt = T + 1, createdAt = T + 1))
      hijacked <- actors.upsertExternal(remote.copy(id = alice.id))
      local <- actors.findLocal("ALICE")
      byBoard <- actors.findByBoard(news, ActorType.BoardGroup)
      byAccount <- actors.findByAccount("a")
      external <- actors.find(remote.id)
      granted <- actors.grantCap(remote.id, T)
      localCap <- actors.grantCap(alice.id, T)
      starred <- actors.hasCap(remote.id)
      caps <- actors.findCaps("", 10)
      revoked <- actors.revokeCap(remote.id)
      after <- actors.hasCap(remote.id)
    } yield {
      assertEquals((saved, refreshed, hijacked), (true, true, false))
      assertEquals((local, byBoard, byAccount), (Some(alice), Some(group), Some(alice)))
      assertEquals(external, Some(remote.copy(name = Some("改名"), updatedAt = T + 1)))
      assertEquals((granted, localCap, starred, revoked, after), (true, false, true, true, false))
      assertEquals(caps, Vector(ExternalActorCap(remote.id, Some("改名"), T)))
    }
  }

  test("署名鍵は失効していない最新のものを使い、秘密鍵のバイト列を保つ") {
    val sql = SqliteTestKit.migratedD1("activitypub")
    val keys = new ActorKeyRepository(sql)
    val owner = actor("https://3ch.example/a", ActorType.Public, Some("a"), None, "alice")
    val first = ActorKey("k1", owner.id, "pem", Some(Vector[Byte](0, 127, -128, -1)), T, None)
    for {
      _ <- new ActorRepository(sql).insert(owner)
      _ <- keys.insert(first)
      _ <- keys.insert(first.copy(id = "k2", createdAt = T + 1))
      active <- keys.findActive(owner.id)
      revoked <- keys.revoke("k2", T + 2)
      next <- keys.findActive(owner.id)
      found <- keys.find("k2")
    } yield {
      assertEquals((active.map(_.id), revoked, next), (Some("k2"), true, Some(first)))
      assertEquals(found.flatMap(_.revokedAt), Some(T + 2))
    }
  }

  test("フォローは承認後に配送先になり、sharedInboxは重複しない") {
    val sql = SqliteTestKit.migratedD1("activitypub")
    val actors = new ActorRepository(sql)
    val relations = new ActorRelationRepository(sql)
    val group = actor("https://3ch.example/news", ActorType.BoardGroup, None, Some(news), "bbs_news")
    val followers = Vector("x", "y").map(name =>
      actor(s"https://remote.example/$name", ActorType.External, None, None, name).copy(sharedInbox = Some("https://remote.example/inbox"))
    )
    def follow(follower: Actor): ActorFollow = ActorFollow(follower.id, group.id, Some(follower.id + "#f"), FollowStatus.Pending, T, T)
    for {
      _ <- actors.insert(group)
      _ <- Future.sequence(followers.map(actors.upsertExternal))
      inserted <- Future.sequence(followers.map(f => relations.insertFollow(follow(f))))
      again <- relations.insertFollow(follow(followers(0)))
      pending <- relations.findInboxes(group.id)
      _ <- Future.sequence(followers.map(f => relations.answerFollow(f.id + "#f", FollowStatus.Accepted, T + 1)))
      answered <- relations.answerFollow(followers(0).id + "#f", FollowStatus.Rejected, T + 2)
      inboxes <- relations.findInboxes(group.id)
      following <- relations.findFollowing(followers(0).id)
      unfollowed <- relations.deleteFollow(followers(0).id, group.id)
      blocked <- relations.insertBlock(group.id, followers(0).id, T)
      isBlocked <- relations.isBlocked(group.id, followers(0).id)
      reverse <- relations.isBlocked(followers(0).id, group.id)
    } yield {
      assertEquals((inserted, again), (Vector(true, true), false))
      assertEquals((pending, inboxes), (Vector.empty, Vector("https://remote.example/inbox")))
      assert(!answered)
      assertEquals(following, Vector(follow(followers(0)).copy(status = FollowStatus.Accepted, updatedAt = T + 1)))
      assertEquals((unfollowed, blocked, isBlocked, reverse), (true, true, true, false))
    }
  }

  test("記録は同じIDの再送を無視し、新しい順に引けて、古いものをまとめて消せる") {
    val logs = new AuditLogRepository(SqliteTestKit.migratedD1("logging"))
    val session = SessionLog("s1", Some("a"), Some("ses"), "issued", Some("password"), Some("ip"), None, T)
    val token = ClientTokenLog("c1", Some("a"), Some("tok"), None, LogResult.Failure, Some("expired"), None, None, T)
    val account = AccountLog("l1", Some("a"), "lv_changed", Some(3), Some(4), None, T)
    val mail = MailSendLog("m1", Some("v"), Some("a"), None, LogResult.Success, None, T)
    val failed = AuthFailedLog("f1", Some("a"), None, "ip", None, "password", "mismatch", T)
    val audit = AdminAudit("x1", "a", "[]", "suspend", Some("account"), Some("b"), None, T)
    for {
      _ <- logs.add(session)
      _ <- logs.add(session)
      _ <- logs.add(session.copy(id = "s2", createdAt = T + 1))
      _ <- logs.add(token)
      _ <- logs.add(account)
      _ <- logs.add(mail)
      _ <- logs.add(failed)
      _ <- logs.add(audit)
      sessions <- logs.findSessionLogs("a", 10)
      tokens <- logs.findClientTokenLogs("tok", 10)
      accounts <- logs.findAccountLogs("a", 10)
      mails <- logs.findMailSendLogs("v", 10)
      audits <- logs.findAdminAudits(T + 1, 10)
      targets <- logs.findAdminAuditsOf("account", "b", 10)
      byIp <- logs.countFailuresByIp("ip", T - 1)
      byAccount <- logs.countFailuresByAccount("a", T)
      _ <- logs.deleteOld(T + 1, 10)
      rest <- logs.findSessionLogs("a", 10)
      restAudits <- logs.findAdminAudits(T + 1, 10)
    } yield {
      assertEquals(sessions, Vector(session.copy(id = "s2", createdAt = T + 1), session))
      assertEquals((tokens, accounts, mails), (Vector(token), Vector(account), Vector(mail)))
      assertEquals((audits, targets), (Vector(audit), Vector(audit)))
      assertEquals((byIp, byAccount), (1, 0))
      assertEquals((rest.map(_.id), restAudits), (Vector("s2"), Vector.empty))
    }
  }
}
