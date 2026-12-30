package io._3ch.bbs.model.posting

/**
  * スレ立て規制で照合する投稿者の識別情報
  *
  * 空の項目は照合に使わない
  *
  * @param ip 接続元IP
  * @param userAgent User-Agent
  * @param networkGroup ネットワークグループ
  */
final case class ClientIdentity(
    ip: String = "",
    userAgent: String = "",
    networkGroup: String = ""
)
