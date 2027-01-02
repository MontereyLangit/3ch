package io._3ch.ch3.repository.impl

import io._3ch.ch3.model.entity.*
import io._3ch.ch3.external.cloudflare.WorkerEnv
import io._3ch.ch3.external.sql.{SqlParam, SqlText}
import EntityRows.given
import io._3ch.ch3.common.model.BoardId

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 端末のリポジトリ
  */
object DeviceRepository {
  private def sql(env: WorkerEnv): D1Sql = new D1Sql(env.PHOEBE_DB)

  /**
    * 端末を登録し、端末IDを返します
    *
    * 同じフィンガープリントの端末があれば、その端末IDを返す
    *
    * @param env Workersの実行環境
    * @param device 端末
    * @return 端末ID
    */
  def register(env: WorkerEnv)(device: Device): Future[Option[String]] = for {
    _ <- sql(env).insert("devices", device, suffix = "ON CONFLICT(fingerprint) DO NOTHING")
    ids <- sql(env).values[String]("SELECT id FROM devices WHERE fingerprint = ?1", device.fingerprint)
  } yield ids.headOption
}

/**
  * アカウントのリポジトリ
  */
object AccountRepository {
  private def sql(env: WorkerEnv): D1Sql = new D1Sql(env.PHOEBE_DB)

  /**
    * 未認証のアカウントを作成します
    *
    * @param env Workersの実行環境
    * @param id 内部アカウントID
    * @param deviceId 端末ID
    * @param now 現在時刻（Unixミリ秒）
    */
  def create(env: WorkerEnv)(id: String, deviceId: Option[String], now: Long): Future[Unit] =
    sql(env).execute("INSERT INTO accounts(id, devices_id, created_at, updated_at) VALUES (?1, ?2, ?3, ?3)", id, deviceId, now).map(_ => ())

  /**
    * アカウントを取得します
    *
    * @param env Workersの実行環境
    * @param id 内部アカウントID
    * @return アカウント
    */
  def find(env: WorkerEnv)(id: String): Future[Option[Account]] =
    sql(env).first[Account](s"SELECT ${SqlText.columns[Account]()} FROM accounts WHERE id = ?1", id)

  /**
    * アカウントが持つ認証手段を取得します
    *
    * @param env Workersの実行環境
    * @param id 内部アカウントID
    * @return 認証手段
    */
  def findAuthState(env: WorkerEnv)(id: String): Future[Option[AccountAuthState]] = sql(env).first[AccountAuthState](
    """SELECT a.id, a.status, a.lv, a.username,
       a.client_id IS NOT NULL AS has_client_id,
       a.username IS NOT NULL AND a.email_verified_at IS NOT NULL AS has_email,
       (SELECT count(*) FROM oauth_identities i WHERE i.accounts_id = a.id) AS oauth_count,
       (SELECT max(p.trust_level) FROM oauth_identities i
          JOIN oauth_providers p ON p.id = i.oauth_providers_id
         WHERE i.accounts_id = a.id AND p.is_enabled = 1) AS oauth_trust
FROM accounts a WHERE a.id = ?1""",
    id
  )

  /**
    * ユーザー名が使われているかを調べます
    *
    * 大文字と小文字は区別しない
    *
    * @param env Workersの実行環境
    * @param username ユーザー名
    * @return 使われているか
    */
  def existsUsername(env: WorkerEnv)(username: String): Future[Boolean] =
    sql(env).values[Int]("SELECT 1 AS taken FROM accounts WHERE username = ?1", username).map(_.nonEmpty)

  /**
    * 認証済みのメールアドレスを持つアカウントを取得します
    *
    * @param env Workersの実行環境
    * @param email 正規化したメールアドレス
    * @return アカウント
    */
  def findByVerifiedEmail(env: WorkerEnv)(email: String): Future[Option[AccountSummary]] =
    sql(env).first[AccountSummary](
      "SELECT id, username, lv, status FROM accounts WHERE email = ?1 AND email_verified_at IS NOT NULL",
      email
    )

  /**
    * 端末に紐づくアカウントを作成順に取得します
    *
    * @param env Workersの実行環境
    * @param deviceId 端末ID
    * @return アカウント
    */
  def listByDevice(env: WorkerEnv)(deviceId: String): Future[Vector[AccountSummary]] =
    sql(env).all[AccountSummary]("SELECT id, username, lv, status FROM accounts WHERE devices_id = ?1 ORDER BY created_at", deviceId)

  /**
    * ユーザー名の前方一致でアカウントを検索します
    *
    * prefix の `%` と `_` はLIKEのワイルドカードになる
    *
    * @param env Workersの実行環境
    * @param prefix ユーザー名の先頭
    * @param limit 件数
    * @return ユーザー名順のアカウント
    */
  def searchByUsername(env: WorkerEnv)(prefix: String, limit: Int): Future[Vector[AccountSummary]] =
    sql(env).all[AccountSummary](
      "SELECT id, username, lv, status FROM accounts WHERE username LIKE ?1 ORDER BY username LIMIT ?2",
      prefix + "%",
      limit
    )

  /**
    * 端末を紐づけます
    *
    * 紐づけ済みのアカウントは変更しない
    *
    * @param env Workersの実行環境
    * @param id 内部アカウントID
    * @param deviceId 端末ID
    * @param now 現在時刻（Unixミリ秒）
    * @return 紐づけたか
    */
  def bindDevice(env: WorkerEnv)(id: String, deviceId: String, now: Long): Future[Boolean] =
    sql(env).execute("UPDATE accounts SET devices_id = ?2, updated_at = ?3 WHERE id = ?1 AND devices_id IS NULL", id, deviceId, now).map(_ >
      0)

  /**
    * Client-IDで認証済みにします
    *
    * 正式登録済み、または利用できないアカウントは変更しない
    *
    * @param env Workersの実行環境
    * @param id 内部アカウントID
    * @param clientId 認証時のUser-Agent
    * @param now 現在時刻（Unixミリ秒）
    * @return 認証済みにしたか
    */
  def authenticateClient(env: WorkerEnv)(id: String, clientId: String, now: Long): Future[Boolean] = sql(env).execute(
    """UPDATE accounts SET client_id = ?2, updated_at = ?3
WHERE id = ?1 AND username IS NULL AND password IS NULL AND status = 'active'
  AND NOT EXISTS (SELECT 1 FROM oauth_identities WHERE accounts_id = ?1)""",
    id,
    clientId,
    now
  ).map(_ > 0)

  /**
    * メール認証で正式に登録し、Client-IDを解除します
    *
    * 登録済み、利用できないアカウント、使われているユーザー名とメールアドレスでは変更しない
    *
    * @param env Workersの実行環境
    * @param id 内部アカウントID
    * @param username ユーザー名
    * @param email 正規化した確認済みのメールアドレス
    * @param now 現在時刻（Unixミリ秒）
    * @return 登録したか
    */
  def register(env: WorkerEnv)(id: String, username: String, email: String, now: Long): Future[Boolean] = sql(env).execute(
    """UPDATE accounts
SET username = ?2, email = ?3, email_verified_at = ?4, client_id = NULL, updated_at = ?4
WHERE id = ?1 AND username IS NULL AND status = 'active'
  AND NOT EXISTS (SELECT 1 FROM accounts WHERE username = ?2)
  AND NOT EXISTS (SELECT 1 FROM accounts WHERE email = ?3 AND email_verified_at IS NOT NULL)""",
    id,
    username,
    email,
    now
  ).map(_ > 0)

  /**
    * 確認済みのメールアドレスを変更するか、追加します
    *
    * 利用できないアカウント、ユーザー名が未定のアカウント、他のアカウントが使うメールアドレスでは変更しない
    *
    * @param env Workersの実行環境
    * @param id 内部アカウントID
    * @param email 正規化した確認済みのメールアドレス
    * @param now 現在時刻（Unixミリ秒）
    * @return 変更したか
    */
  def updateEmail(env: WorkerEnv)(id: String, email: String, now: Long): Future[Boolean] = sql(env).execute(
    """UPDATE accounts SET email = ?2, email_verified_at = ?3, updated_at = ?3
WHERE id = ?1 AND username IS NOT NULL AND status = 'active'
  AND NOT EXISTS (SELECT 1 FROM accounts WHERE email = ?2 AND email_verified_at IS NOT NULL AND id <> ?1)""",
    id,
    email,
    now
  ).map(_ > 0)

  /**
    * OAuthだけで登録したアカウントのユーザー名を決めます
    *
    * 決定済みのユーザー名は変更しない
    * 利用できないアカウントと、使われているユーザー名でも変更しない
    *
    * @param env Workersの実行環境
    * @param id 内部アカウントID
    * @param username ユーザー名
    * @param now 現在時刻（Unixミリ秒）
    * @return 決めたか
    */
  def chooseUsername(env: WorkerEnv)(id: String, username: String, now: Long): Future[Boolean] = sql(env).execute(
    """UPDATE accounts SET username = ?2, updated_at = ?3
WHERE id = ?1 AND username IS NULL AND client_id IS NULL AND status = 'active'
  AND EXISTS (SELECT 1 FROM oauth_identities WHERE accounts_id = ?1)
  AND NOT EXISTS (SELECT 1 FROM accounts WHERE username = ?2)""",
    id,
    username,
    now
  ).map(_ > 0)

  /**
    * Lvを変更します
    *
    * 現在のLvが変更前の値と違うときは変更しない
    *
    * @param env Workersの実行環境
    * @param id 内部アカウントID
    * @param from 変更前のLv
    * @param to 変更後のLv
    * @param now 現在時刻（Unixミリ秒）
    * @return 変更したか
    */
  def updateLv(env: WorkerEnv)(id: String, from: Int, to: Int, now: Long): Future[Boolean] =
    sql(env).execute("UPDATE accounts SET lv = ?3, updated_at = ?4 WHERE id = ?1 AND lv = ?2", id, from, to, now).map(_ > 0)

  /**
    * セッションと専ブラトークンの上限を変更します
    *
    * @param env Workersの実行環境
    * @param id 内部アカウントID
    * @param sessions 同時セッション数の上限
    * @param clientTokens 専ブラトークン数の上限
    * @param clientTokensPerUa 同じUser-Agentの専ブラトークン数の上限
    * @param now 現在時刻（Unixミリ秒）
    * @return 変更したか
    */
  def updateLimits(env: WorkerEnv)(id: String, sessions: Int, clientTokens: Int, clientTokensPerUa: Int, now: Long): Future[Boolean] =
    sql(env).execute(
      """UPDATE accounts SET session_limit = ?2, client_token_limit = ?3, client_token_per_ua_limit = ?4, updated_at = ?5
WHERE id = ?1""",
      id,
      sessions,
      clientTokens,
      clientTokensPerUa,
      now
    ).map(_ > 0)

  /**
    * 状態を変更します
    *
    * @param env Workersの実行環境
    * @param id 内部アカウントID
    * @param status 状態
    * @param now 現在時刻（Unixミリ秒）
    * @return 変更したか
    */
  def updateStatus(env: WorkerEnv)(id: String, status: AccountStatus, now: Long): Future[Boolean] =
    sql(env).execute("UPDATE accounts SET status = ?2, updated_at = ?3 WHERE id = ?1 AND status <> ?2", id, status.code, now).map(_ > 0)
}

/**
  * メール認証のリポジトリ
  */
object EmailVerificationRepository {
  private def sql(env: WorkerEnv): D1Sql = new D1Sql(env.PHOEBE_DB)

  /** email_verifications表から読む列 */
  private val columns = SqlText.columns[EmailVerification]()

  /**
    * 送信回数の上限内なら、メール認証を追加します
    *
    * 上限は同じアカウントか同じ宛先への発行数で数える
    * 判定と追加は1つのSQL文で行うので、同時に要求しても上限を超えない
    *
    * @param env Workersの実行環境
    * @param verification メール認証
    * @param tokenHash 確認コードの鍵付きハッシュ
    * @param limits 期間（ミリ秒）と、その期間に許す発行数の組
    * @return 追加したか
    */
  def insert(env: WorkerEnv)(verification: EmailVerification, tokenHash: String, limits: Vector[(Long, Int)]): Future[Boolean] = {
    val fixed = Vector[SqlParam](
      verification.id,
      verification.accountsId,
      verification.email,
      verification.purpose.code,
      tokenHash,
      verification.createdAt,
      verification.expiresAt
    )
    val conditions = limits.indices.map { index =>
      val position = fixed.length + index * 2 + 1
      s"(SELECT count(*) FROM email_verifications WHERE (accounts_id = ?2 OR email = ?3) AND created_at > ?$position) < ?${position + 1}"
    }
    val params = limits.flatMap { case (window, limit) => Vector[SqlParam](verification.createdAt - window, limit) }
    sql(env).execute(
      s"""INSERT INTO email_verifications(id, accounts_id, email, purpose, token_hash, created_at, expires_at)
SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7 WHERE ${conditions.mkString(" AND ")}""",
      (fixed ++ params)*
    ).map(_ > 0)
  }

  /**
    * 確認コードを試し、一致すればメール認証を使用済みにします
    *
    * 回数の加算と一致の判定を1つのSQL文で行うので、同時に試しても上限を超えず、使えるのは一度だけ
    * 使用済み、期限切れ、回数の上限に達したものはNone
    *
    * @param env Workersの実行環境
    * @param id メール認証ID
    * @param tokenHash 確認コードの鍵付きハッシュ
    * @param now 現在時刻（Unixミリ秒）
    * @param maxAttempts 試せる回数
    * @return 試した後のメール認証（一致したときだけconsumedAtを持つ）
    */
  def confirm(env: WorkerEnv)(id: String, tokenHash: String, now: Long, maxAttempts: Int): Future[Option[EmailVerification]] =
    sql(env).first[EmailVerification](
      s"""UPDATE email_verifications
SET attempts = attempts + 1, consumed_at = CASE WHEN token_hash = ?2 THEN ?3 ELSE NULL END
WHERE id = ?1 AND consumed_at IS NULL AND expires_at > ?3 AND attempts < ?4 RETURNING $columns""",
      id,
      tokenHash,
      now,
      maxAttempts
    )

  /**
    * アカウントの未使用のメール認証を、すべて使えなくします
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param now 現在時刻（Unixミリ秒）
    */
  def invalidate(env: WorkerEnv)(accountId: String, now: Long): Future[Unit] =
    sql(env).execute("UPDATE email_verifications SET consumed_at = ?2 WHERE accounts_id = ?1 AND consumed_at IS NULL", accountId, now)
      .map(_ => ())

  /**
    * 期限切れのメール認証を削除します
    *
    * @param env Workersの実行環境
    * @param now 現在時刻（Unixミリ秒）
    * @param limit 1回に削除する件数
    * @return 削除した件数
    */
  def deleteExpired(env: WorkerEnv)(now: Long, limit: Int): Future[Int] = sql(env).execute(
    "DELETE FROM email_verifications WHERE id IN (SELECT id FROM email_verifications WHERE expires_at <= ?1 LIMIT ?2)",
    now,
    limit
  )
}

/**
  * OAuthのプロバイダと認証情報のリポジトリ
  */
object OAuthRepository {
  private def sql(env: WorkerEnv): D1Sql = new D1Sql(env.PHOEBE_DB)

  /**
    * プロバイダを追加します
    *
    * IDか発行者が同じプロバイダがあれば何もしない
    *
    * @param env Workersの実行環境
    * @param provider プロバイダ
    */
  def insertProvider(env: WorkerEnv)(provider: OAuthProvider): Future[Unit] = sql(env).insert(
    "oauth_providers",
    provider,
    suffix = "ON CONFLICT DO NOTHING"
  ).map(_ => ())

  /**
    * 発行者からプロバイダを取得します
    *
    * @param env Workersの実行環境
    * @param issuer 発行者
    * @return プロバイダ
    */
  def findProvider(env: WorkerEnv)(issuer: String): Future[Option[OAuthProvider]] =
    sql(env).first[OAuthProvider](s"SELECT ${SqlText.columns[OAuthProvider]()} FROM oauth_providers WHERE issuer = ?1", issuer)

  /**
    * プロバイダの利用者IDからアカウントを取得します
    *
    * @param env Workersの実行環境
    * @param providerId プロバイダID
    * @param subject プロバイダ側の利用者ID
    * @return アカウント
    */
  def findAccount(env: WorkerEnv)(providerId: String, subject: String): Future[Option[AccountSummary]] = sql(env).first[AccountSummary](
    """SELECT a.id, a.username, a.lv, a.status
FROM oauth_identities i JOIN accounts a ON a.id = i.accounts_id WHERE i.oauth_providers_id = ?1 AND i.subject = ?2""",
    providerId,
    subject
  )

  /**
    * 認証情報をアカウントに連携し、Client-IDを解除します
    *
    * 外部アカウントが連携済みか、アカウントを利用できなければ何も変えない
    * すべてを1つのトランザクションで行う
    *
    * @param env Workersの実行環境
    * @param identity 認証情報
    * @param create アカウントを新しく作るか
    * @return 連携したか
    */
  def linkIdentity(env: WorkerEnv)(identity: OAuthIdentity, create: Boolean): Future[Boolean] = {
    val unlinked = "NOT EXISTS (SELECT 1 FROM oauth_identities WHERE oauth_providers_id = ?2 AND subject = ?3)"
    val account = Option.when(create)((
      s"INSERT INTO accounts(id, created_at, updated_at) SELECT ?1, ?4, ?4 WHERE $unlinked",
      Seq[SqlParam](identity.accountsId, identity.oauthProvidersId, identity.subject, identity.createdAt)
    ))
    val link = (
      s"""INSERT INTO oauth_identities(accounts_id, oauth_providers_id, subject, id, preferred_username, created_at)
SELECT ?1, ?2, ?3, ?4, ?5, ?6
WHERE $unlinked AND EXISTS (SELECT 1 FROM accounts WHERE id = ?1 AND status = 'active')""",
      Seq[SqlParam](
        identity.accountsId,
        identity.oauthProvidersId,
        identity.subject,
        identity.id,
        identity.preferredUsername,
        identity.createdAt
      )
    )
    val upgrade = (
      "UPDATE accounts SET client_id = NULL, updated_at = ?3 WHERE id = ?1 AND EXISTS (SELECT 1 FROM oauth_identities WHERE id = ?2)",
      Seq[SqlParam](identity.accountsId, identity.id, identity.createdAt)
    )
    sql(env).batch((account.toList ++ List(link, upgrade))*).map(_.lastOption.exists(_ > 0))
  }

  /**
    * アカウントの認証情報を連携順に取得します
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @return 認証情報
    */
  def listIdentities(env: WorkerEnv)(accountId: String): Future[Vector[OAuthIdentity]] = sql(env).all[OAuthIdentity](
    s"SELECT ${SqlText.columns[OAuthIdentity]()} FROM oauth_identities WHERE accounts_id = ?1 ORDER BY created_at",
    accountId
  )

  /**
    * 認証情報を解除します
    *
    * 最後の認証手段は解除しない
    * 無効にしたプロバイダと、設定から外したプロバイダの連携は、残る認証手段に数えない
    *
    * @param env Workersの実行環境
    * @param id 認証情報ID
    * @param accountId 内部アカウントID
    * @param issuers 設定済みのプロバイダの発行者
    * @return 解除したか
    */
  def deleteIdentity(env: WorkerEnv)(id: String, accountId: String, issuers: Vector[String]): Future[Boolean] = {
    val usable = issuers.indices.map(index => s"?${index + 3}").mkString(", ")
    sql(env).execute(
      s"""DELETE FROM oauth_identities
WHERE id = ?1 AND accounts_id = ?2
  AND (EXISTS (SELECT 1 FROM accounts WHERE id = ?2 AND username IS NOT NULL AND email_verified_at IS NOT NULL)
       OR EXISTS (SELECT 1 FROM oauth_identities i JOIN oauth_providers p ON p.id = i.oauth_providers_id
                  WHERE i.accounts_id = ?2 AND i.id <> ?1 AND p.is_enabled = 1 AND p.issuer IN ($usable)))""",
      Seq[SqlParam](id, accountId) ++ issuers*
    ).map(_ > 0)
  }
}

/**
  * 権限のリポジトリ
  */
object RoleRepository {
  private def sql(env: WorkerEnv): D1Sql = new D1Sql(env.PHOEBE_DB)

  /** account_roles表から読む列 */
  private val columns = SqlText.columns[AccountRole]()

  /**
    * 権限を付与します
    *
    * @param env Workersの実行環境
    * @param role 付与する権限
    */
  def grant(env: WorkerEnv)(role: AccountRole): Future[Unit] = sql(env).insert("account_roles", role).map(_ => ())

  /**
    * アカウントの権限を取得します
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @return 権限
    */
  def listByAccount(env: WorkerEnv)(accountId: String): Future[Vector[AccountRole]] =
    sql(env).all[AccountRole](s"SELECT $columns FROM account_roles WHERE accounts_id = ?1", accountId)

  /**
    * 権限を持つアカウントの付与情報を付与順に取得します
    *
    * @param env Workersの実行環境
    * @param role 権限
    * @return 付与情報
    */
  def listByRole(env: WorkerEnv)(role: Role): Future[Vector[AccountRole]] =
    sql(env).all[AccountRole](s"SELECT $columns FROM account_roles WHERE roles_id = ?1 ORDER BY created_at", role.code)

  /**
    * 板で権限を行使できるかを調べます
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param role 権限
    * @param board 板ID
    * @return 行使できるか
    */
  def isAllowed(env: WorkerEnv)(accountId: String, role: Role, board: BoardId): Future[Boolean] = sql(env).values[Boolean](
    """SELECT EXISTS (
  SELECT 1 FROM account_roles
  WHERE accounts_id = ?1 AND roles_id = ?2
    AND (target_boards IS NULL OR instr(',' || target_boards || ',', ',' || ?3 || ',') > 0)
) AS allowed""",
    accountId,
    role.code,
    board.value
  ).map(_.contains(true))

  /**
    * 付与した権限を取り消します
    *
    * @param env Workersの実行環境
    * @param id 付与ID
    * @return 取り消したか
    */
  def revoke(env: WorkerEnv)(id: String): Future[Boolean] = sql(env).execute("DELETE FROM account_roles WHERE id = ?1", id).map(_ > 0)
}
