package io._3ch.bbs.handler

import io._3ch.bbs.AuthDependencies
import io._3ch.bbs.`do`.DurableTestKit
import io._3ch.bbs.model.auth.{AuthClient, AuthMethod}
import io._3ch.bbs.model.entity.{AccountRole, AccountStatus, Role, SessionType}
import io._3ch.bbs.repository.impl.{AccountRepository, AuditLogRepository, RoleRepository}
import io._3ch.bbs.service.auth.SessionService
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * 権限を付与されたアカウントによる管理操作の認可と監査のテスト
  */
class AdminAccessSuite extends FunSuite {
  import HandlerTestKit.*

  private val origin = "https://example.test"
  private val userAgent = "Mozilla/5.0 Test"
  private val key = "1800000000"
  private val dat = "名前A<><>日付A<> 本文A <>題名\n名前B<><>日付B<> 本文B <>\n"

  /**
    * ADMIN_PASSWORD の無い、アカウントの権限だけで操作する環境
    */
  private final class Kit {
    val env: DurableTestKit.Env = DurableTestKit.newEnv()
    env.worker.asInstanceOf[js.Dynamic].AUTH_SECRET = "test-secret-test-secret-test-secret"
    private val sessions = AuthDependencies.from(env.worker).get.sessions

    /**
      * 名前に対応する内部アカウントIDを返します
      *
      * @param name 名前
      * @return 内部アカウントID
      */
    def idOf(name: String): String = f"00000000-0000-4000-8000-${name.hashCode & 0xffffffL}%012x"

    /**
      * 権限を付与したアカウントでログインし、Cookie を返します
      *
      * @param name 名前
      * @param kind セッションの種別
      * @param roles 権限と対象の板
      * @return Cookie
      */
    def signIn(name: String, kind: SessionType, roles: (Role, Seq[String])*): Future[String] = {
      val id = idOf(name)
      for {
        _ <- AccountRepository.create(env.worker)(id, None, 1)
        _ <- AccountRepository.authenticateClient(env.worker)(id, userAgent, 1)
        _ <- Future.traverse(roles.zipWithIndex) { case ((role, boards), index) =>
          RoleRepository.grant(env.worker)(AccountRole(s"$id-$index", id, role, boards.map(DurableTestKit.boardId).toVector, 1))
        }
        profile <- SessionService.findProfile(sessions).run(id)
        issued <- SessionService.issue(sessions)
          .run(SessionService.IssueInput(profile.get, kind, AuthMethod.ClientId, AuthClient("192.0.2.1", userAgent), None))
      } yield s"WrtAgreementKey=${issued.credential.value}"
    }

    def get(path: String, cookie: String): Future[(Int, String)] =
      send(request(origin + path, Seq("cookie" -> cookie, "user-agent" -> userAgent)))

    def post(path: String, cookie: String, from: String = origin)(fields: (String, String)*): Future[(Int, String)] = {
      val body = fields.map((k, v) => s"$k=${js.URIUtils.encodeURIComponent(v)}").mkString("&")
      send(request(origin + path, Seq("cookie" -> cookie, "user-agent" -> userAgent, "origin" -> from), method = "POST", body = body))
    }

    def audits(): Future[Vector[(String, Option[String], String)]] =
      AuditLogRepository.listAdminAudits(env.worker)(Long.MaxValue / 4096, 20).map(_.map(a => (a.operation, a.targetId, a.roles)))

    private def send(req: io._3ch.bbs.external.web.Request): Future[(Int, String)] =
      fut[js.Dynamic](AdminHandler.dispatch(req, env.worker)).flatMap(res => text(res).map(status(res) -> _))
  }

  test("削除の権限は対象の板だけに及び、許した操作だけを監査ログに残す") {
    val kit = new Kit
    val thread = s"/admin/thread?bbs=sample&key=$key"
    val other = s"/admin/thread?bbs=other&key=$key"
    for {
      _ <- kit.env.putThread("sample", key, "題名", dat)
      _ <- kit.env.putThread("other", key, "別の板", dat)
      cookie <- kit.signIn("deleter", SessionType.Web, Role.Deleter -> Seq("sample"))
      top <- kit.get("/admin/", cookie)
      page <- kit.get(thread, cookie)
      stopped <- kit.post(thread, cookie)("action" -> "stop")
      otherPage <- kit.get(other, cookie)
      otherStop <- kit.post(other, cookie)("action" -> "stop")
      moved <- kit.post(thread, cookie)("action" -> "move", "targetBoard" -> "other", "targetKey" -> "1800000009")
      board <- kit.post("/admin/board?bbs=sample", cookie)("action" -> "save", "head" -> "x", "settings" -> "")
      rules <- kit.post("/admin/access", cookie)("rules" -> "")
      kept <- kit.env.subject("other")
      audits <- kit.audits()
    } yield {
      assertEquals((top._1, page._1, stopped._1), (200, 200, 303))
      assert(top._2.contains("削除") && top._2.contains(": sample"), top._2)
      assert(page._2.contains("この板の投稿者情報を閲覧する権限がありません"), page._2)
      assertEquals((otherPage._1, otherStop._1, moved._1, board._1, rules._1), (403, 403, 403, 403, 403))
      assertEquals(kept, s"$key.dat<>別の板 (2)\n")
      assertEquals(audits, Vector(("thread.stop", Some(s"sample/$key"), """[{"role":"DELETER","boards":"sample"}]""")))
    }
  }

  test("規制の権限は板設定に使え、全板のルールには全板の権限が要る") {
    val kit = new Kit
    for {
      local <- kit.signIn("local", SessionType.Web, Role.Regulater -> Seq("sample"))
      global <- kit.signIn("global", SessionType.Web, Role.Regulater -> Nil)
      saved <- kit.post("/admin/board?bbs=sample", local)("action" -> "save", "head" -> "<b>rule</b>", "settings" -> "BBS_TITLE=x")
      otherBoard <- kit.post("/admin/board?bbs=other", local)("action" -> "save", "head" -> "", "settings" -> "BBS_TITLE=x")
      localRules <- kit.post("/admin/ngwords", local)("rules" -> "")
      viewed <- kit.get("/admin/access", local)
      globalRules <- kit.post("/admin/ngwords", global)("rules" -> "<><>禁止語<>deny")
      audits <- kit.audits()
    } yield {
      assertEquals((saved._1, otherBoard._1, localRules._1, viewed._1, globalRules._1), (303, 403, 403, 403, 303))
      assertEquals(
        audits.map(a => (a._1, a._2)).toSet,
        Set(("board.save", Option("sample")), ("rules.save_ngwords", Option("ngwords.cgi")))
      )
    }
  }

  test("投稿者情報は閲覧の権限があるときだけ出し、閲覧を記録する") {
    val kit = new Kit
    for {
      _ <- kit.env.putThread("sample", key, "題名", dat)
      cookie <- kit.signIn("inspector", SessionType.Web, Role.Inspector -> Seq("sample"))
      page <- kit.get(s"/admin/thread?bbs=sample&key=$key", cookie)
      stopped <- kit.post(s"/admin/thread?bbs=sample&key=$key", cookie)("action" -> "stop")
      audits <- kit.audits()
    } yield {
      assertEquals((page._1, stopped._1), (200, 403))
      assert(!page._2.contains("閲覧する権限がありません") && !page._2.contains("スレ停止</button>"), page._2)
      assertEquals(audits.map(_._1), Vector("thread.inspect_posters"))
    }
  }

  test("権限の無いアカウント、専ブラのセッション、停止中のアカウント、別のサイトからの操作を拒否する") {
    val kit = new Kit
    val save = Seq("action" -> "save", "head" -> "", "settings" -> "BBS_TITLE=x")
    val path = "/admin/board?bbs=sample"
    for {
      none <- kit.signIn("none", SessionType.Web)
      client <- kit.signIn("client", SessionType.Client, Role.Regulater -> Nil)
      staff <- kit.signIn("staff", SessionType.Web, Role.Regulater -> Nil)
      anonymous <- kit.get("/admin/", "")
      noRole <- kit.post(path, none)(save*)
      fromClient <- kit.post(path, client)(save*)
      crossSite <- kit.post(path, staff, from = "https://evil.example")(save*)
      allowed <- kit.post(path, staff)(save*)
      _ <- AccountRepository.updateStatus(kit.env.worker)(kit.idOf("staff"), AccountStatus.Suspended, 2)
      suspended <- kit.post(path, staff)(save*)
      audits <- kit.audits()
    } yield {
      assertEquals((anonymous._1, noRole._1, fromClient._1, crossSite._1), (401, 401, 401, 403))
      assertEquals((allowed._1, suspended._1), (303, 401))
      assertEquals(audits.size, 1)
    }
  }
}
