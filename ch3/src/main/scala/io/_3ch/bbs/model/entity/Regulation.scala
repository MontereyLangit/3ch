package io._3ch.bbs.domain.entity

import io._3ch.common.domain.{BoardId, ThreadKey}

/**
  * スレ立て履歴（BBS_THREAD_TATESUGI）
  *
  * @param asn 自律システム番号
  * @param region 都道府県
  * @param device 端末情報
  * @param createdAt スレ立て時刻（Unixミリ秒）
  */
final case class ThreadTatesugi(asn: Option[Long], region: Option[String], device: Option[String], createdAt: Long)

/**
  * 直近のスレ立てに同じグループの記録があるか
  *
  * @param byIspRange asnと都道府県の組が同じ記録の有無
  * @param byAsn asnが同じ記録の有無
  * @param byRegion 都道府県が同じ記録の有無
  * @param byDevice 端末情報が同じ記録の有無
  */
final case class ThreadTatesugiMatch(byIspRange: Boolean, byAsn: Boolean, byRegion: Boolean, byDevice: Boolean)

/**
  * 規制に掛かった記録
  *
  * @param id 記録ID
  * @param rule 規制の種類
  * @param isEnforced 実際に拒否したか（falseは記録だけ）
  * @param boardId 板ID
  * @param threadKey スレッドキー（スレ立ての規制ではNone）
  * @param accountId 内部アカウントID
  * @param ip 接続元IP
  * @param asn 自律システム番号
  * @param region 都道府県
  * @param devicesId 端末ID
  * @param countedUntil 補助規制の別リストに数える期限（Unixミリ秒、Noneは数えない）
  * @param createdAt 記録時刻（Unixミリ秒）
  * @param expiresAt 保存期限（Unixミリ秒）
  */
final case class RegulationLog(
    id: String,
    rule: String,
    isEnforced: Boolean,
    boardId: BoardId,
    threadKey: Option[ThreadKey],
    accountId: Option[String],
    ip: Option[String],
    asn: Option[Long],
    region: Option[String],
    devicesId: Option[String],
    countedUntil: Option[Long],
    createdAt: Long,
    expiresAt: Long
)

/**
  * 補助規制の別リストの件数
  *
  * @param byIspRange asnと都道府県の組が同じ件数
  * @param byAsn asnが同じ件数
  * @param byRegion 都道府県が同じ件数
  * @param byDevice 端末が同じ件数
  */
final case class RegulationCount(byIspRange: Int, byAsn: Int, byRegion: Int, byDevice: Int)

/**
  * 規制の種類ごとの件数
  *
  * @param rule 規制の種類
  * @param n 件数
  */
final case class RegulationRuleCount(rule: String, n: Int)
