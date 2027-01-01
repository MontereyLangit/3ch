package io._3ch.bbs.`do`.schema

/**
  * ThreadV2DurableObject のSQLiteスキーマ
  *
  * docs/bd/DDL.sql の同じ節と一致させること
  */
object ThreadSchema {

  /**
    * 適用順に並べたマイグレーション
    *
    * 適用済みのものは書き換えず、変更は末尾に足す
    */
  val migrations: Vector[String] = Vector(
    """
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
    CHECK ((res_no = 1) = (subject IS NOT NULL))
);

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
""",
    """
-- 別のスレッドから取り込んだときの移動元。移動の再実行を見分ける。
CREATE TABLE import_source (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    thread TEXT NOT NULL -- 板ID/スレッドキー
);
""",
    """
ALTER TABLE posts ADD COLUMN object_id TEXT;

-- object_id は連合から届いた投稿の Object ID。同じ投稿が届き直しても、1度だけ書き込む。
CREATE UNIQUE INDEX posts_object_id ON posts(object_id) WHERE object_id IS NOT NULL;
""",
    """
ALTER TABLE posts ADD COLUMN is_revised INTEGER NOT NULL DEFAULT 0 CHECK (is_revised IN (0, 1));
"""
  )
}
