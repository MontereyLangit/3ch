package io._3ch.ch3.repository.impl

import io._3ch.ch3.external.cloudflare.{QueueSendRequest, WorkerEnv}
import io._3ch.ch3.external.sql.SqlRow
import io._3ch.ch3.model.federation.OutboundActivity
import io._3ch.ch3.util.ActivityEncoder

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/**
  * Activityの配送の予約のリポジトリ
  *
  * JSONはD1に1件だけ置き、Queuesには送信先ごとにActivity IDを入れる（本文が長いとQueuesの上限を超えるため）
  */
object DeliveryRepository {

  /** 1度に送れるメッセージの数 */
  private val BatchSize = 100

  /** 配送するActivityを残す期間（ミリ秒）。再試行が終わるまでの時間より長くする */
  private val Lifetime = 7 * 86400000L

  /**
    * 配送するActivity
    *
    * @param id Activity ID
    * @param actorsId 署名するActor URI
    * @param activityJson JSON
    * @param createdAt 予約した時刻（Unixミリ秒）
    */
  private final case class OutboundRow(id: String, actorsId: String, activityJson: String, createdAt: Long)

  private given SqlRow[OutboundRow] = SqlRow.derived

  /** Queuesに入れるメッセージの本文 */
  private trait DeliveryBody extends js.Object {
    val activityId: String
    val inbox: String
  }

  private def sql(env: WorkerEnv): D1Sql = new D1Sql(env.ACTIVITYPUB_DB)

  /**
    * Activityの配送を予約します
    *
    * 保存期間を過ぎた予約は消す
    *
    * @param env Workersの実行環境
    * @param nowMillis 現在時刻（Unixミリ秒）の取得
    * @param isAllowed 通信してよいURLかの判定
    * @param activity Activity
    * @param inboxes 送信先のinboxのURL
    */
  def enqueue(env: WorkerEnv, nowMillis: () => Long, isAllowed: String => Boolean)(
      activity: OutboundActivity,
      inboxes: Vector[String]
  ): Future[Unit] = {
    val targets = inboxes.distinct.filter(isAllowed)
    if (targets.isEmpty) Future.unit
    else {
      val now = nowMillis()
      for {
        _ <- sql(env).insert(
          "outbound_activities",
          OutboundRow(activity.id, activity.signer, ActivityEncoder.encodeActivity(activity), now),
          suffix = "ON CONFLICT(id) DO UPDATE SET activity_json = excluded.activity_json, created_at = excluded.created_at"
        )
        _ <- targets.grouped(BatchSize).foldLeft(Future.unit) { (sent, group) =>
          sent.flatMap(_ => env.DELIVERY_QUEUE.sendBatch(group.map(message(activity.id, _)).toJSArray).toFuture.map(_ => ()))
        }
        _ <- sql(env).execute("DELETE FROM outbound_activities WHERE created_at < ?1", now - Lifetime)
      } yield ()
    }
  }

  /**
    * 予約したActivityを取得します
    *
    * @param env Workersの実行環境
    * @param id Activity ID
    * @return 署名するActor URIとJSON
    */
  def findActivity(env: WorkerEnv)(id: String): Future[Option[(String, String)]] =
    sql(env).first[OutboundRow]("SELECT id, actors_id, activity_json, created_at FROM outbound_activities WHERE id = ?1", id)
      .map(_.map(row => (row.actorsId, row.activityJson)))

  /**
    * Queuesのメッセージの本文を読みます
    *
    * @param body メッセージの本文
    * @return Activity IDとinboxのURL
    */
  def readMessage(body: js.Any): (String, String) = {
    val message = body.asInstanceOf[DeliveryBody]
    (message.activityId, message.inbox)
  }

  private def message(id: String, url: String): QueueSendRequest = new QueueSendRequest {
    val body: js.Any = new DeliveryBody {
      val activityId: String = id
      val inbox: String = url
    }
  }
}
