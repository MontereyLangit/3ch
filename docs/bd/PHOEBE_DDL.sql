-- Design reference: execute each storage section in its own database.
-- This combined document is not a single-database migration.

/* =========================================================================
 * BBS D1
 * ======================================================================= */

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
CREATE INDEX idx_accounts_devices ON accounts(devices_id);
-- Store a canonical email; uniqueness of verified email is a provisional policy.
CREATE UNIQUE INDEX uq_accounts_verified_email ON accounts(email) WHERE email_verified_at IS NOT NULL;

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
CREATE INDEX idx_oauth_identities_accounts ON oauth_identities(accounts_id);

CREATE TABLE email_verifications (
    id TEXT PRIMARY KEY NOT NULL,
    accounts_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    email TEXT NOT NULL,
    purpose TEXT NOT NULL CHECK (purpose IN ('register','change')),
    token_hash TEXT NOT NULL UNIQUE,
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL CHECK (expires_at > created_at),
    consumed_at INTEGER
);
CREATE INDEX idx_email_verifications_accounts ON email_verifications(accounts_id, created_at DESC);
CREATE INDEX idx_email_verifications_expiry ON email_verifications(expires_at);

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
CREATE INDEX idx_account_roles_roles ON account_roles(roles_id);

CREATE TABLE cap_roles (
    id TEXT PRIMARY KEY NOT NULL,
    name TEXT NOT NULL UNIQUE,
    description TEXT
);
INSERT INTO cap_roles(id,name) VALUES ('ADMIN','ADMIN'),('NORMAL','NORMAL'),('PLUS','PLUS');

CREATE TABLE caps (
    id TEXT PRIMARY KEY NOT NULL,
    name TEXT NOT NULL,
    target_boards TEXT,
    cap_roles_id TEXT NOT NULL REFERENCES cap_roles(id) ON DELETE RESTRICT,
    last_posted INTEGER, -- eventual summary only; not a synchronous posting write
    is_disabled INTEGER NOT NULL DEFAULT 0 CHECK (is_disabled IN (0,1)),
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    CHECK (target_boards IS NULL OR length(target_boards) > 0)
);
CREATE INDEX idx_caps_cap_roles ON caps(cap_roles_id);

CREATE TABLE account_caps (
    accounts_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    caps_id TEXT NOT NULL REFERENCES caps(id) ON DELETE CASCADE,
    created_at INTEGER NOT NULL,
    PRIMARY KEY (accounts_id, caps_id)
);
CREATE INDEX idx_account_caps_caps ON account_caps(caps_id);

-- ActivityPub actors (can be moved to a separate federation D1).
-- Apply to PHOEBE D1 initially, or independently to a federation D1.
-- Logical references to accounts/boards: intentionally no FK for portability.
CREATE TABLE actors (
    id TEXT PRIMARY KEY NOT NULL, -- canonical ActivityPub actor URI
    type TEXT NOT NULL CHECK (type IN ('public','board_group','board_anonymous','external')),
    accounts_id TEXT UNIQUE,
    board_id TEXT,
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

CREATE TABLE actor_keys (
    id TEXT PRIMARY KEY NOT NULL, -- key URI
    actors_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    public_key TEXT NOT NULL,
    private_key_encrypted BLOB, -- only local actors; encryption key outside DB
    created_at INTEGER NOT NULL,
    revoked_at INTEGER
);
CREATE INDEX idx_actor_keys_actor ON actor_keys(actors_id,revoked_at);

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
CREATE INDEX idx_actor_follows_following ON actor_follows(following_id,status);

CREATE TABLE actor_blocks (
    blocker_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    blocked_id TEXT NOT NULL REFERENCES actors(id) ON DELETE CASCADE,
    created_at INTEGER NOT NULL,
    PRIMARY KEY (blocker_id,blocked_id),
    CHECK (blocker_id <> blocked_id)
);
CREATE INDEX idx_actor_blocks_blocked ON actor_blocks(blocked_id);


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
CREATE INDEX idx_session_logs_account ON session_logs(accounts_id,created_at DESC);
CREATE INDEX idx_session_logs_session ON session_logs(sessions_id,created_at DESC);
CREATE INDEX idx_session_logs_created ON session_logs(created_at);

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
CREATE INDEX idx_client_token_logs_account ON client_token_logs(accounts_id,created_at DESC);
CREATE INDEX idx_client_token_logs_token ON client_token_logs(client_tokens_id,created_at DESC);
CREATE INDEX idx_client_token_logs_created ON client_token_logs(created_at);

CREATE TABLE account_logs (
    id TEXT PRIMARY KEY NOT NULL,
    accounts_id TEXT,
    event TEXT NOT NULL, -- created, upgraded, suspended, lv_changed, etc.
    old_lv INTEGER CHECK (old_lv BETWEEN 0 AND 10),
    new_lv INTEGER CHECK (new_lv BETWEEN 0 AND 10),
    details_json TEXT, -- allowlisted, no secrets
    created_at INTEGER NOT NULL
);
CREATE INDEX idx_account_logs_account ON account_logs(accounts_id,created_at DESC);
CREATE INDEX idx_account_logs_created ON account_logs(created_at);

CREATE TABLE mail_send_logs (
    id TEXT PRIMARY KEY NOT NULL,
    email_verifications_id TEXT,
    accounts_id TEXT,
    recipient_hash TEXT, -- keyed hash; raw address unnecessary for audit by default
    result TEXT NOT NULL CHECK (result IN ('success','failure')),
    reason TEXT,
    created_at INTEGER NOT NULL
);
CREATE INDEX idx_mail_send_logs_account ON mail_send_logs(accounts_id,created_at DESC);
CREATE INDEX idx_mail_send_logs_recipient ON mail_send_logs(recipient_hash,created_at DESC);
CREATE INDEX idx_mail_send_logs_created ON mail_send_logs(created_at);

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
CREATE INDEX idx_auth_failed_logs_ip ON auth_failed_logs(ip,created_at DESC);
CREATE INDEX idx_auth_failed_logs_account ON auth_failed_logs(accounts_id,created_at DESC);
CREATE INDEX idx_auth_failed_logs_created ON auth_failed_logs(created_at);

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
CREATE INDEX idx_admin_audits_account ON admin_audits(accounts_id,created_at DESC);
CREATE INDEX idx_admin_audits_created ON admin_audits(created_at);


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
CREATE INDEX idx_client_tokens_active ON client_tokens(created_at,id) WHERE revoked_at IS NULL;
CREATE INDEX idx_client_tokens_active_ua ON client_tokens(user_agent,created_at,id) WHERE revoked_at IS NULL;
CREATE INDEX idx_client_tokens_expiry ON client_tokens(expires_at);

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
CREATE INDEX idx_sessions_active ON sessions(created_at,id) WHERE is_disabled = 0;
CREATE INDEX idx_sessions_expiry ON sessions(expires_at);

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
    caps_id TEXT, -- logical reference to PHOEBE D1
    board_id TEXT NOT NULL,
    thread_key TEXT NOT NULL,
    res_no INTEGER NOT NULL CHECK (res_no > 0),
    created_at INTEGER NOT NULL,
    UNIQUE (board_id,thread_key,res_no)
);
CREATE INDEX idx_latest_posts_created ON latest_posts(created_at DESC,id DESC);
CREATE INDEX idx_latest_posts_session ON latest_posts(sessions_id,created_at DESC,id DESC);

-- Additional infrastructure proposal for retryable D1 updates/audit events.
CREATE TABLE outbox_events (
    id TEXT PRIMARY KEY NOT NULL,
    type TEXT NOT NULL,
    payload_json TEXT NOT NULL, -- never contains raw credential
    created_at INTEGER NOT NULL,
    next_attempt_at INTEGER NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0)
);
CREATE INDEX idx_outbox_events_due ON outbox_events(next_attempt_at,created_at);


/* =========================================================================
 * Thread DO (SQLite Backend Storage)
 * ======================================================================= */

-- Per-thread SQLite-backed DO, thread and board IDs implicit in object identity.
-- Integrate with the existing posts schema (not assumed in this draft).
CREATE TABLE poster_logs (
    res_no INTEGER PRIMARY KEY CHECK (res_no > 0),
    accounts_id TEXT,
    sessions_id TEXT,
    devices_id TEXT,
    caps_id TEXT,
    ip TEXT, -- nullable for external federation posts
    user_agent TEXT,
    asn INTEGER CHECK (asn >= 0),
    country TEXT,
    region TEXT,
    actor_id TEXT,
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL CHECK (expires_at > created_at)
);
CREATE INDEX idx_poster_logs_expiry ON poster_logs(expires_at);
CREATE INDEX idx_poster_logs_accounts ON poster_logs(accounts_id,res_no);
-- The post and its required audit data must be committed together where possible.
-- Delete expired rows using alarms, bounded batches, and a re-armed next expiry.
