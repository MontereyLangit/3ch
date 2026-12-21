詳細設計書：CI の Windows ジョブの削除

- 設計者：Claude（夜間タスク）
- 関連Issue：#23
- 関連する機能要件・外部設計：
  - #23 本文：「CDは人手対応専用 — AIによる自動タスク進行禁止（CD部分）」。CI（ビルド・静的解析・テスト等）は AI 自動タスクの対象、CD（デプロイパイプライン・デプロイ設定・Secrets・権限・リリース）は対象外
  - #23 コメント：「CI done. !79」（2026-11-27）、「CI: ScalafmtとWartRemover」（2026-12-14）、「CI: Windowsビルドは削除」（2026-12-20）
  - #79（CI 導入、Ubuntu と Windows のマトリクス、マージ済み）、#68（Scalafmt・WartRemover 導入、クローズ済み）
  - `AGENTS.md` §6、`docs/development.md`、`.github/workflows/ci.yml`

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - 3ch の GitHub Actions CI（`.github/workflows/ci.yml`）から Windows ランナーでのジョブを削除し、Ubuntu ランナーだけで同じ段を実行する（#23 コメント 2026-12-20）。
  - CI の段（hx4s のセットアップ、Scalafmt の検査、生成、ビルド、tsc、`test:prepare`、Node テスト、workerd 統合テスト、`npm run dev` 起動確認、作業ツリーが clean であることの確認）の内容と順序は変えない。
  - CI の OS を「Ubuntu と Windows」と書いている文書（`AGENTS.md`）を実態に合わせる。
- 入出力
  - 入力：push（`develop`・`master`）、pull_request、workflow_dispatch（現行どおり）。
  - 出力：PR / コミットに付くチェックが `build & test (ubuntu-latest)` の 1 件になる（`build & test (windows-latest)` が無くなる）。
- 業務ルール
  - CD に関わるもの（デプロイ、`wrangler deploy`、Secrets、権限、環境設定、リリース・ロールバック）は追加・変更しない（#23 の人手対応専用の範囲）。ワークフローの `permissions: contents: read` も変えない。
- 制約事項
  - CI の検査範囲を Ubuntu 側で弱めない。段の追加・削除は本 Issue の範囲外（7.3 Q3）。
  - ブランチ保護・ruleset は 2026-12-22（JST）時点で `develop` に設定されていない（API で確認：branch protection 404、rulesets 空）。必須チェック名の付け替えは不要。
- 対象範囲
  - 3ch リポジトリの `.github/workflows/ci.yml`、`AGENTS.md`、関連文書。
  - hx4s リポジトリの CI は対象外（#23 は 3ch の Issue。7.3 Q2）。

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
      # v6:tsc、test:prepare、test:node、test:integration:run、ci-dev-smoke、clean の確認）
```

- `strategy`（`fail-fast`・`matrix`）を削除し、`runs-on: ubuntu-latest` に固定する。
- ジョブ名は現行の Ubuntu 側と同じ文字列 `build & test (ubuntu-latest)` を保つ（7.2）。
- `git config --global core.autocrlf false` の段とそのコメントを削除する。
- `shell: bash` の明示は残す（外すと pipefail が外れ、動作が変わる。7.2）。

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

- PR のチェック完了が Windows ジョブ（約 10 分）ではなく Ubuntu ジョブ（約 6.5 分）で決まる。Actions の使用時間は 1 回あたり約 10 分減る。

可用性・信頼性

- Windows ランナー固有の不安定さ（プロセス停止、改行）による失敗が無くなる。

セキュリティ

- `permissions: contents: read` を維持する。Secrets・デプロイ権限を追加しない（CD は対象外）。

保守性・拡張性

- マトリクスを外して 1 ジョブにする。OS を増やす必要が出たらマトリクスに戻す。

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
- 異常系
  - 該当なし（段の失敗時の扱いは変えない。`test:integration:run` の `if` 条件は現行のまま残っていることを差分で確認する）。
- 境界値：該当なし（数値・入力を扱わない）。
- 業務ルール
  - 差分に CD（deploy・Secrets・`permissions` の拡大・environment）が含まれていないことを確認する。
- 不変条件
  - Ubuntu で実行する段の名前・コマンド・順序が変更前と同じ（`git diff` で確認）。
- 状態遷移：該当なし。
- データ整合性
  - 作業ツリーが clean であることの確認の段が残っている。
- 並行実行
  - `concurrency`（`cancel-in-progress: true`）が現行どおり。
- 既存機能への影響
  - ローカルで `npm run v6:build`・`npm run v6:typecheck`・`npm run pretest`・`npm run test --ignore-scripts`・`node scripts/ci-dev-smoke.mjs` が通る（コードを変えないことの確認。主な確認は PR の CI）。
  - `tests/generated-app.test.js` など文書・ワークフローを読むテストが無いことを確認済み（ワークフローを参照するテストは無い）。

7.2 設計上の判断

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

- Q1：Windows での手元開発のサポートも打ち切るか
  - 質問：CI から Windows を外した後、Windows で開発するためのスクリプト分岐（`ci-dev-smoke.mjs` の `taskkill` など）やパス正規化を残すか。
  - 選択肢：(a) 残す（CI では確かめないが、手元で動く状態を保つよう努める）／(b) Windows 対応を削除し、開発環境を Linux・macOS（WSL を含む）に限ると文書化する。
  - 推奨案と理由：(a)。Issue は CI のビルド削除だけを指示している。削除は動いているコードを壊す変更で、別途判断が必要。
  - 付随する確認：(a) の場合、`AGENTS.md` の OS の記述から Windows を外すだけにするか、「Windows の手元開発は CI で確かめていない」の 1 文も足すか（推奨：1 文足す。外しただけだと Windows 開発が非対応になったと読まれうる）。
- Q2：hx4s の CI も Windows を外すか
  - 質問：hx4s の CI も Ubuntu・Windows で動いている。#23 は 3ch の Issue なので本設計は 3ch だけを対象にするが、hx4s も同じ方針にするか。
  - 選択肢：(a) 3ch だけ（hx4s は必要なら hx4s 側に Issue を立てる）／(b) 本 Issue で両方変える。
  - 推奨案と理由：(a)。hx4s はライブラリで、利用者の OS に Windows が含まれうる。リポジトリごとに判断するのがよい。
- Q3：「CI: ScalafmtとWartRemover」（2026-12-14 のコメント）の扱い
  - 現状：Scalafmt は `sbt scalafmtCheckAll scalafmtSbtCheck` の段で CI に入っている。WartRemover はコンパイル時に働くが、CI がコンパイルするのは `bbs`（main・test）、`commonJS`（main・test、`bbs` の test が依存）、`bbsClient`（main）、`codegen`（main、`codegen/run` 経由）だけで、`commonJVM`（main・test）、`codegen` の test、`bbsClient` の test はコンパイルしない。したがって、これらのテストコードの `wartsForTest` 違反は CI で検出されない。
  - 質問：このコメントは #68 で完了済みとみなすか、CI に全モジュールのテストコードのコンパイル（WartRemover の検査）を足すか。
  - 選択肢：(a) 完了済みとみなし、本 Issue では足さない／(b) `sbt Test/compile` の段を Scalafmt の段の後に足す（数分増える見込み）／(c) `sbt test`（全 munit テスト）まで足す（#102 のシステムテスト自動化と範囲が重なる）。
  - 推奨案と理由：(a)。2026-12-20 のコメントが Windows 削除だけを挙げており、段の追加は Issue に書かれていない。(b) を望む場合は承認時に指示があれば本 PR に含める。
- Q4：古い「CI への組み込み案（未適用）」節の扱い
  - 現状：`docs/development.md` の同節は CI 導入前の案で、「3ch には現在 `.github/workflows/` が無い」など現状と食い違う。
  - 選択肢：(a) 本 PR で同節を現行 CI の要約に置き換える／(b) 触らない（#104 の docs 整理で扱う）／(c) 同節を削除し、`.github/workflows/ci.yml` を参照する 1 行にする。
  - 推奨案と理由：(b)。食い違いは #79 からあり、本 Issue のコメント（Windows ビルドの削除）の範囲外。#104 は人間主導の PR #112 に紐づくため、新しい文章を足すと衝突しうる。本 PR で直す指示があれば (c) とする。

7.4 特記事項

- 変更予定のファイル
  - `.github/workflows/ci.yml`：3.4 のとおり。
  - `AGENTS.md` §6：「on Ubuntu and Windows」→「on Ubuntu」、「on Ubuntu/Windows」→「on Ubuntu」。Q1 が (a) の場合、Windows の手元開発は CI で確かめていない旨を 1 文足す。
  - `docs/development.md`：Q4 が (a)・(c) の場合のみ。
- 変更しない文書：過去の記録として Windows CI に触れる `docs/design/issue-25-vitest-workerd-integration.md`、`docs/hx4s-foundation-review.md`（266 行目）、`docs/thread-creation-regulation.md`（96 行目）、`docs/既知不具合台帳.md`（KB-38・KB-41）。Q1 が (a) なら `docs/development.md` 36 行目（Windows でのパス）も有効なので残す。
- 本タスクの夜間処理の指示（CI 全ジョブ「Ubuntu・Windows」）はリポジトリ外にあり、本 PR では変えない。最終報告で利用者に伝える。
- CD（デプロイ・Secrets・権限）は #23 の人手対応専用の範囲で、本設計は一切触れない。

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
