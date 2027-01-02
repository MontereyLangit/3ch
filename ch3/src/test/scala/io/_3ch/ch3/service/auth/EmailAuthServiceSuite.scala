package io._3ch.ch3.service.auth

import io._3ch.ch3.model.auth.{AuthClient, AuthContext, AuthRejection}
import io._3ch.ch3.model.entity.{AccountStatus, Board}
import io._3ch.ch3.repository.impl.{AccountRepository, BoardRepository}
import io._3ch.ch3.service.auth.EmailAuthService.{ChangeInput, LoginInput, RegisterInput, VerifyInput}
import io._3ch.ch3.common.model.BoardId
import munit.FunSuite

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * メールの確認コードによる登録・ログイン・変更のテスト
  *
  * 実際のリポジトリと、送ったメールを溜める配送処理で確かめる
  */
class EmailAuthServiceSuite extends FunSuite {
  private def register(
      kit: AuthTestKit,
      username: String,
      email: String,
      current: Option[AuthContext] = None,
      client: Option[AuthClient] = None
  ) =
    EmailAuthService.requestRegister(kit.email).run(
      RegisterInput(username, email, "ok", Some(AuthTestKit.device), client.getOrElse(kit.client), current)
    ).flatMap(result => kit.settle().map(_ => result))

  private def login(kit: AuthTestKit, username: String, email: String, client: Option[AuthClient] = None) =
    EmailAuthService.requestLogin(kit.email).run(LoginInput(username, email, "ok", client.getOrElse(kit.client)))
      .flatMap(result => kit.settle().map(_ => result))

  private def verify(kit: AuthTestKit, handle: String, code: String, current: Option[AuthContext] = None) =
    EmailAuthService.verify(kit.email).run(VerifyInput(handle, code, kit.client, current))

  /**
    * 登録を最後まで終えます
    */
  private def registered(kit: AuthTestKit, username: String, email: String): Future[SessionService.Issued] = for {
    handle <- register(kit, username, email).map(_.toOption.get)
    issued <- verify(kit, handle, kit.lastCode)
  } yield issued.toOption.get

  test("登録は確認コードの後に終わり、IDとメールアドレスを入力してログインできる") {
    val kit = new AuthTestKit
    for {
      session <- registered(kit, "Alice", "Alice@Example.com")
      _ = kit.now += 60001
      handle <- login(kit, "alice", "alice@example.com").map(_.toOption.get)
      code = kit.lastCode
      again <- verify(kit, handle, code)
      replay <- verify(kit, handle, code)
    } yield {
      assert(session.context.isRegistered)
      assertEquals(session.context.profile.account.username, Some("alice"))
      assertEquals(session.context.lv, 3)
      assertEquals(kit.mails.map(_.to).toVector, Vector("alice@example.com", "alice@example.com"))
      assertEquals(again.map(_.context.accountId), Right(session.context.accountId))
      assertEquals(replay.left.toOption, Some(AuthRejection.CodeInvalid))
      val rows = kit.sqlite.phoebe.prepare("SELECT * FROM email_verifications").all().map(_.toMap)
      val saved = s"$rows ${kit.logs("mail_send_logs")} ${kit.logs("account_logs")}"
      assertEquals(rows.toVector.map(_("purpose").toString), Vector("register", "login"))
      assert(!saved.contains(code), "確認コードの平文を残さない")
      assert(!kit.logs("mail_send_logs").toString.contains("alice@"), "宛先の平文を残さない")
    }
  }

  test("Client-IDのアカウントは同じアカウントのまま登録され、Client-IDは解除される") {
    val kit = new AuthTestKit
    for {
      client <- ClientIdService.authenticate(kit.clientId).run(
        ClientIdService.Input("ok", Some(AuthTestKit.device), kit.client, None)
      ).map(_.toOption.get)
      handle <- register(kit, "alice", "a@example.com", Some(client.context)).map(_.toOption.get)
      issued <- verify(kit, handle, kit.lastCode, Some(client.context)).map(_.toOption.get)
      old <- kit.resolve(client.credential.value)
      downgraded <- ClientIdService.authenticate(kit.clientId).run(
        ClientIdService.Input("ok", Some(AuthTestKit.device), kit.client, Some(issued.context))
      )
    } yield {
      assertEquals(issued.context.accountId, client.context.accountId)
      assertEquals(issued.context.profile.account.clientId, None)
      assertEquals(issued.context.profile.account.devicesId, client.context.profile.account.devicesId)
      assert(old.isInstanceOf[SessionService.Resolution.Anonymous], "登録前のセッションは使えない")
      assertEquals(downgraded.left.toOption, Some(AuthRejection.AlreadyRegistered))
    }
  }

  test("ログインのIDとメールアドレスが違っても、停止中でも、応答は同じでメールは送らない") {
    val kit = new AuthTestKit
    for {
      session <- registered(kit, "alice", "a@example.com")
      _ = kit.now += 60001
      wrongName <- login(kit, "bob", "a@example.com")
      wrongMail <- login(kit, "alice", "b@example.com")
      _ <- AccountRepository.updateStatus(kit.env)(session.context.accountId, AccountStatus.Suspended, kit.now)
      suspended <- login(kit, "alice", "a@example.com")
      tried <- verify(kit, wrongName.toOption.get, "00000000")
    } yield {
      assert(Seq(wrongName, wrongMail, suspended).forall(_.isRight))
      assertEquals(Seq(wrongName, wrongMail, suspended).map(_.map(_.length)).distinct.length, 1)
      assertEquals(kit.mails.length, 1)
      assertEquals(tried.left.toOption, Some(AuthRejection.CodeInvalid))
      assertEquals(kit.column("auth_failed_logs", "reason"), Vector("login_mismatch", "login_mismatch", "login_mismatch", "code_invalid"))
    }
  }

  test("登録済みのメールアドレスでは同じ応答を返して送らず、使えないIDは送る前に拒否する") {
    val kit = new AuthTestKit
    for {
      _ <- registered(kit, "alice", "a@example.com")
      _ <- BoardRepository.insert(kit.env)(Board.initial(BoardId.create("news").toOption.get, kit.now))
      taken <- register(kit, "bob", "a@example.com")
      results <- Future.sequence(Seq("ALICE", "news", "admin", "x").map(register(kit, _, "b@example.com").map(_.left.toOption)))
      address <- register(kit, "bob", "invalid").map(_.left.toOption)
    } yield {
      assert(taken.isRight)
      assertEquals(kit.mails.length, 1)
      assertEquals(
        results,
        Seq(
          AuthRejection.UsernameTaken,
          AuthRejection.UsernameTaken,
          AuthRejection.UsernameTaken,
          AuthRejection.UsernameInvalid
        ).map(Some(_))
      )
      assertEquals(address, Some(AuthRejection.EmailInvalid))
    }
  }

  test("確認コードは5回まで試せ、10分で期限が切れ、同時に送っても一度だけ成功する") {
    val kit = new AuthTestKit
    def wrong(code: String): String = if (code.head == '0') "1" + code.tail else "0" + code.tail
    for {
      first <- register(kit, "alice", "a@example.com").map(_.toOption.get)
      code = kit.lastCode
      _ <- Future.sequence(Seq.fill(5)(verify(kit, first, wrong(code))))
      exhausted <- verify(kit, first, code)
      second <- register(kit, "bobby", "b@example.com").map(_.toOption.get)
      secondCode = kit.lastCode
      _ = kit.now += 600000
      expired <- verify(kit, second, secondCode)
      third <- register(kit, "carol", "c@example.com").map(_.toOption.get)
      race <- Future.sequence(Seq.fill(4)(verify(kit, third, kit.lastCode)))
      forged <- verify(kit, "broken", "12345678")
    } yield {
      assertEquals(exhausted.left.toOption, Some(AuthRejection.CodeInvalid))
      assertEquals(expired.left.toOption, Some(AuthRejection.CodeInvalid))
      assertEquals(race.count(_.isRight), 1)
      assertEquals(forged.left.toOption, Some(AuthRejection.CodeInvalid))
    }
  }

  test("同じIDの登録が競合したら、先に確認した方だけが成功する") {
    val kit = new AuthTestKit
    for {
      first <- register(kit, "alice", "a@example.com").map(_.toOption.get)
      firstCode = kit.lastCode
      second <- register(kit, "alice", "b@example.com").map(_.toOption.get)
      secondCode = kit.lastCode
      winner <- verify(kit, second, secondCode)
      loser <- verify(kit, first, firstCode)
    } yield {
      assert(winner.isRight)
      assertEquals(loser.left.toOption, Some(AuthRejection.UsernameTaken))
    }
  }

  test("再送は1分に1通・1時間に5通までで、接続元の要求は1時間に10回まで") {
    val kit = new AuthTestKit
    for {
      _ <- registered(kit, "alice", "a@example.com")
      soon <- login(kit, "alice", "a@example.com")
      sentSoon = kit.mails.length
      _ <- (1 to 6).foldLeft(Future.unit) { (done, _) =>
        done.flatMap { _ =>
          kit.now += 60001
          login(kit, "alice", "a@example.com").map(_ => ())
        }
      }
      sent = kit.mails.length
      _ <- Future.sequence(Seq.fill(2)(login(kit, "alice", "a@example.com")))
      limited <- login(kit, "alice", "a@example.com")
      elsewhere <- login(kit, "alice", "a@example.com", Some(kit.client.copy(ip = "198.51.100.1")))
    } yield {
      assert(soon.isRight, "上限に達したことを応答から分からないようにする")
      assertEquals(sentSoon, 1)
      assertEquals(sent, 5)
      assertEquals(limited.left.toOption, Some(AuthRejection.RateLimited))
      assert(elsewhere.isRight)
      assert(kit.column("mail_send_logs", "reason").contains("rate_limited"))
    }
  }

  test("メールアドレスの変更は本人のセッションで確認し、他のアカウントのメールアドレスには送らない") {
    val kit = new AuthTestKit
    def change(email: String, current: Option[AuthContext]) =
      EmailAuthService.requestChange(kit.email).run(ChangeInput(email, kit.client, current)).flatMap(result =>
        kit.settle().map(_ => result)
      )
    for {
      alice <- registered(kit, "alice", "a@example.com")
      _ <- registered(kit, "bobby", "b@example.com")
      _ = kit.now += 60001
      anonymous <- change("new@example.com", None)
      used <- change("b@example.com", Some(alice.context))
      sent = kit.mails.length
      _ = kit.now += 60001
      handle <- change("new@example.com", Some(alice.context)).map(_.toOption.get)
      code = kit.lastCode
      stranger <- verify(kit, handle, code)
      changed <- verify(kit, handle, code, Some(alice.context))
      _ <- kit.settle()
    } yield {
      assertEquals(anonymous.left.toOption, Some(AuthRejection.SignInRequired))
      assert(used.isRight)
      assertEquals(sent, 2)
      assertEquals(stranger.left.toOption, Some(AuthRejection.SignInRequired))
      assertEquals(changed.map(_.context.profile.account.email), Right(Some("new@example.com")))
      assertEquals(kit.mails.last.to, "a@example.com", "変更前のメールアドレスに知らせる")
    }
  }

  test("登録済みのメールアドレスかどうかは、失敗の制限からも、続けて送れるかどうかからも分からない") {
    val kit = new AuthTestKit
    def change(email: String, context: AuthContext) =
      EmailAuthService.requestChange(kit.email).run(ChangeInput(email, kit.client, Some(context))).flatMap(_ => kit.settle())
    for {
      alice <- registered(kit, "alice", "a@example.com")
      bobby <- registered(kit, "bobby", "b@example.com")
      _ = kit.now += 60001
      _ <- change("b@example.com", alice.context)
      afterUsed <- change("own@example.com", alice.context).map(_ => kit.mails.length)
      owner <- login(kit, "bobby", "b@example.com").map(_ => kit.mails.length)
      failures <- kit.signInDeps.countFailures(kit.client.ip, 0)
    } yield {
      assertEquals(afterUsed, 2, "使われているメールアドレスでも、自分の送信回数を使う")
      assertEquals(owner, 3, "持ち主の送信回数は使わない")
      assertEquals(failures, 0)
      assert(bobby.context.isRegistered)
    }
  }

  test("メールの設定が無ければ拒否し、送信に失敗したら記録する") {
    val kit = new AuthTestKit
    val input = RegisterInput("alice", "a@example.com", "ok", Some(AuthTestKit.device), kit.client, None)
    for {
      off <- EmailAuthService.requestRegister(kit.email.copy(sendMail = None)).run(input)
      _ <- EmailAuthService.requestRegister(kit.email.copy(sendMail = Some(_ => Future.successful(false)))).run(input)
      _ <- kit.settle()
    } yield {
      assertEquals(off.left.toOption, Some(AuthRejection.Unavailable))
      assertEquals(kit.column("mail_send_logs", "reason"), Vector[Any]("send_failed"))
    }
  }
}
