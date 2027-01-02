// BBS・LOGGING（recent_posts）・Board DO・Thread DO の DDL（docs/bd/DDL.sql）をローカルの D1 /
// SQLite-backed Durable Object に適用し、想定クエリの実行結果と EXPLAIN QUERY PLAN、ダミーデータでのインデックス有無の比較を
// Markdown で出力する検証スクリプト
//
// 使い方: node scripts/bbs-sql-check.mjs <出力先.md> [DDLパス]
// 出力先に BEGIN/END マーカーがあればその間だけを置き換え、無ければファイル全体を書く
// 期待と異なる結果が1件でもあれば終了コード 1

import {
  all, changes, createSteps, defaultDdlPath, fails, first, loadDdl, renderResults, rows, runSteps, start, versionOf, writeSection,
} from "./lib/sql-check.mjs";

const [outPath, ddlArg] = process.argv.slice(2);
if (outPath === undefined) {
  console.error("usage: node scripts/bbs-sql-check.mjs <out.md> [DDL.sql]");
  process.exit(2);
}

const T = 1797724800000; // 2026-12-20T00:00:00Z
const S = 1000;
const H = 3_600_000;
const D = 24 * H;
const KEY = T / S;
const { steps, seed, q, again } = createSteps();

// ===== BBS D1 =================================================================

q("B-01", "bbs", "カテゴリ登録",
  `INSERT INTO categories(name, sort_order) VALUES (?1, ?2) RETURNING id`, ["ニュース", 1], first({ id: 1 }));
seed("bbs", `INSERT INTO categories(name, sort_order) VALUES ('実況', 0)`);
q("B-02", "bbs", "板登録（登録済みの板は変えない）",
  `INSERT INTO boards(board_id, title, setting_txt, head_txt, categories_id, sort_order, created_at, updated_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?7) ON CONFLICT(board_id) DO NOTHING`,
  ["news", "ニュース速報", "BBS_TITLE=ニュース速報", "", 1, 0, T], changes(1));
again("B-02", ["news", "別の板名", "", "", null, 0, T], changes(0));
seed("bbs", `INSERT INTO boards(board_id, title, categories_id, sort_order, created_at, updated_at)
VALUES ('livegalileo', 'なんでも実況（ガリレオ）', 2, 0, ?1, ?1), ('newsplus', 'ニュース速報+', 1, 1, ?1, ?1), ('924', '全板共通', NULL, 0, ?1, ?1)`, [T], changes(3));
seed("bbs", `INSERT INTO boards(board_id, title, categories_id, created_at, updated_at) VALUES ('bad', 'x', 99, ?1, ?1)`, [T], fails(/FOREIGN KEY/));
q("B-03", "bbs", "BBSMENU（カテゴリ・板の掲載順）",
  `SELECT c.id AS category_id, c.name AS category_name, b.board_id, b.title
FROM categories c JOIN boards b ON b.categories_id = c.id
ORDER BY c.sort_order, c.id, b.sort_order, b.board_id`,
  [], all(rows(3), first({ board_id: "livegalileo" })));
q("B-04", "bbs", "板の取得（SETTING.TXT・head.txt・板タイトル）",
  `SELECT board_id, title, setting_txt, head_txt, categories_id, sort_order, created_at, updated_at FROM boards WHERE board_id = ?1`,
  ["news"], first({ title: "ニュース速報" }));
q("B-05", "bbs", "板設定の更新",
  `UPDATE boards SET title = ?2, setting_txt = ?3, head_txt = ?4, updated_at = max(?5, updated_at + 1) WHERE board_id = ?1`,
  ["news", "ニュース速報", "BBS_TITLE=ニュース速報\nBBS_SLIP=vvv", "ローカルルール", T + 1], changes(1));
q("B-06", "bbs", "スレッド登録（スレ立て。同じ秒のキーは拒否）",
  `INSERT INTO threads(board_id, thread_key, subject, creater_id, setting_txt, last_posted_at) VALUES (?1, ?2, ?3, ?4, ?5, ?6)
ON CONFLICT(board_id, thread_key) DO NOTHING`,
  ["news", KEY, "テストスレ", "ID:abcdefghAR", "", T], changes(1));
again("B-06", ["news", KEY, "同時刻のスレ", null, "", T], changes(0));
again("B-06", ["livegalileo", KEY, "実況スレ #3ch", null, "BBS_SLIP=vvv", T + 5 * S], changes(1));
again("B-06", ["news", T / S - 90000, "古いスレ", "123456789", "", T - 90000 * S], changes(1));
q("B-07", "bbs", "書き込みの反映（遅れて届いた古い更新は無視）",
  `UPDATE threads SET resnum = ?3, pv = ?4, ccu = ?5, last_posted_at = max(last_posted_at, ?6) WHERE board_id = ?1 AND thread_key = ?2 AND resnum < ?3`,
  ["news", KEY, 3, 120, 4, T + 60 * S], changes(1));
again("B-07", ["news", KEY, 2, 100, 4, T + 50 * S], changes(0));
q("B-08", "bbs", "板の最新N件（subject.txt・subback・Board DO のキャッシュ）",
  `SELECT board_id, thread_key, subject, creater_id, resnum, pv, ccu, status, last_posted_at FROM threads
WHERE board_id = ?1 AND status = 'active' ORDER BY last_posted_at DESC LIMIT ?2`,
  ["news", 300], all(rows(2), first({ thread_key: KEY, resnum: 3 })));
q("B-09", "bbs", "全板の更新順（新フィード）",
  `SELECT board_id, thread_key, subject, creater_id, resnum, pv, ccu, status, last_posted_at FROM threads
WHERE status = 'active' AND (last_posted_at, board_id, thread_key) < (?1, ?2, ?3)
ORDER BY last_posted_at DESC, board_id DESC, thread_key DESC LIMIT ?4`,
  [T + D, "", 0, 20], all(rows(3), first({ thread_key: KEY, board_id: "news" })));
q("B-10", "bbs", "総合フィード・トレンド（直近に書き込みのあったスレを勢い順）",
  `SELECT board_id, thread_key, subject, creater_id, resnum, pv, ccu, status, last_posted_at FROM threads
WHERE status = 'active' AND last_posted_at > ?1
ORDER BY resnum * 86400.0 / max(?2 / 1000 - thread_key, 1) DESC, pv DESC LIMIT ?3`,
  [T - H, T + H, 20], all(rows(2), first({ board_id: "news" })));
q("B-11", "bbs", "カテゴリ配下の板のフィード",
  `SELECT t.board_id, t.thread_key, t.subject, t.creater_id, t.resnum, t.pv, t.ccu, t.status, t.last_posted_at
FROM threads t JOIN boards b ON b.board_id = t.board_id
WHERE b.categories_id = ?1 AND t.status = 'active' AND (t.last_posted_at, t.board_id, t.thread_key) < (?2, ?3, ?4)
ORDER BY t.last_posted_at DESC, t.board_id DESC, t.thread_key DESC LIMIT ?5`,
  [1, T + D, "", 0, 20], all(rows(2), first({ board_id: "news" })));
q("B-12", "bbs", "書き込み・表示時の設定取得（板設定とスレ設定）",
  `SELECT b.setting_txt AS board_setting_txt, t.setting_txt AS thread_setting_txt, t.subject, t.status
FROM threads t JOIN boards b ON b.board_id = t.board_id WHERE t.board_id = ?1 AND t.thread_key = ?2`,
  ["livegalileo", KEY], first({ thread_setting_txt: "BBS_SLIP=vvv", status: "active" }));
q("B-13", "bbs", "設定コマンドによるスレ設定の更新",
  `UPDATE threads SET setting_txt = ?3 WHERE board_id = ?1 AND thread_key = ?2`,
  ["news", KEY, "BBS_ID=1"], changes(1));
q("B-14", "bbs", "重複スレ立ての判定（BBS_THREAD_COPIPE_INTERVAL 秒以内の同名スレ）",
  `SELECT thread_key FROM threads WHERE board_id = ?1 AND thread_key > ?2 AND subject = ?3 LIMIT 1`,
  ["news", T / S - 86400, "テストスレ"], rows(1));
again("B-14", ["news", T / S - 86400, "古いスレ"], rows(0));
q("B-15", "bbs", "直近に立ったスレのキー（のんびり規制）",
  `SELECT max(thread_key) AS thread_key FROM threads WHERE board_id = ?1 AND thread_key <= ?2`, ["news", T / S], first({ thread_key: KEY }));
q("B-16", "bbs", "FlyRibbon のスレ立て制限（同じ作成者IDと板全体の直近スレ数）",
  `SELECT count(*) AS total, coalesce(sum(creater_id = ?3), 0) AS own FROM threads WHERE board_id = ?1 AND thread_key > ?2`,
  ["news", T / S - 3600, "ID:abcdefghAR"], first({ total: 1, own: 1 }));
q("B-17", "bbs", "スレタイ検索・タグの仮実装（部分一致、更新順）",
  `SELECT board_id, thread_key, subject, creater_id, resnum, pv, ccu, status, last_posted_at FROM threads
WHERE instr(subject, ?1) > 0 AND status = 'active' AND (+last_posted_at, board_id, thread_key) < (?2, ?3, ?4)
ORDER BY +last_posted_at DESC, board_id DESC, thread_key DESC LIMIT ?5`,
  ["#3ch", T + D, "", 0, 50], all(rows(1), first({ board_id: "livegalileo" })));
q("B-18", "bbs", "スレッドの停止・削除",
  `UPDATE threads SET status = ?3 WHERE board_id = ?1 AND thread_key = ?2`,
  ["news", T / S - 90000, "deleted"], changes(1));
again("B-08", ["news", 300], rows(1));
q("B-19", "bbs", "スレッドの取得",
  `SELECT board_id, thread_key, subject, creater_id, resnum, pv, ccu, status, last_posted_at FROM threads WHERE board_id = ?1 AND thread_key = ?2`,
  ["news", KEY], first({ resnum: 3, ccu: 4 }));
q("B-20", "bbs", "読み込んだ後に更新されていない場合だけの板設定の更新（スレ立て規制の設定）",
  `UPDATE boards SET title = ?2, setting_txt = ?3, updated_at = max(?4, updated_at + 1) WHERE board_id = ?1 AND updated_at = ?5`,
  ["news", "ニュース速報", "BBS_TITLE=ニュース速報\nBBS_THREAD_TATESUGI=2", T + 1, T + 1], changes(1));
again("B-20", ["news", "ニュース速報", "", T + 9, T + 1], changes(0));
q("B-21", "bbs", "板の停止中・削除済みスレッドのキー（過去ログ一覧・headline.txt・管理画面）",
  `SELECT thread_key FROM threads WHERE board_id = ?1 AND status = ?2 ORDER BY thread_key`,
  ["news", "deleted"], all(rows(1), first({ thread_key: T / S - 90000 })));

// ===== LOGGING D1（掲示板側） ====================================================

q("R-01", "logging", "直近書き込みの記録（再送は無視）",
  `INSERT INTO recent_posts(board_id, thread_key, res_no, name, mail, date, id, message, subject, copipe_level, copipe_hash, account_id, actor_id,
  ip, client_port, server_ip, server_port, asn, country, region, devices_id, user_agent, created_at, expires_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16, ?17, ?18, ?19, ?20, ?21, ?22, ?23, ?24)
ON CONFLICT(board_id, thread_key, res_no) DO NOTHING`,
  ["news", KEY, 1, "774", "", "2026/12/20(日) 09:00:00.00", "ID:abcdefghAR", "本文", "テストスレ", 1, "md5-a", "acc_a", null,
    "203.0.113.1", 50000, "192.0.2.1", 443, 64500, "JP", "13", "dev_1", "Mozilla/5.0", T, T + 90 * D], changes(1));
again("R-01", ["news", KEY, 1, "774", "", "", "", "再送", "テストスレ", null, null, null, null,
  null, null, null, null, null, null, null, null, null, T, T + 90 * D], changes(0));
for (let i = 2; i <= 6; i++) {
  again("R-01", ["news", KEY, i, "774", "", "", "ID:abcdefghAR", `本文${i}`, null, 1, i % 2 ? "md5-a" : `md5-${i}`, i % 2 ? "acc_a" : "acc_b", null,
    i % 2 ? "203.0.113.1" : "198.51.100.7", null, null, null, 64500, "JP", "13", null, null, T + i * 60 * S, T + 90 * D], changes(1));
}
seed("logging", `INSERT INTO recent_posts(board_id, thread_key, res_no, name, mail, date, id, message, created_at, expires_at)
VALUES ('news', 1, 1, '', '', '', '', '', ?1, ?2)`, [T, T + D], fails(/CHECK/));
q("R-02", "logging", "最新N件（トップの新着ヘッドライン・管理画面の最新書込一覧）",
  `SELECT * FROM recent_posts ORDER BY created_at DESC LIMIT ?1`, [5], all(rows(5), first({ res_no: 6 })));
q("R-03", "logging", "CoPiPe（直近3600秒または最新500件、かつ1日以内の同じ畳み込みハッシュ）",
  `SELECT max(created_at) AS created_at FROM recent_posts
WHERE copipe_hash = ?1 AND copipe_level = ?2 AND created_at > ?3 - 86400000
  AND (created_at > ?3 - 3600000 OR created_at >= coalesce((SELECT created_at FROM recent_posts ORDER BY created_at DESC LIMIT 1 OFFSET 499), 0))`,
  ["md5-a", 1, T + 10 * 60 * S], first({ created_at: T + 5 * 60 * S }));
q("R-04", "logging", "広域の連投判定（直近 timecount 件に占める自分・同IP・同文の件数）",
  `SELECT count(*) AS total, coalesce(sum(account_id = ?3), 0) AS by_account, coalesce(sum(ip = ?4), 0) AS by_ip,
       coalesce(sum(copipe_hash = ?5), 0) AS by_message
FROM (SELECT account_id, ip, copipe_hash FROM recent_posts WHERE created_at > ?1 ORDER BY created_at DESC LIMIT ?2)`,
  [T - D, 200, "acc_a", "203.0.113.1", "md5-a"], first({ total: 6, by_account: 3, by_ip: 3, by_message: 3 }));
const POSTER_COLUMNS = "board_id, name, subject, account_id, ip, asn, country, region, devices_id, created_at";
q("R-07", "logging", "全板の直近の投稿者（SMB48 と板単位の連投規制）",
  `SELECT ${POSTER_COLUMNS} FROM recent_posts
WHERE created_at >= ?1 ORDER BY created_at DESC LIMIT ?2`,
  [T + 60 * S, 1000], all(rows(5), first({ created_at: T + 6 * 60 * S })));
q("R-08", "logging", "板の直近のスレ立ての投稿者（スレ立て規制）",
  `SELECT ${POSTER_COLUMNS} FROM recent_posts
WHERE board_id = ?1 AND created_at >= ?2 AND res_no = 1 ORDER BY created_at DESC LIMIT ?3`,
  ["news", T, 1000], all(rows(1), first({ subject: "テストスレ" })));
q("R-05", "logging", "保持対象から外れた書き込みの削除（直近3600秒と最新N件の外）",
  `DELETE FROM recent_posts WHERE created_at <= ?1 - 3600000
  AND created_at < (SELECT created_at FROM recent_posts ORDER BY created_at DESC LIMIT 1 OFFSET ?2 - 1)`,
  [T + 2 * H, 4], changes(2));
q("R-06", "logging", "保存期限切れの書き込みの削除（定期実行）", `DELETE FROM recent_posts WHERE expires_at <= ?1`, [T + D], changes(0));

// ===== Board DO ===============================================================

const FEED_COLUMNS = "board_id, thread_key, res_no, name, mail, date, id, message, subject, pv, ccu, created_at";
q("F-01", "board", "フィードへレスを追加（再送は上書き）",
  `INSERT INTO recent_feed_posts(${FEED_COLUMNS})
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12)
ON CONFLICT(board_id, thread_key, res_no) DO UPDATE SET name = excluded.name, mail = excluded.mail, date = excluded.date, id = excluded.id,
  message = excluded.message, subject = excluded.subject, pv = excluded.pv, ccu = excluded.ccu, created_at = excluded.created_at`,
  ["news", KEY, 1, "774", "", "", "ID:a", "本文", "テストスレ", 0, 0, T], changes(1));
for (let i = 2; i <= 6; i++) again("F-01", ["news", KEY, i, "774", "", "", "ID:a", `本文${i}`, null, null, null, T + i * S], changes(1));
again("F-01", ["livegalileo", KEY, 1, "774", "", "", "ID:b", "実況", "実況スレ", 0, 0, T + 3 * S], changes(1));
q("F-02", "board", "スレ内の古いレスを削る（>>1 と最新M件を残す）",
  `DELETE FROM recent_feed_posts WHERE board_id = ?1 AND thread_key = ?2 AND res_no > 1
  AND res_no <= (SELECT max(res_no) FROM recent_feed_posts WHERE board_id = ?1 AND thread_key = ?2) - ?3`, ["news", KEY, 3], changes(2));
q("F-03", "board", ">>1 の PV・同時接続数の更新",
  `UPDATE recent_feed_posts SET pv = ?3, ccu = ?4 WHERE board_id = ?1 AND thread_key = ?2 AND res_no = 1`, ["news", KEY, 120, 4], changes(1));
q("F-04", "board", "スレッドフィードの取得（更新順にNスレ分）",
  `SELECT p.* FROM (
  SELECT board_id, thread_key, max(created_at) AS last_posted_at FROM recent_feed_posts
  GROUP BY board_id, thread_key ORDER BY last_posted_at DESC LIMIT ?1 OFFSET ?2
) t JOIN recent_feed_posts p ON p.board_id = t.board_id AND p.thread_key = t.thread_key
ORDER BY t.last_posted_at DESC, p.board_id, p.thread_key, p.res_no`,
  [20, 0], all(rows(5), first({ thread_key: KEY, board_id: "news", res_no: 1 })));
q("F-05", "board", "新着レス（最新スレッドたれ流し中。。。）",
  `SELECT p.*, h.subject AS thread_subject FROM recent_feed_posts p
JOIN recent_feed_posts h ON h.board_id = p.board_id AND h.thread_key = p.thread_key AND h.res_no = 1
ORDER BY p.created_at DESC LIMIT ?1`,
  [30], all(rows(5), first({ res_no: 6, thread_subject: "テストスレ" })));
q("F-06", "board", "最新Nスレから外れたスレを削る",
  `DELETE FROM recent_feed_posts WHERE (board_id, thread_key) IN (
  SELECT board_id, thread_key FROM recent_feed_posts GROUP BY board_id, thread_key ORDER BY max(created_at) DESC LIMIT -1 OFFSET ?1
)`,
  [1], changes(1));
q("F-07", "board", "作り直し・スレ削除時の消去",
  `DELETE FROM recent_feed_posts WHERE board_id = ?1 AND thread_key = ?2`, ["news", KEY], changes(4));
q("F-08", "board", "スレ立て履歴の記録",
  `INSERT INTO thread_tatesugi_count(asn, region, device, created_at) VALUES (?1, ?2, ?3, ?4)`, [64500, "13", "dev_1", T], changes(1));
again("F-08", [64501, "27", null, T + 1], changes(1));
again("F-08", [null, "13", null, T + 2], changes(1));
q("F-09", "board", "BBS_THREAD_TATESUGI の判定に使う直近N件",
  `SELECT asn, region, device, created_at FROM thread_tatesugi_count ORDER BY id DESC LIMIT ?1`,
  [8], all(rows(3), first({ asn: null, region: "13" })));
again("F-09", [1], rows(1));
q("F-10", "board", "古いスレ立て履歴の削除",
  `DELETE FROM thread_tatesugi_count WHERE id <= (SELECT id FROM thread_tatesugi_count ORDER BY id DESC LIMIT 1 OFFSET ?1)`, [2], changes(1));
q("F-11", "board", "SMB48 の別リストへの記録",
  `INSERT INTO post_rate_records(asn, region, device, created_at) VALUES (?1, ?2, ?3, ?4)`, [64500, "13", "dev_1", T], changes(1));
again("F-11", [null, "13", null, T + 1], changes(1));
q("F-12", "board", "SMB48 の別リストの取得（timecount 時間以内）",
  `SELECT asn, region, device, created_at FROM post_rate_records WHERE created_at > ?1 ORDER BY id DESC`,
  [T], all(rows(1), first({ asn: null })));
q("F-13", "board", "SMB48 の別リストの期限切れと上限を超えた記録の削除",
  `DELETE FROM post_rate_records WHERE created_at <= ?1
  OR id <= (SELECT id FROM post_rate_records ORDER BY id DESC LIMIT 1 OFFSET ?2)`, [T, 1000], changes(1));

// ===== Thread DO ==============================================================

q("T-01", "thread", "スレッドの初期化", `INSERT INTO meta(id) VALUES (1) ON CONFLICT(id) DO NOTHING`, [], changes(1));
q("T-02", "thread", "次のレス番号", `SELECT coalesce(max(res_no), 0) + 1 AS next_res_no FROM posts`, [], first({ next_res_no: 1 }));
const note = "https://social.example.com/notes/1";
q("T-03", "thread", "レスの保存",
  `INSERT INTO posts(res_no, name, mail, date, id, message, subject, created_at, object_id, is_revised) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, 0)`,
  [1, "774", "", "2026/12/20(日) 09:00:00.00", "ID:a", "本文", "テストスレ", T, null], changes(1));
for (let i = 2; i <= 6; i++) again("T-03", [i, "774", "", "", "ID:a", `本文${i}`, null, T + i * S, i === 6 ? note : null], changes(1));
again("T-03", [7, "774", "", "", "ID:a", "x", "2レス目以降の題名", T, null], fails(/CHECK/));
again("T-03", [7, "774", "", "", "ID:a", "x", null, T, note], fails(/UNIQUE/));
q("T-04", "thread", "投稿者情報の保存（レスと同じトランザクション）",
  `INSERT INTO logs(res_no, account_id, sessions_id, actor_id, ip, client_port, server_ip, server_port, asn, country, region, devices_id, user_agent, created_at, expires_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15)`,
  [1, "acc_a", "ses_1", null, "203.0.113.1", 50000, "192.0.2.1", 443, 64500, "JP", "13", "dev_1", "Mozilla/5.0", T, T + 90 * D], changes(1));
for (let i = 2; i <= 6; i++) {
  again("T-04", [i, i % 2 ? "acc_a" : "acc_b", null, null, "198.51.100.7", null, null, null, null, null, null, null, null, T + i * S, i === 2 ? T + H : T + 90 * D], changes(1));
}
again("T-04", [9, null, null, null, null, null, null, null, null, null, null, null, null, T, T + 1], fails(/FOREIGN KEY/));
q("T-05", "thread", "全レス（dat・read.cgi 全件）",
  `SELECT res_no, name, mail, date, id, message, subject, created_at, object_id, is_revised FROM posts ORDER BY res_no`, [], rows(6));
q("T-06", "thread", "範囲のレス（>>a-b、前10件・前100件）",
  `SELECT res_no, name, mail, date, id, message, subject, created_at, object_id, is_revised FROM posts WHERE res_no BETWEEN ?1 AND ?2 ORDER BY res_no`, [2, 4], rows(3));
q("T-07", "thread", "最新N件（l50・フィード）",
  `SELECT res_no, name, mail, date, id, message, subject, created_at, object_id, is_revised FROM posts ORDER BY res_no DESC LIMIT ?1`, [3], all(rows(3), first({ res_no: 6 })));
q("T-08", "thread", "レスの差し替え（あぼーん）",
  `UPDATE posts SET name = ?2, mail = ?3, date = ?4, id = ?5, message = ?6, is_revised = 1 WHERE res_no = ?1`, [3, "あぼーん", "あぼーん", "あぼーん", "", "あぼーん"], changes(1));
q("T-09", "thread", "レス番号から投稿者情報", `SELECT * FROM logs WHERE res_no = ?1`, [1], first({ account_id: "acc_a", sessions_id: "ses_1" }));
q("T-10", "thread", "スレ内の連投判定（直近 timecount 件に占める自分・同IPの件数）",
  `SELECT count(*) AS total, coalesce(sum(account_id = ?3), 0) AS by_account, coalesce(sum(ip = ?4), 0) AS by_ip
FROM (SELECT account_id, ip FROM logs WHERE created_at > ?1 ORDER BY res_no DESC LIMIT ?2)`,
  [T - D, 200, "acc_a", "203.0.113.1"], first({ total: 6, by_account: 3, by_ip: 1 }));
q("T-11", "thread", "スレ内の同一Account・同一IPの投稿（管理・調査）",
  `SELECT res_no, account_id, ip, created_at FROM logs WHERE account_id = ?1 OR ip = ?2 ORDER BY res_no`, ["acc_a", "192.0.2.99"], rows(3));
q("T-12", "thread", "保存期限切れの投稿者情報の削除（アラーム）", `DELETE FROM logs WHERE expires_at <= ?1`, [T + 2 * H], changes(1));
q("T-13", "thread", "次回期限（アラーム再設定）", `SELECT min(expires_at) AS expires_at FROM logs`, [], first({ expires_at: T + 90 * D }));
q("T-14", "thread", "PV の加算", `UPDATE meta SET pv_count = pv_count + ?1 WHERE id = 1 RETURNING pv_count`, [5], first({ pv_count: 5 }));
q("T-15", "thread", "PV・状態の取得", `SELECT pv_count, status FROM meta WHERE id = 1`, [], first({ pv_count: 5, status: "active" }));
q("T-16", "thread", "停止・削除の設定", `UPDATE meta SET status = ?1 WHERE id = 1`, ["stopped"], changes(1));

q("T-17", "thread", "スレの全投稿者情報（規制の判定・管理画面・移動）",
  `SELECT res_no, account_id, sessions_id, actor_id, ip, client_port, server_ip, server_port, asn, country, region, devices_id, user_agent, created_at, expires_at
FROM logs ORDER BY res_no`, [], rows(5));
q("T-18", "thread", "移動の取り込み先が空か", `SELECT count(*) AS posts FROM posts`, [], first({ posts: 6 }));
q("T-19", "thread", "連合から届いた同じ投稿の保存済みのレス", `SELECT res_no FROM posts WHERE object_id = ?1`, [note], first({ res_no: 6 }));

// ===== ダミーデータでの比較 =====================================================

/** 0 以上 n 未満の整数。小さい値ほど多く出る（勢いの偏りの再現） */
const skewed = (expr, n) => `CAST(${n} * ((abs(random()) % 1000) / 1000.0) * ((abs(random()) % 1000) / 1000.0) AS INTEGER) + 0 * ${expr}`;
const series = (n) => `WITH RECURSIVE s(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM s WHERE i < ${n})`;
const body = "'" + "本文テキスト。".repeat(15) + "'";

const benchSeeds = {
  bbs: [
    `${series(20)} INSERT INTO categories(id, name, sort_order) SELECT i, 'c' || i, i FROM s`,
    `${series(300)} INSERT INTO boards(board_id, title, categories_id, sort_order, created_at, updated_at) SELECT 'b' || (i - 1), 't' || i, i % 20 + 1, i, ${T}, ${T} FROM s`,
    // 30万スレ。最終書き込みは直近ほど多く、最大で約2年前
    ...[0, 1, 2].map((part) => `${series(100000)} INSERT INTO threads(board_id, thread_key, subject, creater_id, resnum, pv, last_posted_at)
SELECT 'b' || (${skewed("i", 300)}), ${T / S} - (i * 3 + ${part}) * 200, 'スレッドタイトル ' || i, 'ID:' || (i % 5000), i % 900 + 2, i % 3000,
  ${T} - CAST((i * 3 + ${part}) * 200000.0 * ((abs(random()) % 1000) / 1000.0) AS INTEGER) FROM s`),
  ],
  // 実況で埋まった時間帯を想定し、1時間に1万件
  logging: [
    `${series(10000)} INSERT INTO recent_posts(board_id, thread_key, res_no, name, mail, date, id, message, copipe_level, copipe_hash, account_id, ip, asn, region, created_at, expires_at)
SELECT 'b' || (i % 50), i % 400, i + 1, '774', '', '', '', ${body}, 1, 'h' || (abs(random()) % 9000), 'a' || (abs(random()) % 800), 'ip' || (abs(random()) % 800), 64500, '13', ${T} - i * 360, ${T + 90 * D} FROM s`,
  ],
  // 総合フィードと同じ 500 スレ × 4 件
  board: [
    `${series(2000)} INSERT INTO recent_feed_posts(${FEED_COLUMNS})
SELECT 'b' || ((i / 4) % 100), i / 4, CASE i % 4 WHEN 0 THEN 1 ELSE 500 + i % 4 END, '774', '', '', '', ${body}, CASE i % 4 WHEN 0 THEN '題名' END, CASE i % 4 WHEN 0 THEN 10 END, CASE i % 4 WHEN 0 THEN 1 END, ${T} - (i / 4) * 60000 + i % 4 FROM s`,
  ],
  // 5,100 レスのスレ。最後の100レスは投稿者情報の追加を測るために空けておく
  thread: [
    `INSERT INTO meta(id) VALUES (1)`,
    `${series(5100)} INSERT INTO posts(res_no, name, mail, date, id, message, subject, created_at) SELECT i, '774', '', '', '', ${body}, CASE i WHEN 1 THEN '題名' END, ${T} + i * 1000 FROM s`,
    `${series(5000)} INSERT INTO logs(res_no, account_id, ip, created_at, expires_at) SELECT i, 'a' || (i % 300), 'ip' || (i % 300), ${T} + i * 1000, ${T} + i * 1000 + ${90 * D} FROM s`,
  ],
};

const sqlOf = (id) => steps.find((s) => s.id === id).sql;
const NOW = T + S;
const recentPost = (i) => ["b1", "bench", i, "774", "", "", "", "本文", null, 1, "hx", "a1", null, "ip1", null, null, null, 64500, "JP", "13", null, null, NOW + i, NOW + 90 * D];
const feedPost = (i) => ["b1", 1, 600 + i, "774", "", "", "", "本文", null, null, null, NOW + i];
const logPost = (i) => [5001 + i, "a1", null, null, "ip1", null, null, null, null, null, null, null, null, NOW + i, NOW + 90 * D];
/** [想定クエリID, i 回目のパラメータ]。書き込みは毎回違う行になるようにする */
const benchQueries = {
  bbs: [
    ["B-03", () => []],
    ["B-07", (i) => ["b0", undefined, 5000 + i, 1, 1, NOW + i]],
    ["B-08", () => ["b0", 300]],
    ["B-08", () => ["b150", 300]],
    ["B-09", () => [NOW + D, "", 0, 20]],
    ["B-10", () => [T - D, T, 20]],
    ["B-11", () => [1, NOW + D, "", 0, 20]],
    ["B-14", () => ["b0", T / S - 86400, "該当なし"]],
    ["B-15", () => ["b0", T / S]],
    ["B-16", () => ["b0", T / S - 3600, "ID:1"]],
    ["B-21", () => ["b0", "deleted"]],
    ["B-17", () => ["スレッドタイトル 9999", NOW + D, "", 0, 50]],
  ],
  logging: [
    ["R-01", (i) => recentPost(i + 2)],
    ["R-02", () => [30]],
    ["R-03", () => ["h1", 1, NOW]],
    ["R-04", () => [T - D, 200, "a1", "ip1", "h1"]],
    ["R-07", () => [NOW - H, 1000]],
    ["R-08", () => ["b1", NOW - H, 1000]],
    ["R-05", (i) => [NOW + i, 500]],
    ["R-06", () => [T]],
  ],
  board: [
    ["F-01", feedPost],
    ["F-04", () => [20, 0]],
    ["F-05", () => [30]],
    ["F-06", () => [500]],
  ],
  thread: [
    ["T-04", logPost],
    ["T-07", () => [50]],
    ["T-10", () => [T - D, 200, "a1", "ip1"]],
    ["T-11", () => ["a1", "ip1"]],
    ["T-12", () => [T]],
    ["T-13", () => []],
  ],
};

/** 想定クエリを REPEAT 回ずつ実行し、読み書き行数の中央値と 1 回あたりの時間（ミリ秒）を測る */
const REPEAT = 15;
const median = (xs) => xs.toSorted((a, b) => a - b)[Math.floor(xs.length / 2)];
async function measure(indexes) {
  const keys = Object.keys(benchSeeds);
  const env = await start(keys, ddlWith(indexes));
  const measured = new Map();
  for (const store of keys) {
    for (const sql of benchSeeds[store]) {
      const r = await env.run(store, sql);
      if (r.error) throw new Error(`${store}: ${r.error}\n${sql}`);
    }
    const busiest = store === "bbs" ? (await env.run("bbs", `SELECT max(thread_key) AS k FROM threads WHERE board_id = 'b0'`)).rows[0].k : undefined;
    for (const [n, [id, params]] of benchQueries[store].entries()) {
      const plan = await env.explain(store, sqlOf(id), params(0).map((p) => p ?? busiest ?? null));
      const samples = [];
      for (let i = 0; i < REPEAT; i++) {
        const started = performance.now();
        const r = await env.run(store, sqlOf(id), params(i).map((p) => (p === undefined ? busiest : p)));
        const elapsed = performance.now() - started;
        if (r.error) throw new Error(`${id}: ${r.error}`);
        samples.push({ ...r, elapsed });
      }
      measured.set(`${store}/${n}`, {
        id,
        read: median(samples.map((s) => s.rowsRead)),
        written: median(samples.map((s) => s.rowsWritten)),
        ms: median(samples.map((s) => s.elapsed)),
        plan: plan.rows.map((r) => r.detail),
      });
    }
  }
  await env.close();
  return measured;
}

// ---- 実行 ---------------------------------------------------------------------

const ddl = loadDdl(ddlArg ?? defaultDdlPath);
const isIndex = (sql) => /^CREATE (UNIQUE )?INDEX/i.test(sql);
const ddlWith = (indexes) => Object.fromEntries(Object.entries(ddl).map(([k, stmts]) => [k, indexes ? stmts : stmts.filter((s) => !isIndex(s))]));

const keys = ["bbs", "logging", "board", "thread"];
const check = async () => {
  const env = await start(keys, ddl);
  const outcome = await runSteps(env, steps);
  await env.close();
  return outcome;
};
const { results, failures } = await check();
// 時間を測るので並行させない
const before = await measure(false);
const after = await measure(true);

const bench = ["| ID | 用途 | 読んだ行数 | 書いた行数 | 時間(ms) |", "| --- | --- | --- | --- | --- |"];
for (const [key, b] of before) {
  const a = after.get(key);
  const pair = (x, y) => (x === y ? String(x) : `${x} → ${y}`);
  bench.push(`| ${b.id} | ${steps.find((s) => s.id === b.id).title} | ${pair(b.read, a.read)} | ${pair(b.written, a.written)} | ${b.ms.toFixed(1)} → ${a.ms.toFixed(1)} |`);
}

writeSection(outPath, "bbs-sql-check", [
  `検証環境: Wrangler createTestHarness（workerd）上のローカルD1 ×2（BBS / LOGGING）、SQLite-backed Durable Object ×2（Board / Thread）。` +
    `wrangler ${versionOf("wrangler")}、workerd ${versionOf("workerd")}。DDLは docs/bd/DDL.sql をセクションごとに各ストレージへ適用した。ANALYZE は実行していない。`,
  "",
  `結果: 想定クエリ ${results.length} 件、補助ステップ（テストデータ投入・制約違反・冪等性の確認）を含め ${steps.length} ステップ中 ${steps.length - failures.length} 件が期待どおり。`,
  "",
  "#### ダミーデータでの比較（インデックスなし → DDL のインデックスあり）",
  "",
  `BBS は300板・30万スレ（板ごとに偏りあり）、LOGGING は直近1時間1万件の書き込み、Board DO は500スレ×4件、Thread DO は約5,000レス。` +
    `各クエリを${REPEAT}回実行した中央値で、時間は HTTP の往復（約1〜2ms）を含むローカルの参考値。行数は D1 の meta と DO の cursor の値（課金の単位）。` +
    `B-08 は1件目がスレ数の多い板、2件目が少なめの板。`,
  "",
  ...bench,
  "",
  ...renderResults(keys, results),
]);
if (failures.length > 0) {
  console.error(`\n${failures.length} failure(s):\n\n` + failures.join("\n\n"));
  process.exit(1);
}
