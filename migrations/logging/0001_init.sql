-- Audit events: no FK to mutable/deleted entities or external DBs.
-- Event ID is generated once at origin and reused on retry (idempotency).
CREATE TABLE session_logs (
    id TEXT PRIMARY KEY NOT NULL,
    accounts_id TEXT,
    sessions_id TEXT,
    event TEXT NOT NULL, -- issued, login, revoked, expired, etc.
    auth_method TEXT,
    ip TEXT,
    user_agent TEXT,
    created_at INTEGER NOT NULL
);

CREATE TABLE client_token_logs (
    id TEXT PRIMARY KEY NOT NULL,
    accounts_id TEXT,
    client_tokens_id TEXT,
    sessions_id TEXT,
    result TEXT NOT NULL CHECK (result IN ('success','failure')),
    reason TEXT,
    ip TEXT,
    user_agent TEXT,
    created_at INTEGER NOT NULL
);

CREATE TABLE account_logs (
    id TEXT PRIMARY KEY NOT NULL,
    accounts_id TEXT,
    event TEXT NOT NULL, -- created, upgraded, suspended, lv_changed, etc.
    old_lv INTEGER CHECK (old_lv BETWEEN 0 AND 10),
    new_lv INTEGER CHECK (new_lv BETWEEN 0 AND 10),
    details_json TEXT, -- allowlisted, no secrets
    created_at INTEGER NOT NULL
);

CREATE TABLE mail_send_logs (
    id TEXT PRIMARY KEY NOT NULL,
    email_verifications_id TEXT,
    accounts_id TEXT,
    recipient_hash TEXT, -- keyed hash; raw address unnecessary for audit by default
    result TEXT NOT NULL CHECK (result IN ('success','failure')),
    reason TEXT,
    created_at INTEGER NOT NULL
);

CREATE TABLE auth_failed_logs (
    id TEXT PRIMARY KEY NOT NULL,
    accounts_id TEXT,
    devices_id TEXT,
    ip TEXT NOT NULL,
    user_agent TEXT,
    auth_method TEXT NOT NULL,
    reason TEXT NOT NULL,
    created_at INTEGER NOT NULL
);

CREATE TABLE admin_audits (
    id TEXT PRIMARY KEY NOT NULL,
    accounts_id TEXT NOT NULL, -- actor; not a FK
    roles TEXT NOT NULL, -- snapshot of actually exercised role(s) and scope, JSON
    operation TEXT NOT NULL,
    target_type TEXT,
    target_id TEXT,
    details_json TEXT,
    created_at INTEGER NOT NULL
);

-- 直近書き込み（全板）。新着ヘッドライン・管理画面・CoPiPe・広域の連投規制に使う。
-- 直近3600秒と最新500件のどちらにも入らない行を消す。expires_at は投稿者情報の保存期限で、件数によらず消す。
CREATE TABLE recent_posts (
    board_id TEXT NOT NULL,
    thread_key INTEGER NOT NULL,
    res_no INTEGER NOT NULL CHECK (res_no > 0),
    name TEXT NOT NULL,
    mail TEXT NOT NULL,
    date TEXT NOT NULL,
    id TEXT NOT NULL,
    message TEXT NOT NULL,
    subject TEXT, -- >>1 のみ
    copipe_level INTEGER, -- copipe_hash を求めた畳み込みレベル（BBS_COPIPE）
    copipe_hash TEXT, -- 畳み込んだ本文の MD5
    account_id TEXT, -- PHOEBE D1 accounts.id の論理参照
    actor_id TEXT, -- ACTIVITYPUB D1 actors.id の論理参照
    ip TEXT, -- 連合からの投稿は NULL
    client_port INTEGER,
    server_ip TEXT,
    server_port INTEGER,
    asn INTEGER CHECK (asn >= 0),
    country TEXT,
    region TEXT,
    devices_id TEXT, -- PHOEBE D1 devices.id の論理参照
    user_agent TEXT,
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL CHECK (expires_at > created_at),
    PRIMARY KEY (board_id, thread_key, res_no),
    CHECK ((res_no = 1) = (subject IS NOT NULL)),
    CHECK ((copipe_level IS NULL) = (copipe_hash IS NULL))
);
CREATE INDEX idx_recent_posts_created ON recent_posts(created_at);

-- 規制に掛かった記録。規制ログ、We hate Continuous の別リスト（補助規制）、焼規制の回数判定に使う。
CREATE TABLE regulation_logs (
    id TEXT PRIMARY KEY NOT NULL,
    rule TEXT NOT NULL, -- continuous, copipe, multi_post, thread_tatesugi など
    is_enforced INTEGER NOT NULL CHECK (is_enforced IN (0,1)), -- 0 = BBS_REGULATION_LOG_ONLY による記録のみ
    board_id TEXT NOT NULL,
    thread_key INTEGER, -- スレ立ての規制では NULL
    account_id TEXT,
    ip TEXT,
    asn INTEGER CHECK (asn >= 0),
    region TEXT,
    devices_id TEXT,
    counted_until INTEGER, -- 別リストに数える期限（timecount 時間後）。NULL = 数えない
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL CHECK (expires_at > created_at)
);
CREATE INDEX idx_regulation_logs_account ON regulation_logs(account_id, created_at);
CREATE INDEX idx_regulation_logs_counted ON regulation_logs(counted_until) WHERE counted_until IS NOT NULL;
