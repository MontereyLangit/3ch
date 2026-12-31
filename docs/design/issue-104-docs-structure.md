詳細設計書：docs/ 以下の整理（分類の決定・移動・削除・ロードマップの分離）

- 設計者：Claude（夜間タスク）
- 関連Issue：#104（本 Issue）。関係するもの：#112（PHOEBE の再設計。本文に「#104 の整理もかねる（PHOEBE.md）」とあり、`docs/bd/`・`docs/sp/` を新設している）、#124（`docs/bd/BBS.md` を足す）、#109・#123（既存の docs を直し、`docs/` 直下に新しい文書を足す）
- 関連する機能要件・外部設計：
  - #104 本文（置き場所の案）
  - #104 のコメント（2026-12-03）「3. Roadmap and current prioritiesは移す」
  - `AGENTS.md` §1（文書の原本の決まり）・§3（ロードマップ）・§7（文書の一覧）
  - [ai-skills.md](../ai-skills.md)、`.agents/skills/detailed-design-doc/SKILL.md`（モックを `docs/ui/<画面名>.html` に置く決まり）

> 事実（ファイルの一覧・参照元・PR の差分）は 2026-12-27（日本時間）の `develop`（`c57f01d`）と各 PR の先端で調べた。実装のときに調べ直す。

> **状態（2026-12-27）：承認済み（PR #139 のレビュー、Issue に `design-approved`）。** #112 のマージを待ち、3.4 の手順 1 で一覧を作り直してから移動する。7.3 の暫定決定は本文に反映した。

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - `docs/` の 98 ファイルを用途ごとのディレクトリに分ける。ルート直下の文書は `README.md` と `AGENTS.md` だけにし、`docs/` 直下にはファイルを置かない。
  - 使わなくなった文書は、年ごとの過去の文書の置き場所に移すか、削除する。どちらにするかは 1 ファイルずつ 3.5 の表に案を書いた。利用者がレビューで確かめる（#104「１個１個確認してく必要ありそう（レビューで）」）。
  - `AGENTS.md` §3 のロードマップを `docs/sp/ROADMAP.md` に移す。
- 入出力：該当なし（文書の整理で、プログラムの入出力は無い）
- 業務ルール（#104 本文の置き場所の案を整理したもの）

  | 置き場所 | 置くもの |
  | --- | --- |
  | リポジトリの直下 | `README.md`・`AGENTS.md`（ほかに、文書ではない `LICENSE` など） |
  | `docs/bd/` | 基本設計。今の動きを決めている仕様（PHOEBE、規制、共通スレなど） |
  | `docs/design/` | 詳細設計書 |
  | `docs/sp/` | 企画・ロードマップ |
  | `docs/ui/` | UI モックと HTML。機能ごとに分ける |
  | `docs/contributing/` | 開発に参加する人への説明。構成の解説、開発規約、環境構築など |
  | `docs/old/<年>/` | 使わなくなった文書（場所は 7.3 Q1） |

  - hx4s の説明は 3ch の docs に増やさない。必要最低限を `docs/contributing/` と `AGENTS.md` に書き、詳しくは hx4s 側の文書を参照する（#104 本文。別案は 7.3 Q6）。
- 制約事項
  - コードの動作を変えない。Scala・JS・sbt・`.gitignore` で変えるのは、コメントの中の文書のパスだけ。
  - 移す文書の本文は書き換えない（リンクとパスを除く）。内容の古さの修正や書き直しは、この Issue ではしない。例外は、3.5 の「消す・移す前に写すもの」だけ。
  - `AGENTS.md` は規約の唯一の原本のまま。分割しない（#104「肥大化したら…ここは確認」。7.3 Q7）。
- 対象範囲
  - 対象：`docs/` の全ファイル、`AGENTS.md` §3・§7 と本文中の docs のパス、コードのコメントの中の docs のパス、`.agents/skills/detailed-design-doc/SKILL.md` のモックの置き場所、存在しない文書への参照の整理。
  - 対象外：`idea/`（7.3 Q9）、`.agents/skills/yomiyasu/`（取得元のまま使う）、`README.md` の内容、新しい解説文書の執筆、Issue・PR・外部の記事に貼られた古い URL の置き換え。

1.2 既存実装

- 今の状態
  - `docs/` 直下に 41 件の Markdown がある。仕様、手順、計画、レビュー記録、引き継ぎメモが区別なく並ぶ。
  - `docs/ui/` に 49 件が平らに置いてある。現行のモック、旧 3ch の保存ページ、スクリーンショット、共通の CSS・画像が混ざっている。ほかに、似た用途の `docs/prototype/` が 1 件ある。
  - `docs/bd/` には見出しだけの文書が 1 件ある。`docs/bbscgi/` には `PHOEBE.md` が 1 件ある。
- 参照元
  - docs を実行時やテストで読むコードは無い。Scala・JS・sbt・`.gitignore`・`hx4s.lock` にあるのはコメントだけ。CI も docs を参照しない。
  - コードのコメントから参照される文書は 12 件（現行システム仕様書、既知不具合台帳、v6s実装メモ、global-thread、post-rate-limit、thread-creation-regulation、トリップ・ID廃止とスレ主表示、durable-object-stubs、durable-object-types、codegen、development、ai-skills）。
  - モックの HTML は、同じディレクトリの CSS・JS・画像と、ほかのモックを相対パスで読む。
- 既に切れている参照：`docs/移植方針_step3_ScalaJS.md`（`.gitignore`・`build.sbt`・`project/plugins.sbt` と、v6s実装メモ・既知不具合台帳からの 5 リンク）、`docs/管理画面SPAメモ.md`、`docs/admin-review.md`、`docs/feature/*.md`（別リポジトリの文書）、`docs/ui/board.html`。
- 進行中の PR との関係

  | PR | docs の変更 | 本件への影響 |
  | --- | --- | --- |
  | #112 | `docs/bbscgi/PHOEBE.md` を削除し `docs/bd/PHOEBE.md`・`PHOEBE_DDL.sql`・`admin.md`・`features.md` と `docs/sp/objectives.md` を足す。`auth-integration.md` に「削除した実装の文書」と注記する。`AGENTS.md`・`development.md`・`reader-di.md` を直す | 旧認証の文書（6 件）の扱いが決まる。先に取り込む（7.3 Q4） |
  | #124 | `docs/bd/BBS.md` を足す（#112 の `features.md` と内容が重なる） | 置き場所は合っている。重なりの整理は両 PR の作業 |
  | #109 | `docs/thread-commands.md` を足し、`auth-phoebe-rate-limit-design.md`・`claude-handoff.md`・`post-rate-limit.md` を直す | 直した分は移動先に追随する見込み（2.4）。足した文書は `docs/bd/` へ。`AGENTS.md` §7 に行を足しているので、§7 の書き直しと競合する |
  | #123 | `docs/posting-regression-tests.md` を足し、`v6s実装メモ.md`・`既知不具合台帳.md`・`bbs-cgi-fp-refactoring-plan.md` を直す | 同上。足した文書は `docs/contributing/` へ。`AGENTS.md` も直している（本件と関係なく、今の `develop` と既に競合している） |
  | #113・#120・#121 | `docs/design/issue-*.md` を足す | 場所は変わらないが、移す文書への相対リンク（#121）や文中のパス（#113・#120）が切れる。後からマージする側で直す |
- 再利用する処理：該当なし
- 変更・削除する処理：該当なし（プログラムは変えない）
- 既存機能への影響：なし。GitHub 上の古い文書の URL（`develop` を指すもの）は切れる。コミットを指す URL は切れない。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針：該当なし（保存データを扱わない）

2.2 データ型：該当なし（同上）

2.3 インターフェース：該当なし（同上）

2.4 データ整合性

文書の移動で守ること。

- 移動は `git mv` で行い、移動だけのコミットと、パスを直すコミットを分ける。`git log --follow` で履歴をたどりやすく、レビューでも移動と修正を分けて見られる。進行中の PR のマージでは、Git は両端の内容だけを比べて名前の変更を見つけるので、本文を変えないことで追随させる。追随できたかは、マージのたびに確かめる。
- 削除した文書は Git の履歴に残る。削除のコミットに一覧を書き、`git show <コミット>^:<パス>` で読めるようにする。

# 3. 内部関数インターフェース

3.1 責務分割

置き場所ごとの役割は 1.1 の表のとおり。どこに置くか迷う文書の決め方は次のとおり。

1. 今の動きや決まりを読むための文書か。違えば 4 へ。
2. 掲示板の利用者や運営者から見える仕様なら `docs/bd/`。
3. 作る人のための説明（構成、生成、テスト、環境、不具合の記録）なら `docs/contributing/`。
4. 終わった作業の計画・レビュー記録・引き継ぎは `docs/old/<年>/` か削除。次の 3 つをすべて満たすものは削除、ほかは `docs/old/` を案とした。
   - 残しておく決まりが、今の文書・コード・テストのどれかに書かれている。
   - 今の文書やコードのコメントから参照されていないか、参照を外しても読む人が困らない。
   - 中身がレビューの指摘と対応、当時のテストの件数などの作業記録である。

3.2 データ型：該当なし（コードを書かない）

3.3 インターフェース：該当なし（同上）

3.4 関数の組み合わせ

実装の手順。1 つの PR の中でコミットを分ける。

1. #112 の取り込みを確かめ、`develop` から 3.5 の表を作り直す（増えた・減ったファイルを反映する）。
2. `git mv` で移動する（UI 以外）。
3. 3.5 の「消す・移す前に写すもの」を写してから、削除する（7.3 Q2 で決まったもの）。
4. `docs/ui/` を移動し、モックの相対パスを直す。
5. 文書のリンクと、コード・`AGENTS.md`・スキルの中のパスを直す。
6. `AGENTS.md` §3 を `docs/sp/ROADMAP.md` に移し、§7 を書き直す。
7. `docs/design/README.md`（機能別の一覧）を作る。
8. 7.1 の確認をする。

3.5 業務ロジック

（ア）UI 以外の仕分け案

`docs/design/` の 5 件（`issue-23`・`issue-25`・`issue-29`・`issue-48`・`issue-108`）と本書は動かさない（7.3 Q3）。

| 今の場所（`docs/` から） | 案 | 理由 |
| --- | --- | --- |
| `bd/ActivityPub_Threadiverse_Textboard.md` | そのまま | #11 の基本設計の置き場所。今は見出しだけ |
| `bbscgi/PHOEBE.md` | `bd/PHOEBE.md` | #112 が移している。本 PR では何もしない |
| `global-thread.md` | `bd/` | 共通スレの今の仕様。コードから参照 |
| `post-rate-limit.md` | `bd/` | 連投規制の今の仕様。コードから参照 |
| `thread-creation-regulation.md` | `bd/` | スレ立て規制の今の仕様。コードから参照 |
| `トリップ・ID廃止とスレ主表示.md` | `bd/` | `!id`・`(主)` の今の仕様。コードから参照。#74 で改訂する予定 |
| `sjis差異一覧.md` | `bd/` | Shift_JIS 変換の互換の仕様。`AGENTS.md` §5 が変更前に読むよう求めている |
| `現行システム仕様書.md` | `bd/` | v5 の仕様の書き出しとして始まったが、v6 の動きに合わせて直し続けている（#29・#108 の内容、DO の `owner` など）。dat・保存形式・bbs.cgi をまとめて書いた文書はほかに無い（7.3 Q11） |
| `ドメイン移行.md` | `bd/` | 旧ホストの仮想告知スレなど、今も動いている仕様。「手動作業」の節が済んでいるかは利用者が確かめる |
| `admin.md` | `contributing/` | 今の管理画面の起動・操作の手順。規制ルールの書式も含むが、手順と分けずに置く。#112 の `bd/admin.md` は設計で、別の文書 |
| `ai-skills.md` | `contributing/` | AI エージェント用スキルの説明 |
| `codegen.md` | `contributing/` | 生成の説明 |
| `development.md` | `contributing/` | 環境構築・テスト・整形 |
| `durable-object-stubs.md` | `contributing/` | 生成の仕様と運用。コードから参照 |
| `durable-object-types.md` | `contributing/` | 同上 |
| `handler-rendering.md` | `contributing/` | handler からの描画の決まり |
| `islands-ssr.md` | `contributing/` | islands の 3ch 側の決まり |
| `reader-di.md` | `contributing/` | DI の決まり |
| `v6s実装メモ.md` | `contributing/` | Scala.js 側の設計背景。コードから参照 |
| `既知不具合台帳.md` | `contributing/` | 今も書き足す台帳。コードから参照（7.3 Q5） |
| `admin-spa-auth-plan.md` | `design/` | #10 が続いている間は、進行中の計画として置く。`old/2026/` のレビュー記録へのリンクを保つ（7.3 Q8） |
| `admin-spa-auth-review.md` | `old/2026/` | 上の計画のレビュー記録。計画からリンクする |
| `auth-phoebe-rate-limit-design.md` | `old/2026/` | #112 が削除した実装の設計。決定の経緯が多く、再実装の参考になる（7.3 Q8） |
| `auth-phoebe-review.md` | `old/2026/` | 上の設計のレビュー記録。利用者の決定を含む |
| `auth-implementation-review.md` | `old/2026/` | 削除した実装のレビュー記録。外部資料の調査結果を含む |
| `auth-integration.md` | `old/2026/` | #112 が「再実装時の参考として残す」と注記している |
| `auth-password-implementation-notes.md` | `old/2026/` | 同じく再実装の参考になる |
| `claude-handoff.md` | `old/2026/` | 認証の引き継ぎ。端末情報の外部資料の要点を含む |
| `bbs-cgi-ddd-refactoring-plan.md` | `old/2026/` | 完了した計画。層を分けた理由を含む |
| `bbs-cgi-ddd-refactoring-review.md` | `old/2026/` | 上の作業記録。段ごとの計画との差分を含む |
| `bbs-cgi-fp-refactoring-plan.md` | `old/2026/` | FP 化の計画。#123 が直しているので、進み具合を実装時に確かめ、続いていれば `design/` に置く |
| `board-top-client-review.md` | `old/2026/` | 板トップの islands 化の経緯を含む。「仕様（利用者決定）」の表は `bd/` に写す（下の表） |
| `hx4s-foundation-review.md` | `old/2026/` | hx4s を分けた経緯。残課題の節を含む |
| `island-props型付け計画.md` | `old/2026/` | 実施状況と未決事項の節を含む |
| `renderer-legacy-review.md` | `old/2026/` | 応答方式を分けた決定と 2026-11-29 の見直しを含む |
| `route-annotations-review.md` | `old/2026/` | 「SSR と rawElement の調査」を v6s実装メモが参照している |
| `作業用_add_bbs_cgi_regulation_and_auth.md` | 削除 | 実装済みの作業順のメモ。規則は `thread-creation-regulation.md` にある |
| `board-top-review.md` | 削除 | テスト追加のレビュー記録。不具合は既知不具合台帳の KB-33〜36 にある。テスト名の決まりは先に写す（下の表） |
| `client-build-review.md` | 削除 | KB-27 の作業記録。不具合と対応は台帳にある |
| `durable-object-stub-generation-plan.md` | 削除 | 完了した計画。結果は `durable-object-stubs.md` にある |
| `durable-object-stubs-review.md` | 削除 | 上の作業のレビュー記録 |
| `islands-ssr-review.md` | 削除 | レビュー記録。使い方は `islands-ssr.md` と hx4s の文書にある |
| `renderer-shell-review.md` | 削除 | 移植のレビュー記録。残る決まりは無い |

- 消す・移す前に写すもの。どれも利用者の決定で、ほかの文書に書かれていない。

  | 元の文書 | 写す内容 | 写す先 |
  | --- | --- | --- |
  | `board-top-client-review.md` | 「仕様（利用者決定）」の表（リロード、名前・下書きの保存、imgur、コマンド補助）。今の実装の仕様。コマンド補助の行（`ThreadCommand.all` は空）は 2026-11-02 当時の決定と明記して残し、#109 が入っていれば、今のコマンドの仕様（`thread-commands.md`）へリンクする。#109 が後なら、#109 をマージするときに直す | `bd/board-top.md`（この表だけの新しい文書） |
  | `board-top-review.md` | テスト名は日本語にそろえる | `contributing/development.md` |
  | `auth-phoebe-rate-limit-design.md` §7・§8 | 今も効いている規制の免除（回避レベル）と、書き込みを認める条件の決まり。`post-rate-limit.md` が参照している。#109 も直しているので、写す時点の内容を使う | `bd/post-rate-limit.md`（当てはまる決まりだけ。#112 の `bd/PHOEBE.md` にあればリンク） |
  | `ui/ScalaJS移植レビュー.md` | CSS は Tailwind で書く決まりと、認められた例外 | `contributing/development.md` |

- `auth-phoebe-rate-limit-design.md` は、上の写しが済み、`old/` の文書だけを根拠にする今の決まりが無いことを確かめてから移す。
- `ui/ScalaJS移植レビュー.md` は、後の作業に回した項目（CSS・JS のキャッシュ、共通スレの新着の集約、取得の最適化）が Issue かほかの文書でたどれるときだけ消す。たどれなければ `old/2026/` に移す。
- 削除案の 7 件は、消す前に本文を読み直す。今の文書・コード・テストに無い決まりが見つかれば、削除をやめて `old/2026/` に移し、PR に書く。
- 削除で切れる参照（`durable-object-stubs.md` → 計画書、`route-annotations-review.md` → `islands-ssr-review.md`、台帳と `thread-creation-regulation.md` → `client-build-review.md`、`auth-phoebe-rate-limit-design.md` → 作業用メモ、`board-top.html` のコメント → `thread-list.old.html` など）は、その文を削るか、残る文書への参照に直す。
- `old/` の年は、文書を最後に使っていた年にする。今回はすべて 2026（暦年でも年度でも同じ）。

（イ）`docs/ui/` の仕分け案

| 置き場所（`docs/ui/` から） | ファイル |
| --- | --- |
| `board-top/` | `board-top.html`、`thread-list.html`、`3ch-board-feed.html`、`3ch-board-thread-v2.html`、`screenshot_board-top_pc.png`、`screenshot_board-top_sp.png`、`screenshot_board-top_tablet.png`、`板top2026-10-26 203129.png`、`板top_書き込み欄と投稿後更新の方針.md`、`板topは11月新UIベース.txt`、`docs/prototype/board-thread-feed.html` |
| `read-cgi/` | `readcgi_v6.html`、`thread.js`、`ares.svg`、`screenshot_readcgi_v6_pc.png`、`screenshot_readcgi_v6_pc_bottom.png`、`screenshot_readcgi_v6_sp.png`、`screenshot_readcgi_v6_sp_bottom.png`、`screenshot_readcgi_v6_tablet.png`、`screenshot_readcgi_v6_tablet_bottom.png`、`read.cgi_UI仮_ヘッダなど2026-10-26 170814.png` |
| `bbsmenu/` | `bbsmenu.html` |
| `auth/` | `auth.html`、`auth-modal.html`、`account.html` |
| `admin/` | `admin-board.html`、`admin-reauth.html`、`admin-thread.html`、`admin-user.html`、`admin-users.html` |
| `assets/`（2 つ以上の機能で使う部品と共通の CSS） | `auth-admin.css`、`style.css`、`s.css`、`left-menu.css`、`left-menu.js`、`jquery-1.11.3.min.js`、`3ch_logo.png`、`icon_extend.png`、`magni.png`、`reload.svg` |
| `reference/`（旧 3ch などの保存ページ） | `3ch_202212_board_top.html`、`3chjp_boardtop.html`、`3chjp_info.html`、`3chjp_top.html`、`3chv3_20230323_boardtop.html`、`tos.htm`、`３ちゃんねる 新規板作成所.html`、`ba.gif`（この中の 2 ページだけが背景に使う） |
| 削除 | `ScalaJS移植レビュー.md`（終わった移植のレビュー記録。CSS の決まりは先に写す）、`thread-list.old.html`（読んでいる `assets/s.css`・`../static/*` が無く、表示が崩れる。一覧の見た目は `board-top.html` と `thread-list.html` が引き継いでいる） |

- モックの相対パスは、`href`・`src`・`background`・`url()` のうち、`docs/ui/` の中のファイルを指すものだけを直す（例：`src="3ch_logo.png"` → `src="../assets/3ch_logo.png"`、`auth.html` から `account.html` は同じディレクトリなのでそのまま）。`/bbsmenu.html` や `/static/client.js` のような、サイトのパスは直さない。
- `reference/` のページは、保存したときのままにする。直すのは `3ch_202212_board_top.html` の jQuery のパスだけ。
- `.agents/skills/detailed-design-doc/SKILL.md` のモックの置き場所を `docs/ui/<機能>/<画面名>.html` に直す。撮影の例、設計書からのリンクの例、共通の CSS・画像の場所（`../assets/`）も合わせる（7.3 Q10）。

（ウ）`AGENTS.md` と `docs/sp/ROADMAP.md`

- §3 には、計画と、作業するときに守る決まりが混ざっている。計画は `docs/sp/ROADMAP.md` に移し、決まりは `AGENTS.md` §3 に残す案とする（コメントの指示は「移す」だけなので、7.3 Q12 で確かめる）。ROADMAP は必ず読まれる文書ではなく、決まりまで移すと弱まるため。
- 1 つの文に両方が入っているときは、節の切れ目で分ける。言い回しは変えない。同じ決まりを 2 か所に置かない。
- `AGENTS.md` の §3 の番号は残し、ROADMAP への案内と下の表の決まりを書く。§4 以降の番号は変えない。

  | §3 の場所 | `AGENTS.md` に残す決まり（ほかは ROADMAP へ） |
  | --- | --- |
  | Completed foundation | Some legacy presentation and dispatch paths remain intentionally for compatibility. / Do not restart the migration or introduce Next.js … |
  | Phase 1 の箇条書き | Finalize the authentication/account schema and migration (#75) before production authentication rollout / remove obsolete dispatch paths only after verifying equivalent behavior / without deleting planned functionality from the backlog / Remove 3chiko.html only after all dependent routes have replacements. / Keep existing working features intact. / (#58, #74) through their own issues, not as incidental changes |
  | Phase 1 の後の段落 | Preserve deployed storage formats …（段落全体） |
  | Phase 2 | never treat an eventually consistent projection as the authoritative … store / Do not evict old thread bodies … / No automatic dat-drop or posting closure. / retaining canonical physical board/thread identities / Retain public posts separately from private posting audit data … / Finalize schema, migration and reconciliation procedures before bulk importing …（項目全体） |
  | Phase 3 | Establish the interoperability, … contracts before implementation. / These are planned features, not current capabilities. |
  | 末尾 | Issue requirements and dependencies take precedence … |

- `docs/sp/ROADMAP.md` には、Issue へのリンクと、`docs/sp/objectives.md`（#112）・`docs/bd/` の関係する文書へのリンクを足す（#104「他文書やIssueへのリンクも」）。
- §7 の表は、ファイルごとの行をやめ、ディレクトリごとの役割と、作業の前に読むべき文書（既知不具合台帳、sjis差異一覧、development.md など）だけにする。「古い文書は `docs/old/` にあり、今の仕様ではない」と書く。
- §1 と §8 の docs の説明（Keep detailed specifications … in docs/ など）は、置き場所の表と食い違わないかを確かめて、必要なら直す。§6 の「Use local settings according to docs/auth-integration.md …」は、#112 で実装が消えるので `docs/old/` を指さず、参照を外す。

（エ）パスの直し方

| 参照元 | 直し方 |
| --- | --- |
| コード・sbt・設定のコメント | 新しいパスに直す |
| `AGENTS.md`、`.agents/skills/detailed-design-doc/`、`bd/`・`contributing/`・`design/`・`sp/`・`ui/` の Markdown | リンクも、文中のパスも直す |
| `old/` の Markdown | リンクだけ直す。文中のパスは当時の記録としてそのままにする |
| 存在しない `docs/移植方針_step3_ScalaJS.md` への参照 | コードのコメントからは参照を外す。文書のリンクは、リンクをやめて文字だけ残す。書かれていた内容は推測で補わない |

# 4. UI・画面項目

4.1 UI：該当なし（画面を変えない。モックの置き場所だけを変える）

4.2 画面項目：該当なし（同上）

4.3 イベント・操作：該当なし（同上）

4.4 画面状態：該当なし（同上）

# 5. 異常系

進行中の PR とのマージで追随できないとき

- 発生箇所：#109・#123 などを、本件の後でマージするとき（またはその逆）
- 発生条件：同じ文書を大きく書き換えていて、Git が名前の変更とみなさない。`AGENTS.md` §7 を両方が直している。または `docs/` 直下に新しい文書が足される
- エラー型・例外：マージの競合。または、古い場所にファイルが復活する
- 処理継続・中断：後からマージする側で、変更を新しい場所の文書に入れ、新しい文書は 1.2 の表の場所に移す
- 利用者への通知：PR に書く
- データ・システム状態への影響：なし
- 復旧方法：`git ls-files docs | grep -v '/.*/'` で `docs/` 直下にファイルが無いことを確かめ、あれば移す。7.1 のリンクの確認も、該当する PR をマージするたびにやり直す

削除した文書が後で必要になったとき

- 発生箇所：文書を探すとき
- 発生条件：削除した 9 件のどれかを読みたい
- エラー型・例外：該当なし
- 処理継続・中断：該当なし
- 利用者への通知：該当なし
- データ・システム状態への影響：なし
- 復旧方法：削除のコミットの一覧から `git show` で取り出す

# 6. 非機能要件

- 性能・スケーラビリティ：該当なし（配布物に docs は入らない）
- 可用性・信頼性：該当なし（同上）
- セキュリティ：文書を移すだけで、新しい情報は書かない。`docs/old/` に移す文書に秘匿値が無いことを、移すときに確かめる。
- 保守性・拡張性：置き場所の決め方（3.1）を `AGENTS.md` §7 に短く書き、新しい文書が `docs/` 直下に戻らないようにする。
- 互換性：GitHub 上の `develop` を指す文書の URL は切れる。転送用の空の文書は作らない。
- アクセシビリティ：該当なし
- 運用・監視：夜間タスクと昼間タスクは `docs/design/issue-<番号>-*.md` で設計書を探す。この名前と場所を変えない（7.3 Q3）。
- リソース・コスト：`docs/` は約 13 MB で、大半がスクリーンショットと保存ページ。移動では増えない。

# 7. その他

7.1 テスト観点

- 正常系
  - `docs/` 直下にファイルが無く、`docs/` の下のディレクトリが `bd`・`contributing`・`design`・`old`・`sp`・`ui` だけである。
  - `develop` にあったすべてのファイルが、移動・削除・据え置きのどれか 1 つに当たる（移動前の一覧と `git diff --name-status -M` を突き合わせる）。
- 異常系：`docs/` 配下の Markdown の相対リンクと、コード・`AGENTS.md`・スキルの中の `docs/…` のパスが、実在するファイルを指す。確認用の使い捨てのスクリプトで全件を調べる（リポジトリには足さない）。見出しへのリンク（`#…`）の行き先と、移した・消した文書を指したままの参照が無いことも見る。本書の仕分け表の「今の場所」は古いパスの確認から除き、本書のリンクは確認する。`old/` の文中のパスと、別リポジトリの文書は除く。
- 境界値：空白・全角文字を含む名前（`板top2026-10-26 203129.png`、`３ちゃんねる 新規板作成所.html`）が移せている。
- 業務ルール：`docs/sp/ROADMAP.md` と `AGENTS.md` §3 を合わせると、移す前の §3 の内容が節の単位ですべてあり、重なりが無い。
- 不変条件：移動した文書の差分が、パスとリンクだけである。Scala・JS・sbt の差分がコメントだけである。
- 状態遷移：該当なし
- データ整合性：`git log --follow` で、移した文書の以前の履歴が見える。
- 並行実行：該当なし
- 既存機能への影響
  - モックの HTML を Playwright で移動の前後に開き、読めない CSS・JS・画像が増えていない（読み込みの失敗を、HTTP 404 も含め、パスではなくどの部品かで突き合わせる）。
  - CI の全段が通る。コメントだけの変更でも、整形（scalafmt）と生成物の検査に影響しないことを確かめる。

7.2 設計上の判断

- D1 文書の名前は変えない
  - 検討事項：日本語や記号の入った名前を、英語の短い名前にそろえるか。
  - 採用案：場所だけを変え、名前は変えない。
  - 代替案：この機会に付け直す。
  - 採用理由：#104 に名前の変更の指示が無い。名前が同じなら、古い参照からでも名前で探せる。
- D2 `docs/` 直下に索引（`docs/README.md`）を作らない
  - 検討事項：ディレクトリごとの説明をどこに書くか。
  - 採用案：`AGENTS.md` §7 だけに書く。
  - 代替案：`docs/README.md` を作る。
  - 採用理由：§7 が既に文書の一覧の役をしている。同じ内容を 2 か所に置くと食い違う。`docs/design/README.md`（7.3 Q3）は、§7 に書かない機能別の一覧なので、これとは重ならない。
- D3 レビュー記録をすべて残すことはしない
  - 検討事項：#104 の「消す」と「過去ログにしたい」の使い分け。
  - 採用案：3.1 の 4 の 3 条件で分ける。
  - 代替案：すべて `old/` に移す／すべて消す。
  - 採用理由：指摘と対応だけの記録は、履歴で足りる。決定の理由や外部資料の要点を含むものは、検索で見つかる場所に残す価値がある。
- D4 リンクを調べるスクリプトや CI の段を足さない
  - 検討事項：再発を機械で防ぐか。
  - 採用案：今回は確認だけをする。
  - 代替案：CI に足す。
  - 採用理由：#104 に無い。必要なら別の Issue にする。
- D5 ROADMAP は英語のまま移す
  - 検討事項：ほかの docs は日本語なので訳すか。
  - 採用案：英語のまま、言い回しを変えずに移す。
  - 代替案：日本語に訳す。
  - 採用理由：訳すと、意味が変わっていないかの確認が要り、移動の確認と混ざる。

7.3 未決事項・確認事項

2026-12-27 のレビュー（PR #139）の暫定決定。下の質問と推奨案は経緯として残す。

| 番号 | 決定 |
| --- | --- |
| Q1 | (a) `docs/old/2026/` |
| Q2 | (a)。ただし 3.5 のとおり、消す前に読み直し、ほかに無い決定があれば写すか `old/2026/` に移す。`ui/ScalaJS移植レビュー.md` は条件つき |
| Q3 | (b) 設計書の名前と場所は変えず、`docs/design/README.md` に機能別の一覧を置く |
| Q4 | (a) #112 のマージを待つ |
| Q5 | (a) `contributing/` |
| Q6 | (a) hx4s はリンクだけ |
| Q7 | (a) `AGENTS.md` を規約の原本のままにする |
| Q8 | 旧認証の文書は、今も効く決まりが別の文書にあることを確かめてから `old/2026/` に移す。#10 の計画は続いている間 `design/` に置き、レビュー記録へリンクする |
| Q9 | `idea/` は本件では触らない |
| Q10 | (a) 3ch の `.agents/skills/` だけを直す |
| Q11 | (a) `bd/` に残す |
| Q12 | (a) 計画は `sp/ROADMAP.md` に移し、守る決まりは `AGENTS.md` に残す |

- Q1 過去の文書の置き場所
  - 質問：#104 は `./old/${年度}/` を `bd/` の下に書いている。`docs/bd/old/2026/` と `docs/old/2026/` のどちらか。
  - 選択肢：(a) `docs/old/2026/`。(b) `docs/bd/old/2026/`。
  - 推奨案と理由：(a)。移す 16 件の多くは計画やレビュー記録で、基本設計ではない。
  - 影響：移動先のパス全部。
- Q2 削除する文書
  - 質問：3.5 の削除案 9 件（UI 以外 7 件、UI 2 件）を消してよいか。
  - 選択肢：(a) 9 件とも消す。(b) 一部を残す（ファイル名を挙げてもらう）。(c) 消さずにすべて `old/2026/` に移す。
  - 推奨案と理由：(a)。写すものを写した後は 3.1 の 3 条件に当たり、履歴から取り出せる。
  - 影響：3.4 の手順 3。
- Q3 `docs/design/` の「機能ごとに整理」
  - 質問：機能ごとのディレクトリに分けるか。
  - 選択肢：(a) 今の `docs/design/issue-<番号>-<slug>.md` のまま、ファイルは動かさない。(b) (a) に加えて、機能ごとに並べた一覧 `docs/design/README.md` を置く。(c) `docs/design/<機能>/issue-<番号>-<slug>.md` に分け、夜間・昼間タスクの指示文も利用者が直す。
  - 推奨案と理由：(b)。両タスクの指示文がこの場所と名前を決めていて、進行中の PR も使っている。(c) は、指示文を直すまで設計書が見つからなくなる。一覧があれば、機能から探せる。一覧は、設計書を足す PR が 1 行ずつ足して保つ（定期タスクの指示文にもその旨が要る）。手間に見合わなければ (a) でよい。
  - 影響：`docs/design/` 全体と、定期タスクの指示文。
- Q4 実装の時期
  - 質問：#112 のマージを待つか。
  - 選択肢：(a) 待つ。(b) 認証の文書を除いて先に進める。(c) 待たずに全部進める。
  - 推奨案と理由：(a)。#112 は `docs/bd/`・`docs/sp/` を作り、`AGENTS.md` の §2・§3・§7 も直すので、先に動かすと競合する。認証の文書を過去のものとして扱う根拠も #112 にある。急ぐなら (b) で、`docs/ui/` だけを先にする。
  - 影響：着手の時期。
- Q5 既知不具合台帳の場所
  - 質問：`contributing/` でよいか。
  - 選択肢：(a) `contributing/`。(b) `bd/`。(c) GitHub Issue に移して台帳をやめる。
  - 推奨案と理由：(a)。直す人が読み書きする記録で、仕様ではない。(c) はコードのコメントの `KB-nn` の扱いを決める必要があり、本件より大きい。
  - 影響：1 ファイルと、それを参照する 9 ファイル。
- Q6 hx4s の説明
  - 質問：#104 は「こっちには書かない」とし、「`docs/hx4s/*` に持ってくるのもありか」とも書いている。どちらにするか。
  - 選択肢：(a) 3ch には書かず、`contributing/development.md`・`codegen.md`・`islands-ssr.md` の今の説明とリンクだけにする。(b) `docs/hx4s/` を作り、hx4s の文書を写す。
  - 推奨案と理由：(a)。写すと、hx4s が更新されるたびに食い違う。
  - 影響：(b) のときだけ、写す範囲と更新の方法を決める必要がある。
- Q7 `AGENTS.md` の分割
  - 質問：ロードマップのほかにも分けるか（#104「肥大化したら…ここは確認」）。
  - 選択肢：(a) §3 だけを分ける。(b) §4・§6 も `contributing/` に分ける。
  - 推奨案と理由：(a)。§4・§6 は、どの AI エージェントにも必ず読ませたい決まり。§3 と §7 が短くなるので、分けた後の長さを見て考えればよい。
  - 影響：`AGENTS.md`。
- Q8 旧認証の文書と管理画面の計画
  - 質問：`auth-phoebe-rate-limit-design.md` などの 6 件を、#112 のマージと同時に過去の文書にしてよいか。
  - 選択肢：(a) よい。(b) `docs/bd/PHOEBE.md` に必要な決定を写し終えるまで、`bd/` に残す。
  - 推奨案と理由：(a)。#112 が実装を消した時点で、今の仕様ではなくなる。管理画面の計画 `admin-spa-auth-plan.md` とそのレビュー記録は、#10 がまだ終わっていないので事情が違う。推奨は同じく `old/` だが、#10 で続けて使うなら `design/` に置く。`old/` に移しても参照はできる。#109 がこの設計書を直しているので、#109 とどちらを先にマージするかも合わせて決めてほしい。
  - 影響：認証の 6 件と管理画面の 2 件、`post-rate-limit.md` からの参照。
- Q9 `idea/`
  - 質問：`idea/README.md` には「使われなくなったが残しておいた方が良い実装・文書類を入れる場所」とある。`docs/old/` と役割が重なるが、残すか。
  - 選択肢：(a) そのまま残す。(b) 消して `docs/old/` にまとめる。(c) 実装は `idea/`、文書は `docs/old/` と分け、`idea/README.md` を直す。
  - 推奨案と理由：(c)。#104 が文書の置き場所を別に決めているので、`idea/README.md` の「文書類」を外すと、迷わない。
  - 影響：`idea/README.md` の 1 行。
- Q10 モックを作るスキル
  - 質問：モックの置き場所を機能ごとにすると、スキル `detailed-design-doc` の `docs/ui/<画面名>.html` と合わなくなる。どこまで直すか。
  - 選択肢：(a) 3ch の `.agents/skills/` だけを直す。(b) hx4s の同じスキル（hx4s の PR #19）と、利用者のアカウントのスキルも、利用者が合わせて直す。
  - 推奨案と理由：(b)。同じ内容のスキルが複数あり、片方だけ直すと、古い場所にモックが作られる。本 PR では (a) の範囲だけを直す。
  - 影響：スキルの文面。

- Q11 `現行システム仕様書.md`
  - 質問：#104 の「旧３ｃｈの仕様書き出し」はこの文書のことか。そうなら、過去の文書にしてよいか。
  - 選択肢：(a) `bd/` に置き、`docs/bd/BBS.md`（#124）などが代わりになるまで今の仕様として使う。(b) `old/2026/` に移す。その前に v6 の動きを書いた部分を別の文書へ移し、既知不具合台帳の「仕様書を直す」手順も改める。
  - 推奨案と理由：(a)。この文書は v6 の変更に合わせて直され続けていて、代わりがまだ無い。
  - 影響：1 ファイル、テストのコメント、`AGENTS.md` §7 の説明。
- Q12 `AGENTS.md` §3 に残すもの
  - 質問：コメントでは §3 を「移す」とある。作業するときに守る決まりも、すべて移すか。
  - 選択肢：(a) 計画だけを移し、決まりは 3.5（ウ）の表のとおり `AGENTS.md` に残す。(b) §3 をすべて移し、`AGENTS.md` には案内だけを書く。
  - 推奨案と理由：(a)。決まりが ROADMAP だけにあると、AI エージェントが読まずに作業しうる。
  - 影響：`AGENTS.md` §3 と `docs/sp/ROADMAP.md`。

7.4 特記事項

- 実装進捗：未着手（設計のみ）。#112 のマージ待ち。
- 実装の PR で確かめること：#109・#123 が足す文書と、#112・#124 の重なりを、その時点の `develop` で突き合わせる。最終的な移動先の対応、写した決定、モックの部品、CI。
- #104 に書かれていないが、この作業で必要になるもの：モックの相対パスの修正、存在しない文書への参照の整理。どちらも、移動とパスの直しの一部として扱う。
- `docs/ui/reference/` の保存ページには、旧サイトの投稿や jQuery など、第三者の著作物が含まれる。今の公開状態を変えないので、本件では扱いを決めない。気になる場合は別の Issue にする。
- 依存の追加は無い。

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

- 2026-12-27 AI セルフレビュー（テンプレート §8 の観点）
  - 指摘：件数（直下・`ui/`・旧認証の文書）の誤り。`develop` の全ファイルが仕分け表に 1 回ずつ出るかの突き合わせ → 訂正し、突き合わせて漏れが無いことを確かめた。
- 2026-12-27 AI サブエージェントレビュー
  - High：`現行システム仕様書.md` は v6 に合わせて直し続けている仕様で、`old/` に置くと今の仕様でないと誤解される → `bd/` に変え、Q11 を追加。
  - High：§3 の守る決まりのうち、認証の公開前に DB 設計を確定するなどの決まりが、残す一覧から漏れていた。一部を残すこと自体も、コメントの指示と違うのに確認事項にしていなかった → 一覧を表にして補い、Q12 を追加。
  - High：削除案の 2 件に、ほかに書かれていない利用者の決定がある（テスト名を日本語にする、CSS は Tailwind） → 消す前に写す表を追加。
  - Medium：`board-top-client-review.md` の仕様の表は今の仕様 → `bd/board-top.md` に写す。
  - Medium：`ba.gif` を使うのは保存ページの `background` 属性だけ → `reference/` に置き、直す属性に `background` を追加。
  - Medium：進行中の PR への影響の表に、リンク切れと `AGENTS.md` の競合が抜けていた → 訂正し、5 章に追加。
  - Medium：「文を変えずに移す」と、文の途中で分けることが両立しない → 節の切れ目で分けると明記し、テストも節の単位にした。
  - Medium：管理画面の計画は未完了の #10 のもの → Q8 に含めた。
  - Medium：設計書の一覧を作る手順と保ち方が無い → 3.4 と Q3 に追加。
  - Low：`auth-integration.md` への案内、`admin.md` の置き場所の理由、移動のコミットを分ける理由、削除で切れる参照、スキルの直す範囲 → それぞれ反映。
- 2026-12-27 利用者の詳細設計レビュー（承認。対象 `ae657162b5`）
  - 指摘：板トップの決定表の「`ThreadCommand.all` は空」は、#109 が入ると今の仕様と食い違う → 当時の決定として残し、今のコマンドの仕様へリンクする。どちらが先にマージされても確かめる。
  - 指摘：`post-rate-limit.md` が旧認証の設計書 §7・§8 に頼っている → `old/` に移す前に、今も効く決まりを写す手順を追加。
  - 指摘：リンクの確認に見出しと参照元を含め、モックは部品の単位で HTTP 404 も比べる。仕分け表の古いパスは除く → 7.1 を修正。
  - 暫定決定（Q1〜Q12）を 7.3 に記録し、管理画面の計画の置き場所と、UI の移植レビューを消す条件を直した。
