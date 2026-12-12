詳細設計書：投稿識別子の表示方式（BBS_SLIP）と板・スレごとの AS ニックネーム（BBS_ASN_NICKNAMES）

- 設計者：Claude（夜間タスク）
- 関連Issue：#74（本 Issue）。関係するもの：#16（スレコマンドと `!SETTING`。PR #109 で設計中）、#58（スレタイに付ける投稿者 ID。PR #120 で設計中）、#72（次世代ストレージ。人手対応専用）、#11（ActivityPub）、#75（認証・アカウントの保存形式）
- 関連する機能要件・外部設計：
  - #74 本文「Requirements」「Architecture」「Identifier display modes (updated design)」
  - [auth-phoebe-rate-limit-design.md](../auth-phoebe-rate-limit-design.md) §5（`phoebe` 書式・5 軸・`BBS_ID_SHIKIBETSU`）、§8（連投規制の `shiki`）
  - [トリップ・ID廃止とスレ主表示.md](../トリップ・ID廃止とスレ主表示.md) §2.3（名前欄の `(@ユーザーID)`）
  - [post-rate-limit.md](../post-rate-limit.md)（`shiki` を照合に使う条件）
  - PR #109 の設計書 `docs/design/issue-16-thread-commands.md`（`BBS_SLIP` のキーと権限。D12・Q15〜Q17）

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - 名前欄の末尾に付ける公開識別子（以下「識別子」）の表示方式を、板とスレの設定 `BBS_SLIP` で選べるようにする。方式は #74 の 6 つ（`off`・`checked`・`vvv`・`vvvv`・`vvvvv`・`vvvvvv`）。既定は `vvv`（7.3 Q2）。
  - `vvv`・`vvvvv`・`checked` の先頭に付ける「AS ニックネーム」を、AS 番号から日替わり・板ごとに決める。候補の一覧（プール）は設定 `BBS_ASN_NICKNAMES` で板とスレごとに変えられ、無ければ組み込みの既定プールを使う。
  - 例：`vvv` は `(船見W H5-ab8cd3e2a9c90ae*)`、`checked` は `(船見)`、`vvvvv` は `(船見W aB3c-9DeF)`（#74 の表。`W` の意味は 7.3 Q3）。
- 入出力
  - 入力：投稿の接続元（AS 番号・県）、端末の 5 軸（[auth-phoebe-rate-limit-design.md](../auth-phoebe-rate-limit-design.md) §5.2 と同じ）、認証の Lv、板 ID、投稿時刻、板設定（SETTING.TXT）とスレ設定の `BBS_SLIP`・`BBS_ASN_NICKNAMES`、秘密値 `salt`。
  - 出力：dat 第 1 フィールド（名前欄）末尾の ` </b>(識別子)<b>`。dat の構造・区切り・エスケープ・文字コードの扱いは変えない。
- 業務ルール
  - 実効値の解決（#74 Requirements）
    - `BBS_ASN_NICKNAMES`：スレの値 → 板の値 → 組み込みの既定プール。値が無い・空・不正なら次の段に下がる。
    - `BBS_SLIP`：スレの値 → 板の値 → 既定（7.3 Q2）。#74「Resolve board/thread settings with an allowed-mode set; do not assume a linear strength hierarchy」により、方式同士に強さの順序を置かない。
  - ニックネームの割り当て：AS 番号を、板 ID と投稿日（日本時間）を混ぜた鍵付きハッシュにかけ、プールの件数で割った余りで選ぶ。同じ AS でも板・スレ（プールが違えば）・日付が違えば別のニックネームになる。別の AS が同じニックネームになることもある。ニックネームは一意な ID でも本人の証明でもない。
  - 派生する公開値（ニックネーム・県トークン・端末トークン・短縮 ID）はすべて日替わり（日本時間）・物理板ごとで、属性と開示範囲ごとに分けた鍵付きハッシュで作る（#74 Privacy）。
  - プールの検証：カンマ区切り、各項目の前後空白を除く、空の項目は捨てる、重複は最初の 1 つだけ残す、1 項目 1〜16 文字・最大 256 項目、危険な文字を含む値は不正（#74 Assignment and settings validation。細目は 3.5・7.3 Q6）。
  - 不正な設定で投稿を失敗させない。不正な値は無いものとして次の段に下がる。
  - 識別子は投稿時に描画して dat に保存し、後で設定が変わっても書き換えない（#74「Freeze the rendered public identifier」）。
  - 表示する識別子は規制・認証の入力にしない。表示方式を変えても規制を弱めない（#74「Preserve the existing canonical identifier and moderation inputs independently from the display nickname, so nickname collisions or configuration changes do not weaken abuse controls」）。連投規制の `shiki` の扱いは 7.2 D6・7.3 Q11。
  - キャップの投稿は今と同じく `★`（方式によらない）。
- 制約事項
  - #74「This feature should remain independent of the authentication/account database redesign」。新しい保存先・保存形式は作らない。
  - ネットワーク情報を出す `vvvv`・`vvvvvv` は、出す値（IP の一部か AS × 県か）・権限・投稿前の告知が #74 で未決。本書では型と解決の枠だけ定め、描画は 7.3 Q1 の段階 2 で扱う。
  - アカウント連携（Google など）の `A` 表示と、AS・県をアカウント由来の値に置き換える案は #74 で「実装前に確定する」とされている（7.3 Q9）。
- 対象範囲
  - 対象：`BBS_SLIP` の解決と `off`・`checked`・`vvv`・`vvvvv` の描画、`BBS_ASN_NICKNAMES` の解析・解決・割り当て、鍵付き派生、スレ立て時の書き写しの除外、ドキュメント（`docs/posting-identifier.md`）、テスト。
  - 対象（#16 と同時）：スレコマンドでの `BBS_ASN_NICKNAMES` の設定（#16 のレジストリに 1 項目足す。7.3 Q8）。
  - 段階 2（7.3 Q1）：`vvvv`・`vvvvvv` の描画、権限、投稿前の告知の UI。
  - 対象外：ActivityPub への配送（#11）、識別子の別保存（#72）、旧 `metadent` の互換（現行コードに存在しないので移行は不要。1.2）。

1.2 既存実装

- 関連するクラス・モジュール・関数
  - `bbs/.../service/posting/PostingService.scala`
    - `makeShikibetsu`：`BBS_ID_SHIKIBETSU`（既定 `checked`）で書式を選び、`NameField.withIdentity` で名前欄に付ける。キャップは `★`。
    - `identifierAxes`：端末の 5 軸。認証済で端末ハッシュがあればそれ、無ければ UA 解析表（R2 の `ua-profiles.json`）。
    - `threadSettings`：返信では `context.settings = 板設定.merged(スレ設定)`。スレだけの設定は context に残らない。
    - `postRateCheck`：`context.settings` の `BBS_ID_SHIKIBETSU`（既定 `checked`。既定の設定の文字列にも `checked` がある）を読み、`PostRateSettings.shikiSource` で `checked` のとき名前欄に付けた識別子 `context.shikibetsu` を照合に使う。`BBS_SLIP` を足すと、何もしなければ新しい表示用の文字列がそのまま照合に入ってしまう（7.2 D6）。
  - `common/.../domain/identity/`：`ShikibetsuMode`（`checked`・`raw`・`ken`・`city`・`as`・`phoebe`、それ以外は非表示）、`ShikibetsuSeeds`（`値 + group + date + saltHash` の種）、`ShikibetsuFormat`（`checked`・`phoebe`・`plain`）、`IdentifierAxes`、`DateSalt.window`（日本時間で `BBS_ID_RESET` 秒ごとの窓）。
  - `common/.../domain/posting/NameField.withIdentity`：`name + userSuffix + " </b>(識別子)<b>"`。識別子が空でも `()` を付ける（KB-09。現行の癖として固定）。
  - `bbs/.../domain/posting/moderation/PostRateSettings.copiedToThread` / `NotCopiedToThread`：スレ立て時に板設定をスレ設定へ書き写す。除外キー以外はすべて写る。
  - `bbs/.../service/posting/ports/Hasher`：`sha1Base64`・`sha256Hex` だけ。HMAC は認証側（`hash/AuthHmac.scala`）にあり、投稿側の port には無い。
  - `common/.../domain/BbsSettings`：`get`・`orElse`（空は既定）・`merged`。
- 現状の実装・仕様
  - `BBS_SLIP`・`BBS_ASN_NICKNAMES` を読む処理は無い。`metadent` という方式も無い（#74 の「If already persisted or accepted by a development version」に当たるものは無い）。
  - 既定の識別子は `checked`（`JP.AA.CC DD-UUUUUUUUUUUUUUUU`）。`phoebe`（`JP.AA CC-EEEFFFGGGZZZXXXD`）は板で明示したときだけ。
  - 識別子の種は `BBS_ID_GROUP`（既定は板 ID）と `BBS_ID_RESET`（既定 86400 秒）で決まり、板をまたいだ共通化や日替わり以外の周期も設定できる。
  - スレ設定を投稿で変える仕組みは今は `PhoebeCommand`（`!バルサン`・`!SETTING:BBS_PHOEBE:n`）だけ。一般の `!SETTING` は #16 で設計中。
- 再利用する処理
  - `IdentifierAxes`・`identifierAxes`（5 軸の値）、`ShikibetsuFormat.levelMark`（Lv の 0〜9・`*`）、`DateSalt.window`（日本時間の日の番号）、`NameField.withIdentity`、`BoardId`。
- 変更・削除する処理
  - `makeShikibetsu`：実効の `BBS_SLIP` があれば新しい描画（3.3 `PublicIdentifierRenderer`）に任せ、無ければ今の `BBS_ID_SHIKIBETSU` の分岐のまま（7.3 Q2 の推奨 (d) の実装 PR の時点。既定を切り替えた後、または (b) なら既定が `vvv` になる）。
  - `PostingContext`：スレだけの設定 `threadSettings` を持つ（実効値の解決に板とスレを分けて渡すため）。
  - `postRateCheck`・`PostRateSettings.shikiSource`：表示用の識別子ではなく、解決した `IdentifierScheme` と規制用の値で決める（7.2 D6）。
  - `PostingIdentity`：描画の入力 `IdentifierSubject` を作るメソッドを足す（7.2 D9）。
  - `Hasher`：`hmacSha256Hex` を足す（7.2 D3）。
  - `PostRateSettings.NotCopiedToThread`：`BBS_SLIP`・`BBS_ASN_NICKNAMES` を足す（スレの上書きが無いときに、後で変えた板の値に従うため）。
  - 削除する処理は無い。
- 既存機能への影響
  - `BBS_SLIP` を書いていない板は、Q2 (a)・(d) の切替前なら何も変わらない。(b) なら全板の識別子の書式が変わる（dat の構造は変わらない。過去の投稿はそのまま）。
  - Monazilla：識別子の文字が変わるだけ。ニックネームの漢字は既存の Shift_JIS 変換を通り、表に無い文字は今と同じく数値文字参照になる。
  - 連投規制・スレ立て規制・BAN・認証の入力は変わらない。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

- 取得
  - 板設定：R2 `ch3www` の `<板>/SETTING.TXT`（既存の `ports.settings.boardSettings`）から `BBS_SLIP`・`BBS_ASN_NICKNAMES`。
  - スレ設定：返信は Thread DO の既存の読み出し（`ports.threads.readForReply` の `ThreadSnapshot.settings`）から同じ 2 キー。
  - UA 解析表：既存の `ports.agents.load()`（R2 の `ua-profiles.json`）。
- 書き込み
  - 識別子は今と同じく名前欄の一部として dat に書く（Thread DO の既存の `addRes`）。識別子だけを別に保存しない。
  - スレ設定への書き込みは #16 のスレコマンドの経路だけ（7.3 Q8）。本書で新しい書き込みは作らない。
- データ間の関連
  - スレ設定の 2 キーは板設定を上書きする。本書の実装後のスレ立てでは書き写さないので、新しいスレのスレ設定にあるのはコマンドで明示した値だけになる。
  - ただし、実装前に立ったスレには、除外キー以外の板設定がすべて書き写されている。SETTING.TXT に `BBS_SLIP`・`BBS_ASN_NICKNAMES` が既に書かれていた板では、その値が既存スレの上書きとして効く（7.3 Q12）。

2.2 データ型

- 既存：`BbsSettings`（`common/.../domain/BbsSettings.scala`）、`ThreadSnapshot`、Thread DO のスレ設定の保存形式（`キー=値<>` の列）。
- 新しい保存型は無い。設定値の文法は 3.5。値に `<`・`>`・`=`・改行が入らないことを検証で保証するので、スレ設定の保存形式（`キー=値<>`）と衝突しない。

2.3 インターフェース

既存の port に 1 つ足す。

```scala
trait Hasher {
  // 既存の sha1Base64・sha256Hex はそのまま

  /**
   * HMAC-SHA-256 の 16 進。key は秘密値から作った鍵で、ログや応答に出さない
   */
  def hmacSha256Hex(key: String, message: String): Future[String]
}
```

- 実装は既存の `Hasher` の実装（WebCrypto）に足す。
- 鍵：`saltHash`（`sha256Hex(salt)`）は `digest`・キャップ・Cookie の種などにも連結して使われている。目的を分けるため、投稿ごとに 1 回 `slipKey = hmacSha256Hex(saltHash, "3ch-slip-key/1")` を求め、識別子の派生にはこの `slipKey` だけを使う（7.2 D3）。WebCrypto の `CryptoKey` の取り込みは 1 投稿で使い回せるよう実装で工夫する（同じ鍵で最大 8 回）。
- `salt` を変えると、すべての識別子とニックネームの割り当てが変わる（今の識別子と同じ）。
- 失敗時は Future の失敗（今の `sha256Hex` と同じ扱い。想定外の障害）。

2.4 データ整合性

- トランザクション境界・排他制御：変更なし。識別子は Worker で投稿前に描画し、既存の `addRes` で dat と一緒に書く。
- スレの途中で staff が `BBS_SLIP` を変えた直後に並行して投稿された返信は、変更前の値で描画されることがある。識別子は表示だけで規制に使わないため、ロックの中で描画し直さない（7.2 D7）。
- 不変条件
  - dat に書いた識別子は後から書き換えない。
  - 公開値はすべて (日本時間の日付, 物理板, 属性, 開示範囲) で分けた鍵付きハッシュから作り、生の AS・県・IP を `off`・`checked`・`vvv`・`vvvvv` に出さない。
- 冪等性・キャッシュ：該当なし（新しい書き込みもキャッシュも無い。UA 解析表のキャッシュは既存のまま）。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | レイヤー | 依存先 |
| --- | --- | --- | --- |
| `common/.../domain/identity/SlipMode` | `BBS_SLIP` の 6 方式と設定語の読み書き | common/domain（純粋） | なし |
| `common/.../domain/identity/AsnNicknamePool` | プールの解析・検証・既定プール・添字からの選択 | common/domain（純粋） | なし |
| `common/.../domain/identity/IdentifierPolicy` | 板とスレの設定から実効の方式とプールを決める | common/domain（純粋） | `BbsSettings`・`SlipMode`・`AsnNicknamePool`・`ShikibetsuMode` |
| `common/.../domain/identity/IdentifierDerivation` | 鍵付きハッシュに渡すメッセージ（ドメイン分離）を作る。ハッシュ値から添字・トークンを切り出す | common/domain（純粋） | なし |
| `common/.../domain/identity/SlipFormat` | 各方式の文字列の組み立て | common/domain（純粋） | `ShikibetsuFormat.levelMark` |
| `bbs/.../service/posting/PublicIdentifierRenderer` | 派生値をハッシュで求め、方式に応じて識別子を描画する | bbs/service | `Hasher`・上の domain |
| `PostingService.makeShikibetsu` | 旧方式と新方式の振り分け、名前欄への付加 | bbs/service | `PublicIdentifierRenderer` |

`SlipMode` は #16 の設計書（PR #109）でも同名の型を定義している。定義は本書の `common/.../domain/identity/SlipMode` の 1 か所にし、#16 のレジストリはそれを参照する（7.3 Q8）。

3.2 データ型

```scala
package io._3ch.common.domain.identity

/** BBS_SLIP の表示方式。value は設定に書く語。強さの順序は持たない */
enum SlipMode(val value: String) {
  case Off extends SlipMode("off")
  case Checked extends SlipMode("checked")
  case Vvv extends SlipMode("vvv")
  case Vvvv extends SlipMode("vvvv")
  case Vvvvv extends SlipMode("vvvvv")
  case Vvvvvv extends SlipMode("vvvvvv")

  /** AS・県などのネットワーク情報をそのまま出す方式 */
  def disclosesNetwork: Boolean = this == SlipMode.Vvvv || this == SlipMode.Vvvvvv
}

object SlipMode {

  /** 設定語を読む。小文字の 6 語だけ受け付け、それ以外は None */
  def parse(value: String): Option[SlipMode]
}

/** 検証済みのニックネームのプール。entries は 1〜256 件で、重複が無い */
final case class AsnNicknamePool private (entries: Vector[String]) {

  /** ハッシュから求めた非負の数で選ぶ。index % entries.size */
  def pick(index: Long): String
}

/** プールの設定値が不正な理由 */
enum NicknamePoolError {
  case TooMany(count: Int)
  case TooLong(entry: String)
  case UnsafeCharacter(entry: String)
}

/** 実効の識別子の方式 */
enum IdentifierScheme {
  /** BBS_SLIP が無いときの従来の BBS_ID_SHIKIBETSU（7.3 Q2 (a) の場合だけ使う） */
  case Legacy(mode: ShikibetsuMode)
  case Slip(mode: SlipMode)
}

/** 実効の方式とプール */
final case class IdentifierPolicy(scheme: IdentifierScheme, pool: AsnNicknamePool)

/** 派生値の属性。鍵付きハッシュのメッセージに混ぜて、属性ごとに別の値にする */
enum IdentifierAttribute(val code: String) {
  case AsnNickname extends IdentifierAttribute("asn-nick")
  case CombinedNickname extends IdentifierAttribute("combined-nick")
  case Region extends IdentifierAttribute("region")
  case Axis(axis: IdentifierAxis) extends IdentifierAttribute("axis-" + axis.code)
  case CompactAsn extends IdentifierAttribute("compact-asn")
  case CompactRegion extends IdentifierAttribute("compact-region")
  case CompactDeviceEnv extends IdentifierAttribute("compact-dev-env")
  case CompactDeviceSoft extends IdentifierAttribute("compact-dev-soft")
}

/** 開示範囲。ネットワーク情報を出す方式の派生値を、出さない方式と別にする */
enum DisclosureScope(val code: String) {
  case Standard extends DisclosureScope("std")
  case Network extends DisclosureScope("net")
}

/** 派生の範囲。date は日本時間の日の番号（DateSalt.window(unixtime, "86400")） */
final case class IdentifierScope(board: BoardId, date: Long)

/** 描画に使う投稿者の属性。値は投稿の接続元と端末の 5 軸 */
final case class IdentifierSubject(asn: String, region: String, axes: IdentifierAxes, lv: Int)
```

- `IdentifierAttribute.Axis` は enum の引数付き case（`values` は持たないが使わない）。WartRemover の制約で書けなければ、5 軸それぞれの case にする（軽微な差分として 7.4 に記録する）。
- `IdentifierSubject` は `PostingIdentity` から作る：`PostingIdentity.identifierSubject(axes: IdentifierAxes, lv: Int): IdentifierSubject`（7.2 D9）。

3.3 インターフェース

```scala
object AsnNicknamePool {

  /** 組み込みの既定プール（7.3 Q5） */
  val Default: AsnNicknamePool

  /** 1 件の最大文字数（コードポイント数） */
  val MaxLength: Int = 16

  /** 最大件数 */
  val MaxEntries: Int = 256

  /**
   * 設定値を読む。値が無い・空・空の項目だけなら Right(None)（次の段に下がる）。
   * 前後空白を除き、空の項目を捨て、重複は最初の 1 つを残す。1 件でも不正なら Left
   */
  def parse(raw: Option[String]): Either[NicknamePoolError, Option[AsnNicknamePool]]
}

object IdentifierPolicy {

  /**
   * 板とスレの設定から実効値を決める。thread は返信ならスレ設定、スレ立てなら空（7.3 Q7 で変わりうる）。
   * BBS_SLIP・BBS_ASN_NICKNAMES とも、スレ → 板 → 既定の順で、無い・空・不正な段は飛ばす
   */
  def resolve(board: BbsSettings, thread: BbsSettings): IdentifierPolicy
}

object IdentifierDerivation {

  /**
   * 鍵付きハッシュに渡すメッセージ。属性・開示範囲・板・日付・値を区切り文字で連結し、版を付ける。
   * 区切り文字は値に現れうるので、値は最後に置き、長さを前置する
   */
  def message(scope: IdentifierScope, attribute: IdentifierAttribute, disclosure: DisclosureScope, value: String): String

  /** 16 進のハッシュの先頭 12 桁（48 bit）を非負の数にする。ニックネームの選択に使う */
  def index(hex: String): Long

  /** 16 進のハッシュから、識別子用の文字（7.3 Q4）を n 文字作る */
  def token(hex: String, n: Int): String
}

object SlipFormat {

  /** checked：ニックネームだけ */
  def checked(nickname: String): String

  /** vvv：ニックネーム、県トークン 2 文字、端末 5 軸 × 3 文字、Lv 表示（7.3 Q3・Q9） */
  def vvv(nickname: String, region: String, axes: Seq[String], indicator: String): String

  /** vvvvv：ニックネームと短縮 ID aarr-dddd（7.3 Q3） */
  def vvvvv(nickname: String, compact: String): String

  /** 短縮 ID。各引数は 2 文字 */
  def compact(asn: String, region: String, deviceEnv: String, deviceSoft: String): String
}
```

```scala
package io._3ch.bbs.service.posting

/** BBS_SLIP の識別子を描画する。key は HMAC の鍵（saltHash） */
final class PublicIdentifierRenderer(hasher: Hasher, key: String) {

  /**
   * 方式に応じて識別子を返す。Off は空。Vvvv・Vvvvvv は段階 2 まで描画しない（7.3 Q1 の推奨では
   * 方式として受け付けず IdentifierPolicy.resolve が次の段に下げるので、ここには来ない）
   */
  def render(mode: SlipMode, pool: AsnNicknamePool, scope: IdentifierScope, subject: IdentifierSubject): Future[String]
}
```

3.4 関数の組み合わせ

```scala
// PostingService（抜粋。既存の段の並びは変えない）
private def makeShikibetsu(context: PostingContext, account: PostingAccount, request: PostingRequest): Future[PostingContext] = {
  val policy = IdentifierPolicy.resolve(boardOnly(context), context.threadSettings)
  val shikibetsu: Future[String] =
    if (context.cap.isDefined) Future.successful("★")
    else policy.scheme match {
      case IdentifierScheme.Legacy(mode) => legacyShikibetsu(mode, context, account, request) // 今の分岐をそのまま移す
      case IdentifierScheme.Slip(mode) =>
        for {
          axes <- identifierAxes(account, request)
          scope = IdentifierScope(boardId(context), DateSalt.window(context.unixtime, "86400").toLong)
          subject = context.identity.identifierSubject(axes, account.lv)
          value <- renderer(context).render(mode, policy.pool, scope, subject)
        } yield value
    }
  shikibetsu.map { value =>
    val suffix = PostingUser.nameSuffix(account.user, context.form.showId, context.cap.isDefined)
    context.copy(shikibetsu = value, form = context.form.copy(name = nameWith(policy, context.form.name, suffix, value)))
  }
}

// PublicIdentifierRenderer.render（vvv の例）
def render(mode, pool, scope, subject) = mode match {
  case SlipMode.Off => Future.successful("")
  case SlipMode.Checked =>
    hmac(scope, CombinedNickname, Standard, combined(subject)).map(h => SlipFormat.checked(pool.pick(index(h))))
  case SlipMode.Vvv =>
    for {
      nick <- hmac(scope, AsnNickname, Standard, subject.asn).map(h => pool.pick(index(h)))
      region <- hmac(scope, Region, Standard, subject.region).map(token(_, 2))
      axes <- Future.traverse(IdentifierAxis.values.toSeq)(axisToken(scope, subject.axes, _))
    } yield SlipFormat.vvv(nick, region, axes, ShikibetsuFormat.levelMark(subject.lv))
  case SlipMode.Vvvvv =>
    for {
      nick <- 上と同じ
      aa <- hmac(scope, CompactAsn, Standard, subject.asn).map(token(_, 2))
      rr <- hmac(scope, CompactRegion, Standard, subject.region).map(token(_, 2))
      env <- hmac(scope, CompactDeviceEnv, Standard, envOf(subject.axes)).map(token(_, 2))
      soft <- hmac(scope, CompactDeviceSoft, Standard, softOf(subject.axes)).map(token(_, 2))
    } yield SlipFormat.vvvvv(nick, SlipFormat.compact(aa, rr, env, soft))
}
// hmac(scope, attr, disc, value) = hasher.hmacSha256Hex(key, IdentifierDerivation.message(scope, attr, disc, value))
```

- `boardOnly(context)`：板設定。今の `context.settings` は返信でスレ設定を混ぜた値なので、`PostingBoard.settings`（`boardSettings` の段で得た板設定）を `makeShikibetsu` に渡す。
- `context.threadSettings`：`threadSettings` の段で `snapshot.settings` を入れる。スレ立ては空。
- `nameWith`：`Slip(Off)` では識別子の ` </b>()<b>` だけを付けない。`(@ユーザーID)` の ` </b>(@uid)<b>` と、後の段の `(主)` は今と同じく付ける（7.2 D5）。それ以外は `NameField.withIdentity`。
- `renderer(context)`：投稿ごとに `slipKey` を 1 回求めて作る（2.3）。

```scala
// postRateCheck（抜粋）。表示用の識別子ではなく、規制用の値を渡す（7.2 D6・7.3 Q11 の推奨 (a)）
mode = policy.scheme match {
  case IdentifierScheme.Legacy(m) => m
  case IdentifierScheme.Slip(_)   => ShikibetsuMode.parse(context.settings.orElse("BBS_ID_SHIKIBETSU", "checked"))
}
source = PostRateSettings.shikiSource(mode, context.cap.isDefined, context.moderationShikibetsu)
```

- `context.moderationShikibetsu`：旧 `checked` 書式の文字列。`Legacy(Checked)` では表示用と同じ値。`Slip` で旧モードが `checked` の板では、表示はしないが同じ算出（`ShikibetsuFormat.checked`）で求めて context に持つ（ハッシュ 4 回の追加）。それ以外は空。
- ハッシュの呼び出しは各方式で 3〜8 回。今の `phoebe`（1 方式あたり 7 回の SHA-256＋SHA-1）と同程度。

3.5 業務ルール

- `IdentifierPolicy.resolve`
  - `BBS_SLIP`：`thread.get("BBS_SLIP").map(_.trim).flatMap(SlipMode.parse)` → 板 → 既定。空・知らない語（`VVV`・`metadent` など）は無いものとして次の段へ。段階 2 までは `vvvv`・`vvvvvv` も無いものとして扱う（7.3 Q1）。
  - 既定：7.3 Q2 (a)・(d) の切替前なら `IdentifierScheme.Legacy(ShikibetsuMode.parse(merged.orElse("BBS_ID_SHIKIBETSU", "checked")))`。(b) なら `Slip(Vvv)`。
  - `BBS_ASN_NICKNAMES`：スレの `parse` が `Right(Some)` ならそれ、`Right(None)`・`Left` なら板、同様に無ければ `Default`。
- `AsnNicknamePool.parse`
  - 区切りは半角カンマ `,` だけ（#74 の例どおり）。全角の `、` は区切りにしない（項目の文字として不正になる。7.3 Q6）。
  - 各項目は前後の空白（半角・全角）を除く。空は捨てる。重複は最初を残す。
  - 文字数はコードポイントで数え、1〜16。
  - 使える文字：ひらがな、カタカナ（長音 `ー`・中黒 `・` を含む）、CJK 統合漢字（U+4E00〜U+9FFF）、`々`、英数字（半角・全角）。それ以外（`<`・`>`・`&`・`"`・`'`・`(`・`)`・`=`・空白・制御文字・絵文字など）を含めば `UnsafeCharacter`（7.3 Q6）。
  - 項目数は重複と空を除いた後で 256 まで。
- 日付と板
  - 日付は `DateSalt.window(unixtime, "86400")`（日本時間の 0 時区切り）。新方式は `BBS_ID_RESET` を読まない（7.3 Q4）。
  - 板は `BoardId.create(context.form.bbs)`（物理板 ID）。新方式は `BBS_ID_GROUP` を読まない（7.3 Q4）。
- 派生値
  - メッセージは `"3ch-slip/1|" + disclosure.code + "|" + attribute.code + "|" + board + "|" + date + "|" + value.length + ":" + value`。
  - ニックネームの添字は `index(hmac)`（48 bit）を件数で割った余り。偏りは件数 256 でも 2^-40 程度で無視できる。
  - トークンの文字集合は今の識別子と同じ Base64 の文字（`A-Z a-z 0-9 + /`）。16 進の HMAC を 6 bit ずつ区切って当てる（7.3 Q4）。
  - 端末 5 軸：欠損した軸は今と同じく `000`。それ以外は軸ごとに `Axis(axis)` の HMAC を 3 文字。
  - `checked` の結合値：AS・県・5 軸の値（欠損は空）を `|` で連結。Lv は混ぜない（#74「exclude volatile level state」）。
  - `vvvvv` の `dddd`：前 2 文字は端末・環境（E・G 軸）、後 2 文字はソフトウェア（F・Z・X 軸）から（#74 の「two-by-two split ... is a candidate」。7.3 Q10）。
  - Lv 表示：`ShikibetsuFormat.levelMark(lv)`（未ログイン 0、1〜9、10 以上 `*`）。`A` は 7.3 Q9。
- 書式（`W` の扱いは 7.3 Q3。下は `W` を含めない推奨案）
  - `checked`：`船見`
  - `vvv`：`船見 H5-ab8cd3e2a9c90ae*`（ニックネーム、半角空白、県 2 文字、`-`、5 軸 15 文字、Lv 1 文字）
  - `vvvvv`：`船見 aB3c-9DeF`
- スレ立て時の書き写し：`NotCopiedToThread` に `BBS_SLIP`・`BBS_ASN_NICKNAMES` を足す。

# 4. UI・画面項目

4.1 UI

該当なし（段階 1 は名前欄の識別子の文字が変わるだけで、画面の構成・部品は変えない。設定は既存の SETTING.TXT の編集で書く）。段階 2 の「ネットワーク情報を出すことの投稿前の告知」（#74）は、方式と権限が決まってから別に設計する（7.3 Q1）。

4.2 画面項目

該当なし（4.1 のとおり）。Web 版の読み込み画面は dat の名前欄をそのまま描画しており、識別子の部分に専用の項目は無い。

4.3 イベント・操作

該当なし（新しい操作は無い。スレコマンドの操作は #16）。

4.4 画面状態

該当なし（新しい画面状態は無い）。

# 5. 異常系

設定値の誤り（`BBS_SLIP`）

- 発生箇所：`IdentifierPolicy.resolve`
- 発生条件：知らない語・大文字・空
- エラー型・例外：なし（`SlipMode.parse` が None）
- 処理継続・中断：継続。次の段の値を使う。
- 利用者への通知：なし（投稿者の責任ではないため）。
- データ・システム状態への影響：なし。
- 復旧方法：板管理者が SETTING.TXT を直す。`docs/posting-identifier.md` に書ける値を書く。

設定値の誤り（`BBS_ASN_NICKNAMES`）

- 発生箇所：`AsnNicknamePool.parse`
- 発生条件：257 件以上、17 文字以上の項目、使えない文字
- エラー型・例外：`Left(NicknamePoolError)`
- 処理継続・中断：継続。その段を無いものとして次の段（最後は既定プール）を使う。
- 利用者への通知：なし。
- データ・システム状態への影響：なし。
- 復旧方法：板管理者が直す。スレの値は staff がスレコマンドで消す（#16。7.3 Q8）。

HMAC の失敗

- 発生箇所：`Hasher.hmacSha256Hex`
- 発生条件：WebCrypto の障害（通常は起きない）
- エラー型・例外：Future の失敗
- 処理継続・中断：中断。今のハッシュの失敗と同じく、`PostingService.post` の想定外の障害として扱う（拒否ではない）。
- 利用者への通知：今と同じ障害応答。
- データ・システム状態への影響：書き込み前なので無し。
- 復旧方法：再投稿。

接続元の情報の欠け

- 発生箇所：`PostingService.initial`（既存）
- 発生条件：Cloudflare の `asn`・`region` が無い
- 処理継続・中断：継続。今と同じ既定値（AS は `0000`、県は `catv?`）で派生するので、該当する投稿者は同じ板・同じ日に同じニックネーム・県トークンになる（今の識別子と同じ性質）。

UA 解析表の読み込み失敗

- 既存のまま（最後に読めた表、無ければ `000`）。

# 6. 非機能要件

性能・スケーラビリティ

- 1 投稿あたりの HMAC は最大 8 回（`vvvvv`）。WebCrypto の非同期呼び出しで、今の `phoebe` と同程度。R2・DO の追加の読み出しは無い。

可用性・信頼性

- 不正な設定で投稿を止めない（5 章）。

セキュリティ

- 鍵は既存の秘密値 `salt` から作った `saltHash`。HMAC にすることで、鍵を知らない者が AS・県から識別子を逆算できない。
- 属性・開示範囲ごとにメッセージを分け、同じ AS でも方式・属性が違えば別の値にする（方式をまたいだ突合を防ぐ。#74）。
- `off`・`checked`・`vvv`・`vvvvv` は生の AS・県・IP を出さない。
- ニックネームは HTML に効く文字を使えないので、dat・Web の出力を壊さない。
- 鍵・salt・生の属性をログ・応答・設計書に出さない。

保守性・拡張性

- 方式の判定・書式は common の純粋関数に置き、単体テストで固定する。段階 2 は `SlipMode.Vvvv`・`Vvvvvv` の描画と開示範囲 `Network` を足すだけで済むようにする。

互換性

- dat の 5 フィールド・区切り・名前欄の ` </b>(...)<b>` の形は変えない。Shift_JIS 変換は既存のまま。
- Q2 の推奨 (d) では、実装の PR で既存の板の識別子は変わらず、既定を切り替える PR で変わる（過去の dat はそのまま）。(b) では実装と同時に変わる。
- 連投規制の `shiki` には表示用の識別子を渡さない。推奨案では `BBS_SLIP` を書いても旧 `checked` の値で今と同じく照合する（7.2 D6・7.3 Q11）。

アクセシビリティ

- 該当なし（画面の構造を変えない）。

運用・監視

- 新しいログは出さない。設定の誤りは `docs/posting-identifier.md` の手順で確かめる。

リソース・コスト

- 追加のストレージ・リクエストは無い。

# 7. その他

7.1 テスト観点

- 正常系
  - `SlipModeSuite`：6 語の読み、`VVV`・`metadent`・空・`vv` は None。
  - `AsnNicknamePoolSuite`：既定プール、`赤座,歳納` の解析、前後空白・全角空白、空の項目、重複、`pick` の余り。
  - `IdentifierPolicySuite`：スレ → 板 → 既定の各段、スレが空・不正なら板、両方無ければ既定（Q2 の結論で期待値を決める）。
  - `IdentifierDerivationSuite`：メッセージの形、`index`・`token` の境界、属性・開示範囲・板・日付・値のどれかを変えると別のメッセージになること。
  - `SlipFormatSuite`：各方式の文字列。
  - `PublicIdentifierRendererSuite`（固定の Hasher）：同じ入力で同じ識別子、日付・板・プールを変えると変わる、`checked` が Lv で変わらない、欠損軸の `000`。
  - `PostingServiceSuite`：板の `BBS_SLIP=vvv`、スレの上書き、`off` で名前欄に何も付かない、キャップは `★`、`(@ユーザーID)` の順序（`名前 </b>(@uid)<b> </b>(識別子)<b>`）。
  - `PostingServiceSuite`：連投規制の `shiki` に、`BBS_SLIP` の板では表示用の文字列ではなく旧 `checked` の値が入る（7.3 Q11 (a)）。同じ投稿者の `vvv` と `vvvvv` のトークンが一致しない（方式をまたいだ突合の防止）。
- 異常系：プールの 257 件・17 文字・`<`・`&`・`(`・制御文字・絵文字で板に下がる。HMAC の失敗で Future が失敗する。
- 端末情報の欠け：未ログイン、認証済で端末ハッシュ（Cookie の `dev`）が無い（専ブラのキー認証など。UA 解析に下がる）、UA 解析表が無い（E・F・G が `000`）。部分一致（5 軸のうち一部だけ同じ投稿者同士で、同じ軸のトークンだけが一致する）。
- 境界値：プール 1 件と 256 件、項目 1 文字と 16 文字（サロゲートペアは 1 文字として数えるが使えない文字）、日本時間 23:59:59 と 0:00:00 で日付が変わる。
- 業務ルール：同じ AS が板 A と板 B で別のニックネームになりうる（固定の Hasher で確かめる）、別の AS が同じニックネームになりうる（1 件のプール）。
- 不変条件：`off`・`checked`・`vvv`・`vvvvv` の出力に生の AS・県が含まれない。
- 状態遷移：板の `BBS_SLIP` を変えても、それ以前の dat は変わらない（統合テスト）。
- データ整合性：スレ立てで `BBS_SLIP`・`BBS_ASN_NICKNAMES` がスレ設定に書き写されない。
- 並行実行：該当なし（2.4。描画は Worker の 1 回だけ）。
- 既存機能への影響
  - `BBS_SLIP` の無い板で、既存の `PostingSnapshotSuite`・`PostingSuite`・golden が変わらない（Q2 (a) の場合）。(b) では既定の識別子を含むスナップショットを更新し、更新の差分が識別子だけであることを確かめる。
  - Monazilla：Shift_JIS の dat に既定プールの漢字が正しく出る（workerd の統合テスト）。
  - 認証・BAN・スレ立て規制：入力が変わらない（`BBS_SLIP` の有無で `ThreadCreationLimit`・`ModerationInput`・認証の結果が同じ）。

7.2 設計上の判断

- D1 新しい方式を `BBS_ID_SHIKIBETSU` の値に足さず、別キー `BBS_SLIP` にする
  - 採用：別キー。#74 が「Retain the traditional `BBS_SLIP` naming」と指定し、#16 の設計もそのキーで権限を決めているため。
  - 代替：`BBS_ID_SHIKIBETSU=vvv` など（#74 の指定に合わない。`checked` が両方で別の意味になり混乱する）。
- D2 派生の範囲を物理板と日本時間の日付に固定する
  - 採用：新方式は `BBS_ID_GROUP`・`BBS_ID_RESET` を読まない。#74「All derived public identifiers ... rotate daily and are board-scoped」。
  - 代替：今の 2 キーにも従う（板をまたいだ共通化ができ、#74 に反する）。7.3 Q4 で確認する。
- D3 鍵付きハッシュを HMAC-SHA-256 にし、目的別の鍵を使う
  - 採用：`Hasher` に `hmacSha256Hex` を足し、`saltHash` から識別子専用の鍵 `slipKey` を導いて使う（2.3）。#74 は「keyed hash」「domain-separated keyed transformations」を求めている。今の「値＋秘密値を連結して SHA-256」でも秘密値を知らなければ逆算できないが、連結の境界があいまいで、ドメイン分離を明示しにくい。
  - 代替：今の連結方式に属性名を混ぜる（`ShikibetsuSeeds.axisSeed` と同じ形）。依存の追加は無く WebCrypto の HMAC で足りる。
- D4 ニックネームの選択に 48 bit を使う
  - 採用：16 進 12 桁を `Long` に読む（Scala.js の `Long` は 64 bit を模擬するので正確）。`Double` を経由しない。余りの偏りは無視できる。
- D5 `off` では識別子の ` </b>()<b>` を付けない（`(@ユーザーID)`・`(主)` は付ける）
  - 採用：#74 の表の `off` は「(no identifier)」。今の `BBS_ID_SHIKIBETSU=d` は空の `()` を付ける癖（KB-09）があり、既存の板の dat の互換のためそのまま残すが、新しい方式には持ち込まない。
- D6 連投規制の `shiki` に表示用の識別子を渡さない
  - 問題：今の `postRateCheck` は `BBS_ID_SHIKIBETSU=checked`（既定）なら名前欄の識別子をそのまま照合に使う。`BBS_SLIP` の板でそのままにすると、新 `checked`（ニックネームだけ。既定プールでは 11 通り）が照合に入り、別人の巻き添えが大量に起きる。
  - 採用：`shiki` の入力を、表示とは別の「規制用の値」にする。値をどうするか（旧 `checked` を内部で求め続けるか、照合をやめるか）は #74 の「configuration changes do not weaken abuse controls」に関わるので 7.3 Q11 で確認する。
- D9 `IdentifierSubject` を `PostingIdentity` から作る
  - 採用：#74「Integrate it into `PostingIdentity`」。`PostingIdentity`（bbs/domain）に、描画に使う属性だけを取り出す `identifierSubject` を足す。描画の純粋関数は common にあり、bbs/domain の型に依存できないので、入力は common の `IdentifierSubject` にする。ニックネームなどの結果は `PostingIdentity` や Account に保存しない（#74「Do not persist the resolved nickname as an Account DO attribute」）。
- D7 識別子を Thread DO のロックの中で描画し直さない
  - 採用：識別子は表示だけで、規制・認証に使わない。スレ設定の変更と並行した 1 件が古い方式で描画されても害は小さい。ロックの中で描画すると UA 解析表・HMAC を DO に持ち込むことになる。
- D8 不正な設定は段ごとに捨てて次の段に下がる
  - 採用：#74「An unset or empty effective pool falls back to the next configuration level. Invalid values must not cause posting failures」。不正な項目だけを捨てる案は、打ち間違いでプールが黙って変わるので採らない（7.3 Q6）。

7.3 未決事項・確認事項

- Q1 段階分け（`vvvv`・`vvvvvv` の扱い）
  - 質問：ネットワーク情報を出す 2 方式は、出す値（IPv4 の上 2 オクテット・IPv6 のプレフィックス長、または AS × 県）、権限（誰が選べるか。板で許す方式の集合のキー名）、投稿前の告知の UI が #74 で未決。本 Issue の実装をどう分けるか。
  - 選択肢：(a) 段階 1 で `off`・`checked`・`vvv`・`vvvvv` とプールを実装し、`vvvv`・`vvvvvv` は 3 点が決まってから段階 2 で設計・実装する（段階 1 では設定に書いても無いものとして次の段に下がる）、(b) 3 点を決めてから全部を一度に実装する。
  - 推奨：(a)。#74 の大部分（プール・既定方式・短縮 ID）は 2 方式に依存せず、先に使えるようになる。段階 2 のための未使用コードは置かない。
- Q2 既定の方式と `BBS_ID_SHIKIBETSU` との関係
  - 質問：#74 は既定を `vvv` とする。一方、[auth-phoebe-rate-limit-design.md](../auth-phoebe-rate-limit-design.md) §5.4 は「既定値の切替は承認後」とし、全板の識別子が変わる。`BBS_SLIP` が板にもスレにも無いとき、どうするか。
  - 選択肢：(a) 今の `BBS_ID_SHIKIBETSU`（既定 `checked`）のまま。`vvv` を既定にするのは、各板の SETTING.TXT（または既定の設定 `BbsSettings` の既定値の文字列）に `BBS_SLIP=vvv` を書くことで行う、(b) コードの既定を `vvv` にし、`BBS_ID_SHIKIBETSU` は `BBS_SLIP` が無い場合も読まない（旧方式は廃止）、(c) (b) と同じだが、`BBS_ID_SHIKIBETSU` を明示した板だけ旧方式を残す（既定の設定の文字列に `BBS_ID_SHIKIBETSU=checked` が入っているので、明示かどうかを区別できない点に注意）。
  - 注意：既定の設定の文字列（`BbsSettings` の既定値）は、`BoardRepository` が SETTING.TXT の無い板にだけ使う。SETTING.TXT のある既存の板には効かないので、(a) で全板を `vvv` にするには各板の SETTING.TXT に書く必要がある。
  - 選択肢 (d)：コードの既定を `vvv` にする（#74 どおり）が、実装の PR では (a) と同じく旧方式を既定のままにし、既定を切り替える 1 行の変更を別の PR（切替の時期を決めて出す）にする。
  - 推奨：(d)。#74 の「default to `vvv`」をコードで満たしつつ、全板の識別子が変わる時期を利用者が決められる。既存のスナップショット・連投規制（D6）への影響を切替の PR で確かめられる。切替前の動きは (a) と同じ。
- Q3 例の `W` と国コード
  - 質問：#74 の例 `(船見W H5-...)` の `W` が何を表すか、現行コードにも docs にも定義が無い。#74 本文の「mobile suffix」のことか。また今の `phoebe` 書式にある国コード（`JP.`）は `vvv` では出さないのか。
  - 選択肢：(a) `W` は段階 1 では出さず、意味と算出方法が決まってから足す（国コードも出さない）、(b) `W` を回線種別（例：Client Hints の `Sec-CH-UA-Mobile` が `?1` なら別の文字）として定義する（Issue に無い仕様の追加になる）、(c) 国コードを `W` の位置に出す。
  - 推奨：(a)。定義の無い文字を推測で出さない。決まったら `SlipFormat` に 1 引数足すだけで済む。
- Q4 派生の範囲・文字集合
  - 質問：新方式で `BBS_ID_GROUP`（板をまたいだ共通化）と `BBS_ID_RESET`（日替わり以外の周期）を無視してよいか（D2）。トークンの文字集合は今と同じ Base64（`+`・`/` を含む）でよいか。
  - 選択肢：(a) どちらも無視し、Base64 のまま、(b) 2 キーに従う、(c) 文字集合を英数字だけにする（例の `ab8cd3e2a9c90ae`・`aB3c-9DeF` は英数字だけ）。
  - 推奨：(a)。#74 の「daily」「board-scoped」に合う。文字集合は `phoebe` と揃える。(c) にしたい場合は `token` の 1 か所を変えるだけで済む。
- Q5 既定プール
  - 質問：#74 の「Initial proposed entries」`赤座,歳納,船見,吉川,杉浦,池田,大室,古谷,松本,西垣,なもり`（11 件）を既定にしてよいか（「なもり」を含めるか）。
  - 推奨：Issue の 11 件どおり。
  - 注意：新 `checked` はニックネームだけを出すので、既定プールでは 1 つの板で 11 通りしか見分けられない（#74 の表どおりの仕様。ニックネームは一意な ID ではない）。プールを大きくするのは板・スレの設定で行える。
- Q6 プールの検証の細目
  - 質問：3.5 の使える文字（ひらがな・カタカナ・CJK 統合漢字・`々`・英数字）でよいか。全角の `、` を区切りに使えないこと、1 件でも不正なら段ごと捨てる（D8）ことでよいか。上限 256 件・16 文字（#74 の「Proposed limits」）で確定してよいか。
  - 選択肢（文字）：(a) 上のとおり、(b) さらに JIS X 0208（Shift_JIS で表せる文字）に限る。CJK 統合漢字には Shift_JIS に無い字があり、Monazilla の dat では数値文字参照（`&#...;`）として出る。
  - 推奨：文字は (b)、ほかは上のとおり。専ブラで数値文字参照がそのまま見えるのを避ける。判定は common の純粋関数に置けないので（Shift_JIS の表は `bbs/util/SjisEncoding`）、`parse` に判定関数を渡すか、`bbs/domain` に置く（実装の詳細は承認後に決め、7.4 に記録する）。記号を許すと `(`・`)`・`<` などで表示が崩れたり、他の方式の識別子に似せたりできる。
- Q7 スレ立てのコマンドで決めた方式を >>1 に効かせるか
  - 質問：#16 のスレコマンドで、スレ立てのときに `!SETTING:BBS_SLIP=checked` や `!SETTING:BBS_ASN_NICKNAMES=...` を書いたとき、>>1 自身の識別子をその値で描画するか。#16 の設計では、コマンドは Thread DO で投稿と同じ `put` に当てるので、Worker で識別子を描画する時点ではスレ設定にまだ無い。
  - 選択肢：(a) 描画する（#16 の `ThreadCommandPolicy` で検証した変更を `IdentifierPolicy.resolve` の `thread` に重ねる。スレ立てには前のスレ設定が無いので、ロックの外で決めても食い違わない）、(b) >>1 は板の方式で、>>2 から変わる。
  - 推奨：(a)。スレの識別子の方式が >>1 から揃う。#16 の実装と同時か後に入れる。
- Q8 スレコマンドでの `BBS_ASN_NICKNAMES` と #16 との順序
  - 質問：#74 の「Integrate with the existing thread-settings mechanism」は #16 の汎用の `!SETTING` に依存する（今あるのは `BBS_PHOEBE` だけ）。#16 のレジストリに `BBS_ASN_NICKNAMES` を足す内容と、どちらを先に実装するか。
  - 足す内容（推奨）：スレ立て人はスレ立てのときだけ設定できる、staff はいつでも設定できる（#74「Proposed policy」）。空の値（`!SETTING:BBS_ASN_NICKNAMES=`）はスレの上書きを消す（#74「An empty value may reset the thread override」）。消せるのは staff だけ（スレ立てのときは上書きがまだ無いので意味が無い）。値の検証は `AsnNicknamePool.parse` を使い、不正なら #16 の `InvalidValue` で投稿を拒否する（コマンドで書いた人には誤りを知らせる。SETTING.TXT の誤りが投稿を止めないこととは別）。保存できるのは検証後の正規化した値（空白を除き、重複を除いたもの）。
  - 順序の選択肢：(a) #74 の段階 1 は #16 に依存せずに入れ（板の値とスレに既にある値を読む）、`BBS_SLIP`・`BBS_ASN_NICKNAMES` のコマンドは #16 の実装の PR で足す（#16 の Q15 (a) と同じ考え方）、(b) #16 を先に実装し、#74 でレジストリに足す。
  - 推奨：(a)。#16 の承認を待たずに板の設定で使える。`SlipMode` は #74 で common に置き、#16 はそれを参照する。
  - あわせて確認：#16 の Q16 で挙げた「`BBS_SLIP=` でスレの上書きを消せるか」は、`BBS_ASN_NICKNAMES` と揃えて staff だけ消せる、でよいか。
  - あわせて確認：#16 のコマンドの区切りは空白と改行。`!SETTING:BBS_ASN_NICKNAMES=赤座, 歳納` のようにカンマの後に空白を入れると、`歳納` で値が切れてコマンドの外（本文）になる。コマンドでは空白を入れずに書く（`docs/posting-identifier.md` に書く）、でよいか。
- Q9 アカウント連携の `A` と置き換え
  - 質問：#74 は `vvv` の Lv 表示を `0`〜`9`・`*`、外部アカウント（Google など）と連携したアカウントは `A` とし、AS・県をアカウント由来の値に置き換える案を「実装前に確定する」としている。今の投稿経路のアカウント情報（`AccountVia` は `web`・`token`・`cap`）には、外部連携の有無が無い。
  - 選択肢：(a) 段階 1 では `A` も置き換えも入れず Lv 表示だけにし、決まってから別に設計する（外部連携の有無を Account から投稿経路に渡す変更が要る。#75 の保存形式と関わる）、(b) `A` だけ入れ、置き換えは後にする。
  - 推奨：(a)。#74 が未確定としているものを推測で入れない。
- Q10 短縮 ID の `dddd` の分け方
  - 質問：#74 は「端末・環境とソフトウェアで 2 文字ずつ」を候補としている。3.5 の E・G 軸（未ログインでは OS と端末種別、認証済では解像度・DPR・CPU・フォント）と F・Z・X 軸（ブラウザ、UA 全体、Client Hints＋言語。認証済ではコア数・タッチ・色深度、WebGL、機種）に分ける案でよいか。
  - 推奨：この案。認証済の 5 軸は端末ハッシュを切り分けたもので「ソフトウェア」に当たる軸が少ないが、5 軸の並びを使い回せて、未ログインと同じ規則で作れる。
- Q11 連投規制の `shiki`（D6）
  - 質問：`BBS_SLIP` の板で、連投規制の `shiki` に何を使うか。
  - 選択肢：(a) 旧モードが `checked` の板では、表示はしないが旧 `checked` 書式の値を今と同じ算出で求めて照合に使う（規制は今と同じ強さ。ハッシュが 4 回増える）、(b) `BBS_SLIP` の板では `shiki` を照合しない（`ip`・`aid` だけ。#74 の「設定の変更で規制を弱めない」に反する）、(c) `vvv` の識別子（Lv を除く）を照合に使う（UA 解析表が無い間は粗く、巻き添えが増える。post-rate-limit.md の理由）。
  - 推奨：(a)。表示方式の変更で規制の強さが変わらない。
- Q12 既存スレに書き写された値
  - 質問：実装前に立ったスレには板設定が書き写されている。SETTING.TXT に `BBS_SLIP`・`BBS_ASN_NICKNAMES` が既にあった板では、その値が既存スレの上書きとして効く。`BBS_ID_SHIKIBETSU` も書き写されているが、Q2 の旧方式の判定には今と同じく板とスレを混ぜた値を使う。
  - 選択肢：(a) そのまま受け入れる（今の SETTING.TXT に 2 キーがある板は無いと見込まれる。実装前に本番の SETTING.TXT を利用者が確かめる）、(b) スレ設定の値は、#16 のコマンドで書いたものかどうかを区別できないので、実装の時点より前に立ったスレ（スレキーで判定）ではスレの値を無視する。
  - 推奨：(a)。区別のための仕組みを足さずに済む。2 キーがある板が見つかれば (b) を検討する。
- Q13 ドキュメント
  - 質問：設定と書式の説明を新しい `docs/posting-identifier.md` に書き、[auth-phoebe-rate-limit-design.md](../auth-phoebe-rate-limit-design.md) §5.4 と [現行システム仕様書.md](../現行システム仕様書.md) の設定表からはリンクだけ足す、でよいか（#104 で docs を整理中）。
  - 推奨：そのとおり。

7.4 特記事項

- 実装は本書の承認（Issue に `design-approved`）の後に行う。PR #109（#16）・PR #120（#58）も識別子に関わる。#58 のスレタイの投稿者 ID は本書の識別子とは別の値で、本書は変えない。
- 段階 1 の実装の分け方（案）：(1) common の純粋関数とテスト、(2) `Hasher.hmacSha256Hex` と `PublicIdentifierRenderer`、(3) `PostingService` への組み込み・`NotCopiedToThread`・統合テスト・ドキュメント。
- 依存の追加は無い（WebCrypto の HMAC を使う）。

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

- 2026-12-12 AI セルフレビュー（テンプレート §8 の観点）
  - 指摘：`off` で `(@ユーザーID)` を付けるかがあいまい → D5・3.4 に明記。
- 2026-12-12 AI サブエージェントレビュー
  - High：`postRateCheck` は `BBS_ID_SHIKIBETSU=checked`（既定）で名前欄の識別子を照合に使うため、`BBS_SLIP` の板では新しい表示用の文字列（ニックネームだけの新 `checked` など）が照合に入る → 1.2 の変更する処理に `postRateCheck` を足し、3.4 に規制用の値 `moderationShikibetsu` を設計。
  - High：「`BBS_SLIP` の板では `shiki` を照合しない」は #74 の「設定の変更で規制を弱めない」に反する → D6 を決定から外し、7.3 Q11 に選択肢を置いた（推奨：旧 `checked` の値で照合を続ける）。
  - Medium：既定の設定の文字列は SETTING.TXT の無い板にしか効かないので、Q2 (a) の「既定値の文字列に足す」では全板が `vvv` にならない。#74 の「default to `vvv`」を満たす案も要る → Q2 に注意と選択肢 (d)（コードの既定は `vvv`、切替は別 PR）を足し、推奨を (d) に変更。
  - Medium：既存スレには板設定が書き写されているので、「スレ設定にあるのはコマンドの値だけ」は誤り → 2.1 を訂正し、7.3 Q12 を追加。
  - Medium：#74 の「Integrate it into `PostingIdentity`」に触れていない → D9 と `PostingIdentity.identifierSubject` を追加。
  - Medium：`saltHash` を他の用途と同じ鍵で使っている → 目的別の鍵 `slipKey` を導く（2.3・D3）。`salt` を変えると識別子がすべて変わることも明記。
  - Medium：テスト観点の不足（部分一致、端末ハッシュの欠け、方式をまたいだトークンの不一致、`shiki` の回帰、認証への影響の無さ） → 7.1 に追加。
  - Low：新 `checked` は既定プールで 11 通りしか見分けられない → Q5 に注意を追加。
  - Low：CJK 統合漢字には Shift_JIS に無い字がある → Q6 に JIS X 0208 に限る選択肢を足し、推奨にした。
  - Low：AS・県の欠損時の既定値で投稿者が同じトークンになる → 5 章に追加。
  - Low：D4 の理由（Scala.js の `Long` は 64 bit を模擬する）を訂正。`pick` を拡張メソッドからメソッドに変更。
  - Low：#16 のコマンドは空白で区切るので、カンマの後の空白で値が切れる → Q8 に確認を追加。
