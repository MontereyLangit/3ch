詳細設計書：スレッドタイトルの作成者表示ID

- 設計者：Claude（夜間タスク）
- 関連Issue：#58（関連: #74 投稿者識別子の表示モード（設計 PR #121）、#72 次世代ストレージ、#11 ActivityPub 連合、#97 投稿スナップショットテストの整理）
- 関連する機能要件・外部設計：
  - Issue #58 本文（変更方針・生成仕様案・実装・互換性・確認項目）。**本文は旧案（全員に9桁数字）のままで、2026-12-16 の暫定方針と食い違う。差分は 7.4 に記す**
  - PR #120 の 2026-12-16 の設計レビューコメント（暫定方針。実装承認ではない）
  - PR #121 の 2026-12-16 の設計レビューコメント（#74 の新 `BBS_SLIP=1` の暫定方針）
  - docs/トリップ・ID廃止とスレ主表示.md §2.2（スレタイの ` [ID★]` 廃止）
  - AGENTS.md §5（派生する公開識別子は日替わり（JST）・板単位の鍵付き導出とする。過去の dat を書き換えない）

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - スレ立て時に、作成者の公開表示IDを確定し、スレッドタイトルの末尾に ` [ … ]` の形で表示する。表記は作成時点の識別子方式で決まる（2026-12-16 の暫定方針）。

    | 作成時点の方式 | 表記の例 | 生成元 |
    | --- | --- | --- |
    | 新 `BBS_SLIP=1`（#74） | `スレタイ [82-f3b8AA★]` | 作成時点の >>1 の公開英数字識別子（#74 が生成）をそのまま使う |
    | 旧端末情報方式 | `スレタイ [129867959]` | 既存の端末識別情報から用途分離 HMAC で生成した半角数字9桁。★なし |

  - 目的はスレ作成者の識別の補助であり、認証・規制・同一人物の証明には使わない。
- 入出力
  - 入力：作成時点の実効 `BBS_SLIP`、`BBS_SLIP=1` なら >>1 の公開英数字識別子、旧方式なら端末識別情報（7.3 Q1）・物理板ID・JST の日付・用途分離した HMAC 鍵（7.3 Q2）。
  - 出力：作成時点で確定した表示ID文字列（例 `82-f3b8AA★`、`129867959`）。タイトル本体とは分けて保持し（7.3 Q5）、表示するすべての経路で `タイトル [表示ID]` として同じ文字列を出す（7.3 Q3）。
- 業務ルール
  - スレ立て時に一度だけ確定し、以後は変えない（設定変更・日付・識別子方式の切替の影響を受けない）。既存スレッドには遡及しない。
  - 旧方式の9桁：先頭の 0 を保持する。JST の暦日と物理板で分離し、`BBS_ID_RESET`・`BBS_ID_GROUP` に依存しない（7.3 Q6）。
  - `BBS_SLIP=1`：#74 の生成規則（物理板・前半日替わり＋後半長期）に従った値を作成時点でそのまま使う。本設計は生成規則を定めない。
  - 公開アカウントでも内部ID・アカウントID・生のネットワーク属性を直接出さない。
  - 衝突を許容し、一致を同一人物の証明・認証・規制の根拠にしない。
  - 二重付加の防止は「表示IDを生成するのはスレ立て時の1回だけ」という生成側の責務で行い、入力題名の正規表現による除去はしない（7.3 Q8）。
  - 有効な鍵または有効な識別元が無い場合は表示IDを付けない（固定文字列・生 IP への代替はしない。7.3 Q2・Q9）。
- 制約事項
  - Monazilla 互換（dat の5フィールド、subject.txt の `key.dat<>タイトル (n)`、Shift_JIS 出力）を保つ。`★` は Shift_JIS（0x819A）で表せる。
  - 現行の KV ベースのストレージ（dat・subjectList の文字列）へ先行して埋め込まない（7.3 Q5）。表示IDの保持は #72 の人間主導の DB 設計（`creator_display_id`）で行う。
- 対象範囲
  - 対象：bbs.cgi（Web 版・Monazilla）でのスレ立て時の表示IDの確定と、表示経路での描画規則。
  - 対象外：#74 の識別子生成そのもの、#72 のスキーマ・移行、#11 の連合配送、キャップによるスレ立て（7.3 Q4）、既存スレッド。

1.2 既存実装

- 関連するクラス・モジュール・関数
  - `bbs/.../service/posting/PostingService.scala`
    - `threadSettings` がスレ立て時に `context.title = form.subject` を設定する。
    - `updateThread` は `DatLineFormatter.datLine(..., title)` の第5フィールドと `ThreadPosting.title` に `context.title` を使う。値は Thread DO から Board DO の subject 行（`Board.scala` の `s"$key.dat<>$title (n)"`）に渡る。
    - `updateSubback` は過去ログ目次に `form.subject` を書く。
    - `makeShikibetsu` が識別子を作る。`identifierAxes` は端末の5軸（`IdentifierAxes`）を決める。
  - `service/auth/PostingAccountService.scala`：アカウントの最近の投稿に `context.title` を記録する。
  - `common/.../domain/identity/DateSalt.scala`：JST の日付窓。
  - `common/.../domain/identity/IdentifierAxes.scala`：端末の5軸。認証済みならアカウントの端末ハッシュから、無ければ UA の解析表から作る。
  - `bbs/.../service/posting/ports/Hasher.scala`、`bbs/.../hash/WebHasher.scala`：ハッシュの port と実装。
  - `bbs/.../hash/AuthHmac.scala`：WebCrypto による HMAC-SHA256。
  - `bbs/.../domain/posting/PostFormLimits.scala`：`BBS_SUBJECT_COUNT` の検査。
  - `bbs/.../domain/posting/FormSanitizer.scala`：名前欄の `★→☆` 置換。題名には置換が無い。
- 現状の実装・仕様
  - v6 はスレタイに何も付けない。2026-11-02 に ` [ID★]` を廃止した（docs/トリップ・ID廃止とスレ主表示.md §2.2）。
  - タイトルは dat 1行目の第5フィールドと Board DO の subject 行に文字列で保存され、Web 版はそこから読む。タイトル本体と付加部分を分けて保持する場所は、現行ストレージに無い。
  - #74 の `BBS_SLIP`（新 `1` を含む）は未実装で、設計中（PR #121）。
- 再利用する処理
  - `DateSalt.window`、`IdentifierAxes`、`AuthHmac`（`WebHasher` から委譲）、#74 で実装される公開識別子の生成結果。
- 変更・削除する処理
  - 実装時に `Hasher` へ HMAC を追加し、`PostingService` にスレ立て時の表示IDの確定段を追加する。表示経路（dat 第5フィールド・subject 行・Web・過去ログ目次・アカウントの最近の投稿）の描画は、#72 のスキーマ上で `ThreadTitle.display` を使う。
  - 削除する処理はない。
- 既存機能への影響
  - 現行ストレージのままでは何も変わらない（埋め込まないため）。有効化は #72 の新ストレージへの切替と同時か、その後になる（7.3 Q5）。
  - 有効化後は、スレ立てを含む投稿スナップショット（`tests/snapshots/posting/create-*.json`）と統合テストの期待値が変わる。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

- 保持する値：スレッドごとに、作成時点で確定した表示ID文字列を1つ（例 `82-f3b8AA★`、`129867959`）。描画済みの括弧・空白は含めない。値が無い（付けない）スレッドも表せること。
- 保存先：#72 の新 Thread DO（SQLite）・D1 カタログの `creator_display_id`（名前・型は #72 の人間設計で確定する）。タイトル本体とは別カラムにする。
- 書き込み条件：スレ立て時に1回だけ書く。以後は更新しない（スレ移動では引き継ぐ）。
- 現行の KV ベースのストレージには書かない（7.2 D2、7.3 Q5）。
- 読み出し：タイトルを表示・配信するすべての経路で、タイトル本体と一緒に読む。

2.2 データ型

```scala
package io._3ch.common.domain.identity

/** スレタイに付ける作成者表示ID。作成時点で確定した文字列で、括弧・空白を含まない */
opaque type CreatorDisplayId = String

object CreatorDisplayId {
  extension (id: CreatorDisplayId) def value: String = id

  /** 保存値から復元する。形式（3.5）に合わなければ None として、表示しない */
  def parse(stored: String): Option[CreatorDisplayId]
}
```

2.3 インターフェース

ストレージの port とシグネチャは #72 のスキーマ確定後に決める（現時点で定めると #72 の人間設計を先取りするため）。本設計から #72 へ渡す要件は次のとおり。

- スレ作成の書き込みは、`title`（タイトル本体）と `creatorDisplayId: Option[CreatorDisplayId]` を受け取り、dat の >>1 と同じ原子的な書き込みで保存する。
- 読み出しは、タイトル本体と `Option[CreatorDisplayId]` を組で返す。

2.4 データ整合性

- トランザクション境界：スレ作成（>>1 の書き込み）と同じ書き込みで保存する。表示IDだけが欠ける、または表示IDだけが残る状態を作らない。
- 排他制御：値は書き込み前に PostingService で確定し、DO は受け取った値を保存するだけにする。
- 不変条件：作成後は不変。全表示経路で同じ文字列になる。
- 冪等性：スレ立ての再送は既存の重複キー拒否（`DuplicateKey`）で弾かれる。
- キャッシュ・投影：D1 などの投影は DO の値を写すだけにし、投影側で再計算しない。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | レイヤー | 依存先 |
| --- | --- | --- | --- |
| `common/.../domain/identity/CreatorDisplayId` | 表示IDの値型と形式検査 | domain（共有・純粋） | なし |
| `common/.../domain/identity/LegacyCreatorId` | 旧方式の HMAC 入力の組み立てと、HMAC 出力から9桁への変換 | domain（共有・純粋） | `BoardId`、`IdentifierAxes` |
| `common/.../domain/identity/CreatorDisplayRule` | 作成時点の方式から表記を選ぶ | domain（共有・純粋） | #74 の `BBS_SLIP` の型 |
| `common/.../domain/posting/ThreadTitle` | `タイトル [表示ID]` の描画 | domain（共有・純粋） | `CreatorDisplayId` |
| `Hasher`（port）/ `WebHasher` | HMAC-SHA256 と用途分離した鍵の導出 | service port / adapter | `AuthHmac` |
| `PostingService.creatorDisplayId` | スレ立て時に表示IDを確定する段 | service | 上記 |

3.2 データ型

```scala
/** 作成時点の方式から選んだ表記の種類 */
enum CreatorDisplaySource {
  /** 新 BBS_SLIP=1。>>1 の公開英数字識別子をそのまま使う */
  case Slip(publicIdentifier: String)
  /** 旧端末情報方式。端末識別情報から9桁を作る */
  case LegacyDevice(axes: IdentifierAxes)
  /** 付けない（キャップ、方式が対象外、有効な識別元が無い） */
  case NoDisplay
}
```

エラー型は追加しない。有効な鍵での HMAC 失敗は既存の内部エラーとして扱う（5章）。

3.3 インターフェース

```scala
object CreatorDisplayRule {

  /**
    * 作成時点の実効 BBS_SLIP、キャップの有無、>>1 の公開識別子、端末の5軸から表記を選ぶ。
    * 方式ごとの対応は 7.3 Q1 の結論に従う
    */
  def source(slip: SlipMode, cap: Boolean, publicIdentifier: Option[String], axes: IdentifierAxes): CreatorDisplaySource

  /** Slip の表記。公開識別子の末尾に ★ を付ける（7.3 Q12） */
  def slipDisplay(publicIdentifier: String): Option[CreatorDisplayId]
}

object LegacyCreatorId {

  /**
    * HMAC の入力。用途ラベルと版を先頭に置き、他の識別子の導出と入力空間を分ける。
    * day は JST の日番号（DateSalt.window(unixtime, "86400")）。source は端末識別情報を正規化した文字列（7.3 Q1）
    */
  def message(board: BoardId, day: Long, source: String): String
  // = s"thread-creator-id:v1|${board.value}|$day|$source"

  /** 端末の5軸から source を作る。有効な軸が1つも無ければ None */
  def source(axes: IdentifierAxes): Option[String]

  /** HMAC-SHA256 の 16 進出力（`[0-9a-f]{64}`）から9桁を作る。形式が違えば None */
  def fromHex(hex: String): Option[CreatorDisplayId]
}

object ThreadTitle {

  /** 表示用のタイトル。表示IDがあれば末尾に ` [表示ID]` を付ける */
  def display(subject: String, creator: Option[CreatorDisplayId]): String
}
```

`Hasher`（port）に追加する。

```scala
/**
  * 秘密値から用途ごとの HMAC 鍵を導出し、その鍵で text の HMAC-SHA256 を小文字 16 進数で返す。
  * 秘密値が無効（空・"undefined"）なら None。有効な秘密値で暗号 API が失敗したら、固定文言の例外で Future を失敗させる
  */
def purposeHmacHex(secret: String, purpose: String, text: String): Future[Option[String]]
```

`PostingService`（private）:

```scala
/** スレ立てなら作成者表示IDを確定する。返信・キャップ・対象外の方式・識別元なし・鍵なしでは None */
private def creatorDisplayId(context: PostingContext, board: BoardId, axes: IdentifierAxes): Future[Option[CreatorDisplayId]]
```

3.4 関数の組み合わせ

```scala
// post の for 内。#74 の識別子生成（makeShikibetsu の後継）で >>1 の公開識別子と端末の5軸が決まった後、書き込みの前
named <- makeShikibetsu(sized, account, request)          // #74 で SLIP=1 の公開識別子を返すよう拡張される
creator <- creatorDisplayId(named, board.id, named.axes)  // 追加
...
// スレ作成の書き込み（#72 の新ストレージ）に title = form.subject と creatorDisplayId = creator を渡す

private def creatorDisplayId(context: PostingContext, board: BoardId, axes: IdentifierAxes): Future[Option[CreatorDisplayId]] =
  if (!context.creating) Future.successful(None)
  else CreatorDisplayRule.source(context.slip, context.cap.isDefined, context.publicIdentifier, axes) match {
    case CreatorDisplaySource.NoDisplay              => Future.successful(None)
    case CreatorDisplaySource.Slip(identifier)       => Future.successful(CreatorDisplayRule.slipDisplay(identifier))
    case CreatorDisplaySource.LegacyDevice(axes)     =>
      LegacyCreatorId.source(axes) match {
        case None         => Future.successful(None)                                // 有効な識別元が無い（Q9）
        case Some(source) =>
          val day = DateSalt.window(context.unixtime, "86400").toLong
          guarded(context, PostingStage.ThreadWrite, FailureClock.Unixtime) {     // Q7
            ports.hasher.purposeHmacHex(salt, "thread-creator-id", LegacyCreatorId.message(board, day, source)).map {
              case None      => ports.monitor.creatorKeyMissing(); None           // 鍵なし（Q2）。固定文言で記録し、付けない
              case Some(hex) => LegacyCreatorId.fromHex(hex)
            }
          }
      }
  }
```

- 表示経路は、保存したタイトル本体と表示IDから `ThreadTitle.display` で描画する（dat 第5フィールド、subject.txt、Web のスレ一覧・スレ詳細、過去ログ目次、アカウントの最近の投稿）。
- `context.slip`・`context.publicIdentifier`・`named.axes` は #74 の実装で入る値の仮名。名前は #74 の確定に合わせる。
- `ports.monitor` は鍵の欠落を記録する口の仮名。記録の手段は 7.3 Q2 で決める。

3.5 業務ロジック

- 旧方式の9桁：`[0-9a-f]{64}` を検査してから `n = java.lang.Long.parseLong(hex.take(15), 16)`（0 ≦ n < 2^60）。`(n % 1000000000L).toString` を左から `0` で9桁に埋める。`f"%09d"` はサーバーバンドルに `java.util.Formatter` を持ち込むため使わない（#59）。
- 旧方式の日付・板：`DateSalt.window(unixtime, "86400")`（JST の暦日）と物理板ID（フォームの `bbs`）。`BBS_ID_RESET`・`BBS_ID_GROUP` は使わない。
- 鍵：秘密値から用途ラベル（`thread-creator-id`）で導出した HMAC 鍵を使う（`HMAC(secret, "3ch:key:" + purpose)` を鍵にする）。秘密値が空・`"undefined"` なら生成しない。
- `BBS_SLIP=1` の表記：作成時点の >>1 の公開英数字識別子（表示名を除いた英数字部分。例 `82-f3b8AA`）に `★` を付ける（7.3 Q12）。
- 表示IDの形式検査（`CreatorDisplayId.parse`）：旧方式は `[0-9]{9}`、`BBS_SLIP=1` は #74 が定める英数字の形式＋`★`。どちらにも合わない値は表示しない。
- 長さ：`BBS_SUBJECT_COUNT` は利用者が入力したタイトル本体に適用する（現行のまま）。生成部分を含む描画後の長さは、プロトコル上の上限で別に検査する（7.3 Q10）。
- スレ立て規制のタイトルハッシュは、付加前の `form.subject` から作る（現行のまま）。

# 4. UI・画面項目

4.1 UI

- 画面の構成・コンポーネントは変更しない。タイトルを表示する箇所で、末尾に ` [表示ID]` が文字列として加わるだけ。

4.2 画面項目

スレッドタイトル（Web 版のスレ一覧・スレ詳細、専ブラ、過去ログ一覧、アカウントの最近の投稿）

- 表示・入力形式：テキスト（入力フォームは変更しない）
- データ型：String（タイトル本体と `Option[CreatorDisplayId]` から描画）
- データ取得元・設定先：#72 の新ストレージ
- 表示・入力条件：有効化した後に立ったスレッドで、表示IDがあるもの
- 初期値：該当なし（入力項目ではない）
- 入力制約：該当なし（タイトル本体の入力制約は既存の `BBS_SUBJECT_COUNT`）

4.3 イベント・操作

該当なし（新たな操作は無い）。

4.4 画面状態

該当なし（既存の画面状態を変えない）。

# 5. 異常系

鍵が無効（秘密値の未設定）

- 発生箇所：`Hasher.purposeHmacHex`
- 発生条件：秘密値が空または `"undefined"`
- エラー型・例外：`None`
- 処理継続・中断：スレ立てを続け、表示IDを付けない
- 利用者への通知：なし
- データ・システム状態への影響：表示IDの無いスレになる。欠落を固定文言で記録・監視する（秘密値・入力は記録しない）
- 復旧方法：Wrangler secret / `.dev.vars` を設定する。設定前に立ったスレッドには遡及しない
- 補足：公開識別子を必須とする連合配送は、#11 の側で別に拒否する（本設計の範囲外）

有効な鍵での HMAC 計算の失敗

- 発生箇所：`creatorDisplayId`（`Hasher.purposeHmacHex`）
- 発生条件：WebCrypto の失敗
- エラー型・例外：Future の失敗。`guarded` で `PostingError.Internal(ThreadWrite, ...)` になる
- 処理継続・中断：書き込みの前にスレ立てを中断する。部分的な書き込みはしない
- 利用者への通知：既存の内部エラー表示（Monazilla は既存のエラーマーカー）。文言に鍵・識別元を含めない
- データ・システム状態への影響：書き込み前なので何も保存されない
- 復旧方法：再送

有効な識別元が無い

- 発生箇所：`LegacyCreatorId.source`、`CreatorDisplayRule.source`
- 発生条件：端末の5軸がすべて欠落している。`BBS_SLIP=1` で公開識別子が得られない
- エラー型・例外：なし（`None` / `NoDisplay`）
- 処理継続・中断：続行し、表示IDを付けない。IP の欠落だけでは省略しない（IP を使わないため）
- 利用者への通知：なし
- データ・システム状態への影響：表示IDの無いスレになる
- 復旧方法：不要

保存値の形式不正

- 発生箇所：表示経路（`CreatorDisplayId.parse`）
- 発生条件：保存値が形式に合わない（移行誤り等）
- エラー型・例外：`None`
- 処理継続・中断：タイトル本体だけを表示する
- 利用者への通知：なし
- データ・システム状態への影響：なし（保存値は書き換えない）
- 復旧方法：#72 の照合手順で直す

# 6. 非機能要件

性能・スケーラビリティ

- スレ立て1回につき HMAC 1〜2回（鍵の導出と本体）。返信では計算しない。表示は文字列の連結だけ。

可用性・信頼性

- 鍵が無くてもスレ立ては止めない。有効な鍵で計算に失敗した場合だけ中断する（5章）。

セキュリティ

- 秘密値から用途分離した鍵で HMAC を計算し、鍵を知らない第三者が端末情報の空間を総当たりして逆算することを防ぐ。秘密値が無いときに公知の鍵・固定文字列・生 IP で代用しない。
- 旧方式は板・日付で値が変わり、板や日をまたいだ追跡に使えない。
- `BBS_SLIP=1` の値は >>1 に既に表示される公開識別子と同じで、新たな情報を出さない。
- 内部ID・アカウントID・生のネットワーク属性を表示IDに含めない。
- 表示IDを認証・規制・同一人物の判定に渡さない。

保守性・拡張性

- 方式の選択（`CreatorDisplayRule`）と生成（`LegacyCreatorId`）と描画（`ThreadTitle`）を分け、#74 の方式追加や #11 の配送から再利用できるようにする。HMAC の入力に版（`v1`）を含める。

互換性

- dat の5フィールド・subject 行の形式は不変。描画結果は ASCII と `★`（Shift_JIS 0x819A）だけを加える。
- 既存スレッドは変えない。現行ストレージには何も書かない。

アクセシビリティ

- 該当なし（テキストが増えるだけ）。

運用・監視

- 鍵の欠落を固定文言で記録する（7.3 Q2）。有効化した時点（切替日時または最初のスレッドキー）を docs に記録し、#72 の移行に引き継ぐ。

リソース・コスト

- スレッドごとに短い文字列1つ。無視できる。

# 7. その他

7.1 テスト観点

- 正常系
  - `BBS_SLIP=1` で、>>1 の公開英数字識別子＋`★` が表示IDになる。
  - 旧方式で、同一日・同一板・同一端末情報なら同じ9桁になる。日付・板・端末情報が違えば HMAC の入力が違う（フェイク Hasher の入力記録）。
  - 全表示経路（dat 第5フィールド、subject.txt、Web、過去ログ目次、アカウントの最近の投稿）で同じ文字列になる（workerd 統合テスト）。
- 異常系
  - キャップのスレ立て（924/900 を含む）では付けない。
  - 秘密値が空・`"undefined"` なら付けず、欠落を記録する。記録に秘密値・入力が含まれない。
  - 有効な鍵での HMAC 失敗で内部エラーになり、何も保存されない。
  - 端末の5軸がすべて欠落していれば付けない。IP が無いだけでは省略しない。
- 境界値
  - `fromHex`：剰余が 0（`000000000`）、先頭 0 の保持、`999999999`、長さ違い・大文字・符号・非 ASCII 数字は None。JVM と JS で同じ結果になる。
  - JST の日付境界（UTC 14:59:59 と 15:00:00）で旧方式の値が変わる。
  - `BBS_SUBJECT_COUNT` ちょうどの題名は付加後も拒否されない。描画後の長さの上限（Q10）で境界を確かめる。
- 業務ルール
  - 旧方式は `BBS_ID_RESET`・`BBS_ID_GROUP`・Lv・認証状態を変えても値が変わらない。
  - 旧キャップを使わない staff も一般の投稿者と同じ規則になる。
  - 利用者が題名に `[123456789]` や `[82-f3b8AA★]` を書いても除去しない。生成した表示IDは別に保持され、最後に描画される。
- 不変条件
  - 返信・スレ移動・設定変更・日付の経過で表示IDが変わらない。
  - 二重付加が起きない（表示IDの生成はスレ立て時だけ）。
- 状態遷移：該当なし（作成後は不変）。
- データ整合性
  - 表示IDとタイトル本体が同じ書き込みで保存される。D1 の投影でも同じ値になる。
- 並行実行：該当なし（既存の重複キー拒否のまま）。
- 既存機能への影響
  - 現行ストレージのままでは、スナップショット・統合テストが変わらない。
  - 有効化後：`create-*.json` の期待値を更新する（924・キャップは不変）。Monazilla の Shift_JIS 出力（`★` を含む）、Range・304 の既存テストが通る。
  - `WebHasher.purposeHmacHex` を RFC 4231 のテストベクタと鍵導出の期待値で確かめる。

7.2 設計上の判断

D1. 表記を作成時点の方式で選ぶ（2026-12-16 の暫定方針）

- 検討事項：Issue 本文は全員に9桁数字を付ける案。
- 採用案：`BBS_SLIP=1` は作成時点の公開英数字識別子＋`★`、旧端末情報方式は9桁。生成元を #74 の公開識別子に合わせる。
- 代替案：全員に IP キー由来の9桁を付ける（旧設計の推奨）。
- 採用理由：#74 の新識別子・連合識別子の方針と揃え、作成者表示IDを >>1 の識別子と照合できるようにする。IP を主な生成元にしない。

D2. 現行ストレージへ埋め込まず、#72 の `creator_display_id` に分けて保持する

- 採用案：表示IDはタイトル本体と別に保持し、表示経路で描画する。現行の dat・subjectList には書かない。
- 代替案：現行の dat 第5フィールドに埋め込む（旧設計の推奨）。または、現行の Thread DO に暫定キーを追加する。
- 採用理由：埋め込むと #72 の移行で、生成値と利用者の入力を分ける作業が二重に必要になる。暫定キーは現行の全表示経路の変更が必要で、ストレージ変更は #72 の人間設計の範囲になる。

D3. HMAC と鍵導出を `Hasher` port に置き、`AuthHmac` に委譲する

- 採用理由：PostingService はハッシュを port 経由で計算し、テストでフェイクに替えられる。WebCrypto の HMAC 実装は `AuthHmac` に既にある。

D4. 旧方式の変換を「先頭 60 ビット mod 10^9」とする

- 採用理由：JVM・JS で同じ結果になる `Long` の範囲で計算でき、剰余の偏りが約 10^-9 で無視できる。

7.3 未決事項・確認事項

2026-12-16 の暫定方針で方向が決まった点は「暫定」と書く。最終確定は #74・#72 の人間レビューで行う。

Q1. 方式と表記の対応、旧方式の生成元

- 暫定：`BBS_SLIP=1` は公開英数字識別子＋`★`、旧端末情報方式は9桁。IP・IPv6 /64 は主な生成元にしない。公開投稿のタイトル表記とフォールバックは #74 と合わせて設計する。
- 残る質問1：`off`・`checked`・`vvv`・`vvvvv`・従来16桁方式は、どの表記にするか。選択肢は (a) `off` は付けず、それ以外は旧方式9桁、(b) `BBS_SLIP=1` 以外はすべて旧方式9桁、(c) #74 の方式ごとに決める。推奨は (a)。`off` は公開識別子を隠すモードで、作成者表示IDも公開識別子にあたるため。
- 残る質問2：旧方式の「既存端末識別情報」に何を使うか。選択肢は (a) 端末の5軸（`IdentifierAxes`。認証済みなら端末ハッシュ、無ければ UA 解析）、(b) `checked` の種（県・市・AS・UA）、(c) (a) に AS を加える。推奨は (a)。端末情報に限られ、Lv・表示形式・ネットワーク属性に依存しない。ただし UA 解析の値は同じ機種の利用者で重なりやすい。
- 残る質問3：Client-ID・未認証の投稿者が `BBS_SLIP=1` の板でスレを立てたとき、#74 は従来16桁にフォールバックする案になっている。表記は旧方式9桁にするか。推奨は旧方式9桁（作成時点の実効方式で選ぶ）。

Q2. 鍵と欠落時の扱い

- 暫定：秘密値から用途分離した HMAC 鍵を使う。秘密値が未設定・無効なら生成しない。固定文字列・生 IP には代替しない。欠落時は表示IDなしとし、記録・監視する。
- 残る質問：(1) 秘密値は既存の投稿用 `salt` から導出するか、#74 と同じ秘密値を使うか。推奨は #74 の鍵の導出と揃える（#74 の確定に従う）。(2) 記録の手段。選択肢は (a) Workers の `console.error` に固定文言を出す、(b) 既存の記録用 port に送る。推奨は (a)。新たなストレージを要らない。

Q3. 表示経路

- 暫定：過去ログ目次を含む全表示経路で、作成時に確定した同じ文字列を使う。既存スレには遡及しない。追加の質問なし。

Q4. キャップのスレ立て

- 暫定：既定で付けない（924/900 を含む）。追加の質問なし。

Q5. 保持の場所と有効化の時期

- 暫定：#72 の人間主導の DB 設計で、タイトルと `creator_display_id` を分ける。現行文字列への先行埋め込みは原則行わない。切替時点と既存タイトルの扱いを記録する。
- 残る質問：#72 の新ストレージができるまで、#58 の実装（表示IDの確定段と描画）を止めるか。選択肢は (a) #72 の切替まで実装しない、(b) 確定段と描画だけ先に実装し、保存は #72 で接続する。推奨は (a)。(b) では保存先の無い段が使われないコードになる（AGENTS.md の未使用コードの規則）。

Q6. スコープと周期

- 暫定：`BBS_SLIP=1` は #74 の物理板・前半日替わり＋後半長期に従う。旧方式9桁は JST 日・物理板で用途分離し、`BBS_ID_RESET`・`BBS_ID_GROUP` に依存しない。どちらもタイトルは作成後不変。追加の質問なし。

Q7. 有効な鍵での HMAC 失敗

- 暫定：書き込み前にエラーにする（`ThreadWrite` 相当）。部分書き込みはしない。追加の質問なし。

Q8. 利用者が題名に括弧付きの値を書いた場合

- 暫定：利用者が入力した末尾の数字括弧等は消さない。二重付加の防止は生成側の責務で行う。
- 補足：題名では `★→☆` の置換が無いため、利用者は `[82-f3b8AA★]` の形も書ける。生成した表示IDは別に保持して最後に描画するので区別できる。専ブラの表示上は見分けにくいことを、docs に利用上の注意として書くか確認したい。推奨は書く。

Q9. 識別元が無い場合

- 暫定：IP の欠落だけを理由に省略しない。有効な識別元が無い場合は付けない。追加の質問なし。

Q10. 長さの上限

- 暫定：`BBS_SUBJECT_COUNT` は利用者が入力したタイトルに適用する。生成部分を含むプロトコル上の上限は別に検査する。
- 残る質問：プロトコル上の上限をいくつにするか。生成部分は旧方式で ` [` ＋9＋`]` の12文字、`BBS_SLIP=1` で #74 の識別子長＋`★` と括弧・空白（例 `82-f3b8AA` なら13文字）。選択肢は (a) 生成部分の形式と長さだけを固定値で検査する、(b) 描画後のタイトル全体に新しい上限（Shift_JIS のバイト数）を設ける。推奨は (a)。全体の上限は既存の設定に無く、新しい上限を設けると #72 の移行時に既存タイトルとの整合が要る。

Q11. 旧キャップを使わない staff

- 暫定：通常の利用者と同じ規則にする。追加の質問なし。

Q12. `BBS_SLIP=1` の表記の `★`

- 質問：`[82-f3b8AA★]` の `★` の意味を確認したい。Issue 本文は「★は出さない」としており、旧 v5 の ` [ID★]` やキャップの `★` と見分けにくい。
- 選択肢：(a) 例のとおり `★` を付ける、(b) 付けない、(c) 別の記号にする。
- 推奨：(a)。2026-12-16 の暫定方針の例に合わせる。Issue 本文の「★なし」は旧方式9桁だけに当てはまると読む。

7.4 特記事項

- Issue #58 本文と 2026-12-16 の暫定方針の差分（#74・#72 の人間レビューで確定する。本文は書き換えていない）

  | 項目 | Issue 本文 | 暫定方針 |
  | --- | --- | --- |
  | 表記 | 全員に9桁数字、★なし | `BBS_SLIP=1` は公開英数字識別子＋★、旧端末情報方式だけ9桁・★なし |
  | 生成元 | 新しい投稿者識別子の生成元（内部識別情報） | `BBS_SLIP=1` は #74 の公開識別子。旧方式は既存の端末識別情報（IP は主な生成元にしない） |
  | 周期 | 日替わり・板単位 | `BBS_SLIP=1` は #74 の前半日替わり＋後半長期。旧方式は JST 日・物理板 |
  | 保持 | DB でタイトルと表示用IDを分ける | 同じ（#72）。現行文字列への先行埋め込みはしない |

- 実装の前提：#74 の `BBS_SLIP=1` の生成（PR #121）と、#72 の新ストレージ（`creator_display_id`）。どちらも人間のレビュー・設計が先になる。
- 依存の追加は無い（WebCrypto は既存）。
- 実装進捗：未着手。`design-approved` は付いていない。暫定方針は実装承認ではない。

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
  1. （高）`context.identity.salt` は `SHA-256(salt)` で常に 64 文字になり、salt 未設定（`"undefined"`）でも鍵が公知の定数になる → 生の秘密値で有効性を判定し、未設定時は生成しないようにした。
  2. （中）D1 の「唯一の候補」は言い過ぎ → 2026-12-16 の改訂で D1 自体を置き換えた。
  3. （中）タイトルへの埋め込みと利用者の入力を #72 の移行で区別できない → 2026-12-16 の改訂で埋め込みをやめた（D2）。
  4. （中）IP が無い場合・付加後の長さ・旧キャップを使わない staff の扱い → Q9・Q10・Q11。
  5. （中）HMAC 失敗の段名と例外文言からの漏えい → Q7、5章。
  6. （低）アカウントの最近の投稿にもタイトルが記録される → 表示経路に含めた。
  7. （低）`fromHex` の入力検査と `f"%09d"` によるバンドル増 → 3.5。
  8. （低）テスト観点の不足 → 7.1。
  9. （低）過去ログ目次の保存形式への影響 → Q3。
- 2026-12-16 利用者の設計レビュー（PR #120 コメント。暫定方針、実装承認ではない）
  - Q1：IP・IPv6 /64 を主な生成元にしない。`BBS_SLIP=1` は作成時点の公開英数字識別子を `[82-f3b8AA★]` として固定、旧端末情報方式だけ9桁・★なし → 1.1・3章・D1 を書き換えた。残る質問（モードごとの対応、旧方式の端末情報、未認証時のフォールバック）を Q1 に、`★` の確認を Q12 に追加した。
  - Q2：用途分離した鍵。未設定・無効な鍵では生成しない。固定文字列・生 IP に代替しない。欠落時は ID なしで記録・監視する → `purposeHmacHex`、5章、Q2。
  - Q3・Q4・Q6・Q7・Q11：暫定方針どおりに反映した。
  - Q5：現行文字列へ先行して埋め込まない → 2章・D2 を書き換えた。実装を #72 の切替まで止めるかを Q5 に追加した。
  - Q8：利用者の入力は消さない。二重付加は生成側の責務で防ぐ → 1.1、Q8。
  - Q9：IP の欠落だけで省略しない。有効な識別元が無ければ付けない → 5章、Q9。
  - Q10：利用者の入力に `BBS_SUBJECT_COUNT` を適用し、プロトコル上の上限を別に検査する → 3.5。上限の値を Q10 に残した。
  - Issue 本文が旧案のままである点 → 7.4 に差分表を追加した（本文は書き換えていない）。
