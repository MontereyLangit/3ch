package io._3ch.bbs.service.board

import cats.data.Kleisli
import cats.instances.future.*
import io._3ch.common.domain.{BbsSettings, BbsSubjects, BoardId}

import scala.collection.immutable.ListMap
import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class BoardIndexSuite extends munit.FunSuite {
  private val board = BoardId.create("test").toOption.get
  private val settings = BbsSettings(ListMap("BBS_TITLE" -> "test"))
  private val subjects = BbsSubjects(Nil)
  private val env = BoardIndexEnv(
    _ => Future.successful(settings),
    id => Future.successful(id.value),
    _ => Future.successful(subjects)
  )

  test("設定の完了前に全件を要求し、同じ処理を別の環境でも実行できる") {
    val pending = Promise[BbsSettings]()
    val requested = Promise[BoardId]()
    val load = BoardIndex.load(board)
    val first = load.run(env.copy(
      settings = _ => pending.future,
      headText = id => Future.successful(s"first-${id.value}"),
      mergedSubjects = id => {
        requested.success(id)
        Future.successful(subjects)
      }
    ))
    assert(requested.isCompleted)
    for {
      id <- requested.future
      second <- load.run(env)
      _ = assertEquals(id, board)
      _ = assertEquals(second, BoardIndex(settings, "test", subjects))
      _ = pending.success(settings)
      result <- first
    } yield assertEquals(result, BoardIndex(settings, "first-test", subjects))
  }

  test("合成した処理は同じ環境を使い、失敗時は後続を実行しない") {
    val failure = new RuntimeException("head")
    val read = Kleisli[Future, BoardIndexEnv, String](_.headText(board))
    val composed = for {
      index <- BoardIndex.load(board)
      head <- read
    } yield (index.headText, head)
    val failed = BoardIndex.load(board).flatMap(_ => fail("unexpected continuation"))
    for {
      pair <- composed.run(env.copy(headText = _ => Future.successful("fake")))
      error <- failed.run(env.copy(headText = _ => Future.failed(failure))).failed
    } yield {
      assertEquals(pair, ("fake", "fake"))
      assertEquals(error, failure)
    }
  }
}
