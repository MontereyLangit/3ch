// PHOEBE DDL（docs/bd/PHOEBE_DDL.sql）をローカルの D1 / SQLite-backed Durable Object に適用し、
// 想定クエリの実行結果と EXPLAIN QUERY PLAN を Markdown で出力する検証スクリプト
//
// 使い方: node scripts/phoebe-sql-check.mjs <出力先.md> [DDLパス]
// 出力先に BEGIN/END マーカーがあればその間だけを置き換え、無ければファイル全体を書く
// 期待と異なる結果が1件でもあれば終了コード 1
// Wrangler の createTestHarness で一時ディレクトリにローカル Worker を起動する。本番設定・本番データには触れない。

import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { createTestHarness } from "wrangler";

const [outPath, ddlArg] = process.argv.slice(2);
if (outPath === undefined) {
  console.error("usage: node scripts/phoebe-sql-check.mjs <out.md> [PHOEBE_DDL.sql]");
  process.exit(2);
}
const ddlPath = ddlArg ?? new URL("../docs/bd/PHOEBE_DDL.sql", import.meta.url);
const ddl = readFileSync(ddlPath, "utf8");

// ---- DDL のセクション分割 --------------------------------------------------

/** バナーコメント（BBS D1 / PHOEBE D1 / ...）ごとに DDL を分割する */
function splitSections(text) {
  const re = /\/\* =+\s*\n \* ([^\n]+?)\s*\n \* =+ \*\//g;
  const marks = [...text.matchAll(re)];
  return Object.fromEntries(
    marks.map((m, i) => [m[1], text.slice(m.index + m[0].length, marks[i + 1]?.index ?? text.length)]),
  );
}

/** コメントを除去して文単位に分割する（DDL に文字列中の ; や -- は無い前提） */
function statements(sectionText) {
  return sectionText
    .replace(/\/\*[\s\S]*?\*\//g, "")
    .replace(/--[^\n]*/g, "")
    .split(";")
    .map((s) => s.trim())
    .filter((s) => s.length > 0);
}

const sections = splitSections(ddl);
const ddlOf = {
  phoebe: statements(sections["PHOEBE D1"]),
  activitypub: statements(sections["ACTIVITYPUB D1"]),
  logging: statements(sections["LOGGING D1"]),
  account: statements(sections["Account DO (SQLite Backend Storage)"]),
  thread: statements(sections["Thread DO (SQLite Backend Storage)"]),
};

// ---- 実行環境 ---------------------------------------------------------------

/** 検証用 Worker。D1・DO のどちらにも同じ形の要求（sql, params, explain）で問い合わせる */
const workerSource = `
async function d1(db, { sql, params, explain }) {
  const r = await db.prepare(explain ? "EXPLAIN QUERY PLAN " + sql : sql).bind(...params).all();
  return { rows: r.results, changes: r.meta.changes };
}
class SqlObject {
  constructor(ctx) { this.ctx = ctx; }
  async fetch(req) {
    const { sql, params, explain } = await req.json();
    const s = this.ctx.storage.sql;
    try {
      if (explain) return Response.json({ rows: s.exec("EXPLAIN QUERY PLAN " + sql, ...params).toArray() });
      const rows = s.exec(sql, ...params).toArray();
      return Response.json({ rows, changes: s.exec("SELECT changes() AS c").one().c });
    } catch (e) {
      return Response.json({ error: String(e) });
    }
  }
}
export class AccountDO extends SqlObject {}
export class ThreadDO extends SqlObject {}
export default {
  async fetch(req, env) {
    const store = new URL(req.url).pathname.slice(1);
    if (store === "account" || store === "thread") {
      const ns = store === "account" ? env.ACCOUNT_DO : env.THREAD_DO;
      return ns.get(ns.idFromName(store === "account" ? "acc_alice" : "news/1797724800")).fetch(req);
    }
    try {
      const db = { phoebe: env.PHOEBE_DB, activitypub: env.ACTIVITYPUB_DB, logging: env.LOGGING_DB }[store];
      if (!db) throw new Error("Unknown store: " + store);
      return Response.json(await d1(db, await req.json()));
    } catch (e) {
      return Response.json({ error: String(e) });
    }
  },
};`;

const workDir = mkdtempSync(join(tmpdir(), "phoebe-sql-check-"));
const main = join(workDir, "worker.js");
writeFileSync(main, workerSource);

const server = createTestHarness({
  root: workDir,
  workers: [
    {
      config: {
        name: "phoebe-sql-check",
        main,
        compatibility_date: "2026-10-02",
        durable_objects: {
          bindings: [
            { name: "ACCOUNT_DO", class_name: "AccountDO" },
            { name: "THREAD_DO", class_name: "ThreadDO" },
          ],
        },
        migrations: [{ tag: "v1", new_sqlite_classes: ["AccountDO", "ThreadDO"] }],
        d1_databases: [
          { binding: "PHOEBE_DB", database_name: "phoebe", database_id: "local-phoebe" },
          { binding: "ACTIVITYPUB_DB", database_name: "activitypub", database_id: "local-activitypub" },
          { binding: "LOGGING_DB", database_name: "logging", database_id: "local-logging" },
        ],
      },
    },
  ],
});
const { url } = await server.listen();

async function run(store, sql, params = [], explain = false) {
  const res = await fetch(new URL("/" + store, url), {
    method: "POST",
    body: JSON.stringify({ sql, params, explain }),
  });
  return res.json();
}

// ---- 期待値ヘルパー -----------------------------------------------------------

const rows = (k) => (r) => r.rows.length === k || `rows=${r.rows.length}, expected ${k}`;
const changes = (k) => (r) => r.changes === k || `changes=${r.changes}, expected ${k}`;
const first = (obj) => (r) => {
  const row = r.rows[0];
  if (!row) return "no row";
  const bad = Object.entries(obj).filter(([k, v]) => JSON.stringify(row[k]) !== JSON.stringify(v));
  return bad.length === 0 || `row mismatch: ${JSON.stringify(row)}`;
};
const all = (...fs) => (r) => fs.map((f) => f(r)).find((x) => x !== true) ?? true;
const fails = (pattern) =>
  Object.assign((r) => (r.error && pattern.test(r.error)) || `expected error ${pattern}, got ${r.error ?? "success"}`, {
    acceptsError: true,
  });

// ---- テストデータ・クエリ ------------------------------------------------------

const T = 1797724800000; // 2026-12-20T00:00:00Z
const H = 3_600_000;
const D = 24 * H;
const UA_A = "Mozilla/5.0 (X11; Linux x86_64) Firefox/150.0";
const UA_JANE = "Monazilla/1.00 JaneStyle/4.23";
const UA_SIKI = "Monazilla/1.00 Siki/2.6";
const HASH = "pbkdf2-sha256$600000$c2FsdA$aGFzaA";

/**
 * seed: 検証用データ投入（SQL一覧には載せない）
 * id付き: 想定クエリ（SQL一覧・実行計画に載せる）
 */
const steps = [];
const seed = (store, sql, params = [], expect = changes(1)) => steps.push({ store, sql, params, expect });
const q = (id, store, title, sql, params, expect) => steps.push({ id, store, title, sql, params, expect });

// ===== PHOEBE D1 ==============================================================

// 端末・アカウント
q("P-01", "phoebe", "端末登録（フィンガープリントが既存なら何もしない）",
  `INSERT INTO devices(id, fingerprint, platform, architecture, hardware_concurrency, screen_width, screen_height, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
ON CONFLICT(fingerprint) DO NOTHING`,
  ["dev_1", "fp-aaaa", "Win32", "x86", 8, 1920, 1080, T], changes(1));
seed("phoebe", `INSERT INTO devices(id, fingerprint, platform, created_at) VALUES ('dev_2', 'fp-bbbb', 'iPhone', ?1)`, [T]);
steps.push({ store: "phoebe", sql: steps.at(-2).sql, params: ["dev_dup", "fp-aaaa", "Win32", "x86", 8, 1920, 1080, T], expect: changes(0) });
q("P-02", "phoebe", "フィンガープリントから端末IDを取得",
  `SELECT id FROM devices WHERE fingerprint = ?1`, ["fp-aaaa"], first({ id: "dev_1" }));
q("P-03", "phoebe", "未認証Account作成（専ブラ初回書き込みの投稿確認時）",
  `INSERT INTO accounts(id, devices_id, created_at, updated_at) VALUES (?1, ?2, ?3, ?3)`,
  ["acc_anon", "dev_1", T], changes(1));
seed("phoebe", `INSERT INTO accounts(id, devices_id, created_at, updated_at) VALUES ('acc_cid', 'dev_1', ?1, ?1)`, [T]);
seed("phoebe", `INSERT INTO accounts(id, devices_id, created_at, updated_at) VALUES ('acc_nodev', NULL, ?1, ?1)`, [T]);
q("P-04", "phoebe", "端末の初回紐づけ（紐づけ済みなら更新しない）",
  `UPDATE accounts SET devices_id = ?2, updated_at = ?3 WHERE id = ?1 AND devices_id IS NULL`,
  ["acc_nodev", "dev_2", T], changes(1));
steps.push({ store: "phoebe", sql: steps.at(-1).sql, params: ["acc_nodev", "dev_1", T], expect: changes(0) });
q("P-05", "phoebe", "Client-ID認証（Turnstile成功時のUAを保存）",
  `UPDATE accounts SET client_id = ?2, updated_at = ?3
WHERE id = ?1 AND username IS NULL AND password IS NULL AND status = 'active'`,
  ["acc_cid", UA_A, T], changes(1));
q("P-06", "phoebe", "端末に紐づくAccount一覧（端末とAccountの対応管理・複垢調査）",
  `SELECT id, username, lv, status, created_at FROM accounts WHERE devices_id = ?1 ORDER BY created_at`,
  ["dev_1"], rows(2));

// email verification / 本登録
q("P-07", "phoebe", "username重複確認（大文字小文字無視）",
  `SELECT 1 AS taken FROM accounts WHERE username = ?1`, ["alice"], rows(0));
q("P-08", "phoebe", "メール認証の発行",
  `INSERT INTO email_verifications(id, accounts_id, email, purpose, token_hash, created_at, expires_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)`,
  ["ev_1", "acc_cid", "alice@example.com", "register", "th-1", T, T + H], changes(1));
seed("phoebe", `INSERT INTO email_verifications(id, accounts_id, email, purpose, token_hash, created_at, expires_at)
VALUES ('ev_old', 'acc_anon', 'old@example.com', 'register', 'th-old', ?1, ?2)`, [T - 2 * D, T - D]);
q("P-09", "phoebe", "メール認証の再送制限（Account単位の直近発行数）",
  `SELECT count(*) AS n FROM email_verifications WHERE accounts_id = ?1 AND created_at > ?2`,
  ["acc_cid", T - H], first({ n: 1 }));
q("P-10", "phoebe", "メール認証トークンの照会",
  `SELECT id, accounts_id, email, purpose, attempts, expires_at, consumed_at
FROM email_verifications WHERE token_hash = ?1`,
  ["th-1"], first({ accounts_id: "acc_cid", consumed_at: null }));
q("P-11", "phoebe", "メール認証の失敗回数加算",
  `UPDATE email_verifications SET attempts = attempts + 1 WHERE id = ?1 AND consumed_at IS NULL`,
  ["ev_1"], changes(1));
q("P-12", "phoebe", "メール認証の消費（未消費・期限内・試行上限内のみ）",
  `UPDATE email_verifications SET consumed_at = ?2
WHERE id = ?1 AND consumed_at IS NULL AND expires_at > ?2 AND attempts < ?3
RETURNING accounts_id, email, purpose`,
  ["ev_1", T + 60_000, 5], all(rows(1), first({ accounts_id: "acc_cid", purpose: "register" })));
steps.push({ store: "phoebe", sql: steps.at(-1).sql, params: ["ev_1", T + 120_000, 5], expect: rows(0) });
q("P-13", "phoebe", "検証済みメールアドレスの重複確認・アカウント復旧時の検索",
  `SELECT id, username, status FROM accounts WHERE email = ?1 AND email_verified_at IS NOT NULL`,
  ["alice@example.com"], rows(0));
q("P-14", "phoebe", "Client-IDからID/PASSへのUpgrade（client_id解除）",
  `UPDATE accounts
SET username = ?2, password = ?3, email = ?4, email_verified_at = ?5, client_id = NULL, updated_at = ?5
WHERE id = ?1 AND password IS NULL AND status = 'active'`,
  ["acc_cid", "Alice", HASH, "alice@example.com", T + 60_000], changes(1));
steps.push({ store: "phoebe", sql: steps.find((s) => s.id === "P-07").sql, params: ["alice"], expect: rows(1) });
seed("phoebe", `INSERT INTO accounts(id, username, password, email, email_verified_at, lv, created_at, updated_at)
VALUES ('acc_mod', 'Mod', ?2, 'mod@example.com', ?1, 7, ?1, ?1)`, [T - 30 * D, HASH]);
// 検証済みメールの一意性（部分UNIQUEインデックス）
steps.push({ store: "phoebe", sql: `INSERT INTO accounts(id, username, password, email, email_verified_at, created_at, updated_at)
VALUES ('acc_dup', 'Dup', ?2, 'ALICE@example.com', ?1, ?1, ?1)`, params: [T, HASH], expect: changes(1) });
steps.push({ store: "phoebe", sql: `INSERT INTO accounts(id, username, password, email, email_verified_at, created_at, updated_at)
VALUES ('acc_dup2', 'Dup2', ?2, 'alice@example.com', ?1, ?1, ?1)`, params: [T, HASH], expect: fails(/UNIQUE/) });
steps.push({ store: "phoebe", sql: `INSERT INTO accounts(id, username, created_at, updated_at) VALUES ('acc_dup3', 'aLiCe', ?1, ?1)`,
  params: [T], expect: fails(/UNIQUE/) });
q("P-15", "phoebe", "ID/PASSログイン（usernameから資格情報取得）",
  `SELECT id, password, status, lv FROM accounts WHERE username = ?1`,
  ["ALICE"], first({ id: "acc_cid", status: "active" }));
q("P-16", "phoebe", "メールアドレス変更の反映",
  `UPDATE accounts SET email = ?2, email_verified_at = ?3, updated_at = ?3 WHERE id = ?1 AND status = 'active'`,
  ["acc_dup", "dup@example.com", T + 1000], changes(1));
q("P-17", "phoebe", "期限切れメール認証の削除（バッチ）",
  `DELETE FROM email_verifications
WHERE id IN (SELECT id FROM email_verifications WHERE expires_at <= ?1 LIMIT ?2)`,
  [T, 100], changes(1));

// OAuth
q("P-18", "phoebe", "OAuthプロバイダ登録",
  `INSERT INTO oauth_providers(id, name, issuer, trust_level, is_enabled, created_at, updated_at)
VALUES (?1, ?2, ?3, ?4, 1, ?5, ?5)`,
  ["google", "Google", "https://accounts.google.com", 10, T], changes(1));
seed("phoebe", `INSERT INTO oauth_providers(id, name, issuer, trust_level, created_at, updated_at)
VALUES ('misskey_io', 'misskey.io', 'https://misskey.io', 3, ?1, ?1)`, [T]);
q("P-19", "phoebe", "issuerからOAuthプロバイダ取得（コールバック時）",
  `SELECT id, trust_level, is_enabled FROM oauth_providers WHERE issuer = ?1`,
  ["https://accounts.google.com"], first({ id: "google", trust_level: 10 }));
q("P-20", "phoebe", "OAuthログイン（provider + subject からAccount取得）",
  `SELECT a.id, a.status, a.lv
FROM oauth_identities i JOIN accounts a ON a.id = i.accounts_id
WHERE i.oauth_providers_id = ?1 AND i.subject = ?2`,
  ["google", "g-sub-1"], rows(0));
seed("phoebe", `INSERT INTO accounts(id, username, lv, created_at, updated_at) VALUES ('acc_goo', 'goo', 10, ?1, ?1)`, [T]);
q("P-21", "phoebe", "OAuthIdentity登録（新規登録・追加連携）",
  `INSERT INTO oauth_identities(id, accounts_id, oauth_providers_id, subject, preferred_username, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6)`,
  ["oi_1", "acc_goo", "google", "g-sub-1", "goo", T], changes(1));
seed("phoebe", `INSERT INTO oauth_identities(id, accounts_id, oauth_providers_id, subject, created_at)
VALUES ('oi_2', 'acc_cid', 'misskey_io', 'mk-alice', ?1)`, [T]);
seed("phoebe", `INSERT INTO oauth_identities(id, accounts_id, oauth_providers_id, subject, created_at)
VALUES ('oi_3', 'acc_goo', 'misskey_io', 'mk-goo', ?1)`, [T]);
steps.push({ store: "phoebe", sql: steps.find((s) => s.id === "P-20").sql, params: ["google", "g-sub-1"], expect: first({ id: "acc_goo" }) });
q("P-22", "phoebe", "Accountの認証状態・OAuth最大信頼度の導出（キャッシュ再構築時）",
  `SELECT a.id, a.status, a.lv, a.username,
       a.client_id IS NOT NULL AS has_client_id,
       a.password IS NOT NULL AS has_password,
       (SELECT count(*) FROM oauth_identities i WHERE i.accounts_id = a.id) AS oauth_count,
       (SELECT max(p.trust_level) FROM oauth_identities i
          JOIN oauth_providers p ON p.id = i.oauth_providers_id
         WHERE i.accounts_id = a.id AND p.is_enabled = 1) AS oauth_trust
FROM accounts a WHERE a.id = ?1`,
  ["acc_goo"], first({ has_password: 0, oauth_count: 2, oauth_trust: 10 }));
q("P-23", "phoebe", "連携済みOAuthIdentity一覧",
  `SELECT i.id, p.name, i.preferred_username, i.created_at
FROM oauth_identities i JOIN oauth_providers p ON p.id = i.oauth_providers_id
WHERE i.accounts_id = ?1 ORDER BY i.created_at`,
  ["acc_goo"], rows(2));
q("P-24", "phoebe", "OAuthIdentity解除（最後の認証手段は解除不可）",
  `DELETE FROM oauth_identities
WHERE id = ?1 AND accounts_id = ?2
  AND ((SELECT password FROM accounts WHERE id = ?2) IS NOT NULL
       OR (SELECT count(*) FROM oauth_identities WHERE accounts_id = ?2) > 1)`,
  ["oi_3", "acc_goo"], changes(1));
steps.push({ store: "phoebe", sql: steps.at(-1).sql, params: ["oi_1", "acc_goo"], expect: changes(0) });
q("P-25", "phoebe", "パスワード解除（OAuthIdentityが残る場合のみ）",
  `UPDATE accounts SET password = NULL, updated_at = ?2
WHERE id = ?1 AND password IS NOT NULL
  AND EXISTS (SELECT 1 FROM oauth_identities WHERE accounts_id = ?1)`,
  ["acc_cid", T + 2000], changes(1));
steps.push({ store: "phoebe", sql: steps.at(-1).sql, params: ["acc_mod", T + 2000], expect: changes(0) });

// Account 情報・管理
q("P-26", "phoebe", "Account取得（Account DOキャッシュの再構築・セッション解決時）",
  `SELECT id, username, devices_id, name, email, email_verified_at, client_id, lv,
       session_limit, client_token_limit, client_token_per_ua_limit, status, updated_at
FROM accounts WHERE id = ?1`,
  ["acc_cid"], first({ username: "Alice", client_id: null }));
q("P-27", "phoebe", "Lv更新（楽観的排他：旧Lv一致時のみ）",
  `UPDATE accounts SET lv = ?3, updated_at = ?4 WHERE id = ?1 AND lv = ?2 RETURNING lv`,
  ["acc_cid", 0, 3, T + 3000], first({ lv: 3 }));
q("P-28", "phoebe", "セッション・専ブラトークン上限の変更（管理者）",
  `UPDATE accounts SET session_limit = ?2, client_token_limit = ?3, client_token_per_ua_limit = ?4, updated_at = ?5
WHERE id = ?1`,
  ["acc_cid", 10, 8, 3, T + 4000], changes(1));
q("P-29", "phoebe", "アカウント停止・削除（論理）",
  `UPDATE accounts SET status = ?2, updated_at = ?3 WHERE id = ?1 AND status <> ?2`,
  ["acc_dup", "suspended", T + 5000], changes(1));
q("P-30", "phoebe", "管理画面のusername前方一致検索",
  `SELECT id, username, lv, status FROM accounts WHERE username LIKE ?1 ORDER BY username LIMIT ?2`,
  ["al%", 50], rows(1));

// Role
q("P-31", "phoebe", "Role付与",
  `INSERT INTO account_roles(id, accounts_id, roles_id, target_boards, created_at) VALUES (?1, ?2, ?3, ?4, ?5)`,
  ["ar_1", "acc_mod", "DELETER", "livejupiter,news", T], changes(1));
seed("phoebe", `INSERT INTO account_roles(id, accounts_id, roles_id, target_boards, created_at)
VALUES ('ar_2', 'acc_mod', 'INSPECTOR', NULL, ?1)`, [T]);
steps.push({ store: "phoebe", sql: `INSERT INTO account_roles(id, accounts_id, roles_id, target_boards, created_at)
VALUES ('ar_dup', 'acc_mod', 'INSPECTOR', NULL, ?1)`, params: [T], expect: fails(/UNIQUE/) });
q("P-32", "phoebe", "AccountのRole一覧（認可キャッシュ）",
  `SELECT ar.roles_id, ar.target_boards FROM account_roles ar WHERE ar.accounts_id = ?1`,
  ["acc_mod"], rows(2));
q("P-33", "phoebe", "板に対するRole保有判定（NULLは全板）",
  `SELECT EXISTS (
  SELECT 1 FROM account_roles
  WHERE accounts_id = ?1 AND roles_id = ?2
    AND (target_boards IS NULL OR instr(',' || target_boards || ',', ',' || ?3 || ',') > 0)
) AS allowed`,
  ["acc_mod", "DELETER", "news"], first({ allowed: 1 }));
steps.push({ store: "phoebe", sql: steps.at(-1).sql, params: ["acc_mod", "DELETER", "new"], expect: first({ allowed: 0 }) });
q("P-34", "phoebe", "Role保有者一覧（管理画面）",
  `SELECT ar.accounts_id, a.username, ar.target_boards, ar.created_at
FROM account_roles ar JOIN accounts a ON a.id = ar.accounts_id
WHERE ar.roles_id = ?1 ORDER BY ar.created_at`,
  ["DELETER"], rows(1));
q("P-35", "phoebe", "Role剥奪",
  `DELETE FROM account_roles WHERE accounts_id = ?1 AND roles_id = ?2 AND coalesce(target_boards, '') = coalesce(?3, '')`,
  ["acc_mod", "INSPECTOR", null], changes(1));

// Cap
q("P-36", "phoebe", "Cap発行",
  `INSERT INTO caps(id, name, target_boards, cap_roles_id, created_at, updated_at) VALUES (?1, ?2, ?3, ?4, ?5, ?5)`,
  ["cap_1", "運営★", null, "ADMIN", T], changes(1));
seed("phoebe", `INSERT INTO caps(id, name, target_boards, cap_roles_id, created_at, updated_at)
VALUES ('cap_2', '記者★', 'news', 'PLUS', ?1, ?1)`, [T]);
q("P-37", "phoebe", "Cap付与",
  `INSERT INTO account_caps(accounts_id, caps_id, created_at) VALUES (?1, ?2, ?3)`,
  ["acc_mod", "cap_1", T], changes(1));
seed("phoebe", `INSERT INTO account_caps(accounts_id, caps_id, created_at) VALUES ('acc_mod', 'cap_2', ?1)`, [T]);
seed("phoebe", `INSERT INTO account_caps(accounts_id, caps_id, created_at) VALUES ('acc_cid', 'cap_2', ?1)`, [T]);
q("P-38", "phoebe", "板で利用可能なAccountのCap一覧",
  `SELECT c.id, c.name, c.cap_roles_id
FROM account_caps ac JOIN caps c ON c.id = ac.caps_id
WHERE ac.accounts_id = ?1 AND c.is_disabled = 0
  AND (c.target_boards IS NULL OR instr(',' || c.target_boards || ',', ',' || ?2 || ',') > 0)
ORDER BY c.cap_roles_id`,
  ["acc_mod", "news"], rows(2));
steps.push({ store: "phoebe", sql: steps.at(-1).sql, params: ["acc_mod", "livejupiter"], expect: rows(1) });
q("P-39", "phoebe", "投稿時のCap検証（保有・有効・対象板）",
  `SELECT c.id, c.name, c.cap_roles_id, c.target_boards
FROM caps c JOIN account_caps ac ON ac.caps_id = c.id AND ac.accounts_id = ?1
WHERE c.id = ?2 AND c.is_disabled = 0`,
  ["acc_mod", "cap_2"], first({ cap_roles_id: "PLUS" }));
q("P-40", "phoebe", "Cap保有者一覧（管理画面）",
  `SELECT ac.accounts_id, a.username, ac.created_at
FROM account_caps ac JOIN accounts a ON a.id = ac.accounts_id
WHERE ac.caps_id = ?1`,
  ["cap_2"], rows(2));
q("P-41", "phoebe", "Cap最終投稿時刻の非同期反映（単調増加）",
  `UPDATE caps SET last_posted = max(coalesce(last_posted, 0), ?2), updated_at = ?3 WHERE id = ?1`,
  ["cap_2", T + 10_000, T + 20_000], changes(1));
q("P-42", "phoebe", "Cap無効化",
  `UPDATE caps SET is_disabled = 1, updated_at = ?2 WHERE id = ?1 AND is_disabled = 0`,
  ["cap_1", T + 30_000], changes(1));
q("P-43", "phoebe", "Cap剥奪",
  `DELETE FROM account_caps WHERE accounts_id = ?1 AND caps_id = ?2`,
  ["acc_cid", "cap_2"], changes(1));

// ===== ACTIVITYPUB D1 =========================================================
q("AP-01", "activitypub", "ローカルActor作成（正式登録時の公開Actor・板登録時の板Actor）",
  `INSERT INTO actors(id, type, accounts_id, board_id, preferred_username, name, inbox, outbox, followers, following, created_at, updated_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?11)`,
  ["https://3ch.io/users/Alice", "public", "acc_cid", null, "Alice", "Alice",
    "https://3ch.io/users/Alice/inbox", "https://3ch.io/users/Alice/outbox",
    "https://3ch.io/users/Alice/followers", "https://3ch.io/users/Alice/following", T], changes(1));
seed("activitypub", `INSERT INTO actors(id, type, board_id, preferred_username, inbox, created_at, updated_at)
VALUES ('https://3ch.io/boards/news', 'board_group', 'news', 'bbs_news', 'https://3ch.io/boards/news/inbox', ?1, ?1)`, [T]);
seed("activitypub", `INSERT INTO actors(id, type, board_id, preferred_username, inbox, created_at, updated_at)
VALUES ('https://3ch.io/boards/news/774', 'board_anonymous', 'news', '774_news', 'https://3ch.io/boards/news/774/inbox', ?1, ?1)`, [T]);
steps.push({ store: "activitypub", sql: `INSERT INTO actors(id, type, board_id, preferred_username, inbox, created_at, updated_at)
VALUES ('https://3ch.io/boards/news2', 'board_group', 'news', 'bbs_news2', 'x', ?1, ?1)`, params: [T], expect: fails(/UNIQUE/) });
steps.push({ store: "activitypub", sql: `INSERT INTO actors(id, type, accounts_id, preferred_username, inbox, created_at, updated_at)
VALUES ('https://3ch.io/users/alice2', 'public', 'acc_mod', 'ALICE', 'x', ?1, ?1)`, params: [T], expect: fails(/UNIQUE/) });
q("AP-02", "activitypub", "外部Actorの取得結果をupsert",
  `INSERT INTO actors(id, type, preferred_username, name, inbox, shared_inbox, document_json, fetched_at, created_at, updated_at)
VALUES (?1, 'external', ?2, ?3, ?4, ?5, ?6, ?7, ?7, ?7)
ON CONFLICT(id) DO UPDATE SET
  preferred_username = excluded.preferred_username, name = excluded.name, inbox = excluded.inbox,
  shared_inbox = excluded.shared_inbox, document_json = excluded.document_json,
  fetched_at = excluded.fetched_at, updated_at = excluded.updated_at`,
  ["https://misskey.io/users/9abc", "alice", "Alice@misskey", "https://misskey.io/users/9abc/inbox",
    "https://misskey.io/inbox", "{}", T], changes(1));
steps.push({ store: "activitypub", sql: steps.at(-1).sql, params: ["https://misskey.io/users/9abc", "alice", "Alice (renamed)",
  "https://misskey.io/users/9abc/inbox", "https://misskey.io/inbox", "{}", T + 1], expect: changes(1) });
q("AP-03", "activitypub", "WebFinger: ローカルActorをusernameで解決（大文字小文字無視）",
  `SELECT id, type, inbox FROM actors
WHERE preferred_username = ?1 COLLATE NOCASE AND type <> 'external'`,
  ["alice"], first({ id: "https://3ch.io/users/Alice" }));
q("AP-04", "activitypub", "ActorをURIで取得（署名検証・配送時）",
  `SELECT id, type, accounts_id, board_id, preferred_username, name, inbox, shared_inbox, outbox, followers, following, fetched_at
FROM actors WHERE id = ?1`,
  ["https://misskey.io/users/9abc"], first({ name: "Alice (renamed)" }));
q("AP-05", "activitypub", "板のGroup Actor・匿名Actor取得",
  `SELECT id, preferred_username, inbox FROM actors WHERE board_id = ?1 AND type = ?2`,
  ["news", "board_anonymous"], first({ preferred_username: "774_news" }));
q("AP-06", "activitypub", "Accountの公開Actor取得",
  `SELECT id, preferred_username FROM actors WHERE accounts_id = ?1`,
  ["acc_cid"], rows(1));
q("AP-07", "activitypub", "Actor鍵の登録",
  `INSERT INTO actor_keys(id, actors_id, public_key, private_key_encrypted, created_at) VALUES (?1, ?2, ?3, ?4, ?5)`,
  ["https://3ch.io/boards/news/774#main-key", "https://3ch.io/boards/news/774", "-----BEGIN PUBLIC KEY-----", null, T], changes(1));
seed("activitypub", `INSERT INTO actor_keys(id, actors_id, public_key, created_at)
VALUES ('https://3ch.io/boards/news/774#old-key', 'https://3ch.io/boards/news/774', 'old', ?1)`, [T - D]);
q("AP-08", "activitypub", "Actorの有効な署名鍵取得（送信署名用）",
  `SELECT id, public_key, private_key_encrypted FROM actor_keys
WHERE actors_id = ?1 AND revoked_at IS NULL ORDER BY created_at DESC LIMIT 1`,
  ["https://3ch.io/boards/news/774"], first({ id: "https://3ch.io/boards/news/774#main-key" }));
q("AP-09", "activitypub", "keyIdから公開鍵取得（受信署名検証）",
  `SELECT actors_id, public_key, revoked_at FROM actor_keys WHERE id = ?1`,
  ["https://3ch.io/boards/news/774#main-key"], rows(1));
q("AP-10", "activitypub", "Actor鍵の失効",
  `UPDATE actor_keys SET revoked_at = ?2 WHERE id = ?1 AND revoked_at IS NULL`,
  ["https://3ch.io/boards/news/774#old-key", T], changes(1));
q("AP-11", "activitypub", "Follow受信（再送は無視）",
  `INSERT INTO actor_follows(follower_id, following_id, activity_id, status, created_at, updated_at)
VALUES (?1, ?2, ?3, 'pending', ?4, ?4)
ON CONFLICT(follower_id, following_id) DO NOTHING`,
  ["https://misskey.io/users/9abc", "https://3ch.io/boards/news", "https://misskey.io/follows/1", T], changes(1));
seed("activitypub", `INSERT INTO actor_follows(follower_id, following_id, activity_id, status, created_at, updated_at)
VALUES ('https://3ch.io/users/Alice', 'https://3ch.io/boards/news', NULL, 'accepted', ?1, ?1)`, [T]);
q("AP-12", "activitypub", "Follow承認・拒否（Activity IDで特定）",
  `UPDATE actor_follows SET status = ?2, updated_at = ?3 WHERE activity_id = ?1 AND status = 'pending'`,
  ["https://misskey.io/follows/1", "accepted", T + 1], changes(1));
q("AP-13", "activitypub", "配送先inbox一覧（承認済みフォロワー、sharedInbox優先で重複排除）",
  `SELECT DISTINCT coalesce(a.shared_inbox, a.inbox) AS inbox
FROM actor_follows f JOIN actors a ON a.id = f.follower_id
WHERE f.following_id = ?1 AND f.status = 'accepted'`,
  ["https://3ch.io/boards/news"], rows(2));
q("AP-14", "activitypub", "フォロー中一覧",
  `SELECT following_id, status FROM actor_follows WHERE follower_id = ?1 ORDER BY created_at`,
  ["https://3ch.io/users/Alice"], rows(1));
q("AP-15", "activitypub", "Undo Follow",
  `DELETE FROM actor_follows WHERE follower_id = ?1 AND following_id = ?2`,
  ["https://3ch.io/users/Alice", "https://3ch.io/boards/news"], changes(1));
q("AP-16", "activitypub", "Block登録",
  `INSERT INTO actor_blocks(blocker_id, blocked_id, created_at) VALUES (?1, ?2, ?3)
ON CONFLICT(blocker_id, blocked_id) DO NOTHING`,
  ["https://3ch.io/boards/news", "https://misskey.io/users/9abc", T], changes(1));
q("AP-17", "activitypub", "受信Activityのブロック判定",
  `SELECT EXISTS (SELECT 1 FROM actor_blocks WHERE blocker_id = ?1 AND blocked_id = ?2) AS blocked`,
  ["https://3ch.io/boards/news", "https://misskey.io/users/9abc"], first({ blocked: 1 }));
q("AP-18", "activitypub", "Actorをブロックしているローカル Actor一覧",
  `SELECT blocker_id FROM actor_blocks WHERE blocked_id = ?1`,
  ["https://misskey.io/users/9abc"], rows(1));

// ===== LOGGING D1 =============================================================

const logInserts = [
  ["L-01", "session_logs", "セッションログ記録（id重複は再送とみなし無視）",
    `INSERT INTO session_logs(id, accounts_id, sessions_id, event, auth_method, ip, user_agent, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8) ON CONFLICT(id) DO NOTHING`,
    ["sl_1", "acc_alice", "ses_1", "issued", "password", "203.0.113.1", UA_A, T]],
  ["L-02", "client_token_logs", "専ブラトークン利用ログ記録",
    `INSERT INTO client_token_logs(id, accounts_id, client_tokens_id, sessions_id, result, reason, ip, user_agent, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9) ON CONFLICT(id) DO NOTHING`,
    ["ctl_1", "acc_alice", "ct_1", "ses_c1", "success", null, "203.0.113.1", UA_JANE, T]],
  ["L-03", "account_logs", "アカウント操作・Lv変動ログ記録",
    `INSERT INTO account_logs(id, accounts_id, event, old_lv, new_lv, details_json, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7) ON CONFLICT(id) DO NOTHING`,
    ["al_1", "acc_alice", "lv_changed", 3, 4, '{"reason":"exp"}', T]],
  ["L-04", "mail_send_logs", "メール送信ログ記録",
    `INSERT INTO mail_send_logs(id, email_verifications_id, accounts_id, recipient_hash, result, reason, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7) ON CONFLICT(id) DO NOTHING`,
    ["ml_1", "ev_1", "acc_alice", "rh-1", "success", null, T]],
  ["L-05", "auth_failed_logs", "認証失敗ログ記録（Account・Device不明でも記録）",
    `INSERT INTO auth_failed_logs(id, accounts_id, devices_id, ip, user_agent, auth_method, reason, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8) ON CONFLICT(id) DO NOTHING`,
    ["af_1", null, null, "198.51.100.7", UA_A, "password", "unknown_user", T]],
  ["L-06", "admin_audits", "管理者操作ログ記録",
    `INSERT INTO admin_audits(id, accounts_id, roles, operation, target_type, target_id, details_json, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8) ON CONFLICT(id) DO NOTHING`,
    ["aa_1", "acc_mod", '[{"role":"DELETER","boards":["news"]}]', "post.delete", "post", "news/1797724800/5", null, T]],
];
for (const [id, , title, sql, params] of logInserts) {
  q(id, "logging", title, sql, params, changes(1));
  steps.push({ store: "logging", sql, params, expect: changes(0) }); // 冪等性
}
seed("logging", `INSERT INTO session_logs(id, accounts_id, sessions_id, event, created_at) VALUES ('sl_2', 'acc_alice', 'ses_1', 'revoked', ?1)`, [T + H]);
seed("logging", `INSERT INTO session_logs(id, accounts_id, sessions_id, event, created_at) VALUES ('sl_old', 'acc_alice', 'ses_0', 'expired', ?1)`, [T - 100 * D]);
seed("logging", `INSERT INTO auth_failed_logs(id, accounts_id, ip, auth_method, reason, created_at) VALUES ('af_2', 'acc_alice', '198.51.100.7', 'password', 'bad_password', ?1)`, [T + 1]);
seed("logging", `INSERT INTO auth_failed_logs(id, devices_id, ip, auth_method, reason, created_at) VALUES ('af_3', 'dev_1', '198.51.100.8', 'turnstile', 'turnstile_failed', ?1)`, [T + 2]);
seed("logging", `INSERT INTO account_logs(id, accounts_id, event, created_at) VALUES ('al_0', 'acc_alice', 'created', ?1)`, [T - D]);
seed("logging", `INSERT INTO admin_audits(id, accounts_id, roles, operation, target_type, target_id, created_at)
VALUES ('aa_2', 'acc_root', '[]', 'account.limits.update', 'account', 'acc_alice', ?1)`, [T + 1]);

q("L-07", "logging", "Accountのセッションログ（新しい順）",
  `SELECT id, sessions_id, event, auth_method, ip, user_agent, created_at
FROM session_logs WHERE accounts_id = ?1 ORDER BY created_at DESC LIMIT ?2`,
  ["acc_alice", 50], rows(3));
q("L-08", "logging", "Sessionのログ",
  `SELECT event, ip, user_agent, created_at FROM session_logs WHERE sessions_id = ?1 ORDER BY created_at`,
  ["ses_1"], rows(2));
q("L-09", "logging", "専ブラトークンの利用履歴",
  `SELECT result, reason, sessions_id, ip, user_agent, created_at
FROM client_token_logs WHERE client_tokens_id = ?1 ORDER BY created_at DESC LIMIT ?2`,
  ["ct_1", 50], rows(1));
q("L-10", "logging", "Account操作・Lv変動履歴",
  `SELECT event, old_lv, new_lv, details_json, created_at
FROM account_logs WHERE accounts_id = ?1 ORDER BY created_at DESC LIMIT ?2`,
  ["acc_alice", 50], rows(2));
q("L-11", "logging", "メール認証ごとの送信結果",
  `SELECT result, reason, created_at FROM mail_send_logs WHERE email_verifications_id = ?1 ORDER BY created_at`,
  ["ev_1"], rows(1));
q("L-12", "logging", "IP単位の直近認証失敗数（試行制限・不正検知）",
  `SELECT count(*) AS n FROM auth_failed_logs WHERE ip = ?1 AND created_at > ?2`,
  ["198.51.100.7", T - 15 * 60_000], first({ n: 2 }));
q("L-13", "logging", "Account単位の直近認証失敗数",
  `SELECT count(*) AS n FROM auth_failed_logs WHERE accounts_id = ?1 AND created_at > ?2`,
  ["acc_alice", T - 15 * 60_000], first({ n: 1 }));
q("L-14", "logging", "Device単位の認証失敗履歴",
  `SELECT ip, auth_method, reason, created_at FROM auth_failed_logs WHERE devices_id = ?1 ORDER BY created_at DESC LIMIT ?2`,
  ["dev_1", 50], rows(1));
q("L-15", "logging", "管理者操作ログ一覧（新しい順）",
  `SELECT id, accounts_id, roles, operation, target_type, target_id, created_at
FROM admin_audits WHERE created_at < ?1 ORDER BY created_at DESC LIMIT ?2`,
  [T + D, 50], rows(2));
q("L-16", "logging", "操作主体別の管理者操作ログ",
  `SELECT operation, target_type, target_id, roles, created_at
FROM admin_audits WHERE accounts_id = ?1 ORDER BY created_at DESC LIMIT ?2`,
  ["acc_mod", 50], rows(1));
q("L-17", "logging", "対象別の管理者操作ログ",
  `SELECT accounts_id, operation, roles, created_at
FROM admin_audits WHERE target_type = ?1 AND target_id = ?2 ORDER BY created_at DESC`,
  ["account", "acc_alice"], rows(1));
q("L-18", "logging", "保存期限切れログの削除（バッチ、各ログテーブル同形）",
  `DELETE FROM session_logs WHERE id IN (SELECT id FROM session_logs WHERE created_at < ?1 LIMIT ?2)`,
  [T - 90 * D, 500], changes(1));

// ===== Account DO =============================================================

q("A-01", "account", "初期化：経験値の単一行",
  `INSERT INTO account_exps(id, post_count, lv_started_at, updated_at) VALUES (1, 0, ?1, ?1)
ON CONFLICT(id) DO NOTHING`, [T - D], changes(1));
q("A-02", "account", "初期化：投稿規制状態の単一行",
  `INSERT INTO account_post_audits(id) VALUES (1) ON CONFLICT(id) DO NOTHING`, [], changes(1));
steps.push({ store: "account", sql: steps.at(-1).sql, params: [], expect: changes(0) });

// client tokens
q("A-03", "account", "専ブラトークン発行",
  `INSERT INTO client_tokens(id, accounts_id, token_hash, scope, created_at, expires_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6)`,
  ["ct_1", "acc_alice", "tk-1", "post", T, T + 90 * D], changes(1));
for (const [i, created] of [[2, T + 1], [3, T + 2], [4, T + 3]]) {
  seed("account", `INSERT INTO client_tokens(id, accounts_id, token_hash, scope, created_at, expires_at)
VALUES ('ct_${i}', 'acc_alice', 'tk-${i}', 'post', ?1, ?2)`, [created, created + 90 * D]);
}
seed("account", `INSERT INTO client_tokens(id, accounts_id, token_hash, scope, created_at, expires_at)
VALUES ('ct_exp', 'acc_alice', 'tk-exp', 'post', ?1, ?2)`, [T - 100 * D, T - 10 * D]);
q("A-04", "account", "有効な専ブラトークン数",
  `SELECT count(*) AS n FROM client_tokens WHERE revoked_at IS NULL AND expires_at > ?1`,
  [T + H], first({ n: 4 }));
q("A-05", "account", "トークンハッシュからトークン取得（初回利用・投稿時）",
  `SELECT id, accounts_id, user_agent, scope, expires_at, bound_at, revoked_at
FROM client_tokens WHERE token_hash = ?1`,
  ["tk-1"], first({ id: "ct_1", bound_at: null }));
q("A-06", "account", "同一UAの有効な紐づけ済みトークン数",
  `SELECT count(*) AS n FROM client_tokens
WHERE user_agent = ?1 AND revoked_at IS NULL AND expires_at > ?2`,
  [UA_JANE, T + H], first({ n: 0 }));
q("A-07", "account", "トークンの紐づけ（未紐づけ・未失効・期限内のみ）",
  `UPDATE client_tokens SET bound_at = ?2, user_agent = ?3
WHERE id = ?1 AND bound_at IS NULL AND revoked_at IS NULL AND expires_at > ?2
RETURNING id`,
  ["ct_1", T + H, UA_JANE], rows(1));
steps.push({ store: "account", sql: steps.at(-1).sql, params: ["ct_1", T + H, UA_SIKI], expect: rows(0) });
steps.push({ store: "account", sql: steps.at(-1).sql, params: ["ct_exp", T + H, UA_SIKI], expect: rows(0) });
q("A-08", "account", "専ブラSession発行（トークンと1対1）",
  `INSERT INTO sessions(id, accounts_id, client_tokens_id, session_hash, type, user_agent, created_at, expires_at)
VALUES (?1, ?2, ?3, ?4, 'client', ?5, ?6, ?7)`,
  ["ses_c1", "acc_alice", "ct_1", "sh-c1", UA_JANE, T + H, T + 90 * D], changes(1));
steps.push({ store: "account", sql: steps.at(-1).sql, params: ["ses_c1b", "acc_alice", "ct_1", "sh-c1b", UA_JANE, T + H, T + 90 * D], expect: fails(/UNIQUE/) });
steps.push({ store: "account", sql: steps.at(-1).sql, params: ["ses_bad", "acc_other", "ct_2", "sh-bad", UA_JANE, T + H, T + 90 * D], expect: fails(/FOREIGN KEY/) });
seed("account", `UPDATE client_tokens SET bound_at = ?1, user_agent = ?2 WHERE id = 'ct_2'`, [T + H, UA_JANE]);
seed("account", `INSERT INTO sessions(id, accounts_id, client_tokens_id, session_hash, type, user_agent, created_at, expires_at)
VALUES ('ses_c2', 'acc_alice', 'ct_2', 'sh-c2', 'client', ?1, ?2, ?3)`, [UA_JANE, T + H + 1, T + 90 * D]);
steps.push({ store: "account", sql: steps.find((s) => s.id === "A-06").sql, params: [UA_JANE, T + 2 * H], expect: first({ n: 2 }) });
q("A-09", "account", "Web Session発行",
  `INSERT INTO sessions(id, accounts_id, session_hash, type, user_agent, created_at, expires_at)
VALUES (?1, ?2, ?3, 'web', ?4, ?5, ?6)`,
  ["ses_w1", "acc_alice", "sh-w1", UA_A, T + 2 * H, T + 30 * D], changes(1));
for (const [i, created] of [[2, T + 3 * H], [3, T + 4 * H], [4, T + 5 * H]]) {
  seed("account", `INSERT INTO sessions(id, accounts_id, session_hash, type, user_agent, created_at, expires_at)
VALUES ('ses_w${i}', 'acc_alice', 'sh-w${i}', 'web', ?1, ?2, ?3)`, [UA_A, created, created + 30 * D]);
}
seed("account", `INSERT INTO sessions(id, accounts_id, session_hash, type, user_agent, created_at, expires_at)
VALUES ('ses_exp', 'acc_alice', 'sh-exp', 'web', ?1, ?2, ?3)`, [UA_A, T - 60 * D, T - 30 * D]);
q("A-10", "account", "Sessionハッシュから認証状態を解決（紐づくトークンの状態を含む）",
  `SELECT s.id, s.type, s.user_agent, s.is_disabled, s.expires_at, s.revoked_at, s.client_tokens_id,
       t.revoked_at AS token_revoked_at, t.expires_at AS token_expires_at
FROM sessions s LEFT JOIN client_tokens t ON t.id = s.client_tokens_id
WHERE s.session_hash = ?1`,
  ["sh-c1"], first({ id: "ses_c1", token_revoked_at: null }));
q("A-11", "account", "有効なSession数",
  `SELECT count(*) AS n FROM sessions WHERE is_disabled = 0 AND expires_at > ?1`,
  [T + 6 * H], first({ n: 6 }));
q("A-12", "account", "同時セッション数上限超過分を古い順に失効",
  `UPDATE sessions SET is_disabled = 1, revoked_at = ?1
WHERE id IN (
  SELECT id FROM sessions WHERE is_disabled = 0 AND expires_at > ?1
  ORDER BY created_at DESC, id DESC LIMIT -1 OFFSET ?2
)
RETURNING id, client_tokens_id`,
  [T + 6 * H, 5], all(rows(1), first({ id: "ses_c1", client_tokens_id: "ct_1" })));
q("A-13", "account", "失効したSessionに紐づくトークンを連動失効",
  `UPDATE client_tokens SET revoked_at = ?1
WHERE revoked_at IS NULL
  AND id IN (SELECT client_tokens_id FROM sessions WHERE revoked_at IS NOT NULL AND client_tokens_id IS NOT NULL)
RETURNING id`,
  [T + 6 * H], all(rows(1), first({ id: "ct_1" })));
q("A-14", "account", "トークン上限超過分を発行の古い順に失効",
  `UPDATE client_tokens SET revoked_at = ?1
WHERE id IN (
  SELECT id FROM client_tokens WHERE revoked_at IS NULL AND expires_at > ?1
  ORDER BY created_at DESC, id DESC LIMIT -1 OFFSET ?2
)
RETURNING id`,
  [T + 7 * H, 2], all(rows(1), first({ id: "ct_2" })));
q("A-15", "account", "失効・期限切れトークンに紐づくSessionを連動失効",
  `UPDATE sessions SET is_disabled = 1, revoked_at = ?1
WHERE revoked_at IS NULL
  AND client_tokens_id IN (SELECT id FROM client_tokens WHERE revoked_at IS NOT NULL OR expires_at <= ?1)
RETURNING id`,
  [T + 7 * H], all(rows(1), first({ id: "ses_c2" })));
q("A-16", "account", "Session一覧（ユーザー設定画面）",
  `SELECT id, type, user_agent, is_disabled, last_posted, created_at, expires_at, revoked_at
FROM sessions ORDER BY created_at DESC`,
  [], rows(7));
q("A-17", "account", "Session最終投稿時刻の更新",
  `UPDATE sessions SET last_posted = ?2 WHERE id = ?1 AND is_disabled = 0`,
  ["ses_w4", T + 8 * H], changes(1));
q("A-18", "account", "個別ログアウト",
  `UPDATE sessions SET is_disabled = 1, revoked_at = ?2 WHERE id = ?1 AND revoked_at IS NULL RETURNING client_tokens_id`,
  ["ses_w1", T + 8 * H], rows(1));
q("A-19", "account", "未連携トークンの個別失効",
  `UPDATE client_tokens SET revoked_at = ?2 WHERE id = ?1 AND revoked_at IS NULL AND bound_at IS NULL`,
  ["ct_3", T + 8 * H], changes(1));
q("A-20", "account", "トークン一覧（ユーザー設定画面）",
  `SELECT id, user_agent, scope, created_at, expires_at, bound_at, revoked_at FROM client_tokens ORDER BY created_at DESC`,
  [], rows(5));

// post audits / exps / latest posts
q("A-21", "account", "投稿規制状態の取得（bbs.cgi）",
  `SELECT last_posted_message, last_posted_message2, last_created_subject, last_created_message,
       last_posted, last_created, recently_posts_lengths, recently_posts_counts,
       recently_thread_creations_counts, recently_posts_count_started, recently_thread_creations_count_started
FROM account_post_audits WHERE id = 1`,
  [], rows(1));
q("A-22", "account", "書き込み後の投稿規制状態の保存（ドメインで計算した値）",
  `UPDATE account_post_audits SET
  last_posted_message2 = last_posted_message, last_posted_message = ?1, last_posted = ?2,
  recently_posts_lengths = ?3, recently_posts_counts = ?4, recently_posts_count_started = ?5
WHERE id = 1`,
  ["本文", T + 8 * H, 6, 1, T + 8 * H], changes(1));
q("A-23", "account", "スレ立て後の投稿規制状態の保存",
  `UPDATE account_post_audits SET
  last_created_subject = ?1, last_created_message = ?2, last_created = ?3,
  recently_thread_creations_counts = ?4, recently_thread_creations_count_started = ?5
WHERE id = 1`,
  ["スレタイ", "本文", T + 8 * H, 1, T + 8 * H], changes(1));
q("A-24", "account", "経験値の取得",
  `SELECT post_count, lv_started_at, updated_at FROM account_exps WHERE id = 1`, [], first({ post_count: 0 }));
q("A-25", "account", "書き込みによる経験値加算",
  `UPDATE account_exps SET post_count = post_count + 1, updated_at = ?1 WHERE id = 1 RETURNING post_count, lv_started_at`,
  [T + 8 * H], first({ post_count: 1 }));
q("A-26", "account", "Lv変動時の経験値リセット",
  `UPDATE account_exps SET post_count = 0, lv_started_at = ?1, updated_at = ?1 WHERE id = 1`,
  [T + 9 * H], changes(1));
q("A-27", "account", "最新投稿の記録",
  `INSERT INTO latest_posts(sessions_id, caps_id, board_id, thread_key, res_no, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6)`,
  ["ses_w4", null, "news", "1797724800", 1, T + 8 * H], changes(1));
for (let i = 2; i <= 6; i++) {
  seed("account", `INSERT INTO latest_posts(sessions_id, caps_id, board_id, thread_key, res_no, created_at)
VALUES (?1, ?2, 'news', '1797724800', ?3, ?4)`, [i % 2 ? "ses_w4" : "ses_w3", i === 6 ? "cap_2" : null, i, T + 8 * H + i]);
}
steps.push({ store: "account", sql: steps.find((s) => s.id === "A-27").sql, params: ["ses_w4", null, "news", "1797724800", 1, T + 9 * H], expect: fails(/UNIQUE/) });
q("A-28", "account", "Accountの最新N件",
  `SELECT sessions_id, caps_id, board_id, thread_key, res_no, created_at FROM latest_posts ORDER BY id DESC LIMIT ?1`,
  [5], all(rows(5), first({ res_no: 6 })));
q("A-29", "account", "Sessionの最新N件",
  `SELECT board_id, thread_key, res_no, created_at FROM latest_posts WHERE sessions_id = ?1 ORDER BY id DESC LIMIT ?2`,
  ["ses_w4", 5], rows(3));
q("A-30", "account", "最新N件を超えた古い履歴の削除",
  `DELETE FROM latest_posts
WHERE id <= (SELECT id FROM latest_posts ORDER BY id DESC LIMIT 1 OFFSET ?1)`,
  [4], changes(2));
q("A-31", "account", "期限切れSessionの削除（バッチ、latest_posts.sessions_idはNULL化）",
  `DELETE FROM sessions WHERE id IN (SELECT id FROM sessions WHERE expires_at <= ?1 LIMIT ?2)`,
  [T, 100], changes(1));
q("A-32", "account", "Sessionの紐づかない期限切れトークンの削除（バッチ）",
  `DELETE FROM client_tokens
WHERE id IN (
  SELECT t.id FROM client_tokens t
  WHERE t.expires_at <= ?1 AND NOT EXISTS (SELECT 1 FROM sessions s WHERE s.client_tokens_id = t.id)
  LIMIT ?2
)`,
  [T, 100], changes(1));
steps.push({ store: "account", sql: `DELETE FROM client_tokens WHERE id = 'ct_1'`, params: [], expect: fails(/FOREIGN KEY/) });

// outbox
q("A-33", "account", "Outboxイベント登録（D1反映・監査ログ）",
  `INSERT INTO outbox_events(id, type, payload_json, created_at, next_attempt_at) VALUES (?1, ?2, ?3, ?4, ?4)`,
  ["ob_1", "session_log", '{"id":"sl_9"}', T + 8 * H], changes(1));
seed("account", `INSERT INTO outbox_events(id, type, payload_json, created_at, next_attempt_at)
VALUES ('ob_2', 'account_lv', '{}', ?1, ?2)`, [T + 8 * H, T + 10 * H]);
q("A-34", "account", "送信期限に達したOutboxイベント取得",
  `SELECT id, type, payload_json, attempts FROM outbox_events
WHERE next_attempt_at <= ?1 ORDER BY next_attempt_at, id LIMIT ?2`,
  [T + 9 * H, 50], rows(1));
q("A-35", "account", "Outbox再試行のスケジュール",
  `UPDATE outbox_events SET attempts = attempts + 1, next_attempt_at = ?2 WHERE id = ?1`,
  ["ob_1", T + 11 * H], changes(1));
q("A-36", "account", "次回アラーム時刻",
  `SELECT min(next_attempt_at) AS next_at FROM outbox_events`, [], first({ next_at: T + 10 * H }));
q("A-37", "account", "Outbox送信完了",
  `DELETE FROM outbox_events WHERE id = ?1`, ["ob_1"], changes(1));

// ===== Thread DO ==============================================================

q("T-01", "thread", "投稿者情報ログ記録（レス保存と同一トランザクション）",
  `INSERT INTO poster_logs(res_no, accounts_id, sessions_id, devices_id, caps_id, ip, user_agent, asn, country, region, actor_id, created_at, expires_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13)`,
  [1, "acc_alice", "ses_w4", "dev_1", null, "203.0.113.1", UA_A, 64500, "JP", "13", null, T, T + 90 * D], changes(1));
seed("thread", `INSERT INTO poster_logs(res_no, accounts_id, ip, created_at, expires_at) VALUES (2, 'acc_anon', '198.51.100.7', ?1, ?2)`, [T + 1, T + 90 * D]);
seed("thread", `INSERT INTO poster_logs(res_no, accounts_id, ip, created_at, expires_at) VALUES (3, 'acc_alice', '203.0.113.1', ?1, ?2)`, [T + 2, T + 90 * D]);
seed("thread", `INSERT INTO poster_logs(res_no, actor_id, created_at, expires_at) VALUES (4, 'https://misskey.io/users/9abc', ?1, ?2)`, [T - 100 * D, T - 10 * D]);
steps.push({ store: "thread", sql: steps.find((s) => s.id === "T-01").sql, params: [1, null, null, null, null, null, null, null, null, null, null, T, T + 1], expect: fails(/UNIQUE|PRIMARY KEY/) });
q("T-02", "thread", "レス番号から投稿者情報取得",
  `SELECT res_no, accounts_id, sessions_id, devices_id, caps_id, ip, user_agent, asn, country, region, actor_id, created_at
FROM poster_logs WHERE res_no = ?1`,
  [1], first({ accounts_id: "acc_alice" }));
q("T-03", "thread", "レス番号範囲の投稿者情報",
  `SELECT res_no, accounts_id, ip, asn, country FROM poster_logs WHERE res_no BETWEEN ?1 AND ?2 ORDER BY res_no`,
  [1, 3], rows(3));
q("T-04", "thread", "スレ内の同一Accountの投稿",
  `SELECT res_no, ip, created_at FROM poster_logs WHERE accounts_id = ?1 ORDER BY res_no`,
  ["acc_alice"], rows(2));
q("T-05", "thread", "スレ内の同一IPの投稿",
  `SELECT res_no, accounts_id, created_at FROM poster_logs WHERE ip = ?1 ORDER BY res_no`,
  ["198.51.100.7"], rows(1));
q("T-06", "thread", "保存期限切れの削除（アラーム、バッチ）",
  `DELETE FROM poster_logs WHERE res_no IN (SELECT res_no FROM poster_logs WHERE expires_at <= ?1 LIMIT ?2)`,
  [T, 500], changes(1));
q("T-07", "thread", "次回期限（アラーム再設定）",
  `SELECT min(expires_at) AS next_at FROM poster_logs`, [], first({ next_at: T + 90 * D }));

// ---- 実行 ---------------------------------------------------------------------

const storeLabel = {
  phoebe: "PHOEBE D1",
  activitypub: "ACTIVITYPUB D1",
  logging: "LOGGING D1",
  account: "Account DO（SQLite）",
  thread: "Thread DO（SQLite）",
};

// DDL 適用
const ddlErrors = [];
for (const [store, stmts] of Object.entries(ddlOf)) {
  for (const sql of stmts) {
    const r = await run(store, sql);
    if (r.error) ddlErrors.push(`${store}: ${r.error}\n${sql}`);
  }
}
if (ddlErrors.length > 0) {
  console.error(ddlErrors.join("\n\n"));
  process.exit(1);
}

// sqlite_version() は D1・DO とも認可されないため、ランタイムのパッケージ版を記録する
const requireFromHere = createRequire(import.meta.url);
const versionOf = (name) => {
  try {
    return requireFromHere(`${name}/package.json`).version;
  } catch {
    return "不明";
  }
};

const results = [];
const failures = [];
for (const step of steps) {
  const plan = step.id ? await run(step.store, step.sql, step.params, true) : undefined;
  const r = await run(step.store, step.sql, step.params);
  const verdict = r.error && !step.expect.acceptsError ? r.error : step.expect(r);
  const ok = verdict === true;
  if (!ok) failures.push(`${step.id ?? "(seed)"} ${step.store}: ${verdict}\n${step.sql}\n${JSON.stringify(step.params)}`);
  if (step.id) results.push({ ...step, ok, result: r, plan: plan.rows ?? [], planError: plan.error });
}
await server.close();
rmSync(workDir, { recursive: true, force: true });

// ---- 出力 ---------------------------------------------------------------------

/** EXPLAIN QUERY PLAN の行をツリー表示する */
function planTree(planRows) {
  if (planRows.length === 0) return "(実行計画なし: テーブル走査を伴わないINSERT/式のみ)";
  const depth = new Map([[0, -1]]);
  return planRows
    .map((r) => {
      const d = (depth.get(r.parent) ?? -1) + 1;
      depth.set(r.id, d);
      return "  ".repeat(d) + (d === 0 ? "" : "`-- ") + r.detail;
    })
    .join("\n");
}

function planSummary(planRows) {
  const details = planRows.map((r) => r.detail);
  // インデックス名の付かない「SEARCH t」も表全体を読む（min/max や索引のない条件）
  const scans = details
    .filter((d) => /^SCAN (?!CONSTANT)/.test(d) || /^SEARCH \S+$/.test(d))
    .map((d) => d.replace(/^(SCAN|SEARCH) /, ""));
  const temp = details.some((d) => d.startsWith("USE TEMP B-TREE"));
  if (details.length === 0) return "—";
  const parts = [];
  if (scans.length) parts.push("SCAN " + scans.join(", "));
  else parts.push("INDEX/PK");
  if (temp) parts.push("TEMP B-TREE");
  return parts.join(" / ");
}

const BEGIN = "<!-- BEGIN phoebe-sql-check: node scripts/phoebe-sql-check.mjs の出力。手で編集しない -->";
const END = "<!-- END phoebe-sql-check -->";
const out = [];
out.push(`検証環境: Wrangler createTestHarness（workerd）上のローカルD1 ×3（PHOEBE / ACTIVITYPUB / LOGGING）、SQLite-backed Durable Object ×2（Account / Thread）。` +
  `wrangler ${versionOf("wrangler")}、workerd ${versionOf("workerd")}。DDLは docs/bd/PHOEBE_DDL.sql をセクションごとに各ストレージへ適用した（BBS D1 セクションは空のため対象外）。` +
  `インデックスは DDL に定義されたもの（PK・UNIQUE・部分UNIQUE）のみで、ANALYZE は実行していない。`);
out.push("");
out.push(`結果: 想定クエリ ${results.length} 件、補助ステップ（テストデータ投入・制約違反・冪等性の確認）を含め ${steps.length} ステップ中 ${steps.length - failures.length} 件が期待どおり。`);
out.push("");

for (const store of Object.keys(storeLabel)) {
  const rs = results.filter((r) => r.store === store);
  out.push(`#### ${storeLabel[store]}`);
  out.push("");
  out.push("| ID | 用途 | 結果 | 実行計画の要約 |");
  out.push("| --- | --- | --- | --- |");
  for (const r of rs) {
    out.push(`| ${r.id} | ${r.title} | ${r.ok ? "OK" : "NG"} | ${planSummary(r.plan)} |`);
  }
  out.push("");
  for (const r of rs) {
    out.push(`##### ${r.id} ${r.title}`);
    out.push("");
    out.push("```sql");
    out.push(r.sql + ";");
    out.push("```");
    out.push("");
    out.push("```text");
    out.push(r.planError ? `EXPLAIN QUERY PLAN error: ${r.planError}` : planTree(r.plan));
    out.push("```");
    out.push("");
  }
}

const generated = out.join("\n").trimEnd();
const current = existsSync(outPath) ? readFileSync(outPath, "utf8") : "";
const begin = current.indexOf(BEGIN);
const end = current.indexOf(END);
writeFileSync(
  outPath,
  begin >= 0 && end > begin
    ? current.slice(0, begin + BEGIN.length) + "\n\n" + generated + "\n\n" + current.slice(end)
    : BEGIN + "\n\n" + generated + "\n\n" + END + "\n",
);
if (failures.length > 0) {
  console.error(`\n${failures.length} failure(s):\n\n` + failures.join("\n\n"));
  process.exit(1);
}
