詳細設計書：workerd 統合テストの Vitest 移行

- 設計者：Claude（夜間タスク）
- 関連Issue：#25（本 Issue）、#53（Playwright E2E）、#97（投稿スナップショットテストの整理）、#102（システムテスト）、#23（CI。CD は対象外）、#75・#76・#77・#78（認証・アカウント周辺の改修。統合テストの主な利用者）
- 関連する機能要件・外部設計：
  - #25 本文「方針」「対応内容」「検証・完了条件」
  - #102 本文「Runtime integration tests: workerd + Wrangler / Vitest (#25)」（テスト階層の位置付け）
  - AGENTS.md §6「Development and verification」（`npm test` の構成、CI の実行範囲）、§4「Durable Objects and persistence」（統合テストで保存の意味論・原子性を検証する）
  - `docs/development.md`（ビルドとテストの手順）
  - Cloudflare Workers のテスト文書（#25「参考」）。Wrangler 4.158.0（`package-lock.json` の版）の型定義 `wrangler-dist/cli.d.ts` にある `createTestHarness()` の API

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - `tests/*.integration.test.js` の実 workerd 統合テスト（Wrangler `unstable_dev()` ＋ `node:test`）を、テストランナー Vitest ＋ Wrangler `createTestHarness()` に移す。
  - 検証対象は今までどおり、hx4s の生成・Scala.js リンク・HonoX/Vite の production build を経た `dist/index.js`（と `dist/` の Static Assets）を、ローカル workerd で実行したもの。Hono の `app.request()` や Node.js 上のモックに置き換えない。
  - 統合テストの実行コマンドを用意し、ビルドが無い・失敗したときは「skip」ではなく失敗にする。CI でも同じコマンドを実行する。
- 入出力
  - 入力：ビルド済み `dist/`、`wrangler.jsonc`、テスト専用の Wrangler 設定（`tests/integration/support/wrangler.*.jsonc`）とテスト専用 Worker（同 `*-worker.mjs`）。
  - 出力：Vitest のテスト結果（終了コード、標準出力。CI では GitHub Actions の注釈）。
- 業務ルール（テスト基盤としての決まり）
  - 既存のアサーション・負のケース・RPC・競合・永続化の検証を減らさない。テストの意味を変える書き換えはしない（構文の置き換えに限る）。
  - 本番リソースに接続しない：`persist` は使わずメモリ上の一時ストレージ、外部サービス（Turnstile・メール）はテスト専用 Worker で差し替え、秘密値は固定のテスト値を明示的に渡す。開発者の `.dev.vars` で認証等が有効になり外部へ実リクエストが出る経路は、5 章と 7.3 Q7 の対策で塞ぐ。
  - 初期データの投入は現行どおり各テストの中で HTTP（管理画面・bbs.cgi）とテスト専用 Worker の RPC で行い、共通の投入処理は作らない（現行のテストに共有すべき投入処理が無いため）。
  - テスト専用の経路（`/__test/*`）は `tests/` のテスト専用 Worker にだけ置き、本番ビルド（`dist/index.js`）に入れない（現状どおり）。
- 制約事項
  - 依存の追加は本設計書の承認が前提（AGENTS.md・夜間タスク規約）。追加するのは `vitest` だけとし、`@cloudflare/vitest-plugin` は採用しない（7.2 D2）。
  - Wrangler の版は上げない。`createTestHarness()` は現在の `wrangler@4.158.0` に含まれる。
  - Vitest は Vite 8 の peerDependency を満たす版（`vitest@5`。peer は `vite ^6.4 || ^7 || ^8`、engines は `node ^22.12.0 || ^24 || >=26`）を使う。
  - CI は Ubuntu と Windows の両方で通ること。
- 対象範囲
  - 対象：`tests/admin.integration.test.js`、`auth.integration.test.js`、`post-rate.integration.test.js`、`rpc.integration.test.js`、`storage-atomicity.integration.test.js`（#25 が挙げる 5 本）と、#25 起票後に追加された `monazilla-routing.integration.test.js`（7.3 Q1）。`tests/support/` のテスト専用 Worker・設定。`package.json` のスクリプト、`.github/workflows/ci.yml`、AGENTS.md §6、`docs/development.md`。
  - 対象外：SSR・hydration・generated-app・bundle 等の Node.js/jsdom テスト（`node:test` のまま。#25「同時に Vitest へ移行するかは分離して判断」。7.3 Q3）、Scala の `sbt test`、Playwright（#53）、システムテスト（#102）、投稿スナップショットの整理（#97）、CD（#23 の CD 部分は人手対応）。

1.2 既存実装

- 関連するモジュール
  - `tests/*.integration.test.js`（6 本）：各ファイルが 1 つのトップレベル `test()` の中で `unstable_dev()` により Worker を起動し、`t.after(() => worker.stop())` で止める。`dist/index.js` が無ければ `skip`（`storage-atomicity` は dist を使わないので skip 条件なし）。
  - 入れ子の `t.test()` を使うのは `auth`（10 件）と `monazilla-routing`（7 件）。`admin`・`post-rate`・`rpc`・`storage-atomicity` は 1 つの関数内に一連のシナリオを書いている。
  - `tests/support/`：
    - `auth-worker.mjs`：`dist/index.js` を import し、`/__test/rpc`（DO の RPC 直呼び）、`/__test/pbkdf2`、外部 fetch の差し替え（Turnstile）、メール送信先の差し替え、設定欠落の再現（`/__test/no-secret/` 等）を提供する。
    - `rpc-worker.mjs`：`Thread`・`Board` を再 export し、POST の JSON で DO の RPC を呼ぶ。
    - `storage-probe-worker.mjs`：本番と無関係な SQLite DO `TestStorageProbe` で同期 KV と SQL のトランザクションを調べる。
    - `wrangler.auth.jsonc`・`wrangler.rpc.jsonc`・`wrangler.storage-probe.jsonc`：上記用の設定（固定のテスト値。本番の値は含まない）。
  - `package.json`：`"test": "node --test tests/*.test.js"`（統合テストも同じグロブで実行）、`"pretest": "sbt bbs/Test/fastLinkJS bbsClient/fastLinkJS generatedAppCheck"`。
  - `.github/workflows/ci.yml`：`v6:build` → `v6:typecheck` → `pretest` → `npm run test --ignore-scripts` → `ci-dev-smoke`。
- 現状の仕様・問題点
  - `unstable_dev()` は非推奨の方向（Cloudflare は統合テストに `createTestHarness()` を推奨）。
  - `dist/` が無いと統合テストが skip され、`node --test` は成功で終わる（#25「統合テスト未実行が成功として扱われない」に反する）。
  - `admin`・`post-rate` は `vars: {ADMIN_PASSWORD: ...}` を `unstable_dev` に渡している。ルートの `wrangler.jsonc` を使うテストは、開発者の `.dev.vars`（git 管理外。`docs/auth-integration.md` の認証設定等）も読み込むため、手元と CI で条件が変わりうる。
- 再利用する処理
  - テスト専用 Worker 3 本と設定 3 本は、配置を移すだけで中身はそのまま使う（7.2 D3）。
  - 各テストの HTTP 呼び出し・アサーション（`node:assert/strict`）はそのまま使う（7.2 D4）。
- 変更・削除する処理
  - `tests/*.integration.test.js` → `tests/integration/*.test.js` に移し、`node:test` と `unstable_dev` を Vitest と共通ハーネスに置き換える。
  - `tests/support/` → `tests/integration/support/` に移す（統合テスト以外に参照元が無いことを確認済み）。
  - `dist` の有無による skip を削除し、Vitest の globalSetup で失敗させる。
- 既存機能への影響
  - アプリケーションのコード（`bbs/`・`app/`・`common/` 等）、`wrangler.jsonc`、本番ビルドの内容は変更しない。
  - `npm test` の実行範囲は変わらない（Node のテスト＋統合テスト）。統合テストは dist が無いと失敗するようになる（意図した変更）。
  - `node --test tests/*.test.js` は `tests/integration/` 配下を拾わない（サブディレクトリはグロブの対象外）ため、二重実行にならない。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

該当なし（アプリケーションのストレージ構造・キー・形式は変更しない）。テストが使うストレージは `createTestHarness()` が作るメモリ上の一時ストレージ（DO・R2・KV）で、テストの終了時に `close()` で破棄する。

2.2 データ型

該当なし（同上）。

2.3 インターフェース

該当なし（同上）。

2.4 データ整合性

- テスト間の状態分離（#25「テスト間の状態汚染がない」）
  - ファイル単位：各テストファイルが自分のハーネス（workerd 1 つ）を起動し、他ファイルとストレージを共有しない。
  - ファイル内：一連のシナリオとして状態を引き継ぐテストと、独立したテストを区別する（3.5）。独立したテストを後から足す場合は、新しいファイルにするか `server.reset()`（ストレージを作り直す）を使う。
- 意図的な競合試験（`auth` の並行 `create`・索引の並行予約・AuthRate の並行計数）は `Promise.all` のまま残す。Vitest のテスト並列化（`test.concurrent`）は使わない。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | 所属 | 依存先 |
| --- | --- | --- | --- |
| `vitest.config.ts` | 統合テストの対象、timeout、並列化、globalSetup、レポーター | テスト基盤（ルート） | `vitest/config` |
| `tests/integration/support/global-setup.js` | 実行前に `dist/index.js` と `dist/static/client.js` の存在を確かめ、無ければ失敗させる | テスト基盤 | `node:fs` |
| `tests/integration/support/harness.js` | テスト用 Worker の起動・URL 取得・終了、失敗時の診断出力をまとめる | テスト基盤 | `wrangler`（`createTestHarness`）、`vitest` |
| `tests/integration/support/*-worker.mjs`、`wrangler.*.jsonc` | テスト専用 Worker と設定（既存のまま移動） | テスト専用 Worker | `dist/index.js`、`cloudflare:workers` |
| `tests/integration/*.test.js` | 各統合テスト | テスト | `harness.js`、`vitest`、`node:assert/strict` |

3.2 データ型

```ts
// tests/integration/support/harness.js の JSDoc 型（JS のまま。7.2 D5）

/** 起動するテスト用 Worker の指定 */
type WorkerSpec = {
  /** リポジトリルートからの Wrangler 設定のパス */
  configPath: string;
  /** 設定の vars を上書きするテスト値 */
  vars?: Record<string, string>;
  /** `.dev.vars` を上書きするテスト用の秘密値 */
  secrets?: Record<string, string>;
};

/** 起動済みの Worker */
type StartedWorker = {
  /** `http://127.0.0.1:{port}` 形式。末尾の `/` は付けない */
  origin: string;
  /** 下層の TestHarness（reset・getLogs・debug 用） */
  server: import('wrangler').TestHarness;
};
```

3.3 インターフェース

```js
// tests/integration/support/harness.js

/**
 * テスト用 Worker を起動し、現在の describe の終了時に止める
 *
 * beforeAll の中で呼ぶ。起動に失敗したときは例外をそのまま投げ、テストを失敗させる。
 * テストが失敗したときは afterEach で server.debug() を呼び、workerd のログを出す
 */
export function useWorker(spec: WorkerSpec): () => StartedWorker

/** 本番と同じ wrangler.jsonc と dist/index.js を使う Worker の指定 */
export const productionWorker: (extra?: Pick<WorkerSpec, 'vars' | 'secrets'>) => WorkerSpec
```

- `useWorker` は Vitest の `beforeAll`／`afterAll`／`afterEach` を登録し、起動後の `StartedWorker` を返す関数（getter）を返す。`beforeAll` が終わるまで値が無いため、テスト本体からは getter 経由で参照する。
- `productionWorker()` は `configPath: 'wrangler.jsonc'` を返す。`ADMIN_PASSWORD` は現行どおり `vars` で渡す（現行の指定方法を変えない）。
- `productionWorker()` は、`.dev.vars` から読まれうる認証・外部サービスの設定（`AUTH_SECRET`、`TURNSTILE_SITE_KEY`、`TURNSTILE_SECRET_KEY` 等。`docs/auth-integration.md` の一覧に合わせる）を `secrets` で空文字に上書きし、CI（`.dev.vars` が無い）と同じ「認証未設定」の条件にそろえる（5 章、7.3 Q7）。値は空文字だけで、秘密値は書かない。

```ts
// vitest.config.ts
import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: {
    include: ['tests/integration/**/*.test.js'],
    globalSetup: ['tests/integration/support/global-setup.js'],
    environment: 'node',
    testTimeout: 120_000,
    hookTimeout: 180_000,
  },
});
```

- ファイル単位の並列実行（1 ファイル = 1 workerd、ファイル内は順に実行）と、GitHub Actions 上での `github-actions` レポーター（失敗の注釈）は Vitest の既定なので設定に書かない。
- ルートに `vitest.config.ts` を置くと、Vitest は `vite.config.ts`（hx4s・HonoX のプラグインと sbt 呼び出しを含む）を読まない。統合テストは build 済みの `dist/` だけを使うので、Vite のビルド設定は不要（#25「既存 Vite ビルド設定の不要な変更は避ける」）。
- `tsconfig.json` の `include` に `vitest.config.ts` を足し、`npm run v6:typecheck` の対象にする。

package.json のスクリプト（名称は 7.3 Q2）：

```jsonc
{
  "pretest": "sbt bbs/Test/fastLinkJS bbsClient/fastLinkJS generatedAppCheck",  // 変更なし
  "test": "npm run test:node && npm run test:integration:run",
  "test:node": "node --test tests/*.test.js",
  "test:integration": "npm run v6:build && npm run test:integration:run",
  "test:integration:run": "vitest run"
}
```

- `test:integration`：生成とビルドをしてから統合テストを実行する（#25「必要な生成・ビルドを行ってから Vitest を実行」）。ビルドが失敗すれば `&&` で止まり、失敗で終わる。
- `test:integration:run`：ビルドせずに実行する。CI のようにビルド済みのときに使う。`dist/` が無ければ globalSetup が失敗させる。古い `dist/` が残っていればそれを対象に実行する（5 章「古いビルド成果物」）。
- `npm test` は `test:node` が失敗すると統合テストを実行しない（`&&`）。非 0 で終わるので成功扱いにはならない。CI は 2 段に分けるので両方の結果が出る。

CI（`.github/workflows/ci.yml`）：既存の `npm run test --ignore-scripts` を次の 2 段に分ける（ログの見分けのため。実行範囲は同じ）。

```yaml
      - name: npm run test:node
        run: npm run test:node
      - name: npm run test:integration:run（workerd 統合テスト）
        run: npm run test:integration:run
```

3.4 関数の組み合わせ

テストファイルの形（`post-rate` の例。中身のアサーションは現行のまま）：

```js
import { describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { productionWorker, useWorker } from './support/harness.js';

describe('Wrangler: BBS_FR_LEVEL の無い板は規制モードで、Samba24 が返信を拒否する', () => {
  const worker = useWorker(productionWorker({ secrets: { ADMIN_PASSWORD: 'local-integration-password' } }));

  test('連続した返信を拒否し、dat に残さない', async () => {
    const { origin } = worker();
    // 現行 post-rate.integration.test.js の本文をそのまま移す
  });
});
```

`useWorker` の処理：

```js
export function useWorker(spec) {
  let server;
  let started;
  beforeAll(async () => {
    server = createTestHarness({
      root: repositoryRoot,
      workers: [{ configPath: spec.configPath, vars: spec.vars, secrets: spec.secrets }],
    });
    try {
      const { url } = await server.listen();
      started = { origin: url.origin, server };
    } catch (error) {
      // beforeAll の失敗では afterEach が動かないので、ここで診断を出す
      server.debug();
      throw error;
    }
  });
  afterEach(context => {
    if (context.task.result?.state === 'fail') started?.server.debug();
  });
  // 起動に失敗した場合も含めて資源を解放する
  afterAll(async () => { await server?.close(); });
  return () => {
    if (!started) throw new Error('Worker が起動していません（beforeAll の失敗を確認）');
    return started;
  };
}
```

globalSetup：

```js
export default function setup() {
  const missing = ['dist/index.js', 'dist/static/client.js'].filter(path => !existsSync(join(root, path)));
  if (missing.length > 0) {
    throw new Error(`${missing.join(', ')} がありません。npm run test:integration（または npm run v6:build）を実行してください`);
  }
}
```

- `storage-atomicity` は `dist/` を使わないが、globalSetup は全体に掛かる。統合テストは常にビルド後に実行する前提とし、分岐は作らない（7.2 D6）。

3.5 業務ルール（各テストの置き換え方）

| ファイル | 現状 | Vitest での形 | 状態の扱い |
| --- | --- | --- | --- |
| `admin` | 1 関数の一連のシナリオ（管理画面で板設定 → 投稿 → 移動等） | `describe` 1 つ、`test` 1 つ | 一連のシナリオ（前の手順の結果を使う） |
| `auth` | `t.test` 10 件 | `describe` 1 つ、`test` 10 件 | 一連のシナリオ。後のテストは前のテストが作ったアカウント（`aaaaaaaaaaaaaaaa` 等）を使う。`describe` の説明に明記する |
| `monazilla-routing` | `t.test` 7 件 | `describe` 1 つ、`test` 7 件 | 「データが無いとき」を前提にするテストが先、`bbs.cgi` の POST（データを作る）が最後。順序依存を `describe` の説明に明記する |
| `post-rate` | 1 関数 | `describe` 1 つ、`test` 1 つ | 一連のシナリオ |
| `rpc` | 1 関数 | `describe` 1 つ、`test` 1 つ | 一連のシナリオ |
| `storage-atomicity` | 1 関数（同じ DO を 2 回実行） | `describe` 1 つ、`test` 1 つ | 一連のシナリオ（2 回目は「既存の表・キャッシュがあっても同じ」の検証） |

- 置き換えの対応：
  - `test(name, {timeout, skip}, async t => …)` → `describe(name, …)` ＋ `useWorker`。`timeout` は `vitest.config.ts` の `testTimeout`、`skip` は削除（globalSetup で失敗）。
  - `t.after(() => worker.stop())` → `useWorker` の `afterAll`。
  - `await t.test(name, fn)` → `test(name, fn)`。Vitest は同じファイル内のテストを宣言順に 1 つずつ実行する（`test.concurrent`・`sequence.shuffle` は使わない）。
  - `unstable_dev(...)` の `worker.address`・`worker.port` → `worker().origin`。ハーネスは `127.0.0.1` のランダムなポートで待ち受ける（Wrangler 4.158.0 の実装で確認）。`auth` だけは現行が `http://localhost:{port}` を使っている（Cookie の `__Host-` とホスト名の検証のため）ので、同じポートでホスト名を `localhost` に置き換えた origin を使う（7.3 Q4）。
  - 現行の `auth` は `origin` を閉じ込めたヘルパー（`rpc`・`post`・`session` 等）を外側の関数で作っている。Vitest では `describe` の本体が Worker の起動前（収集時）に動くため、ヘルパーは呼ばれた時点で `worker().origin` を読む形にする。`now`（テスト開始時刻の秒）は現行どおり全テストで共有する 1 つの値とし、`beforeAll` で起動後に決める。
- 一連のシナリオで前のテストが失敗すると、後のテストも連鎖して失敗する。これは現行の `node:test` と同じで、診断は最初の失敗を見る。分割して独立させることは本 Issue では行わない（#97・#102 で扱う。7.2 D4）。

# 4. UI・画面項目

該当なし（テスト基盤の変更で、画面は変更しない）。

4.1 UI

該当なし（同上）。

4.2 画面項目

該当なし（同上）。

4.3 イベント・操作

該当なし（同上）。

4.4 画面状態

該当なし（同上）。

# 5. 異常系

［ビルド成果物が無い］

- 発生箇所：`global-setup.js`
- 発生条件：`dist/index.js` または `dist/static/client.js` が無い
- エラー型・例外：`Error`（不足ファイル名と実行すべきコマンドを含む）
- 処理継続・中断：全テストを実行せずに中断し、Vitest は非 0 で終了する
- 利用者への通知：エラーメッセージ（CI ではジョブの失敗）
- データ・システム状態への影響：なし
- 復旧方法：`npm run test:integration`（ビルド込み）または `npm run v6:build` の後に再実行

［ビルドが失敗した］

- 発生箇所：`npm run test:integration` の `v6:build`
- 発生条件：生成・Scala.js リンク・Vite ビルドの失敗
- エラー型・例外：npm スクリプトの非 0 終了
- 処理継続・中断：Vitest を実行せずに中断（`&&`）
- 利用者への通知：ビルドのエラー出力
- データ・システム状態への影響：古い `dist/` が残る場合がある。ただし `test:integration` はビルド失敗で止まるため、古い成果物でテストが成功扱いになることはない
- 復旧方法：ビルドエラーを直す

［Worker の起動に失敗した］

- 発生箇所：`useWorker` の `beforeAll`（`server.listen()`）
- 発生条件：設定の誤り、DO の migration の不一致、workerd の起動失敗、ポートの確保失敗
- エラー型・例外：`createTestHarness` が投げる例外をそのまま伝える
- 処理継続・中断：Vitest はその `describe` を失敗とし、配下のテストを実行しない（skip 表示）。全体の終了コードは非 0。他ファイルは続行
- 利用者への通知：例外のメッセージと、`beforeAll` 内で出す `server.debug()`（workerd のログとイベントの時系列）
- データ・システム状態への影響：`afterAll` の `close()` で資源を解放する（起動途中で失敗した場合も閉じる）
- 復旧方法：ログから原因を特定して直す。手元で `npx vitest run tests/integration/<file>` で再現する

［テストが timeout した］

- 発生箇所：各 `test`、`beforeAll`
- 発生条件：`testTimeout`（120 秒）・`hookTimeout`（180 秒）を超えた
- エラー型・例外：Vitest の timeout エラー
- 処理継続・中断：そのテストは失敗。`afterAll` で Worker を止める
- 利用者への通知：失敗したテスト名と timeout。`server.debug()` のログ
- データ・システム状態への影響：なし（メモリ上のストレージ）
- 復旧方法：遅い処理を調べる。Windows CI で恒常的に足りない場合は値の見直しを Issue で相談する

［古いビルド成果物］

- 発生箇所：`npm run test:integration:run`
- 発生条件：ソースを変更した後、ビルドせずに実行した
- エラー型・例外：なし
- 処理継続・中断：古い `dist/` を対象に実行される
- 利用者への通知：なし（globalSetup は存在だけを確かめる）
- データ・システム状態への影響：古い成果物での成功を、変更後の成功と取り違えるおそれ
- 復旧方法（予防）：手元では `npm run test:integration`（ビルド込み）を使うよう `docs/development.md` に書く。CI は毎回 `v6:build` の後に実行するので影響しない

［開発者の `.dev.vars` が混ざる］

- 発生箇所：ハーネスの設定読み込み（Wrangler は設定ファイルと同じ場所の `.dev.vars` を全部読み込み、`secrets` は指定したキーだけを上書きする）
- 発生条件：開発者の手元のルートに `.dev.vars`（git 管理外。認証や Turnstile の設定を含みうる）がある
- エラー型・例外：なし（値が変わるだけ）
- 処理継続・中断：—
- 利用者への通知：—
- データ・システム状態への影響：ルートの `wrangler.jsonc` を使う `admin`・`post-rate`・`monazilla-routing` で認証が有効になり、結果が CI と変わる。Turnstile の実キーがあれば外部へ実リクエストが出るおそれ（次の異常系）
- 復旧方法（予防）：`productionWorker()` が認証・外部サービスの設定キーを `secrets` で空文字に上書きする（3.3）。テスト専用設定（`wrangler.auth.jsonc` 等）は `tests/integration/support/` に置くため、ルートの `.dev.vars` は読まれない。一覧に無いキーが将来増えた場合の取りこぼしは残るため、7.3 Q7 で方式を確認する。実装時に、認証設定を入れた `.dev.vars` がある状態でもテストが通ることを確認する（7.1）

［本番リソースへの接続・外部への実リクエスト］

- 発生箇所：テスト専用 Worker、ハーネス
- 発生条件：`remote: true` のバインディングや、外部 URL への fetch。ハーネスは Worker からの外部 fetch を Node の `fetch` でそのまま外へ出す
- エラー型・例外：`auth-worker.mjs` は想定外の外部 fetch で `Error('unexpected external fetch …')` を投げる（現行どおり）。ルートの `wrangler.jsonc` を使うテストには同じ遮断が無い。現行のテストで外部 fetch が起きるのは認証（Turnstile 検証）だけで、前の異常系の対策で認証を未設定にそろえるため発生しない
- 処理継続・中断：そのテストは失敗
- 利用者への通知：エラーメッセージ
- データ・システム状態への影響：なし（接続しないことを保証するための失敗）
- 復旧方法：テスト専用 Worker で差し替える。リモートのバインディングは使わない（Wrangler 設定に `remote` を書かない）

# 6. 非機能要件

性能・スケーラビリティ

- 現行の `node --test` はファイルを並列に実行している。Vitest でもファイル単位の並列（`fileParallelism: true`、ワーカー数は既定）とし、所要時間を大きく変えない。Windows CI で不安定になった場合は `maxWorkers` を絞る（7.3 Q5）。
- ファイル内のテストは順に実行する（共有状態のため）。

可用性・信頼性

- 繰り返し実行で安定すること（#25 完了条件）。ハーネスのストレージはメモリ上で毎回新しく作るため、前回の実行の状態は残らない。実装時に 3 回連続の実行で同じ結果になることを確認する（7.1）。
- Vitest の `retry` は使わない（不安定さを隠さない）。

セキュリティ

- テスト用の秘密値は固定の公開テスト値（現行の `local-integration-password` 等）だけを使う。本番の salt・`ADMIN_PASSWORD`・`AUTH_SECRET` 等をテスト・設定・ログに書かない。
- テスト専用経路は `tests/` のテスト専用 Worker にだけ置き、本番ビルドに入れない。`dist/index.js` に `__test` 経路が無いことは既存の `worker-bundle.test.js` 等の範囲外のため、本 Issue では追加しない（現状どおり、本番コードには最初から存在しない）。

保守性・拡張性

- Worker の起動・終了・診断を `harness.js` にまとめ、各テストファイルから `unstable_dev` の重複したオプション指定をなくす。
- テストの追加方法（新しいファイルを `tests/integration/` に置く、共有状態の扱い）を `docs/development.md` に書く。

互換性

- アプリケーションの挙動・Monazilla 互換・保存形式は変更しない。テストの期待値も変更しない。
- Node.js 22（CI）で動くこと。`vitest@5` は Node `^22.12.0` を要求する。`actions/setup-node` の `"22"` は最新の 22.x を入れるため満たす。`docs/development.md` の Node の要件に「22.12 以上」を書く。

アクセシビリティ

該当なし（画面の変更なし）。

運用・監視

- CI の失敗時は、失敗したテスト名（GitHub Actions の注釈）と `server.debug()` の出力をログに残す。
- 手元での再現手順（`npm run test:integration`、1 ファイルだけ実行する方法）を `docs/development.md` に書く。

リソース・コスト

- devDependency に `vitest` を追加する（推移的依存を含め `package-lock.json` が増える）。本番バンドル（`dist/`）には含まれない。
- CI の所要時間は現行と同程度を見込む。実装時に移行前後の所要時間を PR に記録する。

# 7. その他

7.1 テスト観点

- 正常系
  - 6 本の統合テストが Vitest 上で、Ubuntu と Windows の CI で成功する。
  - 移行前と移行後で、各ファイルのテスト件数（`t.test` → `test`）とアサーションが一致する（差分レビューで確認）。
- 異常系
  - `dist/` を消して `npm run test:integration:run` を実行すると、テストを実行せずに非 0 で終了する。
  - `npm run test:integration` でビルドが失敗すると、Vitest を実行せずに非 0 で終了する（意図的にビルドを壊して手元で確認し、確認後に戻す）。
  - テストを 1 件意図的に失敗させると、Vitest が非 0 で終了し、`server.debug()` の出力が出る（手元で確認し、戻す）。
- 境界値
  - 認証設定（`AUTH_SECRET`・Turnstile の値。手元のダミー値）を入れた `.dev.vars` がある状態でも結果が変わらない。
- 業務ルール・不変条件
  - 既存の負のケース（Origin 拒否、設定欠落、外部検証失敗、Samba24 拒否、不正パラメータの 404 等）が残っている。
- データ整合性・並行実行
  - `auth` の並行 `create`・並行予約・並行計数が、Vitest 上でも 1 件だけ成功する等の期待どおりになる。
  - `storage-atomicity` の結果が現行と同じ。
  - 3 回連続で `npm run test:integration:run` を実行し、すべて成功する。
- 既存機能への影響
  - `npm run test:node`（Node/jsdom のテスト）が引き続き成功し、件数が変わらない。
  - `npm test` が Node のテストと統合テストの両方を実行する。
  - `sbt test`、`npm run v6:typecheck`、`ci-dev-smoke` が成功する。

7.2 設計上の判断

- D1：統合テストのハーネスに `createTestHarness()` を使う
  - 採用案：Wrangler の `createTestHarness()`（`wrangler@4.158.0` に含まれる）。
  - 代替案：`unstable_dev()` を Vitest から呼ぶ／`unstable_startWorker()`／Miniflare を直接使う。
  - 理由：#25 が第一候補とし、Cloudflare もビルド済み Worker の統合テストに推奨している。Wrangler の設定（DO の migration・Static Assets・vars/secrets）をそのまま使え、`reset()`・`getLogs()`・`debug()` で状態の作り直しと診断ができる。Wrangler の版を上げずに使える。
- D2：`@cloudflare/vitest-plugin`（`cloudflareTest()`）は採用しない
  - 採用案：Node 側の Vitest ＋ハーネスだけにする。
  - 代替案：Worker 内部で動く Vitest project を別に作る。
  - 理由：#25「必要性を確認した上で」。現行の統合テストで Worker 内部から見る必要があるもの（DO の RPC 直呼び、PBKDF2、ストレージの原子性）は、すでにテスト専用 Worker の HTTP 経路で検証しており、プラグインが無くても移行できる。依存を増やさない。必要になったときに別 Issue で導入する。
- D3：テスト専用 Worker と設定は中身を変えずに `tests/integration/support/` へ移す
  - 代替案：ハーネスの `getWorker().getEnv()`・`getDurableObjectStorage()` で DO を Node 側から直接呼び、テスト専用 Worker をなくす。
  - 理由：移行の差分を小さくし、検証内容の同一性をレビューしやすくする。`getEnv()` 経由の RPC は引数・戻り値の直列化経路が現行と異なり、検証の意味が変わるおそれがある。
- D4：アサーションは `node:assert/strict` のまま、`expect` に書き換えない。一連のシナリオの分割もしない
  - 理由：#25「既存アサーションと負のケースを維持」。構文だけを置き換え、意味の変更を差分に混ぜない。テストの分割・独立化は #97・#102 で扱う。Vitest は `node:assert` の例外もテスト失敗として扱う。
- D5：テストファイルとハーネスは JavaScript のまま（`vitest.config.ts` だけ TypeScript）
  - 理由：既存の `tests/` はすべて `.js`/`.mjs`。TypeScript 化は本 Issue の範囲外。設定ファイルは Vitest の型（`defineConfig`）で検査できるよう TS にし、`v6:typecheck` の対象にする。
- D6：dist の有無の確認は globalSetup で一括して行い、`storage-atomicity` も含めて失敗させる
  - 理由：「統合テスト未実行が成功として扱われない」を単純に保証する。統合テストはビルド後に実行するものとし、ファイルごとの条件分岐を作らない。
- D7：`npm test` から統合テストを外さず、`test:node` と `test:integration:run` の合成にする
  - 理由：#25「既存 `npm test` の実行範囲を整理し、テストが意図せず除外されないようにする」。AGENTS.md の「`npm test` は Node のテストと workerd 統合テストを実行する」という説明とも合う。
- D8：`vitest` は `5.1.2` を固定で追加する
  - 理由：最新の安定版で、公開から 1 週間以上経ち、Vite 8 と Node 22.12 以上に対応する。`package.json` は主要なビルド依存を固定版で書いているため合わせる。実装時点で新しい patch 版があれば、その時点の最新の patch に合わせてよい（PR に記録する）。

7.3 未決事項・確認事項

- Q1：`monazilla-routing.integration.test.js` も移行対象に含めてよいか
  - 質問：#25 は 5 本（auth / admin / post-rate / rpc / storage-atomicity）を挙げているが、その後に `monazilla-routing` が追加された。
  - 選択肢：A. 含める／B. 含めず `node:test` のまま残す。
  - 推奨案：A。同じ `unstable_dev` を使う統合テストで、残すと 2 つの方式が並存し、dist 欠落時の skip も残るため。
- Q2：npm スクリプトの名前
  - 質問：#25 は `npm run test:integration` を「名称案」としている。
  - 選択肢：A. `test:integration`（ビルド込み）＋`test:integration:run`（ビルドなし）＋`test:node`／B. `test:integration` をビルドなしにし、ビルド込みは `test:integration:build`。
  - 推奨案：A。#25 の「`test:integration` で必要な生成・ビルドを行ってから実行」に合わせる。
- Q3：Node/jsdom のテスト（SSR・hydration・generated-app・bundle）も Vitest に移すか
  - 質問：#25 は「統合テストの移行と分離して判断」としている。
  - 選択肢：A. 本 Issue では移さず、必要なら別 Issue／B. 同時に移す。
  - 推奨案：A。差分を小さくし、統合テストの移行の検証に集中するため。移す場合は Vitest の projects で統合テストと分ける。
- Q4：`auth` テストの origin のホスト名
  - 質問：現行は `http://localhost:{port}` で接続している（他は `worker.address`）。ハーネスの `listen()` が返す URL のホスト名によっては、Cookie（`__Host-`）や Origin 検証の結果が変わる可能性がある。
  - 選択肢：A. ハーネスの URL のホスト名を `localhost` に置き換えて使う／B. ハーネスの URL をそのまま使い、必要ならテストの期待値を見直す。
  - 補足：ハーネスは `127.0.0.1` で待ち受けることを Wrangler 4.158.0 の実装で確認した。`localhost` が IPv6（`::1`）を先に引く環境（Windows 等）で `127.0.0.1` だけの待ち受けに届くかは実装時に確認する。届かない場合は、ハーネスの `server.fetch()` に `http://localhost:{port}/…` の絶対 URL を渡し、Worker が見るホスト名を `localhost` にする方法を使う。
  - 推奨案：A。テストの意味を変えないため。期待値の見直しが必要になった場合は実装を止めて確認する。
- Q5：ファイル単位の並列実行
  - 質問：workerd を最大でファイル数（6）同時に起動する。Windows CI で資源が足りず不安定になる可能性がある。
  - 選択肢：A. 既定の並列（現行の `node --test` と同等）／B. `fileParallelism: false` で直列（所要時間は増える）。
  - 推奨案：A で始め、CI で不安定なら B または `maxWorkers` の制限に切り替えて PR に記録する。
- Q6：`vitest` の依存追加の承認
  - 質問：3ch の規約上、依存の追加は設計書の承認が必要。
  - 推奨案：`vitest@5.1.2`（devDependency。D8）の追加を本設計の承認に含める。`@cloudflare/vitest-plugin` は追加しない（D2）。
- Q7：開発者の `.dev.vars` からの切り離し方
  - 質問：ルートの `wrangler.jsonc` を使うテストに `.dev.vars` が読まれる（5 章）。どう切り離すか。
  - 選択肢：A. 認証・外部サービスの設定キーを `secrets` で空文字に上書きする（3.3）／B. ルートに `.dev.vars` か `.env` があれば globalSetup で失敗させ、退避を促す／C. `wrangler.jsonc` を読み込んで `WorkerInput.config`（インライン設定）で渡し、設定ファイルの場所に依存しない形にする（`.dev.vars` が読まれないかは要検証）。
  - 推奨案：A。`npm run dev` に `.dev.vars` を使う開発者の手間を増やさず、CI と同じ条件にできる。キーの一覧は `docs/auth-integration.md` と合わせて保守する。キーの取りこぼしが問題になる場合は C を検証する。

7.4 特記事項

- `createTestHarness()` の実在と API（`listen`・`fetch`・`getWorker`・`reset`・`close`・`debug`、`WorkerInput` の `configPath`・`vars`・`secrets`）は `wrangler@4.158.0` の型定義で確認した。Static Assets（`wrangler.jsonc` の `assets`）と DO の migration がハーネスでも `unstable_dev` と同じに動くかは未検証で、実装の最初の段階で `admin` テスト 1 本を移して確かめる。動かない場合は実装を止め、7.3 に追記する。
- 実装の区切り（予定）：
  1. `vitest` 追加、`vitest.config.ts`、`global-setup.js`、`harness.js`、`storage-atomicity` と `rpc` の移行（dist の有無・テスト専用 Worker の動作を確認）
  2. `admin`・`post-rate`・`monazilla-routing` の移行（`wrangler.jsonc` と Static Assets）
  3. `auth` の移行（Cookie・Origin・並行試験）
  4. npm スクリプト・CI・AGENTS.md §6・`docs/development.md` の更新、旧ファイルの削除

# 8. 詳細設計レビュー

- [ ] 機能要件・外部設計と整合している。
- [ ] 既存実装・影響範囲を把握している。
- [ ] データの取得元・更新先が明確である。
- [ ] 関数の責務・型・インターフェースが適切である。
- [ ] 関数の組み合わせによって仕様を実現できる。
- [ ] UI・画面項目・操作が明確である。
- [ ] 業務ルール・異常系に漏れがない。
- [ ] データ整合性・非機能要件を考慮している。
- [ ] 必要なテスト観点が定義されている。
- [ ] AIによる意図しない仕様追加・変更がない。
- [ ] 設計者が設計判断とその理由を説明できる。

レビュー指摘・対応記録

- 2026-12-03 セルフレビュー（self-review-checklist A・G・H・J・E・K・L）：テンプレート §8 の観点で確認。指摘なし。
- 2026-12-03 AI レビュー（サブエージェント）の指摘と対応：
  1. 必須：Wrangler は `.dev.vars` を全部読み込み、`secrets` は指定キーだけを上書きするため、手元の認証設定でルート設定のテストの条件が変わる → 1.1・1.2・3.3・5 章に反映。`productionWorker()` で認証・外部サービスのキーを空文字に上書きする案を採り、方式を 7.3 Q7 に追加。
  2. 必須：ハーネスは外部 fetch を素通しにし、遮断は `auth-worker.mjs` にしか無い → 5 章「本番リソースへの接続」に明記。認証を未設定にそろえることで現行テストの外部 fetch（Turnstile）は起きないことを記載。
  3. 推奨：`beforeAll` 失敗時は `afterEach` が動かず `debug()` が出ない、起動途中の失敗で `close()` されない → 3.4 の `useWorker` を修正。
  4. 推奨：ハーネスは `127.0.0.1` 固定で待ち受ける → 3.5・7.3 Q4 に反映し、`localhost` の名前解決の確認と代替（`server.fetch()` に絶対 URL）を記載。
  5. 推奨：`auth` のヘルパーが `origin` を閉じ込めており、`describe` 本体は起動前に動く → 3.5 に、呼び出し時に `worker().origin` を読む形と `now` の扱いを記載。
  6. 推奨：`ADMIN_PASSWORD` を `vars` から `secrets` に変えていた → 現行どおり `vars` に戻した（3.3）。
  7. 推奨：古い `dist/` での実行 → 5 章に異常系「古いビルド成果物」を追加し、3.3 に記載。
  8. 軽微：`fileParallelism: true` と `github-actions` レポーターは既定 → `vitest.config.ts` から削除し、3.3 に既定である旨を記載。
  9. 軽微：`beforeAll` 失敗時の配下テストは skip 表示、`npm test` の `&&` の挙動、初期データ投入の扱い → 5 章・3.3・1.1 に反映。
- 2026-12-04 Codex CLI レビューの指摘（IntelliJ inspect は文書のみの変更のため省略。対応は未実施）：
  1. 重大（§1.1・§3.3・§5・§6・§7.1・§7.3 Q7）：外部通信の防止が `secrets` による空文字上書きのキー列挙に依存している。ルート設定を使う 3 本には外向き通信の遮断がなく、未列挙の設定や新しい `fetch` 経路で実リクエストを防げない。`.dev.vars`／`.env` を取り込まない設定解決、全 Worker 共通の外向き通信の既定拒否、`remote` バインディングの拒否、意図的な外向きリクエストが遮断される検証を設計に明記する。
  2. 高（§3.3・§5・§7.1・§7.2 D7）：`npm test` は `pretest` で本番ビルドを作らず既存の `dist/` を使うため、古い成果物でも成功し得る。CI の 2 ステップには実行条件がなく、Node テストが失敗すると統合テストが飛ばされ、「両方の結果を出す」という説明と矛盾する。`npm test` のビルド責務を確定し、CI ではビルド成功後に両系統の結果を取得できる実行条件（`if: always()` 等）を明示する。
  3. 高（§1.2・§3.1・§7.2 D1・D3・§7.4）：テスト用ファイルを 1 階層深い場所へ移すため、`dist/index.js` の相対 import や Wrangler 設定内の相対パスの修正要否が起動条件に落ちていない。§7.4 の先行検証は本文では `admin`、手順では `storage-atomicity`・`rpc` が先で、Static Assets の確認時点が一致しない。移設した `auth-worker` の起動、Static Assets の HTTP 応答、本番と同じ DO クラス・migration・binding・`compatibility_date` での RPC／保存を最初の検証項目にする。
  4. 高（§2.4・§3.5・§7.1・§7.2 D4）：順序依存の `test()` 群（`auth`・`monazilla-routing`）は、後続ケースだけを名前で絞り込むと前提データが作られない。共有状態に依存する手順は 1 つのシナリオとして実行し、独立ケースは初期データの投入とリセットを明示する。既存のアサーションと意図的な `Promise.all` は維持する。
  5. 中（§3.2〜§3.5・§7.3 Q4）：共通 getter の `origin` は `127.0.0.1` を返すが、§3.5 は `localhost` を使いつつ `worker().origin` を読むとしており、接続先と検証対象の Origin が区別されていない。`localhost` が `::1` に解決される環境向けの `server.fetch()` 案が、実際の HTTP 経路と同じ Host・Origin・Cookie の検証になるかも未確認。接続先とリクエスト上のホストをどこで決めるかを明記し、Ubuntu／Windows 双方で認証ケースを確認する。
  6. 中（§3.4・§5・§7.1）：`createTestHarness()` の呼び出しが `try` の外にあり、同期例外が診断処理を通らない。タイムアウト後に保留中の `listen()` や HTTP リクエストが止まる保証もない。起動途中の失敗・タイムアウト・終了処理の失敗を検証し、最初のエラーが診断処理に隠れず、プロセスやポートが残らないことを確認する。
  7. 低（§3.3・§3.4・§6・§8）：`ADMIN_PASSWORD` の渡し方が §3.3・§8（`vars`）と §3.4 の `post-rate` 例（`secrets`）で食い違う。コード例を `vars` にそろえ、起動時の上書き優先順位も確認する。
