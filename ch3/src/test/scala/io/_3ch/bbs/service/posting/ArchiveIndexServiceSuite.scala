package io._3ch.bbs.service.posting

import io._3ch.bbs.di.ServiceDependencies
import io._3ch.bbs.`do`.DurableTestKit

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class ArchiveIndexServiceSuite extends munit.FunSuite {
  private val board = DurableTestKit.boardId("sample")

  test("載っていないスレッドを保存済みの>>1から載せ、繰り返しても重複させない") {
    val env = DurableTestKit.newEnv()
    def repair(key: String): Future[Boolean] =
      ArchiveIndexService.repair(ServiceDependencies.archiveIndex(env.worker)).run((board, DurableTestKit.threadKey(key)))
    def lines(file: String): List[String] = env.r2Text(file).fold(List.empty[String])(_.linesIterator.drop(1).toList)
    val name = "名無し </b>(ﾜｯﾁｮｲ ab-cd)<b>"
    for {
      _ <- env.putThread("sample", "1700000000", "題名 [id]", s"$name<><>日付<> 本文 <>題名 [id]\n")
      _ <- env.putThread("sample", "1700000001", "次", "名無し<><>日付<> 二 <>次\n")
      first <- repair("1700000000")
      _ <- repair("1700000000")
      _ <- repair("1700000001")
      missing <- repair("1700000009")
    } yield {
      assertEquals((first, missing), (true, false))
      assertEquals(lines("sample/thread/subject.txt"), List("1700<>1700000000"))
      assertEquals(
        lines("sample/thread/1700/subject.txt"),
        List("1700000001<>次<>名無し<><><>二", s"1700000000<>題名 [id]<>$name<>ﾜｯﾁｮｲ ab-cd<><>本文")
      )
    }
  }
}
