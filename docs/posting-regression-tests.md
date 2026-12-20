# 投稿処理の回帰テスト：テスト層と golden の方針

投稿処理（`bbs.cgi`）の回帰テストの層分けと、プロトコル golden の更新・レビューの方針、`tests/snapshots/posting/` の移行状況（棚卸し表）をまとめる。
設計と判断の理由は [docs/design/issue-97-posting-snapshot-tests.md](design/issue-97-posting-snapshot-tests.md)（#97）にある。

## 位置付け

`tests/snapshots/posting/` と `PostingSnapshotSuite` は、DDD 化の際に入れた移行期の特性テストである。応答の HTML 全体と Thread DO・R2 の保存表現を全文一致で比べるので、無関係な変更でも多くのケースが壊れる。
各ケースが保証している振る舞いを、責務に合った層のテストへ移し、置き換えを確かめたものから削除する。件数の削減自体は目標にしない。

削除するケースは、次のいずれかを満たすこと。

- 同等のテストが別の層にある（下表の R・D・S・C・P・I）。
- 重複であることを示せる。
- 意図的な廃止（X）として、理由を棚卸し表に書いた。

## テスト層

| 記号 | 層 | 置き場 | 使う場面 |
| --- | --- | --- | --- |
| R | 既存の焦点テスト | `PostingSuite`・`PostingRequestSuite`・`domain/posting/*Suite` など | 同じ入力と期待をすでに確かめている |
| D | domain の MUnit | `common/src/test`・`bbs/src/test/.../domain` | 判定・変換・解析の規則、値の境界 |
| S | service の MUnit | `bbs/src/test/.../service` | 段の順序、拒否の優先順位、ポートへの引数 |
| C | シナリオ（明示アサーション） | `bbs/src/test/.../handler/posting/PostingScenarioSuite.scala` | HTTP からの通しの動作、障害注入、保存表現の特定項目 |
| P | プロトコル golden | `PostingProtocolGoldenSuite.scala` と `tests/golden/posting/*.json` | Monazilla の通信互換（応答のバイト列・ヘッダ・dat 行・subject 行） |
| I | workerd 統合テスト | `tests/integration/`（Vitest） | 保存・索引・原子性・同時実行、配信経路 |
| X | 意図的な廃止 | — | 理由を棚卸し表に書く |

- C と P は `PostingScenarioKit`（`bbs/src/test/scala/io/_3ch/bbs/handler/posting/`）で、固定時刻・固定乱数のもとで `Posting.entry` を実行する。準備用の関数（`existing`・`boardSetting`・`caps`・`failThread` など）は旧 `PostingSnapshotSuite` と同じ名前・意味である。
- 応答の分類（`PostingOutcome`）と保存の成否（`assertDat`）は別に確かめる。コピペ吸い込みは完了応答でも保存せず、保存後の段で失敗した投稿はエラー応答でも dat が保存済みである。
- dat の行と subject.txt の行は外部契約なので golden に入れてよい。Thread DO の log・settings・owner・hidden と R2 の内部キーは保存表現なので golden に入れず、必要なテストだけが明示アサーションで見る。保存表現の読み取りは `PostingScenarioKit` の観測関数（`ThreadObservation`・`Observation.r2`）に閉じ、それを読むテストは棚卸し表の「保存表現への依存」列に書く。
- 全 P と C の応答で、`content-length` が実際の応答バイト数と一致することを `assertContentLength` で確かめる（固定値は golden に入れない）。

## 実行

- 手元：`sbt commonJS/test bbs/test`（`bbs/test` は `common` のテストを実行しない。`common` に置いた移行先も実行するため両方を指定する）。投稿の層だけなら `sbt "bbs/testOnly io._3ch.bbs.handler.posting.* io._3ch.bbs.handler.PostingSnapshotSuite"`。
- CI：`.github/workflows/ci.yml` の `sbt commonJS/test bbs/test` の段（Ubuntu・Windows）。I は `npm run test:integration:run` で実行される。

## golden の更新・レビュー方針

- golden（`tests/golden/posting/*.json`）は外部契約が変わるときだけ更新する。更新する PR には、どの契約がなぜ変わったか、関連 Issue、対象の golden の一覧を書き、差分をレビューする。
- 全件の再生成をしない。`PostingProtocolGoldenSuite` の `UpdateTargets` に更新する golden の名前を書き、`sbt "bbs/testOnly io._3ch.bbs.handler.posting.PostingProtocolGoldenSuite -- --include-tags=update-golden"` を実行する。更新後は `UpdateTargets` を空に戻す（Scala.js の munit ランナーは独自の引数をスイートに渡さないため、対象はソースで指定する）。
- golden に入れるのは、status・ヘッダ（`content-type`・`x-threadkey`・`x-resnum`・`set-cookie`）・復号した本文・Shift_JIS の応答のバイト列（`bodySjisBase64`）・追記された dat 行（`datFrom` 行目から末尾まで）・対象の板の subject の行である。
- 識別子のバイト列をそのまま固定する golden は `create-web` と `create-sjis` の 2 件に限る。他の golden は、名前欄の最初の `</b>(…)<b>` の括弧内が識別子の形（`国.県.市 AS-UA`）のときだけ `<識別子>` に置き換えて保存し、形を確かめる。`(★)`・`(主)` などの固定の表示は置き換えない。#58・#74 で識別子の仕様が変わるときは、その Issue の PR でこの 2 件と形の検査を理由を付けて更新する。
- 保存形式の変更（#72・#75）では golden を更新しないことを確認の基準にする。更新が必要になったら、golden に保存表現が混ざっているので、その項目を golden から外す。
- `tests/golden/posting/` には UTF-8 の JSON だけを置き、改行は LF に固定する（`.gitattributes`）。Shift_JIS のバイト列は Base64 で持つ。
- 旧スナップショット（`tests/snapshots/posting/`）の一括再生成（`--include-tags=update`）は、移行の途中でも回帰を隠すので行わない。食い違いを見つけたら、本番の不具合なら `docs/既知不具合台帳.md` に記録して別 Issue にし、期待値の誤りならそのケースだけを理由付きで更新する。

## 移行の計画と状況

5 段階の PR で進める（設計書 §7.3 Q8）。各段で、削除するケースの保証が置き換え先で失敗として検出できることを確かめ、その結果を PR に書く。

| 段 | 対象 | 状況 |
| --- | --- | --- |
| 1 | 共通キット・golden・本文書・CI の段・既知不具合の記録、F01 | F01 まで実施（下記）。初版 golden の残り 6 件は、元のケースが属するファミリーの段で足す |
| 2 | F02〜F05（入力検査系） | 未着手 |
| 3 | F06〜F10・F13〜F17（規則系） | 未着手 |
| 4 | F11・F12（F11 のアカウント関連は #112 の取り込み後） | 未着手 |
| 5 | F08・F18・F19 の I、`PostingSnapshotSuite` の廃止 | 未着手 |

- #112（PHOEBE の再設計）は人間が主導する。旧認証仕様に依存するケース（`PostingUser`・アカウント・PHOEBE）は #112 の取り込みまでスナップショットに残し、取り込み後に棚卸しし直す。#72 のストレージ変更とも競合させない。
- `error-moderation-r2-failure` は応答を返さず例外で終わる。現行の振る舞いとして区別して保持する（`docs/既知不具合台帳.md` の KB-45）。

### 段 1 の記録

- ベースライン（2026-12-21、移行前の develop）：`PostingSnapshotSuite` の 215 ケースすべてが一致した。
- F01 の 11 ケースを移した。golden 4 件（`create-web`・`create-sjis`・`reply-web`・`reply-sjis`）は、旧スナップショットの応答（`content-length` 以外のヘッダ・本文・Shift_JIS のバイト列）、dat 行、subject の行と一致することを確かめてから生成した。golden から外した項目のうち、`content-length` は `assertContentLength`、dat の追記と書き込み先でないスレッドの dat が変わらないことは `assertDat`、headline は `PostingProtocolGoldenSuite` と `PostingScenarioSuite` の明示アサーションで確かめる。スレ立てで作られる log・settings・owner と R2 の索引（過去ログ目次・subback）は F01 の保証ではなく、F09（log）・F07（設定）・F11（スレ主）・F08（索引）のケースがスナップショットに残って引き続き確かめている。それらは各ファミリーを移すときに移す。
- 置き換え先が失敗として検出できることの確認：`SageRule.sage` を一時的に「スレ立てでも sage にする」「大文字の SAGE も sage にする」に変えると、`PostingScenarioSuite` の `create-web-sage`・`create-sjis-sage`・`reply-web-sage-upper` が失敗した（変更は戻した）。

## 棚卸し表

移行先と保存表現への依存は、各ケースを移すときにケース単位で記録する。ファミリーごとの保証内容と移行先の方針は設計書 §3.5 の表にある。

| ケース | ファミリー | 移行先 | 置き換え先と保証 | 保存表現への依存 | 状態 |
| --- | --- | --- | --- | --- | --- |
| `create-sjis` | F01 | P | golden `create-sjis`（Shift_JIS の完了応答のバイト列・専ブラ向け Set-Cookie・>>1 の dat 行。識別子も固定） | なし | 移行済み（段 1） |
| `create-sjis-sage` | F01 | C | `PostingScenarioSuite`：スレ立ての sage は dat に残らず headline を更新 | R2 の `headline.txt` | 移行済み（段 1） |
| `create-web` | F01 | P | golden `create-web`（UTF-8 の完了応答・Set-Cookie・>>1 の dat 行・subject の行。識別子も固定） | なし | 移行済み（段 1） |
| `create-web-named` | F01 | C | `PostingScenarioSuite`：名前欄が入力の名前、スレ立てのメール欄は dat に残らない | R2 の `headline.txt` | 移行済み（段 1） |
| `create-web-sage` | F01 | C | `PostingScenarioSuite`：同上（UTF-8） | R2 の `headline.txt` | 移行済み（段 1） |
| `reply-sjis` | F01 | P | golden `reply-sjis`（Shift_JIS の返信完了のバイト列。識別子は形の検査） | なし | 移行済み（段 1） |
| `reply-sjis-sage` | F01 | C | `PostingScenarioSuite`：返信の sage は bump せず headline を作らない（Shift_JIS） | R2 の `headline.txt` | 移行済み（段 1） |
| `reply-web` | F01 | P | golden `reply-web`（UTF-8 の返信完了・>>2 の dat 行。識別子は形の検査） | なし | 移行済み（段 1） |
| `reply-web-sage` | F01 | C | `PostingScenarioSuite`：同上（UTF-8） | R2 の `headline.txt` | 移行済み（段 1） |
| `reply-web-sage-upper` | F01 | C | `PostingScenarioSuite`：大文字の SAGE は sage にならない（bump・headline 更新） | R2 の `headline.txt` | 移行済み（段 1） |
| `reply-web-subject-ignored` | F01 | C | `PostingScenarioSuite`：返信の題名欄は無視し、既存スレの題名を変えない | R2 の `headline.txt` | 移行済み（段 1） |
| `create-referer-io` | F02 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-referer-local` | F02 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-client-ip` | F02 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-content-type` | F02 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-content-type-missing` | F02 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-method` | F02 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-multiple` | F02 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-referer` | F02 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-referer-missing` | F02 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-referer-port` | F02 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-ua-long` | F02 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-ua-nonascii` | F02 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-ua-short` | F02 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-board-name-filtered` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-key-with-subject` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-other-board` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-time-nondigits` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-board-id-invalid` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-board-id-invalid-cap` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-empty-board` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-empty-message` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-empty-submit` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-forbidden-board` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-missing-subject` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-missing-subject-key` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-no-submit` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-sjis-from-web` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-sjis-from-web-other-submit` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-time-empty` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-time-letters` | F03 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-admin-message` | F04 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-long-message-ok` | F04 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-board-limits` | F04 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-board-limits-nan` | F04 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-mail-too-long` | F04 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-message-too-long-board` | F04 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-message-too-long-create` | F04 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-message-too-long-reply` | F04 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-name-too-long` | F04 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-subject-too-long` | F04 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-too-many-lines` | F04 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-lines-custom` | F04 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-lines-ok` | F04 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-br-in-fields` | F05 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-escape` | F05 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-fake-cap` | F05 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-multiline` | F05 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-trip-discarded` | F05 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-trip-entity` | F05 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-trip-key-long` | F05 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-trip-discarded` | F05 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-cap-hashed` | F06 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-cap-strong` | F06 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-cap-strong-sjis` | F06 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-cap-weak` | F06 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-cap-weak-named` | F06 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-cap-wrong` | F06 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-trip-cap` | F06 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-cap-strong` | F06 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-cap-weak` | F06 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-cap-weak-sage` | F06 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-board-settings-order` | F07 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-board-title-empty` | F07 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-max-menu-thread` | F07 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-noname-board` | F07 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-noname-thread` | F07 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-thread-settings-override` | F07 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-archive-existing` | F08 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-headline-existing` | F08 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-subback-existing` | F08 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-cf-missing` | F09 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-cf-overseas` | F09 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-client-hints` | F09 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-client-hints-full` | F09 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-cookie` | F09 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-forwarded` | F09 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-forwarded-same-ip` | F09 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-ipv6` | F09 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-ipv6-short` | F09 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-no-ip` | F09 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-id-group-reset` | F10 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-shikibetsu-as` | F10 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-shikibetsu-city` | F10 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-shikibetsu-empty` | F10 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-shikibetsu-ken` | F10 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-shikibetsu-other` | F10 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-shikibetsu-raw` | F10 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-name-id-anonymous` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-name-id-cap` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-name-id-escape` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-name-id-user` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-name-id-word` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-nusi-cap-owner` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-showid-field` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-name-id-user` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-nusi-account` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-nusi-account-other` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-nusi-board-disabled` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-nusi-cap` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-nusi-ip` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-nusi-ipv6-prefix` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-nusi-no` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-nusi-other-client` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-nusi-other-ip` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-nusi-thread-disabled` | F11 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-924` | F12 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-global-900-cap` | F12 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-global-924-cap` | F12 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-global-9240-not-command` | F12 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-newthread-command` | F12 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-newthread-command-literal-br` | F12 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-newthread-command-no-nine` | F12 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-global-924-reply-not-cap` | F12 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-global-create-not-cap` | F12 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-global-empty-message` | F12 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-global-900` | F12 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-global-924-cap` | F12 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-moderation-cap` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-moderation-decoded` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-moderation-mark` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-moderation-ngword-mark` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-moderation-ngword-pass` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-moderation-no-madakana` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-moderation-other-board` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-moderation-saku` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-moderation-broken-action` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-moderation-broken-regex` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-moderation-broken-rules` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-moderation-deny-host` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-moderation-deny-md5` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-moderation-ngword` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-moderation-ngword-deny-cgi` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-moderation-r2-failure` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-moderation-tatedame` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-moderation-tor` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-moderation-mark-sjis` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-moderation-tatedame` | F13 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-live` | F14 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-force-sage` | F14 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-force-sage-not-yet` | F14 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-live-age` | F14 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-live-sage` | F14 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-live-thread` | F14 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-post-rate-live` | F14 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-creation-after-reset` | F15 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-creation-as-only` | F15 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-creation-invalid-settings-cap` | F15 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-creation-limit-zero` | F15 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-creation-broad` | F15 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-creation-invalid-as-only` | F15 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-creation-invalid-format` | F15 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-creation-invalid-settings` | F15 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-creation-narrow` | F15 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-creation-same-title` | F15 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-creation-spaced-keys` | F15 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-creation-value-with-equals` | F15 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-heisa-board-uppercase` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-heisa-board-with-separator` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `create-heisa-thread-settings-only` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-heisa-board` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-heisa-board-reply` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-heisa-board-spaced` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-heisa-board-spaced` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-heisa-board-with-separator` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-heisa-thread` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-heisa-thread-angle-overridden` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-heisa-thread-empty` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-heisa-thread-first` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-heisa-thread-key-spaced` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-heisa-thread-key-trailing-space` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-heisa-thread-later-checked` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-heisa-thread-leading-space` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-heisa-thread-overridden` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-heisa-thread-spaced` | F16 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-post-rate-fr` | F17 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-post-rate-gontakure` | F17 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-post-rate-samba24` | F17 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-post-rate-thread` | F17 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-post-rate-cap` | F17 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-post-rate-copipe-log` | F17 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-post-rate-copipe-swallowed` | F17 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-post-rate-fr-level-zero` | F17 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-post-rate-samba24-log` | F17 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-post-rate-same-shiki` | F17 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-concurrent-creation` | F18 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-internal-update-thread-duplicate-legacy` | F18 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-internal-update-thread-full-no-newline` | F18 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-internal-update-thread-stopped` | F18 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-log-empty-line` | F18 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-log-no-title` | F18 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-thread-full` | F18 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-thread-hidden` | F18 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-thread-missing` | F18 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-998` | F18 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `reply-legacy-import` | F18 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-internal-archive-conflict` | F19 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-internal-board-settings` | F19 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-internal-headline` | F19 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-internal-headline-reply` | F19 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-internal-subback-conflict` | F19 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-internal-subback-read` | F19 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-internal-thread-read-create` | F19 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-internal-thread-read-reply` | F19 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
| `error-internal-update-thread-fail` | F19 | 未定 | — | — | 未移行（`PostingSnapshotSuite`） |
