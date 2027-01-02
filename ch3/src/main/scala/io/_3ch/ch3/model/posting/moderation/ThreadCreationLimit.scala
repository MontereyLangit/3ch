package io._3ch.ch3.model.posting.moderation

import io._3ch.ch3.model.entity.{RecentPoster, RegulationRecord}
import io._3ch.ch3.model.posting.PosterName
import io._3ch.ch3.common.model.{ThreadKey, ThreadTitle}

/**
  * スレ立て規制の判定に使う履歴
  *
  * @param duplicated BBS_THREAD_COPIPE_INTERVALの期間内に同名のスレッドがあるか
  * @param latestKey 板で最後に立ったスレッドのキー
  * @param creators 新しい順に並べた、板の直近の>>1の投稿者
  * @param records 新しい順に並べた、板のスレ立て履歴
  * @param pending 先に投稿枠を確保し、まだ記録されていないスレ立ての投稿者
  */
final case class ThreadCreationHistory(
    duplicated: Boolean,
    latestKey: Option[ThreadKey],
    creators: Vector[RecentPoster],
    records: Vector[RegulationRecord],
    pending: Vector[RecentPoster]
)

/**
  * スレ立て規制の設定と、投稿者のLv
  *
  * @param settings スレ立て規制の設定
  * @param pass 規制を免除する投稿者の段階（免除した投稿者のスレ立ては、投稿者の照合では数えない）
  * @param lv 投稿者のLv（未認証なら0）
  */
final case class ThreadCreationLimit(settings: ThreadCreationSettings.Parsed, pass: BypassLevel, lv: Int) {

  /**
    * 直近のスレ立てと照合します
    *
    * スレ立ての間隔、同名、アカウント、IP、回線、端末の順に判定する
    * 回線と端末はLv10なら判定しない
    *
    * @param title スレッドタイトル
    * @param poster 投稿者
    * @param history 判定に使う履歴
    * @return 拒否理由
    */
  def check(title: ThreadTitle, poster: RecentPoster, history: ThreadCreationHistory): Option[ThreadCreationRejection] = {
    def within(at: Long, seconds: Int): Boolean = at > poster.createdAt - seconds * 1000L
    def same(value: Option[String], other: Option[String]): Boolean = value.exists(_.nonEmpty) && value == other
    val pending = history.pending.filterNot(isExempted)
    val creators = pending ++
      history.creators.filterNot(isExempted).take(settings.tatesugi).filter(c => within(c.createdAt, settings.reset))
    val group = PosterGroup.of(poster)
    val records = pending.map(creator => PosterGroup.of(creator).record(creator.createdAt)) ++
      history.records.take(settings.tatesugi).filter(record => within(record.createdAt, settings.reset))
    val matches =
      if (settings.tatesugi <= 0 || lv >= PosterGroup.ExemptLv) Vector.empty else records.flatMap(group.matched(_, lv, settings.asOnly))
    val enabled = settings.tatesugi > 0
    if (
      settings.interval > 0 &&
      (history.latestKey.map(_.value * 1000L).toList ++ history.pending.map(_.createdAt)).exists(within(_, settings.interval))
    ) Some(ThreadCreationRejection.Interval)
    else if (settings.copipeInterval > 0 && (history.duplicated || history.pending.exists(_.subject.contains(title))))
      Some(ThreadCreationRejection.Title)
    else if (enabled && creators.exists(creator => same(poster.accountId, creator.accountId))) Some(ThreadCreationRejection.Account)
    else if (enabled && creators.exists(creator => same(poster.ip, creator.ip))) Some(ThreadCreationRejection.Ip)
    else if (matches.contains(PosterGroupMatch.Network)) Some(ThreadCreationRejection.Network)
    else Option.when(matches.nonEmpty)(ThreadCreationRejection.Device)
  }

  private def isExempted(creator: RecentPoster): Boolean = pass.exempts(PosterName.bypass(creator.name))
}

/**
  * スレ立て規制の拒否理由
  *
  * @param code 拒否理由の識別子
  */
enum ThreadCreationRejection(val code: String) {

  /** 板全体のスレ立ての間隔（BBS_THREAD_INTERVAL） */
  case Interval extends ThreadCreationRejection("thread-creation:interval")

  /** 同名のスレッド（BBS_THREAD_COPIPE_INTERVAL） */
  case Title extends ThreadCreationRejection("thread-creation:title")

  /** 同じアカウントによるスレ立て */
  case Account extends ThreadCreationRejection("thread-creation:account")

  /** 同じIPからのスレ立て */
  case Ip extends ThreadCreationRejection("thread-creation:ip")

  /** 同じ回線グループからのスレ立て（BBS_THREAD_TATESUGI） */
  case Network extends ThreadCreationRejection("thread-creation:network")

  /** 同じ端末からのスレ立て（BBS_THREAD_TATESUGI） */
  case Device extends ThreadCreationRejection("thread-creation:device")
}
