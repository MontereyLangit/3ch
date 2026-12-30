package io._3ch.bbs.repository.impl

import io._3ch.bbs.model.posting.{ArchiveIndexFile, StoredIndex}
import io._3ch.bbs.`do`.DurableTestKit
import munit.FunSuite

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class ArchiveIndexRepositorySuite extends FunSuite {
  private val index = ArchiveIndexFile.ThreadIndex("sample", "1700000000")
  private val indexPath = "sample/thread/1700/subject.txt"

  test("読込は本文と ETag を返し、無ければ None") {
    val env = DurableTestKit.newEnv()
    env.putR2Raw("sample/thread/subject.txt", "本文", "etag-a")
    for {
      found <- ArchiveIndexRepository.find(env.worker)(ArchiveIndexFile.BandList("sample"))
      missing <- ArchiveIndexRepository.find(env.worker)(index)
    } yield {
      assertEquals(found, Some(StoredIndex("本文", Some("etag-a"))))
      assertEquals(missing, None)
    }
  }

  test("ETag が一致すれば書き、競合すれば書かずに false") {
    val env = DurableTestKit.newEnv()
    env.putR2Raw(indexPath, "old", "etag-1")
    for {
      conflict <- ArchiveIndexRepository.save(env.worker)(index, "lost", Some("etag-stale"))
      _ = assertEquals((conflict, env.r2Text(indexPath)), (false, Some("old")))
      written <- ArchiveIndexRepository.save(env.worker)(index, "new", Some("etag-1"))
      _ = assertEquals((written, env.r2Text(indexPath)), (true, Some("new")))
    } yield ()
  }

  test("ETag が無いか空なら doesNotExist だけを付け、R2 はこれを解さないので既存でも書く（KB-25）") {
    val env = DurableTestKit.newEnv()
    env.putR2Raw(indexPath, "old", "etag-1")
    for {
      overwritten <- ArchiveIndexRepository.save(env.worker)(index, "new", None)
      _ = assertEquals((overwritten, env.r2Text(indexPath)), (true, Some("new")))
      empty <- ArchiveIndexRepository.save(env.worker)(index, "again", Some(""))
      _ = assertEquals((empty, env.r2Text(indexPath)), (true, Some("again")))
    } yield ()
  }

  test("headline.txt は ETag が一致するときだけ書き、競合は失敗にしない") {
    val env = DurableTestKit.newEnv()
    env.putR2Raw("headline.txt", "old", "etag-h")
    for {
      _ <- ArchiveIndexRepository.saveHeadline(env.worker)("lost", Some("etag-stale"))
      _ = assertEquals(env.r2Text("headline.txt"), Some("old"))
      _ <- ArchiveIndexRepository.saveHeadline(env.worker)("new", Some("etag-h"))
      _ = assertEquals(env.r2Text("headline.txt"), Some("new"))
      _ <- ArchiveIndexRepository.saveHeadline(env.worker)("unconditional", None)
      found <- ArchiveIndexRepository.findHeadline(env.worker)()
    } yield assertEquals(found.map(_.text), Some("unconditional"))
  }
}
