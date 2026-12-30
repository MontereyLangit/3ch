package io._3ch.bbs.model.posting.moderation

import io._3ch.bbs.model.posting.ClientIdentity

/**
  * スレ立て規制の判定。通常は同一IP・同一スレタイ、広域は同一UA・同一ネットワークグループを拒否する。
  * 詳細は docs/thread-creation-regulation.md「判定」
  */
object ThreadCreationRateLimit {

  /**
    * 狭域（tatesugi）と広域（junban）の設定
    *
    * @param threadTatesugi 狭域で見る件数
    * @param threadTatesugiResetSeconds 狭域で見る期間（秒）
    * @param threadJunban 広域で見る件数
    * @param threadJunbanResetSeconds 広域で見る期間（秒）
    */
  final case class Settings(
      threadTatesugi: Int,
      threadTatesugiResetSeconds: Double,
      threadJunban: Int,
      threadJunbanResetSeconds: Double
  )

  /**
    * 判定に使うスレ立て履歴の1件
    *
    * @param timestampSeconds スレ立て時刻（UNIX秒）
    * @param title スレッドタイトル
    * @param identity 投稿者の識別情報
    */
  final case class Entry(
      timestampSeconds: Double,
      title: String,
      identity: ClientIdentity
  )

  /**
    * 規制理由（対象）
    */
  enum Reason {
    case Ip, Title, UserAgent, NetworkGroup
  }

  /**
    * 狭域スレ立て規制と広域スレ立て規制の判定
    *
    * @param settings スレ立て規制設定
    * @param history スレ立てエントリ履歴
    * @param identity 投稿者の識別情報、IP、ASN、端末情報など
    * @param title スレタイ
    * @param nowSeconds スレ立てUNIXTIME
    * @return 問題ない場合None / 規制対象なら規制理由（対象）
    */
  def check(settings: Settings, history: Seq[Entry], identity: ClientIdentity, title: String, nowSeconds: Double): Option[Reason] = {
    def isSame(left: String, right: String): Boolean = left.nonEmpty && left == right
    def window(count: Int, resetSeconds: Double): Seq[Entry] =
      history.take(count.max(0)).filter(_.timestampSeconds >= nowSeconds - resetSeconds)

    val tatesugi = window(settings.threadTatesugi, settings.threadTatesugiResetSeconds)
    val junban = window(settings.threadJunban, settings.threadJunbanResetSeconds)
    val matched: Seq[Reason] = tatesugi.flatMap { entry =>
      Option.when(isSame(identity.ip, entry.identity.ip))(Reason.Ip).toList ++ Option.when(isSame(title, entry.title))(Reason.Title)
    } ++ junban.flatMap { entry =>
      Option.when(isSame(identity.userAgent, entry.identity.userAgent))(Reason.UserAgent).toList ++
        Option.when(isSame(identity.networkGroup, entry.identity.networkGroup))(Reason.NetworkGroup)
    }
    // 履歴の新旧によらず Reason の宣言順で最優先の理由を返す
    Reason.values.find(matched.contains)
  }
}
