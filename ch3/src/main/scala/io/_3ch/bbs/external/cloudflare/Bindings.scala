package io._3ch.bbs.external.cloudflare

import io._3ch.bbs.external.web.{Request, Response}
import scala.scalajs.js
import scala.scalajs.js.annotation.JSImport

/**
  * Durable Objectの基底クラス
  *
  * このファイルには Cloudflare Workers / DO / R2 / KV の手書きfacadeを置く
  *
  * @param ctx Durable Objectの状態
  * @param env Workersの実行環境
  */
@js.native
@JSImport("cloudflare:workers", "DurableObject")
class DurableObject(ctx: js.Any, env: js.Any) extends js.Object

/**
  * Durable Objectのストレージ
  */
@js.native
trait DurableObjectStorage extends js.Object {

  /**
    * SQLite ストレージ
    *
    * `new_sqlite_classes` で作った DO だけで使える
    */
  val sql: SqlStorage = js.native

  /**
    * コールバックを1つのトランザクションで実行します
    *
    * コールバックが例外を投げるとロールバックする
    *
    * @param callback 実行する処理
    * @return コールバックの戻り値
    */
  def transactionSync[T](callback: js.Function0[T]): T = js.native

  /**
    * 次に `alarm()` を呼ぶ時刻（Unix ミリ秒）を取得します
    *
    * 未設定なら null
    *
    * @return Promise(時刻)
    */
  def getAlarm(): js.Promise[Double | Null] = js.native

  /**
    * `alarm()` を呼ぶ時刻を設定します
    *
    * @param scheduledTime 時刻（Unix ミリ秒）
    */
  def setAlarm(scheduledTime: Double): js.Promise[Unit] = js.native
}

/**
  * Durable ObjectのID
  */
@js.native
trait DurableObjectId extends js.Object

/**
  * Durable Objectの状態
  */
@js.native
trait DurableObjectState extends js.Object {

  /** Durable Objectのストレージ */
  val storage: DurableObjectStorage = js.native
}

/**
  * Durable ObjectのRPCスタブの基底型
  */
@js.native
trait DurableObjectStub extends js.Object

/**
  * DOのNamespace
  *
  * `S` はそのDOのRPCスタブ（`BoardV2DoStub` 等）
  * スタブはDOクラスの公開メソッドから `bbs` のコンパイル時に生成する（docs/durable-object-stubs.md）
  */
@js.native
trait DurableObjectNamespace[S <: DurableObjectStub] extends js.Object {

  /**
    * 名前からIDを作ります
    *
    * @param name 名前
    * @return ID
    */
  def idFromName(name: String): DurableObjectId = js.native

  /**
    * IDに対応するRPCスタブを取得します
    *
    * @param id ID
    * @return RPCスタブ
    */
  def get(id: DurableObjectId): S = js.native
}

/**
  * R2のオブジェクト
  *
  * 存在しないキーでは `null` になるので、`js.UndefOr` にしないこと
  */
@js.native
trait R2ObjectBody extends js.Object {

  /**
    * 本文を文字列で読みます
    *
    * @return Promise(本文)
    */
  def text(): js.Promise[String] = js.native

  /**
    * 本文をバイト列で読みます
    *
    * @return Promise(本文)
    */
  def arrayBuffer(): js.Promise[js.typedarray.ArrayBuffer] = js.native
}

/**
  * R2バケット
  */
@js.native
trait R2Bucket extends js.Object {

  /**
    * オブジェクトを取得します
    *
    * @param key キー
    * @return Promise(オブジェクト)
    */
  def get(key: String): js.Promise[R2ObjectBody] = js.native

  /**
    * オブジェクトを書き込みます
    *
    * @param key キー
    * @param value 内容
    * @return Promise(書き込みの結果)
    */
  def put(key: String, value: js.Any): js.Promise[js.Any] = js.native

  /**
    * オブジェクトを削除します
    *
    * @param key キー
    */
  def delete(key: String): js.Promise[Unit] = js.native
}

/**
  * KV Namespaceのfacade
  *
  * バインディング名は `wrangler.jsonc` の `kv_namespaces` を参照
  */
@js.native
trait KVNamespace extends js.Object {

  /**
    * 値を取得します
    *
    * @param key キー
    * @return Promise(値)
    */
  def get(key: String): js.Promise[js.UndefOr[String]] = js.native

  /**
    * 値を書き込みます
    *
    * @param key キー
    * @param value 値
    */
  def put(key: String, value: String): js.Promise[Unit] = js.native

  /**
    * 値を削除します
    *
    * @param key キー
    */
  def delete(key: String): js.Promise[Unit] = js.native
}

/**
  * Workers Static Assetsのバインディング（`env.ASSETS`）
  *
  * 3chiko.html の配信に使う（LegacyFrontendHandler を参照）
  */
@js.native
trait Fetcher extends js.Object {

  /**
    * アセットを取得します
    *
    * @param request リクエスト
    * @return Promise(レスポンス)
    */
  def fetch(request: Request): js.Promise[Response] = js.native
}

/**
  * Queuesに送るメッセージ
  */
trait QueueSendRequest extends js.Object {

  /** メッセージの本文 */
  val body: js.Any
}

/**
  * Queuesの送信側のバインディング
  */
@js.native
trait QueueProducer extends js.Object {

  /**
    * メッセージをまとめて送ります
    *
    * @param messages メッセージ（100件まで）
    * @return Promise(送信の完了)
    */
  def sendBatch(messages: js.Array[QueueSendRequest]): js.Promise[js.Any] = js.native
}

/**
  * Queuesから受け取ったメッセージ
  */
@js.native
trait QueueMessage extends js.Object {

  /** メッセージの本文 */
  val body: js.Any = js.native

  /** 今回を含む配信の回数 */
  val attempts: Int = js.native

  /** 処理済みにします */
  def ack(): Unit = js.native

  /**
    * 再配信を求めます
    *
    * @param options 再配信までの時間（delaySeconds）
    */
  def retry(options: js.Object): Unit = js.native
}

/**
  * Queuesから受け取ったメッセージのまとまり
  */
@js.native
trait QueueBatch extends js.Object {

  /** メッセージ */
  val messages: js.Array[QueueMessage] = js.native
}

/**
  * Workersのバインディング一式
  *
  * `env.THREAD_DO` などへ型付きでアクセスするためのキャスト先
  */
@js.native
trait WorkerEnv extends js.Object {

  /** スレッドのSQLite形式のDO（docs/bd/BBS.md） */
  val THREAD_DO: DurableObjectNamespace[ThreadV2DoStub] = js.native

  /** 板のSQLite形式のDO（docs/bd/BBS.md） */
  val BOARD_DO: DurableObjectNamespace[BoardV2DoStub] = js.native

  /** アカウントのSQLite形式のDO（docs/bd/PHOEBE.md） */
  val ACCOUNT_DO: DurableObjectNamespace[AccountV2DoStub] = js.native

  /** 板とスレッド一覧のD1（docs/bd/DDL.sql） */
  val BBS_DB: D1Database = js.native

  /** アカウントのD1（docs/bd/DDL.sql） */
  val PHOEBE_DB: D1Database = js.native

  /** ActivityPubのD1（docs/bd/DDL.sql） */
  val ACTIVITYPUB_DB: D1Database = js.native

  /** 記録のD1（docs/bd/DDL.sql） */
  val LOGGING_DB: D1Database = js.native

  /** ActivityPubの配送のQueue */
  val DELIVERY_QUEUE: QueueProducer = js.native

  /**
    * ActivityPubのURIに使うオリジン（例: https://3ch.io）
    *
    * 未設定なら連合しない
    * 一度公開した後に変えると、別のサイトのActorとして扱われる
    */
  val ACTIVITYPUB_ORIGIN: js.UndefOr[String] = js.native

  /** 静的ファイル、過去ログの索引、規制ルールを置くR2バケット */
  val ch3www: R2Bucket = js.native

  /**
    * 焼規制の解除時刻を持つKV
    *
    * 未設定なら焼規制を照会しない
    */
  val POSTING_BANS: js.UndefOr[KVNamespace] = js.native

  /** キャップと、月ごとに生成したソルトのKV */
  val CAP: KVNamespace = js.native

  /** Workers Static Assetsのバインディング */
  val ASSETS: Fetcher = js.native

  /**
    * 板 top の画像アップロード用の imgur Client-ID
    *
    * 未設定のときは、アップロード欄を出さない
    */
  val IMGUR_CLIENT_ID: js.UndefOr[String] = js.native

  /** 投稿者の照合値に混ぜるソルト（wrangler.jsonc の vars） */
  val salt: js.Any = js.native

  /**
    * 認証の資格情報の暗号化に使う秘密鍵（secret）
    *
    * 未設定か32文字未満なら認証を使えない
    */
  val AUTH_SECRET: js.UndefOr[String] = js.native

  /** Turnstileのサイトキー（公開してよい値） */
  val TURNSTILE_SITE_KEY: js.UndefOr[String] = js.native

  /**
    * Turnstileのサーバー検証用の秘密鍵（secret）
    *
    * 未設定ならClient-ID認証とメール認証を使えない
    */
  val TURNSTILE_SECRET_KEY: js.UndefOr[String] = js.native

  /** GoogleのOAuthクライアントID */
  val GOOGLE_CLIENT_ID: js.UndefOr[String] = js.native

  /**
    * GoogleのOAuthクライアントシークレット（secret）
    *
    * GOOGLE_CLIENT_IDとそろっているときだけGoogleを使える
    */
  val GOOGLE_CLIENT_SECRET: js.UndefOr[String] = js.native

  /** ログインを受け付けるMisskeyのホスト名（コンマ区切り） */
  val MISSKEY_HOSTS: js.UndefOr[String] = js.native

  /**
    * メールを送るWorkerへのService binding
    *
    * 未設定ならメール認証を使えない
    */
  val MAIL_SENDER: js.UndefOr[MailSenderBinding] = js.native
}

/**
  * メールを送るWorkerのRPC
  */
@js.native
trait MailSenderBinding extends js.Object {

  /**
    * メールを1通送ります
    *
    * 送れなければPromiseの失敗
    *
    * @param message 送るメール
    */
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
