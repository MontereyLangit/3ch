package io._3ch.bbs.`do`.schema

/**
  * AccountV2DurableObject のSQLiteスキーマ
  *
  * docs/bd/DDL.sql の同じ節と一致させること
  */
object AccountSchema {

  /**
    * 適用順に並べたマイグレーション
    *
    * 適用済みのものは書き換えず、変更は末尾に足す
    */
  val migrations: Vector[String] = Vector(
    """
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
"""
  )
}
