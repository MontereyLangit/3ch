package io._3ch.ch3.repository.impl

import io._3ch.ch3.external.cloudflare.WorkerEnv
import io._3ch.ch3.model.auth.AccountIcon

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.typedarray.{ArrayBuffer, Int8Array}

/**
  * アカウントのアイコンのリポジトリ
  *
  * 名前はPHOEBE D1、画像はR2に置く
  */
object AccountIconRepository {
  private def sql(env: WorkerEnv): D1Sql = new D1Sql(env.PHOEBE_DB)

  private def file(name: String): String = s"icons/$name.png"

  /**
    * アカウントのアイコンの名前を取得します
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @return 名前
    */
  def findName(env: WorkerEnv)(accountId: String): Future[Option[String]] =
    sql(env).values[String]("SELECT name FROM account_icons WHERE accounts_id = ?1", accountId).map(_.headOption)

  /**
    * アカウントのアイコンの名前を保存します
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param name 名前
    * @param now 現在時刻（Unixミリ秒）
    */
  def saveName(env: WorkerEnv)(accountId: String, name: String, now: Long): Future[Unit] = sql(env).execute(
    """INSERT INTO account_icons(accounts_id, name, updated_at) VALUES (?1, ?2, ?3)
ON CONFLICT(accounts_id) DO UPDATE SET name = excluded.name, updated_at = excluded.updated_at""",
    accountId,
    name,
    now
  ).map(_ => ())

  /**
    * アカウントのアイコンの名前を削除します
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    */
  def deleteName(env: WorkerEnv)(accountId: String): Future[Unit] =
    sql(env).execute("DELETE FROM account_icons WHERE accounts_id = ?1", accountId).map(_ => ())

  /**
    * 画像を取得します
    *
    * @param env Workersの実行環境
    * @param name 名前
    * @return PNGの内容
    */
  def findImage(env: WorkerEnv)(name: String): Future[Option[ArrayBuffer]] = env.ch3www.get(file(name)).toFuture.flatMap { found =>
    if (found == null) Future.successful(None) else found.arrayBuffer().toFuture.map(Some(_))
  }

  /**
    * 画像を保存します
    *
    * @param env Workersの実行環境
    * @param name 名前
    * @param icon 画像
    */
  def saveImage(env: WorkerEnv)(name: String, icon: AccountIcon): Future[Unit] =
    env.ch3www.put(file(name), new Int8Array(icon.png.toJSArray)).toFuture.map(_ => ())

  /**
    * 画像を削除します
    *
    * @param env Workersの実行環境
    * @param name 名前
    */
  def deleteImage(env: WorkerEnv)(name: String): Future[Unit] = env.ch3www.delete(file(name)).toFuture
}
