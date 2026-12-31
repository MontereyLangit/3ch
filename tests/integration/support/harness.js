// workerd 統合テストの共通ハーネス。Wrangler の createTestHarness で Worker を起動・終了する
import { dirname, isAbsolute, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { afterAll, beforeAll, beforeEach } from 'vitest';
import { createTestHarness, experimental_readRawConfig } from 'wrangler';

/** 設定の基準ディレクトリ。.dev.vars／.env はここから読まれるため、リポジトリのルートと分ける */
const supportDirectory = dirname(fileURLToPath(import.meta.url));
const repositoryRoot = resolve(supportDirectory, '../../..');

/** 起動が決着しないまま止まったときに close() を打ち切るまでの時間（hookTimeout より短くする） */
const closeDeadlineMs = 60_000;

/** 本番の salt・IMGUR_CLIENT_ID を置き換える固定のテスト値 */
const testVars = { salt: 'local-integration-salt', IMGUR_CLIENT_ID: 'local-integration-imgur-client-id' };

/**
 * テストが使う設定の項目。これ以外（ai・services 等のバインディングや routes）があれば起動しない。
 * 常にリモートに接続する種類を含めて、列挙していない項目はすべて拒否する
 */
const allowedConfigKeys = new Set([
  'name', 'main', 'compatibility_date', 'compatibility_flags',
  'vars', 'kv_namespaces', 'r2_buckets', 'durable_objects', 'd1_databases', 'assets', 'migrations',
  'limits', 'observability', 'queues',
]);

/**
 * @typedef {{ kind: 'production', main?: string, vars?: Record<string, string> }
 *   | { kind: 'standalone', configPath: string }} WorkerSpec
 * production は wrangler.jsonc から作り、main（tests/integration/support からのパス。既定は dist/index.js）と vars を差し替える。
 * standalone は本番と無関係な Worker の設定（tests/integration/support からのパス）
 */

/**
 * @typedef {{ origin: string, server: import('wrangler').TestHarness }} StartedWorker
 * origin は `http://127.0.0.1:{port}` 形式で、末尾の `/` は付けない
 */

/**
 * remote（experimental_remote）指定を探す。見つかった場所を返す
 * @param {unknown} value
 * @param {string} path
 * @returns {string[]}
 */
function remoteEntries(value, path) {
  if (Array.isArray(value)) return value.flatMap((item, index) => remoteEntries(item, `${path}[${index}]`));
  if (value === null || typeof value !== 'object') return [];
  return Object.entries(value).flatMap(([key, item]) =>
    (key === 'remote' || key === 'experimental_remote') && item !== false ? [`${path}.${key}`] : remoteEntries(item, `${path}.${key}`));
}

/**
 * 設定に許可していない項目や remote 指定があれば例外を投げる
 * @param {Record<string, unknown>} config
 * @param {string} source
 */
export function assertLocalOnly(config, source) {
  const unknown = Object.keys(config).filter(key => !allowedConfigKeys.has(key));
  if (unknown.length > 0) {
    throw new Error(`${source}: 統合テストで許可していない設定があります: ${unknown.join(', ')}`);
  }
  const remote = remoteEntries(config, 'config');
  if (remote.length > 0) {
    throw new Error(`${source}: remote 指定のバインディングは統合テストで使えません: ${remote.join(', ')}`);
  }
}

/**
 * Wrangler の設定ファイルを読み、環境ごとの設定（env）と $schema を除いたインライン設定にする
 * @param {string} configPath
 */
function readInlineConfig(configPath) {
  const { rawConfig } = experimental_readRawConfig({ config: configPath });
  const { env: _env, $schema: _schema, ...config } = rawConfig;
  return config;
}

/**
 * WorkerSpec を createTestHarness の WorkerInput（インライン設定）にする
 *
 * main・assets.directory・D1 の migrations_dir は絶対パスにする。許可していない項目や remote 指定があれば例外を投げる
 * @param {WorkerSpec} spec
 * @returns {{ config: import('wrangler').Unstable_RawConfig }}
 */
export function toWorkerInput(spec) {
  if (spec.kind === 'production') {
    const source = join(repositoryRoot, 'wrangler.jsonc');
    const base = readInlineConfig(source);
    const config = {
      ...base,
      main: spec.main === undefined ? resolve(repositoryRoot, base.main) : resolve(supportDirectory, spec.main),
      assets: base.assets && { ...base.assets, directory: resolve(repositoryRoot, base.assets.directory) },
      vars: { ...base.vars, ...testVars, ...spec.vars },
      d1_databases: base.d1_databases?.map(database => ({
        ...database, migrations_dir: resolve(repositoryRoot, database.migrations_dir),
      })),
    };
    assertLocalOnly(config, source);
    return { config };
  }
  const source = resolve(supportDirectory, spec.configPath);
  const base = readInlineConfig(source);
  if (typeof base.main !== 'string') throw new Error(`${source}: main がありません`);
  const config = { ...base, main: isAbsolute(base.main) ? base.main : resolve(dirname(source), base.main) };
  assertLocalOnly(config, source);
  return { config };
}

/**
 * 上限時間内に終わらなければ例外にする
 * @param {Promise<void> | undefined} promise
 * @param {number} milliseconds
 * @param {string} message
 */
async function withDeadline(promise, milliseconds, message) {
  if (promise === undefined) return;
  let timer;
  const deadline = new Promise((_, reject) => {
    timer = setTimeout(() => reject(new Error(message)), milliseconds);
  });
  try {
    await Promise.race([promise, deadline]);
  } finally {
    clearTimeout(timer);
  }
}

/**
 * テスト用 Worker を起動して D1 のマイグレーションを適用し、現在の describe の終了時に止める
 *
 * describe の本体で呼ぶ。起動に失敗したときは beforeAll で例外をそのまま投げ、テストを失敗させる。
 * テストが失敗したときは server.debug() で workerd のログを出す
 * @param {WorkerSpec} spec
 * @returns {() => StartedWorker} 起動後の Worker を返す関数（beforeAll の後に呼ぶ）
 */
export function useWorker(spec) {
  /** @type {import('wrangler').TestHarness | undefined} */
  let server;
  /** @type {StartedWorker | undefined} */
  let started;
  beforeAll(async () => {
    try {
      const input = toWorkerInput(spec);
      server = createTestHarness({ root: supportDirectory, workers: [input] });
      const { url } = await server.listen();
      for (const { binding } of input.config.d1_databases ?? []) await server.getWorker().applyD1Migrations(binding);
      started = { origin: url.origin, server };
    } catch (error) {
      // beforeAll の失敗では onTestFailed が動かないので、ここで診断を出す。診断の失敗で元のエラーを隠さない
      try {
        server?.debug();
      } catch {
        // 元のエラーを優先する
      }
      throw error;
    }
  });
  beforeEach(context => {
    context.onTestFailed(() => started?.server.debug());
  });
  // 起動の失敗・timeout の場合も含めて資源を解放する。close() は起動途中なら決着を待つため、上限を付ける
  afterAll(async () => {
    await withDeadline(server?.close(), closeDeadlineMs, 'Worker の終了が時間内に終わりませんでした');
  });
  return () => {
    if (started === undefined) throw new Error('Worker が起動していません（beforeAll の失敗を確認）');
    return started;
  };
}
