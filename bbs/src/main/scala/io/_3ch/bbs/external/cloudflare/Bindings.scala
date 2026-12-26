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
  def get[T](key: String): js.Promise[js.UndefOr[T]] = js.native
  def put[T](key: String, value: T): js.Promise[Unit] = js.native
  def delete(key: String): js.Promise[Boolean] = js.native

  /** 複数のキーをまとめて扱う版 */
  def get(keys: js.Array[String]): js.Promise[js.Map[String, js.Any]] = js.native
  def put(entries: js.Dictionary[js.Any]): js.Promise[Unit] = js.native

  /** すべてのキーと値を返す。件数の少ない索引でだけ使う */
  def list(): js.Promise[js.Map[String, js.Any]] = js.native
}

@js.native
trait DurableObjectId extends js.Object {
  val name: js.UndefOr[String] = js.native
}

@js.native
trait DurableObjectState extends js.Object {
  val id: DurableObjectId = js.native
  val storage: DurableObjectStorage = js.native

  /** コールバックが終わるまで、同じ DO への他の処理をブロックする */
  def blockConcurrencyWhile[T](callback: js.Function0[js.Promise[T]]): js.Promise[T] = js.native
}

@js.native
trait DurableObjectStub extends js.Object

/**
 * DO の Namespace。`S` はその DO の RPC スタブ（`BoardDoStub` 等。DO クラスの公開メソッドから
 * `bbs` のコンパイル時に生成される。docs/durable-object-stubs.md）。
 */
@js.native
trait DurableObjectNamespace[S <: DurableObjectStub] extends js.Object {
  def idFromName(name: String): DurableObjectId = js.native
  def get(id: DurableObjectId): S = js.native
}

/**
 * `Thread.inspect` / `receiveMove` が返す、管理画面向けの一括状態
 * 実体は `Object.fromEntries(map)` で
 * 組み立てたプレーンオブジェクトなので、キーが存在しないフィールドは（`undefined` ではなく）
 * プロパティ自体が無い。`js.UndefOr` はどちらの場合も未定義として扱えるので、これで足りる。
 */
@js.native
trait ThreadInspectResult extends js.Object {
  val dat: js.UndefOr[String] = js.native
  val log: js.UndefOr[String] = js.native
  val legacyLog: js.UndefOr[String] = js.native
  val settings: js.UndefOr[String] = js.native
  val hidden: js.UndefOr[Boolean] = js.native
  val stopped: js.UndefOr[Boolean] = js.native
  val movedTo: js.UndefOr[String] = js.native
  val movingTo: js.UndefOr[String] = js.native
  val importedFrom: js.UndefOr[String] = js.native
}

/** `Thread.addRes` の結果。count は確定したレス番号（吸い込みなら採番する予定の番号）、observed は試行モードで記録だけした判定のコード、sage はスレを上げなかったか */
@js.native
trait ThreadAddResult extends js.Object {
  val count: Int = js.native
  val swallowed: Boolean = js.native
  val observed: js.Array[String] = js.native
  val sage: Boolean = js.native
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

/** メールを送る service binding。send({to, subject, text}) を RPC で呼ぶ */
@js.native
trait MailBinding extends js.Object {
  def send(message: js.Object): js.Promise[js.Any] = js.native
}

/** Workers バインディング一式。`env.THREAD_DO` などへ型付きでアクセスするためのキャスト先 */
@js.native
trait WorkerEnv extends js.Object {

  /** v5 `thread.js` / `board.js` を移植した分のバインディング（`wrangler.jsonc` を参照） */
  val THREAD_DO: DurableObjectNamespace[ThreadDoStub] = js.native
  val BOARD_DO: DurableObjectNamespace[BoardDoStub] = js.native

  /** アカウント本体、一意索引、認証回数の記録 */
  val ACCOUNT_DO: DurableObjectNamespace[AccountDoStub] = js.native
  val ACCOUNT_INDEX_DO: DurableObjectNamespace[AccountIndexDoStub] = js.native
  val AUTH_RATE_DO: DurableObjectNamespace[AuthRateDoStub] = js.native
  val ch3www: R2Bucket = js.native
  val CAP: KVNamespace = js.native
  val ASSETS: Fetcher = js.native

  /** 板 top の画像アップロード用の imgur Client-ID。未設定のときは、アップロード欄を出さない */
  val IMGUR_CLIENT_ID: js.UndefOr[String] = js.native

  /** セッションと認証用索引の署名鍵 */
  val AUTH_SECRET: js.UndefOr[String] = js.native

  /** Turnstile のサーバ検証鍵と公開サイトキー */
  val TURNSTILE_SECRET_KEY: js.UndefOr[String] = js.native
  val TURNSTILE_SITE_KEY: js.UndefOr[String] = js.native

  /** Google ログインのクライアント ID と秘密。どちらかが欠けているときは、Google ログインを出さない */
  val GOOGLE_CLIENT_ID: js.UndefOr[String] = js.native
  val GOOGLE_CLIENT_SECRET: js.UndefOr[String] = js.native

  /** 確認メール・再設定メールの送信先。無いときは、メール機能を「準備中」にする */
  val MAIL_SENDER: js.UndefOr[MailBinding] = js.native

  /** 現在の法的投稿確認の版 */
  val AGREEMENT_VERSION: js.UndefOr[String] = js.native

  /** 投稿者の照合値に混ぜるソルト（wrangler.jsonc の vars） */
  val salt: js.Any = js.native
}
