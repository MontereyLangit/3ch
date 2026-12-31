package io._3ch.bbs.model.posting.moderation

import io._3ch.bbs.model.entity.RecentPoster
import io._3ch.bbs.model.posting.{ClientIdentity, PosterName}
import io._3ch.bbs.model.posting.moderation.ThreadCreationRateLimit.{Entry, Reason}

/**
  * スレ立て規制の設定と、このスレ立ての照合値
  *
  * @param settings スレ立て規制の設定
  * @param pass 規制を免除する投稿者の段階（免除した投稿者のスレ立ては履歴に数えない）
  * @param identity 投稿者の識別情報
  * @param title スレッドタイトル
  * @param account PHOEBEで認証した投稿者の内部アカウントID
  * @param interval BBS_THREAD_INTERVALの秒数（0なら無効）
  */
final case class ThreadCreationLimit(
    settings: ThreadCreationSettings.Parsed,
    pass: BypassLevel,
    identity: ClientIdentity,
    title: String,
    account: Option[String] = None,
    interval: Int = 0
) {

  /**
    * 判定に使う期間を返します
    *
    * @return スレ立て間隔、狭域、広域の期間のうち最も長い秒数
    */
  def windowSeconds: Double = math.max(
    interval.toDouble,
    math.max(settings.limits.threadTatesugiResetSeconds, settings.limits.threadJunbanResetSeconds)
  )

  /**
    * 直近のスレ立てと照合します
    *
    * accountがある場合は内部アカウントIDでも照合し、User-Agentでは照合しない
    *
    * @param creators 新しい順に並べた、同じ板の直近の>>1の投稿者
    * @param now 現在時刻（UNIX秒）
    * @return 拒否理由
    */
  def check(creators: Seq[RecentPoster], now: Double): Option[ThreadCreationRejection] = {
    account match {
      case None     => legacy(creators, now)
      case Some(id) =>
        val limits = settings.limits
        val history = creators.filterNot(c => pass.exempts(PosterName.bypass(c.name))).take(limits.threadTatesugi)
          .filter(_.createdAt > math.round((now - limits.threadTatesugiResetSeconds) * 1000))
        val group = identity.networkGroup
        if (creators.exists(_.createdAt > math.round((now - interval) * 1000)) && interval > 0)
          Some(ThreadCreationRejection.Interval)
        else if (history.exists(_.subject.exists(_.value == title))) Some(ThreadCreationRejection.Narrow(Reason.Title))
        else if (id.nonEmpty && history.exists(_.accountId.contains(id))) Some(ThreadCreationRejection.Account)
        else if (identity.ip.nonEmpty && history.exists(_.ip.contains(identity.ip))) Some(ThreadCreationRejection.Narrow(Reason.Ip))
        else Option.when(group.nonEmpty && history.exists { c =>
          ThreadCreationNetwork.group(c.country, c.asn.map(_.toString), c.region, settings.asOnly) == group
        })(ThreadCreationRejection.Broad(Reason.NetworkGroup))
    }
  }

  private def legacy(creators: Seq[RecentPoster], now: Double): Option[ThreadCreationRejection] = {
    val history = creators.filterNot(creator => pass.exempts(PosterName.bypass(creator.name))).map { creator =>
      val network = ThreadCreationNetwork.group(creator.country, creator.asn.map(_.toString), creator.region, settings.asOnly)
      Entry(
        creator.createdAt / 1000.0,
        creator.subject.fold("")(_.value),
        ClientIdentity(creator.ip.getOrElse(""), creator.userAgent.getOrElse(""), network)
      )
    }
    ThreadCreationRateLimit.check(settings.limits, history, identity, title, now).map {
      case reason @ (Reason.Ip | Reason.Title) => ThreadCreationRejection.Narrow(reason)
      case reason                              => ThreadCreationRejection.Broad(reason)
    }
  }
}

/**
  * スレ立て規制の拒否理由
  */
enum ThreadCreationRejection {
  case Account, Interval

  /**
    * 同一IPと同一スレタイによる規制
    *
    * @param reason 規制理由
    */
  case Narrow(reason: Reason)

  /**
    * 同一UAと同一ネットワークグループによる規制
    *
    * @param reason 規制理由
    */
  case Broad(reason: Reason)

  /**
    * 拒否理由の識別子を返します
    *
    * @return 拒否理由の識別子
    */
  def code: String = this match {
    case Account        => "thread-creation:account"
    case Interval       => "thread-creation:interval"
    case Narrow(reason) => s"thread-creation:narrow:${ThreadCreationRejection.reasonCode(reason)}"
    case Broad(reason)  => s"thread-creation:broad:${ThreadCreationRejection.reasonCode(reason)}"
  }
}

/**
  * スレ立て規制の拒否理由の識別子を作る補助
  */
object ThreadCreationRejection {
  private def reasonCode(reason: Reason): String = reason match {
    case Reason.Ip           => "ip"
    case Reason.Title        => "title"
    case Reason.UserAgent    => "user-agent"
    case Reason.NetworkGroup => "network-group"
  }
}
