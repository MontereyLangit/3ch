package io._3ch.bbs.service.posting

import io._3ch.bbs.service.posting.ports.Hasher
import io._3ch.common.model.BbsSettings
import io._3ch.common.model.identity.{AsnNickname, IdPeriod, SlipMode}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * 公開するIDと識別子の生成
  *
  * 表示方式はBBS_IDとBBS_SLIPで決める（docs/bd/BBS.md）
  * IPアドレスは総当たりで逆算されうるため使わない
  */
object PosterIdentityService {

  /**
    * IDの元にする内部の値
    *
    * @param kind 種類。同じ値でも種類が違えば別のIDになる
    */
  enum Source(val kind: String) {

    /** 認証済みの投稿者の内部アカウントID */
    case Account(id: String) extends Source("account")

    /** 未認証の投稿者のセッションID */
    case Session(id: String) extends Source("session")

    /** 内部の値 */
    def id: String
  }

  /**
    * 生成に使う投稿者の情報
    *
    * @param board 板ID
    * @param epochSeconds 投稿日時（Unix秒）
    * @param source IDの元にする、アカウントかセッション（セッションの無い投稿は認証で拒否するため、通常は必ずある）
    * @param registered ユーザーIDを登録したアカウントかどうか
    * @param asn 自律システム番号
    * @param country 国
    * @param region 地域
    * @param userAgent User-Agent
    * @param monazilla 専用ブラウザかどうか
    */
  final case class Input(
      board: String,
      epochSeconds: Long,
      source: Option[Source],
      registered: Boolean,
      asn: String,
      country: String,
      region: String,
      userAgent: String,
      monazilla: Boolean
  )

  /**
    * 公開するIDと識別子
    *
    * @param id 日付の後に出すIDと末尾（どちらも出さなければ空文字列）
    * @param slip 名前欄の括弧に入れる識別子（出さなければ空文字列）
    */
  final case class PublicIdentity(id: String, slip: String)

  /** スマートフォンのUser-Agent */
  private val Mobile = "(?i).*(?:android|iphone|ipad|ipod).*"

  /**
    * IDと識別子を生成します
    *
    * どの値も、用途・板・期間ごとに分けた鍵付きハッシュで作り、互いに照合できないようにする
    *
    * @param hasher ハッシュ
    * @param salt 秘密の値
    * @param board 板設定
    * @param effective スレ設定で上書きした設定
    * @param input 投稿者の情報
    * @return 公開するIDと識別子
    */
  def derive(hasher: Hasher, salt: String, board: BbsSettings, effective: BbsSettings, input: Input): Future[PublicIdentity] = {
    def digest(purpose: String, period: String, values: String*): Future[String] = {
      val message = (Seq("poster-identity:v1", purpose, input.board, period) ++ values).map(value => s"${value.length}:$value").mkString
      hasher.sha256Hex(salt + message).flatMap(inner => hasher.sha256Hex(salt + inner))
    }
    def token(length: Int, purpose: String, period: String, values: String*): Future[String] =
      if (length == 0) Future.successful("")
      else digest(purpose, period, values*).flatMap(hasher.sha1Base64).map(_.take(length))
    val mode = SlipMode.from(effective)
    val day = IdPeriod.window(input.epochSeconds, 1).toString
    // 末尾は日本時間の暦月ごとに変える
    val month = new js.Date((input.epochSeconds + 32400d) * 1000).toISOString().take(7)
    val area = Seq(input.country, input.region)
    val hashed = IdPeriod.days(effective).zip(input.source).fold(Future.successful("")) { (days, source) =>
      token(8, "id", s"$days:${IdPeriod.window(input.epochSeconds, days)}", source.kind, source.id).map("ID:" + _)
    }
    def nickname: Future[String] = {
      val number = input.asn.toLongOption.getOrElse(0L)
      digest("nickname", day, AsnNickname.input(input.board, input.epochSeconds, number)).map { value =>
        val name = AsnNickname.select(
          AsnNickname.resolve(board, Some(effective)),
          value.take(8).toList.foldLeft(0)((acc, c) =>
            acc * 16 + Character.digit(c, 16)
          )
        )
        name + (if (!input.monazilla) "" else if (input.userAgent.matches(Mobile)) "WW" else "W")
      }
    }
    val slip = mode match {
      case SlipMode.Hidden | SlipMode.Checked | SlipMode.Verbose => Future.successful("")
      case SlipMode.Vvv if input.registered                      => nickname
      case SlipMode.Vvv                                          =>
        for {
          name <- nickname
          network <- token(2, "slip-network", day, (input.asn +: area)*)
          device <- digest("slip-device", day, input.userAgent)
        } yield s"$name $network-${device.take(16)}"
      case SlipMode.Vvvv  => nickname.map(name => s"$name AS${input.asn} ${input.region}")
      case SlipMode.Vvvvv =>
        for {
          name <- nickname
          network <- token(2, "korokoro-asn", day, input.asn)
          region <- token(2, "korokoro-region", day, area*)
          device <- token(4, "korokoro-device", day, input.userAgent)
        } yield s"$name $network$region-$device"
    }
    for {
      id <- hashed
      asn <- token(mode.tailLength.min(1), "tail-asn", month, input.asn)
      region <- token(mode.tailLength - mode.tailLength.min(1), "tail-region", month, area*)
      name <- slip
    } yield PublicIdentity(id + asn + region, name)
  }
}
