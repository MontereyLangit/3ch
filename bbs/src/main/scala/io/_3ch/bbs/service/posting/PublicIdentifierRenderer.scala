package io._3ch.bbs.service.posting

import io._3ch.bbs.service.posting.ports.Hasher
import io._3ch.common.domain.BoardId
import io._3ch.common.domain.identity.{
  IdentifierAxes, IdentifierAxis, IdentifierDerivation, IdentifierPeriod, IdentifierPolicy, PosterIdentity, PublicIdentifier,
  PublicIdentifierFormat, SlipMode
}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 公開識別子の描画の入力
  *
  * @param asn 投稿元の AS 番号
  * @param region 投稿元の都道府県
  * @param axes 端末の 5 軸。スリップに端末の部品が無い方式では使わない
  * @param lv 投稿者の Lv
  * @param poster 投稿者の分類
  * @param monazilla 専ブラからの投稿か
  */
final case class IdentifierSubject(
    asn: String,
    region: String,
    axes: IdentifierAxes,
    lv: Int,
    poster: PosterIdentity,
    monazilla: Boolean
)

/**
  * 鍵付きの公開識別子の描画
  *
  * @param hasher ハッシュ
  * @param key 識別子用の鍵
  */
final class PublicIdentifierRenderer(hasher: Hasher, key: String) {

  /**
    * BBS_SLIP の板の公開識別子を描画します
    *
    * 名前欄の部品は日替わり、末尾は日本時間の暦月、コアは更新周期ごとに変わる
    * ハッシュに失敗した場合は Future の失敗
    *
    * @param policy 識別子の実効設定
    * @param board 板ID
    * @param unixtime 投稿時刻の秒
    * @param subject 投稿者の属性
    * @return 公開識別子
    */
  def render(policy: IdentifierPolicy, board: BoardId, unixtime: Long, subject: IdentifierSubject): Future[PublicIdentifier] = {
    def derive(attribute: String, period: IdentifierPeriod, value: String): Future[String] = {
      hasher.hmacSha256Hex(key, IdentifierDerivation.message(attribute, board, period, value))
    }
    val day = IdentifierPeriod.dayOf(unixtime)
    val month = IdentifierPeriod.monthOf(unixtime)

    def token(attribute: String, values: Seq[String], length: Int, missing: String): Future[String] = {
      if (values.forall(_.isEmpty)) {
        Future.successful(missing)
      } else {
        derive(attribute, day, values.mkString("|")).map(IdentifierDerivation.base64(_, length))
      }
    }

    def name: Future[String] = {
      val nickname = policy.nicknames match {
        case None       => Future.successful(PublicIdentifierFormat.DefaultName)
        case Some(pool) => derive("nickname", day, subject.asn).map(hex => pool.pick(IdentifierDerivation.index(hex)))
      }
      nickname.map(_ + PublicIdentifierFormat.marker(subject.monazilla))
    }

    def sixteen: Future[String] = {
      for {
        region <- token("region", Seq(subject.region), 2, "")
        axes <- Future.traverse(IdentifierAxis.values.toSeq) { axis =>
          token("axis-" + axis.code, Seq(subject.axes.value(axis)), 3, IdentifierAxes.Missing)
        }
      } yield PublicIdentifierFormat.sixteen(region, axes, subject.lv)
    }

    def compact: Future[String] = {
      def values(axes: IdentifierAxis*): Seq[String] = axes.map(subject.axes.value)
      for {
        asn <- token("compact-asn", Seq(subject.asn), 2, "00")
        region <- token("compact-region", Seq(subject.region), 2, "00")
        environment <- token("compact-dev-env", values(IdentifierAxis.E, IdentifierAxis.G), 2, "00")
        software <- token("compact-dev-soft", values(IdentifierAxis.F, IdentifierAxis.Z, IdentifierAxis.X), 2, "00")
      } yield s"$asn$region-$environment$software"
    }

    val slip = policy.mode match {
      case SlipMode.Off | SlipMode.Checked => Future.successful("")
      case SlipMode.Vvv                    => name.flatMap(n => sixteen.map(body => s"$n $body"))
      case SlipMode.Vvvvv                  => name.flatMap(n => compact.map(body => s"$n $body"))
    }

    def monthly(attribute: String, value: String): Future[String] =
      derive(attribute, month, value).map(IdentifierDerivation.base62(_, 1))

    val suffix = policy.mode.suffixLength match {
      case 0 => Future.successful("")
      case 1 => monthly("suffix-ar", subject.asn + "|" + subject.region)
      case _ => monthly("suffix-a", subject.asn).flatMap(a => monthly("suffix-r", subject.region).map(a + _))
    }

    val core = subject.poster match {
      case PosterIdentity.Account(source) if policy.idVisible =>
        derive("core", IdentifierPeriod.resetOf(unixtime, policy.resetSeconds), source)
          .map(hex => Some(IdentifierDerivation.base62(hex, PublicIdentifierFormat.CoreLength)))
      case _ => Future.successful(None)
    }

    for {
      slipText <- slip
      suffixText <- suffix
      coreText <- core
    } yield PublicIdentifier(
      slipText,
      Option.when(policy.idVisible || suffixText.nonEmpty)(PublicIdentifierFormat.id(coreText, suffixText))
    )
  }
}
