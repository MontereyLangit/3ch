詳細設計書：スレッドタイトルの作成者表示ID（数字9桁）

- 設計者：Claude（夜間タスク）
- 関連Issue：#58（関連: #74 投稿者識別子・ニックネーム、#72 次世代ストレージ、#97 投稿スナップショットテストの整理）
- 関連する機能要件・外部設計：
  - Issue #58 本文（変更方針・生成仕様案・実装・互換性・確認項目）
  - docs/トリップ・ID廃止とスレ主表示.md §2.2（スレタイの ` [ID★]` 廃止）、§2.4（スレ主の IP キー）
  - AGENTS.md §5（派生する公開識別子は日替わり（JST）・板単位の鍵付き導出とする。過去の dat を書き換えない）

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - スレ立て時に、投稿者の内部識別情報から導出した半角数字9桁の作成者表示IDを、スレッドタイトルの末尾に ` [123456789]` の形で付ける（5ch の BE ID 付きスレタイに近い形式）。★は付けない。
  - 目的はスレ作成者の識別の補助であり、認証・規制・同一人物の証明には使わない。
- 入出力
  - 入力：スレ立て時の題名（フォームの `subject`）、板ID（物理板ID）、投稿時刻（JST の日付）、投稿者の内部識別情報（7.3 Q1。推奨は IP キー）、秘密鍵（7.3 Q2）。
  - 出力：`題名 [NNNNNNNNN]`。dat 1行目の第5フィールド、Board DO の subject 行、Web 版のスレ一覧・スレ詳細に同じ文字列が出る。
- 業務ルール（Issue の生成仕様案による）
  - 半角数字9桁固定。先頭の 0 も保持する。
  - 用途を分離した HMAC-SHA256 で生成する。同一日（JST）・同一板・同一の内部識別情報からは同じ値になり、日付・板が違えば別の値になる。
  - 表示用ニックネーム、識別子の表示形式（`BBS_ID_SHIKIBETSU` 等）、Lv、アカウント連携状態の変更に依存しない。
  - スレ立て時に値を確定し、翌日以降も既存スレッドの値は変わらない。
  - 衝突を許容する。一致を同一人物の証明・認証・規制の根拠にしない。
  - 恒久的なアカウントIDや内部識別情報（IP 等）を公開しない。
  - タイトルへの付加は1回だけ行う（返信・スレ移動などで二重に付けない）。
- 制約事項
  - 既存スレッドへの遡及付与はしない。過去の dat・subject を書き換えない。
  - Monazilla 互換（dat の5フィールド、subject.txt の `key.dat<>タイトル (n)`、Shift_JIS 出力）を保つ。付加する文字は ASCII の空白・`[`・`]`・数字だけ。
- 対象範囲
  - 対象：bbs.cgi（Web 版・Monazilla）でのスレ立て。
  - 対象外：キャップによるスレ立て（7.3 Q4）、既存スレッド、#72 の新スキーマでのカラム分離（7.3 Q5）、#74 の識別子・ニックネームの実装。

1.2 既存実装

- 関連するクラス・モジュール・関数
  - `bbs/.../service/posting/PostingService.scala`：`threadSettings` でスレ立て時に `context.title = form.subject` を設定する。`updateThread` で `DatLineFormatter.datLine(..., title)` の第5フィールドと `ThreadPosting.title` に `context.title` を使い、Thread DO → Board DO の subject 行（`Board.scala` の `s"$key.dat<>$title (n)"`）に渡る。`updateSubback` は過去ログ目次に `form.subject` を書く。
  - `bbs/.../domain/posting/PostingContext.scala`：`title`、`creating`。
  - `bbs/.../domain/posting/KeyIp.scala`：スレ主判定の IP キー（IPv4 はそのまま、IPv6 は /64）。
  - `common/.../domain/identity/DateSalt.scala`：JST の日付窓（`window(unixtime, "86400")`）。
  - `bbs/.../service/posting/ports/Hasher.scala`（`sha1Base64` / `sha256Hex`）と実装 `bbs/.../hash/WebHasher.scala`。
  - `bbs/.../hash/AuthHmac.scala`：WebCrypto による HMAC-SHA256（`fullHex(secret, text): Future[Option[String]]`）。
  - `bbs/.../domain/posting/PostFormLimits.scala`：`BBS_SUBJECT_COUNT` の検査（`form.subject` に対して行う）。
  - `PostingService.threadCreationLimit`：スレ立て規制のタイトルハッシュは `form.subject` から作る。
- 現状の実装・仕様
  - v6 ではスレタイに何も付けない（2026-11-02 に ` [ID★]` を廃止。docs/トリップ・ID廃止とスレ主表示.md §2.2）。
  - Web 版のスレ一覧・スレ詳細のタイトルは subject 行・dat 1行目から読むため、dat と subject に同じ文字列を入れれば表示も一致する。
- 再利用する処理
  - `KeyIp.of`、`DateSalt.window`、`AuthHmac.fullHex`（`WebHasher` から委譲）。
- 変更・削除する処理
  - `Hasher` に HMAC を追加し、`WebHasher` とテストのフェイクで実装する。
  - `PostingService` にスレ立て時の題名の確定段を追加する。`updateSubback` の題名を 7.3 Q3 の結論に合わせる。
  - 削除する処理はない。
- 既存機能への影響
  - スレ立てを含む投稿スナップショット（`tests/snapshots/posting/create-*.json`）と、スレ立て後の subject・dat を確かめる統合テストの期待値が変わる。
  - 返信・スレ移動・管理画面の処理は dat のタイトルをそのまま使うため変更しない（`ReplyThread`、`Thread.scala` の移動処理は dat 1行目の第5フィールドを読む）。Board DO の subject 行からの題名抽出（`lastIndexOf(" (")`）は ` [..]` の影響を受けない。
  - `service/auth/PostingAccountService.scala` はアカウントの最近の投稿に `context.title` を記録する。`record` は `updateThread` の後に走るため、アカウント画面の題名にも作成者表示IDが付く（dat と同じ題名になる）。
  - `PostingErrorView`（拒否時のフォーム再表示）とスレ立て規制は `form.subject`（付加前）を使い続ける。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

- 新たに読み書きするストレージはない。既存の書き込み経路にタイトル文字列として載せる。
  - Thread DO：`dat` の1行目第5フィールド（既存キー・既存形式）。
  - Board DO：`subjectList` の行（`ThreadPosting.title` 経由。既存形式）。
  - R2 過去ログ目次 `thread/xxxx/subject.txt`：題名欄（7.3 Q3 の結論による）。
- 作成者表示IDを独立したキーやカラムとして保存しない（7.2 D2、7.3 Q5）。
- 更新条件：スレ立て（`context.creating`）かつ キャップでない かつ 内部識別情報が得られた場合だけ付ける。

2.2 データ型

- 既存：`ThreadPosting`（`title: Option[String]`）、`PostingContext`（`title: String`）。変更しない。
- 新規の型は 3.2 に記す（ストレージ層の型は追加しない）。

2.3 インターフェース

`bbs/.../service/posting/ports/Hasher.scala` に追加する。

```scala
/**
  * HMAC-SHA256 を小文字 16 進数（64 文字）で返す。
  * 鍵が空、または暗号 API が失敗した場合は Future を失敗させる。失敗の内容は固定の文言にし、鍵・入力を含めない
  */
def hmacSha256Hex(key: String, text: String): Future[String]
```

`WebHasher` は `AuthHmac.fullHex(key, text)` に委譲し、`None` を固定文言の例外で失敗にする（エラー画面の `causeText` に鍵や IP が出ないようにする）。

2.4 データ整合性

- トランザクション境界：タイトルは既存の `addRes` の1回の書き込みで dat と subject に入る。新たな境界は無い。
- 排他制御：変更なし。値は書き込み前に PostingService で確定し、Thread DO は受け取った文字列を保存するだけ。
- 不変条件：
  - 付加はスレ立て時の1回だけ。返信では dat のタイトルを読み直すだけで付けない。
  - dat 第5フィールド・subject 行・過去ログ目次（Q3 で採用する場合）の題名は同じ文字列。
  - 作成者表示IDは `[0-9]{9}`。
- 冪等性：同じ入力（板・日付・内部識別情報・鍵）なら同じ値。スレ立ての再送は既存の重複キー拒否（`DuplicateKey`）で弾かれる。
- キャッシュとの整合性：変更なし。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | レイヤー | 依存先 |
| --- | --- | --- | --- |
| `common/.../domain/identity/ThreadCreatorId` | HMAC 入力の組み立て、HMAC 出力から9桁への変換 | domain（共有・純粋） | `BoardId` |
| `common/.../domain/posting/ThreadTitle` | 題名への作成者表示IDの付加 | domain（共有・純粋） | `ThreadCreatorId` |
| `Hasher`（port）/ `WebHasher` | HMAC-SHA256 の計算 | service port / repository 相当 | `AuthHmac`（WebCrypto） |
| `PostingService.creatorTitle` | スレ立て時に題名を確定する段 | service | 上記、`KeyIp`、`DateSalt` |

3.2 データ型

```scala
package io._3ch.common.domain.identity

/** スレタイに付ける作成者表示ID。半角数字9桁（先頭の 0 を含む） */
opaque type ThreadCreatorId = String

object ThreadCreatorId {
  extension (id: ThreadCreatorId) def value: String = id
}
```

エラー型は追加しない（HMAC の失敗は既存の内部エラーとして扱う。5章）。

3.3 インターフェース

```scala
object ThreadCreatorId {

  /** 桁数 */
  val Digits: Int = 9

  /**
    * HMAC の入力。用途ラベルと版を先頭に置き、他の識別子の導出と入力空間を分ける。
    * day は JST の日番号（DateSalt.window(unixtime, "86400")）。source は内部識別情報（7.3 Q1）
    */
  def message(board: BoardId, day: Long, source: String): String
  // = s"thread-creator-id:v1|${board.value}|$day|$source"

  /**
    * HMAC-SHA256 の 16 進出力から9桁を作る。先頭 15 桁（60 ビット）を符号なし整数として 10^9 で割った余りを 0 埋めする。
    * 入力が `[0-9a-f]{64}` でない場合は None（parseLong の符号や非 ASCII 数字を受け付けないよう、先に正規表現で検査する）
    */
  def fromHex(hex: String): Option[ThreadCreatorId]
}

package io._3ch.common.domain.posting

object ThreadTitle {

  /** 題名の末尾に ` [NNNNNNNNN]` を付ける */
  def withCreatorId(subject: String, id: ThreadCreatorId): String
}
```

`PostingService`（private）:

```scala
/**
  * スレ立てなら作成者表示IDを付けた題名を context.title に入れる。
  * キャップのスレ立て、返信、IP が無い投稿では題名を変えない
  */
private def creatorTitle(context: PostingContext, board: BoardId): Future[PostingContext]
```

3.4 関数の組み合わせ

```scala
// post の for 内。PostFormLimits と threadCreationLimit の後、updateThread の前
creationLimit <- threadCreationLimit(sized, request, board.settings, bypass)
titled <- creatorTitle(sized, board.id)   // 追加。board は boardSettings で検証済みの PostingBoard
named <- makeShikibetsu(titled, account, request)
...

private def creatorTitle(context: PostingContext, board: BoardId): Future[PostingContext] = {
  val source = context.identity.ip.fold("")(KeyIp.of)
  if (!context.creating || context.cap.isDefined || source.isEmpty) Future.successful(context)   // IP が無い場合は 7.3 Q9
  else if (!SaltConfigured(salt)) reject(...)   // salt 未設定（空・"undefined"）の扱いは 7.3 Q2
  else guarded(context, PostingStage.ThreadWrite, FailureClock.Unixtime) {   // 段の扱いは 5 章・7.3 Q7
    val day = DateSalt.window(context.unixtime, "86400").toLong
    ports.hasher.hmacSha256Hex(salt, ThreadCreatorId.message(board, day, source))   // salt は PostingService の生の秘密値.map { hex =>
      ThreadCreatorId.fromHex(hex).fold(context)(id => context.copy(title = ThreadTitle.withCreatorId(context.title, id)))
    }
  }
}
```

- `updateThread` は従来どおり `context.title` を dat 第5フィールドと `ThreadPosting.title` に使う（変更なし）。
- `updateSubback` は Q3 で (a) を採る場合、`form.subject` の代わりに `context.title` を渡す。

3.5 業務ロジック

- 9桁への変換：`[0-9a-f]{64}` を検査してから `n = java.lang.Long.parseLong(hex.take(15), 16)`（0 ≦ n < 2^60。JVM・Scala.js とも Long で扱える）、`id = (n % 1000000000L).toString` を左から `0` で9桁に埋める（`f"%09d"` は使わず、サーバーバンドルに `java.util.Formatter` を持ち込まない。#59）。2^60 は 10^9 の約 1.15×10^9 倍なので、剰余の偏りは約 10^-9 で無視できる。
- 日付：`DateSalt.window(unixtime, "86400")`（JST の暦日）。`BBS_ID_RESET` は使わない（7.3 Q6）。
- 板：フォームの `bbs`（物理板ID）。`BBS_ID_GROUP` は使わない（7.3 Q6）。
- 内部識別情報：`KeyIp.of(connectingIp)`（7.3 Q1）。
- 鍵：`PostingService` が受け取る生の `salt` を HMAC 鍵にする（7.3 Q2）。`handler/Posting.scala` は `String.valueOf(env.salt)` を渡すため、未設定時は文字列 `"undefined"` になる。`SHA-256(salt)`（`context.identity.salt`）は未設定でも常に 64 文字になり空判定ができないので使わない。
- 鍵が公知（未設定）だと、IPv4 全空間（約 2^32）を板・日ごとに総当たりして作成者の IP を数個に絞り込める（9桁の1値に約 4.3 アドレス）。そのため未設定時は付加しない（またはスレ立てを拒否する）。
- 長さ検査：`BBS_SUBJECT_COUNT` は付加前の題名で行う（現行の順序のまま。名前欄の `(@ID)` と同じ扱い）。保存される題名は上限を12文字超えうる（7.3 Q10）。
- スレ立て規制のタイトルハッシュは付加前の `form.subject` から作る（現行のまま）。

# 4. UI・画面項目

4.1 UI

- 画面の構成・コンポーネントは変更しない。既存のスレ一覧・スレ詳細のタイトル表示に ` [NNNNNNNNN]` が文字列として含まれるだけ。

4.2 画面項目

スレッドタイトル（Web 版のスレ一覧・スレ詳細、専ブラ）

- 表示・入力形式：テキスト（入力フォームは変更しない）
- データ型：String（dat 第5フィールド・subject 行）
- データ取得元・設定先：既存どおり subject 行・dat
- 表示・入力条件：本機能以降に立った、キャップ以外のスレッドで末尾に付く
- 初期値：該当なし（入力項目ではない）
- 入力制約：該当なし（題名の入力制約は既存の `BBS_SUBJECT_COUNT`）

4.3 イベント・操作

該当なし（新たな操作は無い。スレ立ての送信は既存のまま）。

4.4 画面状態

該当なし（既存の画面状態を変えない）。

# 5. 異常系

HMAC 計算の失敗

- 発生箇所：`PostingService.creatorTitle`（`Hasher.hmacSha256Hex`）
- 発生条件：鍵が空、WebCrypto の失敗
- エラー型・例外：Future の失敗 → `guarded` で `PostingError.Internal`（段の名前は 7.3 Q7。例外の文言は固定で鍵・IP を含めない）
- 処理継続・中断：スレ立てを中断する（7.3 Q7。推奨）
- 利用者への通知：既存の内部エラー表示（Monazilla は既存のエラーマーカー）
- データ・システム状態への影響：書き込み前なので dat・subject は変わらない
- 復旧方法：設定（salt）の確認、再送

salt が未設定

- 発生箇所：`creatorTitle`
- 発生条件：`salt` が空または `"undefined"`
- エラー型・例外：Q2 の結論による（推奨は付加しない）
- 処理継続・中断：推奨案ではスレ立てを続け、題名に付けない
- 利用者への通知：なし
- データ・システム状態への影響：作成者表示IDの無いスレになる
- 復旧方法：Wrangler secret / `.dev.vars` に salt を設定する

接続元 IP が無い

- 発生箇所：`creatorTitle`
- 発生条件：`CF-Connecting-IP` が無い（ローカル開発・テスト等）
- エラー型・例外：なし
- 処理継続・中断：継続し、題名に付けない（全員が同じ値になるのを避ける。7.3 Q9）
- 利用者への通知：なし
- データ・システム状態への影響：作成者表示IDの無いスレになる
- 復旧方法：不要

HMAC 出力が想定外の形式

- 発生箇所：`ThreadCreatorId.fromHex`
- 発生条件：16 進数でない、15 桁未満（実装上は起きない）
- エラー型・例外：`None`
- 処理継続・中断：継続し、題名に付けない
- 利用者への通知：なし
- データ・システム状態への影響：作成者表示IDの無いスレになる
- 復旧方法：不要

# 6. 非機能要件

性能・スケーラビリティ

- スレ立て1回につき HMAC 1回（WebCrypto の importKey・sign）。返信では計算しない。

可用性・信頼性

- 5 章のとおり。HMAC 失敗時の扱いは Q7。

セキュリティ

- 鍵付き HMAC で、鍵を知らない第三者が IP 空間を総当たりして作成者表示IDから IP を推測することを防ぐ。用途ラベルと版を入力に含め、他の識別子と入力空間を分ける。
- 板・日付で値が変わるため、板や日をまたいだ追跡に使えない。
- 9桁（約 30 ビット）なので衝突は起きうる。認証・規制・同一人物の判定に使わない（コード上も他の判定に渡さない）。
- 鍵・IP・HMAC の入力をログ・エラー画面・レスポンスに出さない。

保守性・拡張性

- 導出規則を `common` の純粋関数に置き、#74 や #72 の新スキーマから再利用できるようにする。入力に版（`v1`）を含め、将来の変更で旧値と区別できるようにする。

互換性

- dat の5フィールド・本文前後の空白・subject 行の形式は不変。付加文字は ASCII だけで Shift_JIS 変換に影響しない。
- 既存スレッドは変えない。

アクセシビリティ

- 該当なし（テキストが増えるだけ）。

運用・監視

- 該当なし（新たなログ・メトリクスは追加しない）。

リソース・コスト

- 題名が 12 文字長くなる。ストレージ・転送量への影響は無視できる。

# 7. その他

7.1 テスト観点

- 正常系
  - スレ立てで dat 第5フィールドと `ThreadPosting.title` が `題名 [NNNNNNNNN]` になる（`PostingServiceSuite`）。
  - 同一日・同一板・同一 IP キーで同じ値、日付・板・IP キーが違えば HMAC 入力が違う（`ThreadCreatorIdSuite`、フェイク Hasher の入力記録）。
  - IPv6 は /64 が同じなら同じ値、/64 が違えば別の値（`KeyIp` 経由）。
  - Web 版・subject.txt・dat で題名が一致する（workerd 統合テスト。`CF-Connecting-IP` を送り、付加されていることも確かめる。送らないと空振りになる）。
  - アカウントの最近の投稿の題名も同じになる（認証有効時）。
- 異常系
  - キャップのスレ立て、IP が無い投稿では付けない。
  - HMAC 失敗で内部エラーになり、dat・subject が書かれない。エラー文言に鍵・IP が含まれない。
  - salt 未設定（空・`"undefined"`）で付加しない（Q2 の結論に合わせる）。
  - `PostFormLimits` での拒否は HMAC を呼ぶ前に起きる。
- 境界値
  - `fromHex`：剰余が 0（`000000000`）、先頭 0 の保持、`999999999`、長さ違い・大文字・符号・非 ASCII 数字は None。JVM と JS で同じ結果になる（common のクロスプロジェクトテスト）。
  - `BBS_SUBJECT_COUNT` ちょうどの題名は付加後も拒否されない。
- 業務ルール
  - 日付は JST の暦日（UTC 14:59:59 と 15:00:00 で値が変わる）。`BBS_ID_RESET`・`BBS_ID_GROUP`・`BBS_ID_SHIKIBETSU`・Lv・認証状態を変えても値は変わらない。
- 不変条件
  - 返信では題名を変えない（dat のタイトルのまま。二重に付かない）。
  - 作成者表示IDは `[0-9]{9}`。
- 状態遷移：該当なし（状態を持たない）。
- データ整合性
  - スレ立て規制のタイトルハッシュは付加前の題名から作る。
  - Q3 で (a) を採る場合、過去ログ目次の題名も同じ文字列。
- 並行実行：該当なし（既存の重複キー拒否のまま）。
- 既存機能への影響
  - `tests/snapshots/posting/create-*.json` の期待値更新（どのスナップショットが変わったかを差分で確認する）。全板共通スレ（924）とキャップのスナップショットは変わらない。
  - Monazilla：dat・subject.txt の Shift_JIS 出力（`&lt;` 等のエスケープを含む題名＋付加部分のバイト列）、Range・304 の既存テストが通る。
  - `WebHasher.hmacSha256Hex` を RFC 4231 のテストベクタで確認する。

7.2 設計上の判断

D1. 導出の入力に IP キーを使う（Q1 の推奨）

- 検討事項：「投稿者識別子の生成に用いる内部識別情報」に何を使うか。
- 採用案：スレ主判定と同じ `KeyIp`（IPv4 はそのまま、IPv6 は /64）。
- 代替案：(b) 現行識別子の種（地域・AS・UA 等）、(b') #74 の識別子の生成元（表示形式に依存しない部分）、(c) 認証済みなら accountKey・未認証なら IP、(d) #74 確定まで待つ。
- 採用理由（暫定）：IP キーは現行コードに既にあり（スレ主判定）、表示形式・Lv・連携状態に依存しない。(c) は連携状態に依存する。(b)(b') も要件を満たしうるが、#74 の生成元は未実装・未確定で、(b) は表示形式ごとに種が異なる。IP キーの短所（CGNAT・共有回線で同じ値、モバイルの IP 変更で別の値）は Q1 に記す。

D2. 現行ストレージではタイトル文字列に含めて保存する（Q5 の推奨）

- 検討事項：Issue は「DB ではタイトル本体と表示用投稿者IDを分離して保持する」とする。
- 採用案：現行の KV ベースの Thread / Board DO では dat 第5フィールド・subject 行に含める。分離は #72 の新スキーマで行う。
- 代替案：Thread DO に新キー（例 `creatorId`）を追加し、表示時に付ける。
- 採用理由：現行の dat・subject.txt はタイトル文字列が唯一の表現で、表示時の付加は Monazilla・Web・管理画面の全経路の変更とストレージ追加が必要になる。新キーを読む処理が今は無く（未使用コードになる）、ストレージ変更は #72 で人間が設計する範囲（#72 は AI の自動設計対象外）。

D3. HMAC を `Hasher` ポートに追加し、`AuthHmac` に委譲する

- 採用理由：PostingService はポート経由でハッシュを計算しており、テストでフェイクに差し替えられる。WebCrypto の HMAC 実装は `AuthHmac` に既にあり重複させない。

D4. 変換を「先頭 60 ビット mod 10^9」とする

- 採用理由：JVM・JS で同じ結果になる `Long` の範囲で計算でき、偏りが無視できる。

7.3 未決事項・確認事項

Q1. 作成者表示IDの導出に使う「内部識別情報」は何か

- 選択肢：(a) IP キー（`KeyIp`。IPv6 は /64）／(b) 現行識別子の種（地域・AS・UA・端末軸）／(b') #74 の新識別子の生成元のうち表示形式・Lv に依存しない組み合わせ（`checked` 相当）／(c) 認証済みなら accountKey、未認証なら IP／(d) #74 の新識別子の生成元が確定するまで実装を待つ。
- トレードオフ：(a) は CGNAT・共有回線の利用者が同じ値になり、モバイル回線で IP が変わると同じ人でも別の値になる（同日中の再スレ立てで値が変わりうる）。(b)(b') は回線の共有に強いが、UA 解析や #74 の未確定事項に依存する。
- 推奨：(a)。理由は 7.2 D1。Issue の「新しい投稿者識別子の生成元」が #74 の生成元を指す意図なら (d) を選び、本 Issue の実装は #74 の後にする。#74 で新識別子の生成元が別に決まった場合は、版を `v2` に上げて差し替える（既存スレッドの値は dat に確定済みなので変わらない）。

Q2. HMAC の鍵

- 選択肢：(a) 既存の投稿用 `salt`（`SHA-256(salt)`。識別子・スレ主照合と同じ秘密）を用途ラベルで分離して使う／(b) 新しい Wrangler secret を追加する。
- 推奨：(a)。新たな設定・デプロイ手順が不要で、入力の用途ラベルで他の導出と分離できる。鍵を分けたい場合は (b) とし、設定名と未設定時の扱いを決める必要がある。
- 付随：salt が未設定（`String.valueOf(env.salt)` が `"undefined"`）だと鍵が公知になり、IPv4 の総当たりで作成者の IP を数個に絞り込めてしまう。未設定時の扱いを (i) 付加しない／(ii) スレ立てを内部エラーで拒否する、から選ぶ。推奨は (i)（ローカル開発・テストを止めず、公知鍵の値を公開しない）。

Q3. 過去ログ目次（R2 `thread/xxxx/subject.txt`）の題名にも付けるか

- 選択肢：(a) 付ける（`context.title` を書く）／(b) 付けない（現行どおり `form.subject`）。
- 推奨：(a)。過去ログ一覧でも dat・subject.txt と同じ題名になり、Issue の「一貫して付加する」に沿う。既存の目次の形式（`key<>題名<>名前<>識別子<><>本文`）は変えず、新しい行の題名欄の文字列が変わるだけなので移行は不要。

Q4. キャップによるスレ立てに付けるか

- 選択肢：(a) 付けない／(b) 付ける。
- 推奨：(a)。スレ主の `owner` をキャップでは保存しない理由（キャップ所持者の名無しの書き込みと IP で結びつけない。docs/トリップ・ID廃止とスレ主表示.md §2.4）と同じ。全板共通スレ（924/900）はキャップのみ立てられるので付かない。

Q5. タイトル本体と表示用IDの分離保持

- 選択肢：(a) 現行ストレージではタイトル文字列に含め、分離は #72 の新スキーマで行う／(b) 今回 Thread DO に新キーを追加する。
- 推奨：(a)。理由は 7.2 D2。#72 の設計（人間が担当）に「`creator_display_id` を分離して持ち、旧 dat の題名末尾 ` [9桁]` を移行時にどう扱うか」を引き継ぐ必要がある。
- 付随：利用者が題名に ` [9桁]` を自分で書けるため（Q8）、移行時に生成値と入力値を区別できるよう、有効化した時点（デプロイ日時または最初のスレッドキー）を docs に記録し、「その時点以降のスレッドで、最後の ` [9桁]` だけが生成値」という規則を #72 に引き継ぐ。

Q6. 日付窓と板のスコープ

- 選択肢：(a) JST の暦日（固定 86400 秒）と物理板ID（`bbs`）／(b) 識別子と同じ `BBS_ID_RESET` と `BBS_ID_GROUP`。
- 推奨：(a)。Issue と AGENTS.md の「日替わり（JST）・板単位」に一致し、識別子の設定に依存させない。

Q7. HMAC が失敗したときの扱い

- 選択肢：(a) スレ立てを内部エラーで中断する／(b) 付けずにスレ立てを続ける。
- 推奨：(a)。(b) だと障害時に ID の無いスレが紛れ、利用者が区別できない。HMAC は鍵の設定誤り以外では失敗しない。
- 付随：内部エラーの段名。(i) 既存の `PostingStage.ThreadWrite`（`update-thread-file`）を流用する／(ii) 新しい段を追加する（エラー文言が変わり、スナップショットにも影響しうる）。推奨は (i)（書き込み直前の題名確定であり、エラー表示の互換を保つ）。

Q8. 利用者が題名の末尾に ` [9桁]` を自分で書いた場合

- 選択肢：(a) 何もしない（本物は常に最後に付く）／(b) 末尾の `[数字]` を除去・置換する。
- 推奨：(a)。Issue に無い入力加工を足さない。なりすましは本物の ID が最後に付くことで判別できる。(b) を望む場合は別途仕様を決める。将来の分離移行については Q5 の付随事項を参照。

Q9. 接続元 IP が無い投稿（ローカル開発・テスト、ヘッダーの欠落）

- 選択肢：(a) 付けない／(b) 固定の入力（例 `"null"`）で計算して付ける。
- 推奨：(a)。(b) だと該当する全員が同じ値になり、識別の補助にならない。本番の Workers では `CF-Connecting-IP` が常に付く。

Q10. `BBS_SUBJECT_COUNT` と付加後の長さ

- 選択肢：(a) 付加前の題名で検査する（保存される題名は上限を12文字超えうる）／(b) 付加分を見込んで検査する（利用者が入力できる長さが12文字減る）。
- 推奨：(a)。名前欄の `(@ID)`・識別子と同じく、システムが付ける部分は利用者の入力制限に含めない。

Q11. 旧キャップを使わない staff・管理者のスレ立て

- 選択肢：(a) 一般の投稿者と同じく付ける（`cap.isDefined` は旧キャップだけを判定する）／(b) staff・役割保持者も付けない。
- 推奨：(a)。Issue は作成者の区別を求めておらず、staff が名無しで立てたスレだけ ID が無いと逆に staff と推測されうる。

7.4 特記事項

- 本設計は Issue #58 の範囲だけを扱い、#74（ニックネーム等）の実装は含まない。
- 依存の追加は無い（WebCrypto は既存）。
- 実装時、スレ立てを含むスナップショットの期待値が変わる。#97 でスナップショットの整理が予定されているため、更新は差分を確認したうえで最小限にする。
- 実装進捗：未着手（設計承認待ち）。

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

- 2026-12-11 セルフレビュー（§8 の観点）
  - `creatorTitle` で板IDを再検証していた → `boardSettings` で検証済みの `PostingBoard.id` を受け取るように修正。
- 2026-12-11 サブエージェントレビュー
  1. （高）`context.identity.salt` は `SHA-256(salt)` で常に 64 文字になり、salt 未設定（`"undefined"`）でも鍵が公知の定数になる → 生の `salt` を鍵にし、未設定時の扱いを Q2 に追加。3.5・5章・テスト観点に反映。
  2. （中）D1 の「唯一の候補」は言い過ぎ → D1 を暫定理由に改め、Q1 に #74 由来の選択肢 (b') と IP キーの短所（CGNAT・IP 変更）を追加。
  3. （中）Q5 と Q8 をともに (a) にすると #72 の分離移行で生成値と入力値を区別できない → Q5 に有効化時点の記録と「最後の ` [9桁]` だけが生成値」の規則の引き継ぎを追加。
  4. （中）IP が無い場合・付加後の長さ・旧キャップを使わない staff の扱いが質問になっていない → Q9・Q10・Q11 を追加。
  5. （中）HMAC 失敗を `ThreadWrite` 段で報告する点と、例外文言からの漏えい → Q7 に段名の選択肢を追加し、`WebHasher` の失敗を固定文言にすると明記。
  6. （低）アカウントの最近の投稿（`PostingAccountService`）にも `context.title` が記録される → 1.2 の影響とテスト観点に追加。
  7. （低）`fromHex` の入力検査と `f"%09d"` によるバンドル増 → `[0-9a-f]{64}` の検査と手動の 0 埋めに変更。
  8. （低）テスト観点の不足 → workerd テストで `CF-Connecting-IP` を送る、salt 未設定、924・キャップのスナップショット不変、IPv6 の /64 違い、長さ拒否が HMAC より先、Shift_JIS バイト列を追加。
  9. （低）Q3 は既存の保存形式への影響を明記 → 新しい行の題名だけが変わり移行不要と追記。
