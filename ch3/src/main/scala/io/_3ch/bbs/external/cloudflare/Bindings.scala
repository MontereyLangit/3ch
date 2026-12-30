package io._3ch.bbs.external.cloudflare

import io._3ch.bbs.external.web.{Request, Response}
import scala.scalajs.js
import scala.scalajs.js.annotation.JSImport

/** Cloudflare Workers / DO / R2 / KV の手書きfacade */
@js.native
@JSImport("cloudflare:workers", "DurableObject")
class DurableObject(ctx: js.Any, env: js.Any) extends js.Object

@js.native
trait DurableObjectStorage extends js.Object {

  /** SQLite ストレージ。`new_sqlite_classes` で作った DO だけで使える */
  val sql: SqlStorage = js.native

  /** コールバックを1つのトランザクションで実行する。例外を投げるとロールバックする */
  def transactionSync[T](callback: js.Function0[T]): T = js.native

  /** 次に `alarm()` を呼ぶ時刻（Unix ミリ秒）。未設定なら null */
  def getAlarm(): js.Promise[Double | Null] = js.native
  def setAlarm(scheduledTime: Double): js.Promise[Unit] = js.native
}

@js.native
trait DurableObjectId extends js.Object

@js.native
trait DurableObjectState extends js.Object {
  val storage: DurableObjectStorage = js.native
}

@js.native
trait DurableObjectStub extends js.Object

/**
 * DO の Namespace。`S` はその DO の RPC スタブ（`BoardV2DoStub` 等。DO クラスの公開メソッドから
 * `bbs` のコンパイル時に生成される。docs/durable-object-stubs.md）。
 */
@js.native
trait DurableObjectNamespace[S <: DurableObjectStub] extends js.Object {
  def idFromName(name: String): DurableObjectId = js.native
  def get(id: DurableObjectId): S = js.native
}

/** 
 * R2 オブジェクト
 * 存在しないキーでは `null` になるので、`js.UndefOr` にしないこと
 */
@js.native
trait R2ObjectBody extends js.Object {
  def text(): js.Promise[String] = js.native
  def arrayBuffer(): js.Promise[js.typedarray.ArrayBuffer] = js.native
}

@js.native
trait R2Bucket extends js.Object {
  def get(key: String): js.Promise[R2ObjectBody] = js.native
  def put(key: String, value: js.Any): js.Promise[js.Any] = js.native
}

/**
 * KV Namespace の facade（追加分）。実際のバインディング名は `wrangler.jsonc` の
 * `kv_namespaces` を参照（`CAP`）。
 */
@js.native
trait KVNamespace extends js.Object {
  def get(key: String): js.Promise[js.UndefOr[String]] = js.native
  def put(key: String, value: String): js.Promise[Unit] = js.native
  def delete(key: String): js.Promise[Unit] = js.native
}

/** Workers Static Assets バインディング（`env.ASSETS`）。3chiko.html の配信に使う（LegacyFrontend を参照） */
@js.native
trait Fetcher extends js.Object {
  def fetch(request: Request): js.Promise[Response] = js.native
}

/**
  * Workersのバインディング一式
  *
  * `env.THREAD_DO` などへ型付きでアクセスするためのキャスト先
  */
@js.native
trait WorkerEnv extends js.Object {

  /** SQLite 形式の DO（docs/bd/BBS.md・PHOEBE.md） */
  val THREAD_DO: DurableObjectNamespace[ThreadV2DoStub] = js.native
  val BOARD_DO: DurableObjectNamespace[BoardV2DoStub] = js.native
  val ACCOUNT_DO: DurableObjectNamespace[AccountV2DoStub] = js.native

  /** D1（docs/bd/DDL.sql） */
  val BBS_DB: D1Database = js.native
  val PHOEBE_DB: D1Database = js.native
  val ACTIVITYPUB_DB: D1Database = js.native
  val LOGGING_DB: D1Database = js.native

  val ch3www: R2Bucket = js.native
  val POSTING_BANS: js.UndefOr[KVNamespace] = js.native
  val CAP: KVNamespace = js.native
  val ASSETS: Fetcher = js.native

  /** 板 top の画像アップロード用の imgur Client-ID。未設定のときは、アップロード欄を出さない */
  val IMGUR_CLIENT_ID: js.UndefOr[String] = js.native

  /** 投稿者の照合値に混ぜるソルト（wrangler.jsonc の vars） */
  val salt: js.Any = js.native

  /** 認証の資格情報の暗号化に使う秘密鍵（secret）。未設定か32文字未満なら認証を使えない */
  val AUTH_SECRET: js.UndefOr[String] = js.native

  /** Turnstileのサイトキー（公開してよい値） */
  val TURNSTILE_SITE_KEY: js.UndefOr[String] = js.native

  /** Turnstileのサーバー検証用の秘密鍵（secret）。未設定ならClient-ID認証とメール認証を使えない */
  val TURNSTILE_SECRET_KEY: js.UndefOr[String] = js.native

  /** GoogleのOAuthクライアントID */
  val GOOGLE_CLIENT_ID: js.UndefOr[String] = js.native

  /** GoogleのOAuthクライアントシークレット（secret）。GOOGLE_CLIENT_IDとそろっているときだけGoogleを使える */
  val GOOGLE_CLIENT_SECRET: js.UndefOr[String] = js.native

  /** ログインを受け付けるMisskeyのホスト名（コンマ区切り） */
  val MISSKEY_HOSTS: js.UndefOr[String] = js.native

  /** メールを送るWorkerへのService binding。未設定ならメール認証を使えない */
  val MAIL_SENDER: js.UndefOr[MailSenderBinding] = js.native
}

/**
  * メールを送るWorkerのRPC
  */
@js.native
trait MailSenderBinding extends js.Object {

  /** メールを1通送る。送れなければPromiseの失敗 */
  def send(message: MailMessage): js.Promise[js.Any] = js.native
}

/**
  * 送るメール
  */
trait MailMessage extends js.Object {

  /** 宛先 */
  val to: String

  /** 件名 */
  val subject: String

  /** 本文 */
  val text: String
}
