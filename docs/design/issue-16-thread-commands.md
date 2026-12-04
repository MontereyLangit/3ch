詳細設計書：スレッドコマンドとスレ設定の統一基盤（P0）

- 設計者：Claude（夜間タスク）
- 関連Issue：#16（本 Issue）。関係するもの：#25（workerd 統合テストの Vitest 移行）、#58・#74（投稿者 ID・識別子の方式）、#72・#14（次世代ストレージ。人手対応専用）、#75（認証・アカウントの保存形式）、#17（Web 版 UI の移行）
- 関連する機能要件・外部設計：
  - #16 本文の「Objective」「Current state」「Command model」「P0」「Architecture and security」「Acceptance criteria」と、2026-10-21 のコメント「Web側での補助もつける」
  - `docs/auth-phoebe-rate-limit-design.md` §4.4（`BBS_PHOEBE` ゲート、`!バルサン` / `!SETTING:BBS_PHOEBE:n`）、§8（連投規制と `BBS_LIVE` による適用除外）、§8.8（スレ立て時の設定の書き写し）
  - `docs/トリップ・ID廃止とスレ主表示.md` §2.3・§2.4（名前欄の `!id` / `!no`、スレ主の照合）
  - 旧 3ch wiki（https://w.atwiki.jp/3chjp/pages/15.html）。#16 は「仕様ではなく歴史的な参考」としているので、本書は wiki の文法を仕様として扱わない

# 1. 仕様・既存実装

1.1 仕様

本書の対象は #16 の **P0（統一コマンド基盤）** に限る。P1（旧機能の復元）と P2（別スコープ）は 7.3 Q1 のとおり別の設計で扱い、本書では P0 の型が P1 のコマンドを足せる形になっていることだけを確かめる。

- 機能概要
  - 本文の先頭に置いた「コマンドブロック」から、スレ設定を変えるコマンドを共通のパーサーで読み、型付きの値（ADT）にする。今の PHOEBE 専用の経路（`PhoebeCommand`・`ThreadPhoebeRequest`）はこれに置き換える。
  - スレ立て人・staff が書けるスレ設定を、許可リスト（レジストリ）で決める。キーごとに値の型・検証・権限・変更の向き（上げるだけ／下げるだけ／自由）・Web UI 用の表示情報を持つ。
  - P0 で扱うキーは `BBS_PHOEBE`・`BBS_LIVE`・`BBS_FORCE_SAGE` の 3 つ（#16 の P0 に書かれたもの）。
  - 正式な文法 `!SETTING:KEY=VALUE` と、互換の `!SETTING:KEY:VALUE`、別名 `!バルサン`（`BBS_PHOEBE` を 3 に上げる）を読む。1 つの投稿に複数のコマンドを書ける。スレ立てと返信の両方で使える。
  - スレ設定の変更とレスの追記は、Thread DO のロックの中で 1 回の `storage.put` にまとめる（今の PHOEBE と同じ）。ロックの中で、最新のスレ設定に対して変更の向きを判定し直す。
  - Web 版の書き込みフォームの「コマンド」ボタンを、レジストリから作る。ボタンは専ブラと同じ文字列を本文に入れるだけで、別の変更経路は作らない。
- 入出力
  - 入力：bbs.cgi の本文（`FormSanitizer` を通した後の文字列。改行は `<br>`）、投稿者の認証結果（アカウント・Lv・役割）、スレ主の照合値、板設定、スレ設定。
  - 出力：成功した投稿では、Thread DO に保存するスレ設定の文字列（保存形式は今のまま `KEY=VALUE<>` の列）。拒否した投稿では、新しい拒否理由 `PostingError.Command`（応答は既存のエラー画面。Monazilla では既存のエラー応答の形）。
- 業務ルール
  - コマンドブロックは本文の先頭から始まり、半角空白か改行で区切ったコマンドが続くあいだだけ続く。コマンドではない語が出たところで終わり、そこから後ろは普通の本文。引用や本文の途中にあるコマンドは読まない。
  - コマンドを使えるのはスレ立て人と staff だけ。スレ立て人はアカウントの照合値（`ThreadOwner.ownedBy`）で決め、IP・識別子・表示されたスレ主の印では決めない。ログイン中のスレ立てでは、本人をスレ立て人とする。スレ主の無い古いスレ（`owner` が無い、または `account` が空）では、スレ立て人のコマンドは使えない（staff は使える）。
  - スレ立て人でも staff でもない人のコマンドは、今と同じく無視して普通の投稿にする（7.3 Q4）。
  - スレ立て人か staff が書いたコマンドブロックに、書き方の誤り・知らないキー・不正な値・同じキーへの食い違う値が 1 つでもあれば、投稿ごと拒否し、スレ設定もレスも変えない（7.3 Q3）。
  - 変更の向きはキーと投稿者で決まる（3.5）。向きに合わない変更（例：スレ立て人が `BBS_PHOEBE` を下げる）はエラーにせず、その項目だけ何もしない。値を明示して書くので、同じ投稿を送り直しても設定は反転しない。
  - コマンドの文字列は本文から取り除かず、そのまま dat に書く（今の `!バルサン` と同じ。7.3 Q5）。
  - コマンドを書いた投稿そのものの受付（Lv・連投規制・sage の判定）は、変更前の設定で判定する。変更は次の投稿から効く（7.3 Q11）。
- 制約事項
  - 認証を有効にしていない環境では、今と同じくコマンドを読まない（スレ立て人をアカウントで決められないため）。
  - スレ設定の保存形式・Thread DO の保存キー・Monazilla の応答形式は変えない。
  - 値は検証してから保存する。保存する値はキーごとの文法（数字だけ、`checked` か空）に一致するものだけで、`<>`・`=`・改行は入らない。
  - 任意の SETTING.TXT のキーは書けない。`BBS_FR_LEVEL`・`BBS_NO_MADAKANA`・`BBS_RENTOU_PASS` など、規制・受付を緩める鍵はレジストリに入れない。
- 対象範囲
  - 対象：P0 の各項目（パーサー、ADT、レジストリ、権限、Thread DO での原子的な適用、Web 版の入力補助、`BBS_LIVE` による連投規制の免除の見直し）、単体テスト、統合テスト、利用者向けの文書。
  - 対象外：P1 の各コマンド（`!live`・`!stop`・`!random` など）、監査記録（P1）、P2（`!sub`・`!add`・`MAX_RES` など）、識別子に関わるキー（#58・#74 の決定待ち）、スレ設定の保存形式の変更（#72）。

1.2 既存実装

- 関連するクラス・モジュール・関数
  - `common/.../domain/posting/PhoebeCommand.scala`：本文先頭の `!バルサン`・`!SETTING:BBS_PHOEBE:n` を読む `PhoebeCommand` と、Thread DO で書き込む値を決める `ThreadPhoebeRequest`。
  - `common/.../domain/posting/PhoebeAdmission.scala`：Thread DO がロックの中で `BBS_PHOEBE` の Lv を判定し直す。
  - `common/.../domain/ThreadCommand.scala`：Web 版のコマンドボタンの定義。`ThreadCommand.all` は空。
  - `bbs/.../service/posting/PostingService.scala`：`phoebeCommand` がスレ立て人・staff を判定し、`ThreadPosting.phoebe` に入れる。
  - `bbs/.../domain/posting/ThreadPosting.scala`・`durable/codec/PostingCodec.scala`：`addRes` の付帯情報。RPC では `commands: {phoebe: {level, lower, board}}`。
  - `bbs/.../durable/Thread.scala` の `addRes`：ロックの中で `ThreadPhoebeRequest.next` を呼び、`ThreadSettingsCodec.updated` でスレ設定を書き換え、dat・log と同じ `put` で保存する。吸い込んだ投稿では保存しない。
  - `bbs/.../domain/posting/ThreadOwner.scala`：`ownedBy(accountHash)` でスレ立て人を照合する。
  - `bbs/.../domain/posting/moderation/PostRateSettings.scala`：`live` を板設定とスレ設定を重ねた値から読み、`BBS_LIVE` なら連投規制を判定しない。`copiedToThread` はスレ立て時に板設定をスレ設定へ書き写す（`BBS_LIVE`・`BBS_FORCE_SAGE` も写る）。
  - `common/.../domain/posting/SageRule.scala`：`BBS_FORCE_SAGE`（スレの key からの秒数）と `BBS_LIVE`（9 割を sage）を重ねた設定から読む。
  - `bbs/.../components/PostingFormComponent.scala`、`bbs-client/.../islands/PostingFormIsland.scala`：`commands` を island に渡し、スレ立てフォームでだけボタンを出す。ボタンは本文の先頭に `text + "\n"` を入れる・外す。
  - `bbs/.../handler/PostingText.scala`：`PostingError` の文言。
- 現状の実装・仕様
  - コマンドは `!バルサン` と `!SETTING:BBS_PHOEBE:n`（0〜10）の 1 つだけ読む。直後は本文の終わり・半角空白・`<br>` のどれか。全角の `！` は読まない。
  - スレ立て人（staff 以外）が求められる Lv は自分の実効 Lv まで（切り詰める）。下げてよいのは staff の `!SETTING` だけで、`!バルサン` は staff でも下げない。
  - 板やスレの `BBS_DISABLE_NUSI` があると、スレ立て人のコマンドは使えない（staff は使える）。
  - 権限の無い人のコマンドと、0〜10 以外の値は、普通の本文として投稿される。
- 再利用する処理
  - `ThreadOwner.ownedBy`、`PostingService` のスレ立て人の照合（`digest(context, user.accountKey)`）、`ThreadSettingsCodec.value` / `updated`、`Phoebe.required`、`PhoebeAdmission`、Thread DO の `locked` と 1 回の `put`、`PostingError` から応答への変換、island の `commandHelper`。
- 変更・削除する処理
  - 削除：`PhoebeCommand`・`ThreadPhoebeRequest`（新しいパーサーとレジストリに置き換える）、`PhoebeCommandSuite`（新しいテストに移す）、`ThreadPosting.phoebe`。
  - 変更：`PostingService.phoebeCommand` → `threadCommands`、`ThreadPosting`、`PostingCodec`、`Thread.addRes` のスレ設定の書き換え、`PostRateSettings.from` の `live` の読み方（7.3 Q2）、`ThreadCommand.all`、`PostingFormComponent` が渡す `commands`、`PostingError`・`PostingText`。
- 既存機能への影響
  - `!バルサン` と `!SETTING:BBS_PHOEBE:n` の振る舞いは変えない。ただし、権限のある人が範囲外の値（`!SETTING:BBS_PHOEBE:11` など）を書いたときは、今は普通の本文になるが、本書では投稿を拒否する（7.3 Q3）。
  - スレ設定の `BBS_LIVE` だけでは連投規制を免除しなくなる（7.3 Q2）。板設定の `BBS_LIVE` は今のまま免除する。
  - `addRes` の RPC 引数 `commands` の形が変わる。Worker と DO は同じスクリプトで同時にデプロイされるので、古い形の読み取りは残さない（7.2 D5）。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

- 取得
  - Thread DO の保存キー `settings`（スレ設定の文字列）・`owner`（スレ主の照合値）・`dat` を、今と同じく `addRes` のロックの中で読む。投稿処理は今と同じく `readForReply` でスレ設定とスレ主を読む（ロックの外。判断の材料で、確定はロックの中）。
  - 板設定は今と同じく投稿処理が R2 の SETTING.TXT から読む。Thread DO は板設定を読まず、投稿処理が変更ごとに「スレ設定に値が無いときの板の値」を付けて渡す（今の `ThreadPhoebeRequest.boardLevel` と同じ考え方）。
- 書き込み
  - 書き込むのは Thread DO の `settings` だけ。新しい保存キーは作らない。値は `ThreadSettingsCodec.updated` と同じく、そのキーの項目を外して末尾に置き直し、ほかの項目は書かれたまま残す。
  - 書き込む条件：レスを保存するとき（吸い込み・拒否では書かない）、かつ、変更の向きの判定で値が変わるとき。
- データ間の関連
  - スレ設定は板設定に重なる（`BbsSettings.merged`）。スレ設定にキーがあればその値、無ければ板の値が効く。スレ立て時に書き写したキーは、スレ設定の値として扱う（7.3 Q8）。

2.2 データ型

既存：`ThreadOwner`（`bbs/.../domain/posting/ThreadOwner.scala`）、`BbsSettings`（`common/.../domain/BbsSettings.scala`）、`PhoebeAdmission`。新しい型は 3.2 に書く（保存形式は変えないので、保存専用の型は作らない）。

2.3 インターフェース

`ThreadSettingsCodec` はそのまま使う。新しい関数は足さない。

```scala
/** 項目の値を返す。同じキーが複数あれば、後のほうの値を返す */
def value(settings: String, name: String): Option[String]

/** 項目を末尾に置き直す。ほかの項目は書かれたまま残す */
def updated(settings: String, name: String, value: String): String
```

`PostingCodec`（RPC 引数の変換）の `commands` を次の形にする。

```scala
/**
  * 投稿の付帯情報を RPC 引数にする。
  * commands は {settings: [{key, value, rule, board}]}。board はスレ設定に値が無いときの板の値で、無ければ undefined
  */
def encode(posting: ThreadPosting): js.Dynamic

/**
  * commands.settings の各項目を ThreadSettingChange に読む。
  * key がレジストリに無い、value がそのキーの文法に合わない、rule が知らない値のどれかなら Left を返す（1 項目でも不正なら全体を不正とする）
  */
private def decodeSettings(value: js.Dynamic): Either[String, List[ThreadSettingChange]]
```

`PostingCodec.decode` は `Option[ThreadPosting]` を返す今の形のまま、`commands` が不正なら例外にする（Thread DO 内の失敗になり、投稿処理では `PostingStage.ThreadWrite` の内部エラーになる。7.2 D5）。

2.4 データ整合性

- トランザクション境界：スレ設定の変更、dat・log・`modifiedAt`・`recentPosts` の保存は、今と同じく `addRes` の中の 1 回の `state.storage.put(update)` にまとめる。Board DO の更新（スレ一覧・連投規制の確定）は今と同じく別の DO で、DO をまたいだ原子性は前提にしない。
- 排他制御：`DurableLock.serialized` の中で、最新の `settings` を読んでから変更の向きを判定する。同じスレへの同時のコマンドは直列になり、後から来たほうが先のほうの結果を見て判定する。
- 不変条件
  - 保存するスレ設定の値は、レジストリのキーの文法に合う（`<>`・`=`・改行を含まない）。
  - スレ立て人の変更で `BBS_PHOEBE` が下がることはない。スレ立て人の変更で `BBS_FORCE_SAGE` が延びる（sage になるまでの秒数が増える）ことはない。
  - 拒否した投稿・吸い込んだ投稿では、スレ設定は変わらない。
- 冪等性：変更は「値を指定する」形で、向きに合わなければ何もしないので、同じ投稿を送り直しても結果は同じ（レスは 2 件になるが、これは今の投稿と同じ）。
- キャッシュとの整合性：スレ設定のキャッシュは無い。読み出し側（`readForReply`・`getSettings`）は保存後の値を読む。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | レイヤー | 依存先 |
| --- | --- | --- | --- |
| `common/.../domain/posting/command/CommandBlock` | 本文の先頭からコマンドの語を切り出し、`CommandDirective` の列にする。純粋 | common（共有ドメイン） | なし |
| `common/.../domain/posting/command/ThreadSettingKey` ほか 3.2 の型 | コマンド・設定値・変更・拒否理由の ADT | common | `Phoebe` |
| `common/.../domain/posting/command/ThreadSettingRegistry` | 許可するキー、値の検証、権限、変更の向き、Web UI の表示情報 | common | 上の型 |
| `common/.../domain/posting/command/ThreadCommandPolicy` | 投稿者（スレ立て人・staff・Lv）とコマンドの列から、変更の列か拒否か「普通の本文として扱う」かを決める | common | レジストリ |
| `common/.../domain/posting/command/ThreadSettingChange` | ロックの中で、最新のスレ設定に対して書く値を決める | common | レジストリ |
| `common/.../domain/ThreadCommand` | Web 版のボタンの定義。`all` をレジストリの表示情報から作る | common | レジストリ |
| `bbs/.../service/posting/PostingService` | `threadCommands` の段：スレ立て人の照合（ハッシュ）と、上の純粋関数の呼び出し、拒否の変換 | service | common の上記、`PostingPorts.hasher` |
| `bbs/.../durable/codec/PostingCodec` | `ThreadSettingChange` の RPC 変換 | durable（infrastructure） | レジストリ（検証） |
| `bbs/.../durable/Thread` | ロックの中で `ThreadSettingChange.next` を順に当て、保存する | durable | 上記 |
| `bbs/.../domain/posting/moderation/PostRateSettings` | `live` を板設定だけから読む（7.3 Q2） | domain | なし |
| `bbs/.../handler/PostingText` | `PostingError.Command` の文言 | handler | なし |
| `bbs/.../components/PostingFormComponent` | 認証を有効にした環境でだけ `ThreadCommand.all` を渡す | components | なし |

3.2 データ型

```scala
package io._3ch.common.domain.posting.command

/** 本文の先頭で読んだコマンドの 1 語。syntax は書かれた形で、文言と互換の確認に使う */
enum CommandDirective {

  /** !SETTING:KEY=VALUE（Canonical）または !SETTING:KEY:VALUE（Legacy）。key と value は書かれたままで、まだ検証していない */
  case Setting(key: String, value: String, syntax: SettingSyntax)

  /** !SETTING: で始まるが KEY と区切りが読めない語。raw は語そのもの */
  case Malformed(raw: String)

  /** 別名。今は !バルサン だけ */
  case Alias(alias: CommandAlias)
}

enum SettingSyntax {
  case Canonical, Legacy
}

/** 設定の別名。展開先の設定と、変更の向きを固定するか */
enum CommandAlias(val text: String) {

  /** BBS_PHOEBE を 3 に上げる。staff でも下げない */
  case Balsan extends CommandAlias("!バルサン")
}

/** レジストリに載せるスレ設定のキー */
enum ThreadSettingKey(val name: String) {
  case Phoebe extends ThreadSettingKey("BBS_PHOEBE")
  case Live extends ThreadSettingKey("BBS_LIVE")
  case ForceSage extends ThreadSettingKey("BBS_FORCE_SAGE")
}

/** 検証済みの値。保存する文字列は encoded */
enum ThreadSettingValue {

  /** 必要 Lv（0〜Phoebe.MaxLevel） */
  case Level(value: Int)

  /** checked か空 */
  case Flag(on: Boolean)

  /** スレの key からの秒数（0〜9999999999） */
  case Seconds(value: Long)

  def encoded: String = this match {
    case Level(n)   => n.toString
    case Flag(on)   => if (on) "checked" else ""
    case Seconds(n) => n.toString
  }
}

/** 変更の向き。Assign は常に書き、Raise と Lower は向きに合わなければ何もしない */
enum ChangeRule(val code: String) {
  case Assign extends ChangeRule("assign")
  case Raise extends ChangeRule("raise")
  case Lower extends ChangeRule("lower")
}

/** 投稿者の立場。owner はスレ立て人（ログイン中のスレ立てを含む） */
final case class CommandActor(owner: Boolean, staff: Boolean, lv: Int)

/** 1 つのキーへの変更。board はスレ設定に値が無いときの板の値（板にも無ければ None） */
final case class ThreadSettingChange(key: ThreadSettingKey, value: ThreadSettingValue, rule: ChangeRule, board: Option[String])

/** コマンドブロックを読んだ結果 */
enum CommandOutcome {

  /** コマンドが無い、または投稿者に権限が無いので、普通の本文として扱う */
  case Ignored

  /** 保存するときに当てる変更。キーごとに 1 つで、順序は書かれた順 */
  case Changes(changes: List[ThreadSettingChange])

  /** 投稿ごと拒否する */
  case Rejected(rejection: CommandRejection)
}

/** コマンドを書いた投稿を拒否する理由。code は PostingError の識別子に使う */
enum CommandRejection(val code: String) {
  case Malformed(raw: String) extends CommandRejection("command:malformed")
  case UnknownSetting(key: String) extends CommandRejection("command:unknown-setting")
  case InvalidValue(key: ThreadSettingKey, value: String) extends CommandRejection("command:invalid-value")
  case Conflict(key: ThreadSettingKey) extends CommandRejection("command:conflict")
}
```

`bbs` 側の型の変更：

```scala
/** ThreadPosting：phoebe を外し、settingChanges を足す（ほかの項目は今のまま） */
final case class ThreadPosting(
    // ...今の項目（phoebe を除く）
    settingChanges: List[ThreadSettingChange] = Nil,
    admission: Option[PhoebeAdmission] = None
)

/** PostingError に足す */
case Command(rejection: CommandRejection)
```

3.3 インターフェース

```scala
object CommandBlock {

  /**
    * 本文の先頭からコマンドの語を読む。語の区切りは半角空白か <br> の 1 つ以上で、先頭に空白は置けない。
    * コマンドではない語（!SETTING: で始まらず、別名でもない語。!live など P0 で扱わない語を含む）が出たら、そこで読むのをやめる。
    * 読む語の数は MaxDirectives まで。それを超えた語は本文として扱う
    */
  def parse(message: String): List[CommandDirective]

  /** 1 つの投稿で読むコマンドの数の上限 */
  val MaxDirectives: Int = 10
}

object ThreadSettingRegistry {

  /** 定義 */
  final case class Definition(
      key: ThreadSettingKey,
      /** スレ立て人の変更の向き */
      ownerRule: ChangeRule,
      /** staff の変更の向き */
      staffRule: ChangeRule,
      /** Web 版のボタン。無ければボタンを出さない */
      helper: Option[ThreadCommand]
  )

  val definitions: List[Definition]

  /** 名前からキーを引く。大文字小文字は区別する */
  def key(name: String): Option[ThreadSettingKey]

  /** 書かれた値を検証する。前後の空白は認めない */
  def parseValue(key: ThreadSettingKey, raw: String): Option[ThreadSettingValue]

  /** 保存された値（スレ設定か板設定）を比較用に読む。無い・不正なときの扱いは 3.5 */
  def current(key: ThreadSettingKey, stored: Option[String]): ThreadSettingValue
}

object ThreadCommandPolicy {

  /**
    * コマンドの列と投稿者から、当てる変更を決める。純粋関数で、時刻と乱数を使わない。
    * - 列が空、または actor が owner でも staff でもなければ Ignored
    * - それ以外は、列のすべての語を検証し、1 つでも不正なら最初の不正を Rejected で返す（順序は 3.5）
    * - board は板設定（スレ設定を重ねる前）
    */
  def decide(directives: List[CommandDirective], actor: CommandActor, board: BbsSettings): CommandOutcome
}

extension (change: ThreadSettingChange) {

  /**
    * ロックの中で、保存されたスレ設定の値（無ければ change.board）と比べて、書く値を決める。
    * Assign なら常に Some、Raise は大きくなるときだけ、Lower は小さくなるときだけ Some を返す
    */
  def next(threadValue: Option[String]): Option[ThreadSettingValue]
}

object ThreadSettingChange {

  /** スレ設定の文字列に変更を順に当てる。値が変わらない変更は飛ばし、何も変わらなければ None を返す */
  def applyAll(settings: String, changes: List[ThreadSettingChange]): Option[String]
}
```

`PostingService`：

```scala
/**
  * 本文のコマンドブロックを読み、Thread DO に渡す変更を返す。認証を有効にしていない環境では読まない。
  * 権限が無ければ Nil、不正なコマンドなら PostingError.Command で拒否する
  */
private def threadCommands(
    context: PostingContext,
    account: PostingAccount,
    boardSettings: BbsSettings
): Future[List[ThreadSettingChange]]
```

`ThreadCommand`（既存の型はそのまま。`all` だけ変える）：

```scala
object ThreadCommand {

  /** レジストリのボタン。正式な文法の文字列を本文に入れる */
  val all: Seq[ThreadCommand] = ThreadSettingRegistry.definitions.flatMap(_.helper)
}
```

3.4 関数の組み合わせ

投稿処理（`PostingService.post`。`phoebeCommand` の位置を置き換える）：

```scala
for {
  // ...今の段（認証、admit、moderate、サイズ、スレ立て規制、識別子、スレ主、sage、連投規制）
  changes <- threadCommands(decided, account, board.settings)
  (written, swallowed) <- updateThread(decided, board, creationLimit, owner, rateLimit, changes, admission, account, userInfo)
  // ...今の段
} yield outcome

private def threadCommands(context: PostingContext, account: PostingAccount, boardSettings: BbsSettings)
    : Future[List[ThreadSettingChange]] = {
  val directives = if (authEnabled) CommandBlock.parse(context.form.message) else Nil
  if (directives.isEmpty) Future.successful(Nil)
  else isOwner(context, account, boardSettings).map { owner =>
    ThreadCommandPolicy.decide(directives, CommandActor(owner, account.staff, account.lv), boardSettings) match {
      case CommandOutcome.Ignored             => Nil
      case CommandOutcome.Changes(changes)    => changes
      case CommandOutcome.Rejected(rejection) => reject(PostingError.Command(rejection), context)
    }
  }
}

/** 今の phoebeCommand の照合をそのまま切り出す。BBS_DISABLE_NUSI ならスレ立て人として扱わない */
private def isOwner(context: PostingContext, account: PostingAccount, boardSettings: BbsSettings): Future[Boolean]
```

Thread DO（`addRes` のロックの中。今の PHOEBE の書き換えを置き換える）：

```scala
base = if p.create then p.initialSettings.getOrElse("") else settings
_ = if kind != ThreadWriteKind.Raw then
  ThreadSettingChange.applyAll(base, p.settingChanges).foreach(next => update("settings") = next)
```

`PhoebeAdmission` による Lv の判定し直しは今のまま、変更を当てる前の保存済みの設定で行う（その投稿は変更前の設定で受け付ける）。

3.5 業務ロジック

- コマンドブロックの文法（`CommandBlock.parse`）
  - 語の区切り：半角空白（` `）か `<br>` が 1 つ以上。全角空白とタブは区切りにしない（タブは `FormSanitizer` で空白になる）。
  - `!SETTING:` で始まる語：続く `KEY` は `[A-Z0-9_]+`、その直後が `=` なら Canonical、`:` なら Legacy、`VALUE` は区切りまでの残り（空でもよい）。`KEY` が空、または `=`・`:` が無いときは `Malformed`。
  - `!バルサン` だけの語は `Alias(Balsan)`。`!バルサンです` のように続きがあればコマンドではない。
  - それ以外の語（`!live`、`!id`、全角の `！SETTING:` など）でブロックは終わる。
  - 例：`!SETTING:BBS_PHOEBE=3<br>!SETTING:BBS_LIVE=checked<br><br>スレの説明…` は 2 語。`!バルサン よろしく` は 1 語（今の振る舞いと同じ）。`こんにちは !バルサン` は 0 語。
- 判定の順序（`ThreadCommandPolicy.decide`）
  1. 語が無ければ `Ignored`。
  2. actor が owner でも staff でもなければ `Ignored`（不正な語があっても拒否しない）。
  3. 語を書かれた順に見て、最初に当たった次の理由で `Rejected`：`Malformed` → キーがレジストリに無い（`UnknownSetting`）→ 値が不正（`InvalidValue`）。P0 の 3 キーはスレ立て人と staff の両方が使えるので、「権限の無いキー」という拒否は作らない（使える人を限るキーは P1 で足すときに足す）。
  4. 同じキーに別の値が 2 回以上あれば `Conflict`（同じ値の繰り返しは 1 つにまとめる）。別名 `!バルサン` と `!SETTING:BBS_PHOEBE=n` が両方あるときも同じキーとして扱う。
  5. それ以外は `Changes`。
- キーごとの規則（`ThreadSettingRegistry`）

| キー | 値の文法 | 比較用の現在値（無い・不正） | スレ立て人 | staff | Web 版のボタン |
| --- | --- | --- | --- | --- | --- |
| `BBS_PHOEBE` | `[0-9]{1,2}` で 0〜10 | `Phoebe.required` と同じ（不正は 0） | `Raise`。値は自分の実効 Lv に切り詰める | `Assign` | 「Lv3以上限定」：`!SETTING:BBS_PHOEBE=3` |
| `BBS_LIVE` | `checked` か空 | `checked` のときだけ真 | `Assign` | `Assign` | 「実況」：`!SETTING:BBS_LIVE=checked` |
| `BBS_FORCE_SAGE` | `[0-9]{1,10}` | `SageRule` と同じく空は 9999999999、数でなければ 9999999999 | `Lower`（7.3 Q7） | `Assign` | なし（秒数の入力が要るため） |

  - `!バルサン` は `BBS_PHOEBE = Level(3)`・`Raise` に展開する。staff でも `Raise`（今と同じ）。スレ立て人の Lv が 3 未満なら自分の Lv に切り詰める（今と同じ）。
  - `ChangeRule.Raise` / `Lower` の比較は、`ThreadSettingRegistry.current(key, threadValue.orElse(change.board))` と新しい値の大小で行う。`Flag` に `Raise` / `Lower` は使わない。
- 投稿者の判定（`isOwner`）
  - 今の `phoebeCommand` と同じ：未ログインなら偽。板かスレの `BBS_DISABLE_NUSI` なら偽。スレ立てならログイン中の本人を真。返信なら `context.threadOwner().exists(_.ownedBy(digest(accountKey)))`。
  - staff は `PostingAccount.staff`（役割 admin・delete・regulate）。旧キャップ（`legacyCap`）は owner でも staff でもない（今と同じ）。
- `BBS_LIVE` と連投規制（7.3 Q2）
  - `PostRateSettings.from` の `live` を、重ねた設定ではなく板設定だけから読む（`checked` か `1`）。スレ設定の `BBS_LIVE`（スレ立て人が書いた値・スレ立て時に写った値）は sage の判定（`SageRule`）にだけ効く。
- 拒否の扱い
  - `PostingError.Command(rejection)` の `code` は `rejection.code`。文言（`PostingText`）は次のとおり。`KEY` と値は `FormSanitizer` を通った文字列なので、そのまま出してよい。
    - `Malformed`：「コマンドの書き方が正しくありません。（!SETTING:キー=値）」
    - `UnknownSetting`：「このコマンドでは変更できない設定です。（KEY）」
    - `InvalidValue`：「設定の値が正しくありません。（KEY=値）」
    - `Conflict`：「同じ設定に異なる値が指定されています。（KEY）」
  - Monazilla クライアントには、既存の拒否と同じエラー応答（`<!-- 2ch_X:error -->`）で返す。

# 4. UI・画面項目

4.1 UI

- 対象は既存の書き込みフォーム（`PostingFormIsland`）の「コマンド」行だけ。新しい画面・部品は作らない。
- 「コマンド」行はスレ立てフォームでだけ出す（今と同じ）。認証を有効にしていない環境ではサーバーが `commands` を空で渡すので、行は出ない。
- レイアウト・見た目は今の `commandHelper` のまま（四角いボタン、押した状態は `aria-pressed`）。

4.2 画面項目

［コマンドボタン「Lv3以上限定」］

- 表示・入力形式：トグルボタン
- データ型：`ThreadCommand(text = "!SETTING:BBS_PHOEBE=3", label = "Lv3以上限定", field = "MESSAGE", description = "このスレに書き込めるのをLv3以上に限ります（スレ立て人のLvまで）")`
- データ取得元・設定先：`ThreadSettingRegistry` → `ThreadCommand.all` → island の props → 本文欄
- 表示・入力条件：スレ立てフォーム、かつ認証を有効にした環境
- 初期値：押していない
- 入力制約：なし（本文に文字列を入れるだけ）

［コマンドボタン「実況」］

- 表示・入力形式：トグルボタン
- データ型：`ThreadCommand(text = "!SETTING:BBS_LIVE=checked", label = "実況", field = "MESSAGE", description = "実況スレにします（多くの書き込みがsageになります）")`
- それ以外は「Lv3以上限定」と同じ。

4.3 イベント・操作

［ボタンを押す］

- 発生条件：コマンドボタンのクリック
- 呼び出す関数・API：今の `toggleCommand`（本文の先頭に `text + "\n"` を入れる。もう入っていれば外す）
- 画面への反映：本文欄の更新と `aria-pressed`
- 画面遷移：なし。送信は通常の書き込みと同じ bbs.cgi への POST

4.4 画面状態

- 初期表示・正常表示・入力中：今のまま。
- データ取得中・データなし：該当なし（ボタンの定義は SSR の props で渡り、取得処理が無い）。
- エラー時：コマンドが不正なら、既存の投稿エラーの表示に 3.5 の文言が出る。

# 5. 異常系

［権限のある人の不正なコマンド］

- 発生箇所：`ThreadCommandPolicy.decide`
- 発生条件：3.5 の判定順の 3・4
- エラー型・例外：`CommandOutcome.Rejected` → `PostingError.Command`
- 処理継続・中断：投稿を中断する（Thread DO を呼ばない）
- 利用者への通知：3.5 の文言
- データ・システム状態への影響：なし（レスもスレ設定も変えない。連投規制・スレ立て規制の予約もしない）
- 復旧方法：コマンドを直して送り直す

［権限の無い人のコマンド］

- 発生箇所：`ThreadCommandPolicy.decide`
- 発生条件：owner でも staff でもない
- エラー型・例外：なし（`Ignored`）
- 処理継続・中断：普通の投稿として続ける
- 利用者への通知：なし（今と同じ）
- データ・システム状態への影響：コマンドの文字列が本文として保存される
- 復旧方法：不要

［ロックの中で向きに合わない変更］

- 発生箇所：`ThreadSettingChange.next`
- 発生条件：判定の後に別の投稿・staff が値を変えた、またはスレ立て人が下げようとした
- エラー型・例外：なし（その変更を飛ばす）
- 処理継続・中断：レスは保存し、その項目だけ変えない
- 利用者への通知：なし
- データ・システム状態への影響：その項目は変わらない
- 復旧方法：不要

［RPC の `commands` が不正］

- 発生箇所：`PostingCodec.decode`（Thread DO）
- 発生条件：投稿処理と DO の版の食い違い、またはバグ
- エラー型・例外：例外（`js.Error`）
- 処理継続・中断：`addRes` が失敗し、投稿処理は `PostingStage.ThreadWrite` の内部エラーにする
- 利用者への通知：既存の内部エラーの文言
- データ・システム状態への影響：何も保存しない（`put` の前に失敗する）
- 復旧方法：再送。続くならデプロイの確認

［レスの保存が失敗・拒否・吸い込み］

- 発生箇所：`Thread.addRes`
- 発生条件：停止・1000 件・Lv 不足・連投規制・スレ立て規制・ストレージの失敗、または連投規制の吸い込み
- エラー型・例外：既存のまま
- 処理継続・中断：既存のまま
- 利用者への通知：既存のまま
- データ・システム状態への影響：スレ設定も変わらない（同じ `put` に入っているため）
- 復旧方法：既存のまま

# 6. 非機能要件

性能・スケーラビリティ

- パーサーは本文の先頭だけを見て、語の数を `MaxDirectives`（10）で止める。投稿 1 件あたりの追加は、スレ立て人の照合のハッシュ（今の PHOEBE と同じ 1 回）だけ。Thread DO の保存回数は増えない。

可用性・信頼性

- 変更はレスと同じ `put` で保存するので、片方だけ残ることはない。DO をまたぐ処理は増えない。

セキュリティ

- スレ立て人はアカウントの照合値だけで決める（IP・識別子は使わない）。未ログインのスレ・スレ主の無いスレでは、スレ立て人のコマンドは使えない。
- 書けるキーは許可リストだけ。規制を緩める鍵（`BBS_FR_LEVEL` など）は入れない。スレ立て人は `BBS_PHOEBE` を上げるだけ、`BBS_FORCE_SAGE` を短くするだけ。
- 連投規制の免除はスレ設定では効かない（7.3 Q2）。スレ立て人が実況スレにしても、連投規制は外れない。
- 値は文法で検証してから保存し、保存形式の区切り（`<>`・`=`・改行）を入れさせない。RPC で受けた値も DO 側で検証し直す。
- 拒否の文言には利用者が書いたキーと値だけを出し、スレ主の照合値・Lv の内部値は出さない。

保守性・拡張性

- P1 のコマンドは、`CommandDirective`・`ThreadSettingKey`（設定）、または新しい ADT の場合（操作・投稿ごとのコマンド）を足して扱う。パーサー・判定・適用の流れは変えない。
- キーの規則（文法・向き・権限・ボタン）はレジストリの 1 か所にまとめる。

互換性

- Monazilla：投稿・応答・dat の形式は変えない。コマンドの文字列は今と同じく本文に残る。
- `!バルサン`・`!SETTING:BBS_PHOEBE:n` は今と同じく動く。範囲外の値だけ、権限のある人には拒否になる（7.3 Q3）。
- スレ設定の保存形式は変えない。既存スレのスレ設定（書き写した値を含む）はそのまま読む。
- スレ設定の `BBS_LIVE` による連投規制の免除はやめる（7.3 Q2。`docs/auth-phoebe-rate-limit-design.md` §8 の「板・スレ」を「板」に直す）。

アクセシビリティ

- ボタンは今の `<button type="button">` と `aria-pressed`、`title` の説明を使う。

運用・監視

- 新しいログは足さない。監査記録は P1（7.3 Q1）。

リソース・コスト

- 保存量の増加は、スレ設定の 1 項目あたり数十バイト。

# 7. その他

7.1 テスト観点

- 単体テスト（`common`。munit）
  - `CommandBlockSuite`：Canonical・Legacy・別名、複数の語、区切り（空白・`<br>`・連続）、先頭の空白、語の後ろの本文、`!バルサンです`、全角の `！`、`!live` でブロックが終わる、`Malformed`（`!SETTING:`・`!SETTING:=3`・`!SETTING:bbs_phoebe=3`）、空の値、上限 10 語と 11 語目。
  - `ThreadSettingRegistrySuite`：各キーの値の境界（`BBS_PHOEBE` の -1・0・10・11・`03`・空、`BBS_LIVE` の `checked`・空・`1`・`on`、`BBS_FORCE_SAGE` の 0・9999999999・11 桁・空）、比較用の現在値。
  - `ThreadCommandPolicySuite`：権限の無い人は不正な語があっても `Ignored`、owner と staff の向き、owner の Lv の切り詰め、判定順（Malformed → UnknownSetting → InvalidValue → Conflict）、同じ値の重複、`!バルサン` と `BBS_PHOEBE=n` の衝突、staff の `!バルサン` が `Raise`。
  - `ThreadSettingChangeSuite`：`Raise` / `Lower` / `Assign` の境界（同じ値は変更なし）、スレ設定に値が無いときの板の値、`applyAll` がほかの項目を保つこと、何も変わらなければ `None`。
  - 今の `PhoebeCommandSuite` の各ケースを上の Suite に移し、結果が変わらないことを確かめる。
- 単体テスト（`bbs`）
  - `PostingServiceSuite`：認証無効では読まない、スレ立てと返信、`BBS_DISABLE_NUSI`、スレ主の無いスレ、拒否で `addRes` を呼ばない、拒否の code。
  - `PostingCodecSuite`：`settingChanges` の往復、不正な項目で失敗。
  - `ThreadSuite`（`DurableTestKit`）：変更とレスが同じ `put` で保存される、吸い込みと拒否で変わらない、ロックの中の判定し直し（先に staff が上げた後のスレ立て人の変更）、スレ立て時に初期設定の上に当てる。
  - `PostRateSettingsSuite`：スレ設定だけの `BBS_LIVE` では免除しない、板の `BBS_LIVE` では免除する。
  - `PostingTextSuite`：4 つの文言。
- 統合テスト（workerd）
  - UTF-8（Web）と Shift_JIS（Monazilla）でのスレ立て・返信、保存されたスレ設定、同じスレへの同時のコマンドと投稿、失敗した書き込み、拒否の応答（Monazilla の `2ch_X:error` を含む）。7.3 Q10 のとおり、今の統合テストの仕組みで書く。
- SSR・hydration
  - `board-islands.test.js`：認証有効のスレ立てフォームにボタンが 2 つ出る、認証無効では出ない、返信フォームでは出ない。
- 既存機能への影響
  - 既存の投稿スナップショット・golden・PHOEBE の各テストが通ること。

7.2 設計上の判断

- D1 コマンドブロックの終わり方
  - 検討：(a) 先頭の連続した「コマンドだけの行」、(b) 先頭から空白・改行区切りの語が続くあいだ。
  - 採用：(b)。
  - 理由：今の `!バルサン よろしく`（1 行に本文が続く）を壊さない。(a) では今の投稿の一部がコマンドでなくなる。
- D2 権限の無い人のコマンド
  - 採用：今と同じく普通の本文にする（7.3 Q4）。
  - 代替：拒否する。`!SETTING:` で始まる文を書いただけの人の投稿が通らなくなるので採らない。
- D3 権限のある人の不正なコマンド
  - 採用：投稿ごと拒否する（7.3 Q3）。
  - 代替：無視して普通の本文にする（今の範囲外の値）。#16 の「不正・矛盾した指定は部分的な効果なしに拒否する」と、書いた人が失敗に気づけることから拒否を選ぶ。
- D4 向きに合わない変更
  - 採用：エラーにせず飛ばす。
  - 理由：今の `ThreadPhoebeRequest.next` と同じで、ロックの中で後から来た変更とも同じ扱いにできる。送り直しても結果が変わらない。
- D5 RPC の `commands` の形
  - 採用：`{settings: [...]}` に置き換え、古い `{phoebe}` は読まない。
  - 理由：Worker と DO は同じスクリプトなので、読み取りの互換は要らない。DO 側では値を検証し直す。
- D6 パーサーの置き場所
  - 採用：`common/domain/posting/command`（#16 の Architecture の指定）。
  - 理由：Web 版のボタンも同じ定義から作るため。
- D7 `BBS_LIVE` の連投規制の免除
  - 採用：板設定だけで判定する（7.3 Q2）。
  - 代替：スレ立て人に `BBS_LIVE` を開放しない。#16 は P0 で `BBS_LIVE` を扱い、開放の前に免除の見直しを求めているので、免除のほうを板に限る。
- D8 1 投稿で読むコマンドの数
  - 採用：10 語まで（`MaxDirectives`）。超えた語は本文として扱う。
  - 理由：P0 のキーは 3 つで、別名を足しても 10 語で足りる。本文の長さの上限とは別に、判定の手間を一定に抑える。

7.3 未決事項・確認事項

- Q1 本書の範囲
  - 質問：本書を P0 に限り、P1（`!live`・`!stop`・`!random` などと監査記録）と P2 は別の設計（本 Issue の後続の設計、または分けた Issue）にしてよいか。
  - 選択肢：(a) P0 だけ、(b) P0 と P1 をまとめて設計。
  - 推奨：(a)。P1 は #74（識別子）や監査記録の保存先（#72・#75）の決定に関わり、P0 の承認を待たせることになるため。
- Q2 `BBS_LIVE` による連投規制の免除
  - 質問：免除を板設定の `BBS_LIVE` だけにしてよいか。`docs/auth-phoebe-rate-limit-design.md` §8 は「板・スレ」としているので、承認済みの設計の変更になる。
  - 選択肢：(a) 板だけ、(b) 今のまま（スレ設定でも免除）で、スレ立て人には `BBS_LIVE` を開放しない、(c) 今のまま開放する。
  - 推奨：(a)。(c) はスレ立て人が連投規制を外せる。スレ立て時に写った `BBS_LIVE` は板の値なので、板の値が変わっていなければ、既存スレの振る舞いは変わらない。
- Q3 権限のある人の不正なコマンド
  - 質問：投稿ごと拒否してよいか（今は範囲外の `!SETTING:BBS_PHOEBE:11` を普通の本文にする）。
  - 推奨：拒否する（D3）。
- Q4 権限の無い人のコマンド
  - 質問：今と同じく普通の本文にしてよいか。
  - 推奨：はい（D2）。
- Q5 コマンドの文字列を本文に残すか
  - 質問：今と同じく dat に残してよいか。
  - 選択肢：(a) 残す、(b) 取り除く（コマンドだけの投稿は本文が空になる）。
  - 推奨：(a)。2ch 互換で、ほかの人が設定の変更に気づける。
- Q6 板ごとにスレ立て人のコマンドを止める設定
  - 質問：#16 の「板のポリシーの範囲で」をどう実現するか。
  - 選択肢：(a) 新しい設定は足さず、キーごとの向き（3.5）と、連投規制の免除を板に限ること（Q2）で実現する。止めたい板は既存の `BBS_DISABLE_NUSI` を使う、(b) 既定値にある `BBS_THREAD_SETTINGS` を板の切り替えに使う、(c) 新しいキーを足す。
  - 推奨：(a)。(b) は旧 3ch での意味を確かめられていない。(c) は #16 に無い仕様の追加になる。
- Q7 スレ立て人の `BBS_FORCE_SAGE`
  - 質問：スレ立て人は「短くするだけ」（板・スレの今の値以下）でよいか。値の範囲は 0〜9999999999（`SageRule` の既定値まで）でよいか。
  - 推奨：はい。延ばせると板の強制 sage を外せるため。
- Q8 スレ立て時の書き写しとの関係
  - 質問：`BBS_LIVE`・`BBS_FORCE_SAGE` は今と同じくスレ立て時にスレ設定へ写るので、「写った値」と「スレ立て人が書いた値」を区別できない。本書では区別せず、写った値もスレ設定の値として扱う（板の値を後から変えても、既存スレのこの 2 キーは変わらない。今と同じ）。これでよいか。
  - 選択肢：(a) 今のまま、(b) この 2 キーの書き写しをやめる（板の変更が既存スレに効くようになるが、既存の振る舞いの変更）。
  - 推奨：(a)。書き写しの見直しは保存形式の再設計（#72）で扱う。設定を板の値に戻す `!reset` も P1 で扱う。
- Q9 Web 版のボタン
  - 質問：ボタンは「Lv3以上限定」と「実況」の 2 つ、スレ立てフォームだけ、認証を有効にした環境だけでよいか。返信フォームに出すか。
  - 推奨：はい、返信フォームには出さない。island はスレ立て人かどうかを知らず、出すと使えない人にもボタンが見えるため。
- Q10 統合テストの基盤
  - 質問：#16 の完了条件は「workerd + Vitest」だが、#25 はまだ設計段階。
  - 選択肢：(a) 今の `node:test` + `unstable_dev()` で書き、#25 の移行に含める、(b) #25 の実装を待つ。
  - 推奨：(a)。#25 はアサーションを書き換えずに移す方針なので、後から移せる。
- Q11 コマンドを書いた投稿そのものの判定
  - 質問：その投稿の受付・連投規制・sage は変更前の設定で判定してよいか。
  - 推奨：はい。今の PHOEBE と同じで、変更と受付の順序がロックの中で一定になる。
- Q12 認証を有効にしていない環境
  - 質問：今と同じくコマンドを読まなくてよいか。
  - 推奨：はい。スレ立て人をアカウントで決められないため。

7.4 特記事項

- 実装の順序（承認後）
  1. `common` の ADT・パーサー・レジストリ・判定・変更の適用と単体テスト。`PhoebeCommand` の各テストを移す。
  2. `PostingService`・`ThreadPosting`・`PostingCodec`・`Thread.addRes`・`PostingError`・`PostingText` の置き換えと、`PhoebeCommand`・`ThreadPhoebeRequest` の削除。
  3. `PostRateSettings` の `live`（Q2 の結論による）。
  4. `ThreadCommand.all` と `PostingFormComponent`、SSR のテスト。
  5. 統合テスト。
  6. 利用者向けの文書 `docs/thread-commands.md`（正式な文法、別名、権限、扱わない旧コマンド）を作り、`docs/auth-phoebe-rate-limit-design.md` §4.4・§8 を直す。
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
