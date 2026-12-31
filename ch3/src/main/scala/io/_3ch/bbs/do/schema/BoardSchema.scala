package io._3ch.bbs.`do`.schema

/**
  * BoardV2DurableObject のSQLiteスキーマ
  *
  * docs/bd/DDL.sql の同じ節と一致させること
  */
object BoardSchema {

  /**
    * 適用順に並べたマイグレーション
    *
    * 適用済みのものは書き換えず、変更は末尾に足す
    */
  val migrations: Vector[String] = Vector(
    """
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
""",
    """
-- salt が未設定のときに使う、ID が変わる周期（BBS_ID の日数）ごとのソルト。end_day は次の周期が始まる日の番号（日本時間）で、過ぎた行は翌日以降に消す。
CREATE TABLE poster_salts (
    days INTEGER NOT NULL CHECK (days > 0),
    end_day INTEGER NOT NULL,
    salt TEXT NOT NULL,
    PRIMARY KEY (days, end_day)
);
"""
  )
}
