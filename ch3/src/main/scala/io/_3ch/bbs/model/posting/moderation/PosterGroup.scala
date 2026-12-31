package io._3ch.bbs.model.posting.moderation

import io._3ch.bbs.model.entity.{RecentPoster, RegulationRecord}

/**
  * 広域規制で一致した項目
  */
enum PosterGroupMatch {

  /** 回線（ASNか都道府県） */
  case Network

  /** 端末情報だけ */
  case Device
}

/**
  * 広域規制で同じグループとみなす投稿者の情報
  *
  * スレ立て規制（BBS_THREAD_TATESUGI）とSMB48の補助規制で照合する
  *
  * @param asn 自律システム番号
  * @param region 都道府県（海外はすべて同じ値）
  * @param device 端末情報ID
  */
final case class PosterGroup(asn: Option[Long], region: Option[String], device: Option[String]) {

  /**
    * 同じグループの記録かを判定します
    *
    * Lv3以上はASNと都道府県の組だけで照合し、Lv2以下はASN、都道府県、端末情報のどれか1つの一致でも同じとみなす
    * 海外はASNによらず1つのグループ、asOnlyのASNは都道府県によらず1つのグループにする
    * 値が無い項目は照合しない
    *
    * @param record 比べる記録
    * @param lv 投稿者のLv
    * @param asOnly 都道府県で分けないASN
    * @return 一致した項目（同じグループでなければNone）
    */
  def matched(record: RegulationRecord, lv: Int, asOnly: Set[Long] = Set.empty): Option[PosterGroupMatch] = {
    val sameAsn = asn.nonEmpty && asn == record.asn
    val sameRegion = region.nonEmpty && region == record.region
    val wide = lv < PosterGroup.NarrowLv
    val pair = sameAsn && (sameRegion || asn.exists(asOnly)) || sameRegion && region.contains(PosterGroup.Overseas)
    if (pair || wide && (sameAsn || sameRegion)) Some(PosterGroupMatch.Network)
    else Option.when(wide && device.nonEmpty && device == record.device)(PosterGroupMatch.Device)
  }

  /**
    * 保存する記録にします
    *
    * @param at 記録する時刻（Unixミリ秒）
    * @return 記録
    */
  def record(at: Long): RegulationRecord = RegulationRecord(asn, region, device, at)
}

/**
  * 広域規制のグループの組み立て
  */
object PosterGroup {

  /** 広域規制を免除するLv */
  val ExemptLv: Int = 10

  /** ASNと都道府県の組だけで照合するLvの下限（認証済みの最初のLv） */
  private val NarrowLv: Int = 3

  /** 海外の投稿者の都道府県の代わりに使う値 */
  private val Overseas: String = "overseas"

  /**
    * 投稿者からグループを作ります
    *
    * 国が不明な場合とTorは、知らない投稿者どうしをまとめないように回線を空にする
    *
    * @param poster 投稿者
    * @return グループ
    */
  def of(poster: RecentPoster): PosterGroup = {
    val country = poster.country.fold("")(_.trim.toUpperCase)
    val asn = poster.asn.filter(_ > 0)
    if (country == "JP") PosterGroup(asn, poster.region.map(_.trim).filter(_.nonEmpty), poster.devicesId)
    else if (country.matches("[A-Z]{2}") && country != "XX") PosterGroup(asn, Some(Overseas), poster.devicesId)
    else PosterGroup(None, None, poster.devicesId)
  }
}
