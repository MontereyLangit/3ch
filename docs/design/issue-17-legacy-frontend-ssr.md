詳細設計書：Web 版の 3chiko.html 置き換え（トップページ・read.cgi の SSR 化。過去ログ倉庫は対象外）

- 設計者：Claude（夜間タスク）
- 関連Issue：#17（本 Issue）、#31（新 UI 検討）、#12（スレッドフィード）、#7（Monazilla View 移行。PR #94 で実装済み）、#45（未使用実装の削除）、#73・#76（宣言的ルーティング・層分け）、#53（E2E）、#59（バンドルサイズ）
- 関連する機能要件・外部設計：
  - #17 本文「板topおよびMonazilla系画面は移行終わっている段階のはず。残るはトップページ, スレ, 過去ログ周り」、同コメント（2026-11-19：read.cgi の UI、配色）
  - #17 コメント（2026-12-03）「read.cgi は人力で書きたいが、一旦仮実装でも良いか」「UI は ver 06 系で」「delightly v1 時代の便利機能も付けたい」（添付 `v6.html`・`thread.js`。7.3 Q15）
  - #17 コメント（2026-12-03 07:53）「UI については考え直すので一旦止める」、同（07:56）「read.cgi：v6 スマホ版・delightly v2 系 UI と v6 PC 版のクラシックで切り替えられるようにする。スマホ・PC 関係なく。どちらを標準とするかは未定（個人的にはクラシック寄り）」（7.3 Q16）
  - #17 コメント（2026-12-03 08:32）「View や Route 周り変えたので、反映させる」（develop の PR #101「handler-owned routes・page views の分離」と PR #93「未使用コードの削除」。1.2・3.1・3.3・7.2・7.4 に反映）
  - #31 コメント（2026-11-03）「read.cgi もほぼ確定（v6 ベースでスレッドフィード流用）」
  - `docs/ui/3ch-board-thread-v2.html`（スレッド画面のモック。`page='thread'`）
  - `docs/ui/板top_書き込み欄と投稿後更新の方針.md`（書き込み欄と投稿後の更新）
  - `docs/auth-phoebe-rate-limit-design.md` §3.8「read.cgi（新 UI 化後）」
  - `docs/handler-rendering.md`、`docs/islands-ssr.md`、`docs/global-thread.md`、`docs/ドメイン移行.md`
  - AGENTS.md §3 Phase 1「Remove 3chiko.html only after all dependent routes have replacements」

# 0. 範囲の変更（2026-12-22 の利用者レビュー。本章は以降の章より優先する）

PR #100 の詳細設計レビュー（2026-12-22、対象 `440508e3c8`。保留）と #17 のコメント（2026-12-20「過去ログについては対象外とする（#72・#27 側タスク）。当面は過去ログのみ 3chiko.html」）により、範囲を次のとおり変更した。以降の章に残る過去ログ倉庫（`/{bbs}/kako/`・`/{bbs}/kako/{band}/`、`ArchivePageHandler`・`views/ArchivePageView`・`ArchiveListing`・`RemovedThreadSource`・`ArchiveIndexStore` の利用）の記述は、#72・#27 の参考として残すだけで、本 Issue の受け入れ条件ではない。

- 対象外にするもの
  - 過去ログ倉庫の 2 画面とそのルート・モック。過去ログの Web 表示は、#72・#27 が置き換えるまで現行どおり `PublicRoutes` → `LegacyFrontend` → `3chiko.html` が担う（7.3 Q13 の追加質問は「2」を採用）。
  - `3chiko.html`（静的ファイル）と `LegacyFrontend` の削除。この段階では消さない（過去ログが使い続けるため）。
- 変えないもの
  - 過去ログの URL（`/{bbs}/kako/`・`/{bbs}/kako/{band}/` 等）と、その 3chiko.html による表示。
  - `/{bbs}/kako/subject.txt`・`/{bbs}/kako/{band}/subject.txt`（`ArchiveHandler`。専用の route が先に受ける。既存どおり）。
- 本 Issue の対象（受け入れ範囲）
  - トップページ `/` と read.cgi `/test/read.cgi/{bbs}/{key}/`（範囲指定を含む）の SSR 化。
  - `PublicRoutes` から `/` と read.cgi の分岐を外す（kako の分岐と `LegacyFrontend` は残す）。
- UI の参照
  - read.cgi・板 top の UI は、利用者の PR #127（`feature/web_ui`。`docs/ui/readcgi_v6.html`、`docs/ui/board-top.html`、`docs/ui/3ch-board-feed.html`、スクリーンショット等）を参照先とし、本設計の 4 章と突き合わせる（7.3 Q18）。本設計の `docs/ui/issue-17-*` のモックは旧案として扱う。
  - 板 top のスレッドフィードは #116 の黄色系（伝統色 `#FFFFCC`）を使う（#17 コメント 2026-12-21）。板 top は本設計の範囲外で、PR #127 の側で扱う想定。
  - クラシックともう一方の UI の選択は端末の種類に依存させない。標準の UI と、サイドバーの配置は未決（7.3 Q5・Q16 を再び未決にした）。
- 実装の保留：解析（parser）だけの作業も含め、範囲と担当（どの PR が何を持つか。7.3 Q18）が確定するまで着手しない。

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - （0 章により 3・4 は対象外。過去ログは 3chiko.html のまま）現在 `public/3chiko.html`（ブラウザ側の JavaScript で dat・subject.txt を同期 XHR で取得し `innerHTML` で描画する旧 Web クライアント）が担っている次の 4 種類の画面を、板 top と同じ HonoX SSR（`c.renderPage`）に置き換える。
    1. トップページ `/`
    2. スレッド表示 `/test/read.cgi/{bbs}/{key}/`
    3. 過去ログ倉庫の一覧 `/{bbs}/kako/`
    4. 過去ログ倉庫の帯ごとのスレッド一覧 `/{bbs}/kako/{band}/`（`{band}` はスレッド番号の先頭 4 桁。旧画面・`ArchiveHandler` の「year」と同じもの）
  - 置き換えた画面（`/`・read.cgi）について `PublicRoutes` の対応分岐を外す。`public/3chiko.html` と `handler/LegacyFrontend.scala` は過去ログのために残し、この段階では削除しない（0 章）。3chiko.html の全廃は、#72・#27 が過去ログを置き換えた後になる。
- 入出力
  - 入力：HTTP GET のパス（`bbs`・`key`・`band`・表示範囲 `range`）、Cookie（ログイン状態。認証が有効な場合のみ）。
  - 出力：UTF-8 の HTML（`text/html; charset=UTF-8`）。Shift_JIS は使わない（Web 向けのため。Monazilla 向けの dat・subject.txt・bbs.cgi の応答は変更しない）。
- 業務ルール
  - スレッドの本文は Thread DO の公開データ（`getPublicData`）から取得する。専ブラ向け `/{bbs}/dat/{key}.dat` と同じデータ源とし、非表示（hidden）・削除済みで dat が空のスレッドは 404 とする。
  - 全板共通スレ（`GlobalThread.kindOf(key).isDefined`。924/900 始まり）は、どの板の URL からでも板 `924` の Thread DO を読む（`docs/global-thread.md` と `DatHandler` の現行規則）。
  - 過去ログ倉庫の一覧は R2 の `{bbs}/thread/subject.txt`、帯ごとの一覧は `{bbs}/thread/{band}/subject.txt` を読む。帯ごとの一覧からは Board DO `getRemoved()` に含まれるスレッドを除く（`ArchiveHandler.year` の現行規則）。
  - 投稿は既存の `/test/bbs.cgi` に POST する（変更しない）。read.cgi の書き込み欄は既存の `PostingFormJs` 島（`threadKey` 指定）を使う。書き込み欄に出す必要 Lv は、`docs/auth-phoebe-rate-limit-design.md` §3.8 と `PostingService` のとおりスレ設定の `BBS_PHOEBE` を板設定より優先する。
  - 旧ドメイン（`www.3chbbs.com`。`PublicRequest` と同じ判定）での表示は、`docs/ドメイン移行.md`「3chiko の旧ホスト表示では第1レス本文末尾にも案内を表示する」を維持する。すなわち dat 配信と同じく `DomainMigration.annotateDat` を適用し、`DomainMigration.key`（`0000000000`）のスレッドは移行案内の dat（`DomainMigration.dat`）を表示する。
  - read.cgi の UI 切り替え（#17 コメント 2026-12-03 07:56）：v6 スマホ版・delightly v2 系の UI と v6 PC 版のクラシック UI を、端末（スマホ・PC）に関係なく切り替えられるようにする。誰が切り替えるか（閲覧者・板設定など）、標準をどちらにするか、切り替えの手段・保存先、本 Issue の範囲に含めるかは未定（7.3 Q16）。画面の見た目（4 章）はオーナーが再検討中で、それまで 4 章は暫定とする（7.3 Q17）。
  - 板 top の未読表示との連携（PR #100 の利用者コメント）：板 top の `ThreadListIsland` は、スレッドごとの既読レス数を localStorage の `3ch:threadSeen:{板}/{key}`（全板共通スレは板を `924`）に保存し、subject.txt のレス数との差を「新着」に表示している。現在この値はスレ一覧のリンクを押したときにしか更新されず、旧 3chiko.html の read.cgi は更新しないため、スレ側で再読み込みしてレスが増えると板 top で未読のままになる。新しい read.cgi は、表示したレスのうち最大の番号で、この既読レス数を更新する（保存済みの値より大きいときだけ）。
- 制約事項
  - Monazilla 互換（dat・subject.txt・SETTING.TXT・BBSMENU・bbs.cgi の応答、Shift_JIS、Range、304）を変更しない。
  - 保存形式（DO・R2・KV）を変更しない。読み取りのみ。
  - 公開 URL（`/test/read.cgi/{bbs}/{key}/`、`/{bbs}/kako/`、`/{bbs}/kako/{band}/`、`/`）を維持する。末尾スラッシュ無しは `app/server.ts` の `appendTrailingSlash({ alwaysRedirect: true })` が既に末尾スラッシュ付きへリダイレクトしている（変更しない）。
  - 新しい依存パッケージは追加しない。
  - 公開ページにプレースホルダー（未実装機能の表示）を新たに出さない（AGENTS.md §4 Web UI）。
- 対象範囲
  - 対象：トップページと read.cgi の SSR 化、表示に必要な純粋な解析処理（dat・本文・範囲）、ルート宣言、テスト、関連ドキュメント更新。各ルート・画面をどの PR が担当するかは 7.3 Q18 で確定させる。
  - 対象外（0 章）：過去ログ倉庫の 2 画面、3chiko.html・`LegacyFrontend` の削除。
  - 対象外：
    - スレッドフィード（#12）、書き込みレス一覧（#21）、スレタイ検索（#18）。
    - モック `3ch-board-thread-v2.html` にあるクライアント側機能（スレ内検索、表示設定、返信ボタン、番号コピー、さらに古いレスの追加読み込み、おすすめスレのサイドバー）。7.3 Q4 参照。
    - 投稿後のレス追記（`板top_書き込み欄と投稿後更新の方針.md` で「未決」とされている取得方式）。
    - 管理画面（#10）、BBSMENU（#7 で完了）。

1.2 既存実装

- 関連するクラス・モジュール・関数（パスは `bbs/src/main/scala/io/_3ch/bbs/` 起点）
  - `handler/PublicRoutes.scala`：ファイルルートに一致しなかった要求の振り分け。`/`、`^/test/read\.cgi/[a-zA-Z0-9\-_]+/[0-9]{10}/$`、`^/[a-zA-Z0-9\-_]+/kako(/.*)?$`（`/subject.txt` で終わるものを除く）を `LegacyFrontend.view` に渡している。先頭に `//TODO: 3chiko.html spaをhonoxのssr化（3chiko.htmlはwebclient=3chiko場合のみ）`。
  - `handler/LegacyFrontend.scala`：`env.ASSETS.fetch("/3chiko.html")` で静的ファイルを返すだけ。
  - `app/routes/index.ts`（手書き）：`app.all('/', (c) => publicHandler(c))`。
  - `public/3chiko.html`：トップページ（リンク一覧、利用規約、削除ガイドライン等の静的 HTML）、read.cgi（dat を正規表現で解析。名前はメール欄があれば `mailto:` リンク、無ければ緑の太字。`&gt;&gt;n` を `#n` へのリンク、`https?://` を自動リンク）、板 top（v6 では板 top が先に一致するので未使用）、過去ログ倉庫の一覧・帯一覧。
  - ルート宣言の置き場所（PR #101 で変更）：`@route` は要求を受ける handler のトップレベルオブジェクトに `@JSExportTopLevel("<名前>", "server")` と並べて置く。`build.sbt` の `hx4sServerSources` は `handler/**/*.scala` を再帰的に走査する（`docs/codegen.md`）。`Main.scala` は手書きの配線（`renderShell`・`publicHandler`・`admin`・`authApi` 等）の export だけを持ち、ルートは持たない。
  - 表示の置き場所（PR #101 で変更）：ページ単位の描画は `views/`（`XxxView` と `XxxProps`。例：`views/BoardIndexView`）、複数画面で使う UI は `components/`、レイアウトは `components/layout/`（`HeaderComponent`・`FooterComponent`・`RightSidebarComponent`・`RendererShell`）に置く（`docs/handler-rendering.md`「通常画面」）。
  - 板 top の SSR：`handler/BoardHandler.index`（`@route("[bbs]/index")`、`@JSExportTopLevel("boardIndexHandler", "server")`）→ `render` → `BoardRepository.getBoardSettings/getHeadText/getMergedSubjects`・`SessionReader.fromRequest` → `views/BoardIndexView.Component(BoardIndexProps(...))`（島：`SiteHeaderJs`、`BoardDetailsJs`、`ThreadListJs`）→ `c.renderPage(element.rawElement, RenderProps)`。認証有効時のみ `Cache-Control: private, no-cache` と `Vary: Cookie`。
  - `components/PostingFormComponent.islandProps(PostingFormProps)`：`PostingFormJs` 島の props の組み立て（板 top の `BoardIndexView` が使う）。read.cgi の書き込み欄もこれを使う。
  - 旧 `components/ThreadComponent.scala`（未使用のスレッド表示部品）と `ComingSoon` は PR #93 で削除済み。右サイドバー（`RightSidebarComponent`）は「板概要・ローカルルール」（head.txt）と「板設定」だけを表示する（プレースホルダーは無くなった）。
  - `handler/monazilla/DatHandler.scala`（`@route("[bbs]/dat/[file]")` を自身で宣言）：`THREAD_DO.get(idFromName(s"$owner/$key")).getPublicData(owner, key)` を直接呼ぶ。owner は全板共通スレなら `GlobalThread.board`。旧ドメインかつ `DomainMigration.key` のときは移行案内の dat を返す。
  - `handler/monazilla/ArchiveHandler.scala`（`@route` を自身で宣言）：`years`（`[bbs]/kako/subject.txt`。エッジキャッシュ 86400 秒）と `year`（`[bbs]/kako/[year]/subject.txt`。`getRemoved()` で除外し、先頭 6 フィールドに絞る。`no-store`）。どちらも処理は private で `Response` を返す。
  - `repository/ArchiveIndexRepository.scala`：`subjectFile`、`archiveListFile`、`read(file, e): Future[Option[StoredIndex]]`。
  - `repository/ThreadRepository.scala`：`stub(board, key, e)` 等。公開データ取得の関数は無い。
  - `common/.../domain/ThreadKey.scala`（`parse`。正規の十進表記のみで、`0000000000` は受け付けない）、`common/.../domain/BoardId`（`create`。英数字 1〜16 文字）、`common/.../domain/BbsSubjects.scala`（subject.txt の解析）、`common/.../domain/SubjectText.decode`（実体参照の復元。板 top の `ThreadListIsland` がタイトルに使う）。dat の解析は common・bbs のどちらにも無い（書き出しの `DatLineFormatter` のみ）。
  - `service/posting/ports/ArchiveIndexStore`（`read(ArchiveIndexFile)`。`ArchiveIndexFile.ThreadIndex(bbs, key)` は key の先頭 4 桁で帯ごとの一覧、`BandList` は帯一覧を指す）と `ArchiveIndexRepository.store(e)`（その実装）。
  - `ThreadRepository.getSettings`（スレ設定。`BBS_PHOEBE` を含む）。
  - 板名の検証：既存の公開ルート（`PublicRequest.BoardPattern`、`PublicRoutes` の正規表現）は `[a-zA-Z0-9\-_]+` を受け付けるが、板 top（`BoardHandler`）は `BoardId.create`（英数字 1〜16 文字）を使う。
- 現状の実装・仕様
  - read.cgi は範囲指定（`l50`、`1-100`、`{n}` 等）を受け付けない。一方、`bbs-client/.../islands/AccountPostView.scala` は `/test/read.cgi/{bbs}/{key}/{resNum}` 形式のリンクを生成しており、現在 404 になる。
  - `webclient=3chiko` の切り替えは TODO コメントのみで実装は無い。
- 再利用する処理
  - `BoardId.create`、`ThreadKey.parse`、`SubjectText.decode`、`ArchiveIndexStore`、`ThreadRepository.getSettings`、`GlobalThread.kindOf/board`、`BoardRepository.getBoardSettings`、`SessionReader.fromRequest`、`ArchiveIndexRepository.read/archiveListFile`、`PublicSupport.board(e, bbs).getRemoved()`、`PublicText.respond404`、`HeaderComponent`・`FooterComponent`、`PostingFormJs` 島と `PostingFormComponent.islandProps`、`DomainMigration`。
- 変更・削除する処理
  - 追加：common の解析（`DatThread`、`PostBody`、`ReadRange`、`ArchiveListing`）、`service/reading/`、`handler/ThreadPageHandler`・`ArchivePageHandler`・`TopPageHandler`（各 handler に `@route` 計 5 件）、`views/ThreadPageView`・`ArchivePageView`・`TopPageView`、`ThreadRepository.publicDat`、旧ドメイン判定の共通関数 `DomainMigration.isOldHost(hostname)`（`PublicRequest.from` もこれを使う）。
  - 変更：`DatHandler` の Thread DO 読み出しを `ThreadRepository.publicDat` 経由にする（応答は不変）。
  - 削除：`PublicRoutes` の `/`・read.cgi の分岐、手書きの `app/routes/index.ts`（生成ルートに置き換え。7.3 Q7）。`public/3chiko.html`・`handler/LegacyFrontend.scala`・`PublicRoutes` の kako の分岐は残す（0 章）。`PublicRoutes` の TODO コメントは、過去ログの置き換えを #72・#27 で扱う旨の記述に改める（未実装機能の TODO はコードに残さない方針のため、Issue 番号だけを示す短いコメントにするか、削除して #72・#27 に記録する。実装時に利用者に確認する）。
- 既存機能への影響
  - `PublicRoutesSuite` の 3chiko.html を期待するテスト（4 件）を新しい期待値に置き換える。
  - （0 章により 3chiko.html は残すため、下のうち `scripts/ci-dev-smoke.mjs`（`/3chiko.html` は引き続き 200）と `DurableTestKit.publicDir()` は変更不要になった。`tests/generated-app.test.js`・`.gitignore` は `/` の生成ルート化で、`tests/integration/monazilla-routing.test.js` は `/` と read.cgi の判定で引き続き更新が必要。kako は引き続き 3chiko.html の目印で判定する）以前の計画では、3chiko.html の削除で次が壊れるため、同じ区切り（7.4 の 5）で直すとしていた。
    - `scripts/ci-dev-smoke.mjs`：`/3chiko.html` が 200 であることを確認している → `/` が 200 で SSR の HTML（例：`<title>[3ch] ３ちゃんねる掲示板へようこそ</title>`）を返すことの確認に置き換える。
    - `bbs/src/test/.../durable/DurableTestKit.scala`（`publicDir()`）：リポジトリルートを `public/3chiko.html` の有無で探している → `public/` に残る別のファイル（実装時に選ぶ。例：`package.json` と `public/` ディレクトリの組）で探すよう変更する。`ASSETS` のテストダブルも合わせて見直す。
    - `tests/generated-app.test.js` と `.gitignore`：`app/routes/index.ts` を手書きのファイルとして扱っている（`handWrittenRoutes` の一覧と `.gitignore` の `!/app/routes/index.ts`）。生成ルートに置き換えるときは、手書きの `app/routes/index.ts` を Git から削除し、両方の一覧から外す（#43 以降、生成ファイルは Git で追跡しないため。AGENTS.md）。CI は最後に作業ツリーに差分・未追跡ファイルが無いことを確かめるので、外し忘れると失敗する（7.3 Q7）。
    - `tests/integration/monazilla-routing.test.js`（#25 で Vitest に移行済み）：フォールバックの判定に `<!-- 3chiko.html -->` を使っている → 新しいハンドラの応答（または 404）で判定するよう更新する。
  - 専ブラ向けの応答は変えない（`DatHandler` は内部の読み出し経路のみ変更）。
  - `/` の応答が静的ファイルから SSR になるため、Workers の CPU 時間がわずかに増える（6 章）。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

- 取得
  - Thread DO（`THREAD_DO`、名前 `{owner}/{key}`）：`getPublicData(owner, key)` の `dat`（Shift_JIS 変換前の文字列）・`modifiedAt`。owner は全板共通スレなら `924`、それ以外は要求の板。
  - Thread DO：`getSettings`（スレ設定の `BBS_PHOEBE`。read.cgi の書き込み欄の必要 Lv 表示のみ。`ThreadRepository.getSettings` 経由）。
  - R2 `ch3www`：`{bbs}/SETTING.TXT`（read.cgi の板名・書き込み欄の設定。`BoardRepository.getBoardSettings` 経由。過去ログ倉庫の画面は旧画面と同じく板名に `{bbs}` を使い、SETTING.TXT を読まない）、`{bbs}/thread/subject.txt`（帯一覧）、`{bbs}/thread/{band}/subject.txt`（帯ごとのスレッド一覧）。
  - Board DO：`getRemoved()`（削除済みスレッド番号）。
  - Account 系 DO：`SessionReader.fromRequest`（認証有効時のみ。既存処理）。
- 取得条件：パスの `bbs` が `BoardId.create` に、`key` が数字 10 桁かつ `ThreadKey.parse` に、`band` が数字 4 桁に一致すること。一致しなければストレージを読まずに 404（例外：旧ドメインかつ key が `DomainMigration.key` のときは移行案内を表示）。
- 書き込み：なし。
- データ間の関連：帯ごとの一覧の各行の `key` が read.cgi の `{key}` になる。Thread DO は帯ごとの一覧に載っていない番号でも（旧データの遅延取り込みを含めて）dat を返し得る。read.cgi は一覧への掲載を条件にしない（現行 3chiko.html と同じ）。

2.2 データ型

- 既存：`BoardId`、`ThreadKey`（common）、`StoredIndex`（`ArchiveIndexRepository`）、`WorkerEnv`。
- 新規（`repository/ThreadRepository.scala` に置く）

```scala
/** Thread DO の公開データのうち画面表示に使うもの。dat は空でない */
final case class PublicThreadDat(
    dat: String,
    modifiedAt: Option[Double]
)
```

2.3 インターフェース

```scala
object ThreadRepository {
  /**
   * 公開用の dat を読む。全板共通スレは板 924 の Thread DO から読む
   *
   * - dat が空（未作成・非表示・削除済み）なら None
   * - DO 呼び出しの失敗は失敗した Future のまま返す（握りつぶさない）
   */
  def publicDat(
      board: BoardId,
      key: ThreadKey,
      env: WorkerEnv
  ): Future[Option[PublicThreadDat]]
}
```

- 帯一覧・帯ごとの一覧の取得は既存のポート `ArchiveIndexStore.read`（`ArchiveIndexFile.BandList`、`ArchiveIndexFile.ThreadIndex(bbs, band)`。key の先頭 4 桁を取る規則なので 4 桁の帯をそのまま渡せる）を使い、新しい関数は作らない。
- `getRemoved()` は既存の `PublicSupport.board(e, bbs).getRemoved()` と同じ呼び出しを新しいポート `RemovedThreadSource`（3.3）の実装から行う。
- `ThreadRepository.publicDat` は Thread DO の `getPublicData` を呼ぶ。既存の `ThreadStore.datBeforeCreation`（投稿処理用。`getDat`）は「スレ立て前の存在確認」という別の契約で、全板共通スレの読み出し先の切り替えや `modifiedAt` を持たないため流用しない。

2.4 データ整合性

- トランザクション境界：読み取りのみで、DO・R2 をまたぐ原子性は不要。帯ごとの一覧と `getRemoved()` は別々に読むため、削除直後に一瞬だけ削除済みスレが一覧に出る（または逆）可能性があるが、現行 `ArchiveHandler.year` と同じ性質であり許容する。
- 排他制御：不要（DO 側の既存の直列化に従う）。
- 不変条件：Web 画面に出すスレッドの内容は、同じ時点の `/{bbs}/dat/{key}.dat` と同じデータ源から作る。
- 冪等性：GET のみ。アプリケーションとしての副作用は無い。ただし Thread DO の `getPublicData` は、旧データ範囲（key < 1762009199）の未取り込みスレッドについて R2 から遅延取り込みし、R2 に無い場合も空の dat を保存する（`durable/Thread.scala` の既存挙動）。現在 read.cgi は静的ファイルで DO に届くのはブラウザが dat を取得したときだけだが、SSR 化後はクローラー・リンクプレビューを含むすべての GET/HEAD が DO に届く。存在しない板・番号の組でも DO のストレージが作られ得る点は `/{bbs}/dat/{key}.dat` で既に起こり得るものと同じ性質だが、到達経路が増える（7.3 Q12）。
- キャッシュとの整合性：エッジキャッシュは使わない（6 章、7.3 Q8）。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | レイヤー | 依存先 |
| --- | --- | --- | --- |
| `common/.../domain/thread/DatThread` | dat 全文を型付きのスレッドに解析する | ドメイン（純粋、JVM/JS 共通） | `PostBody` |
| `common/.../domain/thread/PostBody` | dat の本文（HTML エスケープ済み・`<br>` 区切り）を表示用トークン列に変換する | ドメイン（純粋） | なし |
| `common/.../domain/thread/ReadRange` | read.cgi の表示範囲の解析と適用 | ドメイン（純粋） | なし |
| `common/.../domain/archive/ArchiveListing` | 過去ログ倉庫の subject.txt（帯一覧・帯ごとの一覧）の解析と削除済みの除外 | ドメイン（純粋） | `ThreadKey` |
| `bbs/.../service/reading/ReadingService` | 画面ごとのデータ取得と解析の組み合わせ。結果を型で返す | サービス | `reading/ports` のポート、上記ドメイン |
| `bbs/.../service/reading/ports/*` | `ThreadDatSource`、`ArchiveIndexSource` | サービス（ポート） | なし |
| `bbs/.../repository/ReadingSources` | ポートの実装（Thread DO・R2・Board DO） | リポジトリ | `ThreadRepository`、`ArchiveIndexRepository`、`PublicSupport.board` |
| `bbs/.../handler/ThreadPageHandler`・`ArchivePageHandler`・`TopPageHandler` | パスの検証、サービス呼び出し、結果から HTTP 応答への変換（404・500・キャッシュヘッダー） | ハンドラ | サービス、`SessionReader`、`BoardRepository.getBoardSettings`、`views/*View` |
| `bbs/.../views/ThreadPageView`・`ArchivePageView`・`TopPageView` | ページ単位の SSR の表示（scalajs-react VDOM DSL）。props は同じファイルの `XxxProps`（`BoardIndexView` と同じ形） | 表示（views） | `components/layout`、`PostingFormComponent`、`IslandComponents.PostingFormJs`・`ThreadSeenJs` |

- `PublicRequest`・`PublicSupport.guard` は `PublicRoutes` 由来の補助であり、新しいハンドラは板 top（`BoardHandler`）と同じく `HonoContextFacade` を直接受ける。

3.2 データ型

```scala
package io._3ch.common.domain.thread

/** dat の 1 レス。number は 1 始まりの行番号。name・mail・date は dat の値（HTML エスケープ済み）をタグ除去・実体参照の復元をした平文 */
final case class DatPost(
    number: Int,
    name: String,
    mail: String,
    date: String,
    body: PostBody
)

/** dat 全体。title は第 1 行の第 5 フィールドを平文にしたもの。posts は空でない */
final case class DatThread(
    title: String,
    posts: Vector[DatPost]
)

/** 本文の表示用トークン */
enum BodyToken {
  /** 平文（表示時に React がエスケープする） */
  case Text(value: String)
  /** 改行（dat の `<br>`） */
  case LineBreak
  /** `>>n` のアンカー。text は表示文字列（`>>12` など） */
  case Anchor(text: String, number: Int)
  /** http/https の URL */
  case Url(href: String)
}

final case class PostBody(tokens: Vector[BodyToken])

/** read.cgi の表示範囲 */
enum ReadRange {
  case All
  /** `/{n}/` */
  case Single(number: Int)
  /** `/{from}-{to}/`、`/{from}-/`、`/-{to}/` */
  case Between(from: Int, to: Option[Int])
  /** `/l{n}/`：第 1 レスと最新 n 件 */
  case Latest(count: Int)
}
```

```scala
package io._3ch.common.domain.archive

/** 帯一覧の 1 行（`NNNN<>最初のスレッド番号`） */
final case class ArchiveBand(band: String, firstKey: String)

/** 帯ごとの一覧の 1 行（先頭 2 フィールド。key<>subject） */
final case class ArchivedThread(key: ThreadKey, title: String)
```

```scala
package io._3ch.bbs.service.reading

/** read.cgi の表示に必要なデータ */
final case class ThreadPage(
    board: BoardId,
    owner: BoardId,
    key: String,          // 表示・リンク用の 10 桁。移行案内の 0000000000 を含むため ThreadKey ではなく文字列
    thread: DatThread,
    range: ReadRange,
    visible: Vector[DatPost]
)

/** 読み取り系の画面の結果。NotFound は 404、それ以外の失敗は Future の失敗（500） */
enum ReadingResult[+A] {
  case Found(value: A)
  case NotFound
}
```

3.3 インターフェース

```scala
// bbs/.../handler/DomainMigration.scala に旧ドメイン判定を足す（PublicRequest.from もこれを使う）
// def isOldHost(hostname: String): Boolean   // == "www.3chbbs.com"

// common/.../domain/thread/DatThread.scala
object DatThread {
  /**
   * dat 全文を解析する。行は `\n` 区切りで、末尾の空行は無視する
   *
   * - フィールド（`<>` 区切り）が 4 未満の行は、番号を保ったまま「あぼーん」相当の空レス（name・date・body が空）として扱う
   * - 有効な行が 1 行も無ければ None
   */
  def parse(dat: String): Option[DatThread]
}

// common/.../domain/thread/PostBody.scala
object PostBody {
  /** dat の本文フィールド（前後の空白 1 つずつを除いたもの）をトークン列にする。詳細は 3.5 */
  def parse(escapedHtml: String): PostBody

  /** dat の name・date・title 等をタグ除去・実体参照の復元をした平文にする */
  def plain(escapedHtml: String): String
}

// common/.../domain/thread/ReadRange.scala
object ReadRange {
  /** パスの範囲部分（末尾スラッシュ無し）を解析する。形式に合わなければ None（3.5） */
  def parse(segment: String): Option[ReadRange]

  /** 範囲に含まれるレスを番号順に返す。範囲外は空 */
  def select(posts: Vector[DatPost], range: ReadRange): Vector[DatPost]
}

// common/.../domain/archive/ArchiveListing.scala
object ArchiveListing {
  /** `{bbs}/thread/subject.txt`。先頭行（更新時刻）を除き、`NNNN<>...` の形の行だけを返す */
  def bands(text: String): Vector[ArchiveBand]

  /** `{bbs}/thread/{band}/subject.txt`。先頭行を除き、key が 10 桁で removed に含まれない行だけを返す。title は PostBody.plain 済み */
  def threads(text: String, removed: Set[String]): Vector[ArchivedThread]
}

// bbs/.../service/reading/ports/ThreadDatSource.scala
trait ThreadDatSource {
  /** 公開用 dat。空なら None */
  def publicDat(board: BoardId, key: ThreadKey): Future[Option[String]]
}

// bbs/.../service/reading/ports/ThreadSettingsSource.scala
trait ThreadSettingsSource {
  /** スレ設定の BBS_PHOEBE（未設定なら None） */
  def phoebe(owner: BoardId, key: ThreadKey): Future[Option[String]]
}

// bbs/.../service/reading/ports/RemovedThreadSource.scala
trait RemovedThreadSource {
  /** 削除済みスレッド番号 */
  def removed(board: BoardId): Future[Set[String]]
}

// 帯一覧・帯ごとの一覧は既存ポート service/posting/ports/ArchiveIndexStore の read を使う

// bbs/.../repository/ReadingSources.scala（ハンドラが given として渡す）
object ReadingSources {
  /** ThreadRepository.publicDat を使う実装 */
  def threadDat(env: WorkerEnv): ThreadDatSource
  /** ThreadRepository.getSettings を使う実装 */
  def threadSettings(env: WorkerEnv): ThreadSettingsSource
  /** Board DO getRemoved() を使う実装 */
  def removedThreads(env: WorkerEnv): RemovedThreadSource
  // ArchiveIndexStore は既存の ArchiveIndexRepository.store(env) を使う
}

// bbs/.../service/reading/ReadingService.scala
object ReadingService {
  /** 全板共通スレの読み出し先の板 */
  def ownerOf(board: BoardId, key: ThreadKey): BoardId

  /** dat を取得して解析する。transform は解析前に dat へ適用する（旧ドメインでの DomainMigration.annotateDat。通常は identity） */
  def thread(board: BoardId, key: ThreadKey, range: ReadRange, transform: String => String)(using ThreadDatSource): Future[ReadingResult[ThreadPage]]

  /** 移行案内の dat（DomainMigration.dat）など、ストレージを読まずに渡された dat から ThreadPage を作る */
  def fromDat(board: BoardId, keyText: String, dat: String, range: ReadRange): ReadingResult[ThreadPage]

  /** 書き込み欄に出す必要 Lv の元になる BBS_PHOEBE。スレ設定を板設定より優先する */
  def requiredPhoebe(owner: BoardId, key: ThreadKey, boardSettings: BbsSettings)(using ThreadSettingsSource): Future[Option[String]]

  def archiveBands(board: BoardId)(using ArchiveIndexStore): Future[ReadingResult[Vector[ArchiveBand]]]

  def archiveThreads(board: BoardId, band: String)(using ArchiveIndexStore, RemovedThreadSource): Future[ReadingResult[Vector[ArchivedThread]]]
}

// bbs/.../handler/ThreadPageHandler.scala
object ThreadPageHandler {
  /** `/test/read.cgi/{bbs}/{key}/` */
  @route("test/read.cgi/[bbs]/[key]/index")
  @JSExportTopLevel("threadPageHandler", "server")
  def index(c: HonoContextFacade): js.Promise[Response]

  /** `/test/read.cgi/{bbs}/{key}/{range}/` */
  @route("test/read.cgi/[bbs]/[key]/[range]/index")
  @JSExportTopLevel("threadRangePageHandler", "server")
  def range(c: HonoContextFacade): js.Promise[Response]
}

// bbs/.../handler/ArchivePageHandler.scala
object ArchivePageHandler {
  /** `/{bbs}/kako/` */
  @route("[bbs]/kako/index")
  @JSExportTopLevel("archiveBandsPageHandler", "server")
  def bands(c: HonoContextFacade): js.Promise[Response]

  /** `/{bbs}/kako/{year}/`（パス引数名は既存の `[bbs]/kako/[year]/subject.txt` と揃えて year。値は帯） */
  @route("[bbs]/kako/[year]/index")
  @JSExportTopLevel("archiveThreadsPageHandler", "server")
  def threads(c: HonoContextFacade): js.Promise[Response]
}

// bbs/.../handler/TopPageHandler.scala
object TopPageHandler {
  /** `/` */
  @route("index")
  @JSExportTopLevel("topPageHandler", "server")
  def index(c: HonoContextFacade): js.Promise[Response]
}
```

- ルートは PR #101 以降の規則（`docs/codegen.md`・`docs/handler-rendering.md`）どおり、各 handler のオブジェクトに `@route` と `@JSExportTopLevel` を並べて宣言する（`BoardHandler.index` と同じ形）。`Main.scala` には何も足さない。export 名（上の `threadPageHandler` 等）は既存の export と重ならない名前として仮に付けたもので、実装時に生成ルートの差分を見て確定する（命名だけの変更は 7.4 に記録する）。

- 既読レス数を保存する島（新規。`bbs-client`。島の宣言は従来どおり client の `Main.scala` に集約する）

```scala
// common/src/main/scala-js/io/_3ch/common/islands/ThreadSeenProps.scala
/** ThreadSeenJs の props。board は読み出し先の板（全板共通スレは 924）、count は表示したレスの最大番号 */
trait ThreadSeenProps extends js.Object {
  val board: String
  val key: String
  val count: Int
}
object ThreadSeenProps {
  val fields: List[JsField]                                  // board・key は Str、count は Int、すべて required
  def validate(raw: js.Any): Either[String, ThreadSeenProps]
}

// bbs-client/.../islands/ThreadSeenStore.scala（ThreadListIsland から SeenPrefix と行のキーの組み立てを移す）
object ThreadSeenStore {
  /** localStorage のキー `3ch:threadSeen:{board}/{key}` */
  def storageKey(board: String, key: String): String
  /** 保存済みの既読レス数（数値として読めなければ None） */
  def read(board: String, key: String): Option[Int]
  /** count が保存済みの値より大きいときだけ保存する。localStorage が使えなければ何もしない */
  def markSeen(board: String, key: String, count: Int): Unit
}

// bbs-client/.../islands/ThreadSeenIsland.scala
/** 何も描画せず、マウント時に一度だけ ThreadSeenStore.markSeen を呼ぶ */
object ThreadSeenIsland {
  def render(props: ThreadSeenProps): VdomNode
}

// bbs-client/.../Main.scala
@islands[ThreadSeenProps]("thread-seen")
@JSExportTopLevel("ThreadSeenJs", "island-thread-seen")
def threadSeen(): IslandExport[ThreadSeenProps]
```

- `ThreadListIsland` は `ThreadSeenStore.storageKey/read` を使うよう変更する（キーの形式と保存値は変えない。既存の利用者の既読情報はそのまま使える）。スレ一覧のリンクを押したときの保存（`markSeen(key, resNum)`）は従来どおり上書きで行う。

- view と props（`views/` に置く。props は Scala の case class で SSR 専用、島には渡さない。島の props は `PostingFormComponent.islandProps` 等で組み立てる）

```scala
// bbs/.../views/ThreadPageView.scala
final case class ThreadPageProps(
    boardTitle: String,
    page: ThreadPage,
    postingForm: PostingFormProps,   // components.PostingFormProps。threadKey = key、returnPath = /test/read.cgi/{bbs}/{key}/
    session: Option[SessionView],
    authEnabled: Boolean
)
/** read.cgi（仮実装。7.3 Q15〜Q17） */
object ThreadPageView {
  final val Component: ScalaFnComponent[ThreadPageProps, ...]
}

// bbs/.../views/ArchivePageView.scala
final case class ArchiveBandsProps(board: BoardId, bands: Vector[ArchiveBand])
final case class ArchiveThreadsProps(board: BoardId, band: String, threads: Vector[ArchivedThread])
/** 過去ログ倉庫の一覧と帯ごとのスレッド一覧 */
object ArchivePageView {
  final val Bands: ScalaFnComponent[ArchiveBandsProps, ...]
  final val Threads: ScalaFnComponent[ArchiveThreadsProps, ...]
}

// bbs/.../views/TopPageView.scala
final case class TopPageProps(authEnabled: Boolean, session: Option[SessionView])
/** トップページ */
object TopPageView {
  final val Component: ScalaFnComponent[TopPageProps, ...]
}
```

3.4 関数の組み合わせ

```scala
// ReadingService.thread
def thread(board: BoardId, key: ThreadKey, range: ReadRange)(using src: ThreadDatSource): Future[ReadingResult[ThreadPage]] = {
  val owner = ownerOf(board, key)
  src.publicDat(owner, key).map { dat =>
    dat.flatMap(DatThread.parse) match {
      case None => ReadingResult.NotFound
      case Some(thread) => ReadingResult.Found(ThreadPage(board, owner, key, thread, range, ReadRange.select(thread.posts, range)))
    }
  }
}

// ThreadPageHandler（index は range = ReadRange.All、range は ReadRange.parse の None を 404）
def render(c: HonoContextFacade, rawBbs: String, rawKey: String, range: Option[ReadRange]): js.Promise[Response] = {
  val parsed = for {
    board <- BoardId.create(rawBbs).toOption
    r     <- range
  } yield (board, r)
  val oldDomain = DomainMigration.isOldHost(hostnameOf(c))
  parsed match {
    case None => notFound(path)
    // 旧ドメインの移行案内スレ（ThreadKey.parse の前に判定する。DatHandler と同じ条件）
    case Some((board, r)) if oldDomain && rawKey == DomainMigration.key =>
      renderPage(ReadingService.fromDat(board, rawKey, DomainMigration.dat(board.value), r), ...)
    case Some((board, r)) =>
      Option.when(rawKey.matches("^[0-9]{10}$"))(rawKey).flatMap(ThreadKey.parse(_).toOption) match {
        case None => notFound(path)
        case Some(key) =>
          val transform: String => String = if oldDomain then DomainMigration.annotateDat(_, board.value, rawKey) else identity
          // 以下は並行に開始する
          val owner     = ReadingService.ownerOf(board, key)
          val pageF     = ReadingService.thread(board, key, r, transform)
          val settingsF = BoardRepository.getBoardSettings(board, c.env)
          val phoebeF   = settingsF.flatMap(s => ReadingService.requiredPhoebe(owner, key, s))
          val sessionF  = SessionReader.fromRequest(c)
          for {
            page     <- pageF
            settings <- settingsF
            phoebe   <- phoebeF
            session  <- sessionF
            res      <- page match {
              case ReadingResult.NotFound => Future.successful(notFound(path))
              case ReadingResult.Found(p) => c.renderPage(ThreadPageView.Component(ThreadPageProps(...)).rawElement, RenderProps(title = p.thread.title, authModal = ...)).toFuture
            }
          } yield withCacheHeaders(res, authEnabled)   // BoardHandler と同じ
      }
  }
}

// ReadingService.archiveThreads
def archiveThreads(board: BoardId, band: String)(using store: ArchiveIndexStore, src: RemovedThreadSource) = {
  val removedF = src.removed(board)
  val indexF   = store.read(ArchiveIndexFile.ThreadIndex(board.value, band))
  for {
    removed <- removedF
    index   <- indexF
  } yield index.fold(ReadingResult.NotFound)(i => ReadingResult.Found(ArchiveListing.threads(i.value, removed)))
}
```

- `ArchivePageHandler.bands/threads`・`TopPageHandler.index` も同じ形（パス検証 → サービス → `c.renderPage` → キャッシュヘッダー）。`TopPageHandler` はストレージを読まず、`SessionReader` のみ使う（ヘッダーのログイン表示のため）。
- read.cgi の板名（`BBS_TITLE`）は板 top と同じ取得方法（`SETTING.TXT`。未設定時は `BbsSettings.defaultText` の `<DIR_NAME>＠3ch掲示板` を板名で置換したもの、取得できなければ `BoardHandler` と同じフォールバック）を使う。
- `StoredIndex` の本文フィールド名は既存の定義に従う（上の `i.value` は仮の名前）。

3.5 業務ロジック

- dat 行の分解（`DatThread.parse`）
  - `name<>mail<>date<> message <>title` の 5 フィールド。message の前後の空白 1 つずつ（Monazilla 形式の区切り）を除いて `PostBody.parse` に渡す。
  - title は第 1 行のもののみ使う。
  - 行番号はファイル中の行の順（1 始まり）。旧データ取り込み時の「あぼーん」行も 1 行として数える（番号を詰めない）。
- 本文の変換（`PostBody.parse`）。dat の本文は投稿時に `FormSanitizer` で HTML エスケープされ、改行が `<br>` になっている。旧データには他のタグが含まれ得る。
  1. `<br>`（大文字小文字・`<br/>`・`<br />` を含む）で分割し、間に `LineBreak` を入れる。dat は ` <br> ` のように前後に空白を含むことが多いため、各行の先頭・末尾の半角空白 1 つずつを除く。表示側で `white-space: pre-wrap` は使わない。
  2. 各断片から `<...>` のタグを除去する（タグの中身は捨て、表示しない）。
  3. 実体参照を既存の `SubjectText.decode` で復元する（板 top のタイトル表示と同じ規則。新しい復元処理は作らない）。
  4. 復元後の文字列から、旧 3chiko.html と同じ規則でトークンを切り出す。
     - アンカー：`>>` の直後に数字 1 桁以上（`>>([0-9]+)`）。数字が 5 桁以下で 1〜99999 のときだけ `Anchor`（`toIntOption` を使い例外にしない）。それ以外は `Text`。
     - URL：`https?://[\w!?/+\-_~;.,*&@#$%()'\[\]]+`（旧画面の正規表現と同じ文字クラス）。
     - それ以外は `Text`。
  - 表示側は `Text` を React のテキストとして出す（再エスケープされる）。`dangerouslySetInnerHTML` は使わない。
- `PostBody.plain`：上記 2・3 のみ行い、`<br>` は空白 1 つにする。name・mail・date・title・過去ログのタイトルに使う。
- 名前欄の表示：mail が空でなければ `<a href={"mailto:" + mail}>` で名前を囲む（旧画面と同じ）。href は React が属性エスケープする。mail が空なら名前を強調表示のみ。
- アンカーのリンク先：`visible` に含まれる番号なら `#{n}`、含まれなければ `/test/read.cgi/{bbs}/{key}/{n}/`。
- URL のリンク：`<a href={href} rel="nofollow ugc noopener noreferrer">`。`target` は付けない（旧画面と同じく同じタブ）。
- 範囲の解析（`ReadRange.parse`）。2ch 系 read.cgi の慣例のうち次の形だけ受け付ける（7.3 Q2）。
  - `{n}` → `Single(n)`、`{a}-{b}` → `Between(a, Some(b))`、`{a}-` → `Between(a, None)`、`-{b}` → `Between(1, Some(b))`、`l{n}` → `Latest(n)`。
  - 数値は 1〜5 桁かつ 1〜99999 の十進（桁数を先に確かめ、`toIntOption` で変換する）。`a > b` は None。それ以外の形（`n` 接尾辞、カンマ区切り等）は None（404）。
- 範囲の適用（`ReadRange.select`）：2ch 系 read.cgi の慣例に合わせ、`All` 以外のすべての形（`Single(n)`・`Between`・`Latest(n)`）で第 1 レスを常に含める（重複なし、番号順）。`All` は全件（7.3 Q2 の暫定回答「>>1 を残す」）。結果が空でも 200 とし、「該当するレスはありません」を表示する（4.4）。
- 帯一覧（`ArchiveListing.bands`）：先頭行を除き、`ArchiveHandler.years` と同じ条件（第 1 フィールドが数字 4 桁、第 2 フィールドが数字 10 桁）の行のみ。並び順はファイルの順。
- 帯ごとの一覧（`ArchiveListing.threads`）：`ArchiveHandler.year` と同じ条件（6 フィールド以上、key が 10 桁、`removed` に含まれない）。

# 4. UI・画面項目

4.1 UI

- **暫定**：#17 コメント（2026-12-03 07:53）「UI については考え直すので一旦止める」により、本章の画面の見た目は利用者の再検討待ちとする（7.3 Q17）。下のモックと図は再検討前の案として残し、再検討の結果が出たら書き直す。read.cgi の UI 切り替え（クラシック／v6 スマホ版・delightly v2 系）は 7.3 Q16。
- 画面モック（利用者の依頼で作成。PR #100、2026-12-03。再検討前の案）。下の図は構成の要約とする。
  - read.cgi：`docs/ui/issue-17-read-cgi.html`、スクリーンショット `docs/ui/issue-17-read-cgi-pc.png`（幅 1280px）・`docs/ui/issue-17-read-cgi-sp.png`（iPhone 13 相当）
  - 過去ログ倉庫の 2 画面のモックは、0 章により範囲外としたため削除した（2026-12-22）。
  - トップページ：`docs/ui/issue-17-top.html`、`docs/ui/issue-17-top-pc.png`
  - 共通の CSS：`docs/ui/issue-17-mock.css`（モック専用。実装は Tailwind で同じ見た目を作る）
  - read.cgi の構成は `docs/ui/read.cgi_UI仮_ヘッダなど2026-10-26 170814.png`（従来の read.cgi 型）と #17 コメントの配色に合わせた。その画像にある「★スマホ版★」「人気レス一覧」「画像一覧」、レスごとの (0) 表示、右端の ▼ ボタン、1000 レス到達の帯は、現在の機能に無いか未決（Q4）のため出していない。ヘッダーはモック作成時点の `SiteHeaderJs` の見た目のまま。Q9 の暫定回答により、実装ではヘッダーの下線を `#646464` の 0.5px に変更する（全画面共通）。
- 共通
  - 板 top と同じ `HeaderComponent`（`SiteHeaderJs` 島。ログイン表示）と `FooterComponent` を使う。右サイドバー（`RightSidebarComponent`）は使わない（7.3 Q5）。
  - Tailwind のクラスで書き、角丸は使わない（AGENTS.md）。全体の背景は `#fafafa`、スレッド本文の領域は `#EFEFEF`（#17 コメント）。
  - レスポンシブ：本文領域は `max-w-[960px]` の中央寄せ 1 カラム。幅 480px 以下では余白を詰める（板 top の既存の区切りに合わせる）。
  - JavaScript が無くても閲覧できる（SSR のみで本文・リンク・範囲切り替えが動く）。書き込み欄は板 top と同じく `details`/`summary` の SSR 表示で、JS 無しでもフォーム送信できる（`PostingFormJs` の既存挙動）。
- read.cgi（モック `3ch-board-thread-v2.html` のスレッド画面を、クライアント側機能を除いて SSR で再現する）

```text
┌ ヘッダー（SiteHeaderJs）──────────────────────────────┐
│ 3ちゃんねる › {板名}                         （パンくず） │
│ {スレッドタイトル}                               (h1)     │
│ {板名} · {レス数}レス                                    │
│ [■掲示板に戻る■] [全部] [1-] [101-] [201-] … [最新50]（リンク）│
├ 本文（#EFEFEF）────────────────────────────────────┤
│ 1 名前：{名前(mail があれば mailto リンク)} ：{日付・ID} │
│   {本文（改行・>>n・URL リンク）}                        │
│ 2 ...                                                    │
├─────────────────────────────────────────┤
│ ▶ レスを書き込む（details。PostingFormJs、threadKey 付き）│
├ フッター ────────────────────────────────────────┤
```

- 過去ログ倉庫の一覧

```text
３ちゃんねる 過去ログ倉庫 / {bbs}＠3ch掲示板        （旧画面と同じく板名は {bbs}）
[３ちゃんねるに戻る] [板一覧に戻る] [{bbs}＠3ch掲示板に戻る]
┌ 倉庫番号 ┬ 初スレ ┬ subject.txt ┐            （旧画面の「格納数」列は常に「-」のため出さない。7.3 Q13）
│ #{bbs}/{band}（/{bbs}/kako/{band}/ へのリンク） │ {firstKey} │ subject.txt へのリンク │
[倉庫一覧（/{bbs}/kako/subject.txt）]
問題等がありましたら運用情報板へ（旧画面と同じリンク）
```

- 帯ごとのスレッド一覧

```text
３ちゃんねる 過去ログ倉庫 ({bbs}) {band}           （<title> は旧画面と同じ「３ちゃんねる　過去ログ倉庫 ({bbs})」）
[掲示板に戻る] [板一覧に戻る] [過去ログめにゅーに戻る]
※新しいデータ形式(teriのタイプ)のスレッド
{key} {タイトル（read.cgi へのリンク）}
...
スレッド数 = {件数}
```

- トップページ：旧 3chiko.html のトップページと同じ内容（タイトル「[3ch] ３ちゃんねる掲示板へようこそ」、リンク一覧、利用規約、削除ガイドライン、投稿の心得、注意書き）を、ヘッダー・フッター付きのレイアウトで表示する。文面とリンク先は変えない（7.3 Q6）。
- コンポーネント構成

```text
ThreadPageView（views/）
  HeaderComponent / Breadcrumbs（内部関数） / ThreadActions（内部関数）
  PostList → PostItem（DatPost）→ PostBodyView（BodyToken）
  PostingFormJs（島。既存）
  ThreadSeenJs（島。新規。何も描画しない。DomainMigration の移行案内スレでは出さない）
  FooterComponent
ArchivePageView（views/。Bands / Threads の 2 コンポーネント）
TopPageView（views/。リンク一覧は VDOM、規約等の長文は信頼できる定数 HTML。7.2）
```

4.2 画面項目

［スレッドタイトル］
- 表示・入力形式：h1 テキスト。`<title>` も同じ文字列（旧画面と同じくタイトルのみ）
- データ型：String
- データ取得元・設定先：`DatThread.title`
- 表示・入力条件：常時
- 初期値：なし
- 入力制約：該当なし（表示のみ）

［板名・パンくず］
- 表示・入力形式：テキストとリンク（`/{bbs}/`）
- データ型：String
- データ取得元・設定先：`SETTING.TXT` の `BBS_TITLE`（既定値は既存どおり）
- 表示・入力条件：常時
- 初期値：`BoardRepository` の既定値
- 入力制約：該当なし

［レス数］
- 表示・入力形式：テキスト
- データ型：Int
- データ取得元・設定先：`DatThread.posts.size`
- 表示・入力条件：常時
- 初期値：なし
- 入力制約：該当なし

［表示範囲リンク（掲示板に戻る・全部・100 件ごと・最新50）］
- 表示・入力形式：リンク。「■掲示板に戻る■」「全部」、100 件ごとのリンク（表示は `1-`・`101-`・`201-` …。レス数を超えない分だけ並べる）、「最新50」
- データ型：URL
- データ取得元・設定先：`/{bbs}/`、`/test/read.cgi/{bbs}/{key}/`、`.../1-100/`・`.../101-200/` …、`.../l50/`
- 表示・入力条件：常時。現在の範囲に対応するリンクは `aria-current="page"`
- 初期値：なし
- 入力制約：該当なし

［レス（番号・名前・日付・本文）］
- 表示・入力形式：article（`id="{番号}"`）。番号、名前（mailto リンクまたは強調）、日付欄（ID・スレ主表示等を含む dat の日付フィールドそのまま）、本文
- データ型：`DatPost`
- データ取得元・設定先：`ThreadPage.visible`
- 表示・入力条件：範囲内のレスのみ
- 初期値：なし
- 入力制約：該当なし

［書き込み欄］
- 表示・入力形式：`details`/`summary`（「レスを書き込む」）内の `PostingFormJs` 島
- データ型：`PostingFormProps`（`threadKey` = key、`returnPath` = `/test/read.cgi/{bbs}/{key}/`、`bbs` = 要求の板）
- データ取得元・設定先：送信先は既存の `/test/bbs.cgi`
- 表示・入力条件：常時（書き込み可否はサーバーの投稿処理が判定する。画面で可否を判定しない）。全板共通スレ（924/900）でも同じ（★のみ書き込めるスレでもフォームは出し、拒否は bbs.cgi のエラーで返す）。未使用の `ThreadComponent`（PR #93 で削除済み）にあった「全板共通スレの名前を『３ちゃんねる運営 ★』に置き換える」処理は引き継がず、dat の名前をそのまま表示する
- 必要 Lv：`ReadingService.requiredPhoebe`（スレ設定の `BBS_PHOEBE` を優先）から `requiredLevel` を作る
- 初期値：島の既存挙動
- 入力制約：島・サーバーの既存の検証

［過去ログ倉庫の帯一覧の行］
- 表示・入力形式：表の行（倉庫番号リンク、初スレ番号、subject.txt リンク）
- データ型：`ArchiveBand`
- データ取得元・設定先：`{bbs}/thread/subject.txt`
- 表示・入力条件：常時
- 初期値：なし
- 入力制約：該当なし

［帯ごとの一覧の行・スレッド数］
- 表示・入力形式：番号とタイトルのリンク、末尾に件数
- データ型：`ArchivedThread`、Int
- データ取得元・設定先：`{bbs}/thread/{band}/subject.txt` − `getRemoved()`
- 表示・入力条件：常時
- 初期値：なし
- 入力制約：該当なし

4.3 イベント・操作

［範囲リンク・アンカー・URL の選択］
- 発生条件：リンクの選択
- 呼び出す関数・API：通常のページ遷移（GET）またはページ内リンク `#n`
- 画面への反映：SSR の新しいページ、または該当レスへのスクロール
- 画面遷移：read.cgi（範囲違い）、外部 URL

［既読レス数の更新］
- 発生条件：read.cgi の表示（`ThreadSeenJs` のマウント時。JS が無効なら何もしない）
- 呼び出す関数・API：`ThreadSeenStore.markSeen(owner, key, max(visible の番号))`
- 画面への反映：read.cgi には無し。同じブラウザの板 top は、別タブで開いていれば既存の `storage` イベントで、そうでなければ次の表示時に新着表示が更新される
- 画面遷移：なし

［書き込み］
- 発生条件：書き込み欄の送信
- 呼び出す関数・API：既存 `PostingFormJs` → `/test/bbs.cgi`
- 画面への反映：既存挙動（JS 無しは bbs.cgi の結果画面から read.cgi へ戻る。投稿後のレス追記は対象外）
- 画面遷移：既存挙動

4.4 画面状態

- 初期表示：SSR で完成した HTML を返す。クライアントでの追加取得は無い。
- データ取得中：該当なし（SSR のため）。
- 正常表示：4.1 のとおり。
- データなし：
  - スレッドが存在しない・非表示：404（`PublicText.respond404`）。
  - 範囲内にレスが無い：200 で「該当するレスはありません」と範囲リンクを表示。
  - 過去ログの subject.txt が無い：404。ファイルはあるが行が 0 件：200 で空の表（帯一覧）／「スレッド数 = 0」（帯ごと）。
- 入力・編集中：書き込み欄のみ（既存島）。
- エラー時：5 章。

# 5. 異常系

［不正なパス（板名・スレッド番号・帯・範囲）］
- 発生箇所：各ハンドラのパス検証
- 発生条件：`BoardId.create` 失敗、key が 10 桁の数字でない・`ThreadKey.parse` 失敗、band が 4 桁の数字でない、`ReadRange.parse` が None
- エラー型・例外：Option/Either の失敗（例外は使わない）
- 処理継続・中断：ストレージを読まずに中断
- 利用者への通知：404 画面（パスは HTML エスケープして表示。`BoardHandler.notFound` と同じ）
- データ・システム状態への影響：なし
- 復旧方法：正しい URL へ

［スレッドが無い・非表示・削除済み］
- 発生箇所：`ReadingService.thread`
- 発生条件：`publicDat` が None、または `DatThread.parse` が None
- エラー型・例外：`ReadingResult.NotFound`
- 処理継続・中断：中断（旧ドメインかつ `DomainMigration.key` の場合のみ移行案内を表示）
- 利用者への通知：404
- データ・システム状態への影響：なし
- 復旧方法：該当なし

［Thread DO・R2・Board DO の呼び出し失敗］
- 発生箇所：リポジトリ（ポート実装）
- 発生条件：DO の例外、R2 の障害
- エラー型・例外：失敗した Future
- 処理継続・中断：中断
- 利用者への通知：500（板 top と同じく hx4s/Hono の既定のエラー応答。内部情報は出さない）
- データ・システム状態への影響：なし（読み取りのみ）
- 復旧方法：再読み込み

［dat の一部の行が壊れている］
- 発生箇所：`DatThread.parse`
- 発生条件：フィールド数不足
- エラー型・例外：例外にしない
- 処理継続・中断：継続。その行は番号を保った空レスとして表示
- 利用者への通知：空のレス
- データ・システム状態への影響：なし
- 復旧方法：管理者が dat を修正（既存手順）

［SETTING.TXT・セッションの取得失敗］
- 発生箇所：`BoardRepository.getBoardSettings`、`SessionReader.fromRequest`
- 発生条件：既存処理の失敗時の挙動に従う（設定は既定値にフォールバックする既存挙動）
- エラー型・例外：既存
- 処理継続・中断：既存と同じ
- 利用者への通知：既存と同じ
- データ・システム状態への影響：なし
- 復旧方法：既存と同じ

# 6. 非機能要件

性能・スケーラビリティ
- read.cgi は 1 要求につき Thread DO 2 回（`getPublicData`、`getSettings`。同じ DO インスタンス）・R2（SETTING.TXT）1 回・（認証有効時）セッション読み取り。過去ログ倉庫は R2 1 回（帯ごとの一覧は Board DO `getRemoved` も 1 回）。現在の `/{bbs}/kako/subject.txt` はエッジキャッシュ（86400 秒）されるが、SSR ページはヘッダーのログイン表示を含むため共有キャッシュしない（7.3 Q8）。旧 3chiko.html はブラウザが dat を別要求で取得していたので、DO の読み取り回数は同じ。並行に開始する（3.4）。
- 大きなスレッド（1000 レス超もあり得る。自動 dat 落ちは無い方針）では HTML が大きくなる。既定は全件表示（旧画面と同じ）とし、範囲指定で軽くできるようにする（7.3 Q3）。
- 島は既読レス数の保存用の小さな島（`thread-seen`）を 1 つだけ追加する。localStorage の読み書きのみで、追加の通信は無い。クライアントバンドルの増分は PR に記録する。サーバーバンドルの増分は解析とコンポーネントのみ（#59 の観点で、ビルド後の `dist/index.js` のサイズ差を PR に記録する）。

可用性・信頼性
- 読み取りのみで、失敗時は 500。部分的な失敗（SETTING.TXT）は既存の既定値。

セキュリティ
- dat 由来の文字列はすべて「タグ除去・実体参照の復元 → React のテキストとして再エスケープ」で表示し、`dangerouslySetInnerHTML` を使わない（旧画面は `innerHTML` だった）。リンクは http/https と mailto のみ生成する。
- トップページの長文は、ソースに含まれる定数 HTML のみを生 HTML として挿入する（利用者入力を含まない）。
- 404 画面のパスは HTML エスケープする。
- 認証・認可：閲覧は公開。書き込みの認可は既存の bbs.cgi が行う。セッションはヘッダー表示にのみ使い、HTML・島の props に秘匿情報を出さない（既存 `SessionView` の範囲）。

保守性・拡張性
- 解析は common の純粋関数にし、JVM でも単体テストできる。将来のスレッドフィード（#12）・投稿後のレス追記で再利用できる。
- ポートを介すため、Phase 2 の SQLite Thread DO への移行（#72）時はポート実装の差し替えで済む。

互換性
- URL・末尾スラッシュの扱いを維持。`/{n}/` 形式（`bbs-client` の `AccountPostView` が生成）は 404 から表示可能になる。
- Monazilla 向けの応答は不変（`DatHandler` の既存テストで確認）。

アクセシビリティ
- 見出し構造（h1 = スレッドタイトル）、`lang="ja"`（既存レンダラ）、リンクのテキスト、`aria-current`。色だけに依存しない。

運用・監視
- 既存のログ方針に従い、新しいログは追加しない。

リソース・コスト
- `/` が静的配信から Worker の SSR になるため、トップページへの要求ごとに Worker の CPU 時間が加わる（ストレージ読み取りは無い）。

# 7. その他

7.1 テスト観点

- 正常系
  - `DatThread.parse`：5 フィールドの通常行、複数行、末尾改行の有無、title が第 1 行から取られる。
  - `PostBody.parse`：`<br>` の各表記、`&gt;&gt;12` → `Anchor(">>12", 12)`、URL（`&amp;` を含むクエリ）、アンカーと URL と文字列の混在、日本語。
  - `ReadRange.parse/select`：`5`、`1-100`、`50-`、`-10`、`l50`（第 1 レスを含み重複しない）、全件。
  - `ArchiveListing`：帯一覧、帯ごと（削除済みの除外、6 フィールド未満の除外）。
  - ハンドラ（`DurableTestKit`・`HandlerTestKit` を使う Scala テスト）：read.cgi の 200・タイトル・レス・アンカーのリンク先、全板共通スレを他板 URL で表示、過去ログ 2 画面、トップページ。
  - SSR・hydration：`IslandTestExports` に read.cgi の描画を追加し、`tests/board-top-hydration.test.js` と同じ方法で `PostingFormJs`・`ThreadSeenJs` が hydration エラー無しで動くことを確認する。
  - 既読レス数（jsdom）：read.cgi の表示で `3ch:threadSeen:{板}/{key}` が表示した最大番号になる。保存済みの値が大きければ変えない（`/1-10/` を見ても減らない）。全板共通スレは板が `924`。数値でない保存値・localStorage が使えない環境でも例外にならない。板 top の `ThreadListIsland` が同じキーを読み、既存の板 top のテストが変わらず成功する。
  - ルート解決：Vitest の workerd 統合テスト（`tests/integration/monazilla-routing.test.js` と同じ形）で、`/`、`/test/read.cgi/{bbs}/{key}/`、`.../l50/`、`/{bbs}/kako/`、`/{bbs}/kako/{band}/` が新しいハンドラに届き、`/{bbs}/kako/subject.txt`・`/{bbs}/kako/{band}/subject.txt`・`/{bbs}/dat/{key}.dat`・`/test/bbs.cgi`・板 top が従来どおりであること。末尾スラッシュ無しがリダイレクトされること。
- 異常系
  - 不正な板名・key（9 桁、11 桁、英字、新ドメインでの `0000000000`）・band（3 桁）・範囲（`0`、`5-3`、`abc`、`l0`、`999999`、`99999999999`）→ 404。本文の `>>99999999999` は例外にならずテキストになる。
  - dat が空・Thread DO が非表示 → 404。旧ドメインの `DomainMigration.key` → 移行案内、旧ドメインの通常スレ → 第 1 レス末尾に案内（`annotateDat`）。新ドメインでは案内が出ない。
  - スレ設定の `BBS_PHOEBE` が板設定と異なるスレで、書き込み欄の必要 Lv がスレ設定の値になる。
  - subject.txt が無い → 404。DO・R2 の失敗 → 500。
- 境界値：範囲の上限 99999、`l` の件数がレス数以上、レス 1 件のスレッド、空の本文、フィールド不足行。
- 業務ルール：XSS（本文・名前・メール・タイトルに `<script>`、`&lt;script&gt;`、`javascript:` を含む mail、`"` を含む URL）が実行可能な HTML にならない。二重エスケープ（`&amp;lt;`）が出ない。
- 不変条件：表示するレスの番号は dat の行番号と一致する。
- 状態遷移：該当なし。
- データ整合性：read.cgi の内容が同じ `getPublicData` の dat と一致する。
- 並行実行：該当なし（読み取りのみ）。
- 2026-12-22 のレビューで求められた確認（担当 PR ごとに実施する）
  - 過去ログと subject.txt のルーティング：`/{bbs}/kako/`・`/{bbs}/kako/{band}/` が引き続き 3chiko.html を返し、`/{bbs}/kako/subject.txt`・`/{bbs}/kako/{band}/subject.txt`・`/{bbs}/subject.txt`・`/{bbs}/dat/{key}.dat` が従来どおりであること（workerd の統合テスト）。
  - 板 ID：棚卸しした既存の板 ID すべてで read.cgi が 404 にならないこと（7.4 の切り替え前の確認）。
  - 範囲リンク：各範囲のリンク先と、範囲外のアンカーのリンク先。
  - 存在しないスレッド：未作成・非表示・削除済み・形式不正の番号が 404 になること。
  - モバイル・デスクトップ：UI の選択が端末の種類（User-Agent・画面幅）で変わらないこと。PC 幅・スマートフォン幅の両方で表示が崩れないこと（スクリーンショット）。
  - read.cgi の 1 表示あたりの Thread DO 呼び出し数を、切り替え前に記録すること。
- 既存機能への影響：`scripts/ci-dev-smoke.mjs`・`DurableTestKit`・`tests/generated-app.test.js`・`tests/integration/monazilla-routing.test.js` の更新（1.2）、`sbt test` 全体、`npm test`（pretest・生成物チェック含む）、`PublicRoutesSuite` の書き換え、`DatHandler` の既存テストが変わらず成功、`app/` の再生成差分の確認（手書きファイルの保全）。

7.2 設計上の判断

- 検討事項：本文の安全な表示方法
  - 採用案：dat の本文をトークン列に解析し、React のテキスト・要素として出す。
  - 代替案：dat の HTML（エスケープ済み）を `dangerouslySetInnerHTML` で出し、正規表現でリンクを足す（旧画面・#7 の投稿結果画面と同じ方式）。
  - 採用理由：旧データに想定外のタグが含まれ得るため、生 HTML の挿入は XSS の危険がある。トークン化すれば `>>n`・URL の判定を純粋関数でテストでき、#12 で再利用できる。
- 検討事項：解析処理の置き場所
  - 採用案：common の `domain/thread`・`domain/archive`。
  - 代替案：bbs の `domain/` または components 内。
  - 採用理由：プラットフォームに依存しない規則であり、将来クライアント側（投稿後の追記・#12）でも使う見込みがあるため（AGENTS.md「platform-independent rules belong in common/」）。
- 検討事項：ルーティング
  - 採用案：各 handler のオブジェクトに `@route` を宣言して生成ルートにする（`/` も含む。PR #101 以降の規則）。
  - 代替案：`PublicRoutes` の分岐から新しいハンドラを呼ぶ。
  - 採用理由：#73・#76 の宣言的ルーティングの方針（handler-owned routes）に沿い、`PublicRoutes` の手動分岐を減らす。
- 検討事項：トップページの長文
  - 採用案：リンク一覧と見出しは VDOM、規約・ガイドライン本文は現行の HTML 断片を定数として生 HTML で挿入。
  - 代替案：全文を VDOM DSL に書き直す。
  - 採用理由：約 30KB の旧式 HTML（`font`・`table` 等）を手で変換すると誤りが入りやすく、文面を変えない要件の確認が難しい。定数で利用者入力を含まないため安全性は保てる。文面の整理・再デザインは別途判断（7.3 Q6）。
- 検討事項：板 top の既読レス数の更新方法
  - 採用案：read.cgi に何も描画しない小さな島を置き、マウント時に localStorage を更新する。保存値は「表示したレスの最大番号」で、保存済みより大きいときだけ書く。
  - 代替案：(1) `PostingFormJs` 島に更新処理を足す。(2) インラインの `<script>` で書く。(3) dat の全レス数で常に上書きする。
  - 採用理由：(1) は書き込み欄と無関係な責務が混ざり、書き込み欄の props に表示範囲を渡すことになる。(2) は Scala.js・型付き props の方針（AGENTS.md）から外れ、キー形式を二重に持つ。(3) は `/l50/` 等の範囲表示で読んでいないレスまで既読にする。キー形式は `ThreadSeenStore` に一本化し、板 top と共有する。
- 検討事項：ポートの再利用
  - 採用案：過去ログの読み取りは既存の `ArchiveIndexStore` を使い、dat・スレ設定・削除済み一覧だけ小さなポートを足す。
  - 代替案：画面用にすべて新しいポートを作る／ハンドラからリポジトリを直接呼ぶ（板 top の現状）。
  - 採用理由：重複を避けつつ、サービスを DO 無しで単体テストできるようにするため。既存 `ThreadStore.datBeforeCreation` は契約が異なる（2.3）。
- 検討事項：表示の置き場所と名前
  - 採用案：ページ単位の表示を `views/ThreadPageView`・`ArchivePageView`・`TopPageView` とし、レイアウトと書き込み欄は `components/` の既存部品を使う。
  - 代替案：`components/` に `XxxComponent` として置く（PR #101 より前の形）。
  - 採用理由：PR #101 で「ページ単位は `views/`、共有 UI は `components/`」に分けられ、板 top も `views/BoardIndexView` になったため。旧 `components/ThreadComponent.scala` は PR #93 で削除済みで、置き換え・削除の作業は不要になった。

7.3 未決事項・確認事項

- Q1. 「全廃」の範囲：`PublicRoutes` の TODO にある「3chiko.html は `webclient=3chiko` の場合のみ残す」案は採らず、3chiko.html を完全に削除してよいか。
  - 選択肢：A. 完全に削除する。B. `?webclient=3chiko` のときだけ旧画面を返す。
  - 推奨：A。Issue の題名が「3chiko.html全廃」であり、`webclient` の分岐は現在どこにも実装されていない。B は旧クライアントの保守（inline script・同期 XHR）を残すことになる。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：最終的に 3chiko.html を全廃する。`webclient=3chiko` の恒久的な fallback は不要。ただし新しいページの動作確認と切り替えが終わるまで 3chiko.html は消さない（7.4 の 5 の前提条件に反映）。
  - 暫定方針の更新（利用者レビュー、PR #100、2026-12-22）：3chiko.html は過去ログのために残し、この段階では削除しない。全廃は #72・#27 が過去ログを置き換えた後。
- Q2. read.cgi の範囲指定の受け付け：
  - 選択肢：A. 範囲指定を受け付けない（旧画面と同じ。全件のみ）。B. 3.5 の 5 形式（`{n}`、`{a}-{b}`、`{a}-`、`-{b}`、`l{n}`）を受け付ける。C. B に加えて `n` 接尾辞（第 1 レスを除く）なども受け付ける。
  - 推奨：B。`bbs-client` の `AccountPostView` が既に `/{n}` 形式のリンクを生成しており現在 404 になっていること、モックの「最新50」を JS 無しで実現できること、大きなスレッドの負荷を下げられること。C は使われている根拠が無い。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：`{n}`・`{a}-{b}`・`{a}-`・`-{b}`・`l{n}` を受け付け、>>1 を残す（B）。→ 「>>1 を残す」を `{n}` を含むすべての範囲指定に適用する（3.5 を変更。2ch の read.cgi で `/{n}` も第 1 レスを表示するのと同じ）。
- Q3. 既定の表示件数：
  - 選択肢：A. 全件（旧画面と同じ）。B. 第 1 レス＋最新 50 件などに制限する（モックは最新 30 件＋追加読み込み）。
  - 推奨：A。追加読み込みは JS の島が必要で本 Issue の範囲外。範囲リンクで軽い表示に切り替えられる。B は #12（スレッドフィード流用）の検討と合わせて決めるのがよい。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：暫定の既定は全レス表示（A）。長大スレ対策・仮想化は別設計とする。
- Q15. #17 コメント（2026-12-03）への対応：
  - 「read.cgi は人力で書きたいが、一旦仮実装でも良いか」→ 本設計の read.cgi は**仮実装**とする。人が書き直しやすいよう、表示（`views/ThreadPageView`）は 1 ファイルにまとめ、解析（`DatThread`・`PostBody`・`ReadRange`）・取得（`ReadingService`）・ルートとは分ける。書き直すときは表示だけ差し替えればよく、3chiko.html の削除（7.4 の 5）は read.cgi の UI の完成を待たずに進められる（ただし UI の方向性の決定（Q16・Q17）の後に行う）。
  - 「UI は ver 06 系で」「delightly v1 時代の便利機能も付けたい」→ 添付の `v6.html`・`thread.js` は、夜間タスクの実行環境から取得できなかった（GitHub の添付ファイル URL への接続が拒否された）。このため、本設計の UI（4.1）は暫定として `3ch-board-thread-v2.html` を参照したままにしている。
  - 質問：
    - (a) 添付の 2 ファイルを `docs/ui/`（例：`docs/ui/read-cgi-v6.html`、`docs/ui/delightly-v1-thread.js`）にコミットしてもらえるか。次回の実行でそれを読み、4.1 と Q4・Q10 を書き直す。
    - (b) delightly v1 の便利機能は、仮実装の read.cgi に含めるか、別 Issue（read.cgi の本実装）に分けるか。
  - 利用者の回答（PR #100、2026-12-03）：「画面 UI について、新 UI のモック HTML とそのスクリーンショットを docs/ui に置く」、続けて「create the mock HTML and screenshots」。→ AI がモックとスクリーンショットを作成し、4.1 に追加した（`docs/ui/issue-17-*`）。添付の `v6.html`・`thread.js` は引き続き取得できていないため、それらとの違いがあれば指摘してほしい。
  - 推奨：(a) コミットしてもらう。(b) 仮実装には含めず、本実装の Issue に分ける。便利機能の多くはクライアント側の処理（新しい島）が必要と考えられ、人が書き直す予定の UI に先に機能を足すと手戻りになるため。仮実装は SSR だけで閲覧・書き込みできる範囲に留める。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：read.cgi の UI は人が再設計する前提。delightly v1 の便利機能は別 Issue とする。添付は未確認のため、モックを最終仕様としない。
- Q4. モックのクライアント側機能（スレ内検索、表示設定、返信・番号コピー、さらに古いレス、おすすめサイドバー、1000 レス到達の注意）：
  - 推奨：本 Issue では実装しない（新しい島とバンドル増を伴うため）。必要なら別 Issue に分ける。1000 レス到達の注意は書き込み可否の方針（自動 dat 落ち無し）と関わるため、文言を決めてから追加する。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：検索・返信 UI・画像／人気レス・追加読み込み等の追加機能は後続とする。既存の未読管理（`ThreadSeenStore` と最高閲覧レス番号）と基本の投稿機能は、本 Issue の互換要件として維持する（1.1・4.3 のとおり）。
- Q5. 右サイドバー：
  - 推奨：read.cgi・過去ログ・トップページでは使わない。PR #93 でプレースホルダー（「新着レス一覧」）は無くなったが、現在の右サイドバーは板 top 用の内容（head.txt の板概要・ローカルルールと板設定）で、read.cgi で使うには head.txt の読み出しが増える。旧 read.cgi にも無い。必要なら UI の再検討（Q17）の中で決めてほしい。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：右サイドバーは使わない。
  - 暫定方針の更新（利用者レビュー、PR #100、2026-12-22）：サイドバーの配置は未決に戻す（PR #127 の参照には左のメニューと右のサイドバーがある）。
- Q6. トップページの内容：
  - 選択肢：A. 旧画面の文面・リンクをそのまま移す（リンク先 `https://www.3ch.io/html/...` 等も変えない）。B. 新しいポータル（板一覧・新着スレ等）にする。
  - 推奨：A。Issue にトップページの新しい内容の指定が無い。リンク先の一部（`/html/` 配下）がこの Worker で配信されていない可能性があるが、変更は別途判断とし、実装時に存在を確認して PR に記録する。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：トップページは現行の内容を移植する（A）。
- Q7. `/` のルーティング：手書きの `app/routes/index.ts`（`app.all('/')`）を削除し、`@route("index")` の生成ルートに置き換えてよいか。
  - 推奨：置き換える。生成ルートは GET のみになるが、`/` への GET 以外は現在も 3chiko.html を返しているだけで、置き換え後は `app.all("*")` → `PublicRoutes` の 404 になる。手書きファイルの削除は生成マーカーを確認して行う（AGENTS.md）。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：現行 hx4s の handler-owned route・`views/` の構成と生成される index ルートを使い、最新の develop に追従する。
- Q8. キャッシュ（Q16 (a) で Cookie による UI 切り替えを選んだ場合は、認証の有無にかかわらず `Vary: Cookie` を付けるよう変わる）：
  - 推奨：板 top と同じ（認証有効時のみ `private, no-cache` と `Vary: Cookie`、それ以外はヘッダー無し）。エッジキャッシュ（`s-maxage`）は、ログイン表示と書き込み直後の反映に影響するため本 Issue では入れない。性能改善は #14・#59 で扱う。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：板 top と同様のキャッシュ方針とし、初期はエッジキャッシュを入れない。
- Q9. 配色：#17 コメントの「ヘッダーの赤系の下線を `#646464` の 0.5px にする」は全画面共通の `HeaderComponent` の変更になる。また「（スレの背景を）角丸くして囲う？」は AGENTS.md の角丸を使わない方針と異なる。
  - 推奨：本 Issue では背景色（全体 `#fafafa`、スレッド本文 `#EFEFEF`）のみ反映し、角丸は使わない。ヘッダーの下線は全画面に影響するため、承認があれば本 Issue で変更する（承認が無ければ変更しない）。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：全体 `#fafafa`、スレ領域 `#EFEFEF`、暫定で角丸なし、ヘッダーの下線は `#646464` の 0.5px（#17 の既存の指示）。→ ヘッダーの下線の変更（`SiteHeaderJs`。全画面に影響）を本 Issue の範囲に含める（4.1 に反映）。
- Q10. read.cgi の UI の参照先：#17 コメントは「全体的に操作性を delightly v2 のスマホ版（や専ブラ）に寄せる？」「UI は（hayabusa4.3chan.jp の）read.cgi に合わせる」、#12 コメントは「スレッドフィード UI は `3ch-board-thread-v2.html` のとおり」、#31 は「スレッドフィード流用」としている。
  - 推奨：レスの行の構成（番号・名前・日付の 1 行目、本文）は従来の read.cgi に合わせ、余白・文字サイズ・範囲リンクの配置はモックに合わせる（4.1 の図）。細部は実装後のスクリーンショットで確認する。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：v6 PC 版のクラシック read.cgi を暫定の参考とする。既存のモック（`docs/ui/issue-17-*`）は旧案として残す。
- Q2 補足（範囲の意味）：`{a}-{b}`・`{a}-`・`-{b}`・`l{n}` では第 1 レスを常に含め（2ch の慣例。除外する `n` 接尾辞は受け付けない）、`{n}` は第 n レスのみとする案を推奨する。
- Q11. `wrangler.jsonc` の `assets`（`binding: "ASSETS"`、`html_handling: "none"`）：
  - 推奨：静的ファイル（`/static/*`）の配信に必要なため `assets` は残し、3chiko.html に関するコメントのみ更新する。`ASSETS` binding・`Fetcher` 型・`html_handling` の整理は、他に使っていないことを確認したうえで別 Issue とする（設定変更を本 Issue に混ぜない）。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：`assets` binding は変更不要。コメントのみ更新する。

- Q12. SSR 化で Thread DO への到達経路が増える（2.4）：存在しない板・番号の組への GET でも Thread DO が作られ、旧データ範囲では空の dat が保存され得る。
  - 選択肢：A. 現状の dat 配信と同じ性質として受け入れる。B. read.cgi では先に板の存在（SETTING.TXT や BBSMENU）を確認してから DO を読む。C. Thread DO の遅延取り込みで、R2 に無い場合は保存しないよう変える。
  - 推奨：A（本 Issue では保存形式・DO の挙動を変えない）。B は R2 の読み取りが増え、板の存在の定義も決まっていない。C は DO の挙動変更のため別 Issue とする。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：クローラーの負荷は無条件には許容しない。DO へのアクセス数・負荷の計測と、robots・キャッシュの方針をリリース前に確認する。新しい DB 設計（#72）との整合は人間がレビューする。→ 7.4 にリリース前の確認項目として追加した。
- Q13. 過去ログ倉庫の旧画面との差：「格納数」列（旧画面では常に「-」）を出さない。旧画面の「旧倉庫。No2（index3.html）」「999999999 以前（index9.html）」のリンクは、現在どちらも 3chiko.html の 404 表示になるため出さない。「※新しいデータ形式(teriのタイプ)のスレッド」の注記は残す。
  - 推奨：上記のとおり。旧リンクの復活が必要なら別途指定してほしい。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：「格納数」列と、リンク切れの index3／index9 へのリンクは廃止してよい。既存の有効な URL は維持する。
  - 暫定方針の更新（利用者レビュー、PR #100、2026-12-22）：過去ログ倉庫は本 Issue の対象外（0 章）。追加質問の (2) を採用し、#72・#27 が置き換えるまで過去ログの URL と 3chiko.html を残す。
- Q14. 板名の検証：新しいハンドラは板 top と同じ `BoardId.create`（英数字 1〜16 文字）を使うため、現在の read.cgi・過去ログの正規表現（`[a-zA-Z0-9\-_]+`）より厳しい。`-`・`_` を含む、または 17 文字以上の板名があると、dat は読めるのに read.cgi・過去ログが 404 になる。
  - 推奨：板 top と揃えて `BoardId.create` を使う（そのような板があれば板 top も既に 404 のため）。実装時に確認できる範囲で確認し、PR に記録する。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：`BoardId.create` を使う。ただし既存の板 ID を棚卸しし、既存の有効な URL を壊さない。→ 7.4 に、切り替え前の板 ID の棚卸しを追加した。`BoardId.create` に合わない板が見つかった場合は、その扱いを確認事項として挙げてから進める。
- Q16. read.cgi の UI 切り替え（#17 コメント 2026-12-03 07:56「v6 スマホ版・delightly v2 系 UI と v6 PC 版のクラシックで切り替えられるようにする。スマホ PC 関係なく。どちらを標準とするかは未定」）：
  - 質問 (0) 「v6 スマホ版・delightly v2 系 UI」は 1 つの UI か（v6 スマホ版を delightly v2 系に寄せたもの）、別々の 2 つか。本設計は 1 つ（クラシックと合わせて 2 種類）と仮定している。
  - 質問 (a) 誰が・どう切り替えるか（手段と保存先）：
    - 選択肢：A. 閲覧者が選び、Cookie（UI 種別だけを持つ値）に保存して、サーバーが SSR で選んだ UI を描く。B. 閲覧者が選び、localStorage に保存して、クライアントの島が描き替える。C. 閲覧者が URL のクエリ（`?ui=...`）で指定する（保存しない）。D. 板ごとの標準を板設定（SETTING.TXT）で決め、A〜C のいずれかで閲覧者が上書きする。
    - 推奨：A（標準を板ごとに変える必要があれば D と A の組み合わせ）。JS 無しでも選んだ UI で表示でき、B のような描画後の切り替わり（ちらつき・hydration の不一致）が無い。C は範囲リンクやアンカーのたびにクエリを引き継ぐ必要がある。ただし A では応答が Cookie で変わるため、認証の有無にかかわらず `Vary: Cookie` が必要になり、将来 read.cgi にエッジキャッシュを入れにくくなる（#14・#59 に関係。Q8）。
    - 実装の形（A または B を選んだ場合）：UI 種別は型（例：`enum ReadUi { case Classic, Modern }`）にし、handler で Cookie 等から一度だけ解釈して（読めなければ標準の値。純粋関数）、パターンマッチで view を選ぶ。view に文字列のフラグは渡さない。両 UI とも `ThreadPage` と解析処理を共有し、`ThreadSeenJs`・`PostingFormJs` の props は UI によらず同じにする。A ではクライアント側で Cookie を読み直して描き替えない（hydration の不一致を避ける）。
  - 質問 (b) 標準の UI：クラシックと v6 スマホ版・delightly v2 系のどちらにするか（利用者の意向は「クラシック寄り」）。
    - 推奨：決まるまではクラシックを標準として設計する（利用者の意向に合わせる）。
  - 質問 (c) 本 Issue の範囲：切り替えと v6 スマホ版・delightly v2 系 UI を本 Issue（3chiko.html の全廃）に含めるか、別 Issue に分けるか。
    - 推奨：別 Issue に分ける。本 Issue はクラシック UI 1 種類の仮実装で 3chiko.html を置き換え、切り替えと 2 つ目の UI は、UI の再検討（Q17）と delightly v1 の便利機能（Q15 (b)）と合わせて read.cgi 本実装の Issue で扱う。解析（`DatThread`・`PostBody`・`ReadRange`）と取得（`ReadingService`）は UI に依存しないので、そのまま両方の UI で使える。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：UI はクラシックと v6 スマホ版／delightly v2 系の 2 種類。端末の種類に関係なく利用者が選ぶ。暫定の標準はクラシック。選択は Cookie に保存して SSR で描き分け、`Vary: Cookie` 等でキャッシュとの整合性を確保する。切り替えの UI は別 Issue。→ 本 Issue ではクラシック 1 種類を実装する。2 つ目の UI・Cookie による選択・切り替え UI は別 Issue で扱い、本 Issue では UI 種別の型や Cookie の読み取りを先に作らない（AGENTS.md の未使用コードの禁止）。解析・取得・`ThreadSeenJs`・`PostingFormJs` は UI に依存しない形のままにして、2 つ目の UI でもそのまま使えるようにする。
  - 暫定方針の更新（利用者レビュー、PR #100、2026-12-22）：UI の選択は端末の種類に依存させない。標準の UI は未決に戻す。
- Q17. UI の再検討中（#17 コメント 2026-12-03 07:53「一旦止める」）の進め方：
  - 選択肢：A. UI が決まるまで本 Issue 全体を止める。B. UI に依存しない部分（7.4 の 1：common の解析と単体テスト、7.4 の 2 のうちポート・リポジトリ・サービス）だけ先に承認・実装し、画面（views）・ルート・3chiko.html の削除は UI の決定後にする。C. 4 章の暫定 UI のまま全体を承認する。
  - 推奨：B。UI の決定を待つあいだも手戻りの無い部分を進められる。どちらに決まっても使う処理で、見た目を含まない。ただし「一旦止める」が Issue 全体の停止の意味であれば A とし、回答があるまで何も実装しない。
  - 暫定回答（利用者、PR #100、2026-12-16。実装開始の指示ではない）：UI に依存しない解析・ポート・リポジトリ・サービスは、先行できる単位として設計上分割する（B の分割）。ただし現在の保留は解除されておらず、実装は人間の明示的な承認の後。#72・#112 のデータ・認証の変更にも追従する。→ 7.4 に反映した。
  - 暫定方針の更新（利用者レビュー、PR #100、2026-12-22）：解析だけの作業も含め、範囲と担当（Q18）が確定するまで実装を保留する。
- Q18. 担当 PR の確定（2026-12-22 のレビュー「Map each route and view to one PR」「Keep the requested implementation pause ... until scope and ownership are confirmed」）：PR #127（利用者。`feature/web_ui`「read.cgi の新 UI 化＋板 top UI 変更」。2026-12-22 時点で `docs/ui/` の参照資料のみ）と本 PR #100 で、read.cgi のルート・画面・データ取得のどれをどちらが持つか。
  - 選択肢：A. #100 はトップページのみ。read.cgi はルート・画面・解析・サービス・既読レス数・書き込み欄まで #127 が持つ（本設計の 1〜3 章の read.cgi 部分は #127 の参考資料）。B. #100 が read.cgi のルート・解析・サービスと、#127 の参照に合わせた暫定のクラシック画面まで持ち、#127 は 2 つ目の UI と板 top を持つ。
  - 推奨：A。利用者は read.cgi を人が書く意向（Q15）で、#127 の題名も read.cgi の新 UI 化である。B では同じ read.cgi の画面を 2 つの PR が順に書き換えることになる。また、解析・サービスは使う画面と同じ PR に入れないと、使われないコードを先に入れることになる（AGENTS.md）。A の場合、本 PR #100 はトップページ（`/`）の置き換えと、その設計の記録になる。
  - 表：7.4「ルート・画面と担当 PR の対応」。


7.4 特記事項

- 実装は次の単位で分割し、それぞれビルド・テストを通してから push する。
  1. common の解析（`DatThread`、`PostBody`、`ReadRange`、`ArchiveListing`）と単体テスト
  2. read.cgi（ポート・リポジトリ・サービス・ハンドラ（`@route` を含む）・`views/ThreadPageView`、`DatHandler` の読み出し共通化、既読レス数の島と `ThreadSeenStore` の抽出、hydration テスト）
  3. ~~過去ログ倉庫の 2 画面~~（0 章により対象外。#72・#27）
  4. トップページ（`/` の生成ルート化）
  5. （前提：2・4 の新しいページの動作確認と切り替えが終わっていること。7.3 Q1）`PublicRoutes` の `/`・read.cgi の分岐の削除（3chiko.html・`LegacyFrontend`・kako の分岐は残す。0 章）と、`PublicRoutesSuite`・`scripts/ci-dev-smoke.mjs`・`DurableTestKit.publicDir()`・`tests/generated-app.test.js`・`tests/integration/monazilla-routing.test.js` の更新、ドキュメント更新（AGENTS.md のレイアウト表と §3 の記述、`docs/handler-rendering.md`、`docs/global-thread.md`、`docs/現行システム仕様書.md` の注記、`wrangler.jsonc` のコメント）
- 切り替え（新しいページの公開）前に確認すること（7.3 Q12・Q14 の暫定回答）：
  - 既存の板 ID の棚卸し：BBSMENU の生成元の板一覧と R2 上の板を確認し、`BoardId.create`（英数字 1〜16 文字）に合わない板が無いこと。あれば、その板の read.cgi・過去ログの URL を壊さない扱いを確認事項として挙げる。
  - クローラーの負荷：wrangler dev またはステージングで read.cgi の 1 表示あたりの DO 呼び出し数（`getPublicData`・`getSettings`）を計測し、PR に記録する。robots.txt とキャッシュの方針は、計測結果を添えて利用者が判断する（本 Issue では robots.txt・キャッシュの設定を独自に追加しない）。
  - 新しい DB 設計（#72）との整合は人間のレビューに委ねる。
- 依存：PR #112（PHOEBE 周り。未マージ）は `PostingFormIsland`・`SiteHeaderIsland`・`HeaderComponent`・PHOEBE の扱いを変更する。マージ後に、書き込み欄の props・必要 Lv（`requiredPhoebe`）・ヘッダーの変更（Q9）を再確認して設計を更新する。
- ルート・画面と担当 PR の対応（2026-12-22 のレビュー「Map each route and view to one PR」。案。7.3 Q18 で確定する）

| ルート・画面・部品 | 担当 PR（案 A） | 担当 PR（案 B） | 備考 |
| --- | --- | --- | --- |
| `/`（`TopPageHandler`・`views/TopPageView`・生成 index ルート、`PublicRoutes` の `/` の分岐の削除） | #100 | #100 | ストレージを読まない。#72・#112 に依存しない |
| `/test/read.cgi/{bbs}/{key}/`・`/{range}/`（handler・`@route`） | #127 | #100 | 画面と同じ PR に置く（ルートだけ先に入れると描く画面が無い） |
| read.cgi の画面（クラシック。`views/ThreadPageView`） | #127 | #100（暫定。#127 の参照に合わせる） | 利用者は read.cgi を人が書く意向（Q15） |
| read.cgi の 2 つ目の UI と選択（Cookie・SSR・`Vary: Cookie`） | 別 Issue（Q16） | 別 Issue（Q16） | 切り替え UI は別 Issue |
| dat・本文・範囲の解析（`DatThread`・`PostBody`・`ReadRange`）、`ReadingService`・ポート・`ThreadRepository.publicDat`、`DatHandler` の読み出し共通化 | #127（read.cgi と同時） | #100 | 使う画面と同じ PR に入れる（使われないコードを先に入れない。AGENTS.md） |
| 既読レス数（`ThreadSeenJs`・`ThreadSeenStore`） | #127 | #100 | read.cgi の画面と同じ PR |
| read.cgi の書き込み欄（`PostingFormJs`、必要 Lv） | #127（#112 の後） | #100（#112 の後） | #112 の取り込み後に互換を確認 |
| ヘッダーの下線（Q9） | #127 | #100 | #112 の後 |
| 板 top・板 top のスレッドフィード（#116 の黄色） | #127 | #127 | 本設計の範囲外 |
| 過去ログ倉庫の Web 画面 | #72・#27 | #72・#27 | それまで 3chiko.html。本 Issue の範囲外 |
| `/{bbs}/kako/subject.txt` 等 | 変更なし | 変更なし | 既存の `ArchiveHandler` |

- 次回レビュー用：クラシック版で先行する範囲と、#72・#112 に追従が必要な箇所（PR #100 の利用者レビュー 2026-12-19 の依頼。実装の保留は解除しない）
  - #72 は人間が設計・移行を担当する Issue のため、ここでは本設計のどこが #72 の決定に依存するかを挙げるだけで、#72 の設計そのものは行わない。
  - #112（PHOEBE 周り）は 2026-12-19 時点で未マージ。変更ファイルに `PostingFormIsland`・`PostingSubmit`・`SiteHeaderIsland`・`HeaderComponent`・`PostingFormComponent`・`ThreadRepository`・`ThreadSettingsCodec`・`durable/Thread.scala`・`SessionReader`・`PostingContext` を含む。
  - (A) #72・#112 に依存せず、クラシック版で先行できるもの
    - common の解析（`DatThread`・`PostBody`・`ReadRange`・`ArchiveListing`）。入力は dat と subject.txt の形式で、#72 は Monazilla 互換の dat 出力を維持する方針のため、保存方式が変わっても入力の形は変わらない。
    - `ReadingService` とポートの型（`ThreadDatSource`・`RemovedThreadSource`。ポートの実装は (C) を参照）。
    - read.cgi のクラシック版の表示（`views/ThreadPageView`）のうち、レス一覧・範囲リンク・アンカー・URL のリンク・パンくず・404。
    - 既読レス数の島（`ThreadSeenJs`・`ThreadSeenStore`）。localStorage のみで、サーバーの保存形式に依存しない。
    - トップページ（ストレージを読まない）。
    - ルート（`test/read.cgi/[bbs]/[key]/index`・`[range]/index`、`index`）。
  - (B) #112 のマージ後に合わせるもの
    - read.cgi の書き込み欄（`PostingFormJs` の props、必要 Lv の `requiredPhoebe`、`SessionReader` の使い方）。#112 が `PostingFormIsland`・`PostingFormComponent`・PHOEBE の規則（`PhoebeCapRules` 等）・スレ設定の codec を変えるため、#112 の後の形に合わせる。書き込み欄は互換要件（Q4）なので、read.cgi の公開は #112 の取り込み後とする。
    - スレ設定の読み出し（`ThreadSettingsSource` の実装。`ThreadRepository.getSettings`・`ThreadSettingsCodec` が #112 で変わる）。
    - ヘッダーの下線の変更（Q9）。#112 が `SiteHeaderIsland`・`HeaderComponent` を変えるため、競合を避けて #112 の後に行う。
  - (C) #72 の決定に合わせるもの（#72 の人間の設計・レビュー待ち）
    - ポートの実装の差し替え：`ThreadDatSource`（現行 Thread DO の `getPublicData` → ThreadV2）、`ThreadSettingsSource`（ThreadV2 のスレ状態）、`RemovedThreadSource`（Board DO の `getRemoved` → BoardIndexV2）。サービス・表示はポートの型を通すので、実装の差し替えで済む想定。ThreadV2 がレスを構造化して返す場合に dat を経由するかどうかは #72 側の判断とする。
    - Q12 の遅延取り込み（存在しない番号への GET で空の dat が保存され得る）と、read.cgi の 1 表示あたりの DO 呼び出し数の計測。ThreadV2 で挙動と呼び出し数が変わるため、計測は切り替えの時点の実装で行う。
    - **過去ログ倉庫の URL（要確認）**：#72 は `/{bbs}/kako/` を Web の過去ログの入口、`/{bbs}/kako/YYYY/MM/DD/` を日ごとのフィード、`/{bbs}/kako/threads/` を全スレッド一覧とし、旧 `/{bbs}/kako/subject.txt`・`/{bbs}/kako/{prefix}/subject.txt` を残す方針としている。本設計の `/{bbs}/kako/{band}/`（band はスレッド番号の先頭 4 桁）は `/{bbs}/kako/YYYY/` と同じ 4 桁の位置を使うため、意味が衝突する（例：`1763` は帯、`2026` は年）。また `/{bbs}/kako/` の内容（帯一覧か、#72 の入口か）も #72 の決定に依存する。
      - 質問：過去ログ倉庫の 2 画面は、(1) 旧画面と同じ内容の暫定版として本 Issue で置き換え、#72 で入口・URL を作り直す、(2) #72 の `/kako/` の設計が決まるまで 3chiko.html の過去ログ表示を残し、本 Issue の 3chiko.html 削除をその後にする、のどちらにするか。
      - 推奨：(2)。(1) では、#72 の URL 体系と衝突する `/{bbs}/kako/{band}/` を新たに公開し、後で互換のために残すことになる。(2) では read.cgi とトップページは先に置き換え、過去ログの 2 画面だけ 3chiko.html に残せる（`PublicRoutes` の kako の分岐を残す）。
    - 仮想板（タグ）経由の read.cgi の URL（#72 の `virtual_thread_aliases`）は本設計の範囲外とし、物理的な板・スレッド番号の URL だけを扱う。
  - 先行する順序の案（承認後。保留中は着手しない）：(A) の common の解析・サービス → トップページ → #112 の取り込み後に read.cgi（(B) を含む） → 過去ログ倉庫は上の質問の回答による → 3chiko.html の削除（7.3 Q1 の前提条件と、切り替え前の確認の後）。
- 専ブラの実機確認は不要（Monazilla 向け応答を変更しないため）。Web 画面は wrangler dev で PC・スマートフォン幅のスクリーンショットを PR に添付する。
- read.cgi は仮実装（7.3 Q15）。UI の最終形は人が書く。画面の見た目はオーナーが再検討中（7.3 Q16・Q17）。Q17 の暫定回答により、上の 1 と 2 のうち UI に依存しない部分（common の解析、ポート・リポジトリ・サービス）は先行できる単位として分けてあるが、実装は `design-approved` と人間の明示的な承認の後に行う。UI の実装と 3chiko.html の削除は先行しない。利用者の詳細設計レビュー（PR #100、2026-12-19、対象 `b6de125b`）により、UI に依存しない部分の先行実装も含めて着手を見合わせている。
- develop の PR #101（handler-owned routes・`views/` の分離）と PR #93（未使用コードの削除）を作業ブランチに取り込み済み（2026-12-03）。2026-12-16 に develop を再度取り込んだ（#25 の Vitest 移行で統合テストが `tests/integration/` に移ったため、本書の参照先を更新）。
- 設計からの差分・実装進捗はここに追記する。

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

- 利用者の詳細設計レビュー（PR #100、2026-12-22、対象 `440508e3c8`。保留）への対応
  - [Blocking] 過去ログ倉庫を範囲外にした：0 章を追加し、1.1・1.2・7.4 の手順を変更した。過去ログのモック（`docs/ui/issue-17-kako*.html`・`*.png`）を本 PR から削除した。3chiko.html・`LegacyFrontend`・`PublicRoutes` の kako の分岐は残し、subject.txt のルートは変えない。
  - [暫定方針] Q13 の追加質問は (2) を採用。過去ログの URL と 3chiko.html は #72・#27 まで残す。PR #127 を UI の参照先として 0 章に記載し、板 top のスレッドフィードは #116 の黄色系とした。UI の選択は端末に依存させず、標準の UI とサイドバーの配置は未決に戻した（Q5・Q16）。解析だけの作業も含めて実装を保留する（Q17）。
  - [残りの確認] 7.4 にルート・画面と担当 PR の対応表（案 A・B）を追加し、7.3 Q18 で確定を求めた。7.1 に、過去ログと subject.txt のルーティング、板 ID、範囲リンク、存在しないスレッド、モバイル・デスクトップ、Thread DO 呼び出し数の記録を追加した。#112 の後の書き込み欄の互換確認は 7.4 のとおり維持する。旧ファイル（3chiko.html）はこの段階では削除しない。
- 利用者の詳細設計レビュー（PR #100、2026-12-19 の編集版「For the next review, identify which parts of the classic UI would ship first and which need to follow the changes in #72 and #112」）への対応
  - 7.4 に、(A) クラシック版で先行できるもの、(B) #112 の後に合わせるもの、(C) #72 の決定に合わせるもの、と先行する順序の案を追記した。実装の保留は維持する。
  - #72 の `/kako/` の URL 計画と、本設計の `/{bbs}/kako/{band}/` が衝突することを確認事項として挙げた（過去ログの 2 画面は #72 の決定まで 3chiko.html に残す案を推奨）。
- 利用者の詳細設計レビュー（PR #100、2026-12-19、対象 `b6de125b`。保留）への対応
  - UI の再検討と 7.3 Q17 の実装保留を維持する。UI に依存しない部分の先行実装も含め、現時点では着手しない（7.4 に追記）。
  - 再レビューでは、クラシック版を先行する範囲と、#72・#112 の変更に合わせる箇所が確認される。
  - 旧画面の削除前に、板 ID の互換性と read.cgi の Thread DO 呼び出し数を検証する方針（7.4）は維持する。
- 利用者コメント（PR #100、2026-12-16「暫定方針」。実装開始の指示ではない）への対応
  - develop の #43（生成ファイルを Git で追跡しない）に合わせ、`/` を生成ルートに置き換えるときの手順（手書きの `app/routes/index.ts` の削除、`.gitignore` と `tests/generated-app.test.js` の手書き一覧からの除外）を 1.2 に追記した。
  - 7.3 の Q1〜Q17 に暫定回答を追記した。
  - 回答に合わせて次を変更した：3.5（>>1 を `{n}` を含むすべての範囲指定に残す）、4.1（ヘッダーの下線を `#646464` 0.5px に変更）、7.4（3chiko.html の削除の前提条件、切り替え前の板 ID の棚卸しとクローラー負荷の計測、#112 への依存、先行可能な単位と実装保留）。
  - Q16 は、本 Issue ではクラシック 1 種類とし、UI 種別の型・Cookie の読み取りを先に作らないこととした（別 Issue で扱う）。
  - develop を取り込み、#25 で移動した統合テストのパスを更新した。
- 利用者コメント（#17、2026-12-03 08:32「View や Route 周り変えたので、反映させる」）への対応
  - develop（PR #101・#93）を作業ブランチにマージし、設計を新しい構成に合わせた。`@route` を `Main.scala` ではなく各 handler（`ThreadPageHandler`・`ArchivePageHandler`・`TopPageHandler`）に `@JSExportTopLevel` と並べて置く形に、表示を `components/XxxComponent` から `views/XxxView`（props は `XxxProps`）に変更した（1.2・3.1・3.3・3.4・4.1・7.2・7.4）。
  - PR #93 で削除済みの `ThreadComponent` を削除対象から外し、PR #101 で共通化済みの `PostingFormComponent.islandProps` を再利用する処理に変えた（1.2・7.2・7.4）。右サイドバーのプレースホルダーが無くなったため Q5 の理由を書き直した。
- 利用者コメント（#17、2026-12-03 07:53「UI については考え直すので一旦止める」・07:56「read.cgi はクラシックと v6 スマホ版・delightly v2 系 UI を切り替えられるようにする」）への対応
  - 4.1 を「再検討待ちの暫定」と明記し、モックは再検討前の案として残した。切り替えの手段・標準・範囲を 7.3 Q16、再検討中の進め方を 7.3 Q17 として質問にした。1.1 に切り替えの要件を追加した（詳細は未決のため仕様は足していない）。
- セルフレビュー（2026-12-03 夜間、self-review-checklist A・G・H・J・L）
  - export 名が既存の `@JSExportTopLevel`（`archiveYearHandler`・`archiveYearsHandler` 等）と重ならないことを確認した。生成ルートのパスも既存の `app/routes` と重ならない（`index` は手書きの `app/routes/index.ts` の置き換え。Q7）。
- サブエージェントレビュー（2026-12-03 夜間、12 件。主な指摘と対応）
  - [高] 1.1 で UI 切り替えを業務ルールとして範囲に入れつつ、Q16 (c) で別 Issue を推奨していて矛盾 → 1.1 を「範囲は Q16 で確認中」に変更。
  - [高] Q15 に `ThreadPageComponent` が残っていた → `views/ThreadPageView` に修正。3.1 の表の依存先「コンポーネント」も `views/*View` に修正。
  - [高] Q15「3chiko.html の削除は UI の完成を待たない」と Q17 B「UI 決定後」が矛盾 → Q15 に「UI の方向性の決定後」を追記。
  - [中] 「利用者」が閲覧者とオーナーの両方を指して曖昧 → 書き分け、誰が切り替えるかを Q16 (a) に含めた。
  - [中] Q16 (a) の選択肢不足（板設定による標準、UI が 1 つか 2 つか、常時 `Vary: Cookie` の影響）→ 選択肢 D、質問 (0)、#14・#59 への影響を追加し、Q8 に条件を追記。
  - [中] 「一旦止める」が Issue 全体の停止の可能性 → Q17 の推奨に A の場合を明記し、7.4 に「回答まで実装しない」を追記。
  - [低] Q16・Q17 の位置 → 7.3 の末尾に移動。UI 種別を型で表し handler で一度だけ解釈する形、両 UI で島の props を揃えること・hydration の注意を Q16 に追記。4.2 の旧 `ThreadComponent` の記述に「PR #93 で削除済み」を追記。
- セルフレビュー（self-review-checklist A・G・H・J・E・K・L）
  - サービスの依存を given のポートで受ける形を明記するため、`ReadingSources`（ポート実装の生成）を 3.3 に追加した。
- 利用者コメント（PR #100、2026-12-03「create the mock HTML and screenshots」）への対応
  - read.cgi・過去ログ倉庫 2 画面・トップページのモック HTML と、Playwright で撮ったスクリーンショット（read.cgi は PC とスマートフォン幅）を `docs/ui/issue-17-*` に追加し、4.1 から参照した。read.cgi の範囲リンクを既存の read.cgi 画像に合わせて 100 件ごとに並べる形にし、4.1 の図と 4.2 を更新した。
- 利用者コメント（PR #100、2026-12-03「画面 UI について、新 UI のモック HTML とそのスクリーンショットを docs/ui に置く」）への対応
  - 7.3 Q15 に回答として記録し、4.1 は `docs/ui/` のモックの配置後に書き直すこととした（現時点の 4.1 は暫定）。
- 利用者コメント（PR #100、2026-12-03「板 top でやっている未読表示用の、スレ毎閲覧レス数の更新はしている？」）への対応
  - 更新していなかった（SSR のみの設計だったため）。read.cgi の表示時に `3ch:threadSeen:{板}/{key}` を更新する `thread-seen` 島を追加し、キーの扱いを `ThreadSeenStore` として板 top と共有するよう 1.1・3.3・4.1・4.3・6・7.1・7.2・7.4 を変更した。
- 利用者コメント（PR #100、2026-12-03「Issue 更新したので内容反映させる」）への対応
  - #17 の 2026-12-03 のコメント（read.cgi は仮実装でよい、UI は ver 06 系、delightly v1 の便利機能）を関連要件に追加し、7.3 Q15・7.4 に反映した。添付ファイルは取得できなかったため、UI の書き直しは添付の確認後とした。
- サブエージェントレビュー（2026-12-03、16 件。主な指摘と対応）
  - [高] 3chiko.html の削除で `scripts/ci-dev-smoke.mjs`・`DurableTestKit.publicDir()`・`tests/generated-app.test.js`・`tests/integration/monazilla-routing.test.js` が壊れる → 1.2・7.1・7.4 に追加。
  - [高] `DomainMigration.key`（`0000000000`）は `ThreadKey.parse` で弾かれ、移行案内の分岐に到達しない。旧ドメイン判定の手段も無い → `ThreadKey.parse` の前に判定し、`DomainMigration.isOldHost` を追加。`docs/ドメイン移行.md` の要件に合わせ `annotateDat` も適用（1.1・3.3・3.4）。
  - [中] `>>` の数字や範囲の `toInt` が長い数字で例外になる → 桁数を制限し `toIntOption` を使う（3.5）。
  - [中] SSR 化でクローラーの要求が Thread DO に届き、遅延取り込みで空 dat が保存され得る → 2.4 に記載し 7.3 Q12 に。
  - [中] 必要 Lv はスレ設定の `BBS_PHOEBE` を優先する（§3.8）→ `ThreadSettingsSource` と `requiredPhoebe` を追加。
  - [中] 実体参照の復元は既存の `SubjectText.decode` を使う → 3.5 を変更。
  - [中] `BoardId.create` は既存の板名の正規表現より厳しい → 7.3 Q14。
  - [中] #17 コメントの delightly v2 への言及が Q10 に無い → 追加。
  - [低] `AccountPostView` の場所、板名の既定値の記述の誤り → 修正。
  - [低] 新しいポート・`bandSubjectFile` が既存の `ArchiveIndexStore` と重複 → 既存ポートを使う。`ThreadStore.datBeforeCreation` は契約が異なるため流用しない理由を 2.3 に記載。
  - [低] 帯一覧の行の条件を `ArchiveHandler.years` と揃える、過去ログ画面の旧画面との差（板名、格納数、旧リンク、キャッシュ）を明記 → 3.5・4.1・6・7.3 Q13。
  - [低] `Between` が第 1 レスを含むかを明示 → 3.5・Q2 補足（2ch の慣例どおり含める）。
  - [低] ルートの引数名を既存の `[year]` に揃える → 3.3。
  - [低] dat の ` <br> ` 前後の空白の扱い → 3.5。
  - [低] 全板共通スレの書き込み欄と名前表示 → 4.2 に明記。


-　review: 12/03 Issue更新したので内容反映させる
