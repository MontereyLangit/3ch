package io._3ch.bbs.model.posting.moderation

import io._3ch.bbs.model.entity.{Post, PosterLog, RecentPoster}
import io._3ch.bbs.model.posting.PosterName

/**
  * 連投規制の照合キー
  *
  * @param name BBS_RENTOU_KEYSに書く値
  */
enum PostRateKey(val name: String) {
  case Ip extends PostRateKey("ip")
  case Shiki extends PostRateKey("shiki")
  case Account extends PostRateKey("aid")
}

/**
  * 連投規制の照合キーの読み取り
  */
object PostRateKey {

  /** 既定の照合キー（ip,shiki,aid） */
  val defaults: Set[PostRateKey] = values.toSet

  /**
    * Samba24の照合キー
    *
    * BBS_RENTOU_KEYSによらず固定
    */
  val samba24: Set[PostRateKey] = Set(Ip, Account)

  /**
    * カンマ区切りの設定値から照合キーを読み取ります
    *
    * 知らない値（廃止したidなど）は無視し、1つも残らなければ既定の照合キーを返す
    *
    * @param text BBS_RENTOU_KEYSの値
    * @return 照合キー
    */
  def parse(text: String): Set[PostRateKey] = {
    val keys = text.split(",", -1).map(_.trim).flatMap(name => values.find(_.name == name)).toSet
    if (keys.isEmpty) defaults else keys
  }
}

/**
  * 投稿者の照合値
  *
  * 空の値は照合に使わない
  *
  * @param ip 正規化した接続元IP
  * @param shiki 識別子
  * @param aid 内部アカウントID
  */
final case class PostRateIdentity(ip: String = "", shiki: String = "", aid: String = "") {

  /**
    * 照合キーに対応する値を返します
    *
    * @param key 照合キー
    * @return 照合値
    */
  def value(key: PostRateKey): String = key match {
    case PostRateKey.Ip      => ip
    case PostRateKey.Shiki   => shiki
    case PostRateKey.Account => aid
  }

  /**
    * 同一の投稿者かを判定します
    *
    * 照合キーのどれか1つでも、空でない値が一致すれば同一とみなす
    *
    * @param other 比べる投稿者の照合値
    * @param keys 照合キー
    * @return 判定結果
    */
  def sameAs(other: PostRateIdentity, keys: Set[PostRateKey]): Boolean =
    keys.exists(key => value(key).nonEmpty && value(key) == other.value(key))
}

/**
  * 連投規制の拒否理由
  */
enum PostRateRejection {

  /**
    * ごんたくれ（timecount / timeclose）
    */
  case Gontakure

  /**
    * Samba24
    *
    * @param remainingSeconds 文言に出す残り秒数
    */
  case Samba24(remainingSeconds: Int)

  /**
    * アカウントごとの投稿間隔（BBS_SMB48）
    *
    * @param remainingSeconds 文言に出す残り秒数
    */
  case SmbWait(remainingSeconds: Int)

  /**
    * 識別子による広域連投規制（BBS_FR_SECOND）
    *
    * @param remainingSeconds 文言に出す残り秒数
    */
  case Fr(remainingSeconds: Int)

  /**
    * スレ単位の連投（BBS_THREAD_RENTOU）
    */
  case ThreadRentou

  /**
    * 拒否理由の識別子を返します
    *
    * Samba24、SmbWait、Frは末尾に残り秒数を付ける
    *
    * @return 拒否理由の識別子
    */
  def code: String = this match {
    case Gontakure        => "post-rate:board:gontakure"
    case SmbWait(seconds) => s"post-rate:smb48:$seconds"
    case Samba24(seconds) => s"post-rate:board:samba24:$seconds"
    case Fr(seconds)      => s"post-rate:board:fr:$seconds"
    case ThreadRentou     => "post-rate:thread:rentou"
  }
}

/**
  * 試行モード（BBS_FR_LEVEL=log）で拒否せずに記録した判定
  */
enum PostRateFinding {

  /**
    * 拒否にあたる判定
    *
    * @param rejection 拒否理由
    */
  case Rejected(rejection: PostRateRejection)

  /**
    * コピペ吸い込みの対象
    */
  case Copipe

  /**
    * ログに使う文字列を返します
    *
    * @return 判定の識別子
    */
  def code: String = this match {
    case Rejected(rejection) => rejection.code
    case Copipe              => "post-rate:thread:copipe"
  }
}

/**
  * 連投規制の判定
  *
  * 仕様は docs/post-rate-limit.md
  */
object PostRateLimit {

  /** ごんたくれで見る期間（秒） */
  val DaySeconds: Double = 86400

  /**
    * 判定のために読む書き込みの件数の上限
    *
    * timecountの上限と同じ
    */
  val HistoryLimit: Int = 1000

  /**
    * 板単位の設定
    *
    * timecount、timeclose、samba24、fr、smb48は0なら無効
    *
    * @param timecount ごんたくれで見る直近の書き込みの件数
    * @param timeclose ごんたくれで拒否する件数
    * @param samba24 Samba24の間隔（秒）
    * @param fr 広域連投規制の間隔（秒）
    * @param keys ごんたくれの照合キー
    * @param checksFr 広域連投規制を判定するかどうか
    * @param smb48 アカウントごとの投稿間隔（秒）
    * @param accountLastPosted アカウントが最後に投稿に成功した時刻（Unixミリ秒）
    */
  final case class BoardSettings(
      timecount: Int,
      timeclose: Int,
      samba24: Int,
      fr: Int,
      keys: Set[PostRateKey],
      checksFr: Boolean = true,
      smb48: Int = 0,
      accountLastPosted: Option[Long] = None
  )

  /**
    * スレ単位の設定
    *
    * @param count 拒否する件数（0なら無効）
    * @param resetSeconds 件数を数える期間（秒）
    * @param keys 照合キー
    */
  final case class ThreadSettings(count: Int, resetSeconds: Double, keys: Set[PostRateKey])

  /**
    * 判定に使う投稿の1件
    *
    * @param timestampSeconds 書き込み時刻（UNIX秒）
    * @param identity 投稿者の照合値
    */
  final case class Entry(timestampSeconds: Double, identity: PostRateIdentity)

  /**
    * 板の直近の書き込みから履歴を作ります
    *
    * 規制を免除される投稿者の書き込みは除く
    *
    * @param posters 直近書込の投稿者
    * @param pass 規制を免除する投稿者の段階
    * @return 投稿の履歴
    */
  def boardHistory(posters: Seq[RecentPoster], pass: BypassLevel): Seq[Entry] =
    posters.filterNot(poster => pass.exempts(PosterName.bypass(poster.name)))
      .map(poster => entry(poster.createdAt, poster.name, poster.ip, poster.accountId))

  /**
    * スレのレスと投稿者情報から履歴を作ります
    *
    * 規制を免除される投稿者の書き込みは除く
    * 投稿者情報が無いレスは識別子だけで照合する
    *
    * @param posts スレのレス
    * @param logs 投稿者情報
    * @param pass 規制を免除する投稿者の段階
    * @return 投稿の履歴
    */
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
    * 板単位の連投を判定します
    *
    * ごんたくれ、投稿間隔、広域連投規制の順に見る
    * 投稿間隔はsmb48が正ならそれを使い、それ以外はSamba24
    * 投稿間隔はIPと内部アカウントID、広域連投規制は識別子だけで照合する
    *
    * @param settings 板単位の設定
    * @param history 新しい順に並べた板の履歴
    * @param identity 投稿者の照合値
    * @param nowSeconds 現在時刻（UNIX秒）
    * @return 拒否理由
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
    else {
      val wait = if (settings.smb48 > 0) {
        // Account DOに加え、直近履歴と板の処理中の投稿枠も対象にする
        val latest = history.iterator.filter(_.identity.sameAs(identity, PostRateKey.samba24))
          .map(e => math.round(e.timestampSeconds * 1000)).maxOption
        Smb48.remaining((latest.toList ++ settings.accountLastPosted.toList).maxOption, math.round(nowSeconds * 1000), settings.smb48)
          .map(PostRateRejection.SmbWait(_))
      } else within(settings.samba24, PostRateKey.samba24).map(PostRateRejection.Samba24(_))
      wait.orElse((if (settings.checksFr) within(settings.fr, Set(PostRateKey.Shiki)) else None).map(PostRateRejection.Fr(_)))
    }
  }

  /**
    * スレ単位の連投を判定します
    *
    * 期間内に同一の投稿者の投稿が設定の件数以上あれば拒否する
    *
    * @param settings スレ単位の設定
    * @param recent スレの直近の投稿
    * @param identity 投稿者の照合値
    * @param nowSeconds 現在時刻（UNIX秒）
    * @return 拒否理由
    */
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

  /**
    * コピペ吸い込みの対象かを判定します
    *
    * 最後の2レスのうち、削除済でないレスと本文が完全に一致すれば対象
    *
    * @param posts スレのレス
    * @param message 書き込む本文
    * @return 判定結果
    */
  def copipe(posts: Seq[Post], message: String): Boolean =
    posts.takeRight(2).exists(post => !post.isAboned && post.message == message)
}
