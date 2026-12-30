package io._3ch.bbs.repository.d1

import io._3ch.bbs.domain.entity.{Actor, ActorFollow, ActorKey, ActorType, ExternalActorCap, FollowStatus}
import io._3ch.bbs.repository.sql.{D1Sql, SqlText}
import io._3ch.bbs.repository.sql.EntityRows.given
import io._3ch.common.domain.BoardId

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * Actorのリポジトリ
  *
  * @param sql ACTIVITYPUB D1
  */
final class ActorRepository(sql: D1Sql) {
  private val columns = SqlText.columns[Actor]()

  /**
    * ローカルのActorを追加します
    *
    * @param actor Actor
    */
  def insert(actor: Actor): Future[Unit] = sql.insert("actors", actor).map(_ => ())

  /**
    * 取得した外部Actorを保存します
    *
    * 既にあれば取得した内容で更新する。同じURIのローカルActorは変更しない
    *
    * @param actor 外部Actor
    * @return 保存したか
    */
  def upsertExternal(actor: Actor): Future[Boolean] = sql.insert(
    "actors",
    actor,
    suffix = """ON CONFLICT(id) DO UPDATE SET
  preferred_username = excluded.preferred_username, name = excluded.name, inbox = excluded.inbox,
  shared_inbox = excluded.shared_inbox, outbox = excluded.outbox, followers = excluded.followers, following = excluded.following,
  document_json = excluded.document_json, fetched_at = excluded.fetched_at, updated_at = excluded.updated_at
WHERE actors.type = 'external' AND excluded.type = 'external'"""
  ).map(_ > 0)

  /**
    * Actorを取得します
    *
    * @param id Actor URI
    * @return Actor
    */
  def find(id: String): Future[Option[Actor]] = sql.first[Actor](s"SELECT $columns FROM actors WHERE id = ?1", id)

  /**
    * ユーザー名からローカルのActorを取得します（WebFinger）
    *
    * 大文字と小文字は区別しない
    *
    * @param username ユーザー名
    * @return Actor
    */
  def findLocal(username: String): Future[Option[Actor]] = sql.first[Actor](
    s"SELECT $columns FROM actors WHERE preferred_username = ?1 COLLATE NOCASE AND type <> 'external'",
    username
  )

  /**
    * 板のActorを取得します
    *
    * @param board 板ID
    * @param kind Actorの種類
    * @return Actor
    */
  def findByBoard(board: BoardId, kind: ActorType): Future[Option[Actor]] =
    sql.first[Actor](s"SELECT $columns FROM actors WHERE board_id = ?1 AND type = ?2", board.value, kind.code)

  /**
    * アカウントの公開Actorを取得します
    *
    * @param accountId 内部アカウントID
    * @return Actor
    */
  def findByAccount(accountId: String): Future[Option[Actor]] =
    sql.first[Actor](s"SELECT $columns FROM actors WHERE accounts_id = ?1", accountId)

  /**
    * 外部Actorを★の表示対象にします
    *
    * 未取得のActorとローカルのActorは対象にしない
    *
    * @param id Actor URI
    * @param now 現在時刻（Unixミリ秒）
    * @return 登録したか
    */
  def grantCap(id: String, now: Long): Future[Boolean] = sql.execute(
    """INSERT INTO external_actor_caps(actors_id, created_at)
SELECT id, ?2 FROM actors WHERE id = ?1 AND type = 'external' ON CONFLICT(actors_id) DO NOTHING""",
    id,
    now
  ).map(_ > 0)

  /**
    * 外部Actorに★を表示するかを調べます
    *
    * @param id Actor URI
    * @return 表示するか
    */
  def hasCap(id: String): Future[Boolean] = sql.values[Boolean](
    """SELECT EXISTS (
  SELECT 1 FROM external_actor_caps c JOIN actors a ON a.id = c.actors_id WHERE c.actors_id = ?1 AND a.type = 'external'
) AS starred""",
    id
  ).map(_.contains(true))

  /**
    * ★の表示対象をActor URIの順に取得します
    *
    * @param after このActor URIより後を対象にする（空文字列は先頭から）
    * @param limit 件数
    * @return ★の表示対象
    */
  def findCaps(after: String, limit: Int): Future[Vector[ExternalActorCap]] = sql.all[ExternalActorCap](
    """SELECT c.actors_id, a.name, c.created_at FROM external_actor_caps c CROSS JOIN actors a ON a.id = c.actors_id
WHERE c.actors_id > ?1 AND a.type = 'external' ORDER BY c.actors_id LIMIT ?2""",
    after,
    limit
  )

  /**
    * ★の表示対象から外します
    *
    * @param id Actor URI
    * @return 外したか
    */
  def revokeCap(id: String): Future[Boolean] = sql.execute("DELETE FROM external_actor_caps WHERE actors_id = ?1", id).map(_ > 0)
}

/**
  * Actorの署名鍵のリポジトリ
  *
  * @param sql ACTIVITYPUB D1
  */
final class ActorKeyRepository(sql: D1Sql) {
  private val columns = SqlText.columns[ActorKey]()

  /**
    * 署名鍵を追加します
    *
    * @param key 署名鍵
    */
  def insert(key: ActorKey): Future[Unit] = sql.insert("actor_keys", key).map(_ => ())

  /**
    * 鍵URIから署名鍵を取得します
    *
    * 失効した鍵も返す
    *
    * @param id 鍵URI
    * @return 署名鍵
    */
  def find(id: String): Future[Option[ActorKey]] = sql.first[ActorKey](s"SELECT $columns FROM actor_keys WHERE id = ?1", id)

  /**
    * Actorの有効な署名鍵のうち最も新しいものを取得します
    *
    * @param actorId Actor URI
    * @return 署名鍵
    */
  def findActive(actorId: String): Future[Option[ActorKey]] = sql.first[ActorKey](
    s"SELECT $columns FROM actor_keys WHERE actors_id = ?1 AND revoked_at IS NULL ORDER BY created_at DESC LIMIT 1",
    actorId
  )

  /**
    * 署名鍵を失効させます
    *
    * @param id 鍵URI
    * @param now 現在時刻（Unixミリ秒）
    * @return 失効させたか
    */
  def revoke(id: String, now: Long): Future[Boolean] =
    sql.execute("UPDATE actor_keys SET revoked_at = ?2 WHERE id = ?1 AND revoked_at IS NULL", id, now).map(_ > 0)
}

/**
  * Actor間のフォローとブロックのリポジトリ
  *
  * @param sql ACTIVITYPUB D1
  */
final class ActorRelationRepository(sql: D1Sql) {

  /**
    * フォローを追加します
    *
    * 既にフォローしていれば追加しない
    *
    * @param follow フォロー
    * @return 追加したか
    */
  def insertFollow(follow: ActorFollow): Future[Boolean] =
    sql.insert("actor_follows", follow, suffix = "ON CONFLICT(follower_id, following_id) DO NOTHING").map(_ > 0)

  /**
    * 承認待ちのフォローに回答します
    *
    * @param activityId FollowのActivity ID
    * @param status 回答後の状態
    * @param now 現在時刻（Unixミリ秒）
    * @return 状態を変えたか
    */
  def answerFollow(activityId: String, status: FollowStatus, now: Long): Future[Boolean] = sql.execute(
    "UPDATE actor_follows SET status = ?2, updated_at = ?3 WHERE activity_id = ?1 AND status = 'pending'",
    activityId,
    status.code,
    now
  ).map(_ > 0)

  /**
    * 承認済みのフォロワーの配送先を取得します
    *
    * sharedInboxがあればそれを使い、重複は除く
    *
    * @param actorId フォローされる側のActor URI
    * @return inboxのURL
    */
  def findInboxes(actorId: String): Future[Vector[String]] = sql.values[String](
    """SELECT DISTINCT coalesce(a.shared_inbox, a.inbox) AS inbox
FROM actor_follows f JOIN actors a ON a.id = f.follower_id WHERE f.following_id = ?1 AND f.status = 'accepted'""",
    actorId
  )

  /**
    * Actorのフォローを古い順に取得します
    *
    * @param actorId フォローする側のActor URI
    * @return フォロー
    */
  def findFollowing(actorId: String): Future[Vector[ActorFollow]] = sql.all[ActorFollow](
    s"SELECT ${SqlText.columns[ActorFollow]()} FROM actor_follows WHERE follower_id = ?1 ORDER BY created_at",
    actorId
  )

  /**
    * フォローを解除します
    *
    * @param followerId フォローする側のActor URI
    * @param followingId フォローされる側のActor URI
    * @return 解除したか
    */
  def deleteFollow(followerId: String, followingId: String): Future[Boolean] =
    sql.execute("DELETE FROM actor_follows WHERE follower_id = ?1 AND following_id = ?2", followerId, followingId).map(_ > 0)

  /**
    * ブロックを追加します
    *
    * @param blockerId ブロックする側のActor URI
    * @param blockedId ブロックされる側のActor URI
    * @param now 現在時刻（Unixミリ秒）
    * @return 追加したか
    */
  def insertBlock(blockerId: String, blockedId: String, now: Long): Future[Boolean] = sql.execute(
    "INSERT INTO actor_blocks(blocker_id, blocked_id, created_at) VALUES (?1, ?2, ?3) ON CONFLICT(blocker_id, blocked_id) DO NOTHING",
    blockerId,
    blockedId,
    now
  ).map(_ > 0)

  /**
    * ブロックしているかを調べます
    *
    * @param blockerId ブロックする側のActor URI
    * @param blockedId ブロックされる側のActor URI
    * @return ブロックしているか
    */
  def isBlocked(blockerId: String, blockedId: String): Future[Boolean] = sql.values[Boolean](
    "SELECT EXISTS (SELECT 1 FROM actor_blocks WHERE blocker_id = ?1 AND blocked_id = ?2) AS blocked",
    blockerId,
    blockedId
  ).map(_.contains(true))
}
