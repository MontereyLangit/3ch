詳細設計書：CI の Windows ジョブの削除と sbt test の追加

- 設計者：Claude（夜間タスク）
- 関連Issue：#23
- 関連する機能要件・外部設計：
  - #23 本文：「CDは人手対応専用 — AIによる自動タスク進行禁止（CD部分）」。CI（ビルド・静的解析・テスト等）は AI 自動タスクの対象、CD（デプロイパイプライン・デプロイ設定・Secrets・権限・リリース）は対象外
  - #23 コメント：「CI done. !79」（2026-11-27）、「CI: ScalafmtとWartRemover」（2026-12-14）、「CI: Windowsビルドは削除」（2026-12-20）
  - 利用者の設計レビュー（PR #133、2026-12-23 JST）：「1. add one sentence to AGENTS.md saying CI no longer checks Windows」「2. 3ch only」「3. add sbt test」「4. delete it and point to ci.yml」
  - #79（CI 導入、Ubuntu と Windows のマトリクス、マージ済み）、#68（Scalafmt・WartRemover 導入、クローズ済み）
  - `AGENTS.md` §6、`docs/development.md`、`.github/workflows/ci.yml`

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - 3ch の GitHub Actions CI（`.github/workflows/ci.yml`）から Windows ランナーでのジョブを削除し、Ubuntu ランナーだけで同じ段を実行する（#23 コメント 2026-12-20）。
  - CI の既存の段（hx4s のセットアップ、Scalafmt の検査、生成、ビルド、tsc、`test:prepare`、Node テスト、workerd 統合テスト、`npm run dev` 起動確認、作業ツリーが clean であることの確認）の内容と順序は変えない。
  - `sbt test`（全モジュールの munit テスト）の段を足す（Q3 の決定）。全モジュールの main・test がコンパイルされるので、WartRemover（`wartsForMain`・`wartsForTest`）も全モジュールに働く（「CI: ScalafmtとWartRemover」）。
  - CI の OS を「Ubuntu と Windows」と書いている文書（`AGENTS.md`）を実態に合わせ、「CI は Windows を確かめない」旨の 1 文を足す（Q1 の決定）。CI が `sbt test` を実行しない、という `AGENTS.md` の記述も直す。
  - `docs/development.md` の古い「CI への組み込み案（未適用）」節を削除し、`.github/workflows/ci.yml` を参照する 1 行にする（Q4 の決定）。
- 入出力
  - 入力：push（`develop`・`master`）、pull_request、workflow_dispatch（現行どおり）。
  - 出力：PR / コミットに付くチェックが `build & test (ubuntu-latest)` の 1 件になる（`build & test (windows-latest)` が無くなる）。このジョブに `sbt test` の段が加わる。
- 業務ルール
  - CD に関わるもの（デプロイ、`wrangler deploy`、Secrets、権限、環境設定、リリース・ロールバック）は追加・変更しない（#23 の人手対応専用の範囲）。ワークフローの `permissions: contents: read` も変えない。
- 制約事項
  - CI の検査範囲を Ubuntu 側で弱めない。足す段は `sbt test` だけ（7.3 Q3）。
  - ブランチ保護・ruleset は 2026-12-22（JST）時点で `develop` に設定されていない（API で確認：branch protection 404、rulesets 空）。必須チェック名の付け替えは不要。
- 対象範囲
  - 3ch リポジトリの `.github/workflows/ci.yml`、`AGENTS.md`、関連文書。
  - hx4s リポジトリの CI は対象外（Q2 の決定：3ch のみ）。

1.2 既存実装

- 関連するファイル
  - `.github/workflows/ci.yml`：ジョブ `build-test`。`strategy.matrix.os: [ubuntu-latest, windows-latest]`、`fail-fast: false`、`name: build & test (${{ matrix.os }})`、`runs-on: ${{ matrix.os }}`。
    先頭の段 `git config --global core.autocrlf false` は「Windows ランナーの既定 autocrlf=true だと golden / snapshot の改行が変わる」ための Windows 向けの段。
    `shell: bash` を明示している段が 2 つある（hx4s.lock の読み取り、作業ツリーの確認）。Windows で bash を使うためだが、Linux でも明示すると `bash --noprofile --norc -eo pipefail` で実行され、既定（`bash -e`）と違い pipefail が付く。
    hx4s.lock の段の `tr -d '\r'` も CRLF（Windows）を想定したもの。
  - `scripts/ci-dev-smoke.mjs`：`process.platform === 'win32'` のとき `shell: true` で起動し、`taskkill` で止める分岐がある。
  - `scripts/setup-hx4s.mjs`（81 行目）、`tests/generated-app.test.js`（19・23 行目、CRLF とパス区切りの正規化）、`tests/board-top-hydration.test.js`（71 行目）、`build.sbt`（126 行目）：Windows の手元開発でも動くための処理がある。
  - `docs/既知不具合台帳.md` KB-38・KB-41：autocrlf 起因の不具合の記録（autocrlf の段を入れた経緯）。KB-41 は修正済、KB-38 は対象のテストが削除済みで、本設計で変える必要はない。
  - `.gitattributes`：`tests/snapshots/** text eol=lf`。
  - `AGENTS.md` §6：「CI currently uses JDK 21, Node.js 22 and sbt on Ubuntu and Windows.」「... on Ubuntu/Windows.」
  - `docs/development.md`「CI への組み込み案（未適用）」節：CI 導入前の案で、現状と食い違っている（7.4）。
- 現状の実装・仕様
  - 直近の `develop` の実行（run 49129754405）は Ubuntu 約 6.5 分、Windows 約 10 分。PR の完了は Windows 側に律速される。
- 再利用する処理：既存の段をすべてそのまま使う。
- 変更・削除する処理
  - マトリクスと Windows 向けの `core.autocrlf` の段を削除する。
- 既存機能への影響
  - アプリケーションコード・テスト・ストレージ・Monazilla 互換には影響しない。
  - Windows 上での手元開発（`npm run hx4s:setup`、`npm run dev`、`sbt test`）を CI で確かめなくなる。Windows 固有のスクリプト分岐は残す（7.2、7.3 Q1）。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

該当なし（CI 設定と文書の変更のみで、ストレージを読み書きしない）。

2.2 データ型

該当なし（同上）。

2.3 インターフェース

該当なし（同上）。

2.4 データ整合性

該当なし（同上）。

# 3. 内部関数インターフェース

3.1 責務分割

該当なし（Scala・TypeScript のコードを変更しない）。変更するのは GitHub Actions のワークフロー定義と文書だけ。

3.2 データ型

該当なし（同上）。

3.3 インターフェース

該当なし（同上）。

3.4 関数の組み合わせ

ワークフローの変更後の形（変更する部分だけ。段の中身は現行のまま）：

```yaml
jobs:
  build-test:
    name: build & test (ubuntu-latest)
    runs-on: ubuntu-latest
    timeout-minutes: 60
    env:
      WRANGLER_SEND_METRICS: "false"
    steps:
      - uses: actions/checkout@v4
      # 以降の段は現行と同じ（setup-java、setup-sbt、setup-node、hx4s.lock の読み取り、
      # hx4s の checkout、hx4s:setup、scalafmt、v6:generate、build:client、build:server、
      # v6:tsc、test:prepare）
      - name: npm run test:prepare
        run: npm run test:prepare

      # 全モジュールの munit テスト。テストコードもコンパイルするので WartRemover が全モジュールに働く
      - name: sbt test
        run: sbt test

      # 以降の段は現行と同じ（test:node、test:integration:run、ci-dev-smoke、clean の確認）
```

- `strategy`（`fail-fast`・`matrix`）を削除し、`runs-on: ubuntu-latest` に固定する。
- ジョブ名は現行の Ubuntu 側と同じ文字列 `build & test (ubuntu-latest)` を保つ（7.2）。
- `git config --global core.autocrlf false` の段とそのコメントを削除する。
- `shell: bash` の明示は残す（外すと pipefail が外れ、動作が変わる。7.2）。
- `sbt test` の段は `npm run test:prepare` の直後、`npm run test:node` の前に置く（7.2）。条件（`if`）は付けない。
  - `bbs` のテストは bbsClient のリンク成果物と hx4s-vite の node-loader（`npm run hx4s:setup` が入れる）を使う（`build.sbt` の `Test / jsEnv`）。どちらも前の段で用意済み。
  - `sbt test` は `generatedAppCheck` と別の sbt 実行なので、`generatedAppCheck` の set がこの段に持ち越されることはない。
  - `sbt test` が失敗すると、後続の `test:node` と `ci-dev-smoke` は実行されない（現行の段の失敗時と同じ）。`test:integration:run` は既存の `if` 条件によりビルド成功時は実行される。

3.5 業務ロジック

該当なし（判定・計算・データ変換を持たない）。

# 4. UI・画面項目

4.1 UI

該当なし（画面を変更しない）。

4.2 画面項目

該当なし（同上）。

4.3 イベント・操作

該当なし（同上）。

4.4 画面状態

該当なし（同上）。

# 5. 異常系

［Ubuntu ジョブの失敗］

- 発生箇所：GitHub Actions の `build-test` ジョブ
- 発生条件：いずれかの段の失敗（現行と同じ）
- エラー型・例外：ジョブの失敗（現行と同じ）
- 処理継続・中断：現行どおり。`test:integration:run` はビルド成功時に前段の失敗に関わらず実行する条件を保つ
- 利用者への通知：PR のチェックが失敗になる
- データ・システム状態への影響：なし（CI はデプロイしない）
- 復旧方法：原因を直して push する

［`sbt test` の失敗］

- 発生箇所：`sbt test` の段
- 発生条件：munit テストの失敗、またはテストコードを含むコンパイル（WartRemover を含む）の失敗。これまで CI で実行していなかったので、`develop` の時点で失敗するテストがありうる
- エラー型・例外：ジョブの失敗
- 処理継続・中断：後続の `test:node`・`ci-dev-smoke`・clean の確認は実行されない。`test:integration:run` はビルド成功時に実行される
- 利用者への通知：PR のチェックが失敗になる
- データ・システム状態への影響：なし
- 復旧方法：原因を直す。実装 PR の時点で既存の失敗が見つかった場合、テストを飛ばしたり無効にしたりはしない。原因が本 Issue の範囲外の不具合なら、確認事項として記録し、`docs/既知不具合台帳.md` に載せて利用者の判断を仰ぐ

［Windows 固有の不具合の見逃し］

- 発生箇所：Windows の手元開発環境
- 発生条件：パス区切り・改行・プロセス起動などの Windows 固有の差に起因する変更が入る
- エラー型・例外：手元での `hx4s:setup`・`npm run dev`・`sbt test` の失敗
- 処理継続・中断：CI は検出しない
- 利用者への通知：なし（手元で気付く）
- データ・システム状態への影響：本番には影響しない（本番は Cloudflare Workers）
- 復旧方法：手元で再現して直す。必要なら workflow_dispatch 用の Windows ジョブを別 Issue で検討する（7.3 Q1）

# 6. 非機能要件

性能・スケーラビリティ

- PR のチェック完了が Windows ジョブ（約 10 分）ではなく Ubuntu ジョブ（約 6.5 分＋`sbt test` の時間）で決まる。`sbt test` の所要時間は実装時に CI で計測して PR に記録する。`timeout-minutes: 60` は変えない。

可用性・信頼性

- Windows ランナー固有の不安定さ（プロセス停止、改行）による失敗が無くなる。

セキュリティ

- `permissions: contents: read` を維持する。Secrets・デプロイ権限を追加しない（CD は対象外）。

保守性・拡張性

- マトリクスを外して 1 ジョブにする。OS を増やす必要が出たらマトリクスに戻す。
- `sbt test` を CI で実行するので、munit テスト・golden・WartRemover の回帰を PR の時点で検出できる。

互換性

- 本番・Monazilla・保存形式に影響しない。Windows の手元開発は CI の保証外になるが、既存の Windows 対応コードは残す。

アクセシビリティ

該当なし（UI を変更しない）。

運用・監視

- PR のチェックが 1 件になる。ブランチ保護は未設定なので運用上の付け替えは不要。既存の open PR に付いた Windows のチェック結果は再実行まで残るが、必須チェックではないので影響はない。将来ブランチ保護を設定するときの必須チェック名は `build & test (ubuntu-latest)`。

リソース・コスト

- Actions の Windows ランナー時間が不要になる。

# 7. その他

7.1 テスト観点

- 正常系
  - 作業ブランチの PR で CI が `build & test (ubuntu-latest)` の 1 ジョブだけ起動し、ランナーが Ubuntu で、全段が成功する。
  - `ci.yml` に `matrix.` の参照が残っていない（grep）。actionlint が使える環境ならワークフローを検査する。
  - setup-java・setup-node のキャッシュキーは `runner.os` を含むので、マトリクスを外しても Ubuntu 側のキャッシュはそのまま使われる。
  - `build & test (windows-latest)` が起動しない。
  - `sbt test` の段が実行され、全モジュール（commonJVM・commonJS・bbs・bbsClient・codegen）のテストが成功する。モジュールごとのテスト数と `sbt test` の所要時間をログから本節（実装時に追記）と PR に記録する。
  - `sbt test` の後でも作業ツリーが clean である（テストが追跡対象のファイルを書き換えない、未追跡ファイルを残さない）。
- 異常系
  - `test:integration:run` の `if` 条件が現行のまま残っていることを差分で確認する。
  - `sbt test` が失敗し、client・server のビルドが成功している場合にも、workerd の段（`test:integration:run`）が実行されることを確かめる。一時的な失敗を入れた検証用の push で確かめ、結果を記録してから取り消す（失敗を含む変更を最終の差分に残さない）。
  - 実装時の手元確認として、テストコードに WartRemover 違反があれば `sbt test` が失敗することを確かめる（一時的な変更で確認し、コミットしない）。
- 境界値：該当なし（数値・入力を扱わない）。
- 運用
  - 残るチェック名が `build & test (ubuntu-latest)` と完全に一致することを、PR の check run 名で確かめて記録する。
  - マージ前に、`develop`・`master` の必須チェック（branch protection・ruleset）に `build & test (windows-latest)` が残っていないかを確かめる。残っていれば、設定は人間が行う範囲なので変更せず、利用者に知らせる。2026-12-22 時点では保護・ruleset とも未設定。
- 業務ルール
  - 差分に CD（deploy・Secrets・`permissions` の拡大・environment）が含まれていないことを確認する。
- 不変条件
  - Ubuntu で実行する段の名前・コマンド・順序が変更前と同じ（`git diff` で確認）。
- 状態遷移：該当なし。
- データ整合性
  - 作業ツリーが clean であることの確認の段が残っており、`sbt test` の後でも通ることを CI のログで確かめて記録する。
- 並行実行
  - `concurrency` が `develop` のとおり（2026-12-22 に `develop` 側で `cancel-in-progress: true` から `queue: max` に変わったので、それに合わせ、本 PR では変えない）。
- 既存機能への影響
  - ローカルで `npm run v6:build`・`npm run v6:typecheck`・`npm run pretest`・`npm run test --ignore-scripts`・`node scripts/ci-dev-smoke.mjs` が通る（コードを変えないことの確認。主な確認は PR の CI）。
  - `tests/generated-app.test.js` など文書・ワークフローを読むテストが無いことを確認済み（ワークフローを参照するテストは無い）。

- 実測結果（2026-12-24 JST、`develop` の `1fa9058` を取り込んだ `3d57b52`）
  - PR の CI（run 51369924814）：起動したのは `build & test (ubuntu-latest)` の 1 件だけで、全段が成功した。ジョブ全体は約 7 分 12 秒、`sbt test` の段は 58 秒。`sbt test` の後の clean の確認も成功した。
  - `sbt test` のテスト数（手元、JDK 21・Node 22・`hx4s.lock` の hx4s。失敗 0）：codegen 14、commonJVM 216、commonJS 225、bbs 1006、bbsClient 12。既存の失敗は無く、Q5 の対応は不要だった。
  - 手元で codegen のテストコードに `Try#get` を一時的に入れると、`sbt test` が `[wartremover:TryPartial]` で失敗した（コミットしていない）。
  - `sbt test` が失敗したときの workerd の段：一時的な失敗を入れた `6027116`（run 51371601613）で、`sbt test` は failure、`test:integration:run` は success、`test:node`・起動確認・clean の確認は skipped になり、設計どおりだった。失敗は `8d08e5c` で取り消した。
  - 必須チェック：`develop`・`master` に適用される ruleset は無く、`develop` は保護されていない（API で確認）。Windows の必須チェックは残っていない。
  - 未確認：actionlint は環境に無く、実行していない（YAML の構文解析と CI の実行で確かめた）。

7.2 設計上の判断

- `sbt test` の段の位置
  - 検討事項：Scalafmt の直後に置くか、`test:prepare` の後に置くか。
  - 採用案：`npm run test:prepare` の直後。
  - 代替案：Scalafmt の段の直後（コンパイルエラーを早く出せる）、または最後（clean の確認の直前）。
  - 採用理由：`test:prepare` が `bbs/Test/fastLinkJS` と `bbsClient/fastLinkJS` を済ませているので、sbt の増分コンパイル・リンクを再利用できる。ビルド（Vite）・tsc の結果を先に出せる。clean の確認より前なので、テストが作業ツリーを汚した場合も検出できる。
- ジョブ名
  - 検討事項：マトリクスを外すと既定のジョブ名が変わる。
  - 採用案：`name: build & test (ubuntu-latest)` を明示し、変更前の Ubuntu 側のチェック名を保つ。
  - 代替案：`name: build & test` に短くする。
  - 採用理由：既存 PR・履歴と名前がそろい、将来ブランチ保護を設定するときにも混乱しない。
- マトリクスを残すか
  - 採用案：`strategy` を削除し `runs-on: ubuntu-latest` に固定する。
  - 代替案：`matrix.os: [ubuntu-latest]` を残す。
  - 採用理由：使わない設定を残さない（AGENTS.md の未使用コードの方針）。必要になればマトリクスに戻せる。
- `core.autocrlf` の段
  - 採用案：削除する。
  - 採用理由：Windows ランナーのためだけの段（経緯は KB-38・KB-41）。checkout より前に実行され、Ubuntu ランナーは autocrlf を設定しないので、削除しても checkout の結果は変わらない。snapshots は `.gitattributes` の `eol=lf`、`tests/golden/*.json` は Linux の既定（変換なし）で LF のまま取り出される。
- `shell: bash` の明示
  - 採用案：残す。
  - 代替案：削除する。
  - 採用理由：明示した `shell: bash` は `-o pipefail` と `--noprofile --norc` を付ける。外すと hx4s.lock の段の `sed ... | tr` で sed の失敗を見逃しうるなど動作が変わる。シェル前提（`[[ ]]`）も読み取れる。
- Windows 対応のスクリプト・テスト・ビルド設定
  - 採用案：残す（`ci-dev-smoke.mjs` の `win32` 分岐、`setup-hx4s.mjs`・テストのパス区切りと CRLF の正規化、hx4s.lock の段の `tr -d '\r'`、`build.sbt` の Windows パスのエスケープ）。実装時に「Windows の残骸」として削除しない。
  - 代替案：Windows 対応を削除する。
  - 採用理由：Issue の指示は CI からの Windows ビルド削除で、手元の Windows 開発の打ち切りは書かれていない（7.3 Q1）。`AGENTS.md` の「Keep line endings stable across platforms」とも合う。

7.3 未決事項・確認事項

- Q1：Windows での手元開発のサポートも打ち切るか【決定：(a)＋1 文足す（2026-12-23）】
  - 質問：CI から Windows を外した後、Windows で開発するためのスクリプト分岐（`ci-dev-smoke.mjs` の `taskkill` など）やパス正規化を残すか。
  - 選択肢：(a) 残す（CI では確かめないが、手元で動く状態を保つよう努める）／(b) Windows 対応を削除し、開発環境を Linux・macOS（WSL を含む）に限ると文書化する。
  - 推奨案と理由：(a)。Issue は CI のビルド削除だけを指示している。削除は動いているコードを壊す変更で、別途判断が必要。
  - 付随する確認：(a) の場合、`AGENTS.md` の OS の記述から Windows を外すだけにするか、「Windows の手元開発は CI で確かめていない」の 1 文も足すか（推奨：1 文足す。外しただけだと Windows 開発が非対応になったと読まれうる）。
- Q2：hx4s の CI も Windows を外すか【決定：(a) 3ch のみ（2026-12-23）】
  - 質問：hx4s の CI も Ubuntu・Windows で動いている。#23 は 3ch の Issue なので本設計は 3ch だけを対象にするが、hx4s も同じ方針にするか。
  - 選択肢：(a) 3ch だけ（hx4s は必要なら hx4s 側に Issue を立てる）／(b) 本 Issue で両方変える。
  - 推奨案と理由：(a)。hx4s はライブラリで、利用者の OS に Windows が含まれうる。リポジトリごとに判断するのがよい。
- Q3：「CI: ScalafmtとWartRemover」（2026-12-14 のコメント）の扱い【決定：(c) `sbt test` を足す（2026-12-23）】
  - 現状：Scalafmt は `sbt scalafmtCheckAll scalafmtSbtCheck` の段で CI に入っている。WartRemover はコンパイル時に働くが、CI がコンパイルするのは `bbs`（main・test）、`commonJS`（main・test、`bbs` の test が依存）、`bbsClient`（main）、`codegen`（main、`codegen/run` 経由）だけで、`commonJVM`（main・test）、`codegen` の test、`bbsClient` の test はコンパイルしない。したがって、これらのテストコードの `wartsForTest` 違反は CI で検出されない。
  - 質問：このコメントは #68 で完了済みとみなすか、CI に全モジュールのテストコードのコンパイル（WartRemover の検査）を足すか。
  - 選択肢：(a) 完了済みとみなし、本 Issue では足さない／(b) `sbt Test/compile` の段を Scalafmt の段の後に足す（数分増える見込み）／(c) `sbt test`（全 munit テスト）まで足す（#102 のシステムテスト自動化と範囲が重なる）。
  - 推奨案と理由：(a)。2026-12-20 のコメントが Windows 削除だけを挙げており、段の追加は Issue に書かれていない。(b) を望む場合は承認時に指示があれば本 PR に含める。
- Q4：古い「CI への組み込み案（未適用）」節の扱い【決定：(c) 節を削除し ci.yml を参照する（2026-12-23）】
  - 現状：`docs/development.md` の同節は CI 導入前の案で、「3ch には現在 `.github/workflows/` が無い」など現状と食い違う。
  - 選択肢：(a) 本 PR で同節を現行 CI の要約に置き換える／(b) 触らない（#104 の docs 整理で扱う）／(c) 同節を削除し、`.github/workflows/ci.yml` を参照する 1 行にする。
  - 推奨案と理由：(b)。食い違いは #79 からあり、本 Issue のコメント（Windows ビルドの削除）の範囲外。#104 は人間主導の PR #112 に紐づくため、新しい文章を足すと衝突しうる。本 PR で直す指示があれば (c) とする。
  - 決定（利用者、PR #133、2026-12-23 JST）：Q1 は (a)＋`AGENTS.md` に 1 文、Q2 は (a)、Q3 は (c)、Q4 は (c)。本文は決定に合わせて更新した。
- Q5：`sbt test` が既存の失敗を見つけた場合【暫定方針（2026-12-23）】
  - 質問：これまで CI で `sbt test` を実行していなかったので、`develop` の時点で失敗するテストや WartRemover 違反がありうる（未計測。設計フェーズではビルドしていない）。
  - 選択肢：(a) 原因が小さく明らかなら本 PR で直す／(b) 本 PR では直さず、`docs/既知不具合台帳.md` に記録して利用者に確認する。いずれの場合もテストを飛ばしたり無効にしたりはしない。
  - 推奨案と理由：失敗の原因がテストの前提（改行・環境）やコンパイル警告など CI 化に直接関わるものなら (a)、アプリケーションの不具合なら (b)。挙動を変える修正は別 Issue で扱うべきため。
  - 暫定方針（利用者、PR #133、2026-12-23 JST）：
    - 失敗は、同じ JDK・Node・`hx4s.lock` の hx4s で、変更前の `develop` でも再現するかを比べる。
    - 本 PR で直すのは、範囲内の CI の前提（環境・セットアップ）だけ。
    - `develop` からあるアプリケーションの失敗は `docs/既知不具合台帳.md` に記録して別途レビューに回し、チェックは失敗のままにする。
    - チェックを緑にするためにテストを飛ばさない。

7.4 特記事項

- 変更予定のファイル
  - `.github/workflows/ci.yml`：3.4 のとおり。
  - `AGENTS.md` §6：
    - 「CI currently uses JDK 21, Node.js 22 and sbt on Ubuntu and Windows.」→ Ubuntu のみにし、「CI no longer checks Windows; Windows-specific handling in scripts and tests is kept for local development but is not verified by CI.」の趣旨の 1 文を足す。
    - CI の説明の段落：「on Ubuntu/Windows」を Ubuntu にし、`sbt test` を CI の段に加える。「Do not assume it runs the full sbt test task or Playwright」から sbt test を外す（Playwright は #53 のまま）。
  - `docs/development.md`：
    - 「CI への組み込み案（未適用）」節を削除し、「CI の手順は `.github/workflows/ci.yml` を参照する。」の 1 行にする。節の中の `~/.ivy2/local` を CI でキャッシュしない方針などの記述も消える（現行 `ci.yml` はこれらをキャッシュしていない）。
    - WartRemover の節の「`sbt compile` / `sbt test` がそのまま検査する」は変えない（CI でも `sbt test` が検査するようになり、記述と整合する）。
- 変更しない文書：過去の記録として Windows CI に触れる `docs/design/issue-25-vitest-workerd-integration.md`、`docs/hx4s-foundation-review.md`（266 行目）、`docs/thread-creation-regulation.md`（96 行目）、`docs/既知不具合台帳.md`（KB-38・KB-41）。`docs/development.md` 36 行目（Windows でのパス）も Q1 の決定により有効なので残す。
- 本タスクの夜間処理の指示（CI 全ジョブ「Ubuntu・Windows」）はリポジトリ外にあり、本 PR では変えない。最終報告で利用者に伝える。
- CD（デプロイ・Secrets・権限）は #23 の人手対応専用の範囲で、本設計は一切触れない。
- 実装進捗（2026-12-24 JST）
  - 済：`ci.yml`・`AGENTS.md`・`docs/development.md` の変更、手元での CI 全段の実行、7.1 の確認。
  - 済（2026-12-25 JST）：Codex レビュー（指摘 0 件）の確認。inspect はコード変更が無いため対象外。`develop` の最新（`2f0b4ef`）と合わせた CI（run 51518914562、`82e8d79`）は全段成功し、`sbt test` のテスト数は 7.1 の実測結果と同じ。`develop`・`master` に必須チェックの設定は無い。
  - 残り：なし（CI 部分）。CD は人手対応のため、#23 は閉じない。
- 設計からの差分：なし（`concurrency` の記述だけ `develop` の変更に合わせた）。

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

- 2026-12-22（JST）セルフレビュー（§8 の観点）
  - CD に触れないこと、段の内容・順序を変えないこと、Issue に無い段の追加をしないこと（Q3 に分離）を確認した。
- 2026-12-22（JST）サブエージェントレビュー（指摘 9 件、すべて対応）
  1. 中：`shell: bash` を外しても動作は同じ、は誤り（明示すると pipefail が付く）→ 1.2・3.4・7.2 を訂正し、残す理由を pipefail の維持にした。
  2. 低：`tr -d '\r'` やテストの CRLF 正規化など、残す Windows 対応が列挙されていない → 1.2・7.2 に追記し、削除しないと明記した。
  3. 低：autocrlf の段を消しても変わらない根拠と経緯（KB-38・KB-41）が不足 → 1.2・7.2 に追記した。
  4. 低：変更しない文書の一覧が無い → 7.4 に追記した。
  5. 低：Q4 の推奨 (a) は範囲を広げる → 推奨を (b) に変え、選択肢 (c)（節を削除して ci.yml を参照）を足した。
  6. 低：Q1 (a) で AGENTS.md に 1 文足すことも承認対象にすべき → Q1 に付随する確認として分けた。
  7. 低：テスト観点に `matrix.` 参照の grep、ランナーの確認、actionlint、キャッシュキーの注記が無い → 7.1 に追記した。
  8. 低：日付の基準が不明 → JST と明記した。
  9. 低：既存 PR の Windows チェック結果の扱い → 6 の運用・監視に追記した。
- 2026-12-23（JST）利用者の設計レビュー（PR #133 のコメント）
  - Q1：`AGENTS.md` に CI が Windows を確かめない旨の 1 文を足す → 1.1・7.4 に反映。
  - Q2：3ch のみ → 1.1 に反映。
  - Q3：`sbt test` を足す → 1.1・3.4（段の位置）・5（失敗時）・6・7.1・7.2 に反映。既存の失敗の扱いを Q5 として追加した。
  - Q4：節を削除して ci.yml を参照する → 1.1・7.4 に反映。
- 2026-12-23（JST）利用者の設計レビュー（PR #133、`d9baa4b002` に対して、CI のみの設計承認の意向）
  - Q5 の暫定方針（`develop` と比較、CI の前提だけ直す、既存の失敗は台帳に記録しチェックは失敗のまま、テストを飛ばさない）→ 7.3 Q5 に反映。
  - 7.1 に、モジュールごとのテスト数・所要時間、clean な作業ツリー、残るチェック名の記録を足した。
  - 7.1 に、`sbt test` が失敗しても両ビルドが成功していれば workerd の段が実行されることの確認を足した。
  - 7.1 に、マージ前に必須チェックへ Windows が残っていないかを確かめ、残っていれば利用者に知らせることを足した。
  - `design-approved` ラベルは 2026-12-23 時点で未付与。実装はラベル付与後に始める。
- 2026-12-24（JST）実装のセルフレビュー・サブエージェントレビュー（`3d57b52`。`design-approved` は 2026-12-23 JST に付与済み）
  - 実装（`ci.yml`・`AGENTS.md`・`docs/development.md`）への指摘なし。設計書への指摘 3 件（すべて低、対応済み）：
  1. 7.1 の `concurrency` の記述が `develop` の変更（`queue: max`）と合わない → 7.1 を直した。
  2. 7.1 が求める実測結果が未記入 → 7.1「実測結果」に記録した。
  3. `design-approved` が未付与のままの記述 → 本項で付与済みと記録した。
- 2026-12-24（JST）Codex レビュー（対象 `3042b37`、PR #133）
  - 指摘なし（高・中・低いずれも 0 件）。`ci.yml` は Ubuntu のチェック名を保ち、`sbt test` を `test:prepare` と `test:node` の間に正しく挿入している。`AGENTS.md`・`docs/development.md` は本設計と一致し、CD・シークレット・権限への変更はない。
  - 補足：workerd の段の実行条件そのものは差分外のため未変更。CI の再実行は Codex 側では行っていない。
  - IntelliJ inspect：変更が CI 設定（YAML）と文書のみでコード変更がないため省略した。
