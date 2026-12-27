# bbs.cgi 投稿処理 DDD 化リファクタリング 作業記録

> 本文の `RendererShell` は、現在の `components/layout/Layout.scala` の `Layout`（#115）。

[計画書](bbs-cgi-ddd-refactoring-plan.md) の段ごとの実施記録。何をしたか、計画との差分、未解決事項を残す。

## 段 0a: 入出力スナップショット

| 項目 | 内容 |
| --- | --- |
| 実施 | `bbs/src/test/scala/io/_3ch/bbs/handler/PostingSnapshotSuite.scala` を追加し、変更前の `PostingHandler` で `tests/snapshots/posting/*.json`（1 ケース 1 ファイル）を生成した |
| 照合対象 | 応答（ステータス・全ヘッダ・本文の base64 と復号済み文字列）、Thread DO の dat / log / settings（`<板>/1700000000`・`<板>/1699990000` ほか）、Board DO のスレ一覧、R2 の `<板>/thread/1700/subject.txt`・`<板>/thread/1699/subject.txt`・`<板>/thread/subject.txt`・`headline.txt`。応答が例外で終わるケースは `failure` に例外文字列を残す |
| 固定条件 | 時刻 1700000000 秒（`withFixedTime`）、`Math.random` は既定 0.5（ケースごとに指定可） |
| ケース | スレ立て / 返信 × 通常・キャップ（弱・ハッシュ・強）・トリップ（DES・`##` 16 進・ソルト付き・`$`・SHA-1・SJIS 11/12 バイト）× sage / age × UTF-8 / Shift_JIS、識別子モード（checked / raw / ken / city / as / その他 / 空）、`BBS_ID`（checked / ip / siberia / off と `BBS_ID_LV`）、X-Forwarded-For 等・IPv6・Client Hints・cf 欠落、`BBS_LIVE`（0.1 / 0.05 / 0.5）、`BBS_FORCE_SAGE`、`BBS_HEISA` 境界（板: `= checked`・`checked<>x`・大文字、スレ: `= checked `・空・末尾 `<>` なし・後勝ち上書きで DO 側の正規表現だけが当たる場合）、計画書 §3 の `PostingError` 各種、規制（deny.cgi / ngwords.cgi の deny・md5・mark・TateDame・`BBS_NO_MADAKANA`・`BBS_NGWORD_PASS`・Tor・ルール不正）、スレ立て規制（狭域・同一タイトル・広域・設定不正各種）、内部エラー（R2 / DO の例外、subject.txt・過去ログ目次の ETag 競合、headline）。計 185 ケース |
| 更新方法 | `sbt "bbs/testOnly io._3ch.bbs.handler.PostingSnapshotSuite -- --include-tags=update"` |
| 計画との差分 | 計画書は `-- --update` を想定していたが、munit 1.0 の Scala.js ランナーは未知の引数を黙って捨て、スイートから引数を読む手段がない（`Settings` は `trimStackTraces` だけ）。そこで munit が解釈する `--include-tags=update` を使う。この指定では照合用の各ケースが除外され `update` タグ付きのテストだけが走るので、そのテストは「照合ケースが 1 件も走っていない」ときに限り全ケースを生成して書き出す（通常の `sbt test` では照合ケースが先に走るため何もしない）。環境変数・システムプロパティは使っていない |
| 未解決 | 到達できない拒否（`キー情報が不正です。`、DO 側の `同じkeyのスレッドが存在します。` / `スレッドがありません。`）はケースにしていない。deny.cgi の R2 読み込み例外は `guarded` の外なので応答にならず Promise が reject される（現行どおり `failure` として固定） |

## 段 0b: スレ立て規制の設定の読み直しをやめる

| 項目 | 内容 |
| --- | --- |
| 実施 | `PostingHandler.threadCreationLimit` が `BbsSettings.toString` を `ThreadCreationSettings.parseText` で解析し直していたのをやめ、`boardSettings` 段が返す `BbsSettings` を `ThreadCreationSettings.fromSettings` に渡す形にした。`g.boardSettingsText` を削除。`guarded` を値を返せる形（`Future[A]`）にした |
| 振る舞い | スナップショット差分なし。`BbsSettings.parse` はキー末尾の空白を残す（` BBS_THREAD_TATESUGI = 0` のキーは `BBS_THREAD_TATESUGI `）一方、旧経路の `settingsMap` は前後空白を除いていたので、`fromSettings` はキーの前後空白を除いて後勝ちにする（`error-creation-spaced-keys` で固定） |
| 計画との差分 | なし。管理画面の検証（`AdminHandler`）は SETTING.TXT 本文を直接受けるので `parseText` / `settingsMap` は残した |

## 段 1: エラーモデル

| 項目 | 内容 |
| --- | --- |
| 実施 | `bbs/.../domain/posting/PostingError.scala` に `PostingError`（enum、`code` を持つ）と補助の `PostField` / `BrokenLogKind` / `ModerationDenial` / `FailureSite` を追加。`PostingHandler` の `deny(g, 文言)` をすべて `reject(PostingError)` に置き換え、`Rejected(error)` 例外はハンドラ内に閉じた。文言は `PostingText.message(error)` に集約し、`PostingPages.respondError` は文言を引数で受ける。`g.error` を削除 |
| 内部エラー | `guarded` は `PostingError.Internal(stage, description, FailureSite(clock, time, bbs, key, number), cause)` を作る。`time` は従来どおり段によって `g.time` か `g.nowTime`（未設定なので `undefined`。KB-39）を文字列化して渡す。subject.txt / 過去ログ目次の ETag 競合は書式が違うので `ArchiveConflict(target, site)` として分けた |
| 規制 | `Moderation.decide` が `Option[ModerationDenial]` を返し、ハンドラは `PostingError.Moderated` にする。`Moderation.check`（`gb.error` に文言を入れて 0/1 を返す）は `ModerationSuite` が使うので `decide` の薄い包みとして残した（段 5 で `ModerationService` に移すときに整理する） |
| コード | 設計書 §8.9 の表に既存エラーのコードはないので、`request:*` / `form:*` / `size:*` / `thread:*` / `moderation:*` / `thread-creation:settings` / `internal:<段名の kebab-case>` とした。スレ立て規制は既存の `ThreadCreationRejection.code`。まだ応答ヘッダには載せない（振る舞いを変えないため。`x-post-error` は設計書の段で入れる） |
| 検証 | `PostingTextSuite` で全拒否理由の文言一致とコードの一意性を確認。スナップショット差分なし |
| 計画との差分 | 計画書 §3 の `DuplicateKey` は「同時スレ立て」（handler 側の `別の人が同時刻に…`）に充てた。DO 側の `同じkeyのスレッドが存在します。` は段 8 まで DO の例外文字列のまま（`Internal` の `cause` に出る） |

## develop（3775f12）の取り込み

| 項目 | 内容 |
| --- | --- |
| 経緯 | 段 2 の途中で develop にトリップ・ID の廃止、`!id` のユーザー ID 表示、スレ主表示 `(主)`、全板共通スレ 924 / 900（`GlobalThread`・`checkGlobalThread`）、DO の RPC スタブ自動生成、MD5 / crypt の npm ライブラリ化が入ったため取り込んだ。段 2 の作業はローカルブランチ `wip-stage2` に退避し、段 1 の時点（1bd13a8）に develop をマージした |
| 衝突の解決 | 「develop の振る舞いが正」とし、`PostingHandler.scala` は develop の版に段 0b（`ThreadCreationSettings.fromSettings`）と段 1（`reject(PostingError)`・`PostingText.message`）を当て直した。トリップ廃止で `PostingError.TripKeyTooLong` を削除し、全板共通スレの拒否を `GlobalThreadCreateCapOnly`（`global-thread:create-cap-only`）・`GlobalThreadCapOnly`（`global-thread:cap-only`）として追加。`PostingText` は develop の定数と段 1 の文言表を併せた |
| スナップショット | 段 0a のスナップショットは develop（3775f12）上で取り直した。develop を別の作業ツリーに出し、`PostingSnapshotSuite` を develop 向けに改訂して（トリップの方式別・`BBS_ID` 系のケースを外し、トリップ入力が捨てられる確認・`!id`（解決済み利用者・未解決・キャップ・`showid` 欄・エスケープ）・スレ主表示（IP / アカウント / IPv6 /64 / `!no` / キャップ / 板・スレの `BBS_DISABLE_NUSI`）・924 / 900 のスレ立てと書き込みを加え、Thread DO の `owner` も照合対象にした。計 196 ケース）生成し、その生成物とスイートを本ブランチに持ち込んだ。本ブランチ（段 0b・1 適用後）は全件一致し、差分はない |
| 計画書の訂正 | §1・§2・§3・段 4・§5・§6・§7 のトリップ・ID 関連（`TripAlgorithm`、`IdSeeds` の ID 部分、`BBS_ID` 系、`TripKeyTooLong`）を削り、`!id`・スレ主表示・全板共通スレを段 4 の対象に加えた |

## 段 2: 入力の型付け

| 項目 | 内容 |
| --- | --- |
| 実施 | `handler/PostingRequest.scala`（`PostingRequest.from(Request)`。投稿処理が読むヘッダと `cf` を 1 回で取り出し、`validate` で method → Content-Type → Referer → UA → client-ip の順に検査。`host`・`browserUserAgent`・`isMonazilla` も持つ）、`common/.../domain/posting/PostForm.scala`（`PostForm` と `PostKind`）、`bbs/.../domain/posting/FormSanitizer.scala`（submit 判定・Shift_JIS 復号・置換列・`★◆＃` 変換・名前の `#` 以降の切り捨て・`!id` / `!no` / `showid`）、`PostRouting.scala`（`!newthread`、`<br>` 除去、板名・key・time の文字除去、共通スレ 924 / 900 の板付け替え、禁止板・本文・題名・time の検査、スレ立て／返信の決定と `!924` / `!900`）を追加。`g.form`・`g.isSJIS`・`g.isMonazilla`・`g.showId`・`g.noNusi` を削除し、ハンドラ内の `Draft(var form: PostForm)` に置き換えた。`PostingPages.respondEndHtml` / `respondError` は `PostForm` を受ける。`TextDecoder` の facade を追加 |
| 正規表現 | `FormSanitizer` / `PostRouting` の `js.RegExp` はオブジェクト内の定数に閉じ、`JSStringOps.jsReplace` で使う（`js.Dynamic` なし）。グローバルフラグ付きは `replace` にだけ使い、`test` には使わない |
| エラー画面 | 拒否時はその時点のフォームをエラー画面に出す（従来の `g.form` と同じ）。`FormSanitizer.decode` / `PostRouting.route` は `Either[(PostingError, PostForm), PostForm]` で、左にその時点のフォームを添える |
| 規制 | `Moderation.decide(gb, form, env)` は mark 適用後の `PostForm` を返す。`Moderation.check(gb)` は `ModerationSuite` 用の包み（`gb.form` に書き戻す）として残した |
| 検証 | `FormSanitizerSuite`（エスケープ・制御文字・`★☆` 変換・名前の `#` 切り捨て・`!id` / `!no`・KB-03 の前段・後勝ち・共通スレ・必須項目の順）を追加。スナップショット差分なし |
| 計画との差分 | `PostingRequest` に本文は含めない（ヘッダ検査の前に本文を読むと、本文の読み込み失敗が検査より先に出うるため、従来どおり検査後に読む）。`PostRouting` は計画の「振り分け」に加え、従来 `readForm` 後半にあった文字除去と必須項目の検査も受け持つ（順序依存のため）。`PostForm.kind` は振り分け後にだけ意味を持つ |
| 未解決 | `g.ip` / `g.host` / `g.userAgent` / `g.browserInfo` / `g.asn` 等の識別系は段 4 の対象として `g` に残る（`PostingRequest` から初期化） |

## 段 3: 設定

| 項目 | 内容 |
| --- | --- |
| 実施 | `BbsSettings` に型付き読み（`get`、`orElse`（空なら既定値。従来の `or`）、`checked`（ちょうど `checked`）、`number(name, default)`（JavaScript の `Number`）、`int(name, default)`（`orElse` の値を JavaScript の `parseInt`）、`updated`、`merged`（既存キーの位置を保って上書き、新キーは末尾。既定値とのマージはしない＝KB-12 維持））を追加。数値の解釈は `common/text/JsNumber`（`Number` / `parseInt` の文字列解釈を JVM でも同じに書いたもの）。`repository/ThreadRepository.scala`（`getSettings(board, key, env)`）を新設。`PostingHandler` の `g.settings` / `g.boardSettings` / `g.boardDisableNusi` を削除し、`Draft.settings`（板設定、返信ならスレ設定で上書き、`BBS_SHIKIBETSU=off` を足す）と、板設定だけを使う箇所（スレ立て規制・板の `BBS_DISABLE_NUSI`）用の `LoadedBoard` に置き換えた。`Moderation.decide` は `BbsSettings` を受ける |
| 振る舞いの保存 | 従来 `g.boardSettings` は `g.settings` と同じオブジェクトだったので、`BBS_MAX_MENU_THREAD` と headline の `BBS_TITLE` はスレ設定で上書きされた値を読む（そのまま）。`BBS_TITLE` が無いときの `undefined` も維持。文字数上限の文言には設定値の文字列そのもの（無ければ既定値）を出す。初期スレ設定のキー順は JavaScript のオブジェクトと同じ（整数のキーが先）になるよう、保存直前に `js.Dictionary` を通して並べる |
| 検証 | `BbsSettingsSuite` に型付き読み・`merged` を追加（JVM / JS）。`JsNumberSuite`（JVM / JS）と、実行環境の `Number` / `parseInt` と突き合わせる `JsNumberRuntimeSuite`（JS のみ）を追加。スナップショット差分なし |
| 計画との差分 | 計画書は合成した設定を `PostingContext.settings` に置くとしているが、`PostingContext` はまだスレ立て規制の入力としてしか作られていない（実行中の状態を持つ不変オブジェクトにするのは段 7）。段 3 ではハンドラ内の `Draft.settings` に置き、段 7 で `PostingContext` に移す。`int(name, default)` の既定値は従来の `or` に合わせて文字列で受ける |
| 未解決 | `Moderation.check(gb)`（`ModerationSuite` 用の包み）は `gb.settings` から `BbsSettings` を組み立てる。段 5 で整理する |

## 段 4: 投稿者の構成要素

| 項目 | 内容 |
| --- | --- |
| 実施 | `common/domain/posting/CapHandle`（照合済みキャップの強弱・表示名・メールのパスワード部分）と `NameField`（名前・ユーザー ID 表示・識別子の連結）、`common/domain/identity/DateSalt`・`ShikibetsuSeeds`・`ShikibetsuMode`・`ShikibetsuFormat`、`repository/CapRepository`（KV 読込）を追加。全板共通スレの拒否判定は既存 `GlobalThread` の `postingError` に移した |
| 型付き状態 | リクエスト由来の IP・host・UA・Client Hints・端末情報・地域・ハッシュ用ソルトを `PostingIdentity` に保持。`Draft` にキャップ・識別子・スレ主を置き、対応する `g` のフィールドを削除した。ヘッダ検査前は元の IP・UA を保持し、検査後にだけ表示用 host と Client Hints 連結済み UA に更新する |
| 振る舞いの保存 | 通常・`!` 付きキャップの照合方式、PON・識別子・スレ主・スレ立て規制のハッシュ入力と実行順は維持。日付窓の計算は純粋関数、数値の文字列化はハンドラの JavaScript `String` に残した。強キャップは最初の `★` から最初の改行までを除く従来の `/★.*/` と同じ規則。KB-09 の空括弧も残す |
| レビュー | 実装者のセルフレビューと独立レビュー、オーケストレーターの統合レビューを実施。スレ主のデコードを設定読込時へ前倒しした点を修正し、`Draft` の遅延変換を既存の `markNusi` の位置でだけ呼ぶようにした。キャップの迂回・閉鎖・満杯の拒否順が壊れた `owner` にも影響されないことを別スイートで確認する |
| テスト | `CapHandleSuite`・`NameFieldSuite`・`ShikibetsuSuite`（JVM / JS）、`GlobalThreadSuite` の拒否優先順、`PostingOwnerCompatibilitySuite` を追加。既存 `PostingHandlerSuite`・スナップショット・golden の期待値は変更していない |
| 検証 | `sbt test`（JVM 43・common JS 45・codegen 27・bbs 505、計 620 件）、`sbt 'set ThisBuild / scalacOptions += "-no-indent"' Test/compile`、`npm run v6:build`、`npm run v6:typecheck`、`npm test`（実 workerd を含む 46 件、スキップなし）、`git diff --check` が成功。投稿スナップショット 196 ケースは全件一致。クリーンなチェックアウトでは `IslandComponents` が未生成なので、先に `sbt codegen/run` を実行した |
| 計画との差分 | 既存 `PostingUser`・`NusiMark`・`ThreadOwner` は `bbs/domain` に置いたまま利用し、`NameField` には `PostingUser.nameSuffix` の結果を渡す。` (主)` は従来の段で既存 `NusiMark` を使って付ける。`Moderation.decide` は投稿者情報の入力だけを型付き引数に変更し、ルールの分離（段 5）は行っていない |
| 次の段 | 段 5（規制・`UserInfo`・R2 の規制ルール読込の分離）。アプリケーションサービスへの集約と `g` 全廃は段 7 |

## 段 0a〜4 の再レビュー（2026-11-05）

| 観点 | 指摘と対応 |
| --- | --- |
| 数値の互換性・テスト | `JsNumber` の `BigDecimal` による変換で負のゼロの符号が失われ、Scala.js では巨大な指数が例外になっていた（KB-43）。十進構文を検査して `Double.parseDouble` で読むように変更。負のゼロは逆数の符号も比較し、指数・非正規化数・丸め境界と日付窓を JVM / JS で検証する。HTTP 回帰テストは巨大指数の文字数設定と負のゼロの日付窓を扱う |
| DDD・エラーモデル | `InvalidCreationSettings` の日本語文字列を `ThreadCreationSettingError` に、`Internal` の文字列段名と説明を `PostingStage` に置換。表示文言と診断用の段名は `PostingText` に集約した。管理画面も同じ設定エラーの変換を使い、表示内容を維持する |
| 純粋関数・依存方向 | `handler/PostingFormDecoder` がバイト列・パーセント符号化を復号し、ドメインの `FormSanitizer.fromFields` が文字列を整形する。ドメインから `TextDecoder` と `SjisEncoding` への依存を削除。復号前の submit 検査、不正なパーセント符号化、重複項目、UTF-8 / Shift_JIS を別スイートで検証する |
| Scaladoc・コメント | `ThreadCreationSettings.fromSettings` などを現在の契約の説明に絞り、互換化の経緯はこの記録に残した。型付きエラーが表示文言を保持しなくなり、Scaladoc と実装の食い違いも解消した |
| レビュー | 実装者のセルフレビュー、独立レビュー、オーケストレーターの統合レビューを実施。追加の修正指摘なし。既存 `PostingHandlerSuite`・スナップショット・golden は変更していない |
| 検証 | `sbt test` 計 634 件、`npm run pretest`、`npm run test`（実 workerd を含む 46 件、スキップなし）、`npm run v6:typecheck`、`sbt 'set ThisBuild / scalacOptions += "-no-indent"' Test/compile`、`git diff --check` が成功。既存の投稿スナップショット 196 ケースは全件一致。`npm run dev` はローカル専用の salt を指定して起動し、トップと投稿エラー応答の HTTP 200、管理者パスワード未設定時の既定の HTTP 503 を確認して停止した |

## 段 0a〜4 のレビュー指摘への対応

| 指摘 | 対応 |
| --- | --- |
| コメントの文体 | このブランチで足した doc コメントとコメントの末尾の句点を外し、バッククォートを紛らわしい記号を含む箇所（スナップショット再生成のコマンド）だけに減らした。説明調の言い回しを 1〜2 行に詰めた |
| Scaladoc の不足 | ShikibetsuMode と parse、CapHandle.fromStored、CapRepository、ThreadRepository.stub、BbsSettings.get・updated に加え、PostingRequest の browserInfo・isMonazilla・from、PostingFormDecoder.decode、PostingText.creationSettingsMessage に 1 行の doc を足した |
| Moderation.decide の var | ルールの走査を foldLeft で（拒否理由, mark 適用後のフォーム）に畳み込み、ファイルごとに次のファイルへ渡す形にした。拒否の後のルールは評価しない。照合は従来どおり mark を付ける前の内容で行う |
| 文字列で表した種別 | FailureSite.clock を FailureClock（Time・Unixtime）にした。文言は label で出し、PostingTextSuite とスナップショットで同じ文言を確認した |
| 正規表現の生成 | PostingRequest の validate・isMonazilla の正規表現を companion の private val にした |
| テストの整理と不足 | PostRouting のテストを PostRoutingSuite に移した。PostingRequestSuite でヘッダ検査の判定順、referer・UA の境界、host、Client Hints の連結、Monazilla 判定、cf の欠損を固定した。ModerationSuite には書き換え前に mark の重複・拒否後の打ち切り・ファイルをまたぐ mark・照合に使う内容のテストを足した |
| スタイル | GlobalThread.postingError を同じファイルの if ... then に揃えた |
| 検証 | sbt test 計 647 件（投稿スナップショット 196 ケース全件一致）、-no-indent の Test/compile、npm run v6:build、npm run v6:typecheck、npm test（実 workerd を含む 46 件、スキップなし）、git diff --check が成功。PostingHandlerSuite・スナップショット・golden は変更していない |
| 見送り | PostingFormDecoder の Shift_JIS 復号に残る var と可変バッファ、PostingHandler の Draft の var は、段 7 でアプリケーションサービスへ集約するときに扱う |

## 段 5: 規制

| 項目 | 内容 |
| --- | --- |
| 実施 | handler/Moderation を削除し、bbs/domain/posting/moderation に ModerationRuleSet（deny.cgi / ngwords.cgi の 1 行を js.RegExp に閉じた ModerationRule にし、書式の誤りは行番号と ModerationRuleProblem で返す）と ModerationService（ModerationRuleFile の順に読み、ModerationDecision の Pass(form) / Deny(denial, form) を返す）を追加。R2 の読込は repository/ModerationRuleRepository（Missing / Broken / Loaded）。log と規制の対象欄に使う投稿者情報は common/domain/posting/UserInfo にし、g.userInfo を削除した |
| 振る舞いの保存 | 照合は mark を付ける前の内容で行い、拒否の後のルールと後のファイルは読まない。拒否時もそれまでの mark を付けたフォームをエラー画面に出す（従来どおり）。R2 の get の失敗は Promise の reject のまま、本文の読込失敗と書式の誤りは BrokenRules。文字参照の復元は JavaScript の parseInt / Number / String.fromCodePoint を BigInt と Character.toChars に置き換え、範囲外の参照を残す扱いも同じにした。スナップショット差分なし |
| 管理画面 | 規制ルールの保存時の検証は ModerationRuleSet.parse を使い、文言は AdminText.ruleError で従来どおり「N行目: …」にする |
| テスト | ModerationSuite を ModerationRuleSetSuite・ModerationServiceSuite（読んだファイルの記録、saku 板、対象欄の書式、文字参照の境界を追加）・ModerationRuleRepositorySuite に移設。UserInfoSuite（JVM / JS）、AdminHandlerSuite に規制ルールの誤りの文言を追加 |
| 計画との差分 | 計画書は ModerationDecision を Deny / Mark / Pass としていたが、mark は拒否時にも残るので、Pass と Deny がどちらも加工後のフォームを持つ形にした。UserInfo は正規表現を使わないので計画書 §2 の bbs/domain ではなく common に置いた。Main の parseRules / checkModeration の書き出し（v5 互換の名残で、どこからも使われていない）を削除した |

## 段 6: 保存

| 項目 | 内容 |
| --- | --- |
| 実施 | common/domain/posting/DatLineFormatter（最初の <br> の前後の空白、dat 行、log 行）、service/posting/ports/Clock（現在時刻と Intl.DateTimeFormat による dat の日付欄。段 7 のポートの先行分）、bbs/domain/posting/ThreadPosting（addRes の付帯情報）、durable/codec/PostingCodec、ThreadRepository.addRes、repository/ArchiveIndexRepository（過去ログ目次と headline.txt の読込と ETag 条件付き書き込み）を追加。ThreadCreationCodec に encodeRequest と ThreadCreationLimit を足し、Thread DO の addRes は PostingCodec.decode で case class にしてから使う。g.headers・g.path・g.logPath・g.logFile・g.logData を削除した |
| 応答ヘッダ | Responses.plain と RendererShell の extra を Seq[(String, String)] にした。名前ごとに既存の値を消してから append するので、1 本なら従来の set と同じで、同名を並べれば Set-Cookie も複数出る |
| 振る舞いの保存 | RPC の外形（プレーンオブジェクトと同じ項目名）は変えず、DO スタブの署名も変わらないので codegen の生成物はそのまま。旧形式は従来の読み方に合わせ、null と省略は付帯情報なし、真偽は JavaScript の真偽判定、板名・key が無ければ String(undefined) の名前で Board DO を呼ぶ。初期スレ設定・スレ立て規制・スレ主は create が真で値が真のときだけ読む。subject.txt の空 ETag と未作成時の doesNotExist（KB-25）、headline の条件と結果を見ない扱いも維持。スナップショット差分なし |
| テスト | DatLineFormatterSuite（JVM / JS）、PostingCodecSuite（往復、外形、旧形式・真偽判定・create でない場合）、ArchiveIndexRepositorySuite（ETag 競合、空 ETag と KB-25、headline）、ResponsesSuite（Set-Cookie の複数と 1 本のときの出力）。ThreadSuite・ThreadCreationSuite は変更なしで通る |
| 計画との差分 | 計画書は日付文字列を Clock 経由で渡すとしているので、ポートの Clock だけを段 6 で入れ、ハンドラは Clock.system を使う。Thread DO の旧ログ変換（convertLegacy）の日付整形は対象外のまま。旧形式で title が null のときは undefined として渡す（スレ一覧に既存行があれば既存の題名を使う従来の扱いに揃う。既存行が無い場合だけ従来の "null" が "undefined" になるが、ハンドラは常に文字列を渡す） |
| 検証（段 5・6 と下記 doc 補足の後） | sbt test 計 681 件（common JVM 53・common JS 50・codegen 27・bbs 551。投稿スナップショット 196 ケース全件一致）、-no-indent の Test/compile、npm run v6:build、npm run v6:typecheck、npm test（実 workerd を含む 46 件、スキップなし）、git diff --check が成功。PostingHandlerSuite・スナップショット・golden は変更していない |
| 未解決 | subject.txt と headline.txt の本文の組み立て、sage の判定、g.subject・g.number・g.sage・g.time・g.unixtime・g.nowTime・g.cookies は段 7 でサービスへ移す |

## domain の Scaladoc の補足

bbs/domain と common/domain の公開型・公開メソッドで doc が無かったもの（GlobalThread.Kind・kindOf・canPost、KeyIp.of、NusiMark、PostingError の一部の場合と code、ThreadCreationRejection・ThreadCreationRecord・ThreadCreationRateLimit の Settings / Entry、ThreadCreationSettingError、BoardId・ThreadKey・ThreadTitle・BbsSubject の create、SubjectText.decode、PostingResponse.classify、DateSalt・ShikibetsuFormat・ShikibetsuSeeds、CapHandle.displayName、NameField.withIdentity、UserInfo.text など）に 1 行の doc を足した。コードと既存の doc の意味は変えていない。

## 段 8 の前準備: Thread DO 側の境界ケース

| 項目 | 内容 |
| --- | --- |
| 実施 | スナップショットに 8 ケースを足した。スレ設定の BBS_HEISA（値の前の空白、キーの前後の空白、後勝ちで checked、`<<>` と `<>>` に挟まれた checked を後で空に上書き）、スレ設定だけがある key へのスレ立て、R2 の旧ログがある key へのスレ立て（DO 側の同一 key）、末尾に改行の無い 999 行の dat への返信（DO 側の 1000 件）。DO 側だけが拒否する場合は内部エラーの文言（errmsg:updateThreadFile->Error: …）になる |
| 生成 | 段 6 の終わりのコードで update タグを実行し、既存 196 件に差分が出ないことを確認した。さらに develop（3775f12）の作業ツリーに同じスイートと 204 件を置いて照合し、全件一致した |

## 段 7: アプリケーションサービス

| 項目 | 内容 |
| --- | --- |
| 実施 | service/posting/PostingService.post(request) に段の並びを集めた。PostingRequest と PostingFormDecoder を handler から service/posting に移し、PostingRequest に本文を読む body を足した（ヘッダの検査の後に読む順は従来どおり）。ポートは ports/ の ThreadStore・SettingsStore・RuleStore・CapStore・ArchiveIndexStore・PostingUserSource・Hasher・Clock・Random で、PostingPorts にまとめる。実装は既存のリポジトリ（ThreadRepository.store など）と hash/WebHasher。handler/PostingHandler は handler/Posting に改名し、PostingRequest 化 → サービス → PostingPages.render だけにした |
| 状態 | g と Draft を削除し、PostingContext（form・identity・受付時刻・合成した settings・number・title・cap・shikibetsu・スレ主・sage・PON）を段ごとに copy で埋める。拒否はサービス内部の例外 Rejected(error, その時点の context) で、PostingOutcome.Rejected にして返す。段 3 で保留した settings は PostingContext.settings に置いた。板設定だけを読む箇所（スレ立て規制・板の BBS_DISABLE_NUSI）はサービス内の PostingBoard で渡す |
| ドメインへ移したもの | subject.txt・スレ帯一覧・headline.txt の本文（common の ArchiveIndexText。headline の trim は JavaScript と同じ空白を除く JsText）、sage 判定（common の SageRule。BBS_LIVE の乱数は Random ポートから by-name で渡し、判定に進んだときだけ読む）、返信先の dat の検査（ReplyThread）、文字数と行数の検査（PostFormLimits）、広域スレ立て規制のネットワークグループ（ThreadCreationNetwork）、初期スレ設定の保存形式（BbsSettings.toThreadSettings。JavaScript のオブジェクトと同じキー順を js.Object.keys を使わずに並べる）。ThreadCreationSettings は handler から domain/posting/moderation へ移した |
| 振る舞いの保存 | スナップショット 204 件・PostingSuite（改名のみ）・golden は差分なし。返信先の dat・スレ設定・スレ主は従来どおり同時に読み始め、スレ主は名前欄の (主) の判定で初めて復号する（キャップ・閉鎖・満杯では触れない）。内部エラーの時刻は段ごとの従来の規則（KB-39 の undefined を含む）をサービスの guarded に移した |
| テスト | PostingServiceSuite（メモリ上のポートで、スレ立てと返信の呼び出し順、addRes に渡す付帯情報、ヘッダ検査・閉鎖・満杯・規制・スレ立て規制で後段を呼ばないこと、内部エラーと過去ログ目次の競合の内容、copy で埋まる context）、ReplyThreadSuite・PostFormLimitsSuite・ThreadCreationNetworkSuite、common の ArchiveIndexTextSuite・SageRuleSuite・JsTextSuite（JVM / JS）と実行環境の trim・Object.keys と突き合わせる JsTextRuntimeSuite・BbsSettingsRuntimeSuite |
| 計画との差分 | ポート BoardStore は作らなかった（投稿処理から Board DO は直接呼ばず、Thread DO が呼ぶ）。代わりに板設定を SettingsStore、認証主体の解決を PostingUserSource とした。PostingOutcome の Posted・Swallowed は key と number を別に持たず context を持つ（context.form.key・context.number）。x-threadkey・x-resnum は handler が付け、サービスの headers は Set-Cookie だけ。受付時刻は Clock を 1 回だけ読む（従来は時刻と秒で 2 回読んでいた。秒の境界をまたぐ瞬間だけ値がずれうるが、固定時刻のテストでは同じ）。g.cookies は書くだけでどこからも読まれていなかったので削除した。PostingSuite が handler の名前で参照する ThreadCreationSettings は、テスト側に別名（ThreadCreationSettingsAlias.scala）を置いて PostingSuite を変えずに済ませた |
| 見送りの解消 | PostingFormDecoder の Shift_JIS 復号の var と可変バッファを末尾再帰に置き換えた |

## 段 8: Thread DO の整理

| 項目 | 内容 |
| --- | --- |
| 実施 | Thread.addRes の停止・移動・削除、BBS_HEISA、同じ key、スレ不在、1000 件の判定を common の ThreadWriteGuard.check に移した。拒否の理由は ThreadWriteRejection（コードは thread-write:unavailable・closed・duplicate-key・missing・full）で、DO はそのコードを Error の文言にして失敗する。log 行のレス番号の置き換えも DatLineFormatter.renumberLog に移した。DO に残るのはロック、状態の読込、PostingCodec での復号、判定の呼び出し、一括保存、スレ立て規制の予約・確定・取消し、Board DO への通知 |
| 文言 | ThreadRepository が DO のコードを ThreadWriteResult.Refused にし、サービスは PostingError.ThreadRefused(理由, 内部エラーの位置) にする。PostingText は従来の DO の例外文言を Error: 付きで原因の欄に入れ、内部エラーと同じ書式（updateThreadFile error. ログファイルに書けませんでした。(… errmsg:updateThreadFile->Error: …)）で出す。コードは x-post-error などにまだ出さない |
| BBS_HEISA の統一 | DO の正規表現 (?:^|<>)BBS_HEISA=checked(?:<>|$) を、スレ設定を <> で区切った項目にちょうど BBS_HEISA=checked があるか、という同じ意味の判定にした（ThreadWriteGuard.closed）。ハンドラ側（現在はサービス）の解析済み設定による判定（前後の空白を除き、後勝ち）とは読み方が違うので、両方を残し、違いが出る場合（後で空に上書き、<<> に挟まれた項目、設定だけある key）を段 8 の前準備のスナップショットで固定した。読み方を 1 つにするのは振る舞いを変えるので、この段ではしない |
| テスト | ThreadWriteGuardSuite（判定順、レス番号と末尾の空白、付帯情報なし、BBS_HEISA の境界、コードの往復。JVM / JS）、DatLineFormatterSuite に renumberLog、PostingTextSuite に ThreadRefused の文言とコード。ThreadSuite は拒否の確認を文言からコードに替え、拒否した追記が予約も保存もしないこと・log の番号の置き換えを足した。スナップショット 204 件は差分なし |
| 計画との差分 | 計画書の ThreadWriteGuard.check(datLineCount, settings, create) は、停止・移動・削除の状態と付帯情報の有無（ThreadWriteKind の Raw）も受け、dat から次の番号を数える形にした。停止・移動・削除のときは従来どおり dat とスレ設定を読まない。RPC の戻り値の型（Promise[Int]）は変えず、拒否はスレ立て規制の予約と同じく Error の文言のコードで返す |

## 段 9: テストの再配置

| 項目 | 内容 |
| --- | --- |
| 配置 | 段 7・8 でドメインは common/src/test（JVM / JS）と bbs/src/test/.../domain、サービスは service/posting/PostingServiceSuite、ヘッダと本文の復号は service/posting の PostingRequestSuite・PostingFormDecoderSuite、DO は durable/、HTTP は handler/ に揃った。PostingSuite（旧 PostingHandlerSuite）とスナップショットは縮退させずに残した |
| 固定時刻への依存 | 数値設定の境界（巨大な指数の文字数上限、BBS_ID_RESET の負のゼロ）を HTTP と withFixedTime で見ていた PostingNumericSettingsSuite を、PostingServiceSuite の固定の Clock を使うテストに移して削除した。投稿処理で Date・Math.random を差し替えるのは PostingSuite と PostingSnapshotSuite だけになった。どちらも HTTP の入出力をバイト単位で固定するためのもので、ポートでは置き換えない |
| 並列実行 | sbt にはスイート単位で並列を切る設定が無く、HandlerTestKit を使うスイートだけを直列にすることはできない。一方、Scala.js のテストアダプタは sbt のスレッドごとに別の JS 実行環境を起動し、その中ではスイートを 1 つずつ最後まで動かすので、グローバルの差し替えはスイートをまたいで見えない（scalajs-sbt-test-adapter 1.22 の TestAdapter.getRunnerForThread）。そこで Test / parallelExecution を true にした。並列で bbs/test を 3 回続けて実行し、3 回とも全件成功した（直列 12 秒、並列 10 秒） |
| 文書 | docs/v6s実装メモ.md 4 章に、テストの置き場所、並列実行してよい理由、投稿処理のスイートの分担（4.6）を書いた。ThreadSuite の説明（4.2）を段 8 の分担に合わせた。AGENTS.md 1.4 に application/・domain/・repository/ を足し、handler から消えた Moderation を外した |
| 検証（段 7〜9 の後） | sbt test 計 755 件（common 68・74、codegen 27、bbs 586。投稿スナップショット 204 ケース全件一致）、-no-indent の Test/compile、npm run v6:build、npm run v6:typecheck、npm test（実 workerd を含む 46 件、スキップなし）、git diff --check が成功。PostingSuite は改名のみ、既存のスナップショット 196 件と golden は変更していない |
| 未解決 | x-post-error などで拒否のコードを応答に出すこと、Swallowed の発生（連投規制）、BBS_HEISA の 2 通りの読み方の統一、KB-39 の undefined は振る舞いを変えるので段 10 以降に残した。BoardRepository が handler の PostingText.settingTxtDefault を参照する依存は以前からのまま |
