-- 掲示板（BBS.md）と PHOEBE・ActivityPub（PHOEBE.md）の DDL。
-- 節ごとに別のストレージ（D1 / SQLite-backed Durable Object）へ適用する。1つのデータベースに流すものではない。
-- 実際に適用するのは migrations/<DB>/ と ch3/src/main/scala/io/_3ch/ch3/do/schema/ で、この内容と一致させる。

/* =========================================================================
 * BBS D1
 * ======================================================================= */

-- 板・カテゴリ・スレッド一覧。設計は BBS.md。
-- 時刻は Unix ミリ秒（UTC）。thread_key だけは Unix 秒（スレッドの URL・dat 名と同じ値）。

CREATE TABLE categories (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL UNIQUE,
    sort_order INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE boards (
    board_id TEXT PRIMARY KEY NOT NULL CHECK (length(board_id) > 0),
    title TEXT NOT NULL,
    setting_txt TEXT NOT NULL DEFAULT '',
    head_txt TEXT NOT NULL DEFAULT '',
    categories_id INTEGER REFERENCES categories(id) ON DELETE RESTRICT, -- NULL = BBSMENU に載せない
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    last_posted_at INTEGER NOT NULL DEFAULT 0
);

-- 本文は Thread DO が正本。ここは一覧・検索・スレ立て規制用の写しで、setting_txt だけは正本。
CREATE TABLE threads (
    board_id TEXT NOT NULL REFERENCES boards(board_id) ON DELETE RESTRICT,
    thread_key INTEGER NOT NULL CHECK (thread_key > 0),
    subject TEXT NOT NULL,
    creater_id TEXT, -- スレタイ後ろの作成者ID
    resnum INTEGER NOT NULL DEFAULT 1 CHECK (resnum > 0),
    pv INTEGER NOT NULL DEFAULT 0 CHECK (pv >= 0),
    ccu INTEGER NOT NULL DEFAULT 0 CHECK (ccu >= 0),
    setting_txt TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active','stopped','deleted')),
    last_posted_at INTEGER NOT NULL,
    PRIMARY KEY (board_id, thread_key)
);
CREATE INDEX idx_threads_board_last_posted ON threads(board_id, last_posted_at);
CREATE INDEX idx_threads_last_posted ON threads(last_posted_at);

/* =========================================================================
 * PHOEBE D1
 * ======================================================================= */

-- PHOEBE D1: master data (draft, 2026-12-15)
-- Timestamps: Unix milliseconds UTC; IDs: application generated opaque TEXT.
-- No cross-database foreign keys. Password is an encoded password hash.

CREATE TABLE devices (
    id TEXT PRIMARY KEY NOT NULL,
    fingerprint TEXT NOT NULL UNIQUE,
    platform TEXT,
    architecture TEXT,
    hardware_concurrency INTEGER CHECK (hardware_concurrency > 0),
    screen_width INTEGER CHECK (screen_width > 0),
    screen_height INTEGER CHECK (screen_height > 0),
    created_at INTEGER NOT NULL
);

CREATE TABLE accounts (
    id TEXT PRIMARY KEY NOT NULL,
    username TEXT COLLATE NOCASE UNIQUE,
    devices_id TEXT REFERENCES devices(id) ON DELETE RESTRICT,
    name TEXT,
    password TEXT,
    email TEXT,
    email_verified_at INTEGER,
    client_id TEXT, -- UA at Turnstile verification; not an account identifier
    lv INTEGER NOT NULL DEFAULT 0 CHECK (lv BETWEEN 0 AND 10),
    session_limit INTEGER NOT NULL DEFAULT 5 CHECK (session_limit > 0),
    client_token_limit INTEGER NOT NULL DEFAULT 5 CHECK (client_token_limit > 0),
    client_token_per_ua_limit INTEGER NOT NULL DEFAULT 2 CHECK (client_token_per_ua_limit > 0),
    status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active','suspended','deleted')),
    note TEXT,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    CHECK (username IS NULL OR length(username) > 0),
    CHECK (client_id IS NULL OR (username IS NULL AND password IS NULL)),
    CHECK (password IS NULL OR (username IS NOT NULL AND email IS NOT NULL AND email_verified_at IS NOT NULL)),
    CHECK (email_verified_at IS NULL OR email IS NOT NULL)
);
-- Store a canonical email; uniqueness of verified email is a provisional policy.
CREATE UNIQUE INDEX uq_accounts_verified_email ON accounts(email) WHERE email_verified_at IS NOT NULL;

-- Public icon of a registered account. The image is stored in R2 as icons/<name>.png.
CREATE TABLE account_icons (
    accounts_id TEXT PRIMARY KEY NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    name TEXT NOT NULL UNIQUE, -- random; used in the public URL
    updated_at INTEGER NOT NULL
);

CREATE TABLE oauth_providers (
    id TEXT PRIMARY KEY NOT NULL,
    name TEXT NOT NULL,
    issuer TEXT NOT NULL UNIQUE,
    trust_level INTEGER NOT NULL DEFAULT 0 CHECK (trust_level BETWEEN 0 AND 10),
    is_enabled INTEGER NOT NULL DEFAULT 1 CHECK (is_enabled IN (0,1)),
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE TABLE oauth_identities (
    id TEXT PRIMARY KEY NOT NULL,
    accounts_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    oauth_providers_id TEXT NOT NULL REFERENCES oauth_providers(id) ON DELETE RESTRICT,
    subject TEXT NOT NULL,
    preferred_username TEXT,
    created_at INTEGER NOT NULL,
    UNIQUE (oauth_providers_id, subject)
);

CREATE TABLE email_verifications (
    id TEXT PRIMARY KEY NOT NULL,
    accounts_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    email TEXT NOT NULL,
    purpose TEXT NOT NULL CHECK (purpose IN ('register','login','change')),
    token_hash TEXT NOT NULL UNIQUE,
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL CHECK (expires_at > created_at),
    consumed_at INTEGER
);

CREATE TABLE roles (
    id TEXT PRIMARY KEY NOT NULL,
    name TEXT NOT NULL UNIQUE,
    description TEXT
);
INSERT INTO roles(id,name) VALUES
    ('REGULATER','REGULATER'), ('DELETER','DELETER'), ('INSPECTOR','INSPECTOR');

CREATE TABLE account_roles (
    id TEXT PRIMARY KEY NOT NULL,
    accounts_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    roles_id TEXT NOT NULL REFERENCES roles(id) ON DELETE RESTRICT,
    target_boards TEXT, -- canonical comma-separated board IDs; NULL = all boards
    created_at INTEGER NOT NULL,
    CHECK (target_boards IS NULL OR length(target_boards) > 0)
);
CREATE UNIQUE INDEX uq_account_roles_scope ON account_roles(accounts_id, roles_id, coalesce(target_boards,''));

/* =========================================================================
 * ACTIVITYPUB D1
 * ======================================================================= */

-- ActivityPub actors, signing keys, follows and blocks.
CREATE TABLE actors (
    id TEXT PRIMARY KEY NOT NULL, -- canonical ActivityPub actor URI
    type TEXT NOT NULL CHECK (type IN ('public','board_group','board_anonymous','external')),
    accounts_id TEXT UNIQUE, -- logical reference to PHOEBE D1 accounts.id
    board_id TEXT, -- logical reference to BBS D1 board
    preferred_username TEXT,
    name TEXT,
    inbox TEXT NOT NULL,
    shared_inbox TEXT,
    outbox TEXT,
    followers TEXT,
    following TEXT,
    document_json TEXT,
    fetched_at INTEGER,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    CHECK (type = 'external' OR preferred_username IS NOT NULL),
    CHECK (
        (type = 'public' AND accounts_id IS NOT NULL AND board_id IS NULL) OR
        (type IN ('board_group','board_anonymous') AND accounts_id IS NULL AND board_id IS NOT NULL) OR
        (type = 'external' AND accounts_id IS NULL AND board_id IS NULL)
    )
);
CREATE UNIQUE INDEX uq_actors_board_type ON actors(board_id,type) WHERE board_id IS NOT NULL;
CREATE UNIQUE INDEX uq_actors_local_username ON actors(preferred_username COLLATE NOCASE) WHERE type <> 'external';

-- Display-only star for external actors. No local permissions.
CREATE TABLE external_actor_caps (
    actors_id TEXT PRIMARY KEY NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    created_at INTEGER NOT NULL
);

CREATE TABLE actor_keys (
    id TEXT PRIMARY KEY NOT NULL, -- key URI
    actors_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    public_key TEXT NOT NULL,
    private_key_encrypted BLOB, -- only local actors; encryption key outside DB
    created_at INTEGER NOT NULL,
    revoked_at INTEGER
);

CREATE TABLE actor_follows (
    follower_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    following_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    activity_id TEXT UNIQUE,
    status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','accepted','rejected')),
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    PRIMARY KEY (follower_id,following_id),
    CHECK (follower_id <> following_id)
);

CREATE TABLE actor_blocks (
    blocker_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    blocked_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    created_at INTEGER NOT NULL,
    PRIMARY KEY (blocker_id,blocked_id),
    CHECK (blocker_id <> blocked_id)
);

-- Posts mapped to ActivityPub objects.
CREATE TABLE objects (
    id TEXT PRIMARY KEY NOT NULL, -- ActivityPub object URI
    actors_id TEXT NOT NULL REFERENCES actors(id),
    board_id TEXT NOT NULL, -- logical reference to BBS D1 board
    thread_key INTEGER NOT NULL,
    res_no INTEGER CHECK (res_no IS NULL OR res_no > 0), -- NULL while the post is being written
    community TEXT, -- external Group actor URI that owns the thread
    created_at INTEGER NOT NULL,
    deleted_at INTEGER
);
CREATE UNIQUE INDEX uq_objects_post ON objects(board_id,thread_key,res_no);
CREATE INDEX idx_objects_actor ON objects(actors_id,created_at);
CREATE INDEX idx_objects_threads ON objects(board_id,created_at) WHERE res_no = 1;

-- Activities waiting for delivery. Queue messages refer to these rows.
CREATE TABLE outbound_activities (
    id TEXT PRIMARY KEY NOT NULL, -- activity URI
    actors_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE, -- signer
    activity_json TEXT NOT NULL,
    created_at INTEGER NOT NULL
);
CREATE INDEX idx_outbound_activities_created ON outbound_activities(created_at);

CREATE INDEX idx_actor_keys_active ON actor_keys(actors_id,created_at) WHERE revoked_at IS NULL;
CREATE INDEX idx_actor_follows_following ON actor_follows(following_id,status);


/* =========================================================================
 * LOGGING D1
 * ======================================================================= */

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
CREATE INDEX idx_session_logs_ip ON session_logs(ip, created_at);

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
CREATE INDEX idx_client_token_logs_ip ON client_token_logs(ip, created_at);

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
CREATE INDEX idx_auth_failed_logs_ip ON auth_failed_logs(ip, created_at);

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



/* =========================================================================
 * Account DO (SQLite Backend Storage)
 * ======================================================================= */

-- Per-account SQLite-backed DO. Initialize once, then version migrations.
-- Singleton rows use id=1. accounts_id in sessions/tokens is explicit per BD.
CREATE TABLE client_tokens (
    id TEXT PRIMARY KEY NOT NULL,
    accounts_id TEXT NOT NULL, -- PHOEBE D1 logical reference
    token_hash TEXT NOT NULL UNIQUE,
    user_agent TEXT, -- populated on first successful binding
    scope TEXT NOT NULL, -- canonical scope string
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL CHECK (expires_at > created_at),
    bound_at INTEGER,
    revoked_at INTEGER,
    CHECK (bound_at IS NULL OR user_agent IS NOT NULL),
    UNIQUE (id,accounts_id)
);

CREATE TABLE sessions (
    id TEXT PRIMARY KEY NOT NULL,
    accounts_id TEXT NOT NULL,
    client_tokens_id TEXT UNIQUE,
    session_hash TEXT NOT NULL UNIQUE,
    type TEXT NOT NULL CHECK (type IN ('web','client')),
    user_agent TEXT,
    is_disabled INTEGER NOT NULL DEFAULT 0 CHECK (is_disabled IN (0,1)),
    last_posted INTEGER,
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL CHECK (expires_at > created_at),
    revoked_at INTEGER,
    FOREIGN KEY (client_tokens_id,accounts_id) REFERENCES client_tokens(id,accounts_id) ON DELETE RESTRICT,
    CHECK (type = 'client' OR client_tokens_id IS NULL),
    CHECK (client_tokens_id IS NULL OR user_agent IS NOT NULL),
    CHECK (revoked_at IS NULL OR is_disabled = 1)
);

-- Never bind a revoked, previously bound, or expired token. Bind in a DO transaction;
-- set bound_at and UA, issue session, enforce limits, enqueue audit together.
-- On either-side expiration/revocation, disable both; do not erase bound_at.

CREATE TABLE account_exps (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    post_count INTEGER NOT NULL DEFAULT 0 CHECK (post_count >= 0),
    lv_started_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE TABLE account_post_audits (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    last_posted_message TEXT,
    last_posted_message2 TEXT,
    last_created_subject TEXT,
    last_created_message TEXT,
    last_posted INTEGER,
    last_created INTEGER,
    recently_posts_lengths INTEGER NOT NULL DEFAULT 0 CHECK (recently_posts_lengths >= 0),
    recently_posts_counts INTEGER NOT NULL DEFAULT 0 CHECK (recently_posts_counts >= 0),
    recently_thread_creations_counts INTEGER NOT NULL DEFAULT 0 CHECK (recently_thread_creations_counts >= 0),
    recently_posts_count_started INTEGER,
    recently_thread_creations_count_started INTEGER
);

CREATE TABLE latest_posts (
    id INTEGER PRIMARY KEY,
    sessions_id TEXT REFERENCES sessions(id) ON DELETE SET NULL,
    board_id TEXT NOT NULL,
    thread_key INTEGER NOT NULL,
    res_no INTEGER NOT NULL CHECK (res_no > 0),
    created_at INTEGER NOT NULL,
    UNIQUE (board_id,thread_key,res_no)
);

-- Additional infrastructure proposal for retryable D1 updates/audit events.
CREATE TABLE outbox_events (
    id TEXT PRIMARY KEY NOT NULL,
    type TEXT NOT NULL,
    payload_json TEXT NOT NULL, -- never contains raw credential
    created_at INTEGER NOT NULL,
    next_attempt_at INTEGER NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0)
);


/* =========================================================================
 * Board DO (SQLite Backend Storage)
 * ======================================================================= */

-- 板ごとの DO。総合フィードは __top_feed__ の DO が全板のスレッドを持つため、board_id も主キーに含める。

-- スレッドフィード用に、最新 N スレ分の >>1 と最新 M 件を持つ。
CREATE TABLE recent_feed_posts (
    board_id TEXT NOT NULL,
    thread_key INTEGER NOT NULL,
    res_no INTEGER NOT NULL CHECK (res_no > 0),
    name TEXT NOT NULL,
    mail TEXT NOT NULL,
    date TEXT NOT NULL,
    id TEXT NOT NULL,
    message TEXT NOT NULL,
    subject TEXT, -- 以下3列は >>1 のみ
    pv INTEGER CHECK (pv >= 0),
    ccu INTEGER CHECK (ccu >= 0),
    created_at INTEGER NOT NULL,
    PRIMARY KEY (board_id, thread_key, res_no),
    CHECK ((res_no = 1) = (subject IS NOT NULL)),
    CHECK ((res_no = 1) = (pv IS NOT NULL)),
    CHECK ((res_no = 1) = (ccu IS NOT NULL))
);
CREATE INDEX idx_recent_feed_posts_created ON recent_feed_posts(created_at);

-- BBS_THREAD_TATESUGI 用のスレ立て履歴。id の新しい順に設定件数だけ見る。asn×region は2列の組で判定する。
CREATE TABLE thread_tatesugi_count (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    asn INTEGER CHECK (asn >= 0),
    region TEXT,
    device TEXT,
    created_at INTEGER NOT NULL
);

-- SMB48 の補助規制の別リスト。通常規制に掛かった投稿者のグループを1回ごとに1行残し、timecount × 1時間で消す。
CREATE TABLE post_rate_records (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    asn INTEGER CHECK (asn >= 0),
    region TEXT,
    device TEXT,
    created_at INTEGER NOT NULL
);


/* =========================================================================
 * Thread DO (SQLite Backend Storage)
 * ======================================================================= */

-- スレッドごとの DO。板IDとスレッドキーは DO の名前が表す。

CREATE TABLE posts (
    res_no INTEGER PRIMARY KEY CHECK (res_no > 0),
    name TEXT NOT NULL,
    mail TEXT NOT NULL,
    date TEXT NOT NULL,
    id TEXT NOT NULL,
    message TEXT NOT NULL,
    subject TEXT, -- >>1 のみ
    created_at INTEGER NOT NULL,
    object_id TEXT,
    is_revised INTEGER NOT NULL DEFAULT 0 CHECK (is_revised IN (0, 1)),
    CHECK ((res_no = 1) = (subject IS NOT NULL))
);

-- object_id は連合から届いた投稿の Object ID。同じ投稿が届き直しても、1度だけ書き込む。
CREATE UNIQUE INDEX posts_object_id ON posts(object_id) WHERE object_id IS NOT NULL;

-- 投稿者情報。レスと同じトランザクションで保存し、期限が来たらアラームで消す。
CREATE TABLE logs (
    res_no INTEGER PRIMARY KEY REFERENCES posts(res_no) ON DELETE CASCADE,
    account_id TEXT,
    sessions_id TEXT, -- Account DO sessions.id の論理参照
    actor_id TEXT, -- ACTIVITYPUB D1 actors.id の論理参照
    ip TEXT, -- 連合からの投稿は NULL
    client_port INTEGER,
    server_ip TEXT,
    server_port INTEGER,
    asn INTEGER CHECK (asn >= 0),
    country TEXT,
    region TEXT,
    devices_id TEXT,
    user_agent TEXT,
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL CHECK (expires_at > created_at)
);

CREATE TABLE meta (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    pv_count INTEGER NOT NULL DEFAULT 0 CHECK (pv_count >= 0),
    status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active','stopped','deleted'))
);

-- 別のスレッドから取り込んだときの移動元。移動の再実行を見分ける。
CREATE TABLE import_source (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    thread TEXT NOT NULL -- 板ID/スレッドキー
);
