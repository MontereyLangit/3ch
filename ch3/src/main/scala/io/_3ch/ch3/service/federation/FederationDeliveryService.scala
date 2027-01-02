package io._3ch.ch3.service.federation

import cats.data.Kleisli

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 予約したActivityの配送サービス
  */
object FederationDeliveryService {

  /** 最初の再試行までの時間（秒） */
  private val InitialDelay = 60

  /** 再試行の間隔の上限（秒）。Queuesの遅延の上限に合わせる */
  private val MaxDelay = 43200

  /**
    * 配送の予約
    *
    * @param activityId Activity ID
    * @param inbox inboxのURL
    * @param attempts 今回を含む試行回数
    */
  final case class Input(activityId: String, inbox: String, attempts: Int)

  /**
    * 配送の結果
    */
  enum Outcome {

    /** 完了（再試行しても成功しない拒否を含む） */
    case Done

    /**
      * 再試行
      *
      * @param delaySeconds 再試行までの時間（秒）
      */
    case Retry(delaySeconds: Int)
  }

  /**
    * 依存関係
    *
    * @param findActivity 予約したActivityの取得（署名するActor URIとJSON）
    * @param submit 署名付きの送信（Actor URI、inboxのURL、JSON）。応答の状態コードを返し、応答が無ければNone
    */
  final case class Dependencies(
      findActivity: String => Future[Option[(String, String)]],
      submit: (String, String, String) => Future[Option[Int]]
  )

  /**
    * Activityを配送します
    *
    * 応答が無い場合と、相手のサーバが混雑か障害を示した場合だけ、間隔を倍にしながら再試行する
    *
    * @param deps 依存関係
    * @return 予約から結果へのKleisli射
    */
  def deliver(deps: Dependencies): Kleisli[Future, Input, Outcome] = Kleisli { input =>
    deps.findActivity(input.activityId).flatMap(_.fold(Future.successful(Outcome.Done)) { (actor, json) =>
      deps.submit(actor, input.inbox, json).map { status =>
        if (status.exists(code => code < 500 && code != 408 && code != 429)) Outcome.Done
        else Outcome.Retry(math.min(MaxDelay.toDouble, InitialDelay * math.pow(2, (input.attempts - 1).toDouble)).toInt)
      }
    })
  }
}
