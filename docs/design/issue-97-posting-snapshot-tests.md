詳細設計書：投稿スナップショットテストの再編（焦点を絞った回帰テスト・統合テストへの移行）

- 設計者：Claude（夜間タスク）
- 関連Issue：#97（関連 #25、#72、#75、#29、#58、#74）
- 関連する機能要件・外部設計：
  - Issue #97 本文（背景・問題点・提案・タスク・受け入れ条件）
  - `AGENTS.md` §5（Monazilla 互換：dat 5 フィールド、`<!-- 2ch_X:error -->`、HTTP 200、Shift_JIS）、§6（検証手順）
  - `docs/bbs-cgi-ddd-refactoring-plan.md`・`docs/bbs-cgi-ddd-refactoring-review.md`（スナップショット導入の経緯と更新手順）
  - `docs/sjis差異一覧.md`、`docs/既知不具合台帳.md`（KB-03・KB-24・KB-39 などテストが固定している既知の癖）

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - `tests/snapshots/posting/` の 215 ケース（`create-*` 81、`reply-*` 55、`error-*` 79、約 1.2 MB）を「移行期の特性テスト」と位置付け、各ケースが保証している振る舞いを、責務に合った層のテストへ移す。
  - 移行後は、外部契約（Monazilla の応答バイト列・ヘッダ・dat 行・subject 行）だけを小さく意図的な golden で固定し、それ以外は明示的なアサーションで確かめる。
  - 置き換えが確認できたスナップショットから削除し、最後に `PostingSnapshotSuite` を廃止（または残りの保証だけを持つ形に縮小）する。
- 入出力
  - 入力：既存の 215 ケースの定義（`PostingSnapshotSuite.cases`）と期待値 JSON。
  - 出力：
    1. 棚卸し表（ケースごとの保証内容・置き換え先・状態・保存表現への依存の有無）
    2. 焦点を絞った MUnit テスト（ドメイン・サービス・シナリオ）
    3. プロトコル golden（少数の JSON）
    4. workerd 統合テスト（#25 の Vitest 基盤上）
    5. テスト層の境界と golden 更新・レビュー方針の文書
- 業務ルール（Issue の受け入れ条件をそのまま設計上の規則にする）
  - R1：削除するケースは「同等のテストがある」「重複であることを示せる」「意図的な廃止を理由付きで記録した」のいずれかを満たす。
  - R2：Monazilla の通信互換（応答ヘッダ、成功・エラーのマーカー、文字コード）は golden または明示アサーションで引き続き守る。
  - R3：保存形式（Thread DO の log・settings・owner、R2 の内部キー）を変えても、無関係なプロトコル golden を作り直さなくて済む。
  - R4：golden の更新は小さく、理由を付けてレビューする。一括再生成で回帰を隠さない。
  - R5：件数の削減自体は目標にしない。
- 制約事項
  - 本番コード（`bbs/src/main`）の振る舞いは変えない。テストの再編だけを行う。テストが現行の振る舞いと食い違っていたら、直さずに既知不具合台帳に記録し、別 Issue にする。
  - 依存を追加しない（MUnit・既存の `DurableTestKit`・`HandlerTestKit`、#25 で導入される Vitest 基盤を使う）。
  - 永続化・原子性の確認を workerd に移す部分は #25（PR #105）の取り込み後に行う。
- 対象範囲
  - 対象：`PostingSnapshotSuite` と `tests/snapshots/posting/*.json`、その置き換え先のテスト、関連文書。
  - 対象外：投稿処理の仕様変更、#58・#74（識別子の変更）、#29（`!newthread`）、#75（認証の再設計）の実装。

1.2 既存実装

- 関連するクラス・モジュール・関数
  - `bbs/src/test/scala/io/_3ch/bbs/handler/PostingSnapshotSuite.scala`（764 行）
    - `Case`：フォーム・ヘッダ・`cf`・Shift_JIS・乱数・利用者・準備処理・対象板
    - `run`：`withFixedTime`・`withRandom` で `Posting.entry` を呼ぶ。応答（status・全ヘッダ・本文 Base64・復号した本文）、Thread DO の dat・log・settings・owner、Board DO の subject、R2 の索引（`<板>/thread/<4桁>/subject.txt`・`<板>/thread/subject.txt`・`headline.txt`）を JSON にして全文一致で比べる
    - 更新は `--include-tags=update` で全件を書き直す
  - 既存の焦点テスト（重複の確認先）
    - handler：`PostingSuite`（100 件。`checkRequest`・`readForm`（エスケープ・トリップ破棄・偽キャップ）・`checkFieldSize`（4096/65536・行数・64 字）・`processCap`・`makeShikibetsu`・`!id` とスレ主表示（約 25 件）・全板共通スレ 924/900・`BBS_LIVE` の sage・`boardSettings`・dat 行形式・応答マーカー・スレ立て規制）、`PostingOwnerCompatibilitySuite`、`PostingTextSuite`
    - service：`PostingServiceSuite`（61 件）、`PostingRequestSuite`（検査の順序、Referer のホストとポート、content-type、UA の長さ）、`PostingModerationSuite`、`PostingFormDecoderSuite`、`PostingRequestSuite`
    - domain：`domain/posting/*Suite`（`FormSanitizerSuite`・`PostFormLimitsSuite`・`PostRoutingSuite`・`GlobalThreadSuite`・`NusiMarkSuite`・`ThreadOwnerSuite`・`NameCommandsSuite`・`ReplyThreadSuite`・`KeyIpSuite` など）、`domain/posting/moderation/*Suite`（連投規制・スレ立て規制・規制ルール）
    - view：`views/monazilla/PostingViewsSuite`
    - 統合：`tests/post-rate.integration.test.js`、`tests/storage-atomicity.integration.test.js`、`tests/monazilla-routing.integration.test.js`（#25 で `tests/integration/` の Vitest に移る）
    - golden：`tests/golden/`（Shift_JIS 変換表・ハッシュなど。JVM・JS の両方から読む共有 golden の置き場）。投稿のプロトコル golden も、既存の共有 golden と同じ置き場の `tests/golden/posting/` に置く
- 現状の実装・仕様
  - 215 ケースのうち 214 ケースは応答を返し、1 ケース（`error-moderation-r2-failure`）は応答を返さず例外（`failure`）を記録している。
  - 応答の内訳：UTF-8 が 206、Shift_JIS が 8（成功 6・エラー 2）。
  - 大きいファイル：`error-message-too-long-create`（約 156 KB）、`create-admin-message`（約 143 KB）、`create-long-message-ok`（約 134 KB）。この 3 件で全体の約 3 割を占める。
  - `.gitattributes` が `tests/snapshots/** text eol=lf` を指定している。
- 再利用する処理
  - `PostingSnapshotSuite` の `Case` と準備用の関数（`existing`・`boardSetting`・`r2`・`caps`・`priorPost`・`failThread`・`failR2Get`・`conflictOnR2Get`・`ownThread`・`globalThread`）、`makeRequest`、`run` の実行部分を、テスト用の共通キットに切り出して使い続ける。
  - `HandlerTestKit`（`withFixedTime`・`withRandom`・`fut`・`sjisBytes`）、`DurableTestKit`。
- 変更・削除する処理
  - `PostingSnapshotSuite` は段階的にケースを減らし、空になったら削除する。
  - `tests/snapshots/posting/*.json` は置き換え済みのものから削除する。
  - 文書：`docs/v6s実装メモ.md` の `PostingSnapshotSuite` の説明、`docs/bbs-cgi-fp-refactoring-plan.md` の「スナップショットと golden を再生成せずに通す」などの参照を、新しいテスト層に合わせて直す。履歴文書（`bbs-cgi-ddd-refactoring-review.md` など）の記録は書き換えない。
- 既存機能への影響
  - 本番コードへの影響はない。
  - 以後、投稿処理を変える PR は、215 件の全文一致ではなく、該当する焦点テストと少数の golden で確かめることになる。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

- 本番のストレージは変えない。テストでは次を読む。
  - Thread DO（`DurableTestKit` のスタブ、または workerd の実 DO）：`getDat`・`getLog`・`getSettings`・`getOwner`
  - Board DO：`getSubject`
  - R2（テスト用）：`headline.txt` と過去ログ索引
- 方針
  - dat の行と subject.txt の行は Monazilla の外部契約なので、golden とシナリオテストの両方で照合してよい。
  - log・settings・owner、R2 の内部キーは保存表現なので、必要なテストだけが必要な項目を明示アサーションで見る。golden には入れない（R3）。
  - DO から観測した dat・subject の行は「行の生成」の保証であり、専ブラに配信されるバイト列の保証ではない（`DatHandler` は `getPublicData` を読み、`SubjectHandler` は全板共通スレを加え、どちらも配信時に Shift_JIS に変換する）。配信の保証は、workerd 統合テスト（I）で投稿後に公開 GET（`/<板>/dat/<key>.dat`・`/<板>/subject.txt`）を行い、代表ケースで確かめる（§3.5 の「配信の確認」）。workerd では時刻を固定できない（`Posting.entry` は `Clock.system` を使う）ので、I は golden のバイト列との完全一致ではなく、§3.5 の「動的項目の比較規則」で比べる。

2.2 データ型

該当なし（本番のデータ型を追加・変更しない。テスト用の型は §3.2 に書く）。

2.3 インターフェース

該当なし（Repository・DO の関数を追加・変更しない）。

2.4 データ整合性

- 本番のトランザクション境界は変えない。
- 本節と §3.5「配信の確認」の I のテスト（書き込み時ガード、公開 GET）と、§3.2 の `assertContentLength` は、現行のスナップショットが直接は確かめていない保証を足すものである。範囲は §7.3 Q10 で確認する。
- dat 保存と索引更新の順序、満杯の判定などの原子性・保存の意味論は、workerd 統合テスト（#25 の基盤）で確かめる（§3.5 の移行先 I）。
- 「既存キーの拒否」と「同時書き込み」は別の保証として扱う。
  - `error-concurrent-creation` は、固定時刻のキーに dat を事前投入し、`PostingService.threadSettings` の事前チェックで拒否されるケースである。これは既存キーの拒否として C に残す。
  - 書き込み時のガード（`Thread.addRes` 内の `ThreadWriteGuard.check`、ロック内）は、事前チェックを通過した後に同じキーへスレ立てが重なる場合の保証である。実 DO への並行 HTTP リクエストでは、両者が同じ秒に入り事前チェックを通過することを保証できないので、HTTP の並行実行では確かめない。I では、同じキーを確定させたうえで Thread DO の `addRes` をスレ立てとして 2 回呼び、1 回だけ成功し、もう 1 回は拒否され、dat が 1 行だけであることを確かめる。`addRes` は `locked` で直列化されるので、2 回を同時に発行するテストは、ロックによる直列化とロック内のガードの確認になる。
- 障害時に残る更新は、応答の分類と別に `assertDat`・subject・R2 の明示アサーションで確かめる。`PostingService` は `updateThread`（dat・subject）→ `updateSubback`（スレ立てのみ。過去ログ目次 `<板>/thread/subject.txt` と subback `<板>/thread/<4桁>/subject.txt`）→ `updateHeadline`（sage でなければ `headline.txt`）の順に進み、途中の段で失敗すると以降の段を行わない。現行のスナップショットが示す、失敗した段ごとの状態は次のとおり（先頭 4 件はスレ立て、最後の 1 件は返信。どれも dat は 1 行追記、subject は bump 済み）。

  | ケース | 失敗する段 | 過去ログ目次 | subback | headline |
  | --- | --- | --- | --- | --- |
  | `error-internal-subback-read` | subback の読み込み | 変更なし | 変更なし（事前投入のまま） | 変更なし |
  | `error-internal-archive-conflict` | 過去ログ目次の書き込み（etag 競合） | 変更なし（事前投入のまま） | 作られない | 変更なし |
  | `error-internal-subback-conflict` | subback の書き込み（etag 競合） | 変更なし | 変更なし（事前投入のまま） | 変更なし |
  | `error-internal-headline` | headline の読み込み | 更新済み | 更新済み | 変更なし |
  | `error-internal-headline-reply` | headline の読み込み（返信。subback の段は無い） | 対象外 | 対象外 | 変更なし |

  C では、この 5 件について dat（`Appended(1)`）・subject の行・R2 の各キーの値（事前投入のままか、更新済みか、無いか）を明示アサーションで確かめる。R2 の内部キーは保存表現なので golden にしない（R3）。
- 障害注入（DO・R2 の失敗、etag 競合）は workerd では再現が難しい。そのため `DurableTestKit` を使うシナリオテスト（移行先 C）に残す。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール（すべてテストコード） | 責務 | 層 | 依存先 |
| --- | --- | --- | --- |
| `handler/posting/PostingScenarioKit`（新規、`bbs/src/test`） | 旧 `PostingSnapshotSuite` の `Case`・準備用の関数・実行部分を共通化する。実行結果を型付きの `Observation` で返す | handler 層のテスト支援 | `Posting.entry`、`HandlerTestKit`、`DurableTestKit`、`SjisEncoding` |
| `handler/posting/PostingScenarioSuite`（新規） | 外部契約以外の結果（sage と headline、索引の行、log の特定項目、拒否理由）を明示アサーションで確かめる | handler 層のテスト | `PostingScenarioKit` |
| `handler/posting/PostingProtocolGoldenSuite`（新規） | Monazilla の通信互換を少数の golden で固定する | handler 層のテスト | `PostingScenarioKit`、`tests/golden/posting/*.json` |
| 既存の domain・service の Suite | 規則の判定・オーケストレーションを焦点を絞って確かめる（不足分をここに足す） | domain / service | 既存どおり |
| `tests/integration/posting.test.js`（新規、#25 の基盤） | 実 workerd で、保存・索引・原子性・同時実行を確かめる | 統合 | #25 の `useWorker` |
| `PostingSnapshotSuite`（縮小のち削除） | 未移行のケースだけを保持する | handler 層のテスト | `PostingScenarioKit` |

3.2 データ型

```scala
package io._3ch.bbs.handler.posting

/** 1 回の投稿シナリオの入力。旧 PostingSnapshotSuite.Case と同じ項目 */
final case class Scenario(
    name: String,
    fields: Seq[(String, String)] = Nil,
    headers: Seq[(String, String)] = Nil,
    removeHeaders: Set[String] = Set.empty,
    cf: Option[Seq[(String, String)]] = None,
    sjis: Boolean = false,
    submit: Option[String] = Some("書き込む"),
    method: String = "POST",
    random: Double = 0.5,
    user: Option[PostingUser] = None,
    setup: Env => Future[Unit] = _ => Future.unit,
    boards: Seq[String] = Seq("sample")
)

/** 応答。content-type の charset に従って本文を復号した text と、元のバイト列を持つ */
final case class ProtocolResponse(status: Int, headers: Vector[(String, String)], bytes: Vector[Byte], text: String) {
  def header(name: String): Option[String]
}

/**
 * 応答だけから読み取る、専ブラから見た投稿の結果。保存の成否は表さない
 * （コピペ吸い込みは完了応答でも保存しない。内部エラーでも保存済みの場合がある）
 */
enum PostingOutcome {

  /** x-threadkey・x-resnum が付いた完了応答 */
  case CompletionResponse(threadKey: String, resNum: Int)

  /** `<!-- 2ch_X:error -->` 付きの拒否。message はマーカーを除いた本文 */
  case Rejected(message: String)

  /** どちらでもない応答 */
  case Other
}

/**
 * Thread DO の観測値。dat は外部契約、それ以外は保存表現。
 * datText は getDat() が返した文字列そのもの（末尾改行の有無を含む）。datLines は datText を "\n" で区切った行で、
 * 末尾が改行のときの最後の空要素は含めない。空文字列は 0 行とする
 */
final case class ThreadObservation(datText: String, logLines: Vector[String], settings: String, owner: Option[OwnerObservation]) {
  def datLines: Vector[String]
}

/** スレ主の記録（Thread DO の owner）。保存表現なので、スレ主表示のテストだけが読む */
final case class OwnerObservation(ip: String, shikibetsu: String, account: String)

/**
 * シナリオの実行結果。response が Left なら Posting.entry が例外で終わった。
 * datBefore は setup 後・実行前に、現行の threadJson と同じく env.threadInstance(name).getDat() を
 * 引数なしで呼んで読んだ dat の文字列そのもの（スレッドごと。末尾改行の有無を含む）。引数を渡すと過去ログ取り込み（importLegacy）が走り
 * 状態が変わるので渡さない
 */
final case class Observation(
    response: Either[String, ProtocolResponse],
    datBefore: Map[String, String],
    threads: Map[String, ThreadObservation],
    subjects: Map[String, Vector[String]],
    r2: Map[String, Option[String]]
)

/** プロトコル golden の 1 ファイル（tests/golden/posting/<name>.json） */
final case class ProtocolGolden(
    name: String,
    status: Int,
    headers: Vector[(String, String)],
    body: String,
    bodySjisBase64: Option[String],
    datFrom: Int,
    datTail: Vector[String],
    subject: Vector[String]
)

/** dat の保存についての期待。応答の分類（PostingOutcome）とは独立に確かめる */
enum DatExpectation {

  /**
   * 実行前の dat の後ろに count 行だけ追記された（拒否・コピペ吸い込みは count = 0）。
   * count = 0 は実行前後の datText が完全に一致すること（末尾改行の追加も不一致にする）。
   * count > 0 は、実行後の datText が実行前の datText で始まり、残りが改行で終わる count 行であること
   */
  case Appended(count: Int)

  /**
   * 実行後の datText 全体が text と完全に一致する（過去ログ取り込みなど、実行前の DO に無い行が加わるケース。
   * 拒否されても取り込んだ行が残るケースを含む）
   */
  case Exactly(text: String)
}
```

- `ProtocolGolden.headers` に入れるのは、`content-type`・`x-threadkey`・`x-resnum`・`set-cookie` に限る。`content-length` の固定値は本文から決まるので golden に入れず、代わりに共通アサーション `assertContentLength`（§3.3）で「ヘッダがあり、値が実際の応答バイト数と一致する」ことを、P と C のすべての応答で確かめる。これで欠落や、Shift_JIS での文字数とバイト数の取り違えを検出する。
- `bodySjisBase64` は Shift_JIS の応答だけに付ける。UTF-8 の応答は `body` の一致でバイト列も決まる。
- `datFrom` は比較を始める dat の行番号（1 始まり）、`datTail` は実行後の dat の `datFrom` 行目から末尾までの行。`datFrom` は `datBefore` の行数 + 1 とする。行数は `ThreadObservation.datLines` と同じ規則（空文字列は 0 行）で数える（スレ立ては 1、n 行の既存スレへの返信は n + 1）。`ProtocolGolden.from` はこの規則で `datTail` を導き、実行後の `datText` が実行前の `datText` で始まらない（追記でない）ときは `Left` を返す。`datTail` は行の配列なので末尾改行の有無を持たない。そのため P のケースでも `assertDat(…, Appended(n))` を併せて呼び、追記した行が改行で終わることを確かめる。拒否のケースは `datTail` が空になる。過去ログ取り込み（`reply-legacy-import`）のように実行前の DO に無い行が加わるケースは golden にせず、C で `DatExpectation.Exactly` を使う。
- 引数なしの `getDat()` は過去ログ取り込みを起こさないので、`reply-legacy-import` の `datBefore` は空になる（`Exactly` で確かめる方針と合う）。`error-internal-update-thread-duplicate-legacy` も同じで、R2 にだけ置いた旧ログが書き込み判定時（`Thread` の `importLegacy`）に取り込まれた後で「同じkeyのスレッドが存在します」として拒否され、取り込んだ 1 行が dat に残る。これは `Appended(0)` ではなく、拒否応答と `Exactly`（取り込んだ旧ログの 1 行）で確かめる。
- 末尾改行の無い dat（`error-internal-update-thread-full-no-newline`：999 行目に改行が無い）は、行に分けると末尾改行の有無が失われる。`DatExpectation` と `ProtocolGolden.from` は `datLines` ではなく `datText` を比べるので、拒否時に改行が足される回帰も `Appended(0)` で検出できる。非表示のスレッドでは `getDat` が空を返すので、`Appended(0)` は何も検出しない。非表示のケース（`error-thread-hidden`）では `assertDat` に頼らず、拒否応答と、非表示の状態が変わらないことを確かめる。
- 対象スレッドの `datBefore` が無い（setup で触れていない）ときは、実行前の dat を空とみなし `datFrom` を 1 とする。
- `subject` は対象板の subject の行。

3.3 インターフェース

```scala
object PostingScenarioKit {

  /** 固定時刻・固定乱数で Posting.entry を実行し、応答と保存結果を観測する */
  def run(scenario: Scenario): Future[Observation]

  /** 応答を専ブラから見た結果に分類する。マーカーとヘッダだけを見て、HTML の他の部分には依存しない */
  def outcome(response: ProtocolResponse): PostingOutcome

  /** content-length ヘッダがあり、値が response.bytes の長さと一致することを確かめる。P と C のすべての応答に使う */
  def assertContentLength(response: ProtocolResponse)(using munit.Location): Unit

  /**
   * スレッド thread の dat が期待どおり保存された（または保存されなかった）ことを確かめる。
   * 応答の分類とは別に呼ぶ（完了応答でも保存しない場合、エラー応答でも保存済みの場合があるため）
   */
  def assertDat(observation: Observation, thread: String, expected: DatExpectation)(using munit.Location): Unit

  // 準備用の関数は旧スイートと同じ名前・意味で公開する
  def existing(settings: String = ..., dat: String = ..., bbs: String = "sample", extra: Seq[(String, js.Any)] = Nil, key: String = ExistingKey): Env => Future[Unit]
  def boardSetting(text: String, bbs: String = "sample"): Env => Future[Unit]
  def r2(key: String, text: String): Env => Future[Unit]
  def caps: Env => Future[Unit]
  def all(steps: (Env => Future[Unit])*): Env => Future[Unit]
  def priorPost(at: Double, scenario: Scenario): Env => Future[Unit]
  def priorReply(at: Double, headers: Seq[(String, String)] = Nil, fields: Seq[(String, String)] = Nil): Env => Future[Unit]
  def ownThread(headers: Seq[(String, String)] = Nil, user: Option[PostingUser] = None): Env => Future[Unit]
  def globalThread(key: String): Env => Future[Unit]
  def failThread(method: String, message: String): Env => Future[Unit]
  def failR2Get(key: String): Env => Future[Unit]
  def conflictOnR2Get(key: String): Env => Future[Unit]
}

object ProtocolGolden {

  /** 観測値から golden を作る。対象外のヘッダと保存表現は入れない */
  def from(name: String, observation: Observation, board: String, threadKey: String): Either[String, ProtocolGolden]

  /** キーの順序を固定し、末尾に改行を 1 つ付けた JSON にする（LF） */
  def render(golden: ProtocolGolden): String
}
```

- golden の更新は `--include-tags=update-golden` で行い、`PostingProtocolGoldenSuite` の golden だけを書き直す。Scala.js の munit ランナーは独自の引数をスイートに渡さない（`docs/bbs-cgi-ddd-refactoring-review.md`）ため、名前で絞る仕組みは引数ではなく、スイートのソース内の「更新対象の golden 名の一覧」（通常は空）で指定する。更新後の差分を PR に載せ、理由を書く（§3.5 の更新方針）。
- `ThreadObservation` の log・settings・owner は保存表現である。これを読むテストは「保存表現に依存するテスト」として棚卸し表に明記し、読み取りは `PostingScenarioKit` の型付きの観測関数だけを通す。#72・#75 で保存形式が変わったときは、`PostingScenarioKit` の観測関数を直せば済むようにする。

3.4 関数の組み合わせ

各ケースの移行（1 ファミリーずつ、1 つ以上の PR で行う）：

```text
for family in F01..F19:
  for case in family.cases:
    guarantee   <- 棚卸し表から保証内容を読む
    replacement <- 既存の焦点テストを探す（R）
                   なければ D/S/C/P/I のいずれかにテストを足す
    verify      <- 置き換え先のテストが、そのケースの保証を確かめることを確認する
                   （必要なら本番コードを一時的に壊し、置き換え先が失敗することを手元で確かめる。結果は PR に書く）
    delete      <- PostingSnapshotSuite.cases から外し、JSON を消す
    record      <- 棚卸し表の状態列を更新する
  sbt test・npm test・CI を通す
```

workerd に移すケース（移行先 I）は、#25 の取り込み後に `tests/integration/posting.test.js` を足してから削除する。

3.5 業務ロジック

移行先の記号

| 記号 | 移行先 | 使う場面 |
| --- | --- | --- |
| R | 既存の焦点テスト（重複） | 同じ入力と期待をすでに確かめている |
| D | domain の MUnit | 判定・変換・解析の規則 |
| S | service の MUnit（偽のポート） | 段の順序、拒否の優先順位、ポートへの引数 |
| C | `PostingScenarioSuite`（明示アサーション） | HTTP からの通し動作、障害注入、保存表現の特定項目 |
| P | `PostingProtocolGoldenSuite` | Monazilla の通信互換（バイト列・ヘッダ・dat 行・subject 行） |
| I | workerd 統合テスト（#25） | 保存・索引・原子性・同時実行 |
| X | 意図的な廃止 | 理由を棚卸し表に書く |

ファミリー別の棚卸し（全 215 ケース。各ケースの最終的な移行先は、実装時に棚卸し表へケース単位で記録する）

| ID | ファミリー | 件数 | ケース |
| --- | --- | --- | --- |
| F01 | 基本のスレ立て・返信（Web/専ブラ・sage） | 11 | `create-sjis`, `create-sjis-sage`, `create-web`, `create-web-named`, `create-web-sage`, `reply-sjis`, `reply-sjis-sage`, `reply-web`, `reply-web-sage`, `reply-web-sage-upper`, `reply-web-subject-ignored` |
| F02 | リクエスト検査（メソッド・ヘッダ・Referer・UA） | 13 | `create-referer-io`, `create-referer-local`, `error-client-ip`, `error-content-type`, `error-content-type-missing`, `error-method`, `error-multiple`, `error-referer`, `error-referer-missing`, `error-referer-port`, `error-ua-long`, `error-ua-nonascii`, `error-ua-short` |
| F03 | フォームの必須項目・板名・time・submit | 17 | `create-board-name-filtered`, `create-key-with-subject`, `create-other-board`, `create-time-nondigits`, `error-board-id-invalid`, `error-board-id-invalid-cap`, `error-empty-board`, `error-empty-message`, `error-empty-submit`, `error-forbidden-board`, `error-missing-subject`, `error-missing-subject-key`, `error-no-submit`, `error-sjis-from-web`, `error-sjis-from-web-other-submit`, `error-time-empty`, `error-time-letters` |
| F04 | 文字数・行数の上限 | 13 | `create-admin-message`, `create-long-message-ok`, `error-board-limits`, `error-board-limits-nan`, `error-mail-too-long`, `error-message-too-long-board`, `error-message-too-long-create`, `error-message-too-long-reply`, `error-name-too-long`, `error-subject-too-long`, `error-too-many-lines`, `reply-lines-custom`, `reply-lines-ok` |
| F05 | エスケープ・改行・偽キャップ・トリップ | 8 | `create-br-in-fields`, `create-escape`, `create-fake-cap`, `create-multiline`, `create-trip-discarded`, `create-trip-entity`, `create-trip-key-long`, `reply-trip-discarded` |
| F06 | キャップ | 10 | `create-cap-hashed`, `create-cap-strong`, `create-cap-strong-sjis`, `create-cap-weak`, `create-cap-weak-named`, `create-cap-wrong`, `create-trip-cap`, `reply-cap-strong`, `reply-cap-weak`, `reply-cap-weak-sage` |
| F07 | 板設定・スレ設定の反映 | 6 | `create-board-settings-order`, `create-board-title-empty`, `create-max-menu-thread`, `create-noname-board`, `reply-noname-thread`, `reply-thread-settings-override` |
| F08 | 索引（subject・subback・過去ログ目次・headline） | 3 | `create-archive-existing`, `create-headline-existing`, `create-subback-existing` |
| F09 | 接続元情報・ログ・Cookie | 10 | `create-cf-missing`, `create-cf-overseas`, `create-client-hints`, `create-client-hints-full`, `create-cookie`, `create-forwarded`, `create-forwarded-same-ip`, `create-ipv6`, `create-ipv6-short`, `create-no-ip` |
| F10 | 識別子（BBS_ID_SHIKIBETSU・ID_GROUP） | 7 | `create-id-group-reset`, `create-shikibetsu-as`, `create-shikibetsu-city`, `create-shikibetsu-empty`, `create-shikibetsu-ken`, `create-shikibetsu-other`, `create-shikibetsu-raw` |
| F11 | !id・スレ主表示 | 18 | `create-name-id-anonymous`, `create-name-id-cap`, `create-name-id-escape`, `create-name-id-user`, `create-name-id-word`, `create-nusi-cap-owner`, `create-showid-field`, `reply-name-id-user`, `reply-nusi-account`, `reply-nusi-account-other`, `reply-nusi-board-disabled`, `reply-nusi-cap`, `reply-nusi-ip`, `reply-nusi-ipv6-prefix`, `reply-nusi-no`, `reply-nusi-other-client`, `reply-nusi-other-ip`, `reply-nusi-thread-disabled` |
| F12 | 全板共通スレ・!newthread | 12 | `create-924`, `create-global-900-cap`, `create-global-924-cap`, `create-global-9240-not-command`, `create-newthread-command`, `create-newthread-command-literal-br`, `create-newthread-command-no-nine`, `error-global-924-reply-not-cap`, `error-global-create-not-cap`, `error-global-empty-message`, `reply-global-900`, `reply-global-924-cap` |
| F13 | 規制（deny.cgi・ngwords.cgi・Tor） | 20 | `create-moderation-cap`, `create-moderation-decoded`, `create-moderation-mark`, `create-moderation-ngword-mark`, `create-moderation-ngword-pass`, `create-moderation-no-madakana`, `create-moderation-other-board`, `create-moderation-saku`, `error-moderation-broken-action`, `error-moderation-broken-regex`, `error-moderation-broken-rules`, `error-moderation-deny-host`, `error-moderation-deny-md5`, `error-moderation-ngword`, `error-moderation-ngword-deny-cgi`, `error-moderation-r2-failure`, `error-moderation-tatedame`, `error-moderation-tor`, `reply-moderation-mark-sjis`, `reply-moderation-tatedame` |
| F14 | 実況・強制sage | 7 | `create-live`, `reply-force-sage`, `reply-force-sage-not-yet`, `reply-live-age`, `reply-live-sage`, `reply-live-thread`, `reply-post-rate-live` |
| F15 | スレ立て規制 | 12 | `create-creation-after-reset`, `create-creation-as-only`, `create-creation-invalid-settings-cap`, `create-creation-limit-zero`, `error-creation-broad`, `error-creation-invalid-as-only`, `error-creation-invalid-format`, `error-creation-invalid-settings`, `error-creation-narrow`, `error-creation-same-title`, `error-creation-spaced-keys`, `error-creation-value-with-equals` |
| F16 | 閉鎖（BBS_HEISA） | 18 | `create-heisa-board-uppercase`, `create-heisa-board-with-separator`, `create-heisa-thread-settings-only`, `error-heisa-board`, `error-heisa-board-reply`, `error-heisa-board-spaced`, `reply-heisa-board-spaced`, `reply-heisa-board-with-separator`, `reply-heisa-thread`, `reply-heisa-thread-angle-overridden`, `reply-heisa-thread-empty`, `reply-heisa-thread-first`, `reply-heisa-thread-key-spaced`, `reply-heisa-thread-key-trailing-space`, `reply-heisa-thread-later-checked`, `reply-heisa-thread-leading-space`, `reply-heisa-thread-overridden`, `reply-heisa-thread-spaced` |
| F17 | 連投規制 | 10 | `error-post-rate-fr`, `error-post-rate-gontakure`, `error-post-rate-samba24`, `error-post-rate-thread`, `reply-post-rate-cap`, `reply-post-rate-copipe-log`, `reply-post-rate-copipe-swallowed`, `reply-post-rate-fr-level-zero`, `reply-post-rate-samba24-log`, `reply-post-rate-same-shiki` |
| F18 | スレの状態（満杯・不在・非表示・壊れたdat・過去ログ取り込み） | 11 | `error-concurrent-creation`, `error-internal-update-thread-duplicate-legacy`, `error-internal-update-thread-full-no-newline`, `error-internal-update-thread-stopped`, `error-log-empty-line`, `error-log-no-title`, `error-thread-full`, `error-thread-hidden`, `error-thread-missing`, `reply-998`, `reply-legacy-import` |
| F19 | 内部エラー（DO・R2 の失敗と競合） | 9 | `error-internal-archive-conflict`, `error-internal-board-settings`, `error-internal-headline`, `error-internal-headline-reply`, `error-internal-subback-conflict`, `error-internal-subback-read`, `error-internal-thread-read-create`, `error-internal-thread-read-reply`, `error-internal-update-thread-fail` |

ファミリーごとの保証内容と移行先の方針（`PostingSuite` が既に確かめている部分は R として優先して使い、D/S/C には不足分だけを足す。ケース単位の対応は棚卸し表に書く）

| ID | 保証している振る舞い | 主な移行先 |
| --- | --- | --- |
| F01 | Web（UTF-8）と専ブラ（Shift_JIS）のスレ立て・返信の応答、dat 行、subject の bump、sage と headline | P：`create-web`・`create-sjis`・`reply-web`・`reply-sjis`。C：sage・SAGE・名前付き・返信で題名を無視（dat 行と headline の有無を明示アサーション） |
| F02 | `checkRequest` の拒否とその順序、ローカル Referer の許可 | R：`PostingRequestSuite`（順序・Referer のホストとポート・content-type・UA）と `PostingSuite` の `checkRequest` 群（`https://www.3ch.io` の許可を含む）。content-type 欠落・Referer 欠落が未確認なら `PostingRequestSuite` に足す。P：`error-method`（UTF-8 のエラー応答の代表） |
| F03 | フォームの必須項目・板名の検査・`time` の検査・`submit` による文字コード判定 | D/S：`PostingFormDecoderSuite`・`PostRoutingSuite`。P：`error-sjis-from-web`（Shift_JIS のエラー応答の代表） |
| F04 | 文字数・行数の上限と、>>1 の本文上限の拡張 | D：`PostFormLimitsSuite`。C：長大な本文は長さと先頭・末尾だけを確かめ、15 万字の期待値を持たない |
| F05 | HTML エスケープ・制御文字・改行・偽キャップ・トリップの破棄 | D：`FormSanitizerSuite`・`NameCommandsSuite`。P：`create-escape`（dat 行のエスケープは外部契約） |
| F06 | キャップ（弱・強・ハッシュ・誤り・Shift_JIS） | S：`PostingServiceSuite` のキャップ群。C：名前欄・識別子 `★`・sage との組み合わせ |
| F07 | 板設定・スレ設定の重ね合わせ、名無し・題名・並び順・`BBS_MAX_MENU_THREAD` | S＋C |
| F08 | 過去ログ目次・subback・headline の更新内容 | C：索引の行を明示アサーション。I：保存と更新順序 |
| F09 | 接続元（IPv6 正規化・転送ヘッダ・Client Hints・`cf` 欠落・海外・IP 無し・Cookie）とホスト表示・log | D/S：`KeyIpSuite` など。C：log の該当項目だけ（log は非公開の監査情報なので golden にしない） |
| F10 | `BBS_ID_SHIKIBETSU`・`BBS_ID_GROUP`/`BBS_ID_RESET` による識別子 | D/S。#58・#74 で変わる予定なので、現行仕様として最小限に固定する（§7.3 Q4） |
| F11 | `!id`・`showid`・スレ主表示（IP・アカウント・IPv6 /64・`!no`・キャップ・無効化） | D：`NusiMarkSuite`・`ThreadOwnerSuite`。S/C。アカウント関連は §7.3 Q3 |
| F12 | 全板共通スレ（924・900）と `!newthread` | D：`GlobalThreadSuite`。S/C。`!newthread` は #29（PR #110）と調整（§7.3 Q5） |
| F13 | deny.cgi・ngwords.cgi・Tor・mark・板ごとの免除・規則の破損・R2 障害 | S：`PostingModerationSuite`・`ModerationRuleSetSuite`。C：`reply-moderation-mark-sjis`、`error-moderation-r2-failure`（§7.3 Q6） |
| F14 | 実況（`BBS_LIVE`）の確率 sage・強制 sage | S（乱数と時刻はポート経由）＋C |
| F15 | スレ立て規制（狭域・広域・同題・AS 限定・設定不正・RESET） | R/D：`PostingSuite` のスレ立て規制群、`ThreadCreation*Suite`。不足分のみ追加 |
| F16 | `BBS_HEISA` の解析（空白・区切り・大文字・重複・後勝ち）と板・スレの閉鎖 | D：設定解析を表駆動のテスト 1 本にまとめる。C：板の閉鎖・スレの閉鎖を 1 件ずつ |
| F17 | 連投規制（Samba24・ごんたくれ・スレ単位・広域・log モード・コピペ吸い込み・キャップ・実況） | S：`PostingServiceSuite`・`PostRate*Suite`。I：既存の `tests/post-rate.integration.test.js`。C：`reply-post-rate-copipe-swallowed` は完了応答（`CompletionResponse`）でありながら `assertDat(…, Appended(0))` で保存されないことを確かめる |
| F18 | 満杯（1000）・998・不在・非表示・壊れた dat・既存キーへのスレ立て・停止・過去ログ取り込み・旧形式の重複 | C：拒否の結果と `assertDat(…, Appended(0))`。`error-concurrent-creation` は既存キーの事前チェックでの拒否として C に残す。`reply-legacy-import` と `error-internal-update-thread-duplicate-legacy` は `DatExpectation.Exactly` で取り込み後の dat 全体を確かめる（後者は拒否されても取り込んだ行が残る）。`error-internal-update-thread-full-no-newline` は `Appended(0)`（`datText` の完全一致）で末尾改行が足されないことを確かめる。I：保存の意味論（満杯の判定、過去ログ取り込み）と、`Thread.addRes` の書き込み時ガード（§2.4） |
| F19 | DO・R2 の失敗と etag 競合を内部エラーにすること（KB-39 を含む） | S：既存の「書き込みの失敗」「過去ログ目次の競合」。C：障害注入（workerd では再現が難しいため残す）。保存後の段で失敗する 5 件（`error-internal-subback-read`・`error-internal-archive-conflict`・`error-internal-subback-conflict`・`error-internal-headline`・`error-internal-headline-reply`）は、エラー応答でも dat・subject が更新済みであることを `assertDat(…, Appended(1))` と subject のアサーションで、R2 の部分更新を §2.4 の表のとおり確かめる |

プロトコル golden の対象（初版）

| golden | 元のケース | 固定する契約 |
| --- | --- | --- |
| `create-web` | 同名 | UTF-8 の完了応答、x-threadkey・x-resnum、Set-Cookie、>>1 の dat 行、subject の行 |
| `create-sjis` | 同名 | Shift_JIS の完了応答のバイト列、>>1 の dat 行、専ブラ向けの Set-Cookie（`Secure` を付けない） |
| `reply-web` | 同名 | UTF-8 の返信完了、>>2 の dat 行（メールと題名欄が空） |
| `reply-sjis` | 同名 | Shift_JIS の返信完了のバイト列 |
| `create-escape` | 同名 | dat 行のエスケープ |
| `create-cap-strong-sjis` | 同名 | Shift_JIS で送られたメール欄の強キャップの解釈と、dat 行の名前欄の文字列（`★` を含む）。配信バイト列での `★` の Shift_JIS 表現は、golden ではなく「配信の確認」で確かめる |
| `error-method` | 同名 | UTF-8 のエラー応答（HTTP 200 と `<!-- 2ch_X:error -->`） |
| `error-heisa-board-reply-monazilla`（新規） | `error-heisa-board-reply` を Monazilla の UA・Shift_JIS にしたもの | 専ブラが実際に受け取るエラー応答のバイト列（既存の Shift_JIS のエラー 2 件はブラウザの UA） |
| `error-sjis-from-web` | 同名 | Shift_JIS のエラー応答のバイト列 |
| `reply-moderation-mark-sjis` | 同名 | mark 付き投稿の Shift_JIS 応答 |

配信の確認（I、#25 の後）

- `create-sjis`・`reply-sjis`・`create-cap-strong-sjis` に相当する投稿を workerd で行い、`/<板>/dat/<key>.dat` の配信バイト列の末尾の行を、下の「動的項目の比較規則」で golden の `datTail` と比べる。`create-cap-strong-sjis` は、名前欄の `★`（Shift_JIS で 0x81 0x9A）が配信バイト列に含まれることも確かめる。キャップの設定は workerd のテスト用ストレージに事前投入する。3 件は同じ題名・同じ接続元でスレ立てするので、同じ秒のスレキーの衝突やスレ立て規制（狭域・同題）で互いに干渉しないよう、ケースごとに別の板（または #25 の基盤が用意する独立したストレージ）を使う。
- `/<板>/subject.txt` の配信バイト列が、golden の `subject` の行を含むことを確かめる。`SubjectHandler`（`BoardRepository.getMergedSubjects`）は 924 以外のすべての板に全板共通スレの行を結合し、整形と並べ替えも行うので、全板共通スレがある状態の板でその行が含まれることも 1 件確かめる。
- これらは DO 由来の golden を作り直さずに、配信経路（`getPublicData`・全板共通スレの追加・Shift_JIS 変換）の回帰を検出するためのものである。

動的項目の比較規則（I の配信の確認）

- workerd では時刻と乱数を固定できない。`Posting.entry` は `Clock.system`・`Random.system` を使い、`PostingService` はスレキーと投稿日時をその時刻から作る。本番コードを変えない（§1.1 制約事項）ので、テスト用の時刻注入は足さない。
- そこで I では、次の項目だけを動的項目として扱い、残りをバイト単位で比べる。
  - スレキー：応答の `x-threadkey` から取り、取得する URL と subject の行の `<key>.dat` に使う。
  - 日付欄（dat の 3 番目の欄）：golden では固定時刻の値なので、形式（`YYYY/MM/DD(曜) hh:mm:ss`）の一致だけを見る。
  - 名前欄の識別子：名前欄の最初の `</b>(…)<b>` の括弧内だけ。日付・接続元・UA・salt から決まる（workerd のテスト環境の salt は MUnit と異なる）ので、golden でそこが `★` などの固定値でなければ任意の文字列とみなす。名前欄の残り（名前の文字列、2 つ目以降の `(主)` などの固定の表示、キャップの `(★)`）はバイト単位で比べる。
- 比較は、配信バイト列を行（0x0A）で区切り、各行を `<>` のバイト列（0x3C 0x3E）で 5 欄に分けて（0x0A・0x3C・0x3E は Shift_JIS の 2 バイト目に現れないので、バイト列のまま区切ってよい）、日付欄は形式だけ、名前欄は識別子の括弧内を除いて、それ以外はすべて、golden の行を `SjisEncoding` で変換したバイト列と欄ごとに一致することを確かめる。golden の Shift_JIS 変換は MUnit 側（Scala）で行い、その結果を I が読む期待値ファイルとして golden と一緒に置く（JS 側で別の Shift_JIS 実装を使わない。`docs/sjis差異一覧.md` の差異で誤検出しないため）。期待値ファイルは golden と同じ `tests/golden/posting/` に置き、golden から `SjisEncoding` だけで生成する（手で編集しない）。golden を更新する PR では期待値ファイルも再生成して差分に含め、MUnit で golden と期待値ファイルが一致していること（再生成しても差分が出ないこと）を確かめる。ファイルの具体的な形式は段 5 の PR で決める。
- subject.txt の行（`<key>.dat<>題名 (レス数)`）は、スレキー以外に動的項目が無いので、そのまま比べる。

golden の更新・レビュー方針（文書化する内容）

- golden は外部契約が変わるときだけ更新する。更新する PR には、どの契約がなぜ変わったか、関連 Issue、対象の golden の一覧を書く。
- 全件の再生成をしない。更新タグは golden スイートだけに効かせ、更新対象を名前で絞れるようにする。
- 配信の確認用の期待値ファイル（§3.5「動的項目の比較規則」）は golden から生成するもので、golden と同じ PR で再生成し、一緒にレビューする。
- 保存形式の変更（#72・#75）では golden を更新しないことを確認の基準にする。更新が必要になったら、golden に保存表現が混ざっているので、その項目を golden から外す。
- `.gitattributes` に `tests/golden/posting/** text eol=lf` を足す（既存の指定は `tests/snapshots/**` だけで、Windows の `core.autocrlf=true` では CRLF に変わって比較に失敗しうる）。
- dat 行の識別子欄（例：`(JP.Tw.fv wA-…)`）は外部契約なので golden に含める。#58・#74 で識別子の仕様が変わるときは、dat を含む golden がすべて変わる。これは意図した契約の変更として、その Issue の PR で更新理由を書いて更新する。PON Cookie の値は IP と salt から決まり、保存形式には依存しない。

# 4. UI・画面項目

該当なし（テストの再編であり、画面を変えない）。

4.1 UI

該当なし（同上）。

4.2 画面項目

該当なし（同上）。

4.3 イベント・操作

該当なし（同上）。

4.4 画面状態

該当なし（同上）。

# 5. 異常系

［ベースラインで既存スナップショットが一致しない］

- 発生箇所：実装の最初の段（現行 develop で `PostingSnapshotSuite` を実行する）
- 発生条件：期待値 JSON と現行の振る舞いが違う
- エラー型・例外：MUnit の不一致
- 処理継続・中断：該当ケースの移行を止める。一致するケースの移行は続ける
- 利用者への通知：PR 本文と Issue コメントに、ケース名と差分の要約を書く
- データ・システム状態への影響：なし（テストのみ）
- 復旧方法：差分を調べ、本番の不具合なら既知不具合台帳に記録して別 Issue にする。期待値の誤りなら、理由を付けてそのケースだけ更新する（一括再生成はしない）

［置き換え先のテストが保証を確かめていない］

- 発生箇所：各ファミリーの移行
- 発生条件：置き換え先が、元のケースの入力・期待の一部しか見ていない
- エラー型・例外：レビューでの指摘、または本番コードを一時的に壊しても失敗しないこと
- 処理継続・中断：そのケースは削除しない
- 利用者への通知：PR 本文に記録する
- データ・システム状態への影響：なし
- 復旧方法：アサーションを足すか、C に残す

［#25 が取り込まれていない］

- 発生箇所：移行先 I のケース
- 発生条件：Vitest の統合テスト基盤がまだ develop に無い
- エラー型・例外：該当なし
- 処理継続・中断：I のケースは移行せず、スナップショットに残す
- 利用者への通知：棚卸し表で「保留（#25 待ち）」にする
- データ・システム状態への影響：なし
- 復旧方法：#25 の取り込み後に移行する

［並行する PR との衝突（#112・#110・#58・#74）］

- 発生箇所：F11・F12・F10 などの移行
- 発生条件：同じ投稿処理やテストを変える PR が先に取り込まれる
- エラー型・例外：マージ衝突、スナップショットの不一致
- 処理継続・中断：衝突するファミリーは後回しにする
- 利用者への通知：PR 本文と最終報告に書く
- データ・システム状態への影響：なし
- 復旧方法：先に取り込まれた変更に合わせて、該当ファミリーだけを移す

# 6. 非機能要件

性能・スケーラビリティ

- `sbt test` の時間を増やさない。長大な本文のケースは期待値の文字列比較をやめ、長さと先頭・末尾を見る。

CI での実行

- 現行の CI（`.github/workflows/ci.yml`）は `npm run test:prepare`（`sbt bbs/Test/fastLinkJS …` でテストをリンクするだけ）と Node のテストを実行し、`sbt test` を実行しない。したがって MUnit のテスト（現行の `PostingSnapshotSuite` を含む）は CI ではコンパイル・リンクだけが確かめられ、実行されない。
- 移行先のうち、D・S・C・P（MUnit）は手元の `sbt test`（または `sbt bbs/test`）で実行する。I（workerd）は、現行の `tests/*.integration.test.js`（`npm test` の `node --test tests/*.test.js` が CI で実行する）か、#25 で導入される `tests/integration/` の Vitest に置く。後者が CI で実行されるのは、#25 が CI に統合テストの段を足すことが前提である（現時点の develop には `tests/integration/` も、その段も無い）。
- 移行で CI の実行範囲が狭まることはない（現行のスナップショットも CI では実行されていない）。ただし P の golden を CI で守るには MUnit を CI で実行する必要があるので、§7.3 Q9 で確認する。

可用性・信頼性

- 本番コードを変えないので影響なし。各 PR で `sbt test`・`npm test`・CI（Ubuntu・Windows）を通す。

セキュリティ

- golden とテストに秘匿値を入れない。テストの `salt` などは既存の固定値を使う。log（非公開の監査情報）は golden に入れず、明示アサーションで必要な項目だけを見る。

保守性・拡張性

- 保存形式の変更（#72・#75）でプロトコル golden を作り直さずに済む（R3）。
- 1 つの変更で壊れるテストを、その変更に関係する層に限る。

互換性

- Monazilla の通信互換は P の golden と `PostingSuite` の既存テストで守る（R2）。既知の癖（KB-03・KB-24 など）を固定しているテストは、癖として残す。

アクセシビリティ

- 該当なし（画面を変えない）。

運用・監視

- 該当なし（テストのみ）。

リソース・コスト

- リポジトリの約 1.2 MB のスナップショットが減る。golden は 10 ファイル程度を目安とし、長大な本文を含めない。

# 7. その他

7.1 テスト観点

- 正常系：新しい golden・シナリオ・焦点テストが現行の develop で通る。
- 異常系：エラー応答のマーカーと HTTP 200、例外で終わるケース（`error-moderation-r2-failure`）の扱い。
- 境界値：本文 4096/4097・65536/65537、行数 60/61、998・999・1000 レス、題名・名前・メール 64/65 字。値の境界は D に置く。
- 業務ルール：拒否の優先順位（`checkRequest` の記述順、閉鎖→満杯の順など）は S に置く。
- 不変条件：dat の 5 フィールドと本文前後の空白、x-threadkey・x-resnum。
- 状態遷移：該当なし（新しい状態を作らない）。
- データ整合性：dat 保存と索引更新、同時スレ立ては I に置く。
- 並行実行：既存キーの拒否（`error-concurrent-creation`）は C に残す。同じキーへの重なったスレ立ては、I で Thread DO の `addRes` を直接呼んで書き込み時ガードと保存結果を確かめる（§2.4）。
- 保存の成否：応答の分類とは別に `assertDat` で確かめる（コピペ吸い込み、保存後の内部エラー、拒否、拒否されても過去ログ取り込みの行が残るケース）。dat は末尾改行の有無まで文字列で比べる。
- 部分更新：保存後の段で失敗する 5 件で、dat・subject・過去ログ目次・subback・headline の状態を段ごとに確かめる（§2.4 の表）。
- 応答ヘッダ：`content-length` が実際の応答バイト数と一致すること（`assertContentLength`）。
- 配信：投稿後の公開 GET（dat・subject.txt）を I の代表ケース（`create-sjis`・`reply-sjis`・`create-cap-strong-sjis`）で、動的項目の比較規則に従って確かめる。
- 既存機能への影響：各段で、削除したケースの保証が置き換え先で失敗として検出できることを確かめる（§3.4 の verify）。

7.2 設計上の判断

- 検討事項：スナップショットを一度に置き換えるか、段階的に移すか。
  - 採用案：ファミリー単位で段階的に移し、置き換えを確かめたものから消す。
  - 代替案：一度に全部置き換える。
  - 採用理由：一度に置き換えると、レビューで漏れを見つけにくく、R1 を満たしたかを示しにくい。
- 検討事項：シナリオ（HTTP からの通し）のテストを残すか。
  - 採用案：`PostingScenarioKit` を残し、明示アサーションで使う（C）。
  - 代替案：すべて domain・service と workerd に分ける。
  - 採用理由：DO・R2 の障害注入と etag 競合は workerd で再現しにくい。HTTP 入力からの通し動作も、少数は手元の高速なテストで見たい。
- 検討事項：golden の形式。
  - 採用案：1 ケース 1 JSON。外部契約の項目だけを持ち、Shift_JIS の応答だけ Base64 を併記する。
  - 代替案 1：応答本文を生のバイトファイル（`.bin`）で持つ。差分のレビューがしにくい。
  - 代替案 2：Shift_JIS も復号した文字列だけを持つ。`SjisEncoding` の変更でバイト列が変わっても検出できない。
  - 採用理由：レビューのしやすさと、バイト単位の互換確認を両立する。
- 検討事項：既存の `PostingSuite` と重複するケース（F02・F15 の多く）。
  - 採用案：`PostingSuite` を置き換え先（R）として使い、不足分だけ足す。
  - 採用理由：同じ確認を二重に持たない。

7.3 未決事項・確認事項

- Q1：テスト層の境界と golden 方針の文書をどこに置くか。
  - 選択肢：(a) `docs/posting-regression-tests.md` を新設し、棚卸し表も置く。(b) `docs/development.md` に方針を書き、棚卸し表は本設計書の付録にする。(c) #104 の整理後の配置（`docs/bd/` など）に合わせる。
  - 推奨案：(a)。方針と棚卸し表は移行中に頻繁に更新するので、独立した 1 ファイルが扱いやすい。#104 で配置が決まったら移す。
- Q2：workerd に移すケース（I）は #25（PR #105）の取り込みを待つか。
  - 選択肢：(a) 待つ。それまで I のケースはスナップショットに残す。(b) 既存の `node:test` 形式の統合テストに先に足し、#25 で一緒に移してもらう。
  - 推奨案：(a)。#25 はレビュー中で、二重の作業と衝突を避けられる。
- Q3：PR #112（PHOEBE の実装削除）との順序。#112 は `Posting.scala`・`PostingService`・`ThreadOwner`・`PostingCodec`・`DurableTestKit` を変え、`UserAgentTable`・`PhoebeCapRules`・認証のポートと、その Suite（`UserAgentTableSuite`・`PhoebeCapRulesSuite` など）を削除する。共通キットの切り出し（段 1）とほぼすべてのファミリーに影響する。F11 のアカウント関連（`reply-nusi-account*`・`create-name-id-*` の `PostingUser`）は特に影響が大きい。
  - 選択肢：(a) #112 の取り込みを待ってから F11 を移す。(b) 先に移し、#112 側で合わせてもらう。
  - 推奨案：(a)。段 1 以降の実装は #112 の取り込み後（または取り込み後の develop に追従してから）始める。人間が主導する PR を AI の変更で妨げず、削除される Suite を置き換え先にしない。
- Q4：F10（識別子）は #58・#74 で仕様が変わる予定。現行の識別子をどこまで固定するか。
  - 選択肢：(a) 現行仕様として D/S に最小限残す。(b) #58・#74 の実装まで移行を保留する。
  - 推奨案：(a)。現行の振る舞いを守るテストは必要で、#58・#74 の実装時に意図的に更新する。
- Q5：F12 の `!newthread` 3 ケースは #29（PR #110）が変更中。
  - 推奨案：#29 の取り込み後に移す。それまではスナップショットに残す。
- Q6：`error-moderation-r2-failure` は応答を返さず例外で終わる（スナップショットの `failure`）。現行の振る舞いとしてそのまま固定するか。
  - 選択肢：(a) 現行どおり「例外で終わる」ことを C で確かめ、既知不具合台帳に記録して別 Issue にする。(b) 本 Issue で内部エラー応答に直す。
  - 推奨案：(a)。本 Issue はテストの再編で、振る舞いを変えない（制約事項）。現行は既知不具合台帳に無い。実際の Workers では捕捉されない例外が、エラーマーカーの無い 500 になり、専ブラ互換に関わる。この点を台帳に書く。
- Q7：プロトコル golden の初版 10 件（§3.5）で足りるか。追加したい契約（例：`set-cookie` の属性、エラー応答のヘッダ）があれば指定してほしい。
- Q8：PR の分け方。
  - 推奨案：(1) ベースライン・共通キット・golden・方針文書・棚卸し表、(2) F02・F03・F04・F05（入力検査系）、(3) F06〜F10・F13〜F17（規則系）、(4) F11・F12（#112・#29 の後）、(5) F08・F18・F19 の I（#25 の後）と `PostingSnapshotSuite` の廃止。1 回の夜間実行で 1 段ずつ進める。
- Q9：MUnit（D・S・C・P）を CI で実行するか。現行 CI は `sbt test` を実行しない（§6「CI での実行」）。
  - 選択肢：(a) 段 1 の PR で `ci.yml` に `sbt bbs/test` の段を足す（Ubuntu・Windows）。(b) 本 Issue では CI を変えず、手元の `sbt test` と夜間タスクのビルド・テストに頼る。(c) CI の変更は #23（CI/CD）など別 Issue で扱う。
  - 推奨案：(a)。プロトコル golden の目的（R2）は回帰を自動で検出することで、CI で実行しないと守れない。CI の時間が増えるので、増分を段 1 の PR に記録する。CI の変更は本 Issue の範囲を広げるので、承認が必要。
- Q10：Codex レビューへの対応で、現行のスナップショットに無い保証を足した（§2.4 の `addRes` の書き込み時ガード、§3.5「配信の確認」の公開 GET、`assertContentLength`）。これを #97 の範囲に含めるか。
  - 選択肢：(a) 含める。(b) 書き込み時ガードと公開 GET は別 Issue にし、#97 は既存スナップショットの保証の移行だけにする。
  - 推奨案：(a)。どれも移行で golden から外す項目（`content-length` の固定値、DO 以外の配信経路、同時スレ立ての名前で固定していた振る舞い）の保証を失わないための置き換えで、テストだけの追加である。

- Q11：I の配信の確認で、時刻・識別子が固定できないことの扱い（Codex 再レビュー C8）。
  - 選択肢：(a) 動的項目（スレキー・日付欄・名前欄の識別子）を除いて欄ごとにバイト比較する（§3.5「動的項目の比較規則」）。(b) テスト専用に時刻を注入できるようにする（`Posting.entry` か Worker の設定を変える）。(c) 配信の確認を I でなく C（`DatHandler`・`SubjectHandler` を固定時刻のまま呼ぶ）で行う。
  - 推奨案：(a)。(b) は本番コードを変えるので本 Issue の制約に反する。(c) は workerd の実 DO と Worker の経路を通らず、C3 の目的（配信経路の回帰の検出）を満たしにくい。(a) は日付欄と識別子のバイト列を確かめないが、それらは P（固定時刻の golden）が文字列として、`SjisEncoding` の golden が変換として確かめている。

7.4 特記事項

- 実装は `design-approved` の付与後に始める。最初の段で、現行 develop のベースライン（215 件の一致）を取り、結果を本節に記録する。段 1 の PR は「215 件すべて一致」または「不一致の各ケースを既知不具合台帳に記録済み」を完了条件とする。
- 本設計の作成時点ではビルド・テストを実行していない（設計フェーズのため）。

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

AIレビュー（サブエージェント、1 回目）の指摘と対応：

| # | 重要度 | 指摘 | 対応 |
| --- | --- | --- | --- |
| 1 | Medium | 容量は約 1.2 MB（1,192,343 バイト）で、1.5 MB は誤り | 修正した（1.5 MB はディスク上のブロック単位の値だった） |
| 2 | Medium | F02 の不足とした `https://www.3ch.io` は `PostingSuite` に既にある。`PostingRequestSuite` も検査を網羅している | F02 の置き換え先を `PostingRequestSuite` 中心に直し、不足の再確認を条件にした |
| 3 | Medium | `PostingSuite` の既存テストとの重複の洗い出しが不十分 | §1.2 に `PostingSuite` の範囲を詳しく書き、移行方針の表に「R を優先し、不足分だけ足す」を明記した。ケース単位の対応は棚卸し表で行う |
| 4 | Medium | dat を含む golden は #58・#74 で識別子が変わると全部変わる。専ブラ向け Cookie は `Secure` が無い | 識別子は意図した契約変更として扱うことを更新方針に書いた。`create-sjis` で専ブラ向け Set-Cookie を固定する |
| 5 | Medium | 専ブラの UA で受け取るエラー応答の golden が無い | 新規の golden `error-heisa-board-reply-monazilla` を追加した |
| 6 | Medium | C のテストが log・settings・owner を直接読み、保存形式から切り離せていない | 観測関数を `PostingScenarioKit` に集約し、保存表現に依存するテストを棚卸し表で明示することにした |
| 7 | Medium | Scala.js の munit ランナーは独自の引数を渡さないので、名前での絞り込みは実現できない可能性 | 絞り込みはソース内の一覧で指定する方式にした |
| 8 | Medium | #112 の影響は F11 だけでなく、共通キットとほぼ全ファミリーに及ぶ | Q3 を書き直し、段 1 以降を #112 の取り込み後に始める推奨にした |
| 9 | Low | owner はオブジェクトで、`Option[String]` と合わない | `OwnerObservation` を定義した |
| 10 | Low | `tests/golden/` の件数は #112 で変わりうる。置き場所の理由が無い | 件数を消し、共有 golden の置き場である理由を書いた |
| 11 | Low | `error-moderation-r2-failure` は台帳に無い。実環境ではマーカーの無い 500 になる | Q6 に追記した |
| 12 | Low | ベースラインが 215 件一致しないときの扱いが無い | 段 1 の完了条件を 7.4 に書いた |

Codex レビュー（ローカル Codex CLI、1 回目）の指摘と対応（IntelliJ inspect は文書のみの変更のため省略）：

| # | 重要度 | 指摘 | 対応 |
| --- | --- | --- | --- |
| C1 | High | §3.2–3.3、§3.5 F17：応答だけでは保存の成否を判定できない。`reply-post-rate-copipe-swallowed` は `x-threadkey`/`x-resnum` を返すが保存されない。逆に `error-internal-headline` とその返信版は dat・subject 更新後にエラーを返す。`Written` は「成功応答」を表す名前にし、保存の成否と障害時に残る更新は別アサーションで確認する | 対応した。`PostingOutcome.Written` を `CompletionResponse` に改め、保存の成否を表さないことを Doc に書いた。`DatExpectation` と `assertDat` を追加し、F17（コピペ吸い込み）・F19（保存後の内部エラー）で応答と別に保存を確かめる（§3.2・§3.3・§3.5・§2.4） |
| C2 | High | §2.4、§3.5 F18、§7.1：既存キーの拒否と同時書き込みを混同している。`error-concurrent-creation` は固定時刻キーに dat を事前投入し `PostingService.threadSettings` の事前チェックで拒否されるケースで、実 DO への並行リクエストでは同一秒・両者が事前チェック通過を保証できない。既存キーの拒否は独立して残し、並行テストは同一キーを確定させたうえで `Thread.addRes` の書き込み時ガードと保存結果を確認する | 対応した。`error-concurrent-creation` を既存キーの事前チェックでの拒否として C に残し、書き込み時ガードは I で `Thread.addRes` を同じキーで直列・並行に呼んで確かめる（§2.4・§3.5 F18・§7.1） |
| C3 | Medium | §2.1、§3.1–3.3：DO の観測値だけでは配信される dat・subject.txt を保証できない（`SubjectHandler` は全板共通スレを含み、`DatHandler` は `getPublicData` を読み、配信時に Shift_JIS 変換）。DO 由来の golden は行生成の保証と位置づけ、投稿後の公開 GET で代表ケースの配信バイトを確認する | 対応した。DO 由来の golden は行の生成の保証と位置づけ、I で投稿後の公開 GET（dat・subject.txt、全板共通スレを含む板）を代表ケースで確かめる（§2.1・§3.5「配信の確認」・§7.1） |
| C4 | Medium | §3.2–3.3：`datTail` を導く基準が無い。既存 dat への追記、`reply-legacy-import` の既存行取り込み、保存後エラーを区別する規則が無い。ケースごとに比較対象の行番号・範囲を明示し、追記有無を保証するケースでは実行前後の状態も確認する | 対応した。`Observation.datBefore` と `ProtocolGolden.datFrom` を追加し、`datTail` の導出規則（実行前の行数 + 1 から、追記でなければ `Left`）を定めた。過去ログ取り込みは golden にせず `DatExpectation.Exactly` で確かめる（§3.2） |
| C5 | Medium | §3.2、§3.5、§6：`content-length` を除外するとヘッダ自体の回帰（欠落、Shift_JIS での文字数とバイト数の取り違え）を見逃す。固定値は golden に持たず、ヘッダ値が実応答バイト数と一致する共通アサーションにする | 対応した。固定値は golden に入れず、共通アサーション `assertContentLength` で実応答バイト数との一致を P・C のすべての応答で確かめる（§3.2・§3.3） |
| C6 | Medium | §6、§7.1：MUnit 移行後に CI で実行される条件が未記載。現行 CI の `test:prepare` は `bbs/Test/fastLinkJS` でリンク後に Node テストを実行し `sbt test` は実行しない。移行先 MUnit の CI 実行条件とコマンドを明記する | 対応した。現行 CI は MUnit を実行しない（現行のスナップショットも同じ）ことを §6「CI での実行」に書き、CI に `sbt bbs/test` を足すかを Q9 で確認する（推奨：段 1 で追加） |
| C7 | Low | §3.3、§3.5：`.gitattributes` の LF 指定は `tests/snapshots/**` のみ。`tests/golden/posting/*.json` にも `text eol=lf` を指定する（Windows の `autocrlf=true` で比較失敗しうる） | 対応した。`.gitattributes` に `tests/golden/posting/** text eol=lf` を足すことを golden の方針に書いた（§3.5） |

AIレビュー（サブエージェント、2 回目：Codex 指摘への対応の確認）の指摘と対応：

| # | 重要度 | 指摘 | 対応 |
| --- | --- | --- | --- |
| 1 | Medium | `datBefore` を `getDat(bbs, key)` で読むと過去ログ取り込みが走り状態が変わる。非表示スレッドでは `getDat` が空を返し `Appended(0)` が素通りする | 引数なしの `getDat()` で読むと明記し、`reply-legacy-import` と非表示ケースの扱いを §3.2 に書いた |
| 2 | Medium | 全板共通スレは 924 以外のすべての板の subject.txt に結合される | §3.5「配信の確認」を直した |
| 3 | Medium | `tests/integration/` と CI の統合テストの段はまだ無い | §6 を、現行の `tests/*.integration.test.js`（CI の `npm test` で実行）と #25 の前提に分けて書き直した。F17 の参照先を実在のファイル名にした |
| 4 | Medium | 書き込み時ガード・公開 GET・`assertContentLength` は現行スナップショットに無い保証の追加で、未確認 | §2.4 に注記し、§7.3 Q10 で確認する |
| 5 | Low | 対象スレッドの `datBefore` が無いときの `datFrom` が未定義 | 空とみなし `datFrom` = 1 とした |
| 6 | Low | Q9 が Q8 より前にある | 並べ替えた |
| 7 | Low | `addRes` は `locked` で直列化されるので、同時発行はロックの確認になる | §2.4 に書いた |

Codex レビュー（ローカル Codex CLI、2 回目：fd4f33d 時点の再レビュー。IntelliJ inspect は文書のみの変更のため省略）の指摘と対応：

| # | 重要度 | 指摘 | 対応 |
| --- | --- | --- | --- |
| C8 | High | §3.5「配信の確認」、§8 C3：workerd の配信バイト列と固定時刻の golden はそのままでは一致しない。`PostingSnapshotSuite.scala:691` は時刻を固定するが、`Posting.scala:41` は `Clock.system` を使い、`PostingService.scala:87–100,404` でスレキー・投稿日時を生成する。workerd 側で時刻・識別子を再現する方法、または動的項目の比較規則が必要 | 対応した。本番コードを変えずに済むよう、動的項目（スレキーは `x-threadkey` から、日付欄は形式だけ、名前欄の識別子は任意）を除いて欄ごとにバイト比較する規則を §3.5「動的項目の比較規則」に定めた。期待値の Shift_JIS 変換は Scala 側の `SjisEncoding` で作る。他の選択肢と推奨の理由は Q11 |
| C9 | High | §3.2、§3.5 F18、§8 C4：`error-internal-update-thread-duplicate-legacy` は拒否されても `Appended(0)` にならない。`PostingSnapshotSuite.scala:449–452` は R2 のみに旧ログを用意し、`Thread.scala:64,197` が書き込み判定時に取り込むため、現行 JSON にも取り込み済みの dat が残る。`reply-legacy-import` と同様に `DatExpectation.Exactly` で確認する | 対応した。現行 JSON で dat に旧ログの 1 行が残ることを確かめ、拒否応答と `Exactly` で確かめることにした（§3.2・§3.5 F18） |
| C10 | Medium | §2.4、§3.5 F19、§8 C1：保存後エラーの検証が headline の 2 件に限られている。`tests/snapshots/posting/error-internal-{archive-conflict,subback-conflict,subback-read}.json` でも dat・subject は更新済みで、R2 の更新状況は失敗段階で異なる。`PostingService.scala:452–492` の処理順に対応した部分更新の検証が必要 | 対応した。現行 JSON から、失敗した段ごとの dat・subject・過去ログ目次・subback・headline の状態を §2.4 の表にまとめ、5 件すべてを C で明示アサーションすることにした（§2.4・§3.5 F19・§7.1） |
| C11 | Medium | §3.2、§3.5 F18：`datLines: Vector[String]` の末尾改行の保持規則が未定義。`error-internal-update-thread-full-no-newline`（`PostingSnapshotSuite.scala:453–455`）は末尾改行の欠落自体が条件で、通常の行分割では、拒否時に改行が追加される回帰を `Appended(0)` で検出できない | 対応した。`ThreadObservation.datText`・`Observation.datBefore` を `getDat()` の文字列そのものにし、`DatExpectation`・`ProtocolGolden.from` は文字列で比べる（`Appended(0)` は完全一致、`Exactly` も文字列）。`datLines` の区切り規則も書いた（§3.2・§3.5 F18） |
| C12 | Medium | §3.5「プロトコル golden」「配信の確認」：`create-cap-strong-sjis` の保証対象に「強キャップの名前欄の Shift_JIS 表現」とあるが、golden の dat は文字列で、配信バイトの確認対象は `create-sjis`・`reply-sjis` のみ。名前欄の Shift_JIS 変換を dat 配信で確かめるケースが無い | 対応した。golden の保証内容を「Shift_JIS のメール欄の強キャップの解釈と dat 行の名前欄の文字列」に直し、`create-cap-strong-sjis` を配信の確認の対象に加えて、`★` の Shift_JIS バイトを確かめることにした（§3.5） |

AIレビュー（サブエージェント、3 回目：C8–C12 への対応の確認）の指摘と対応：

| # | 重要度 | 指摘 | 対応 |
| --- | --- | --- | --- |
| 1 | Medium | 名前欄の識別子の規則が曖昧（`create-sjis` には `</b>(…)<b>` が 2 つあり、2 つ目は固定の `(主)`）。「動的項目の欄を除き」は名前欄全体を除くと読める | 最初の `</b>(…)<b>` の括弧内だけを動的とし、名前欄の残り（`(主)`・`(★)` を含む）はバイト単位で比べると書いた |
| 2 | Medium | `datBefore` が文字列になり、行数の数え方が未定義。空文字列が 1 行になり、スレ立ての `datFrom` が 2 になる | 空文字列は 0 行とし、`datFrom` は `datLines` と同じ規則で数えると書いた |
| 3 | Medium | workerd の配信の確認の 3 件が同じ題名・接続元でスレ立てし、キーの衝突やスレ立て規制で干渉しうる | ケースごとに別の板（または独立したストレージ）を使うと書いた |
| 4 | Low | 期待値ファイルの置き場・生成方法・golden との同期が未定義 | 置き場、`SjisEncoding` だけで生成すること、golden と同じ PR で再生成すること、MUnit で同期を確かめることを書いた。golden の更新方針にも追記した |
| 5 | Low | §2.4 の表の前文「すべてスレ立て」が返信の行と矛盾 | 「先頭 4 件はスレ立て、最後の 1 件は返信」に直した |
| 6 | Low | 識別子は日付と接続元だけでなく UA と salt にも依存する | 「日付・接続元・UA・salt」に直した |
| 7 | Low | P の `datTail` は行の配列で末尾改行を持たない | P のケースでも `assertDat(…, Appended(n))` を併せて呼ぶと書いた |

Codex レビュー（ローカル Codex CLI、3 回目：1eb2c52 時点の再レビュー。IntelliJ inspect は文書のみの変更のため省略）の指摘（未対応）：

| # | 重要度 | 指摘 | 対応 |
| --- | --- | --- | --- |
| C13 | Medium | §3.5「配信の確認」：`reply-sjis` は既存スレへの返信だが、配信テストでは 3 件とも同じ題名・接続元でスレ立てすると書かれている。`PostingSnapshotSuite.existing` は既存の dat と別スレを事前投入しており、同じ接続元で通常のスレ立てをすると返信に `(主)` が付く可能性がある。`(主)` は動的項目の除外対象外なので golden と一致しない。`reply-sjis` は既存スレ・別スレ・owner 未設定などの初期状態を明記し、他の 2 件と準備手順を分ける | 未対応 |
| C14 | Medium | §3.2・§3.3・§3.5 F18：`error-thread-hidden` で非表示状態が変わらないことを確かめる方針だが、`ThreadObservation` に `hidden` が無く、`PostingScenarioKit` にも確認手段が無い。`Thread.getDat()` は非表示時と dat が空の場合に同じ空文字列を返す。`DurableTestKit` 経由で非表示フラグを観測する型付き関数を足し、実行前後とも `hidden == true` を確かめる。棚卸し表にも保存表現への依存を記録する | 未対応 |
| C15 | Medium | §3.5 F18・§7.1：満杯境界の「満杯（1000）」は既存レス数と投稿予定番号を混同しやすい。現行は `reply-998`（投稿前 998 件→999 件目成功）、`error-thread-full`（999 件→1000 件目拒否）、`error-internal-update-thread-full-no-newline`（999 件・末尾改行なし→書き込み時に拒否）。境界表を足し、`reply-998` の成功時の期待値（`CompletionResponse`、`x-resnum=999`、`Appended(1)`、subject のレス数 999）を明記する。末尾改行の有無による拒否段階の違いも書く | 未対応 |
| C16 | Low | §3.5「golden の更新・レビュー方針」：配信期待値ファイルの形式は段 5 で決めるとしているが、`.gitattributes` は `tests/golden/posting/** text eol=lf` を一律指定している。Shift_JIS の生バイト列を保存する形式を選ぶと、Git の改行正規化で期待値が変わりうる。配信期待値は Base64 を格納した UTF-8 JSON に限るか、生バイト列のファイルには `-text` を指定する | 未対応 |
| C17 | Low | §7.3 Q8：PR 分割案に F01 が明示されていない。段 1 の golden で基本 4 件は扱えるが、sage・SAGE・名前付き・返信時の題名無視など残り 7 件の C への移行時期が不明。段 1 に「F01 の golden 4 件とシナリオテスト 7 件への移行」を足すか、段 2 の対象を F01〜F05 に変える | 未対応 |
