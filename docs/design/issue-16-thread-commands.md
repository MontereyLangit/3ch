詳細設計書：スレッドコマンドとスレ設定の統一基盤（P0）

- 設計者：Claude（夜間タスク）
- 関連Issue：#16（本 Issue）。関係するもの：#25（workerd 統合テストの Vitest 移行）、#74（識別子の表示方式 `BBS_SLIP`）、#58（投稿者 ID）、#72・#14（次世代ストレージ。人手対応専用）、#75（認証・アカウントの保存形式）、#17（Web 版 UI の移行）
- 関連する機能要件・外部設計：
  - #16 本文の「Objective」「Current state」「Command model」「P0」「Architecture and security」「Acceptance criteria」と、2026-10-21 のコメント「Web側での補助もつける」
  - PR #109 での利用者の指示（2026-12-07）：「!バルサンは削除（SETTINGに統一）」「BBS_SLIPも設定できるように」
  - PR #109 での利用者の暫定方針（2026-12-16。Q1〜Q17 の答え）。7.3 の各 Q に「暫定方針」として書き、本文に反映した。`design-approved` はまだ付いていない
  - PR #109 の詳細設計レビュー（保留。2026-12-19、対象 `3791cd18`）：板が求める識別子をスレ立て人が弱められないこと、staff の操作を対象の板に限ることを確定させ、#74 の許可値・ニックネームの保存形式と、#112 の内部アカウントによるスレ立て人の判定・板別の権限を反映してから再レビューする。必須の識別子を外す変更と権限外の板での変更を拒否し、投稿も設定も保存されないことをテストに含める
  - PR #109 の詳細設計レビュー（保留。2026-12-22、対象 `105ada88e5`）とその暫定方針：新しい `1`・`2` は拒否する。#74 の方針が決まるまで、識別子の設定を変えるコマンドは止めておく。#112 まで staff の変更は今の `BBS_PHOEBE` だけ。役割ごとに `target_boards` に板がちょうど含まれるかで判定し（NULL は全板）、権限外の特権の試みは明示的に拒否し、一般の人のコマンドは本文のまま。スレ主の照合値は今 `accountKey` のハッシュなので、古いスレは `Account.id` への検証済みの対応があるときだけスレ立て人とし、無ければスレ立て人だけの変更を認めない。バッチ全体を当てた後の組み合わせを検証し、書き込みのロックの中でも検証し直す
  - PR #109 の詳細設計の再レビュー（保留。2026-12-23、対象 `a57ad8e9fe`）とその暫定方針：`BBS_FORCE_SAGE` は保存済みの写しを残しつつ、スレ立て人の比較とロックの中の `SageRule` の両方で、板とスレの有効な値の短いほうを使う（この投稿は板設定の写し、次の投稿で更新）。今の厳密な時刻の境界と、コマンドを当てる前の判定のタイミングを保つ。対応の無い元のスレ立て人は一般の投稿者として扱い、本文のまま設定を変えない。最初のレジストリは 3 キー。識別子のコマンドは #121 がスレの明示的な上書きを実際に読むようになってから足し、ニックネームは前後に空白の無い正規のカンマ区切りを求め、保存した値を共有のパーサーで往復させる
  - #74 の 2026-12-22 のレビューの暫定方針（PR #121）：`1` は新しい書き込みでは廃止し、`2` は入れない。`BBS_ID`（ID の表示）・`BBS_ID_RESET`（匿名の核の周期）・`BBS_SLIP`（ニックネーム・末尾）を分ける。スタッフもスレ立て人も板の必須の最低限を黙って外せない
  - PHOEBE の設計（#112。`feature/phoebe` ブランチの `docs/bd/PHOEBE.md`。人間が設計中で、develop には未マージ）：Role は `account_roles.target_boards` で対象の板を指定でき、NULL は全板。指定された板の中でだけ、その Role の権限を使える。`Account.id` は内部で使う ID
  - #74「Identifier display modes (updated design)」（`BBS_SLIP` の 6 つの表示方式、スレの上書きと板への後退、ネットワーク情報を出す方式は明示的な権限が要ること、許可する方式の集合で判定すること）
  - `docs/auth-phoebe-rate-limit-design.md` §4.4（`BBS_PHOEBE` ゲート、今の `!バルサン` / `!SETTING:BBS_PHOEBE:n`。本書で `!バルサン` は廃止する）、§8（連投規制と `BBS_LIVE` による適用除外）、§8.8（スレ立て時の設定の書き写し）
  - `docs/トリップ・ID廃止とスレ主表示.md` §2.3・§2.4（名前欄の `!id` / `!no`、スレ主の照合）
  - 旧 3ch wiki（https://w.atwiki.jp/3chjp/pages/15.html）。#16 は「仕様ではなく歴史的な参考」としているので、本書は wiki の文法を仕様として扱わない

# 1. 仕様・既存実装

1.1 仕様

本書の対象は #16 の **P0（統一コマンド基盤）** に限る。P1（旧機能の復元）と P2（別スコープ）は 7.3 Q1 のとおり別の設計で扱い、本書では P0 の型が P1 のコマンドを足せる形になっていることだけを確かめる。

- 機能概要
  - 本文の先頭に置いた「コマンドブロック」から、スレ設定を変えるコマンドを共通のパーサーで読み、型付きの値（ADT）にする。今の PHOEBE 専用の経路（`PhoebeCommand`・`ThreadPhoebeRequest`）はこれに置き換える。
  - スレ立て人・staff が書けるスレ設定を、許可リスト（レジストリ）で決める。キーごとに値の型・検証・権限・変更の向き（上げるだけ／下げるだけ／自由）・Web UI 用の表示情報を持つ。
  - 扱うキーは `BBS_PHOEBE`・`BBS_LIVE`・`BBS_FORCE_SAGE`（#16 の P0 に書かれたもの）と、識別子の `BBS_SLIP`（PR #109 での利用者の指示）・`BBS_ASN_NICKNAMES`（#74、暫定方針 Q16）の 5 つ。後の 2 つの値の意味と描画は #74 で、#74 の方針が決まるまでレジストリに載せない（2026-12-22 の暫定方針。最初の PR は前の 3 つ）。
  - 正式な文法 `!SETTING:KEY=VALUE` と、互換の `!SETTING:KEY:VALUE` だけを読む。別名は持たず、今の `!バルサン` は廃止して普通の本文として扱う（利用者の指示「SETTINGに統一」。7.2 D11）。1 つの投稿に複数のコマンドを書ける。スレ立てと返信の両方で使える（`BBS_SLIP`・`BBS_ASN_NICKNAMES` のスレ立て人による変更はスレ立てのときだけ。3.5）。
  - スレ設定の変更とレスの追記は、Thread DO のロックの中で 1 回の `storage.put` にまとめる（今の PHOEBE と同じ）。ロックの中で、最新のスレ設定に対して変更の向きを判定し直す。
  - Web 版の書き込みフォームの「コマンド」ボタンを、レジストリから作る。ボタンは専ブラと同じ文字列を本文に入れるだけで、別の変更経路は作らない。
- 入出力
  - 入力：bbs.cgi の本文（`FormSanitizer` を通した後の文字列。改行は `<br>`）、投稿者の認証結果（アカウント・Lv・役割）、スレ主の照合値、板設定、スレ設定。
  - 出力：成功した投稿では、Thread DO に保存するスレ設定の文字列（保存形式は今のまま `KEY=VALUE<>` の列）。拒否した投稿では、新しい拒否理由 `PostingError.Command`（応答は既存のエラー画面。Monazilla では既存のエラー応答の形）。
- 業務ルール
  - コマンドブロックは本文の先頭から始まり、半角空白か改行で区切ったコマンドが続くあいだだけ続く。コマンドではない語が出たところで終わり、そこから後ろは普通の本文。引用や本文の途中にあるコマンドは読まない。
  - コマンドを使えるのはスレ立て人と staff だけ。スレ立て人はアカウントの照合値（`ThreadOwner.ownedBy`）で決め、IP・識別子・表示されたスレ主の印では決めない。ログイン中のスレ立てでは、本人をスレ立て人とする。スレ主の無い古いスレ（`owner` が無い、または `account` が空）では、スレ立て人のコマンドは使えない（staff は使える）。
  - スレ立て人でも staff でもない人のコマンドは、今と同じく無視して普通の投稿にする（7.3 Q4）。
  - スレ立て人か staff が書いたコマンドブロックに、書き方の誤り・知らないキー・不正な値・その人には許されない指定（スレ立て後の `BBS_SLIP` など）・同じキーへの食い違う値が 1 つでもあれば、投稿ごと拒否し、スレ設定もレスも変えない（7.3 Q3）。
  - 変更の向きはキーと投稿者で決まる（3.5）。向きに合わない変更（例：スレ立て人が `BBS_PHOEBE` を下げる）はエラーにせず、その項目だけ何もしない。値を明示して書くので、同じ投稿を送り直しても設定は反転しない。
  - コマンドの文字列は本文から取り除かず、そのまま dat に書く（今の PHOEBE のコマンドと同じ。7.3 Q5）。
  - コマンドを書いた投稿そのものの受付（Lv・連投規制・sage の判定）は、変更前の設定で判定する。変更は次の投稿から効く（7.3 Q11）。
  - ただし、スレ立てで書いた `BBS_SLIP`・`BBS_ASN_NICKNAMES` は >>1 自身の識別子にも効かせる（暫定方針 Q11、#74 の Q7 (a)）。スレ立てには前のスレ設定が無いので、Worker で決めた変更を識別子の解決に重ねても、ロックの中の結果と食い違わない。
  - sage は Thread DO のロックの中で、保存済みの最新のスレ設定（その投稿の変更を当てる前）から判定し直す（7.2 D10）。dat の mail 欄は今も空なので、sage が変えるのは Board DO のスレ一覧の上げ下げと、ヘッドラインの更新だけ。
- 制約事項
  - 認証を有効にしていない環境では、今と同じくコマンドを読まない（スレ立て人をアカウントで決められないため）。
  - スレ設定の保存形式・Thread DO の保存キー・Monazilla の応答形式は変えない。
  - 値は検証してから保存する。保存する値はキーごとの文法（数字だけ、`checked` か空、`BBS_SLIP` の決まった語）に一致するものだけで、`<>`・`=`・改行は入らない。
  - `BBS_SLIP`・`BBS_ASN_NICKNAMES` は、#74 の描画が実際に扱う値だけを書けるようにし、#74 の方針（`BBS_ID`・`BBS_ID_RESET`・`BBS_SLIP` の分け方）が決まった後、#74 の描画と同じ PR で入れる（暫定方針 Q15、2026-12-22 の暫定方針）。本書は検証・権限・保存と、>>1 への反映の受け渡しまでを扱い、描画は #74 で扱う。
  - 任意の SETTING.TXT のキーは書けない。`BBS_FR_LEVEL`・`BBS_NO_MADAKANA`・`BBS_RENTOU_PASS` など、規制・受付を緩める鍵はレジストリに入れない。
- 対象範囲
  - 対象：P0 の各項目（パーサー、ADT、レジストリ、権限、Thread DO での原子的な適用、Web 版の入力補助、`BBS_LIVE` による連投規制の免除の見直し）、単体テスト、統合テスト、利用者向けの文書。
  - 対象外：P1 の各コマンド（`!live`・`!stop`・`!random` など）、監査記録（P1）、P2（`!sub`・`!add`・`MAX_RES` など）、上の 2 つ以外の識別子に関わるキー（#74）と、`BBS_SLIP`・`BBS_ASN_NICKNAMES` の描画そのもの（#74）、スレ設定の保存形式の変更（#72）。

1.2 既存実装

- 関連するクラス・モジュール・関数
  - `common/.../domain/posting/PhoebeCommand.scala`：本文先頭の `!バルサン`・`!SETTING:BBS_PHOEBE:n` を読む `PhoebeCommand` と、Thread DO で書き込む値を決める `ThreadPhoebeRequest`。
  - `common/.../domain/posting/PhoebeAdmission.scala`：Thread DO がロックの中で `BBS_PHOEBE` の Lv を判定し直す。
  - `common/.../domain/ThreadCommand.scala`：Web 版のコマンドボタンの定義。`ThreadCommand.all` は空で、`PostingFormProps.commands` の既定値に使われている。
  - `bbs/.../service/posting/PostingService.scala`：`phoebeCommand` がスレ立て人・staff を判定し、`ThreadPosting.phoebe` に入れる。
  - `bbs/.../domain/posting/ThreadPosting.scala`・`durable/codec/PostingCodec.scala`：`addRes` の付帯情報。RPC では `commands: {phoebe: {level, lower, board}}`。
  - `bbs/.../durable/Thread.scala` の `addRes`：ロックの中で `ThreadPhoebeRequest.next` を呼び、`ThreadSettingsCodec.updated` でスレ設定を書き換え、dat・log と同じ `put` で保存する。吸い込んだ投稿では保存しない。
  - `bbs/.../domain/posting/ThreadOwner.scala`：`ownedBy(accountHash)` でスレ立て人を照合する。
  - `bbs/.../domain/posting/moderation/PostRateSettings.scala`：`live` を板設定とスレ設定を重ねた値から読み、`BBS_LIVE` なら連投規制を判定しない。`copiedToThread` はスレ立て時に板設定をスレ設定へ書き写す（`BBS_LIVE`・`BBS_FORCE_SAGE` も写る）。
  - `common/.../domain/posting/SageRule.scala`：`BBS_FORCE_SAGE`（スレの key からの秒数）と `BBS_LIVE`（9 割を sage）を重ねた設定から読む。
  - `bbs/.../components/PostingFormComponent.scala`、`bbs-client/.../islands/PostingFormIsland.scala`：`commands` を island に渡し、スレ立てフォームでだけボタンを出す。ボタンは本文の先頭に `text + "\n"` を入れる・外す。
  - `bbs/.../handler/PostingText.scala`：`PostingError` の文言。
  - `bbs/.../domain/posting/PostRouting.scala`（#29 でマージ済み）：本文先頭の `!newthread題名` と `!924`・`!900` を、コマンドを読むより前の振り分けで本文から取り除く。そのため `!newthread題名<br>!SETTING:BBS_PHOEBE=3<br>本文` では、残った `!SETTING:...` がスレ立てのコマンドブロックになる。
- 現状の実装・仕様
  - コマンドは `!バルサン` と `!SETTING:BBS_PHOEBE:n`（0〜10）の 1 つだけ読む。直後は本文の終わり・半角空白・`<br>` のどれか。全角の `！` は読まない。
  - スレ立て人（staff 以外）が求められる Lv は自分の実効 Lv まで（切り詰める）。下げてよいのは staff の `!SETTING` だけで、`!バルサン` は staff でも下げない。
  - 板やスレの `BBS_DISABLE_NUSI` があると、スレ立て人のコマンドは使えない（staff は使える）。
  - 権限の無い人のコマンドと、0〜10 以外の値は、普通の本文として投稿される。
- 再利用する処理
  - `ThreadOwner.ownedBy`、`PostingService` のスレ立て人の照合（`digest(context, user.accountKey)`）、`ThreadSettingsCodec.value` / `updated`、`Phoebe.required`、`PhoebeAdmission`、Thread DO の `locked` と 1 回の `put`、`PostingError` から応答への変換、island の `commandHelper`。
- 変更・削除する処理
  - 削除：`PhoebeCommand`・`ThreadPhoebeRequest`（新しいパーサーとレジストリに置き換える。`!バルサン` の読み取りも消える）、`PhoebeCommandSuite`（新しいテストに移す）、`ThreadPosting.phoebe`、`ThreadCommand.all`（ボタンの定義はサーバー側のレジストリから作る。4.1）。
  - 変更：`PostingService.phoebeCommand` → `threadCommands`、`ThreadPosting`、`PostingCodec`、`Thread.addRes` のスレ設定の書き換え、`PostRateSettings.from` の `live` の読み方（7.3 Q2）、`BBS_PHOEBE` の実効値（7.3 Q13）、`PostingFormComponent` が渡す `commands`、`PostingError`・`PostingText`、sage の判定の場所（`ThreadPosting.sage`・`ThreadAddResult`。D10）。
- 既存機能への影響
  - `!バルサン` は廃止する。スレ立て人や staff が書いても `BBS_PHOEBE` は変わらず、普通の本文として投稿される（コマンドブロックもそこで終わる）。Lv3 に限りたいときは `!SETTING:BBS_PHOEBE=3` を書く（Web 版はボタンで入る。4.2）。
  - `!SETTING:BBS_PHOEBE:n`（0〜10）の振る舞いは変えない。ただし、スレ立て人か staff が書いた次の投稿は、今は普通の本文になるが、本書では投稿ごと拒否する（7.3 Q3）。
    - 範囲外・数字以外の値：`!SETTING:BBS_PHOEBE:11`、`!SETTING:BBS_PHOEBE:3abc`（今は直後が空白・改行でないので本文）
    - レジストリに無いキー：`!SETTING:BBS_FOO:1` など
    - 食い違う指定：`!SETTING:BBS_PHOEBE:3 !SETTING:BBS_PHOEBE:5`（今は先頭の 1 つだけを読む）
    - 書き方の誤り：`!SETTING:` だけ、`!SETTING:bbs_phoebe=3` など
    - 11 語以上のコマンド（D8）
  - スレ設定の `BBS_LIVE` だけでは連投規制を免除しなくなる（7.3 Q2）。板設定の `BBS_LIVE` は今のまま免除する。
  - `BBS_FORCE_SAGE` は、板とスレの有効な値の短いほうが効くようになる（7.3 Q7・Q8、2026-12-23 の暫定方針）。既存スレに書き写された値は消さずに残すが、板の値を短くすると、書き写した値の長い既存スレにも次の投稿から板の値が効く（今は書き写した値が効き続ける）。板の値を長くしても、既存スレは書き写した短い値のまま（今と同じ）。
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

`ThreadSettingsCodec` の 2 つの関数はそのまま使い、スレの上書きを消す 1 つを足す（`ChangeRule.Clear`。`BBS_SLIP`・`BBS_ASN_NICKNAMES` と一緒に入れる）。

```scala
/** 項目の値を返す。同じキーが複数あれば、後のほうの値を返す */
def value(settings: String, name: String): Option[String]

/** 項目を末尾に置き直す。ほかの項目は書かれたまま残す */
def updated(settings: String, name: String, value: String): String

/** name の項目をすべて取り除く。ほかの項目は書かれたまま残す。無ければそのまま返す */
def removed(settings: String, name: String): String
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
  * 次のどれかなら Left を返す（1 項目でも不正なら全体を不正とする）：
  * settings が配列でない、件数が MaxDirectives を超える、項目がオブジェクトでない、key・rule が文字列でない、
  * board が文字列か undefined でない、key がレジストリに無いか重複している、
  * rule が assign・raise・lower で、そのキーのスレ立て人の向きでも、staffRule が Some のときの staff の向きでもない、または value が文字列でないか parseValue を通らない、
  * rule が clear で、key が clearable でないか、value が undefined でない（clear は value を持たない。BBS_SLIP・BBS_ASN_NICKNAMES を入れる PR から）
  */
private def decodeSettings(value: js.Dynamic): Either[String, List[ThreadSettingChange]]
```

`ThreadAddResult`（`PostingCodec.encodeResult`）に、ロックの中で決めた `sage` を足す。投稿処理はこの値でヘッドラインを更新するかを決める（今は投稿処理が決めた値を使っている）。

`PostingCodec.decode` は `Option[ThreadPosting]` を返す今の形のまま、`commands` が不正なら例外にする（Thread DO 内の失敗になり、投稿処理では `PostingStage.ThreadWrite` の内部エラーになる。7.2 D5）。

2.4 データ整合性

- トランザクション境界：スレ設定の変更、dat・log・`modifiedAt`・`recentPosts` の保存は、今と同じく `addRes` の中の 1 回の `state.storage.put(update)` にまとめる。Board DO の更新（スレ一覧・連投規制の確定）は今と同じく別の DO で、DO をまたいだ原子性は前提にしない。
- 排他制御：`DurableLock.serialized` の中で、最新の `settings` を読んでから変更の向きを判定する。同じスレへの同時のコマンドは直列になり、後から来たほうが先のほうの結果を見て判定する。
- 不変条件
  - 保存するスレ設定の値は、レジストリのキーの文法に合う（`<>`・`=`・改行を含まない）。
  - スレ立て人の変更で `BBS_PHOEBE` が下がることはない。スレ立て人の変更で `BBS_FORCE_SAGE` が延びる（sage になるまでの秒数が増える）ことはない。
  - `BBS_SLIP` が `vvvv`・`vvvvvv` になることはない（だれも書けない）。staff でないスレ立て人の変更で、返信のときに `BBS_SLIP`・`BBS_ASN_NICKNAMES` が変わることはなく、スレ立て人が書けるのは `allowed`（板が許す方式）に入る値だけ。スレ立て人の変更でスレの上書きが消えることもない。後ろの 3 つは Worker の `ThreadCommandPolicy` だけで守る。RPC は `rule` しか渡さないので、Thread DO は `creationOnly`・`allowed` を判定し直さない（スレ立てかどうかと選べる値は、ロックの前後で変わらないため）。
  - 拒否した投稿・吸い込んだ投稿では、スレ設定は変わらない。
- 冪等性：変更は「値を指定する」形なので、同じ変更を続けて 2 回当てても結果は 1 回と同じ（トグルのような反転は起きない）。間に別の変更が入った後に古い投稿を送り直した場合、`Raise` / `Lower` は向きで守られるが、`Assign`（staff の `BBS_PHOEBE`）は送り直した値に戻る。投稿 ID による重複排除はしない（今の投稿にも無い。レスも 2 件になる）。
- キャッシュとの整合性：スレ設定のキャッシュは無い。読み出し側（`readForReply`・`getSettings`）は保存後の値を読む。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | レイヤー | 依存先 |
| --- | --- | --- | --- |
| `common/.../domain/posting/command/CommandBlock` | 本文の先頭からコマンドの語を切り出し、`CommandDirective` の列にする。純粋 | common（共有ドメイン） | なし |
| `common/.../domain/posting/command/ThreadSettingKey` ほか 3.2 の型 | コマンド・設定値・変更・拒否理由の ADT | common | `Phoebe` |
| `common/.../domain/posting/command/ThreadSettingRegistry` | 許可するキー、値の検証、権限、変更の向き、Web UI の表示情報 | common | 上の型 |
| `common/.../domain/posting/command/ThreadCommandPolicy` | 投稿者（スレ立て人・staff・Lv・スレ立てか）とコマンドの列から、変更の列か拒否か「普通の本文として扱う」かを決める | common | レジストリ |
| `common/.../domain/posting/command/ThreadSettingChange` | ロックの中で、最新のスレ設定に対して書く値を決める | common | レジストリ |
| `common/.../domain/ThreadCommand` | Web 版のボタンの定義（型は今のまま）。`all` は削除する | common | なし |
| `bbs/.../service/posting/PostingService` | `threadCommands` の段：スレ立て人の照合（ハッシュ）と、上の純粋関数の呼び出し、拒否の変換 | service | common の上記、`PostingPorts.hasher` |
| `bbs/.../durable/codec/PostingCodec` | `ThreadSettingChange` の RPC 変換 | durable（infrastructure） | レジストリ（検証） |
| `bbs/.../durable/Thread` | ロックの中で `ThreadSettingChange.next` を順に当て、保存する | durable | 上記 |
| `bbs/.../domain/posting/moderation/PostRateSettings` | `live` を板設定だけから読む（7.3 Q2） | domain | なし |
| `bbs/.../handler/PostingText` | `PostingError.Command` の文言 | handler | なし |
| `bbs/.../components/PostingFormComponent` | `commands` の既定値を `Nil` にする。認証を有効にした環境でだけ、呼び出し側（スレ立てフォームを出す view）が `ThreadSettingRegistry.helpers` を渡す | components | レジストリ |

3.2 データ型

```scala
package io._3ch.common.domain.posting.command

/** 本文の先頭で読んだコマンドの 1 語 */
enum CommandDirective {

  /** !SETTING:KEY=VALUE、または互換の !SETTING:KEY:VALUE。key と value は書かれたままで、まだ検証していない */
  case Setting(key: String, value: String)

  /** !SETTING: で始まるが KEY と区切りが読めない語。raw は語そのもの */
  case Malformed(raw: String)
}

/** レジストリに載せるスレ設定のキー */
enum ThreadSettingKey(val name: String) {
  case Phoebe extends ThreadSettingKey("BBS_PHOEBE")
  case Live extends ThreadSettingKey("BBS_LIVE")
  case ForceSage extends ThreadSettingKey("BBS_FORCE_SAGE")
  case Slip extends ThreadSettingKey("BBS_SLIP")
  case AsnNicknames extends ThreadSettingKey("BBS_ASN_NICKNAMES")
}

// SlipMode と AsnNicknamePool は #74 の型（PR #121 の common/.../domain/identity）を使い、本書では定義しない

/** 検証済みの値。保存する文字列は encoded */
enum ThreadSettingValue {

  /** 必要 Lv（0〜Phoebe.MaxLevel） */
  case Level(value: Int)

  /** checked か空 */
  case Flag(on: Boolean)

  /** スレの key からの秒数（0〜9999999999） */
  case Seconds(value: Long)

  /** 識別子の表示方式（#74 の SlipMode） */
  case Slip(mode: SlipMode)

  /** ニックネームのプール（#74 の AsnNicknamePool。検証と正規化を済ませたもの） */
  case Nicknames(pool: AsnNicknamePool)

  def encoded: String = this match {
    case Level(n)   => n.toString
    case Flag(on)   => if (on) "checked" else ""
    case Seconds(n) => n.toString
    case Slip(mode) => mode.value
    case Nicknames(pool) => pool.encoded   // 正規化した書き方（カンマ区切り）。#74 の AsnNicknamePool にはまだ無い（7.3 Q18）
  }
}

/** 変更の向き。Assign は常に書き、Raise と Lower は向きに合わなければ何もしない。Clear はスレの上書きを消して板の値に戻す */
enum ChangeRule(val code: String) {
  case Assign extends ChangeRule("assign")
  case Raise extends ChangeRule("raise")
  case Lower extends ChangeRule("lower")
  case Clear extends ChangeRule("clear")
}

/**
  * 投稿者の立場。owner はスレ立て人（ログイン中のスレ立てを含む）、staff はこの板で staff の権限を使えるか、
  * staffElsewhere は staff の役割を持つが、この板は対象外か（7.3 Q19）、creating はスレ立ての投稿か
  */
final case class CommandActor(owner: Boolean, staff: Boolean, staffElsewhere: Boolean, lv: Int, creating: Boolean)

/** 1 つのキーへの変更。value は Clear のときだけ None。board はスレ設定に値が無いときの板の値（板にも無ければ None） */
final case class ThreadSettingChange(key: ThreadSettingKey, value: Option[ThreadSettingValue], rule: ChangeRule, board: Option[String]) {

  /**
    * ロックの中で、保存されたスレ設定の値 threadValue と board から、書く値を決める（規則は 3.5）。
    * Assign はスレ設定の保存値と違えば Some（キーが無ければスレの上書きを作る）、Raise は効く値より大きいときだけ、Lower は効く値より小さいときだけ書く。
    * Clear はスレ設定にキーがあれば消す。何もしないときは None
    */
  def next(threadValue: Option[String]): Option[SettingWrite]
}

/** ロックの中で決めた書き込み */
enum SettingWrite {
  case Put(value: ThreadSettingValue)
  case Remove
}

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
  case TooMany extends CommandRejection("command:too-many")

  /** スレ立て人がスレ立てのときだけ変えられるキーを、返信で変えようとした */
  case CreationOnly(key: ThreadSettingKey) extends CommandRejection("command:creation-only")

  /** スレ立て人には選べない値（板が許さない BBS_SLIP の方式、板が求める識別子を弱める値、スレ立て人の空の値など） */
  case ForbiddenValue(key: ThreadSettingKey, value: String) extends CommandRejection("command:forbidden-value")

  /** staff の役割を持つが、この板では権限が無い人のコマンド（7.3 Q19） */
  case OutOfBoardScope extends CommandRejection("command:out-of-board-scope")

  /** staff（スレ立て人ではない）が、#112 まで staff の規則を持たないキーを書いた（7.3 Q19 の暫定方針） */
  case StaffUnavailable(key: ThreadSettingKey) extends CommandRejection("command:staff-unavailable")
}
```

`bbs` 側の型の変更：

```scala
/** ThreadPosting：phoebe を外し、settingChanges を足す。sage: Boolean を SageInput に替える（ほかの項目は今のまま） */
final case class ThreadPosting(
    // ...今の項目（phoebe・sage を除く）
    sage: SageInput = SageInput.Raw,
    settingChanges: List[ThreadSettingChange] = Nil,
    admission: Option[PhoebeAdmission] = None
)

/**
  * Thread DO がロックの中で sage を判定するための値（common/domain/posting）。mailSage はメール欄に sage があるか、roll は BBS_LIVE の判定に使う 0 以上 1 未満の乱数。
  * boardForceSage・boardLive はスレ設定に値が無いときの板の値。Raw は付帯情報の無い書き込みで、sage にしない（今の ThreadPosting() の既定 sage = false と同じ。Raw では Board DO を更新しない）
  */
enum SageInput {
  case Raw
  case Judge(mailSage: Boolean, roll: Double, boardForceSage: Option[String], boardLive: Option[String])

  /** 保存済みのスレ設定（変更を当てる前）と確定したレス番号から判定する。BBS_FORCE_SAGE は boardForceSage とスレの値の有効な短いほう（effective）で読み、境界（key + 秒数 < unixtime）と BBS_LIVE の規則は SageRule のまま */
  def sage(number: Int, key: String, unixtime: String, threadSettings: String): Boolean
}

/** PostingError に足す */
case Command(rejection: CommandRejection)
```

3.3 インターフェース

```scala
object CommandBlock {

  /**
    * 本文の先頭からコマンドの語を読む。語の区切りは半角空白か <br> の 1 つ以上で、先頭に空白は置けない。
    * コマンドではない語（!SETTING: で始まらない語。!バルサン・!live など、扱わない語を含む）が出たら、そこで読むのをやめる。
    * 読むのは MaxDirectives + 1 語まで（それより先は見ない）。上限を超えたかの判定は ThreadCommandPolicy.decide が行う
    */
  def parse(message: String): List[CommandDirective]

  /** 1 つの投稿で読むコマンドの数の上限 */
  val MaxDirectives: Int = 10
}

object ThreadSettingRegistry {

  /** 定義 */
  final case class Definition(
      key: ThreadSettingKey,
      /** スレ立て人に許す変更 */
      owner: OwnerPermission,
      /** staff の変更の向き。None は staff の規則を持たない（#112 の板別の権限までは BBS_PHOEBE だけが Some。7.3 Q19） */
      staffRule: Option[ChangeRule],
      /** Web 版のボタン。無ければボタンを出さない */
      helper: Option[ThreadCommand]
  )

  /**
    * スレ立て人に許す変更。creationOnly ならスレ立てのときだけ。allowed が Some なら、板設定から決まる値の集合だけを選べる（BBS_SLIP は #74 の関数。7.3 Q18）
    */
  final case class OwnerPermission(rule: ChangeRule, creationOnly: Boolean, allowed: Option[BbsSettings => Set[ThreadSettingValue]])

  /** 空の値をスレの上書きの削除（Clear）として読むキー。staff だけが使える */
  def clearable(key: ThreadSettingKey): Boolean

  val definitions: List[Definition]

  /** スレ立てフォームのボタン。PostingFormComponent の呼び出し側が渡す */
  val helpers: List[ThreadCommand]

  /** 名前からキーを引く。大文字小文字は区別する */
  def key(name: String): Option[ThreadSettingKey]

  /**
    * 書かれた値を検証する。前後の空白は認めない。clearable なキーの空の値はここに来ない（3.5 の判定順で先に扱う）。
    * BBS_ASN_NICKNAMES は AsnNicknamePool.parse(Some(raw)) が Right(Some(pool)) のときだけ Some。Right(None)（`,` だけなど）と Left は None
    */
  def parseValue(key: ThreadSettingKey, raw: String): Option[ThreadSettingValue]

  /** 保存された値（スレ設定か板設定）を比較用に読む。無い・不正なときの扱いは 3.5。Raise・Lower を使うキー（BBS_PHOEBE・BBS_LIVE・BBS_FORCE_SAGE）でだけ呼ぶ */
  def current(key: ThreadSettingKey, stored: Option[String]): ThreadSettingValue

  /** 板とスレの値から、効く値を読む（7.3 Q13）。BBS_PHOEBE は大きいほう、BBS_FORCE_SAGE は有効な値の短いほう（2026-12-23 の暫定方針）、BBS_LIVE はスレの値があればそれ。current と同じく BBS_SLIP では呼ばない（BBS_SLIP は Assign だけで比べず、値が無いときの既定の方式は #74 で決める） */
  def effective(key: ThreadSettingKey, board: Option[String], thread: Option[String]): ThreadSettingValue
}

object ThreadCommandPolicy {

  /**
    * コマンドの列と投稿者から、当てる変更を決める。純粋関数で、時刻と乱数を使わない。
    * - 列が空、または actor が owner でも staff でもなければ Ignored
    * - それ以外は、列のすべての語を検証し、1 つでも不正なら Rejected を返す（順序は 3.5）
    * - board は板設定（スレ設定を重ねる前）
    */
  def decide(directives: List[CommandDirective], actor: CommandActor, board: BbsSettings): CommandOutcome
}

object ThreadSettingChange {

  /**
    * スレ立てのときだけ、BBS_SLIP・BBS_ASN_NICKNAMES の Assign を、識別子の解決に渡すスレだけの設定（#74 の PostingContext.threadSettings。スレ立てでは空）に重ねる（暫定方針 Q11）。
    * 返信では何も重ねない（返信の変更は次の投稿から効く）。ほかのキーと Clear は重ねない（受付・sage は変更前の設定で判定する。スレ立てには消す上書きが無い）
    */
  def identifierOverlay(threadSettings: BbsSettings, creating: Boolean, changes: List[ThreadSettingChange]): BbsSettings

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

`ThreadCommand` の型は今のまま使い、`ThreadCommand.all` は削除する。ボタンの定義は `ThreadSettingRegistry.helpers` で、サーバー側だけが参照する。bbs-client はレジストリを参照しない（`ThreadCommand` を props から作るだけ）ので、判定のコードはブラウザのバンドルに入らない。

3.4 関数の組み合わせ

投稿処理（`PostingService.post`。`phoebeCommand` の位置を置き換える）：

```scala
for {
  // ...今の段（認証、admit、moderate、サイズ、スレ立て規制）
  changes <- threadCommands(sized, account, board.settings)   // 識別子の描画より前に移す（>>1 に反映するため）
  named <- makeShikibetsu(sized.copy(threadSettings = ThreadSettingChange.identifierOverlay(sized.threadSettings, sized.creating, changes)), account, request)
  // threadSettings は #74 が PostingContext に足す「スレだけの設定」。重ねるのはそこだけで、settings（板とスレを混ぜた値）は変えない。
  // 重ねた設定で描画した識別子は、後の段（スレ主の照合値 ThreadOwner.shikibetsu・連投規制の shiki）にもそのまま渡る。これは意図どおり
  // （>>1 の識別子とスレ主の照合値が揃う。連投規制は #74 の moderationShikibetsu で表示の方式と切り離す）
  // ...今の段（スレ主、連投規制）。sage は SageInput を作るだけにする
  (written, swallowed) <- updateThread(decided, board, creationLimit, owner, rateLimit, changes, admission, account, userInfo)
  // ...今の段
} yield outcome

private def threadCommands(context: PostingContext, account: PostingAccount, boardSettings: BbsSettings)
    : Future[List[ThreadSettingChange]] = {
  val directives = if (authEnabled) CommandBlock.parse(context.form.message) else Nil
  if (directives.isEmpty) Future.successful(Nil)
  else isOwner(context, account, boardSettings).map { owner =>
    val board = postingBoard.id   // 板別の権限の判定に使う（7.3 Q19）。post の boardSettings の段で得た PostingBoard を threadCommands に渡す
    ThreadCommandPolicy.decide(directives, CommandActor(owner, account.staffOn(board), account.staffElsewhere(board), account.lv, context.creating), boardSettings) match {
      case CommandOutcome.Ignored             => Nil
      case CommandOutcome.Changes(changes)    => changes
      case CommandOutcome.Rejected(rejection) => reject(PostingError.Command(rejection), context)
    }
  }
}

/** 今の phoebeCommand の照合をそのまま切り出す。BBS_DISABLE_NUSI ならスレ立て人として扱わない。#112 の設計が決まったら、照合に使うアカウントを差し替える（7.3 Q19） */
private def isOwner(context: PostingContext, account: PostingAccount, boardSettings: BbsSettings): Future[Boolean]
```

Thread DO（`addRes` のロックの中。今の PHOEBE の書き換えを置き換える）：

```scala
base = if p.create then p.initialSettings.getOrElse("") else settings
sage = p.sage.sage(count, keyName, unixtime, base)   // 変更を当てる前の最新の設定で判定する（D10）
_ = if kind != ThreadWriteKind.Raw then
  ThreadSettingChange.applyAll(base, p.settingChanges).foreach(next => update("settings") = next)
// Board DO の updateThread と PostingCodec.encodeResult には、この sage を渡す
```

コマンドの判定を識別子の描画（`makeShikibetsu`）より前に移すので、拒否の優先順は「サイズ・スレ立て規制の値の不正 → コマンドの誤り → Thread DO の拒否（Lv・連投規制・スレ立て規制）」になる。今の PHOEBE のコマンドは拒否を返さないので、既存の拒否の順は変わらない。

`PhoebeAdmission` による Lv の判定し直しは今のまま、変更を当てる前の保存済みの設定で行う（その投稿は変更前の設定で受け付ける）。

3.5 業務ロジック

- コマンドブロックの文法（`CommandBlock.parse`）
  - 語の区切り：半角空白（` `）か `<br>` が 1 つ以上。全角空白とタブは区切りにしない（タブは `FormSanitizer` で空白になる）。
  - `!SETTING:` で始まる語：続く `KEY` は `[A-Z0-9_]+`、その直後は `=`（正式）か `:`（互換）、`VALUE` は区切りまでの残り（空でもよい）。両者は同じ `Setting` になる。`KEY` が空、または `=`・`:` が無いときは `Malformed`。
  - Monazilla の Shift_JIS の本文で `%3D` と送られた `=` も、復号後の文字列で読むので同じに扱う。
  - それ以外の語（`!バルサン`、`!live`、`!id`、全角の `！SETTING:` など）でブロックは終わる。
  - 例：`!SETTING:BBS_PHOEBE=3<br>!SETTING:BBS_LIVE=checked<br><br>スレの説明…` は 2 語。`!SETTING:BBS_PHOEBE:3 よろしく` は 1 語（今の振る舞いと同じ）。`!バルサン !SETTING:BBS_LIVE=checked` は 0 語（`!バルサン` でブロックが終わる）。`こんにちは !SETTING:BBS_LIVE=checked` は 0 語。
- 判定の順序（`ThreadCommandPolicy.decide`）
  1. 語が無ければ `Ignored`。
  2. actor が owner でも staff でもなければ、`staffElsewhere`（ほかの板でだけ staff）なら `OutOfBoardScope` で投稿ごと拒否し（PR #109 のレビュー。7.3 Q19）、そうでなければ `Ignored`（不正な語があっても拒否しない）。owner または staff の人がどの規則で判定されるかは、キーごとに 4 で決める（owner かつ staff の人も、`staffRule` を持たないキーではスレ立て人の規則）。owner でこの板の staff でない人は、ほかの板の役割があってもスレ立て人の規則を使う。
  3. 語が `MaxDirectives`（10）を超えれば `TooMany`（一部だけを当てないため）。ほかの誤りより先に判定する。
  4. 語を**書かれた順**に 1 つずつ見て、最初に誤りのある語について、その語の最初の誤りを `Rejected` で返す（理由の種類で優先しない）。語ごとに、使う規則をキーで決める：キーに `staffRule` があり actor がこの板の staff なら staff の規則、そうでなく actor が owner ならスレ立て人の規則（owner かつ staff の人が、`staffRule` を持たないキーを書いた場合を含む）、どちらでもなければ（owner でない staff が `staffRule` を持たないキーを書いた）その語は `StaffUnavailable`（特権の試みは明示的に拒否する。暫定方針 Q19）。#112 の板別の権限が入るまで、`staffRule` を持つのは `BBS_PHOEBE` だけ（今の staff の `BBS_PHOEBE` の変更を広げない）。1 つの語の中では次の順に見る：`Malformed` → キーがレジストリに無い（`UnknownSetting`）→ `StaffUnavailable` → `clearable` なキーで値が空（staff の規則なら `Clear` として通し、以降の判定をしない。スレ立て人の規則なら `ForbiddenValue`）→ 値が不正（`InvalidValue`）→ スレ立て人の規則で、スレ立て以外でスレ立て時だけのキーを書いた（`CreationOnly`）→ スレ立て人の規則で、選べない値を書いた（`ForbiddenValue`）。例：owner でない staff の `BBS_LIVE=xyz` は `StaffUnavailable`、`BBS_LIVE=checked BBS_FOO=1` は 1 語目の `StaffUnavailable`。
  5. 4 までに誤りが無ければ、owner の `BBS_PHOEBE` を自分の Lv に切り詰めた**後の**値で、同じキーに別の値が 2 回以上あれば `Conflict`。同じ値の繰り返しは 1 つにまとめる（向きはキーと投稿者で決まるので、同じキーの指定はすべて同じ向きになる）。
  6. それ以外は `Changes`。
- キーごとの規則（`ThreadSettingRegistry`）

| キー | 値の文法 | 比較用の現在値（無い・不正） | スレ立て人 | staff | Web 版のボタン |
| --- | --- | --- | --- | --- | --- |
| `BBS_PHOEBE` | `[0-9]{1,2}` で 0〜10 | `Phoebe.required` と同じ（不正は 0） | `Raise`。値は自分の実効 Lv に切り詰める | `Assign`（今の全体の役割のまま） | 「Lv3以上限定」：`!SETTING:BBS_PHOEBE=3`（D9） |
| `BBS_LIVE` | `checked` か空 | `checked` のときだけ真（`1` など今の連投規制が読む値も、比較では偽） | `Raise`（入れるだけで、板やスレの実況を外せない。7.3 Q6） | なし（#112 の後に `Assign`） | 「実況」：`!SETTING:BBS_LIVE=checked` |
| `BBS_FORCE_SAGE` | `[0-9]{1,10}` | `SageRule` と同じく `BbsSettings.int`（空は 9999999999、`12abc` は 12）で読み、`NaN`（強制 sage が効かない）は無限大として比べる | `Lower`（7.3 Q7） | なし（#112 の後に `Assign`） | なし（秒数の入力が要るため） |
| `BBS_SLIP`（#74 の方針が決まるまで載せない。7.3 Q18） | #74 の描画が扱う `SlipMode` の語だけ（7.3 Q18。新しい `1`・`2` はどちらも載せない）。`vvvv`・`vvvvvv` は開示の方針と事前の告知が決まるまで載せない（だれが書いても `InvalidValue`）。空は staff だけの `Clear` | 比べない（`Assign` だけ。#74 は方式の強さに順序を置かない） | `Assign`。スレ立てのときだけ（返信では `CreationOnly`）。選べるのは #74 が板設定から決める非開示の方式だけ（板の必須の識別子を弱める方式は `ForbiddenValue`。Q18）。空は `ForbiddenValue` | `Assign`・`Clear`（いつでも。板の権限は Q19） | なし（Q17） |
| `BBS_ASN_NICKNAMES`（同上） | #74 の `AsnNicknamePool.parse` で検証し、正規化した値を保存する（不正は `InvalidValue`）。値に空白は書けない（区切りになる）。空は staff だけの `Clear` | 比べない（`Assign` だけ） | `Assign`。スレ立てのときだけ（返信では `CreationOnly`）。空は `ForbiddenValue` | `Assign`・`Clear`（いつでも） | なし |

  - スレ立て人の `BBS_PHOEBE` は、自分の Lv を超える値を自分の Lv に切り詰める（今と同じ）。
  - `BBS_SLIP`・`BBS_ASN_NICKNAMES` はスレ立て時にスレ設定へ書き写さない。`PostRateSettings.NotCopiedToThread` に足すのは #74 の段階 1（PR #121 の設計書）で、本書では足さない。#74 の「スレの上書きが無ければ板の値」を、板の値が後で変わったときにも保つため。既存スレに書き写された値の扱いは #74 の移行に合わせる（#74 の Q12）。
- 空の値と `Clear`
  - `ThreadSettingRegistry.clearable` のキー（`BBS_SLIP`・`BBS_ASN_NICKNAMES`）で値が空なら、staff の指定は `Clear`（スレの上書きを消し、板の値に戻す）、スレ立て人の指定は `ForbiddenValue`。`BBS_LIVE` の空は今のまま「実況でない」という値（`Clear` ではない）。
  - `Clear` はロックの中で、スレ設定にキーがあれば `ThreadSettingsCodec.removed` で消し、無ければ何もしない。
- 識別子の設定を変えるコマンド（2026-12-22 の暫定方針）
  - #74 の方針（`BBS_ID`・`BBS_ID_RESET`・`BBS_SLIP` の分け方、許す値、ニックネームの保存形式）が決まるまで、識別子に関わるキーはレジストリに載せない。`!SETTING:BBS_SLIP=...`・`BBS_ASN_NICKNAMES`・`BBS_ID`・`BBS_ID_RESET` を権限のある人が書けば `UnknownSetting` で投稿ごと拒否し、権限の無い人なら今と同じく本文のまま。新しい `1`・`2` は、方針が決まった後もだれも書けない。
- 板が求める識別子（PR #109 のレビュー。識別子のキーを載せるときに入れる）
  - 判定は 1 語ずつではなく、**バッチ全体を当てた後の組み合わせ**で行う。1 つのキーの変更だけで必須の識別子を弱めうるため（例：ID の表示を消す、周期を板の最低限より短くする）。#74 が決める検証関数（`IdentifierSettingsCheck` のようなもの。板設定と、当てた後のスレだけの設定を受け取り、弱めるなら誤りを返す）を共有して使う。
  - 検証は 2 回行う。(1) Worker の `ThreadCommandPolicy` で、読んだ時点のスレ設定に全変更を当てた結果を検証する。(2) Thread DO のロックの中で、`applyAll` の後の最新のスレ設定を、投稿処理が RPC で渡した板設定（読んだ時点の写し）で同じ関数にかけ直す。どちらかで弱めると判定されたら投稿ごと拒否し、レスもスレ設定も保存せず、スレ立て規制・連投規制の予約も取り消す（今の拒否と同じ取り消しの流れ）。ロックの中の拒否は Thread DO の拒否コード（`thread-write:command-rejected` のようなもの）で返し、投稿処理は `PostingError.Command` に読み替える。
  - 板の方針（SETTING.TXT）はロックの中では読まない（Thread DO は板設定を読まない）。投稿処理が読んだ時点の写しで判定し、その後に板の方針が変わっても、その投稿は読んだ時点の方針で判定する。保存済みの上書きが後で強くなった板の最低限を下回る場合に、描画のときに板の最低限を効かせるのは #74（「Apply the seven-day federation minimum ... including stored overrides」）。
  - スレ立て人の指定は `ForbiddenValue`、staff の指定も板の必須の最低限は黙って外せず `ForbiddenValue`（#74 の暫定方針「Neither staff nor owners should silently bypass a mandatory board minimum」）。staff の `Clear` は板の値に戻すだけなので、弱めることにならない。
- >>1 の識別子（暫定方針 Q11）
  - スレ立てで `BBS_SLIP`・`BBS_ASN_NICKNAMES` の `Assign` が `Changes` に入れば、`ThreadSettingChange.identifierOverlay` がそれを、#74 の識別子の解決（`IdentifierPolicy.resolve(board, context.threadSettings)` の `thread`）に渡すスレだけの設定に重ねる。ほかのキーと `Clear` は重ねない。
- スレ立て人の `BBS_FORCE_SAGE`（暫定方針 Q7）
  - 効く値は、板とスレの**有効な値の短いほう**（2026-12-23 の暫定方針）。有効な値とは `BbsSettings.int` と同じ読み方（空は 9999999999、`12abc` は 12）で数になるもの。数にならない値（`NaN`。今は強制 sage が効かない）はその側を無いものとして扱い、両方とも数にならなければ今と同じく強制 sage は効かない。
  - スレ立て人の `Lower` は、この効く値と比べる。例：スレに 3600 が書き写され、後で板を 600 に短くしたスレでは、効く値は 600。スレ立て人の 1800 は何もしない（効く値より長い）、300 は保存して効く値を 300 にする。スレ立て人が板の強制 sage より延ばすことはできない。
  - ロックの中の sage の判定（`SageInput.sage`）も同じ効く値で行う。板の値は、投稿処理が読んだ板設定の写し（`boardForceSage`）を使い、その後の板の変更は次の投稿で読み直す。今の厳密な境界（`key + 秒数 < unixtime` で sage）と、コマンドを当てる前の設定で判定するタイミング（Q11）は変えない。
  - 書き写された値は消さずに残す（Q8、互換のため）。板の値を短くすると、書き写した値の長い既存スレにも板の値が効くようになる（既存スレの振る舞いの変更。1.2・6 章）。
  - `ChangeRule.Raise` / `Lower` の比較は、変更前の**効く値**（`ThreadSettingRegistry.effective(key, change.board, threadValue)`）と新しい値の大小で行う。`BBS_PHOEBE` では受付の判定と同じ基準になり、板 5・スレ 2 のスレでスレ立て人が `!SETTING:BBS_PHOEBE=3` を書いても効く値は 5 のままなので、何も保存しない（後で板を下げたときに、だれも意図しない 3 が効き始めることはない）。`Flag` は偽 < 真として比べる（`Raise` は入れるだけ）。`Flag` に `Lower` は使わない。
- `Assign` の「変わらない」の基準
  - `Assign` は、スレ設定に保存された値（効く値ではない）と比べる。キーが無ければ、板と同じ値でもスレの明示的な上書きとして保存する。保存値と同じなら何もしない。空の値（`BBS_LIVE=`）も上書きとして保存する。
  - 理由：staff が明示的に決めた値は、後で板を変えても変わらないのが意図に合う（今の管理画面の `setSettings` と同じ）。`BBS_PHOEBE` は Q13 で大きいほうが効くので、板と同じ値を保存しても板の引き上げは効く。
- 効く値（7.3 Q13）
  - `BBS_PHOEBE` はスレと板の大きいほうを効かせる（`ThreadSettingRegistry.effective`）。`admit`・`admissionOf` / `PhoebeAdmission.refusal`（Thread DO での判定し直し）をこれに置き換える。スレ立て人が上げた後に板が上がっても、スレの古い値で板の要求を下回らない。staff もスレ設定では板より下げられない（板より下げる運用は板設定で行う）。
  - `BBS_LIVE` は今と同じく、スレ設定にあればその値（7.3 Q8）。`BBS_FORCE_SAGE` は板とスレの有効な値の短いほう（上の「スレ立て人の `BBS_FORCE_SAGE`」）。
- 投稿者の判定（`isOwner`）
  - 今の `phoebeCommand` と同じ：未ログインなら偽。板かスレの `BBS_DISABLE_NUSI` なら偽。スレ立てならログイン中の本人を真。返信なら `context.threadOwner().exists(_.ownedBy(digest(accountKey)))`。
  - staff は `PostingAccount.staffOn(board)`：この板を対象に含む staff の役割（今は admin・delete・regulate）を持つか。#112 の Role の `target_boards`（NULL は全板）で判定する。`staffElsewhere(board)` は staff の役割を持つが、どれもこの板を対象にしないとき真（7.3 Q19）。旧キャップ（`legacyCap`）は owner でも staff でもない（今と同じ）。
  - スレ立て人の照合は、#112 の内部アカウント（`Account.id`）を元にした照合値で行い、IP・公開 ID・表示されたスレ主の印では代用しない（暫定方針 Q12）。今のコードは `accountKey` をハッシュした値をスレ主として保存している。#112 の実装の後は、(1) 新しいスレは `Account.id` を元にした照合値で保存・照合し、(2) 古いスレ（`accountKey` のハッシュ）は、#112・#75 の移行が用意する `accountKey` → `Account.id` の**検証済みの対応**があるときだけ、それを通してスレ立て人とする。(3) 対応が無いスレでは、だれもスレ立て人として扱わない（スレ立て人だけの変更を認めない。staff の変更は staff の規則で判定する）。このとき、スレ立て人かもしれない人のコマンドは一般の人と同じく本文のまま（拒否にすると、一般の人の本文まで拒否することになるため）。対応の作り方は #112・#75 が決め、本書は照合の結果（スレ立て人か、対応が無いか）だけを受け取る（2026-12-22 の暫定方針、7.3 Q19）。
  - 板の役割の判定：`staffOn(board)` は、staff の権限を与える役割（今は admin・delete・regulate）ごとに、その役割の `target_boards` が NULL（全板）か、カンマ区切りの板 ID の列に `board` と**ちょうど同じ**項目を含むかで判定する（部分一致・前方一致はしない。`news` と `news4` は別の板）。staff の権限を与えない役割の `target_boards` は見ない。
- `BBS_LIVE` と連投規制（7.3 Q2）
  - `PostRateSettings.from` の `live` を、重ねた設定ではなく板設定だけから読む（`checked` か `1`）。スレ設定の `BBS_LIVE`（スレ立て人が書いた値・スレ立て時に写った値）は sage の判定（`SageRule`）にだけ効く。
- 拒否の扱い
  - `PostingError.Command(rejection)` の `code` は `rejection.code`。文言（`PostingText`）は次のとおり。`KEY` と値は `FormSanitizer` を通った文字列なので、そのまま出してよい。
    - `Malformed`：「コマンドの書き方が正しくありません。（!SETTING:キー=値）」
    - `UnknownSetting`：「このコマンドでは変更できない設定です。（KEY）」
    - `InvalidValue`：「設定の値が正しくありません。（KEY=値）」
    - `Conflict`：「同じ設定に異なる値が指定されています。（KEY）」
    - `TooMany`：「コマンドが多すぎます。（10個まで）」
    - `CreationOnly`：「この設定はスレッドを立てるときにだけ変更できます。（KEY）」
    - `ForbiddenValue`：「この値はスレッドを立てた人には設定できません。（KEY=値）」
    - `OutOfBoardScope`：「この板の設定を変更する権限がありません。」
    - `StaffUnavailable`：「この設定は管理者の権限では変更できません。（KEY）」
  - Monazilla クライアントには、既存の拒否と同じエラー応答（`<!-- 2ch_X:error -->`）で返す。

# 4. UI・画面項目

4.1 UI

- 対象は既存の書き込みフォーム（`PostingFormIsland`）の「コマンド」行だけ。新しい画面・部品は作らない。
- 「コマンド」行はスレ立てフォームでだけ出す（今と同じ）。サーバーは、次をすべて満たすときだけ `commands` にボタンを入れ、満たさなければ空で渡す（行は出ない）。
  - 認証を有効にした環境
  - ログイン中（SSR の `SessionView` がある）。ログイン中のスレ立てはスレ立て人になる
  - 板の `BBS_DISABLE_NUSI` が無い（スレ立てなのでスレ設定は無い）
  - staff かどうかは SSR では分からない（`SessionView` に役割が無い）。`BBS_DISABLE_NUSI` の板の staff にはボタンが出ないが、コマンドを手で書けば効く。
- レイアウト・見た目は今の `commandHelper` のまま（四角いボタン、押した状態は `aria-pressed`）。

4.2 画面項目

［コマンドボタン「Lv3以上限定」］

- 表示・入力形式：トグルボタン
- データ型：`ThreadCommand(text = "!SETTING:BBS_PHOEBE=3", label = "Lv3以上限定", field = "MESSAGE", description = "このスレに書き込めるのをLv3以上に限ります（スレ立て人のLvまで）")`
- データ取得元・設定先：`ThreadSettingRegistry.helpers` → `PostingFormProps.commands`（サーバー）→ island の props → 本文欄
- 表示・入力条件：4.1 の条件（スレ立てフォーム、認証有効、ログイン中、板の `BBS_DISABLE_NUSI` が無い）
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
- 発生条件：3.5 の判定順の 3〜5
- エラー型・例外：`CommandOutcome.Rejected` → `PostingError.Command`
- 処理継続・中断：投稿を中断する（Thread DO を呼ばない）
- 利用者への通知：3.5 の文言
- データ・システム状態への影響：なし（レスもスレ設定も変えない。連投規制・スレ立て規制の予約もしない）
- 復旧方法：コマンドを直して送り直す

［スレ立て人に許されない指定］

- 発生箇所：`ThreadCommandPolicy.decide`
- 発生条件：staff でないスレ立て人が、返信で `BBS_SLIP`・`BBS_ASN_NICKNAMES` を書いた、スレ立てで板が許さない方式を書いた、または空の値を書いた
- エラー型・例外：`CommandRejection.CreationOnly` / `ForbiddenValue` → `PostingError.Command`
- 処理継続・中断：投稿を中断する
- 利用者への通知：3.5 の文言
- データ・システム状態への影響：なし
- 復旧方法：その指定を外して送り直す。必要なら staff に頼む

［権限外の特権の試み］

- 発生箇所：`ThreadCommandPolicy.decide`
- 発生条件：ほかの板だけの staff がこの板でコマンドを書いた（`OutOfBoardScope`。#112 の後）、または owner でない staff が `staffRule` を持たないキーを書いた（`StaffUnavailable`）
- エラー型・例外：`CommandOutcome.Rejected` → `PostingError.Command`
- 処理継続・中断：投稿を中断する（Thread DO を呼ばない）
- 利用者への通知：3.5 の文言
- データ・システム状態への影響：なし（レス・スレ設定・予約を変えない）
- 復旧方法：コマンドを外して送り直す。権限が要るなら板の管理者に頼む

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

- パーサーは本文の先頭だけを見て、`MaxDirectives + 1`（11）語で読むのをやめる。投稿 1 件あたりの追加は、スレ立て人の照合のハッシュ（今の PHOEBE と同じ 1 回）だけ。Thread DO の保存回数は増えない。

可用性・信頼性

- 変更はレスと同じ `put` で保存するので、片方だけ残ることはない。DO をまたぐ処理は増えない。

セキュリティ

- スレ立て人はアカウントの照合値だけで決める（IP・識別子は使わない）。未ログインのスレ・スレ主の無いスレでは、スレ立て人のコマンドは使えない。
- 書けるキーは許可リストだけ。規制を緩める鍵（`BBS_FR_LEVEL` など）は入れない。スレ立て人は `BBS_PHOEBE` を上げるだけ、`BBS_FORCE_SAGE` を短くするだけ、`BBS_LIVE` は入れるだけ。
- `BBS_SLIP` のうちネットワーク情報（AS・地域）を出す `vvvv`・`vvvvvv` は、開示の方針と事前の告知が決まるまで、だれも設定できない（暫定方針 Q16。#74「Network disclosure must be explicit, permission-controlled」）。スレ立て人は、板の必須の識別子を弱める方式も選べない。スレ立て人が選べるのはスレ立てのときだけで、スレの途中で識別子の方式を変えて見分けをつきにくくすることはできない。表示方式を変えても、規制・認証の入力は変わらない（#74）。
- 連投規制の免除はスレ設定では効かない（7.3 Q2）。スレ立て人が実況スレにしても、連投規制は外れない。
- 値は文法で検証してから保存し、保存形式の区切り（`<>`・`=`・改行）を入れさせない。RPC で受けた値も DO 側で検証し直す。
- 拒否の文言には利用者が書いたキーと値だけを出し、スレ主の照合値・Lv の内部値は出さない。

保守性・拡張性

- P1 のコマンドは、`ThreadSettingKey`（設定）を足すか、`CommandDirective` に新しい形（操作・投稿ごとのコマンド）を足して扱う。パーサー・判定・適用の流れは変えない。
- キーの規則（文法・向き・権限・ボタン）はレジストリの 1 か所にまとめる。

互換性

- Monazilla：投稿・応答・dat の形式は変えない。コマンドの文字列は今と同じく本文に残る。
- `!SETTING:BBS_PHOEBE:n` は今と同じく動く。`!バルサン` は廃止し、普通の本文になる（D11）。権限のある人の不正な指定（1.2 の一覧）は拒否になる（7.3 Q3）。スレ設定の `BBS_PHOEBE` が板より低いスレでは、板の値が効くようになる（7.3 Q13）。
- スレ設定の保存形式は変えない。既存スレのスレ設定（書き写した値を含む）はそのまま読む。
- `BBS_FORCE_SAGE` は板とスレの有効な値の短いほうが効く（7.3 Q7）。板の値を短くすると、書き写した値の長い既存スレにも効くようになる（既存スレの振る舞いの変更。書き写した値自体は残す）。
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
  - `CommandBlockSuite`：`=` と `:` の両方の形、複数の語、区切り（空白・`<br>`・連続）、先頭の空白、語の後ろの本文、`!バルサン`・`!live` でブロックが終わる、全角の `！`、`Malformed`（`!SETTING:`・`!SETTING:=3`・`!SETTING:bbs_phoebe=3`）、空の値、11 語目まで読んで止まること、Shift_JIS で `%3D` と送られた `=`。
  - `ThreadSettingRegistrySuite`：各キーの値の境界（`BBS_PHOEBE` の -1・0・10・11・`03`・空、`BBS_LIVE` の `checked`・空・`1`・`on`、`BBS_FORCE_SAGE` の 0・9999999999・11 桁・空、`BBS_SLIP` の #74 の描画が扱う値は通り `vvvv`・`vvvvvv`・`VVV`・`metadent`・`vv` は `InvalidValue`、`BBS_ASN_NICKNAMES` の正しいプール・`,` だけ（`Right(None)`）・長すぎる項目（`Left`）・正規化した保存値）、比較用の現在値（保存済みの `BBS_LIVE=1`・`BBS_PHOEBE=03`・`BBS_FORCE_SAGE=12abc`・数でない値）、`effective` の大きいほう。
  - `ThreadCommandPolicySuite`：権限の無い人は不正な語があっても `Ignored`、owner でない staff の `BBS_LIVE`・`BBS_FORCE_SAGE` は `StaffUnavailable`（値が不正でも `StaffUnavailable`、`UnknownSetting` の語が先ならそちら）、owner かつ staff の人の `BBS_LIVE` はスレ立て人の規則（`Raise`）、staff の `BBS_PHOEBE` は `Assign`、`staffElsewhere` の人は `OutOfBoardScope`（スレ立て人でもある人は、スレ立て人の規則で判定する）、板が求める識別子を弱めるスレ立て人の指定は `ForbiddenValue`、owner と staff の向き、owner の Lv の切り詰め、判定順（`TooMany` を先に、続けて本文の順。例：1 語目が `InvalidValue`・2 語目が `Malformed` なら `InvalidValue`、誤りの無い語の後の `Conflict`）、10 語と 11 語（`TooMany`）、同じ値の重複、`BBS_PHOEBE=3` と `BBS_PHOEBE=5` の衝突、切り詰めた後に同じ値になる指定（Lv2 の owner の `=3` と `=2`）、owner かつ staff、owner の `BBS_LIVE=` が飛ばされること、`BBS_SLIP`・`BBS_ASN_NICKNAMES`（owner のスレ立てで板が許す方式は通る、板が許さない方式は `ForbiddenValue`、owner の返信は `CreationOnly`、`vvvv`・`vvvvvv` は staff でも `InvalidValue`、staff の返信の変更は通る、staff の空は `Clear`、owner の空は `ForbiddenValue`、`CreationOnly` と `ForbiddenValue` が同じ語にあれば `CreationOnly`）。
  - `ThreadSettingChangeSuite`：`Raise` / `Lower` / `Assign` の境界（同じ値は変更なし）、スレ設定に値が無いときの板の値、`applyAll` がほかの項目を保つこと、何も変わらなければ `None`。
  - 今の `PhoebeCommandSuite` の `!SETTING:BBS_PHOEBE:n` の各ケースを上の Suite に移し、結果が変わらないことを確かめる。`!バルサン` のケースは「コマンドとして読まない」に書き換える。
- 単体テスト（`bbs`）
  - `PostingServiceSuite`：認証無効では読まない、スレ立てと返信、`BBS_DISABLE_NUSI`、スレ主の無いスレ、ログイン中のキャップのスレ立て（スレ主は保存しないが、そのスレ立てのコマンドは当てる。今と同じ）、拒否で `addRes` を呼ばない、拒否の code、1.2 の互換の変わる各例（`!バルサン` が本文のまま投稿され、スレ設定が変わらないことを含む。今の `!バルサン` のテストはこの形に書き換える）、`BBS_PHOEBE` の実効値（板 5・スレ 3 で Lv4 は拒否）。
  - `PostingCodecSuite`：`settingChanges` と `SageInput` の往復、結果の `sage`、不正な項目で失敗（配列でない、11 件、キーの重複、キーと `rule` の組み合わせ、`board` が数値）。
  - `ThreadSuite`（`DurableTestKit`）：sage をロックの中の最新の設定で判定する（先の投稿が `BBS_FORCE_SAGE` を変えた後の返信、その投稿自身の変更は効かない）、`Assign` がキーの無いスレに上書きを作る・保存値と同じなら何もしない・空の値を保存する、板 5・スレ 2 でのスレ立て人の `BBS_PHOEBE=3` が何も保存しない、変更とレスが同じ `put` で保存される、吸い込みと拒否で変わらない、ロックの中の判定し直し（先に staff が上げた後のスレ立て人の変更）、スレ立て時に初期設定の上に当てる。
  - `PostRateSettingsSuite`：スレ設定だけの `BBS_LIVE` では免除しない、板の `BBS_LIVE` では免除する。
  - `BBS_FORCE_SAGE`（暫定方針 Q7、2026-12-23 の暫定方針）：スレに 3600 が書き写され、板が 600 に短くなったスレで、スレ立て人の 1800 は何もしない（スレ設定は 3600 のまま、効く値は 600）、300 は保存する（効く値は 300）。その後の返信が、効く値の秒数で sage になること。境界は `BBS_LIVE` を無効、メール欄の sage を無しにして、`unixtime = key + 秒数 - 1`・`key + 秒数`（等しいときは上がる）・`key + 秒数 + 1`（sage）の 3 点で確かめる。ロックの中で決めた sage の結果が、Board DO のスレの並び（sage の返信で変わらず、上げの返信で先頭に来る）と、ヘッドラインの更新（sage なら更新しない）の両方に使われること。板の値が数にならない・スレの値が数にならない・両方とも数にならない場合。板を長くしても書き写した短い値が効くこと。コマンドを書いた投稿そのものは変更前の効く値で判定されること。
  - `BBS_SLIP`・`BBS_ASN_NICKNAMES` を入れる PR：`identifierOverlay`（スレ立てで重ねる、返信で重ねない、ほかのキーは重ねない）、`Clear`（staff の空で消す、スレ立て人の空は `ForbiddenValue`、キーが無ければ何もしない）、`ThreadSettingsCodec.removed`、プールの不正な値で `InvalidValue`、`vvvv`・`vvvvvv` がだれにも `InvalidValue`。
  - `PhoebeAdmission` のテスト：板とスレの大きいほうで判定し直す。
  - `PostingTextSuite`：最初の PR では 6 つの文言（`StaffUnavailable` を含む）。識別子のキーと板別の権限を入れた後は 9 つ。
- `BBS_DISABLE_NUSI` は Thread DO で判定し直さない（今の PHOEBE と同じ。読んでからロックまでの間に変わった場合は、変わる前の値で判定する）。テストは置かず、この扱いを 7.4 に書く。
- 統合テスト（workerd）
  - UTF-8（Web）と Shift_JIS（Monazilla）でのスレ立て・返信、保存されたスレ設定、同じスレへの同時のコマンドと投稿、失敗した書き込み、拒否の応答（Monazilla の `2ch_X:error` を含む）、`!newthread題名` の後のコマンド。Vitest + workerd の今の基盤（`tests/integration/*.test.js`。#25 でマージ済み）で書く（暫定方針 Q10）。
  - `BBS_SLIP`・`BBS_ASN_NICKNAMES` を入れる PR では、スレ立てのコマンドの値が >>1 の識別子に効くこと、返信の staff の変更が次の投稿から効くこと、staff の空の値で板の値に戻ること。
  - 拒否したときに何も保存されないこと（PR #109 のレビュー）。次の 2 つで、応答が拒否（Web のエラー画面・Monazilla の `2ch_X:error`）になり、dat・log・スレ設定・スレ一覧（Board DO）・スレ立て規制と連投規制の予約がどれも変わらない（スレ立てならスレ自体ができない）ことを確かめる。
    - スレ立て人が、板が求める識別子を弱める `BBS_SLIP`・`BBS_ASN_NICKNAMES` を書いた（`ForbiddenValue`。`BBS_SLIP`・`BBS_ASN_NICKNAMES` を入れる PR で足す）。
    - ほかの板だけを対象にする staff の役割を持つ人が、この板でコマンドを書いた（`OutOfBoardScope`。板別の権限を入れる PR で足す）。全板の役割の staff と、この板を対象にする staff は通ることもあわせて確かめる。
  - 2026-12-22 のレビューで求められた確認（どれも、拒否なら dat・log・スレ設定・Board DO・予約が変わらないこと、Web（UTF-8）と専ブラ（Shift_JIS）で同じ拒否になることを確かめる）：
    - 正しい語と誤った語が混ざったバッチ（例：`!SETTING:BBS_PHOEBE=3 !SETTING:BBS_FOO=1`、`!SETTING:BBS_LIVE=checked !SETTING:BBS_PHOEBE=11`）：何も当てずに拒否する。
    - 名前が重なる板（`news` と `news4`、`a` と `ab`。#112 の板別の権限を入れる PR で足す）：`target_boards=news4` の staff は `news` では `OutOfBoardScope`、`target_boards=news,news4` なら両方で通る。`target_boards` の書き方（空白の扱いなど）は #112 の決定に従う（Q19）。
    - 古いスレのスレ立て人（#112 の対応を入れる PR で足す）：`accountKey` のハッシュで、対応があるスレ立て人は通る、対応が無いスレでは本人のコマンドも本文のまま（設定は変わらない）、ほかの人は本文のまま、staff は staff の規則で通る。
    - 板の方針の並行した変更：投稿処理が板設定を読んだ後、Thread DO のロックの前に板の `BBS_PHOEBE` を上げる。その投稿は読んだ時点の方針で判定され、次の投稿から新しい方針が効き（Q13 で大きいほう）、どの時点でもスレ設定が板の要求を下回らない。識別子のキーを載せる PR では、ロックの中の再検証で弱めるバッチを拒否し、予約を取り消すことも確かめる。
    - staff の新しいキー：owner でない staff の `!SETTING:BBS_LIVE=checked` は `StaffUnavailable`、owner かつ staff の人はスレ立て人の規則で通る、staff の `BBS_PHOEBE` は今どおり。
    - 識別子のキー：`!SETTING:BBS_SLIP=vvv`・`=1`・`=2`、`BBS_ASN_NICKNAMES`・`BBS_ID`・`BBS_ID_RESET` は、権限のある人なら `UnknownSetting`、権限の無い人なら本文のまま。
- SSR・hydration
  - `board-islands.test.js`：認証有効でログイン中のスレ立てフォームにボタンが 2 つ出る。認証無効・未ログイン・板の `BBS_DISABLE_NUSI` では出ない。返信フォームでは出ない。
- 既存機能への影響
  - 既存の投稿スナップショット・golden・PHOEBE の各テストが通ること。

7.2 設計上の判断

- D1 コマンドブロックの終わり方
  - 検討：(a) 先頭の連続した「コマンドだけの行」、(b) 先頭から空白・改行区切りの語が続くあいだ。
  - 採用：(b)。
  - 理由：今の `!SETTING:BBS_PHOEBE:3 よろしく`（1 行に本文が続く）を壊さない。(a) では今の投稿の一部がコマンドでなくなる。
- D2 権限の無い人のコマンド
  - 採用：今と同じく普通の本文にする（7.3 Q4）。
  - 代替：拒否する。`!SETTING:` で始まる文を書いただけの人の投稿が通らなくなるので採らない。
- D3 権限のある人の不正なコマンド
  - 採用：投稿ごと拒否する（7.3 Q3）。
  - 代替：無視して普通の本文にする（今の範囲外の値）。#16 の「不正・矛盾した指定は部分的な効果なしに拒否する」と、書いた人が失敗に気づけることから拒否を選ぶ。
- D4 向きに合わない変更
  - 採用：エラーにせず飛ばす。
  - 理由：今の `ThreadPhoebeRequest.next` と同じで、ロックの中で後から来た変更とも同じ扱いにできる。同じ変更を続けて当てても結果が変わらない（間に別の変更が入った送り直しについては 2.4）。
- D10 sage をロックの中で判定し直す
  - 採用：投稿処理は `SageInput`（メール欄の sage・乱数・板の値）を作り、Thread DO がロックの中で保存済みの最新のスレ設定と確定したレス番号で `SageRule` を呼ぶ。
  - 代替：今のまま投稿処理で決める。返信 A が設定を読んだ後に返信 B のコマンドで `BBS_FORCE_SAGE`・`BBS_LIVE` が変わると、A は古い設定で上げ下げされる。コマンドでスレ設定が変わる機会が増えるので採らない。
  - 影響：乱数は `BBS_LIVE` の判定に進まなくても 1 回引く（今は進んだときだけ）。乱数を固定する既存のテストの見直しが要る。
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
  - 採用：10 語まで（`MaxDirectives`）。超えたら投稿ごと拒否する（`TooMany`）。
  - 代替：超えた語を本文として扱う。11 語目の指定が黙って捨てられ、一部だけが効くので採らない。
  - 理由：キーは 5 つで、10 語で足りる。判定の手間を一定に抑える。
- D9 「Lv3以上限定」ボタンの文字列
  - 採用：`!SETTING:BBS_PHOEBE=3`（D11 で別名を廃止したため）。
  - 懸念と対処：staff には `Assign` なので、staff がスレ立てでボタンを押すと、スレ設定に 3 が保存される（スレ立てのときはスレ設定に `BBS_PHOEBE` が無く、書き写しもしないので、比べる値が無い）。Q13 (a)（板とスレの大きいほうが効く）なら、板 5 でも効く値は 5 のままで、板の要求を下回らない。**この判断は Q13 (a) が前提**で、(b)（スレが優先）を選ぶ場合は、staff のボタンで板の要求が 3 に下がるので、ボタンの文字列か staff の向きを決め直す（Q13 に書いた）。
- D11 別名（`!バルサン`）の廃止
  - 採用：別名を持たず、`!SETTING:` だけを読む（利用者の指示）。`!バルサン` は普通の本文になる。
  - 影響：今 `!バルサン` を使っている人には効かなくなる。利用者向けの文書（`docs/thread-commands.md`）に、廃止と代わりの `!SETTING:BBS_PHOEBE=3` を書く。`CommandDirective.Alias`・`CommandAlias` と別名の展開は作らない。
- D12 `BBS_SLIP`・`BBS_ASN_NICKNAMES` の扱い
  - 採用（暫定方針 Q15・Q16 で更新）：値の文法・権限・保存を本書で扱い、書ける値と板の許す範囲は #74 の関数に頼る（Q18）。スレ立て人はスレ立てのときだけ、板が許す非開示の方式とプールを選べる。staff はいつでも変えられ、空の値で板の値に戻せる。`vvvv`・`vvvvvv` はだれも書けない。
  - 理由：#74 が `BBS_SLIP` を「スレの上書きが板に後退する」設定とし、ネットワーク情報の表示には明示的な権限を求め、ニックネームの設定もスレ立て時だけスレ立て人に許す案にしているため。スレの途中で方式を変えると、識別子の連続性が途切れて荒らしを見分けにくくなる。
  - 代替：スレ立て人もいつでも変えられる（上の理由で採らない）、`vvvv`・`vvvvvv` も選べる（#74 の権限の条件に合わないので採らない）。

7.3 未決事項・確認事項

- Q1 本書の範囲
  - 質問：本書を P0 に限り、P1（`!live`・`!stop`・`!random` などと監査記録）と P2 は別の設計（本 Issue の後続の設計、または分けた Issue）にしてよいか。
  - 選択肢：(a) P0 だけ、(b) P0 と P1 をまとめて設計。
  - 推奨：(a)。P1 は #74（識別子）や監査記録の保存先（#72・#75）の決定に関わり、P0 の承認を待たせることになるため。
  - **暫定方針（2026-12-16、利用者）**：P0 のみ。P1・P2 は分ける。
- Q2 `BBS_LIVE` による連投規制の免除
  - 質問：免除を板設定の `BBS_LIVE` だけにしてよいか。`docs/auth-phoebe-rate-limit-design.md` §8 は「板・スレ」としているので、承認済みの設計の変更になる。
  - 選択肢：(a) 板だけ、(b) 今のまま（スレ設定でも免除）で、スレ立て人には `BBS_LIVE` を開放しない、(c) 今のまま開放する。
  - 推奨：(a)。(c) はスレ立て人が連投規制を外せる。スレ立て時に写った `BBS_LIVE` は板の値なので、板の値が変わっていなければ、既存スレの振る舞いは変わらない。
  - 注意：staff が管理画面のスレ設定（`setSettings`）や本書のコマンドでスレだけを実況にした場合も、連投規制の免除はなくなる。免除したいスレがあるときは板設定で行う。`docs/auth-phoebe-rate-limit-design.md` §8 の「板・スレ」も「板」に直す。
  - **暫定方針（2026-12-16、利用者）**：連投規制の免除は板の `BBS_LIVE` だけ。スレ立て人が設定した `BBS_LIVE` では規制を外せない（(a)）。
- Q3 権限のある人の不正なコマンド
  - 質問：投稿ごと拒否してよいか（今は範囲外の `!SETTING:BBS_PHOEBE:11` を普通の本文にする）。
  - 推奨：拒否する（D3）。
  - **暫定方針（2026-12-16、利用者）**：権限のある人の不正・未知の先頭 `!SETTING` は投稿ごと拒否する。
- Q4 権限の無い人のコマンド
  - 質問：今と同じく普通の本文にしてよいか。
  - 推奨：はい（D2）。
  - **暫定方針（2026-12-16、利用者）**：権限の無い人のコマンドは普通の本文として扱う。
- Q5 コマンドの文字列を本文に残すか
  - 質問：今と同じく dat に残してよいか。
  - 選択肢：(a) 残す、(b) 取り除く（コマンドだけの投稿は本文が空になる）。
  - 推奨：(a)。2ch 互換で、ほかの人が設定の変更に気づける。
  - **暫定方針（2026-12-16、利用者）**：成功したときもコマンドの文字列を dat に残す。`!バルサン` は廃止（普通の本文）。
- Q6 板ごとにスレ立て人のコマンドを止める設定
  - 質問：#16 の「板のポリシーの範囲で」をどう実現するか。
  - 選択肢：(a) 新しい設定は足さず、キーごとの向き（3.5）と、連投規制の免除を板に限ること（Q2）で実現する。止めたい板は既存の `BBS_DISABLE_NUSI` を使う、(b) 既定値にある `BBS_THREAD_SETTINGS` を板の切り替えに使う、(c) 新しいキーを足す。
  - 推奨：(a)。(b) は旧 3ch での意味を確かめられていない。(c) は #16 に無い仕様の追加になる。
  - (a) での各キーの扱い：`BBS_PHOEBE` は上げるだけ（Q13 で板より下がらない）、`BBS_FORCE_SAGE` は短くするだけ（Q7）、`BBS_LIVE` は入れるだけ（板やスレの実況をスレ立て人が外せない）。
  - **暫定方針（2026-12-16、利用者）**：キーごとの権限と変更の向きで実現し（(a)）、板の制約を弱めない。
- Q7 スレ立て人の `BBS_FORCE_SAGE`
  - 質問：スレ立て人は「短くするだけ」（板・スレの今の値以下）でよいか。値の範囲は 0〜9999999999（`SageRule` の既定値まで）でよいか。
  - 推奨：はい。延ばせると板の強制 sage を外せるため。
  - **暫定方針（2026-12-16、利用者）**：スレ立て人は短くするだけ、範囲は 0〜9999999999。板の強制条件を外せないことをテストで確かめる（7.1）。
  - **暫定方針（2026-12-23、利用者）**：保存済みの写しは互換のため残し、スレ立て人の比較とロックの中の `SageRule` の両方で、板とスレの有効な値の短いほうを使う。この投稿は板設定の写しで判定し、次の投稿で読み直す。今の厳密な境界とコマンドを当てる前のタイミングを保つ。1800 は何もしない、300 は有効な短縮、を次の返信と板の並びを含めてテストする。既存スレの振る舞いの変更を文書に書く（3.5、1.2、7.1）。
  - 確認（解釈。2026-12-22 時点。上の暫定方針で置き換え済み）：本書では「スレ立て人の操作で板の強制 sage より延ばせない」ことを確かめる。スレ立ての後に板の値を短くしたとき、書き写されたスレの値が効き続ける（板の新しい値が効かない）のは今と同じで、Q8 の暫定方針（書き写しを保つ）の結果として受け入れる。これも「板の強制条件の回避」に当たり、効く値を板とスレの短いほうにする（`BBS_PHOEBE` の Q13 と同じ考え方。既存スレの振る舞いが変わる）べきなら、指示してほしい。
- Q8 スレ立て時の書き写しとの関係
  - 質問：`BBS_LIVE`・`BBS_FORCE_SAGE` は今と同じくスレ立て時にスレ設定へ写るので、「写った値」と「スレ立て人が書いた値」を区別できない。本書では区別せず、写った値もスレ設定の値として扱う（板の値を後から変えても、既存スレのこの 2 キーは変わらない。今と同じ）。これでよいか。
  - 選択肢：(a) 今のまま、(b) この 2 キーの書き写しをやめる（板の変更が既存スレに効くようになるが、既存の振る舞いの変更）。
  - 推奨：(a)。書き写しの見直しは保存形式の再設計（#72）で扱う。設定を板の値に戻す `!reset` も P1 で扱う。
  - **暫定方針（2026-12-16、利用者）**：`BBS_LIVE`・`BBS_FORCE_SAGE` は今と同じくスレ立て時に書き写す（(a)）。#72 で設定の正本を変えるときは、人間の設計に従う。
  - 追記（2026-12-23 の暫定方針）：書き写しは保つが、`BBS_FORCE_SAGE` の効く値は板とスレの有効な値の短いほうにする（Q7）。そのため、板の値を短くすると既存スレにも効く。staff が後で（#112 の後）`Assign` で板より長い値を書いても、効く値は板の値を超えない。
- Q9 Web 版のボタン
  - 質問：ボタンは「Lv3以上限定」と「実況」の 2 つ、スレ立てフォームだけ、認証を有効にした環境だけでよいか。返信フォームに出すか。
  - 推奨：はい、返信フォームには出さない。island はスレ立て人かどうかを知らず、出すと使えない人にもボタンが見えるため。
  - **暫定方針（2026-12-16、利用者）**：ボタンはスレ立てフォームだけ。
- Q10 統合テストの基盤
  - 質問（2026-12-04 時点。暫定方針で置き換え済み）：#16 の完了条件は「workerd + Vitest」だが、#25 はまだ設計段階。
  - 選択肢：(a) 今の `node:test` + `unstable_dev()` で書き、#25 の移行に含める、(b) #25 の実装を待つ。
  - 推奨：(a)。#25 はアサーションを書き換えずに移す方針なので、後から移せる。
  - **暫定方針（2026-12-16、利用者）**：#25（PR #105）はマージ済み。統合テストは今の Vitest + workerd の基盤（`tests/integration/`）で書く。`node:test` で先に書いて移す手順は要らない。
- Q11 コマンドを書いた投稿そのものの判定
  - 質問：その投稿の受付・連投規制・sage は変更前の設定で判定してよいか。
  - 推奨：はい。今の PHOEBE と同じで、変更と受付の順序がロックの中で一定になる。sage はロックの中で、その時点の最新の設定（その投稿の変更を当てる前）から判定する（D10）。
  - **暫定方針（2026-12-16、利用者）**：投稿の受付・sage などはコマンドを当てる前の設定で判定し、変更と投稿を原子的に保存する。ただし、スレ立てで許された `BBS_SLIP`・`BBS_ASN_NICKNAMES` は >>1 の識別子に反映する（#74。3.4・3.5「>>1 の識別子」）。
- Q12 認証を有効にしていない環境
  - 質問：今と同じくコマンドを読まなくてよいか。
  - 推奨：はい。スレ立て人をアカウントで決められないため。
  - **暫定方針（2026-12-16、利用者）**：認証を有効にしていない環境ではコマンドを読まない。スレ立て人の権限は、新しい PHOEBE の安定した内部アカウントで決め、IP や公開 ID で代用しない。#112 の設計が決まったら確かめ直す（7.3 Q19）。
- Q13 `BBS_PHOEBE` の効く値（板とスレ）
  - 質問：今はスレ設定に値があれば板より優先するので、スレ立て人が 3 に上げた後に板を 5 に上げても、そのスレは 3 のまま（板の要求を下回る）。#16 の「スレ立て人に板の要求を下げさせない」をどう満たすか。
  - 選択肢：(a) スレと板の大きいほうを効かせる（staff もスレ設定では板より下げられない）、(b) 今のまま（スレが優先）で、既知の制限として残す、(c) だれが書いた値かを保存して、staff の値だけ優先する（保存形式の変更が要る）。
  - 推奨：(a)。保存形式を変えずに済み、板を上げればすべてのスレに効く。staff がスレだけを板より下げる運用は今の実装でも想定されていない（`docs/auth-phoebe-rate-limit-design.md` §4.4 を直す）。
  - 注意：D9（「Lv3以上限定」ボタンを `!SETTING:BBS_PHOEBE=3` にする）は (a) が前提。(b) を選ぶ場合は、staff がスレ立てでボタンを押すと板の要求を下回るので、ボタンの文字列か staff の向きを決め直す。
  - **暫定方針（2026-12-16、利用者）**：`BBS_PHOEBE` は板とスレの高いほうを効かせる（(a)）。
- Q14 コマンドが効いたことの通知
  - 質問：P0 では、変更が効いた・切り詰めた・飛ばしたことを投稿者に知らせない（書き込み完了の画面は今のまま）。通知は P1 の「公開してよいコマンド結果の通知」で扱ってよいか。
  - 推奨：はい。
  - **暫定方針（2026-12-16、利用者）**：効いた・切り詰めたことの通知は P1。
- Q15 `BBS_SLIP` を入れる時期
  - 質問：`BBS_SLIP` の値を読んで識別子の表示を変える処理は #74 で、まだ無い。本 Issue で先に `BBS_SLIP` を書けるようにすると、表示に効かない設定が保存されるだけになる（AGENTS.md の「使わないコードを書かない」）。
  - 選択肢：(a) 本 Issue の実装は 3 キーで先に進め、`BBS_SLIP` はレジストリへの 1 項目と `SlipMode` を #74 の実装と同じ PR で足す（本書の設計はそのまま使う）、(b) 本 Issue で先に足し、#74 まで表示には効かない、(c) #74 の実装を待ってから本 Issue をまとめて実装する。
  - 推奨：(a)。P0 の 3 キーを #74 の決定（未決事項が多い）で止めずに済み、`BBS_SLIP` は効く時点で入る。
  - 注意：(a) は、利用者の指示「BBS_SLIPも設定できるように」のうち、実際に書けるようになるのを #74 の実装まで遅らせる。設計は本書で決めるが、使えるようになる時期が遅れることを了承のうえで選んでほしい。すぐに書けるようにしたい場合は (b)。
  - **暫定方針（2026-12-16、利用者）**：`BBS_SLIP`・`BBS_ASN_NICKNAMES` は、#74 の描画が実際に扱う値だけをレジストリに載せ、効かない設定を作らない（(a) の考え方。3.5）。
- Q16 スレ立て人が選べる `BBS_SLIP`
  - 質問（2026-12-07 時点。下の暫定方針で置き換え済み。`vvvv`・`vvvvvv` はだれも書けず、空の値は staff の `Clear`）：スレ立て人は「スレ立てのときだけ」「`off`・`checked`・`vvv`・`vvvvv` だけ」でよいか。#74 の「許可する方式の集合」（板ごとの許可）が決まったら、それに合わせて直す前提。
  - 選択肢：(a) 上のとおり、(b) `off` も外す（識別子を出さないスレをスレ立て人が作れないようにする）、(c) 板ごとの許可の設定（キー名は #74 で決める）を待つ。
  - 推奨：(a)。#74 は `off` を「規制・認証は外さず、表示だけを隠す」としているので、スレの文化として選べてよい。ネットワーク情報を出す 2 方式だけを、明示的な権限が要るものとして staff に限る。
  - あわせて確認したいこと（#74 と関わるので、本書では決めない）：
    - staff がスレの途中で `vvvv`・`vvvvvv` に変えると、その後の投稿者は書き込む前に知らないままネットワーク情報が出る。#74 の「表示前に知らせる」は #74 の UI で扱い、それまでは staff の運用で避ける、でよいか。
    - スレの上書きを消して板の値に戻す書き方（`BBS_SLIP=` など）は本書では作らない（空は `InvalidValue`）。戻す操作は P1 の `!reset` か #74 で扱う、でよいか。
    - 既存の SETTING.TXT に `BBS_SLIP` があると、今のスレ立てでスレ設定へ書き写されている（今は読まれないので影響は無い）。#74 で表示に効くようになると、写った値がスレの上書きとして効く。#74 の実装のときに、写った値を無視するか確かめる、でよいか。
  - **暫定方針（2026-12-16、利用者）**：スレ立て人はスレ立てのときだけ、板が許す範囲の非開示の方式を選べる（新しい `SLIP=1` を含む。`off` などが板の必須の識別子を弱めるなら選べない）。staff は板の権限に従って変えられる。`vvvv`・`vvvvvv` は、開示の方針と事前の告知が決まるまでだれも設定できない。空の値でスレの上書きを消せるのは staff だけ。既存の書き写された値は #74 の移行と合わせて確かめる。`BBS_ASN_NICKNAMES` は、スレ立てのときのスレ立て人と権限のある staff だけが変えられ、不正な値は拒否する（3.5。未定の部分は Q18・Q19）。
- Q17 `BBS_SLIP` の Web 版のボタン
  - 質問：`BBS_SLIP` のボタンは出さない（方式が 6 つあり、#74 は表示前の確認を求めている）。選ぶ UI は #74 の UI と一緒に考える、でよいか。
  - 推奨：はい。
  - **暫定方針（2026-12-16、利用者）**：`BBS_SLIP` 専用の Web 版のボタンは後に回す。
- Q18 #74 の更新を待つ `BBS_SLIP` の部分
  - 質問：暫定方針 Q16 の「新しい `SLIP=1`」「板が許す範囲」「板の必須の識別子」は、#74（PR #121）の今の設計書にはまだ無い（#74 は新しい連合の識別子の方針に合わせて更新される）。本書では次の形で #74 に頼り、値や範囲を本書で作らない、でよいか。
    - 書ける値：#74 の `SlipMode` のうち、#74 の描画が扱うもの（`SlipMode.renderable` のような一覧。`SLIP=1` もそこに入るなら書ける）。それ以外はだれが書いても `InvalidValue`。
    - スレ立て人が選べる値：#74 が板設定から決める集合（`IdentifierPolicy.ownerSelectable(board)` のような関数。板の必須の識別子を弱める方式はここに入らない）。入らない値は `ForbiddenValue`。
    - 保存する値：検証・正規化したプールを設定に書く文字列にする関数（`AsnNicknamePool.encoded` のようなもの）。#74 の設計書の `AsnNicknamePool` にはまだ無いので、#74 に足してもらう。
  - 推奨：はい。#74 の設計が決まった時点で、その関数の名前と型を本書に合わせて直す。
  - 更新（2026-12-19）：#74 の設計書（PR #121、`5b1902f4`）では、書ける値は `1`・`off`・`checked`・`vvv`・`vvvvv`（`vvvv`・`vvvvvv` は `SlipMode` から外し、未対応として拒否）、ニックネームのコマンドの値はカンマの前後の空白も誤りにする厳しい検証（その純粋関数は #16 で繋ぐときに common に足す）になった。本書の許可値はこれに合わせる。一方で #74 の設計書は「板ごとに許す方式の集合は今は要らない」としており、PR #109 のレビューが求める「板が求める識別子をスレ立て人が弱められない」制約を決める関数はまだ無い。さらに 2026-12-19 の #74 のレビューで、表示形式・識別子の生成元・更新周期を分けて整理し直すことになった（`BBS_SLIP=2` と `BBS_ID`・`BBS_ID_RESET` のどちらで周期を扱うかも未定）。#16 の許可値と、#74 が決める「板が求める識別子」の判定・ニックネームの保存形式は、#74 の再設計が決まってから本書に合わせる。
  - 更新（2026-12-22、暫定方針）：`1` は #120・#74 で廃止になり（`vvv` に置き換え）、`2` も入れない。本書は新しい `1`・`2` を拒否する。識別子の設定を変えるコマンドは、#74 の方針（`BBS_ID`・`BBS_ID_RESET`・`BBS_SLIP` の分け方）が決まるまで止める（3.5）。止めている間に決めておくことは、バッチ全体と書き込みのロックの中の 2 回の組み合わせの検証（3.5）。共有する検証関数とニックネームの保存形式は、承認の前に #121 と揃える。
  - **暫定方針（2026-12-23、利用者）**：最初のレジストリは 3 キー（`BBS_PHOEBE`・`BBS_LIVE`・`BBS_FORCE_SAGE`）。識別子のコマンドは、#121 がスレの明示的な上書きを実際に読むようになってから足す。ニックネームは前後に空白の無い正規のカンマ区切りだけを受け付け（`赤座,歳納` は通り、`赤座, 歳納`・` 赤座` は `InvalidValue`）、保存した値を共有のパーサーにかけて同じ値に戻ることを確かめる（往復のテスト）。
- Q19 staff の「板の権限」と、スレ立て人を決めるアカウント
  - 質問：暫定方針 Q12・Q16 の「新しい PHOEBE の安定した内部アカウント」「板の権限に従う staff」は #112（人手対応）で設計中。本書では今の仕組み（スレ立て人は `ThreadOwner.ownedBy` の照合値、staff は全体の役割 admin・delete・regulate）のまま書き、#112 の設計が決まったら `isOwner` と staff の判定だけを差し替える、でよいか。本書から #112・#72 の人間の設計を変えることはしない。
  - 推奨：はい。判定はどちらも `CommandActor` を作る 1 か所にまとめてあるので、差し替えは `PostingService.threadCommands` の中で済む。
  - 更新（2026-12-19、PR #109 のレビューを受けて）：PHOEBE の設計（`feature/phoebe` の `docs/bd/PHOEBE.md`）では、Role を `account_roles.target_boards` で板ごとに限れる（NULL は全板）。今の全体の役割のまま staff のコマンドを入れると、対象外の板でも設定を変えられるので、本書は次のように直した。
    - staff の判定を `PostingAccount.staffOn(board)` にし、`staffElsewhere(board)` の人のコマンドは `OutOfBoardScope` で投稿ごと拒否する（3.5）。
    - スレ立て人の照合は内部アカウント（`Account.id`）を元にする。
  - 確認したいこと：
    - 板別の権限が入るまで、staff のコマンドをどう扱うか。選択肢：(a) 新しいキー（`BBS_LIVE`・`BBS_FORCE_SAGE`・識別子の 2 キー）の staff の操作は #112 の板別の権限の実装まで入れず、今もある staff の `BBS_PHOEBE` の変更だけを今の全体の役割で続ける（今の振る舞いを広げない）、(b) 新しいキーも今の全体の役割で入れる（レビューの懸念どおり対象外の板でも変えられる）、(c) staff のコマンドは #112 の実装まですべて止める（今の staff の `BBS_PHOEBE` の変更が使えなくなる）。推奨は (a)。
    - 権限外の板でのコマンドを `OutOfBoardScope` で拒否するのはレビューの指示に従ったもので、権限の無い一般の人のコマンドを普通の本文にする Q4 とは扱いが違う。staff の役割を持つ人には誤りを知らせるため、でよいか。
    - スレ主の照合値の元を `accountKey` から `Account.id` に変えると、保存済みのスレの `owner.account` と照合できなくなるおそれがある。切り替えと既存スレの扱い（移行か両方での照合か）は #112・#75 で決めてもらい、本書は `ThreadOwner.ownedBy` に渡す値を差し替えるだけにする、でよいか。
  - 暫定方針（2026-12-22、利用者）：(a) を採る。#112 まで staff の変更は今の `BBS_PHOEBE` の振る舞いだけにする（ほかのキーは `staffRule` を持たず、owner でない staff は `StaffUnavailable`）。役割ごとに `target_boards` に板がちょうど含まれるかで判定し、NULL は全板。権限外の特権の試みは明示的に拒否し（`OutOfBoardScope`・`StaffUnavailable`）、一般の人のコマンドは本文のまま。古いスレは `Account.id` への検証済みの対応があるときだけスレ立て人とし、無ければスレ立て人だけの変更を認めない（3.5「投稿者の判定」）。
  - **暫定方針（2026-12-23、利用者）**：対応の無い元のスレ立て人は一般の投稿者として扱い、本文のまま設定を変えない（身元を推測しない）。特権の試みへの staff の明示的な誤り（`OutOfBoardScope`・`StaffUnavailable`）は残す。
  - 確認（解釈。上の暫定方針で確定）：対応が無いスレでスレ立て人かもしれない人がコマンドを書いたとき、本書は拒否ではなく本文のまま（設定は変わらない）としている。拒否にすると、そのスレで先頭に `!SETTING:` を書いた一般の人まで拒否することになるため（「一般の人のコマンドは本文のまま」と合わせた）。明示的に拒否すべきなら指示してほしい。
7.4 特記事項

- 実装の順序（承認後）
  1. `common` の ADT・パーサー・レジストリ・判定・変更の適用と単体テスト。`PhoebeCommand` の各テストを移す。
  2. `PostingService`・`ThreadPosting`・`PostingCodec`・`Thread.addRes`・`PostingError`・`PostingText` の置き換えと、`PhoebeCommand`・`ThreadPhoebeRequest` の削除。
  3. `PostRateSettings` の `live`（Q2）と、`BBS_PHOEBE` の効く値（Q13）。結論によって変える。
  2a. 板別の権限（Q19）：最初の PR では `staffRule` を `BBS_PHOEBE` だけ `Some` にし、`StaffUnavailable` とその文言・テストを入れる（今の全体の役割のまま、今の振る舞いを広げない）。以下は #112 の後：`PostingAccount.staffOn`・`staffElsewhere`、`CommandActor.staffElsewhere`、`OutOfBoardScope` とその文言・テスト。#112 の Role の `target_boards` の実装の後に入れる。それまでは `staffElsewhere`・`OutOfBoardScope` は入れない。#112 の後に、ほかのキーの `staffRule` を `Some(Assign)` にし、古いスレの対応の照合を入れる。
  3a. 識別子のキー（`BBS_SLIP`・`BBS_ASN_NICKNAMES`、#74 の方針によっては `BBS_ID`・`BBS_ID_RESET`）。#74 の方針が決まるまで入れない（2026-12-22 の暫定方針）。入れるときは、バッチ全体の組み合わせの検証と、Thread DO のロックの中の再検証（板設定の写しを RPC で渡す。拒否コードと予約の取り消しを含む）も同じ PR に入れる。暫定方針 Q15 のとおり、次のすべてを #74 の描画と同じ PR で足し、本 Issue の最初の PR には入れない（使われない型・項目を残さないため）。`ChangeRule.Clear`・`SettingWrite.Remove`・`ThreadSettingsCodec.removed`・`clearable`・`identifierOverlay` と、コマンドの判定を識別子の描画より前に移すこともこの PR に含める：
     - 型：`ThreadSettingKey.Slip`・`AsnNicknames`、`ThreadSettingValue.Slip`・`Nicknames`（`SlipMode`・`AsnNicknamePool` は #74 の型）、`CommandActor.creating`、`OwnerPermission.creationOnly`・`allowed`（最初の PR では `OwnerPermission` を `rule` だけにするか、`Definition.owner` を `ChangeRule` にする）、`CommandRejection.CreationOnly`・`ForbiddenValue`
     - 処理：レジストリの `BBS_SLIP`・`BBS_ASN_NICKNAMES` の 2 項目、`PostingText` の 2 つの文言、`decodeSettings` の `clear` と `value` が undefined の扱い（`NotCopiedToThread` への追加は #74 の段階 1 が持つ）
     - `ThreadSettingChange.value` を `Option` にすること。最初の PR では `value: ThreadSettingValue`・`next: Option[ThreadSettingValue]` のままにし、`SettingWrite` を作らない
     - テスト：`ThreadCommandPolicySuite`・`ThreadSettingRegistrySuite` の `BBS_SLIP`・`BBS_ASN_NICKNAMES` の各ケース、`ThreadSuite`・`PostingCodecSuite` の `Clear`、`identifierOverlay`、統合テストの >>1
     - 最初の PR の数え方：キーは 3 つ、拒否の文言は 6 つ（`StaffUnavailable` を含む。識別子のキーと板別の権限を入れた後は 9 つ）
  4. `ThreadSettingRegistry.helpers`、`ThreadCommand.all` の削除、`PostingFormComponent` の既定値、SSR のテスト。
  5. 統合テスト。
  6. 利用者向けの文書 `docs/thread-commands.md`（正式な文法、権限、廃止した `!バルサン` と代わりの書き方、扱わない旧コマンド）を作り、`docs/auth-phoebe-rate-limit-design.md`（§3 の「`!バルサン` が L3 未満書き込み不可なので」の注記、§4.4、§8）を直す。
- 依存の追加は無い。
- `BBS_DISABLE_NUSI` と投稿者の Lv・役割は Thread DO で判定し直さない（今の PHOEBE と同じ）。読んでからロックまでの短い間に変わった場合は、変わる前の値で判定する。

設計からの差分（2026-12-26 の実装。どれも内部構造だけで、仕様・保存形式・文言・UI は設計どおり）

- `applyAll` は `ThreadSettingChange` ではなく `ThreadSettingsCodec.applied` に置いた。スレ設定の文字列の書き換えは `bbs` の `ThreadSettingsCodec` にあり、`common` からは参照できないため。1 つの変更の判定（`ThreadSettingChange.next`）は `common` のまま。
- `SageInput` は enum（`Raw` / `Judge`）ではなく case class にし、`ThreadPosting.sage` を `Option[SageInput]` にした。`Raw` は値を持たず、`None` と同じ意味になるため。
- `SageInput` に、投稿処理が決めた `unixtime` を入れた。3.4 の疑似コードは `unixtime` の出どころを書いていなかった。Thread DO の時計を使うと、ロックを待った時間だけ境界がずれるので、今と同じ受付時刻で判定する。
- `SageRule.sage` の引数を、設定全体から、板とスレから決まる `forceSage`（秒）と `live` に変えた。
- レジストリの `definitions: List` は、キーから規則を返す `definition(key)` にした。キーを足したときに規則の書き忘れがコンパイルで分かる。`OwnerPermission` は 7.4 の 3a のとおり作らず、`owner: ChangeRule` にした。
- `current` は作らなかった。比較に使うのは `effective` だけだったため。板とスレのどちらにも数の値が無いときの秒数は、無限大の代わりに `Long.MaxValue` で表す。
- `CommandDirective.Malformed` と `CommandRejection.Malformed` は元の語を持たない。文言に出さず、使う場所が無いため。
- RPC の `sage`（真偽）は廃止し、`SageInput` を新しい名前 `sageInput` で渡す。D5 は Worker と DO が同時に切り替わる前提だが、デプロイの直後は新旧の版が短時間混ざりうる。同じ名前でオブジェクトを渡すと、古い DO がすべての返信を sage とし、新しい DO が古い `sage: true` を例外にする。名前を分ければ、混ざっている間は sage が効かないだけで書き込みは通る。コマンド付きの投稿は、古い Worker と新しい DO なら内部エラー（何も保存しない。再送で直る）、新しい Worker と古い DO ならスレ設定だけが変わらない。
- `ThreadWriteResult.Written` に `sage` を足した（`ThreadAddResult.sage` を投稿処理に渡すため）。

実装進捗

- [x] 1. `common` の ADT・パーサー・レジストリ・判定と単体テスト
- [x] 2. 投稿処理・RPC・Thread DO・文言の置き換えと、`PhoebeCommand`・`ThreadPhoebeRequest` の削除
- [x] 2a. staff は `BBS_PHOEBE` だけ（`StaffUnavailable`）
- [x] 3. 連投規制の免除を板の `BBS_LIVE` だけにし、`BBS_PHOEBE` は板とスレの高いほうにする
- [x] 4. Web 版のボタンと SSR のテスト
- [x] 5. 統合テスト（`tests/integration/thread-commands.test.js`）
- [x] 6. `docs/thread-commands.md` と `docs/auth-phoebe-rate-limit-design.md`・`docs/post-rate-limit.md` の更新
- [ ] #112 の後：板別の staff の権限（`OutOfBoardScope`）、`Account.id` によるスレ立て人の照合
- [ ] #74（PR #121）の後：識別子のキー（3a）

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

- 2026-12-04 セルフレビュー（設計者）
  - P0 の 3 キーはスレ立て人と staff の両方が使えるので、「権限の無いキー」の拒否（`Forbidden`）と `ownerRule: Option` は使われない。AGENTS.md の「使わないコードを書かない」に従って外した。
  - `ChangeRule.Set` は Scala の `Set` と紛らわしいので `Assign` にした。
  - 1 投稿で読むコマンドの数に上限を置いた（D8）。
- 2026-12-04 AI レビュー（サブエージェント）
  1. 高：板の `BBS_PHOEBE` を後から上げても、スレの古い値が優先され、板の要求を下回る → 3.5「効く値」と Q13 を足した（大きいほうを効かせる案を推奨）。
  2. 高：「Lv3以上限定」ボタンの `!SETTING:BBS_PHOEBE=3` は、staff が押すと下げうる → ボタンを `!バルサン` にした（D9）。
  3. 中：互換が変わる例が範囲外の値だけでない → 1.2 に一覧を書き、6 章とテストに足した。
  4. 中：`ThreadCommand.all` をレジストリから作ると、初期化の循環と、判定のコードのブラウザへの混入が起きうる → `all` を削除し、サーバー側の `ThreadSettingRegistry.helpers` から渡す形にした。
  5. 中：スレ立て人が `BBS_LIVE` を外せるのは「板のポリシーの範囲」に合わない → スレ立て人は `Raise`（入れるだけ）にし、Q6 に書いた。
  6. 中：衝突の判定が切り詰めの前か後か、`Raise` と `Assign` の同じ値の組、owner かつ staff の扱いが無い → 3.5 の手順 2・4 に定め、テストに足した。
  7. 中：11 語目以降を本文にすると一部だけが効く → 上限を超えたら拒否（`TooMany`）にした（D8）。
  8. 低：`SettingSyntax` が使われない、`CommandAlias` の説明が型と合わない、`next` が拡張メソッド → `SettingSyntax` を外し、別名の展開を `ThreadSettingRegistry.expand` にし、`next` をケースクラスのメソッドにした。
  9. 低：staff がスレだけを実況にしても連投規制の免除がなくなる → Q2 に注意として書いた。
  10. 低：`BBS_FORCE_SAGE` の比較が `SageRule`（`parseInt`）と違う → 同じ読み方にし、`NaN` を無限大として比べると書いた。
  11. 低：権限のある人に、効いたかどうかが返らない → Q14 に書いた（P0 では通知しない）。
  12. 低：テストの不足（`BBS_DISABLE_NUSI` の判定し直し、キャップのスレ立て、保存済みの `BBS_LIVE=1` / `BBS_PHOEBE=03`、`%3D`）→ 7.1 に足した。`BBS_DISABLE_NUSI` を DO で判定し直さないことは 7.4 に書いた。
- 2026-12-06 AI レビュー（Codex CLI。IntelliJ inspect は文書のみの変更のため省略）
  1. 高：3.4・3.5・7.3 Q11：`sage` はロック外で確定する。返信 A が設定を読んだ後、返信 B が `BBS_FORCE_SAGE` を更新して先に保存すると、A は B の次のレスでも旧設定で保存される。→ Thread DO のロック内で最新設定から再判定し、その結果で dat を組み立てる。
  2. 中：3.5・7.3 Q13：`BBS_PHOEBE` の `Raise` 判定と受付判定で基準が異なる。板 5・スレ 2 で `!バルサン` を使うとスレに 3 が保存され、その場では効かず、後日板が 1 になると効き始める。→ `Raise` を変更前後の実効値で比較する。実効値が変わらない指定も保存する意図なら、挙動を明記してテストする。
  3. 中：2.3・3.2・5：RPC の検証条件に、同一キーの重複、キーと `rule` の組み合わせ、`board` の型が含まれていない。→ `decodeSettings` で配列と各フィールドの型、件数、キーの一意性、キーごとの許容 `rule` を検証し、`board` は文字列か省略とする。
  4. 中：2.1・3.2・3.3・7.1：`Assign` の「同じ値は変更なし」が、保存値と実効値のどちらとの比較か不明。スレにキーがなく板が `BBS_LIVE=checked` のとき、staff の `=checked` がスレに保存されるかで、後日の板設定変更への追従が変わる。→ `Assign` が明示的なスレ上書きを作るかを定義し、キー未保存・同じ値を保存済み・空文字を保存済みのケースをテストする。
  5. 中：2.4・7.2 D4：再送時の冪等性を保証しすぎている。値 3 を保存→別投稿で 5 に変更→最初の投稿の再送、で 3 に戻る。→ 「同じ指定を続けて適用した場合の性質」として記述する。途中に別の変更が入った再送も重複排除するなら、投稿 ID で判定する。
  6. 中：3.5・4.1–4.2：認証機能が有効だと、未ログインの利用者や `BBS_DISABLE_NUSI` 対象の非 staff にもボタンが出る。押しても設定は変わらず、コマンド文字列だけが dat に残る。→ SSR で投稿者と板の条件を判定し、使える利用者にだけボタンを渡す。
  7. 低：3.5・7.1：エラー優先順が曖昧（本文順か理由別優先順か）。→ どちらを採るか明記し、複数種のエラーが混在するテストで固定する。
- 2026-12-06 Codex レビューへの対応（夜間タスク）
  1. 高（sage）：採用。sage は Thread DO のロックの中で、保存済みの最新のスレ設定（その投稿の変更を当てる前）と確定したレス番号から判定し直す（1.1、3.2 `SageInput`、3.4、D10、Q11）。なお dat の mail 欄は今も空なので、sage が変えるのは dat ではなく Board DO の上げ下げとヘッドラインの更新だけ。
  2. 中（`Raise` の基準）：採用。`Raise` / `Lower` は変更前の効く値と比べる（3.5）。板 5・スレ 2 の `!バルサン` は何も保存しない。
  3. 中（RPC の検証）：採用。`decodeSettings` の条件に、型・件数・キーの重複・キーと `rule` の組み合わせ・`board` の型を足した（2.3）。
  4. 中（`Assign` の基準）：採用。`Assign` はスレ設定の保存値と比べ、キーが無ければ明示的な上書きを作る、と定めた（3.5）。テストを 7.1 に足した。
  5. 中（冪等性）：採用。「同じ変更を続けて当てた場合」の性質に書き直し、間に別の変更が入った送り直しで `Assign` が戻ることを明記した（2.4、D4）。投稿 ID による重複排除は #16 に無いので足さない。
  6. 中（ボタンの表示）：採用。ログイン中で板に `BBS_DISABLE_NUSI` が無いときだけ渡す（4.1）。SSR の `SessionView` には役割が無いので、staff かどうかでは出し分けない。
  7. 低（エラーの優先順）：採用。`TooMany` を先に、続けて本文の順に最初の誤りを返し、`Conflict` は最後、と定めた（3.5）。複数の誤りが混ざるテストを足した。
- 2026-12-07 利用者の指摘（PR #109 のコメント）への対応（夜間タスク）
  1. 「!バルサンは削除（SETTINGに統一）」：別名を廃止した。`CommandDirective.Alias`・`CommandAlias`・`ThreadSettingRegistry.expand` を設計から外し、`!バルサン` は普通の本文として扱う（1.1、1.2、3.5、D11）。「Lv3以上限定」ボタンは `!SETTING:BBS_PHOEBE=3` にし、staff が押しても板の要求を下回らない理由を D9 に書いた。
  2. 「BBS_SLIPも設定できるように」：`BBS_SLIP` をレジストリに足した。値は #74 の 6 方式。スレ立て人はスレ立てのときだけ、ネットワーク情報を出さない方式を選べ、staff はいつでもどの方式でも選べる（3.2、3.5、D12）。そのため `CommandActor.creating` と、拒否理由 `CreationOnly`・`ForbiddenValue` を足した。表示方式そのものは #74 で扱う。入れる時期・スレ立て人が選べる方式・ボタンは Q15〜Q17 で確認する。
- 2026-12-07 AI レビュー（サブエージェント。上の修正に対して）
  1. 中：Q15 (a) なら最初の PR で使われない型・文言が残る → 7.4 の 3a に、#74 の PR へ回すものをすべて書き、最初の PR の数（3 キー・5 文言）を書いた。
  2. 中：D9 は Q13 (a) が前提 → D9 と Q13 に前提と、(b) のときに決め直すことを書いた。
  3. 低：`current`・`effective` の `BBS_SLIP` での戻り値が決まっていない → `BBS_SLIP` では呼ばないと定めた（3.3）。
  4. 低：`BBS_SLIP` の不変条件をどこで守るかが無い → Worker の判定だけで守り、DO では判定し直さない理由を 2.4 に書いた。
  5. 低：staff による途中の変更と「表示前に知らせる」、板の値に戻す書き方、既存の書き写し → Q16 の確認事項に足した。
  6. 低：Q15 (a) は指示の一部を遅らせることを明記していない → Q15 に注意を書いた。
- 2026-12-16 利用者の暫定方針（PR #109 のコメント）への対応（夜間タスク）
  - 7.3 の Q1〜Q17 に暫定方針を書き、本文を合わせた。`design-approved` は未付与のまま。
  - `BBS_ASN_NICKNAMES` をキーに足し、`ChangeRule.Clear`（staff の空の値でスレの上書きを消す）と `ThreadSettingsCodec.removed` を足した（Q16）。`SlipMode`・`AsnNicknamePool` は #74（PR #121）の型を使い、本書の `SlipMode` の定義を外した。
  - `vvvv`・`vvvvvv` はレジストリに載せない（だれも書けない）。書ける値・スレ立て人が選べる範囲は #74 の関数に頼り、`SLIP=1`・板の許す範囲・必須の識別子は #74 の更新を待つ（Q18）。
  - スレ立てで書いた `BBS_SLIP`・`BBS_ASN_NICKNAMES` を >>1 に反映するため、コマンドの判定を識別子の描画より前に移し、`identifierOverlay` を足した（Q11、3.4）。
  - スレ立て人の権限と staff の板の権限は #112 の設計を待ち、今の仕組みのまま書いた（Q12・Q19）。#112・#72 の人間の設計は変えていない。
  - 統合テストは #25 でマージされた Vitest + workerd の基盤で書く（Q10）。develop を作業ブランチにマージし、#29（`!newthread`）との関係を 1.2 と 7.1 に書いた。
  - `BBS_FORCE_SAGE` で板の強制条件を外せないことのテストを足した（Q7）。
- 2026-12-16 AI レビュー（サブエージェント。暫定方針の反映に対して）
  1. 高：`identifierOverlay` を混ぜた `settings` に重ねていたが、#74 の `makeShikibetsu` はスレだけの `context.threadSettings`（スレ立てでは空）を読むので効かない → `threadSettings` に重ね、戻す処理を外した。`Clear` は重ねないと書き、重ねた識別子がスレ主の照合値・連投規制へ渡るのは意図どおりと 3.4 に書いた。
  2. 高：7.1 のテストが古い Q16 のまま → `vvvv`・`vvvvvv` はだれにも `InvalidValue`、`ForbiddenValue` は板が許さない方式と owner の空、に直した。
  3. 中：5 章・`ForbiddenValue` の説明・2.4 の不変条件に古い Q16 の記述 → 直した。
  4. 中：空の値が `InvalidValue` に先に当たり、`Clear` を表せない → 判定順に「`clearable` で空」を `InvalidValue` の前に足した。`AsnNicknamePool.parse` の結果の読み方を `parseValue` に書いた。
  5. 中：`decodeSettings` が `clear` と value の無い項目を拒否してしまう → `clear` の条件を分けて書いた。
  6. 中：1.1 の対象外に `BBS_ASN_NICKNAMES` が残っていた → 直した。
  7. 中：7.4 の 3a の漏れ → `BBS_ASN_NICKNAMES` の項目、`value: Option`（最初の PR では使わない）、`decodeSettings` の `clear`、`Clear` のテストを足した。`NotCopiedToThread` への追加は #74 の段階 1 が持つので本書から外した。
  8. 低：D8 のキーの数、1.1 の「スレ立てのときだけ」に `BBS_ASN_NICKNAMES`、`pool.encoded` が #74 に無いこと（Q18 に足した）、古い Q10・Q16 の質問に「置き換え済み」と書いた。
  9. 低：Q7 の「板の強制条件」の解釈（スレ立て後に板を短くした場合）を Q7 に確認として書いた。
- 2026-12-19 詳細設計レビュー（保留。利用者、PR #109、対象 `3791cd18`）
  - 指摘：板が求める識別子をスレ立て人が弱められないこと、staff の操作を対象の板に限れることが未確定。今の全体の役割のままでは、対象外の板でも設定を変えられるおそれがある。#74 の許可値・ニックネームの保存形式を揃え、#112 の内部アカウントによるスレ立て人の判定と板別の権限を反映してから再レビューする。必須の識別子を外す変更と権限外の板での変更を拒否し、投稿も設定も保存されないことをテストに含める。
  - 対応（夜間タスク）：
    - #112 の人間の設計（`feature/phoebe` の `docs/bd/PHOEBE.md`）の `account_roles.target_boards` に合わせ、staff の判定を `staffOn(board)` にした。ほかの板だけの staff のコマンドは `OutOfBoardScope` で拒否する。スレ立て人の照合は内部アカウントを元にすると書いた（3.2・3.5・Q19）。
    - 板が求める識別子を弱めるスレ立て人の指定を `ForbiddenValue` で拒否すると書いた（3.5）。判定の関数は #74 の再設計を待つ（Q18）。
    - 要求された 2 つの拒否で、投稿も設定も保存されないことの統合テストと単体テストを 7.1 に足した。
    - #74 の最新の設計書の許可値（`1`・`off`・`checked`・`vvv`・`vvvvv`）とニックネームの厳しい検証に合わせると Q18 に書いた。#74 は 2026-12-19 のレビューで再設計になったので、「板が求める識別子」の判定と保存形式は #74 が決まってから合わせる。
    - #112・#72 の人間の設計は変えていない。再レビューは #74 と #112 の設計が揃ってからになるので、それまで本書は保留のまま。
- 2026-12-22 詳細設計レビュー（保留。利用者、PR #109、対象 `105ada88e5`）
  - 指摘：許可値に、#120 の最新の決定で廃止された `1` が残っている。#121 に ID の表示・周期・末尾の最終の規則が無い。1 つのキーの変更でも必須の識別子を弱めうるので、バッチ全体を当てた後の組み合わせを検証し、書き込みのロックの中でも検証し直す。暫定方針（`1`・`2` の拒否、識別子のコマンドを止める、staff は `BBS_PHOEBE` だけ、`target_boards` のちょうどの一致、権限外の明示的な拒否、一般の人は本文のまま、古いスレは `Account.id` への検証済みの対応が無ければスレ立て人だけの変更を認めない）。混ざったバッチ・名前が重なる板・古いスレのスレ立て人・板の方針の並行した変更のテスト、部分的な書き込みと予約が無いこと、両方の文字コードで同じ拒否、共有する検証関数とニックネームの保存形式を #121 と揃えること。
  - 対応（夜間タスク）：
    - 識別子のキーをレジストリから外し、権限のある人の指定は `UnknownSetting` で拒否すると書いた。`1`・`2` はだれも書けない（3.5、Q18）。
    - 識別子のキーを入れるときの検証を、バッチ全体の組み合わせと、Thread DO のロックの中の再検証（板設定の写しを RPC で渡す）の 2 回にした。板の方針はロックの中で読まず、読んだ時点の写しで判定すると明記した（3.5）。
    - staff の規則を `Option` にし、`BBS_PHOEBE` だけに持たせた。owner でない staff のほかのキーは `StaffUnavailable` で拒否する（3.2・3.5・7.4）。
    - `target_boards` は、staff の権限を与える役割ごとに、カンマ区切りの項目とちょうど同じかで判定すると書いた（3.5）。
    - 古いスレのスレ立て人は、`Account.id` への検証済みの対応があるときだけとし、無ければスレ立て人として扱わない（本文のまま）と書いた（3.5、Q19）。
    - 求められたテストを 7.1 に足した。
    - 共有する検証関数・ニックネームの保存形式・ID の表示と周期の規則は #121 の確定を待つ。#112・#72 の人間の設計は変えていない。
- 2026-12-22 AI レビュー（サブエージェント。上の反映に対して）
  1. 高：3.5 の「キーそのものを使えない拒否は作らない」が `StaffUnavailable` と矛盾、「staff でないスレ立て人」の言い方が owner かつ staff の場合と合わない → 文を消し、「スレ立て人の規則で判定する人」の言い方にした。
  2. 高：判定順の 2b と 2a の並び、`StaffUnavailable` とほかの誤りの順が決まっていない → 番号を振り直し、語ごとの順に `StaffUnavailable` を `UnknownSetting` の後に入れ、例を書いた。
  3. 中：7.4 の最初の PR の文言の数が古い → 6 つ（全部で 9 つ）に直した。
  4. 中：名前が重なる板と古いスレのスレ立て人のテストは #112 の後の PR → そう書いた。
  5. 中：`target_boards` の空白の読み方は本書で決めていない → テストから外し、#112 の決定に従うと書いた。
  6. 中：5 章に権限外の特権の試みが無い → 足した。判定順の参照も直した。
  7. 低：1.1 の識別子のキーの時期 → #74 の方針の後と書いた。
  8. 低：2.3 と 2.4 の staff の向き → `staffRule` が Some のとき、staff の `BBS_PHOEBE` と直した。
  9. 低：単体テストに `StaffUnavailable` と owner かつ staff の場合 → 足した。
  10. 低：対応が無いスレのコマンドを本文のままにする解釈 → Q19 に確認として書いた。
  11. 低：`StaffUnavailable` の文言 → 自然な日本語に直した。
- 2026-12-23 詳細設計の再レビュー（保留。利用者、PR #109、対象 `a57ad8e9fe`）
  - 指摘（ブロッキング）：書き写した値の規則が板の上限と矛盾する。スレに 3600 が写り、板が 600 に短くなると、`Lower` が 3600 と比べるので、スレ立て人は 1800 を書けてしまい、板の上限を超える。7.1 のテストも古い値を保つ形で、Q7 と食い違う。PR の要約が 7.4 と合っていない（SLIP と staff の自由な書き込みのまま）。
  - 対応（夜間タスク）：
    - `BBS_FORCE_SAGE` の効く値を、板とスレの有効な値の短いほうにし、スレ立て人の比較とロックの中の sage の判定の両方で使うと書いた。書き写した値は残す。境界とタイミングは変えない（3.2 `SageInput`、3.3 `effective`、3.5）。既存スレの振る舞いの変更を 1.2 に書いた。
    - 7.1 のテストを 1800（何もしない）と 300（短縮）、その後の返信の sage と板の並び、数にならない値の場合に直した。
    - 判定順の手順 2 を、owner かつ staff の人の規則は手順 4 のキーごとの判定に従う、と直した。
    - Q7・Q18・Q19 に暫定方針を書いた。最初のレジストリは 3 キー、ニックネームの正規の書き方と往復のテスト。
    - PR の要約を 7.4 に合わせて書き直した。
    - 混ざったバッチの取り消しと、板別の役割のテストは残した。
- 2026-12-24 詳細設計の再レビュー（利用者、PR #109、対象 `05eb77554f`）
  - 結果：7.4 の最初の P0 の範囲について承認（コメント）。前回のブロッキング（`BBS_FORCE_SAGE`）は解消。暫定方針（最初のレジストリは 3 キー、連投規制の免除は板だけ、staff は今の PHOEBE の権限だけ、対応の無いスレ立て人は普通の本文、`!バルサン` の廃止が古い別名のチェックリストに優先）を確認。板別の権限と身元の移行は #112、識別子のコマンドは #121 がスレの明示的な上書きを読んでから。どちらもこの承認では有効にしない。
  - 残りの確認：7.1 に `key + 秒数` と等しい場合とその前後 1 秒（`BBS_LIVE` 無効・メール欄の sage 無し）を含める、ロックの中の結果が Board DO の並びとヘッドラインの更新の両方に使われることを確かめる、UTF-8・Shift_JIS の混ざったバッチの取り消しのテストを残す。
  - 対応（夜間タスク）：7.1 の `BBS_FORCE_SAGE` のテストを、3 点の境界とヘッドラインの更新を含む形に直した。混ざったバッチのテストは残してある。実装は Issue に `design-approved` が付いてから始める。
- 2026-12-26 実装の AI レビュー（サブエージェント、対象 `e3cde14`）
  1. 中：デプロイの直後に Worker と Thread DO の版が混ざると、`sage` の形の変更で sage の返信が失敗するか、すべての返信が sage になる → 項目名を `sageInput` に分けた（7.4 の差分）。
  2. 低：吸い込んだ投稿がスレ設定を変えないことのテストが無い → 足した。
  3. 低：同じ `put` での保存と保存の失敗を、テストが実際には確かめていない → `put` のキーと、`put` の失敗を確かめるテストを足した。
  4. 低：拒否した返信を規制の回数に数えないことを、統合テストが確かめていない → 返信のケースを足した。
  5. 低：キャップで立てたスレでは返信でコマンドを使えないことが利用者向けの文書に無い → 書いた。
  6. 低：`docs/claude-handoff.md` が古い動作を今の動作として書いている → #16 で変わったと注記した。

- 2026-12-26 実装の Codex レビュー（対象 `25c95df776`。IntelliJ inspect は未実施、下記）
  - 実施範囲：Codex CLI は実施。IntelliJ inspect は IDE の起動時にディレクトリロックのエラー（`DirectoryLock` / `.port` へのアクセス失敗）で動かず、スキップした。このため PR は `codex-review` ラベルを残し、次回に再レビューする。ビルドとテストは実行していない。
  - 総評：High は 0 件。権限判定（`ThreadCommandPolicy` の拒否順）、ロック内の sage 判定、`put` での原子的な保存、既存スレの弱い設定の扱いに問題は見つからなかった。Medium 2 件・Low 2 件。
  1. 中：新 Worker から旧 Thread DO へ投稿すると設定変更が黙って失われる（`PostingCodec.scala` 20, 35 行付近、本書 7.4）。旧 DO は `commands.phoebe` と `sage` を読むが、新 Worker は `commands.settings` と `sageInput` を送る。混在中はコマンド付き投稿が成功しても設定が保存されず、メール欄の sage や強制 sage が効かず、`BBS_PHOEBE` の引き上げも反映されない。本書の既知の制約として認識済みだが、投稿規制の変更が通知なしに失われる点は影響がある。推奨：RPC の移行を 2 段階にする（先に DO が両方の形を読めるようにしてから Worker を切り替える）か、混在中も従来の項目を併記する。受容する場合は、デプロイ手順に DO を先に出すことを明記する。
  2. 中：旧 DO の戻り値に `sage` が無いのに必須の `Boolean` として読む（`Bindings.scala` 78 行、`ThreadRepository.scala` 37 行）。旧 DO は `{count, swallowed, observed}` を返す。Scala.js の型契約を満たさない値が渡り、保存後の戻り値の処理で失敗すると、再投稿による重複が起きうる。推奨：境界の型を `js.UndefOr[Boolean]` にして `getOrElse(false)` で補い、旧形式の戻り値を使うテストを足す。
  3. 低：偽値（`false`、`0`、`""`）を省略として受理する（`PostingCodec.scala` 60, 67 行）。`truth(...)` で判定しているため、不正な値が拒否されず `Nil` や `None` になる。3.3 の「`commands` が不正なら例外」と厳密には一致しない。今の正規のエンコーダーからは出ないので影響は小さい。推奨：`null`・`undefined` だけを省略とするか、偽値を省略として扱うと本書に書く。
  4. 低：既存スレの弱い `BBS_PHOEBE` を確かめる統合テストが偽陽性になりうる（`tests/integration/thread-commands.test.js` 209–212 行）。スレ立て人の `!SETTING:BBS_PHOEBE=1` の投稿の成功と、保存された値が `1` であることを確かめずに板を `5` にしている。コマンドが適用されていなくても、板の `5` による拒否でテストが通る。推奨：板の変更の前に、投稿の成功と `setting('cmdrace', key, 'BBS_PHOEBE')` が `['1']` であることを確かめる。
  - 確認済みで問題なし：P0 の 3 キーだけが公開されていること、一般投稿者のコマンドが無視されること、staff 単独は `BBS_PHOEBE` だけであること、拒否順（権限 → 件数 → 本文順 → 重複）、`Raise`/`Lower` が実効値・`Assign` が保存値と比べること、`DurableLock.serialized` の中での再確認・sage 判定・保存、板の設定だけが `BBS_LIVE` の規制免除を持つこと。
