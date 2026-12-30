package io._3ch.bbs.domain.entity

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
