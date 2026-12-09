package io._3ch.bbs.durable.codec

import io._3ch.bbs.domain.posting.moderation.{
  PostRateCheck, PostRateIdentity, PostRateKey, PostRateLevel, PostRateMeta, PostRateRecord, PostRateSettings, PostRateStatus,
  ThreadRecentPosts
}
import io._3ch.bbs.domain.posting.moderation.PostRateLimit.{BoardSettings, Entry, ThreadSettings}
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/** 連投規制の保存形式と RPC 引数の変換。保存形式は docs/post-rate-limit.md を参照 */
object PostRateCodec {

  /** 保存した板の履歴を読む */
  def decodeRecord(value: js.Dynamic): PostRateRecord = PostRateRecord(
    key = text(value.key),
    timestampSeconds = value.t.asInstanceOf[Double],
    identity = decodeIdentity(value),
    status = if (text(value.status) == "pending") PostRateStatus.Pending else PostRateStatus.Completed
  )

  /** 板の履歴を保存形式にする */
  def encodeRecord(record: PostRateRecord): js.Dynamic = js.Dynamic.literal(
    key = record.key,
    t = record.timestampSeconds,
    ip = record.identity.ip,
    shiki = record.identity.shiki,
    aid = record.identity.aid,
    status = if (record.status == PostRateStatus.Pending) "pending" else "completed"
  )

  /** 保存したページの範囲を読む */
  def decodeMeta(value: js.Dynamic): PostRateMeta = PostRateMeta(value.newest.asInstanceOf[Int], value.oldest.asInstanceOf[Int])

  /** ページの範囲を保存形式にする */
  def encodeMeta(meta: PostRateMeta): js.Dynamic = js.Dynamic.literal(newest = meta.newest, oldest = meta.oldest)

  /** RPC 引数から照合値を読む。無い項目は空文字として読む */
  def decodeIdentity(value: js.Dynamic): PostRateIdentity = PostRateIdentity(text(value.ip), text(value.shiki), text(value.aid))

  /** 照合値を RPC 引数にする */
  def encodeIdentity(identity: PostRateIdentity): js.Dynamic =
    js.Dynamic.literal(ip = identity.ip, shiki = identity.shiki, aid = identity.aid)

  /** Board.reservePost の引数 settings にする。enforce は、拒否するときに真にする */
  def encodeBoardSettings(settings: BoardSettings, enforce: Boolean): js.Dynamic = js.Dynamic.literal(
    timecount = settings.timecount,
    timeclose = settings.timeclose,
    samba24 = settings.samba24,
    fr = settings.fr,
    checksFr = settings.checksFr,
    keys = encodeKeys(settings.keys),
    enforce = enforce
  )

  /** Board.reservePost の引数 settings を読む。fr の無い旧形式は既定の秒数として、checksFr の無い旧形式は判定するもの（fr が 0 なら判定しない）として読む */
  def decodeBoardSettings(value: js.Dynamic): (BoardSettings, Boolean) =
    (decodeBoard(value, PostRateKey.parse(text(value.keys))), value.enforce.asInstanceOf[Boolean])

  /** Thread.addRes の posting.rateLimit を RPC 引数にする */
  def encodeCheck(check: PostRateCheck): js.Dynamic = js.Dynamic.literal(
    level = check.level.value,
    ip = check.identity.ip,
    shiki = check.identity.shiki,
    aid = check.identity.aid,
    timecount = check.board.timecount,
    timeclose = check.board.timeclose,
    samba24 = check.board.samba24,
    fr = check.board.fr,
    threadRentou = check.thread.count,
    threadRentouReset = check.thread.resetSeconds,
    keys = encodeKeys(check.board.keys)
  )

  /** Thread.addRes の posting.rateLimit を読む。level が空の旧形式は、既定の段階として読む */
  def decodeCheck(value: js.Dynamic): PostRateCheck = {
    val keys = PostRateKey.parse(text(value.keys))
    PostRateCheck(
      PostRateLevel.parse(Option(text(value.level)).filter(_.nonEmpty)),
      decodeIdentity(value),
      decodeBoard(value, keys),
      ThreadSettings(value.threadRentou.asInstanceOf[Int], value.threadRentouReset.asInstanceOf[Double], keys)
    )
  }

  /** Thread DO の recentPosts を読む。無ければ空として扱い、全長の照合値で保存した旧形式は短縮して読む */
  def decodeRecent(value: js.Any): ThreadRecentPosts =
    if (value == null || js.isUndefined(value)) ThreadRecentPosts.empty
    else ThreadRecentPosts(value.asInstanceOf[js.Array[js.Dynamic]].toVector.map(v =>
      Entry(v.t.asInstanceOf[Double], decodeIdentity(v))
    )).normalized

  /** スレの直近の投稿を保存形式にする。空の照合値は書かない */
  def encodeRecent(recent: ThreadRecentPosts): js.Array[js.Dynamic] = recent.posts.map { entry =>
    val identity = entry.identity.shortened
    val encoded = js.Dynamic.literal(t = entry.timestampSeconds)
    if (identity.ip.nonEmpty) encoded.ip = identity.ip
    if (identity.shiki.nonEmpty) encoded.shiki = identity.shiki
    if (identity.aid.nonEmpty) encoded.aid = identity.aid
    encoded
  }.toJSArray

  private def decodeBoard(value: js.Dynamic, keys: Set[PostRateKey]): BoardSettings = {
    val fr = if (js.isUndefined(value.fr) || value.fr == null) PostRateSettings.DefaultFrSeconds else value.fr.asInstanceOf[Int]
    val checksFr = js.isUndefined(value.checksFr) || value.checksFr == null || value.checksFr.asInstanceOf[Boolean]
    BoardSettings(value.timecount.asInstanceOf[Int], value.timeclose.asInstanceOf[Int], value.samba24.asInstanceOf[Int], fr, keys, checksFr)
  }

  private def encodeKeys(keys: Set[PostRateKey]): String = PostRateKey.values.filter(keys.contains).map(_.name).mkString(",")

  private def text(value: js.Any): String =
    if (value == null || js.isUndefined(value)) "" else js.Dynamic.global.String(value).asInstanceOf[String]
}
