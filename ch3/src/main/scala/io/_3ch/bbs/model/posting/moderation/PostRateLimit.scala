package io._3ch.bbs.model.posting.moderation

import io._3ch.bbs.model.entity.{Post, PosterLog, RecentPoster}
import io._3ch.bbs.model.posting.PosterName

/** 連投規制の照合キー。name は BBS_RENTOU_KEYS に書く値 */
enum PostRateKey(val name: String) {
  case Ip extends PostRateKey("ip")
  case Shiki extends PostRateKey("shiki")
  case Account extends PostRateKey("aid")
}

object PostRateKey {

  /** 既定の照合キー（ip,shiki,aid） */
  val defaults: Set[PostRateKey] = values.toSet

  /** Samba24 の照合キー。BBS_RENTOU_KEYS によらず固定 */
  val samba24: Set[PostRateKey] = Set(Ip, Account)

  /** カンマ区切りの値を読む。知らない値（廃止した id など）は無視し、1 つも残らなければ既定のキーにする */
  def parse(text: String): Set[PostRateKey] = {
    val keys = text.split(",", -1).map(_.trim).flatMap(name => values.find(_.name == name)).toSet
    if (keys.isEmpty) defaults else keys
  }
}

/** 投稿者の照合値。ip は正規化した接続元 IP、shiki は識別子、aid は内部アカウント ID で、空の値は照合しない */
final case class PostRateIdentity(ip: String = "", shiki: String = "", aid: String = "") {

  /** キーに対応する値 */
  def value(key: PostRateKey): String = key match {
    case PostRateKey.Ip      => ip
    case PostRateKey.Shiki   => shiki
    case PostRateKey.Account => aid
  }

  /** keys のどれか 1 つでも空でなく一致すれば同一の投稿者とみなす */
  def sameAs(other: PostRateIdentity, keys: Set[PostRateKey]): Boolean =
    keys.exists(key => value(key).nonEmpty && value(key) == other.value(key))
}

/** 連投規制の拒否理由 */
enum PostRateRejection {

  /** ごんたくれ（timecount / timeclose） */
  case Gontakure

  /** Samba24。remainingSeconds は文言に出す残り秒数 */
  case Samba24(remainingSeconds: Int)

  /** 識別子による広域連投規制（BBS_FR_SECOND）。remainingSeconds は文言に出す残り秒数 */
  case Fr(remainingSeconds: Int)

  /** スレ単位の連投（BBS_THREAD_RENTOU） */
  case ThreadRentou

  /** 拒否理由の識別子。Samba24 と Fr は末尾に残り秒数を付ける */
  def code: String = this match {
    case Gontakure        => "post-rate:board:gontakure"
    case Samba24(seconds) => s"post-rate:board:samba24:$seconds"
    case Fr(seconds)      => s"post-rate:board:fr:$seconds"
    case ThreadRentou     => "post-rate:thread:rentou"
  }
}

/** 試行モード（BBS_FR_LEVEL=log）で拒否せずに記録した判定 */
enum PostRateFinding {
  case Rejected(rejection: PostRateRejection)

  /** コピペ吸い込みの対象 */
  case Copipe

  /** ログに使う文字列 */
  def code: String = this match {
    case Rejected(rejection) => rejection.code
    case Copipe              => "post-rate:thread:copipe"
  }
}

/** 連投規制の純粋な判定。仕様は docs/post-rate-limit.md */
object PostRateLimit {

  /** ごんたくれで見る期間（秒） */
  val DaySeconds: Double = 86400

  /** 判定のために読む書き込みの件数の上限。timecount の上限と同じ */
  val HistoryLimit: Int = 1000

  /**
    * 板単位の設定。timecount、timeclose、samba24、fr は 0 のとき無効。keys はごんたくれの照合キー。
    * checksFr が偽ならこの投稿では広域連投規制を判定しない
    */
  final case class BoardSettings(timecount: Int, timeclose: Int, samba24: Int, fr: Int, keys: Set[PostRateKey], checksFr: Boolean = true)

  /** スレ単位の設定。count は 0 のとき無効 */
  final case class ThreadSettings(count: Int, resetSeconds: Double, keys: Set[PostRateKey])

  /** 判定に使う投稿の 1 件 */
  final case class Entry(timestampSeconds: Double, identity: PostRateIdentity)

  /** 板の直近の書き込みから履歴を作る。pass で免除される投稿者の書き込みは数えない */
  def boardHistory(posters: Seq[RecentPoster], pass: BypassLevel): Seq[Entry] =
    posters.filterNot(poster => pass.exempts(PosterName.bypass(poster.name)))
      .map(poster => entry(poster.createdAt, poster.name, poster.ip, poster.accountId))

  /** スレのレスと投稿者情報から履歴を作る。pass で免除される投稿者の書き込みは数えない。logs に無いレスは識別子だけで照合する */
  def threadHistory(posts: Seq[Post], logs: Seq[PosterLog], pass: BypassLevel): Seq[Entry] = {
    val byNumber = logs.map(log => log.resNo -> log).toMap
    posts.filterNot(post => pass.exempts(PosterName.bypass(post.name))).map { post =>
      val log = byNumber.get(post.resNo)
      entry(post.createdAt, post.name, log.flatMap(_.ip), log.flatMap(_.accountId))
    }
  }

  private def entry(createdAt: Long, name: String, ip: Option[String], accountId: Option[String]): Entry =
    Entry(createdAt / 1000.0, PostRateIdentity(ip.getOrElse(""), PosterName.shikibetsu(name), accountId.getOrElse("")))

  /**
    * 板単位の判定。history は新しい順。ごんたくれ、Samba24、広域の順に見る。
    * Samba24 は ip と aid、広域は識別子だけで照合する
    */
  def checkBoard(
      settings: BoardSettings,
      history: Seq[Entry],
      identity: PostRateIdentity,
      nowSeconds: Double
  ): Option[PostRateRejection] = {
    val gontakure = settings.timecount > 0 && settings.timeclose > 0 &&
      history.take(settings.timecount).count(entry =>
        entry.timestampSeconds >= nowSeconds - DaySeconds && entry.identity.sameAs(identity, settings.keys)
      ) >= settings.timeclose
    def within(seconds: Int, keys: Set[PostRateKey]): Option[Int] =
      if (seconds <= 0) None
      else history.filter(entry => entry.timestampSeconds >= nowSeconds - seconds && entry.identity.sameAs(identity, keys))
        .map(entry => entry.timestampSeconds + seconds - nowSeconds).maxOption
        .map(remaining => math.max(1, math.ceil(remaining).toInt))
    if (gontakure) Some(PostRateRejection.Gontakure)
    else within(settings.samba24, PostRateKey.samba24).map(PostRateRejection.Samba24(_))
      .orElse((if (settings.checksFr) within(settings.fr, Set(PostRateKey.Shiki)) else None).map(PostRateRejection.Fr(_)))
  }

  /** スレ単位の判定。recent はスレの直近の投稿で、RESET 秒以内の同一投稿者が count 件以上なら拒否 */
  def checkThread(
      settings: ThreadSettings,
      recent: Seq[Entry],
      identity: PostRateIdentity,
      nowSeconds: Double
  ): Option[PostRateRejection] = {
    val matched =
      recent.count(entry => entry.timestampSeconds >= nowSeconds - settings.resetSeconds && entry.identity.sameAs(identity, settings.keys))
    Option.when(settings.count > 0 && matched >= settings.count)(PostRateRejection.ThreadRentou)
  }

  /** 最後の 2 レスのうちあぼーんしていないものに、本文が完全に一致するレスがあるか */
  def copipe(posts: Seq[Post], message: String): Boolean =
    posts.takeRight(2).exists(post => !post.isAboned && post.message == message)
}
