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
    updated_at INTEGER NOT NULL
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
