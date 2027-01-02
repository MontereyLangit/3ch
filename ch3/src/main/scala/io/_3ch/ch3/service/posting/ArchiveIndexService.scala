package io._3ch.ch3.service.posting

import cats.data.{Kleisli, OptionT}
import cats.instances.future.*
import io._3ch.ch3.model.entity.{Post, Thread}
import io._3ch.ch3.model.posting.ArchiveIndexFile
import io._3ch.ch3.service.posting.ports.ArchiveIndexStore
import io._3ch.ch3.common.model.posting.{ArchiveIndexText, NameField, SettingNote}
import io._3ch.ch3.common.model.{BoardId, ThreadKey}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 過去ログ目次へのスレッドの登録サービス
  *
  * 登録済みのスレッドは足さないので、途中で失敗しても繰り返せる
  */
object ArchiveIndexService {

  /** 同時の更新と競合したときに書き込みを試みる回数 */
  private val Attempts = 3

  /**
    * 依存関係
    *
    * @param store 過去ログ目次の読み書き
    * @param findThread スレッドの取得
    * @param listPosts レス番号順のレスの取得
    * @param nowMillis 現在時刻（Unixミリ秒）の取得
    */
  final case class Dependencies(
      store: ArchiveIndexStore,
      findThread: (BoardId, ThreadKey) => Future[Option[Thread]],
      listPosts: (BoardId, ThreadKey) => Future[Vector[Post]],
      nowMillis: () => Double
  )

  /**
    * 目次に載せるスレッド
    *
    * @param bbs 板ID
    * @param key スレッドキー
    * @param subject 作成者IDを付けたタイトル
    * @param name >>1の名前欄
    * @param shikibetsu >>1の識別子
    * @param message >>1の本文
    */
  final case class Entry(bbs: String, key: String, subject: String, name: String, shikibetsu: String, message: String)

  /**
    * スレッドを目次に載せます
    *
    * 帯の最初のスレッドなら、先に板のスレ帯一覧に帯を載せる
    * 同時の更新と競合したら読み直して繰り返し、書き込めないままならFutureの失敗にする
    *
    * @param store 過去ログ目次の読み書き
    * @param entry 目次に載せるスレッド
    * @param unixtime 目次の更新時刻（Unix秒）
    */
  def add(store: ArchiveIndexStore, entry: Entry, unixtime: String): Future[Unit] = add(store, entry, unixtime, Attempts)

  /**
    * 目次に載っていないスレッドを、保存済みの>>1から載せ直します
    *
    * @param deps 依存関係
    * @return 板IDとスレッドキーから、公開中のスレッドがあったかへのKleisli射
    */
  def repair(deps: Dependencies): Kleisli[Future, (BoardId, ThreadKey), Boolean] = Kleisli { (board, key) =>
    (for {
      _ <- OptionT(deps.findThread(board, key)).filterNot(_.isDeleted)
      first <- OptionT(deps.listPosts(board, key).map(_.headOption))
      subject <- OptionT.fromOption[Future](first.subject)
      entry = Entry(
        board.value,
        key.value.toString,
        subject.value,
        first.name,
        NameField.shikibetsu(first.name).getOrElse(""),
        SettingNote.split(first.message)._1
      )
      _ <- OptionT.liftF(add(deps.store, entry, math.floor(deps.nowMillis() / 1000).toLong.toString))
    } yield ()).isDefined
  }

  private def add(store: ArchiveIndexStore, entry: Entry, unixtime: String, attempts: Int): Future[Unit] = {
    val file = ArchiveIndexFile.ThreadIndex(entry.bbs, entry.key)
    for {
      index <- store.read(file)
      banded <- if (index.isDefined) Future.successful(true) else addBand(store, entry, unixtime)
      written <-
        if (!banded) Future.successful(false)
        else if (index.exists(stored => ArchiveIndexText.listsThread(stored.text, entry.key))) Future.successful(true)
        else store.write(
          file,
          ArchiveIndexText.threadIndex(
            unixtime,
            entry.key,
            entry.subject,
            entry.name,
            entry.shikibetsu,
            entry.message,
            index.map(_.text)
          ),
          index.flatMap(_.etag)
        )
      _ <-
        if (written) Future.unit
        else if (attempts > 1) add(store, entry, unixtime, attempts - 1)
        else Future.failed(new IllegalStateException("過去ログ目次の更新が競合しました"))
    } yield ()
  }

  private def addBand(store: ArchiveIndexStore, entry: Entry, unixtime: String): Future[Boolean] = {
    val file = ArchiveIndexFile.BandList(entry.bbs)
    store.read(file).flatMap { list =>
      if (list.exists(stored => ArchiveIndexText.listsBand(stored.text, entry.key))) Future.successful(true)
      else store.write(file, ArchiveIndexText.bandList(unixtime, entry.key, list.map(_.text)), list.flatMap(_.etag))
    }
  }
}
