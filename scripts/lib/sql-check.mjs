// 設計 DDL（docs/bd/DDL.sql）をローカルの D1 / SQLite-backed Durable Object に適用し、想定クエリの結果と
// EXPLAIN QUERY PLAN を確かめる検証スクリプトの共通部分（phoebe-sql-check.mjs・bbs-sql-check.mjs）。
// Wrangler の createTestHarness で一時ディレクトリに Worker を起動する。本番設定・本番データには触れない。

import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { tmpdir } from "node:os";
import { join } from "node:path";

export const defaultDdlPath = new URL("../../docs/bd/DDL.sql", import.meta.url);

/** ストレージのキー、DDL のセクション名、種類 */
export const stores = {
  bbs: { label: "BBS D1", section: "BBS D1", kind: "d1" },
  phoebe: { label: "PHOEBE D1", section: "PHOEBE D1", kind: "d1" },
  activitypub: { label: "ACTIVITYPUB D1", section: "ACTIVITYPUB D1", kind: "d1" },
  logging: { label: "LOGGING D1", section: "LOGGING D1", kind: "d1" },
  board: { label: "Board DO（SQLite）", section: "Board DO (SQLite Backend Storage)", kind: "do" },
  thread: { label: "Thread DO（SQLite）", section: "Thread DO (SQLite Backend Storage)", kind: "do" },
  account: { label: "Account DO（SQLite）", section: "Account DO (SQLite Backend Storage)", kind: "do" },
};

/** コメントを除去して文単位に分割する（DDL に文字列中の ; や -- は無い前提） */
export function statements(text) {
  return text
    .replace(/\/\*[\s\S]*?\*\//g, "")
    .replace(/--[^\n]*/g, "")
    .split(";")
    .map((s) => s.trim())
    .filter((s) => s.length > 0);
}

/** 設計 DDL をストレージごとの文の配列に分ける */
export function loadDdl(path = defaultDdlPath) {
  const text = readFileSync(path, "utf8");
  const marks = [...text.matchAll(/\/\* =+\s*\n \* ([^\n]+?)\s*\n \* =+ \*\//g)];
  const sections = Object.fromEntries(
    marks.map((m, i) => [m[1], text.slice(m.index + m[0].length, marks[i + 1]?.index ?? text.length)]),
  );
  return Object.fromEntries(
    Object.entries(stores).map(([key, { section }]) => {
      if (sections[section] === undefined) throw new Error(`DDL section not found: ${section}`);
      return [key, statements(sections[section])];
    }),
  );
}

/** D1・DO のどちらにも同じ形の要求（文の配列）で問い合わせる Worker。1 要求が 1 バッチ（トランザクション） */
const workerSource = `
async function d1(db, items) {
  const results = await db.batch(items.map(({ sql, params }) => db.prepare(sql).bind(...(params ?? []))));
  return results.map(r => ({ rows: r.results, changes: r.meta.changes, rowsRead: r.meta.rows_read, rowsWritten: r.meta.rows_written, duration: r.meta.duration }));
}
export class SqlObject {
  constructor(ctx) { this.ctx = ctx; }
  async fetch(req) {
    const items = await req.json();
    const storage = this.ctx.storage;
    try {
      return Response.json(storage.transactionSync(() => items.map(({ sql, params }) => {
        const cursor = storage.sql.exec(sql, ...(params ?? []));
        const rows = cursor.toArray();
        return { rows, changes: storage.sql.exec("SELECT changes() AS c").one().c, rowsRead: cursor.rowsRead, rowsWritten: cursor.rowsWritten };
      })));
    } catch (e) {
      return Response.json({ error: String(e) });
    }
  }
}
export default {
  async fetch(req, env) {
    const [kind, name] = new URL(req.url).pathname.slice(1).split("/");
    try {
      if (kind === "do") return env.SQL_DO.get(env.SQL_DO.idFromName(name)).fetch(req);
      return Response.json(await d1(env[name], await req.json()));
    } catch (e) {
      return Response.json({ error: String(e) });
    }
  },
};`;

/** 使うストレージだけに DDL を適用した検証環境を起動する */
export async function start(keys, ddl) {
  const { createTestHarness } = await import("wrangler");
  const workDir = mkdtempSync(join(tmpdir(), "sql-check-"));
  const main = join(workDir, "worker.js");
  writeFileSync(main, workerSource);
  const server = createTestHarness({
    root: workDir,
    workers: [
      {
        config: {
          name: "sql-check",
          main,
          compatibility_date: "2026-10-02",
          durable_objects: { bindings: [{ name: "SQL_DO", class_name: "SqlObject" }] },
          migrations: [{ tag: "v1", new_sqlite_classes: ["SqlObject"] }],
          d1_databases: Object.entries(stores)
            .filter(([, s]) => s.kind === "d1")
            .map(([key]) => ({ binding: key, database_name: key, database_id: `local-${key}` })),
        },
      },
    ],
  });
  const { url } = await server.listen();

  /** 複数の文を 1 トランザクションで実行する */
  async function batch(store, items) {
    const res = await fetch(new URL(`/${stores[store].kind}/${store}`, url), { method: "POST", body: JSON.stringify(items) });
    return res.json();
  }
  async function run(store, sql, params = []) {
    const r = await batch(store, [{ sql, params }]);
    return Array.isArray(r) ? r[0] : r;
  }
  const explain = (store, sql, params = []) => run(store, "EXPLAIN QUERY PLAN " + sql, params);
  async function close() {
    await server.close();
    rmSync(workDir, { recursive: true, force: true });
  }

  for (const key of keys) {
    for (const sql of ddl[key]) {
      const r = await run(key, sql);
      if (r.error) {
        await close();
        throw new Error(`${key}: ${r.error}\n${sql}`);
      }
    }
  }
  return { batch, run, explain, close };
}

// ---- 期待値ヘルパー -----------------------------------------------------------

export const rows = (k) => (r) => r.rows.length === k || `rows=${r.rows.length}, expected ${k}`;
export const changes = (k) => (r) => r.changes === k || `changes=${r.changes}, expected ${k}`;
export const first = (obj) => (r) => {
  const row = r.rows[0];
  if (!row) return "no row";
  const bad = Object.entries(obj).filter(([k, v]) => JSON.stringify(row[k]) !== JSON.stringify(v));
  return bad.length === 0 || `row mismatch: ${JSON.stringify(row)}`;
};
export const all = (...fs) => (r) => fs.map((f) => f(r)).find((x) => x !== true) ?? true;
export const fails = (pattern) =>
  Object.assign((r) => (r.error && pattern.test(r.error)) || `expected error ${pattern}, got ${r.error ?? "success"}`, {
    acceptsError: true,
  });

/**
 * 検証手順の一覧
 * seed: 検証用データ投入（SQL一覧には載せない）、q: 想定クエリ（載せる）、again: 登録済みの想定クエリを別の値で実行する（載せない）
 */
export function createSteps() {
  const steps = [];
  return {
    steps,
    seed: (store, sql, params = [], expect = changes(1)) => steps.push({ store, sql, params, expect }),
    q: (id, store, title, sql, params, expect) => steps.push({ id, store, title, sql, params, expect }),
    again: (id, params, expect) => {
      const { store, sql } = steps.find((s) => s.id === id);
      steps.push({ store, sql, params, expect });
    },
  };
}

/** 手順を順に実行し、想定クエリの結果と実行計画、期待と異なったものを返す */
export async function runSteps(env, steps) {
  const results = [];
  const failures = [];
  for (const step of steps) {
    const plan = step.id ? await env.explain(step.store, step.sql, step.params) : undefined;
    const r = await env.run(step.store, step.sql, step.params);
    const verdict = r.error && !step.expect.acceptsError ? r.error : step.expect(r);
    const ok = verdict === true;
    if (!ok) failures.push(`${step.id ?? "(seed)"} ${step.store}: ${verdict}\n${step.sql}\n${JSON.stringify(step.params)}`);
    if (step.id) results.push({ ...step, ok, result: r, plan: plan.rows ?? [], planError: plan.error });
  }
  return { results, failures };
}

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
  const parts = [scans.length ? "SCAN " + scans.join(", ") : "INDEX/PK"];
  if (temp) parts.push("TEMP B-TREE");
  return parts.join(" / ");
}

/** 想定クエリの一覧表と、クエリごとの SQL・実行計画を Markdown の行にする */
export function renderResults(keys, results) {
  const out = [];
  for (const store of keys) {
    const rs = results.filter((r) => r.store === store);
    out.push(`#### ${stores[store].label}`, "", "| ID | 用途 | 結果 | 実行計画の要約 |", "| --- | --- | --- | --- |");
    for (const r of rs) out.push(`| ${r.id} | ${r.title} | ${r.ok ? "OK" : "NG"} | ${planSummary(r.plan)} |`);
    out.push("");
    for (const r of rs) {
      out.push(`##### ${r.id} ${r.title}`, "", "```sql", r.sql + ";", "```", "", "```text");
      out.push(r.planError ? `EXPLAIN QUERY PLAN error: ${r.planError}` : planTree(r.plan), "```", "");
    }
  }
  return out;
}

const requireFromHere = createRequire(import.meta.url);
/** sqlite_version() は D1・DO とも認可されないため、ランタイムのパッケージ版を記録する */
export const versionOf = (name) => {
  try {
    return requireFromHere(`${name}/package.json`).version;
  } catch {
    return "不明";
  }
};

/** 出力先の BEGIN/END マーカーの間を置き換える。マーカーが無ければファイル全体を書く */
export function writeSection(outPath, name, lines) {
  const begin = `<!-- BEGIN ${name}: node scripts/${name}.mjs の出力。手で編集しない -->`;
  const end = `<!-- END ${name} -->`;
  const generated = lines.join("\n").trimEnd();
  const current = existsSync(outPath) ? readFileSync(outPath, "utf8") : "";
  const b = current.indexOf(begin);
  const e = current.indexOf(end);
  writeFileSync(
    outPath,
    b >= 0 && e > b
      ? current.slice(0, b + begin.length) + "\n\n" + generated + "\n\n" + current.slice(e)
      : begin + "\n\n" + generated + "\n\n" + end + "\n",
  );
}
