package io._3ch.bbs.model.entity

/**
  * 広域規制で照合するグループの記録
  *
  * スレ立て履歴（BBS_THREAD_TATESUGI）と、SMB48の補助規制の別リストに使う
  *
  * @param asn 自律システム番号
  * @param region 都道府県（海外はすべて同じ値）
  * @param device 端末情報ID
  * @param createdAt 記録した時刻（Unixミリ秒）
  */
final case class RegulationRecord(asn: Option[Long], region: Option[String], device: Option[String], createdAt: Long)
