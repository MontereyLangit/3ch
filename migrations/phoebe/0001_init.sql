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
    purpose TEXT NOT NULL CHECK (purpose IN ('register','change')),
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
