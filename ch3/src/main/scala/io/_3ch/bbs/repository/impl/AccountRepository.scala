package io._3ch.bbs.repository.impl

import io._3ch.bbs.domain.entity.*
import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.external.sql.SqlText
import EntityRows.given
import io._3ch.common.domain.BoardId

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
       a.password IS NOT NULL AS has_password,
       (SELECT count(*) FROM oauth_identities i WHERE i.accounts_id = a.id) AS oauth_count,
       (SELECT max(p.trust_level) FROM oauth_identities i
          JOIN oauth_providers p ON p.id = i.oauth_providers_id
         WHERE i.accounts_id = a.id AND p.is_enabled = 1) AS oauth_trust
FROM accounts a WHERE a.id = ?1""",
    id
  )

  /**
    * ユーザー名から資格情報を取得します
    *
    * 大文字と小文字は区別しない
    *
    * @param env Workersの実行環境
    * @param username ユーザー名
    * @return 資格情報
    */
  def findCredential(env: WorkerEnv)(username: String): Future[Option[AccountCredential]] =
    sql(env).first[AccountCredential]("SELECT id, password, status, lv FROM accounts WHERE username = ?1", username)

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
  def findByDevice(env: WorkerEnv)(deviceId: String): Future[Vector[AccountSummary]] =
    sql(env).all[AccountSummary]("SELECT id, username, lv, status FROM accounts WHERE devices_id = ?1 ORDER BY created_at", deviceId)

  /**
    * ユーザー名の前方一致でアカウントを検索します
    *
    * @param env Workersの実行環境
    * @param prefix ユーザー名の先頭。`%` と `_` はLIKEのワイルドカードになる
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
WHERE id = ?1 AND username IS NULL AND password IS NULL AND status = 'active'""",
    id,
    clientId,
    now
  ).map(_ > 0)

  /**
    * ID/PASSのアカウントへ移行し、Client-IDを解除します
    *
    * パスワードが設定済み、または利用できないアカウントは変更しない
    *
    * @param id 内部アカウントID
    * @param username ユーザー名
    * @param passwordHash パスワードのハッシュ
    * @param email 認証済みのメールアドレス
    * @param now 現在時刻（Unixミリ秒）
    * @return 移行したか
    */
  def upgrade(env: WorkerEnv)(id: String, username: String, passwordHash: String, email: String, now: Long): Future[Boolean] =
    sql(env).execute(
      """UPDATE accounts
SET username = ?2, password = ?3, email = ?4, email_verified_at = ?5, client_id = NULL, updated_at = ?5
WHERE id = ?1 AND password IS NULL AND status = 'active'""",
      id,
      username,
      passwordHash,
      email,
      now
    ).map(_ > 0)

  /**
    * 認証済みのメールアドレスを変更します
    *
    * @param env Workersの実行環境
    * @param id 内部アカウントID
    * @param email 認証済みのメールアドレス
    * @param now 現在時刻（Unixミリ秒）
    * @return 変更したか
    */
  def updateEmail(env: WorkerEnv)(id: String, email: String, now: Long): Future[Boolean] = sql(env).execute(
    "UPDATE accounts SET email = ?2, email_verified_at = ?3, updated_at = ?3 WHERE id = ?1 AND status = 'active'",
    id,
    email,
    now
  ).map(_ > 0)

  /**
    * パスワードを解除します
    *
    * OAuthの連携が無いアカウントは変更しない
    *
    * @param env Workersの実行環境
    * @param id 内部アカウントID
    * @param now 現在時刻（Unixミリ秒）
    * @return 解除したか
    */
  def removePassword(env: WorkerEnv)(id: String, now: Long): Future[Boolean] = sql(env).execute(
    """UPDATE accounts SET password = NULL, updated_at = ?2
WHERE id = ?1 AND password IS NOT NULL AND EXISTS (SELECT 1 FROM oauth_identities WHERE accounts_id = ?1)""",
    id,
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

  private val columns = SqlText.columns[EmailVerification]()

  /**
    * メール認証を追加します
    *
    * @param env Workersの実行環境
    * @param verification メール認証
    * @param tokenHash トークンのハッシュ
    */
  def insert(env: WorkerEnv)(verification: EmailVerification, tokenHash: String): Future[Unit] =
    sql(env).insert("email_verifications", verification, extra = Seq("token_hash" -> tokenHash)).map(_ => ())

  /**
    * トークンのハッシュからメール認証を取得します
    *
    * @param env Workersの実行環境
    * @param tokenHash トークンのハッシュ
    * @return メール認証
    */
  def findByToken(env: WorkerEnv)(tokenHash: String): Future[Option[EmailVerification]] =
    sql(env).first[EmailVerification](s"SELECT $columns FROM email_verifications WHERE token_hash = ?1", tokenHash)

  /**
    * アカウントの直近の発行数を数えます
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @param since この時刻より後を対象にする（Unixミリ秒）
    * @return 発行数
    */
  def countIssued(env: WorkerEnv)(accountId: String, since: Long): Future[Int] = sql(env).values[Int](
    "SELECT count(*) AS n FROM email_verifications WHERE accounts_id = ?1 AND created_at > ?2",
    accountId,
    since
  ).map(_.headOption.getOrElse(0))

  /**
    * 失敗回数を1つ加算します
    *
    * @param env Workersの実行環境
    * @param id メール認証ID
    */
  def addFailure(env: WorkerEnv)(id: String): Future[Unit] =
    sql(env).execute("UPDATE email_verifications SET attempts = attempts + 1 WHERE id = ?1 AND consumed_at IS NULL", id).map(_ => ())

  /**
    * メール認証を使用済みにします
    *
    * 使用済み、期限切れ、失敗回数の上限に達したものは使えない
    *
    * @param env Workersの実行環境
    * @param id メール認証ID
    * @param now 現在時刻（Unixミリ秒）
    * @param maxAttempts 失敗回数の上限
    * @return 使用済みにしたメール認証
    */
  def consume(env: WorkerEnv)(id: String, now: Long, maxAttempts: Int): Future[Option[EmailVerification]] =
    sql(env).first[EmailVerification](
      s"""UPDATE email_verifications SET consumed_at = ?2
WHERE id = ?1 AND consumed_at IS NULL AND expires_at > ?2 AND attempts < ?3 RETURNING $columns""",
      id,
      now,
      maxAttempts
    )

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
    * @param env Workersの実行環境
    * @param provider プロバイダ
    */
  def insertProvider(env: WorkerEnv)(provider: OAuthProvider): Future[Unit] = sql(env).insert("oauth_providers", provider).map(_ => ())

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
    * 認証情報を追加します
    *
    * @param env Workersの実行環境
    * @param identity 認証情報
    */
  def insertIdentity(env: WorkerEnv)(identity: OAuthIdentity): Future[Unit] = sql(env).insert("oauth_identities", identity).map(_ => ())

  /**
    * アカウントの認証情報を連携順に取得します
    *
    * @param env Workersの実行環境
    * @param accountId 内部アカウントID
    * @return 認証情報
    */
  def findIdentities(env: WorkerEnv)(accountId: String): Future[Vector[OAuthIdentity]] = sql(env).all[OAuthIdentity](
    s"SELECT ${SqlText.columns[OAuthIdentity]()} FROM oauth_identities WHERE accounts_id = ?1 ORDER BY created_at",
    accountId
  )

  /**
    * 認証情報を解除します
    *
    * 最後の認証手段は解除しない
    *
    * @param env Workersの実行環境
    * @param id 認証情報ID
    * @param accountId 内部アカウントID
    * @return 解除したか
    */
  def deleteIdentity(env: WorkerEnv)(id: String, accountId: String): Future[Boolean] = sql(env).execute(
    """DELETE FROM oauth_identities
WHERE id = ?1 AND accounts_id = ?2
  AND ((SELECT password FROM accounts WHERE id = ?2) IS NOT NULL
       OR (SELECT count(*) FROM oauth_identities WHERE accounts_id = ?2) > 1)""",
    id,
    accountId
  ).map(_ > 0)
}

/**
  * 権限のリポジトリ
  */
object RoleRepository {
  private def sql(env: WorkerEnv): D1Sql = new D1Sql(env.PHOEBE_DB)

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
  def findByAccount(env: WorkerEnv)(accountId: String): Future[Vector[AccountRole]] =
    sql(env).all[AccountRole](s"SELECT $columns FROM account_roles WHERE accounts_id = ?1", accountId)

  /**
    * 権限を持つアカウントの付与情報を付与順に取得します
    *
    * @param env Workersの実行環境
    * @param role 権限
    * @return 付与情報
    */
  def findByRole(env: WorkerEnv)(role: Role): Future[Vector[AccountRole]] =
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
