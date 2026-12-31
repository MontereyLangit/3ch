-- BBSMENU のカテゴリ内の並び順に使う、板の最終投稿時刻（Unixミリ秒。0 = 投稿なし）
ALTER TABLE boards ADD COLUMN last_posted_at INTEGER NOT NULL DEFAULT 0;
