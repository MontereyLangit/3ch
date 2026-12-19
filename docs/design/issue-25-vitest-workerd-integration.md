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
  - 入力：ビルド済み `dist/`、`wrangler.jsonc`（DO のクラス・binding・migration・`compatibility_date`・Static Assets をここから読む）、テスト専用 Worker（`tests/integration/support/*-worker.mjs`）、本番と無関係な原子性検証用の設定（`tests/integration/support/wrangler.storage-probe.jsonc`）。
  - 出力：Vitest のテスト結果（終了コード、標準出力。CI では GitHub Actions の注釈）。
- 業務ルール（テスト基盤としての決まり）
  - 既存のアサーション・負のケース・RPC・競合・永続化の検証を減らさない。テストの意味を変える書き換えはしない（構文の置き換えに限る）。
  - 本番リソースに接続しない：`persist` は使わずメモリ上の一時ストレージ、外部サービス（Turnstile・メール）はテスト専用 Worker で差し替え、秘密値は固定のテスト値を明示的に渡す。さらに次の 3 つを全 Worker 共通の既定にする（5 章、7.3 Q7）。
    - 開発者の `.dev.vars`／`.env` を読み込まない（設定の基準ディレクトリをテスト専用にする）。
    - Worker からの外向き通信は、ループバック（`127.0.0.1`・`localhost`・`::1`。ポートは問わない）以外をすべて拒否する。ハーネスの内部通信を妨げないため、ポートでは絞らない。
    - テストが使う種類（vars・KV・R2・Durable Objects・Static Assets）以外のバインディングや、`remote` 指定を含む設定では起動しない。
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
  - テスト専用 Worker 3 本は配置を移して使う。`dist/index.js` を指す相対 import は 1 階層深くなるので直す（`../../dist/index.js` → `../../../dist/index.js`）。`rpc-worker.mjs` は `Thread`・`Board` だけを再 export しているが、`wrangler.jsonc` から作る設定には `Account`・`AccountIndex`・`AuthRate` の binding と migration もあり、再 export が無いと workerd が起動しないため、この 3 つの再 export を足す（`auth-worker.mjs` と同じ形）。それ以外の中身は変えない（7.2 D3）。
  - 設定は `wrangler.auth.jsonc`・`wrangler.rpc.jsonc` を廃止し、`wrangler.jsonc` から作るインライン設定に置き換える（本番と同じ DO クラス・migration・binding・`compatibility_date` を使うため。7.2 D3）。`wrangler.storage-probe.jsonc` は本番と無関係な検証用なのでそのまま移す。
  - 各テストの HTTP 呼び出し・アサーション（`node:assert/strict`）はそのまま使う（7.2 D4）。
- 変更・削除する処理
  - `tests/*.integration.test.js` → `tests/integration/*.test.js` に移し、`node:test` と `unstable_dev` を Vitest と共通ハーネスに置き換える。
  - `tests/support/` → `tests/integration/support/` に移す（統合テスト以外に参照元が無いことを確認済み）。
  - `dist` の有無による skip を削除し、Vitest の globalSetup で失敗させる。
- 既存機能への影響
  - アプリケーションのコード（`bbs/`・`app/`・`common/` 等）、`wrangler.jsonc`、本番ビルドの内容は変更しない。
  - `npm test` の実行範囲は変わらない（Node のテスト＋統合テスト）。統合テストの前に `v6:build` を実行するようになる（古い `dist/` で成功しないため。3.3）。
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
| `tests/integration/support/harness.js` | テスト用 Worker の設定組み立て（`wrangler.jsonc` からのインライン設定、`remote` の拒否）、起動・URL 取得・終了、失敗時の診断出力 | テスト基盤 | `wrangler`（`createTestHarness`・`experimental_readRawConfig`）、`vitest` |
| `tests/integration/support/deny-outbound.js` | Vitest の setupFiles。Node の `globalThis.fetch` を包み、ループバック以外への通信を拒否して記録する | テスト基盤 | なし |
| `tests/integration/support/*-worker.mjs`、`wrangler.storage-probe.jsonc`、`wrangler.outbound-probe.jsonc` | テスト専用 Worker（既存 3 本を移動）と、外向き通信の遮断を確かめる `outbound-probe-worker.mjs` とその設定（新規。バインディングなし） | テスト専用 Worker | `dist/index.js`、`cloudflare:workers` |
| `tests/integration/*.test.js` | 各統合テスト | テスト | `harness.js`、`vitest`、`node:assert/strict` |

3.2 データ型

```ts
// tests/integration/support/harness.js の JSDoc 型（JS のまま。7.2 D5）

/** 起動するテスト用 Worker の指定。どちらの形も基準ディレクトリは tests/integration/support */
type WorkerSpec =
  | {
      /** wrangler.jsonc から作る。main だけを差し替える（既定は dist/index.js） */
      kind: 'production';
      /** tests/integration/support からの Worker のパス（テスト専用 Worker を使うとき） */
      main?: string;
      /** wrangler.jsonc の vars に重ねるテスト値（ADMIN_PASSWORD・AUTH_SECRET 等） */
      vars?: Record<string, string>;
    }
  | {
      /** 本番と無関係な Worker（storage-probe・outbound-probe） */
      kind: 'standalone';
      /** tests/integration/support からの Wrangler 設定のパス */
      configPath: string;
    };

/** 起動済みの Worker */
type StartedWorker = {
  /** 接続先。`http://127.0.0.1:{port}` 形式で、末尾の `/` は付けない */
  origin: string;
  /** 下層の TestHarness。server.fetch(絶対 URL) で Worker が見るホスト名を指定できる */
  server: import('wrangler').TestHarness;
};
```

3.3 インターフェース

```js
// tests/integration/support/harness.js

/**
 * テスト用 Worker を起動し、現在の describe の終了時に止める
 *
 * describe の本体で呼び、beforeAll で起動する。起動に失敗したときは例外をそのまま投げ、テストを失敗させる。
 * テストが失敗したときは onTestFailed（beforeEach で登録）で server.debug() を呼び、workerd のログを出す
 */
export function useWorker(spec: WorkerSpec): () => StartedWorker

/**
 * WorkerSpec を createTestHarness の WorkerInput（インライン設定）にする
 *
 * production：wrangler.jsonc を experimental_readRawConfig で読み、main・assets.directory を絶対パスにし、
 * vars にテスト値を重ねる。standalone：設定ファイルを同じく読み込んでインライン設定にする。
 * どちらも remote 指定のバインディングがあれば例外を投げる
 */
export function toWorkerInput(spec: WorkerSpec): { config: InlineConfig }
```

- `useWorker` は Vitest の `beforeAll`／`afterAll`／`afterEach` を登録し、起動後の `StartedWorker` を返す関数（getter）を返す。`beforeAll` が終わるまで値が無いため、テスト本体からは getter 経由で参照する。
- すべての Worker をインライン設定で渡し、`createTestHarness` の `root` を `tests/integration/support` にする。Wrangler はインライン設定の基準を `{root}/wrangler.jsonc` とみなし、`.dev.vars`／`.env` をその基準ディレクトリから読む（Wrangler 4.158.0 の `getVarsForDev` と `normalizeInlineWorkerConfig` で確認）。そのため、開発者がリポジトリのルートに置く `.dev.vars`／`.env` はテストに読み込まれない。キーを列挙して上書きする方式（前版の案）はやめる。
  - 念のため、`tests/integration/support` に `.dev.vars*`・`.env*` があれば globalSetup で失敗させる。`vitest.config.ts` の `test.env` で `CLOUDFLARE_LOAD_DEV_VARS_FROM_DOT_ENV=false` も設定し、`.env` の読み込みを止める。
- `ADMIN_PASSWORD` は現行どおり `vars` で渡す。`auth` の `AUTH_SECRET`・Turnstile のテスト値・`salt`・`ENVIRONMENT` 等は、廃止する `wrangler.auth.jsonc` の値（固定の公開テスト値）をそのまま `vars` で渡す。
- バインディングの許可リスト：インライン設定のうち、テストが使う `vars`・`kv_namespaces`・`r2_buckets`・`durable_objects`・`assets`（と `migrations`）以外のバインディングの種類（`ai`・`vectorize`・`browser`・`services`・`dispatch_namespaces` 等。常にリモートに接続するものを含む）があるか、`remote: true` があれば起動前に例外にする。リモートに接続するとハーネスが開発者の Wrangler のログインを使うおそれがあるため、許可する種類を列挙する方式にする。
- `toWorkerInput` は `experimental_readRawConfig({ config })` の戻り値の `rawConfig` を使い、`env`（環境ごとの設定）を除いてインライン設定にする（`InlineConfig` は `Omit<RawConfig, 'env'>`）。`main`・`assets.directory` は `root` 基準で解決されるため、絶対パスにする。
- `vars` の `salt`・`IMGUR_CLIENT_ID` は、全 Worker で固定のテスト値に置き換える（`auth` は現行どおり `local-auth-integration-salt`）。本番の値をテストで使わないため。`admin`・`post-rate` 等で `salt` に依存する期待値があれば、実装を止めて確認する（期待値の変更になるため）。

```js
// tests/integration/support/deny-outbound.js（vitest.config.ts の setupFiles）
//
// ハーネスは Worker の外向き fetch を Node の globalThis.fetch に渡す（outboundService。
// Wrangler 4.158.0 の実装で確認）。ここで包むと、全 Worker の外向き通信が一か所を通る
const loopback = new Set(['127.0.0.1', 'localhost', '[::1]']);
export const deniedRequests = [];   // 拒否した URL（検証用）
const original = globalThis.fetch;
globalThis.fetch = (input, init) => {
  const url = new URL(input instanceof Request ? input.url : String(input));
  if (!loopback.has(url.hostname)) {
    deniedRequests.push(url.href);
    return Promise.reject(new Error(`外部への通信は禁止されています: ${url.origin}`));
  }
  return original(input, init);
};
```

- `deniedRequests` は、テストファイルが同じモジュールを import して読む。setupFiles とテストが同じモジュールのインスタンスを共有することは、実装の最初の区切りで確かめる。
- テストから Worker への通信（`127.0.0.1`）はループバックなので通る。`auth-worker.mjs` の Worker 内の差し替え（Turnstile・想定外 fetch の拒否）は現行どおり残す（その手前で止まる）。
- 遮断の検証：`outbound-probe-worker.mjs`（バインディングなし。`https://example.com/` を fetch して、失敗したかとエラー文を JSON で返す）を `outbound.test.js` で起動し、失敗したこと、`deniedRequests` にその URL があることを確かめる。

```ts
// vitest.config.ts
import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: {
    include: ['tests/integration/**/*.test.js'],
    globalSetup: ['tests/integration/support/global-setup.js'],
    setupFiles: ['tests/integration/support/deny-outbound.js'],
    env: { CLOUDFLARE_LOAD_DEV_VARS_FROM_DOT_ENV: 'false' },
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
  "test": "npm run test:node && npm run test:integration",
  "test:node": "node --test tests/*.test.js",
  "test:integration": "npm run v6:build && npm run test:integration:run",
  "test:integration:run": "vitest run"
}
```

- `test:integration`：生成とビルドをしてから統合テストを実行する（#25「必要な生成・ビルドを行ってから Vitest を実行」）。ビルドが失敗すれば `&&` で止まり、失敗で終わる。
- `test:integration:run`：ビルドせずに実行する。CI のようにビルド済みのときに使う。`dist/` が無ければ globalSetup が失敗させる。古い `dist/` が残っていればそれを対象に実行する（5 章「古いビルド成果物」）。
- `npm test`：Node のテストの後に、ビルド込みの `test:integration` を実行する。手元の `npm test` が古い `dist/` で成功することはない（前版は `test:integration:run` を呼んでいたため、古い成果物でも成功し得た）。その分、`npm test` はビルドの時間だけ長くなる（7.3 Q2）。`test:node` が失敗すると統合テストは実行しない（`&&`）が、非 0 で終わるので成功扱いにはならない。
- ビルドの責任：手元は `test:integration`（または `npm test`）がビルドする。CI は既存の `v6:build` の段がビルドし、統合テストの段は `test:integration:run` で同じ成果物を使う（二重にビルドしない）。

CI（`.github/workflows/ci.yml`）：既存の `npm run test --ignore-scripts` を次の 2 段に分ける。統合テストの段は、ビルドが成功していれば前の段（型検査・pretest・Node のテスト）の失敗にかかわらず実行し、両方の結果を出す。

```yaml
      - name: npm run v6:build
        id: build                       # 既存の段に id を付ける
        run: npm run v6:build
      # （v6:typecheck・pretest は現行どおり）
      - name: npm run test:node
        run: npm run test:node
      - name: npm run test:integration:run（workerd 統合テスト）
        if: ${{ !cancelled() && steps.build.outcome == 'success' }}
        run: npm run test:integration:run
```

- 統合テストは `pretest`（Scala.js のテスト用リンクと generatedAppCheck）の成果物を使わないので、`pretest` の失敗時にも実行してよい。ジョブ全体は、どれかの段が失敗すれば失敗になる。

3.4 関数の組み合わせ

テストファイルの形（`post-rate` の例。中身のアサーションは現行のまま）：

```js
import { describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { useWorker } from './support/harness.js';

describe('Wrangler: BBS_FR_LEVEL の無い板は規制モードで、Samba24 が返信を拒否する', () => {
  const worker = useWorker({ kind: 'production', vars: { ADMIN_PASSWORD: 'local-integration-password' } });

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
  let starting;
  let started;
  beforeAll(async () => {
    try {
      // 設定の組み立て（remote の拒否を含む）と createTestHarness の同期例外もここで受ける
      server = createTestHarness({ root: supportDirectory, workers: [toWorkerInput(spec)] });
      starting = server.listen();
      const { url } = await starting;
      started = { origin: url.origin, server };
    } catch (error) {
      // beforeAll の失敗では afterEach が動かないので、ここで診断を出す。診断の失敗で元のエラーを隠さない
      try { server?.debug(); } catch { /* 元のエラーを優先する */ }
      throw error;
    }
  });
  beforeEach(context => {
    context.onTestFailed(() => started?.server.debug());
  });
  // 起動の失敗・timeout の場合も含めて資源を解放する。close() は起動途中なら決着を待ち、
  // 起動が失敗したセッションはハーネスが自分で片付ける。起動が決着しないまま止まった場合に
  // afterAll ごと止まらないよう、待ち時間に上限を付ける
  afterAll(async () => {
    await withDeadline(server?.close(), closeDeadlineMs, 'Worker の終了が時間内に終わりませんでした');
  });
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

- globalSetup は、`tests/integration/support` に `.dev.vars*`・`.env*` があるときも失敗させる（3.3）。
- `storage-atomicity` は `dist/` を使わないが、globalSetup は全体に掛かる。統合テストは常にビルド後に実行する前提とし、分岐は作らない（7.2 D6）。

3.5 業務ルール（各テストの置き換え方）

| ファイル | 現状 | Vitest での形 | 状態の扱い |
| --- | --- | --- | --- |
| `admin` | 1 関数の一連のシナリオ（管理画面で板設定 → 投稿 → 移動等） | `describe` 1 つ、`test` 1 つ | 一連のシナリオ（前の手順の結果を使う） |
| `auth` | `t.test` 10 件 | `describe` 1 つ。前のテストが作ったデータを使うものは 1 つの `test` にまとめ、残りは独立した `test` | 2 件目（アカウント `aaaaaaaaaaaaaaaa` の作成）と 3 件目（同じアカウントの専ブラキー）を 1 つのシナリオ `test` にする。6〜10 件目も 1 つのシナリオ `test` にする（`auth-worker.mjs` の外部呼び出しの記録 `/__test/external-calls` は Worker の起動中ずっと積み上がり、7 件目は 6 件目の Turnstile 呼び出しを含めた件数を確かめているため。8〜10 件目もその後に動く前提）。1・4・5 件目は自分でデータを作っており独立と見込む。実装時に 1 件ずつ単独実行して確かめ、依存が見つかればシナリオにまとめる（7.1） |
| `monazilla-routing` | `t.test` 7 件 | 読み取りだけの 6 件の `describe` と、`bbs.cgi` の POST 1 件の `describe` に分け、それぞれ Worker を起動する | 6 件は「データが無いとき」を前提にし、どれも書き込まないので、単独でも順不同でも成り立つ。データを作る POST は別の Worker にして、前提を壊さない |
| `post-rate` | 1 関数 | `describe` 1 つ、`test` 1 つ | 一連のシナリオ |
| `rpc` | 1 関数 | `describe` 1 つ、`test` 1 つ | 一連のシナリオ |
| `storage-atomicity` | 1 関数（同じ DO を 2 回実行） | `describe` 1 つ、`test` 1 つ | 一連のシナリオ（2 回目は「既存の表・キャッシュがあっても同じ」の検証） |

- 置き換えの対応：
  - `test(name, {timeout, skip}, async t => …)` → `describe(name, …)` ＋ `useWorker`。`timeout` は `vitest.config.ts` の `testTimeout`、`skip` は削除（globalSetup で失敗）。
  - `t.after(() => worker.stop())` → `useWorker` の `afterAll`。
  - `await t.test(name, fn)` → `test(name, fn)`。Vitest は同じファイル内のテストを宣言順に 1 つずつ実行する（`test.concurrent`・`sequence.shuffle` は使わない）。ただし `-t` での絞り込みで前のテストが飛ばされても成り立つように、前のテストが作ったデータを使う手順は 1 つの `test` にまとめる（上の表）。シナリオ内の手順は、現行の `t.test` の名前をコメントにして区切る。
  - 意図的な競合試験（`Promise.all`）と既存のアサーションはそのまま残す。
  - 接続先とリクエスト上のホスト名を分けて扱う（7.3 Q4）。
    - `auth` 以外：`unstable_dev(...)` の `worker.address`・`worker.port` → `worker().origin`（接続先もリクエスト上のホストも `127.0.0.1:{port}`）。ハーネスは `127.0.0.1` のランダムなポートで待ち受ける（Wrangler 4.158.0 の実装で確認）。Node の `fetch` でそこへ接続する。
    - `auth`：現行は `http://localhost:{port}` に接続し、`Origin` ヘッダーにも同じ値を入れている。ハーネスでは、接続は `worker().server.fetch()` に任せ（ハーネスの内部経路で Worker に届き、名前解決をしない）、URL には絶対 URL `http://localhost:{port}{path}` を渡す。これで Worker が見る URL・Host は現行と同じ `localhost:{port}` になり、`localhost` が `::1` に解決される環境でも接続先が変わらない。テストの `Origin` ヘッダーの値も `http://localhost:{port}` のまま。Cookie は現行どおりテストが `set-cookie` を読んで `cookie` ヘッダーに手で入れており、Cookie の保存（ブラウザーの Cookie 管理）には依存しない。
    - `server.fetch()` が `redirect: 'manual'` と `set-cookie` の取得で Node の `fetch` と同じに振る舞うかは、実装の最初の段階で確かめる（7.4）。違う場合は実装を止め、7.3 に追記する。
  - 現行の `auth` は `origin` を閉じ込めたヘルパー（`rpc`・`post`・`session` 等）を外側の関数で作っている。Vitest では `describe` の本体が Worker の起動前（収集時）に動くため、ヘルパーは呼ばれた時点で `worker()` を読む形にする。`now`（テスト開始時刻の秒）は現行どおり全テストで共有する 1 つの値とし、`beforeAll` で起動後に決める。
- 1 つの `test` にまとめたシナリオは、途中で失敗するとそこで止まる。シナリオの分割・独立化（データ投入の共通化を含む）は本 Issue では行わない（#97・#102 で扱う。7.2 D4）。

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

［開発者の `.dev.vars`／`.env` が混ざる］

- 発生箇所：ハーネスの設定読み込み（Wrangler は設定の基準ディレクトリの `.dev.vars` を全部読み込み、無ければ `.env` を読む）
- 発生条件：開発者が `npm run dev` 用にルートへ `.dev.vars`（git 管理外。認証や Turnstile の設定を含みうる）を置いている
- エラー型・例外：基準ディレクトリ（`tests/integration/support`）に置かれていれば globalSetup が `Error` で失敗させる
- 処理継続・中断：ルートのファイルは読まれないので続行。基準ディレクトリにあれば全テストを実行せずに中断
- 利用者への通知：中断時はファイル名と「テスト用ディレクトリに置かない」旨のエラーメッセージ
- データ・システム状態への影響：なし
- 復旧方法（予防）：全 Worker をインライン設定にし、基準ディレクトリを `tests/integration/support` にする。`CLOUDFLARE_LOAD_DEV_VARS_FROM_DOT_ENV=false` で `.env` も読まない（3.3）。実装時に、ルートに認証設定を入れた `.dev.vars`・`.env` を置いた状態でもテストが通ることを確認する（7.1）

［本番リソースへの接続・外部への実リクエスト］

- 発生箇所：全 Worker（テスト専用 Worker と本番の `dist/index.js`）
- 発生条件：Worker からループバック以外への fetch。`remote: true` のバインディング
- エラー型・例外：外向き fetch は `deny-outbound.js` が `Error('外部への通信は禁止されています: …')` で拒否し、Worker 側には fetch の失敗として届く。`remote` は `toWorkerInput` が起動前に `Error` を投げる。`auth-worker.mjs` の Worker 内の差し替えは現行どおり先に効く
- 処理継続・中断：外向き fetch を使った処理はその Worker の通常の失敗処理に進み、テストの期待と合わなければテストが失敗する。`remote` はそのファイルのテストを実行しない
- 利用者への通知：エラーメッセージ。`deniedRequests` に拒否した URL が残る
- データ・システム状態への影響：なし（外へ出ないことを保証するための失敗）
- 復旧方法：必要な外部サービスはテスト専用 Worker で差し替える（現行の Turnstile・メールと同じ）

［起動が決着しないまま止まった］

- 発生箇所：`useWorker`（`server.listen()`・`server.close()`）
- 発生条件：workerd やプロキシの起動が成功も失敗もしないまま止まる
- エラー型・例外：`beforeAll` は `hookTimeout` で失敗する。`afterAll` の `close()` も起動の決着を待つため、上限（`closeDeadlineMs`。`hookTimeout` より短くする）で打ち切って `Error` にする
- 処理継続・中断：そのファイルは失敗。他のファイルは続行
- 利用者への通知：timeout のメッセージと `debug()` の出力
- データ・システム状態への影響：止まった workerd は、そのテストファイルのプロセス（Vitest のワーカー）が終わるまで残る。これは本設計の限界として受け入れる
- 復旧方法：`debug()` の出力から原因を調べる

［Worker の終了に失敗した］

- 発生箇所：`useWorker` の `afterAll`（`server.close()`）
- 発生条件：workerd・プロキシの停止の失敗
- エラー型・例外：`close()` が投げる例外をそのまま伝える
- 処理継続・中断：そのファイルは失敗になる。テスト本体の失敗が先にあれば、Vitest はそれも併せて報告する（終了の失敗で隠れない）
- 利用者への通知：例外のメッセージ
- データ・システム状態への影響：workerd のプロセスやポートが残るおそれ。Vitest の終了時にプロセスごと終わる
- 復旧方法：原因を調べる。実装時に、起動の失敗・timeout・正常終了のそれぞれで workerd のプロセスが残らないことを確かめる（7.1）

# 6. 非機能要件

性能・スケーラビリティ

- 現行の `node --test` はファイルを並列に実行している。Vitest でもファイル単位の並列（`fileParallelism: true`、ワーカー数は既定）とし、所要時間を大きく変えない。Windows CI で不安定になった場合は `maxWorkers` を絞る（7.3 Q5）。
- ファイル内のテストは順に実行する（共有状態のため）。

可用性・信頼性

- 繰り返し実行で安定すること（#25 完了条件）。ハーネスのストレージはメモリ上で毎回新しく作るため、前回の実行の状態は残らない。実装時に 3 回連続の実行で同じ結果になることを確認する（7.1）。
- Vitest の `retry` は使わない（不安定さを隠さない）。

セキュリティ

- テスト用の秘密値は固定の公開テスト値（現行の `local-integration-password` 等）だけを使う。本番の salt・`ADMIN_PASSWORD`・`AUTH_SECRET` 等をテスト・設定・ログに書かない。
- 外向き通信の既定拒否・`.dev.vars` の切り離し・バインディングの許可リスト（リモート接続の拒否）を全 Worker に共通で掛ける。`salt` 等の本番の設定値はテスト値に置き換える（1.1、3.3、5 章）。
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
  - 移行した 6 本と `outbound.test.js` の統合テストが Vitest 上で、Ubuntu と Windows の CI で成功する。
  - 移行前と移行後で、各ファイルのテスト件数（`t.test` → `test`）とアサーションが一致する（差分レビューで確認）。
- 異常系
  - `dist/` を消して `npm run test:integration:run` を実行すると、テストを実行せずに非 0 で終了する。
  - `outbound.test.js`：Worker からの `https://example.com/` への fetch が失敗し、`deniedRequests` に記録される。
  - `remote: true` のバインディングや、許可していない種類（例：`ai`）のバインディングを含む設定を `toWorkerInput` に渡すと、起動前に例外になる（ハーネスの単体の確認。`outbound.test.js` に同居させる）。
  - 起動に失敗する設定（存在しない main）で、`beforeAll` が元のエラーで失敗し、`debug()` の出力が出て、workerd のプロセスが残らない（手元で確認し、戻す。Linux は `pgrep workerd`、Windows は `tasklist` で確認）。
  - `hookTimeout` を一時的に短くして起動を timeout させても、workerd のプロセスが残らない（同上）。
  - CI の統合テストの段の `if:` が、Node のテストや型検査が失敗しても（ビルドが成功していれば）実行する条件になっている（式をレビューで確認する。確認のためにわざと失敗させるコミットは作らない）。
  - `npm run test:integration` でビルドが失敗すると、Vitest を実行せずに非 0 で終了する（意図的にビルドを壊して手元で確認し、確認後に戻す）。
  - テストを 1 件意図的に失敗させると、Vitest が非 0 で終了し、`server.debug()` の出力が出る（手元で確認し、戻す）。
- 境界値
  - 認証設定（`AUTH_SECRET`・Turnstile の値。手元のダミー値）を入れた `.dev.vars`・`.env` をルートに置いた状態でも結果が変わらない。
  - `tests/integration/support` に `.dev.vars` を置くと globalSetup が失敗する。
- 業務ルール・不変条件
  - 既存の負のケース（Origin 拒否、設定欠落、外部検証失敗、Samba24 拒否、不正パラメータの 404 等）が残っている。
- データ整合性・並行実行
  - `auth` の並行 `create`・並行予約・並行計数が、Vitest 上でも 1 件だけ成功する等の期待どおりになる。
  - `storage-atomicity` の結果が現行と同じ。
  - 3 回連続で `npm run test:integration:run` を実行し、すべて成功する。
  - 各 `test` を `npx vitest run <file> -t <名前>` で 1 件ずつ単独実行しても成功する（順序依存が残っていない）。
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
- D3：本番の `dist/index.js` を使う Worker の設定は `wrangler.jsonc` から作るインライン設定にし、`wrangler.auth.jsonc`・`wrangler.rpc.jsonc` を廃止する。テスト専用 Worker の中身（import のパス以外）は変えない
  - 採用案：`experimental_readRawConfig` で `wrangler.jsonc` を読み、`main`・`assets.directory`・`vars` だけを差し替える。
  - 代替案 1：テスト用の設定ファイルを残し、DO のクラス・binding・migration・`compatibility_date` が `wrangler.jsonc` と一致することを別のテストで確かめる。
  - 代替案 2：ハーネスの `getWorker().getEnv()`・`getDurableObjectStorage()` で DO を Node 側から直接呼び、テスト専用 Worker をなくす。
  - 理由：#25「本番と整合する DO クラス・migration・binding・compatibility_date を使用する」を構造で保証でき、`.dev.vars` を読む基準ディレクトリもテスト専用にできる（3.3）。`auth`・`rpc` は現行より binding が増える（本番と同じになる）が、テストが使う binding は変わらない。代替案 2 は RPC の直列化経路が現行と異なり、検証の意味が変わるおそれがある。`experimental_` の API に頼る点は 7.3 Q8。
- D4：アサーションは `node:assert/strict` のまま、`expect` に書き換えない。一連のシナリオの分割もしない
  - 理由：#25「既存アサーションと負のケースを維持」。構文だけを置き換え、意味の変更を差分に混ぜない。テストの分割・独立化は #97・#102 で扱う。Vitest は `node:assert` の例外もテスト失敗として扱う。
- D5：テストファイルとハーネスは JavaScript のまま（`vitest.config.ts` だけ TypeScript）
  - 理由：既存の `tests/` はすべて `.js`/`.mjs`。TypeScript 化は本 Issue の範囲外。設定ファイルは Vitest の型（`defineConfig`）で検査できるよう TS にし、`v6:typecheck` の対象にする。
- D6：dist の有無の確認は globalSetup で一括して行い、`storage-atomicity` も含めて失敗させる
  - 理由：「統合テスト未実行が成功として扱われない」を単純に保証する。統合テストはビルド後に実行するものとし、ファイルごとの条件分岐を作らない。
- D7：`npm test` から統合テストを外さず、`test:node` とビルド込みの `test:integration` の合成にする。CI はビルド済みの成果物で `test:integration:run` を実行し、ビルドが成功していれば Node のテストの結果にかかわらず実行する
  - 理由：#25「既存 `npm test` の実行範囲を整理し、テストが意図せず除外されないようにする」「生成・ビルドの失敗や統合テスト未実行が成功として扱われない」。手元の `npm test` が古い `dist/` で成功しないようにし、CI では二重ビルドを避けつつ両方の結果を出す。
- D8：`vitest` は `5.1.2` を固定で追加する
  - 理由：最新の安定版で、公開から 1 週間以上経ち、Vite 8 と Node 22.12 以上に対応する。`package.json` は主要なビルド依存を固定版で書いているため合わせる。実装時点で新しい patch 版があれば、その時点の最新の patch に合わせてよい（PR に記録する）。

7.3 未決事項・確認事項

- Q1：`monazilla-routing.integration.test.js` も移行対象に含めてよいか→A
  - 質問：#25 は 5 本（auth / admin / post-rate / rpc / storage-atomicity）を挙げているが、その後に `monazilla-routing` が追加された。
  - 選択肢：A. 含める／B. 含めず `node:test` のまま残す。
  - 推奨案：A。同じ `unstable_dev` を使う統合テストで、残すと 2 つの方式が並存し、dist 欠落時の skip も残るため。
- Q2：npm スクリプトの名前
  - 質問：#25 は `npm run test:integration` を「名称案」としている。→Aで
  - 選択肢：A. `test:integration`（ビルド込み）＋`test:integration:run`（ビルドなし）＋`test:node`／B. `test:integration` をビルドなしにし、ビルド込みは `test:integration:build`。
  - 推奨案：A。#25 の「`test:integration` で必要な生成・ビルドを行ってから実行」に合わせる。
  - 付随：`npm test` はビルド込みの `test:integration` を呼ぶため、手元ではビルドの時間だけ長くなる（3.3、D7）。ビルドを省きたいときは `test:node` と `test:integration:run` を個別に使う。
- Q3：Node/jsdom のテスト（SSR・hydration・generated-app・bundle）も Vitest に移すか→ここではスコープ外とする
  - 質問：#25 は「統合テストの移行と分離して判断」としている。
  - 選択肢：A. 本 Issue では移さず、必要なら別 Issue／B. 同時に移す。
  - 推奨案：A。差分を小さくし、統合テストの移行の検証に集中するため。移す場合は Vitest の projects で統合テストと分ける。
- Q4：`auth` テストの接続先とホスト名
  - 質問：現行は `http://localhost:{port}` に接続している（他は `worker.address`）。ハーネスは `127.0.0.1` だけで待ち受けるため、`localhost` が `::1` に解決される環境（Windows 等）では Node の `fetch` で届かないおそれがある。→Aで
  - 選択肢：A. `server.fetch()` に絶対 URL `http://localhost:{port}{path}` を渡す（接続はハーネスの内部経路、Worker が見るホストは `localhost`）／B. Node の `fetch` で `127.0.0.1` に接続し、`Origin` 等の期待値を `127.0.0.1` に見直す。
  - 推奨案：A。Worker が見る URL・Host・`Origin` の値が現行と同じで、名前解決にも依存しない（3.5）。`redirect: 'manual'` と `set-cookie` の扱いが Node の `fetch` と同じかを最初に確かめ、Ubuntu・Windows の CI で `auth` が通ることを確認する。同じでなければ実装を止めて確認する（B は期待値の変更になるため）。
- Q5：ファイル単位の並列実行→一旦並列でよい
  - 質問：workerd を最大でファイル数（6）同時に起動する。Windows CI で資源が足りず不安定になる可能性がある。
  - 選択肢：A. 既定の並列（現行の `node --test` と同等）／B. `fileParallelism: false` で直列（所要時間は増える）。
  - 推奨案：A で始め、CI で不安定なら B または `maxWorkers` の制限に切り替えて PR に記録する。
- Q6：`vitest` の依存追加の承認→許可。
  - 質問：3ch の規約上、依存の追加は設計書の承認が必要。
  - 推奨案：`vitest@5.1.2`（devDependency。D8）の追加を本設計の承認に含める。`@cloudflare/vitest-plugin` は追加しない（D2）。
- Q7：開発者の `.dev.vars` からの切り離しと外向き通信の遮断→Aで良いかなと
  - 質問：前版はキーを列挙して空文字で上書きしていたが、未列挙のキーや新しい fetch 経路を防げない（Codex レビュー 1）。
  - 選択肢：A. 全 Worker をインライン設定にして基準ディレクトリを `tests/integration/support` にし、`.env` の読み込みも止める。外向き通信は Node 側の `globalThis.fetch` で既定拒否する（3.3）／B. ルートに `.dev.vars`・`.env` があれば globalSetup で失敗させる（開発者が `npm run dev` 用のファイルを退避する手間がある）／C. キーを列挙して上書きする（前版）。
  - 推奨案：A。列挙に頼らずに切り離せ、開発者の手間も増えない。外向き通信の遮断は一か所で全 Worker に掛かる。
- Q8：`experimental_readRawConfig`（Wrangler の実験的 API）に頼ってよいか→許可。
  - 質問：`wrangler.jsonc` をインライン設定の元にするため、Wrangler が `experimental_` として公開している関数を使う。将来の Wrangler の更新で名前や挙動が変わるおそれがある。
  - 選択肢：A. 使う（変わった場合は Wrangler の更新時にテストが起動しないので気付ける）／B. JSONC を自前で読み込む（コメント付き JSON の解析を書くことになる）／C. テスト用の設定ファイルを残し、`wrangler.jsonc` との一致を別のテストで確かめる（D3 代替案 1）。
  - 推奨案：A。Wrangler 自身の解釈で読めるため、自前の解析や設定の二重管理を避けられる。

7.4 特記事項

- `createTestHarness()` の実在と API（`listen`・`fetch`・`getWorker`・`reset`・`close`・`debug`、`WorkerInput` の `configPath`・`config`・`vars`・`secrets`）は `wrangler@4.158.0` の型定義と実装で確認した。実装で確認したこと：待ち受けは `127.0.0.1` のランダムなポート、外向き fetch は Node の `globalThis.fetch` に渡る、インライン設定の `.dev.vars` は `root` から読む、起動途中の失敗ではセッションを自分で片付ける。
- 実装の区切り（予定）。最初の区切りで、起動条件にかかわる次の点をまとめて確かめる。どれかが成り立たなければ実装を止め、7.3 に追記する。
  1. 基盤と起動条件の確認：`vitest` 追加、`vitest.config.ts`、`global-setup.js`、`deny-outbound.js`、`harness.js`、`outbound.test.js`。続けて次を移して確かめる。
     - `auth`（移設した `auth-worker.mjs` が `../../../dist/index.js` を import して起動する、`server.fetch()` の `redirect: 'manual'`・`set-cookie`・`localhost` のホスト）
     - `admin`（`wrangler.jsonc` の Static Assets が HTTP で返る。`/` と `/static/client.js`）
     - `rpc`（本番と同じ DO クラス・migration・binding・`compatibility_date` での RPC と保存）
     - `storage-atomicity`（独立した設定）
  2. `post-rate`・`monazilla-routing` の移行
  3. npm スクリプト・CI・AGENTS.md §6・`docs/development.md` の更新、旧ファイル（`tests/*.integration.test.js`・`tests/support/`）の削除

- 実装進捗（2026-12-09、夜間タスク）
  - [x] 区切り 1：`vitest@5.1.2` 追加、`vitest.config.ts`、`global-setup.js`、`deny-outbound.js`、`harness.js`、`outbound.test.js`（＋`outbound-probe-worker.mjs`・`wrangler.outbound-probe.jsonc`）、`auth`・`admin`・`rpc`・`storage-atomicity` の移行
  - [x] 区切り 2：`post-rate`・`monazilla-routing` の移行
  - [x] 区切り 3：npm スクリプト、CI、AGENTS.md §6、`docs/development.md`、`docs/durable-object-stubs.md` の更新、旧ファイルの削除
  - [ ] Ubuntu・Windows の CI での成功の確認（push 後）
- 実装で確かめたこと（Linux、Node 22.23、Wrangler 4.170.0）
  - `server.fetch()` に `http://localhost:{port}` の絶対 URL を渡す方式で、`redirect: 'manual'`・`set-cookie`・`Origin` を含む `auth` が現行の期待値のまま通る（7.3 Q4 の A）。
  - ルートに認証設定（ダミー値）入りの `.dev.vars`・`.env` を置いても全件成功する（読み込まれていれば `admin` の Basic 認証と `auth` の署名が失敗する）。`tests/integration/support/.dev.vars`、`dist/` の欠落ではテストを実行せずに非 0 で終わる。
  - 19 件の `test` を `-t` で 1 件ずつ単独実行しても成功する。3 回連続の実行で全件成功（各約 10 秒。移行前の `node --test` は約 9.7 秒）。
  - 存在しない `main` での起動失敗、`--hookTimeout=200` での起動の timeout、意図的に失敗させたテストで、元のエラーと `debug()` の出力が出て、workerd のプロセスが残らない（`pgrep workerd`）。確認用のテストは削除した。
  - テスト件数は 23 → 19。`node:test` はトップレベル 6 件＋入れ子 17 件を数えていた。`auth` は 10 件を 5 件（独立 3 件＋シナリオ 2 件）に、`monazilla-routing` は 7 件のまま、他は各 1 件。これに `outbound.test.js` の 3 件が加わる。アサーションは変えていない。
- 設計からの差分（軽微）
  - ベースブランチの更新：作業前に `develop` をマージした。`develop` は Wrangler 4.170.0・Vite 8.3.8 に上がっており、本設計の確認（4.158.0）に使った API・挙動を 4.170.0 で確かめ直した。CI のビルドは `v6:build:client`・`v6:build:server` に分かれたため、統合テストの段の条件は両方の段の `outcome == 'success'` にした（3.3 の `steps.build` の代わり）。CI の pretest 相当も `test:prepare` に変わっている。
  - 外向き通信の拒否の届き方：Worker 側には fetch の例外ではなく、500 の応答（本文に拒否のメッセージ）として届く（Miniflare が外向き fetch の例外を応答に変える）。外へ出ないこと・`deniedRequests` に残ることは設計どおりで、`outbound.test.js` はこの届き方を確かめる（5 章「本番リソースへの接続」）。
  - バインディングの許可リストは、設定の最上位の項目の許可リストとして実装した（`name`・`main`・`compatibility_date`・`compatibility_flags`・`vars`・`kv_namespaces`・`r2_buckets`・`durable_objects`・`assets`・`migrations`・`limits`・`observability`）。`routes` 等のバインディング以外の未知の項目も拒否するので、設計より狭い。`toWorkerInput` から `assertLocalOnly` を分け、`outbound.test.js` で直接確かめる。
  - `auth` のシナリオ `test` は、元の `t.test` ごとに `{ }` のブロックで囲んだ（同名の `const` が衝突するため）。中身は変えていない。
  - `rpc-worker.mjs` は `Thread`・`Board` に加えて `Account`・`AccountIndex`・`AuthRate` も再 export した（1.2 に記載済みだが、D3・3.1 の「import のパス以外は変えない」の例外）。`wrangler.jsonc` から作る設定にこれらの binding があり、再 export が無いと起動しないため。
  - `auth` のヘルパーは、呼ぶたびに `worker()` を読むのではなく、`beforeAll`（Worker の起動後）で決めた `origin`・`now` の変数を読む（3.5）。起動後に一度だけ決まる値なので挙動は同じ。
  - 外向き通信はループバックならポートを問わず通す（設計どおり）。そのため、手元で動いている `npm run dev`（`127.0.0.1:8787`）には Worker から届きうる。`docs/development.md` に限界として書いた。
  - `remote` に加えて `experimental_remote` の指定も拒否する。standalone の設定に `main` が無ければ分かりやすい例外にする。
  - `hookTimeout` は `afterAll` にも掛かる。`close()` の上限（60 秒）は `hookTimeout`（180 秒）より短くした。
  - リダイレクトの追従（2026-12-10 の Codex の指摘 1 への対応）：`deny-outbound.js` は、`redirect` が `follow`（既定）の fetch を Node に `redirect: 'manual'` で渡し、リダイレクトを自分で追う。宛先ごとにループバックかを確かめ、ループバック以外なら記録して拒否する。追い方は fetch 仕様に合わせた（上限 20 回、303 と 301・302 の POST は GET にして本文と本文のヘッダーを落とす）。ただし次の 2 点は仕様と違う：別オリジンへは Node（undici）と同じく `Authorization`・`Proxy-Authorization`・`Cookie`・`Host` を落とす。307・308 で送り直すため本文を先に読み切るので、仕様ではエラーになるストリームの本文も送り直す。`URLSearchParams` 等の本文から決まる `Content-Type` を保つため、入力は `new Request(input, init)` で正規化してから追う。`manual`・`error` は Node がリダイレクトを追わないので、従来どおりそのまま渡す。手で追った応答の `redirected`・`url` は最後の応答のもので、Node が追った場合と違う（統合テストはこれらを読まない）。`outbound-probe-worker.mjs` はクエリ `target` で fetch 先を変えられるようにし、`outbound.test.js` に Worker 経由と Node の fetch 直接の回帰テスト（ループバック以外へのリダイレクトの拒否、ループバック内の追従、`manual` の素通し）を足した。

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
- 2026-12-04 Codex CLI レビューへの対応（設計を修正）：
  1. 外向き通信と `.dev.vars` → キー列挙の上書きをやめ、全 Worker をインライン設定（基準ディレクトリ `tests/integration/support`）にし、`.env` の読み込みも止めた。Node 側の `globalThis.fetch` でループバック以外を既定拒否し、`remote` 指定は起動前に拒否する。遮断を確かめる `outbound.test.js` を追加（1.1・3.1〜3.4・5 章・6 章・7.1・7.3 Q7）。Wrangler の実装で、外向き fetch が Node の `globalThis.fetch` を通ること、インライン設定の `.dev.vars` が `root` から読まれることを確認した。
  2. ビルドの責任と CI の実行条件 → `npm test` はビルド込みの `test:integration` を呼ぶ。CI の統合テストの段は `if: !cancelled() && steps.build.outcome == 'success'` とし、Node のテストが失敗しても実行する（3.3・7.2 D7・7.3 Q2）。
  3. 移設による相対パスと先行検証の順序 → import のパスの修正を 1.2 に明記。`wrangler.auth.jsonc`・`wrangler.rpc.jsonc` は廃止して `wrangler.jsonc` から作る（D3）。7.4 の最初の区切りで、`auth-worker` の起動・Static Assets の応答・本番と同じ DO 設定での RPC をまとめて確かめる順にそろえた。設定の元に実験的 API を使う点を 7.3 Q8 に追加。
  4. 順序依存 → `auth` の 2・3 件目を 1 つのシナリオ `test` にまとめ、他は単独実行で独立を確かめる。`monazilla-routing` の POST は別の Worker の `describe` に分けた。単独実行の確認を 7.1 に追加（3.5）。
  5. 接続先とホスト名 → `auth` は `server.fetch()` に `http://localhost:{port}` の絶対 URL を渡し、接続（ハーネス内部）と Worker が見るホストを分けた。Cookie はテストが手でヘッダーに入れており、保存に依存しないことを確認した（3.5・7.3 Q4）。
  6. 起動・timeout・終了の失敗 → `createTestHarness` を `try` の中に入れ、診断の失敗で元のエラーを隠さないようにした。`afterAll` は起動途中の `listen()` の決着を待ってから `close()` する。終了の失敗を 5 章に追加し、プロセスが残らないことの確認を 7.1 に追加。
  7. `ADMIN_PASSWORD` の渡し方 → 3.4 の例を `vars` にそろえた。
- 2026-12-04 修正後の AI レビュー（サブエージェント）の指摘と対応：
  1. 必須：`rpc-worker.mjs` は `Thread`・`Board` しか再 export しておらず、`wrangler.jsonc` から作る設定では起動しない → `Account`・`AccountIndex`・`AuthRate` の再 export を足すことを 1.2 に明記。
  2. 推奨：`remote: true` の確認だけでは、常にリモートに接続する種類（`ai` 等）を防げない → 許可する種類を列挙する方式に変更（1.1・3.3・6 章・7.1）。
  3. 必須：`auth` の 7 件目は、6 件目の Turnstile 呼び出しを含めて外部呼び出しの記録の件数を数えている → 6〜10 件目を 1 つのシナリオ `test` にまとめた（3.5）。
  4. 推奨：起動が決着しないまま止まると `close()` も止まる → `close()` の待ち時間に上限を付け、残った workerd がワーカーの終了まで残ることを限界として 5 章に記載。`starting?.catch()` は `close()` が同じことをするので削除した。
  5. 推奨：外向き通信の許可は、どのポートでもループバックなら通す → ハーネスの内部通信を妨げないためにポートでは絞らないとし、1.1 の記述をコードに合わせた。
  6. 軽微：`experimental_readRawConfig` の戻り値は `{ rawConfig, … }` → `rawConfig` から `env` を除いて使うことを 3.3 に記載。
  7. 軽微：`afterEach` で結果を読むより `onTestFailed` が確実 → 3.4 を `onTestFailed` に変更。
  8. 軽微：`wrangler.jsonc` の `salt`・`IMGUR_CLIENT_ID` を全 Worker が引き継ぐ → テスト値に置き換えることを 3.3 に記載。期待値への影響があれば実装を止めて確認する。
- 2026-12-10 Codex CLI レビュー（実装 a14a416、`develop` との差分）と IntelliJ inspect の指摘（対応は未実施）：
  1. 中（`tests/integration/support/deny-outbound.js` 10〜15 行目、§1.1 のループバック限定の要件）：`globalThis.fetch` の包みは最初の URL のホスト名しか確認しない。ループバックのエンドポイントがループバック以外へリダイレクトし、リダイレクトの追従が有効な場合、Node が `original()` の内部でそのまま追従するため、再び検査を通らず外部へ通信できる。リダイレクト先を 1 件ずつ検査する（`redirect: 'manual'` で受けて `Location` を検査してから追従する、またはリダイレクトを拒否する）形にし、この経路を拒否する回帰テストを `outbound.test.js` に足す。
  2. 参考（Codex の補足）：依存パッケージ（`node_modules`）と `dist/` が無い環境のため、Codex は workerd の統合テスト自体は実行していない（CI と PR 本文の記録では 19/19 成功）。
  3. IntelliJ inspect（JavaScript の検査、`tests/` と設定ファイルが対象）：修正が必要な指摘は無し。`node_modules` が無い環境のため `Unresolved ...`・`Module is not installed`・`Cannot resolve directory dist` 等の大量の警告が出たが、環境起因で今回の変更とは無関係。`auth.test.js` の `Invalid number of arguments, expected 2`（`createHmac(...).update(...).digest()` 周辺）は型定義の誤検知と判断。`Unused default export`（`*-worker.mjs`・`global-setup.js`）は Wrangler／Vitest が設定から読み込む入口のため問題なし。
- 2026-12-10 Codex CLI レビュー（実装 a14a416）への対応：
  1. リダイレクトによる外向き通信の検査漏れ → `deny-outbound.js` でリダイレクトを手で追い、宛先ごとにループバックかを確かめるようにした。回帰テストを `outbound.test.js` に追加（7.4「設計からの差分」のリダイレクトの追従）。
  2. Codex が統合テストを実行していない点 → 対応不要（手元と CI で実行して確かめる）。
  3. IntelliJ inspect → 修正が必要な指摘が無いため対応なし。
- 2026-12-10 上記対応の AI レビュー（サブエージェント）の指摘と対応：
  1. 必須：本文を ArrayBuffer にすると `URLSearchParams` 等から決まる `Content-Type` が付かず、フォームの POST が壊れる（手元の統合テストで `admin`・`post-rate` が失敗して確認）→ 入力を `new Request(input, init)` で正規化し、そのヘッダーと本文を使う。`URLSearchParams` の 307 の回帰テストを追加。
  2. 推奨：拒否するリダイレクトの応答本文を読み捨てずに例外を投げている → 本文の破棄を宛先の確認より前にした。
  3. 推奨：別オリジンで落とすヘッダーが undici と違う → undici と同じ 4 つを落とし、仕様との違いを 7.4 に記載。
  4. 軽微：リダイレクト用サーバーの定義を `outbound.test.js` の先頭に移した。
