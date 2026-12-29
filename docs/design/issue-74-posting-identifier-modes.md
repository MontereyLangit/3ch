詳細設計書：投稿識別子（名前欄のスリップ・ID 欄・末尾）と板・スレごとの AS ニックネーム

- 設計者：Claude（夜間タスク）
- 関連Issue：#74（本 Issue）。関係するもの：#16（スレコマンドと `!SETTING`。PR #109）、#58（スレタイの作成者表示 ID。PR #120）、#114（信頼済み OAuth で端末情報を取らない）、#112・#75（PHOEBE・認証とアカウントの再設計。人間が設計）、#72（次世代ストレージ。人手対応専用）、#11（ActivityPub）
- 関連する機能要件・外部設計：
  - #74 本文「Requirements」「Architecture」「Identifier display modes (updated design)」
  - #74 のコメント「別案: 旧3chと同じくID末尾につける案」（2026-12-17 作成、2026-12-19 編集。以下「#74 別案」）
  - PR #121 の利用者の方針：2026-12-16 の暫定方針、2026-12-19 と 2026-12-22 の詳細設計レビュー（いずれも保留）。以下「12/22 暫定決定」は 2026-12-22 のレビューの Provisional decisions を指す
  - PR #120（#58）の利用者の指示（2026-12-22：`BBS_SLIP=1` を `vvv` に置き換える、スレタイの `[UUUUUUAR ★]`、認証のみは 9 桁）と、#58 のレビュー（2026-12-22）
  - PHOEBE の設計（PR #112 のブランチの `docs/bd/PHOEBE.md`）
  - [auth-phoebe-rate-limit-design.md](../auth-phoebe-rate-limit-design.md) §5・§8、[トリップ・ID廃止とスレ主表示.md](../トリップ・ID廃止とスレ主表示.md)、[post-rate-limit.md](../post-rate-limit.md)

> **状態（2026-12-25）：オプトインの設計として承認（PR #121 の 2026-12-25 のレビュー、Issue に `design-approved`）。** 既定の切替は別の PR。書き写されたスレ設定の読み出しは本番の棚卸しまで待つ。#120 の実装の依存は解けていない。以下は承認前の経緯： 12/22 暫定決定に合わせて全体を書き直した（旧版の 3 つの表と `BBS_SLIP=1` の設計は削除）。2026-12-23・12-24 の再レビューの暫定決定で Q32〜Q54 の方向が決まった。残る確認事項は Q55。`design-approved` が付くまで実装しない。全板の既定の切替は独立した PR にする。

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - 投稿者の公開識別子を、3 つの設定で別々に決める（12/22 暫定決定「Separate BBS_ID visibility, BBS_ID_RESET for the pseudonymous core and BBS_SLIP for nickname/suffix」）。

    | 設定 | 責務 | 決める部品 |
    | --- | --- | --- |
    | `BBS_SLIP` | 名前欄のスリップと、ID の末尾 | 名前欄の `(…)`（表示名・印・16 桁スリップ）と、末尾 `A`・`R` の有無と桁数 |
    | `BBS_ID` | ID 欄を出すか | ID 欄の `ID:` とコア |
    | `BBS_ID_RESET` | コアの更新周期 | コア（仮名の中心部分）の周期 |

  - 名前欄のスリップ・ID 欄・末尾は、#74 別案の「旧3chと同じくID末尾につける」形にする。例：名前欄 `(ﾜｯﾁｮｲWW)`、ID 欄 `ID:xxxxxxxxAR`。
  - `BBS_SLIP=1` は新しく書けない（廃止）。`2` は足さない。過去の dat はそのまま（12/22 暫定決定）。
  - `vvvv`・`vvvvvv` は未公開のまま（2026-12-16 暫定方針 Q1）。
- 部品の定義
  - 表示名：`vvv` と `vvvvv` で出す。明示したプールが無ければ `ﾜｯﾁｮｲ`（2026-12-16 の決定）。`BBS_ASN_NICKNAMES` を明示した板・スレでは、AS から選んだニックネーム（3.5）。組み込みのプールは持たない（Q50）。
  - 印：`W`（専ブラ）・`WW`（スマートフォンの専ブラ）。表示だけで、規制・認証に使わない。
  - 16 桁スリップ：`RR-DDDDDDDDDDDDDDDL`（県 2 文字、端末 5 軸 × 3 文字、Lv 1 文字。今の `phoebe` 書式の後半と同じ算出）。公開アカウント以外の投稿者の名前欄に出す（#74 別案「認証のみ: (ﾜｯﾁｮｲWW H5-ab8cd3e2a9c90ae*)」、PHOEBE の設計「username を持たない利用者は従来の 16 桁識別子」）。「16 桁」がこの形を指すかは Q33。
  - コア：ID 欄の仮名の中心。生成元（下の表）から作る英数字。長さは Q34（推奨 8 文字）。
  - 末尾：`A`（AS から）と `R`（地域から）。`checked` は 1 桁、`vvv` 以上は 2 桁（#74 別案「末尾はcheckedで1桁、verbose以上で2桁」）。板ごと・日本時間の暦月ごとに変わる（12/22 暫定決定「board-scoped monthly A/R with a documented JST boundary」）。
- 投稿者の分類と表示（単一の表。`BBS_SLIP=vvv`・`BBS_ID=on` の板の例。ほかの組み合わせは下の補足）

  | 投稿者 | コアの生成元 | 名前欄 | ID 欄 | #58 のスレタイ（作成者のとき） |
  | --- | --- | --- | --- | --- |
  | 公開アカウント・仮名で投稿 | `username`（#112。それまでは Q40） | `(ﾜｯﾁｮｲWW)` | `ID:xxxxxxxxAR` | `[xxxxxxxxAR ★]`（コア＋末尾。Q42） |
  | 公開アカウント・公開で投稿 | なし（ハンドルを出す） | `(ﾜｯﾁｮｲWW)` | `ID:@username`（他サーバーの利用者は `@username@domain`）。投稿ごとの明示的な同意があるときだけ。末尾は区切りの記号を挟んで付ける（この板のハンドルは `ID:@MontereyLangit-h8`。他サーバーのハンドルの区切りは Q55）。内部と連合では、ハンドルと末尾を別の値として持つ。名前欄の `(@ユーザーID)` と二重に出さない（Q35・Q54） | 付けない（Q42） |
  | 認証のみ | `aid`（内部の認証主体キー。公開しない） | `(ﾜｯﾁｮｲWW RR-DDDDDDDDDDDDDDDL)` | `ID:xxxxxxxxAR` | #58 が定める 9 桁（Q33・Q42） |
  | Client-ID（#112 で導入） | なし | 認証のみと同じ | `ID:???AR`（Q37） | 付けない（末尾だけの行。#120 の優先順位） |
  | 未認証 | なし | 認証のみと同じ | `ID:???AR`（Q37） | 付けない（末尾だけの行。#120 の優先順位） |
  | キャップ | なし | `★`（今と同じ） | 出さない | 付けない |

  - #58 の列：隠す・ハンドルだけ・末尾だけの場合（PR #120 の T2・T3・T8）は 9 桁の後退より優先し、スレタイの印を付けない（#120 の合意した優先順位）。だから `ID:???AR` だけを出す Client-ID・未認証の投稿には付けない。9 桁は、合意した従来の識別子の元が使え、許される場合だけ #58 が作る。#112 で案に出ている staff の★は、作成者の印とは別のものとして扱う。
  - 「公開アカウント」は、`username` を持ち、公開の投稿者として投稿する意思を明示した利用者（12/22 の #58 レビュー「explicitly public posting identity with a username, independent of OAuth provider trust」）。OAuth のプロバイダーの信頼度とは関係しない。仮名で投稿するか公開で投稿するかの切替は Q35。
  - 生のアカウント ID・`aid`・`username` から作った値は、HMAC を通したものだけを出す（12/22 暫定決定「Keep raw account IDs private」）。公開で投稿する `@username` は本人が公開を選んだ値なので除く。
  - 信頼済み OAuth の経路では端末情報を取らない（#114）。端末ハッシュが無い投稿者の 16 桁スリップは、今と同じく UA 解析で埋める（新しく端末情報を集めない）。
- 補足：設定の組み合わせ
  - `BBS_ID=off`：ID 欄のコアを出さない。末尾だけを出す（#74 別案「SLIPと末尾のみ出すことも可能」）。出し方は Q37（推奨 `ID:???AR`）。
  - `BBS_SLIP=off`：名前欄のスリップも末尾も出さない。ID 欄は `BBS_ID` に従い `ID:xxxxxxxx`（#74 別案「逆も可能」）。
  - `BBS_SLIP=checked`：末尾は AS と地域をまとめた 1 文字。名前欄のスリップは出さない（Q38・Q39）。
  - `BBS_SLIP=vvvvv`：名前欄は `(ニックネーム[印] aarr-dddd)`（#74 の表の短縮 ID。端末の分け方は 2026-12-16 暫定方針 Q10）、末尾 2 桁。
  - `BBS_ID=off` かつ `BBS_SLIP=off`：何も出さない。
  - `BBS_SLIP` が無い板（既定の切替前）：今の `BBS_ID_SHIKIBETSU`（従来の方式）のまま。ID 欄も出さない（今と同じ）。
- 更新周期
  - コア：`BBS_ID_RESET` 秒ごと。日本時間 1970-01-01 0 時を起点に区切る（今の `DateSalt.window` と同じ形）。
  - 実効の周期 = max(板の `BBS_ID_RESET`, スレの `BBS_ID_RESET`, 連合する板なら 604800)。保存済みのスレの値が短くても、解決のときに板の値・7 日まで延ばす（12/22 暫定決定「Apply the seven-day federation minimum to the anonymous core, including stored overrides」）。
    - ただし、スレの値を読む処理は Q43 が決まるまで入れない。それまでは板の値だけで解決するので、この規則は設計として決め、スレの値を読む実装と同時に入れる。
    - 「連合する板」の判定は #11 で決まる。それまでは 7 日の下限を判定する入力が無いので、コードに入れず、`docs/posting-identifier.md` と #11 に規則として残す（使う所の無い引数を作らない）。
  - 末尾 `A`・`R`：日本時間の暦月（毎月 1 日 0:00 JST に切り替わる）。`BBS_ID_RESET` に関わらない。
  - 表示名（ニックネーム）・16 桁スリップ・短縮 ID：日本時間の日替わり（今の識別子と同じ）（2026-12-23 暫定決定 Q46）。
  - 末尾 `A`・`R` は物理板ごと（12/22 暫定決定）。コアも物理板ごとで、`BBS_ID_GROUP` に従わない（2026-12-23 暫定決定 Q45）。
- 業務ルール
  - 板の必須条件をスレ設定で弱めない（12/22 暫定決定「Neither staff nor owners should silently bypass a mandatory board minimum」）：
    - スレの `BBS_ID_RESET` は板の値より短くできない。連合する板では 7 日より短くできない。スレ立て人も staff も同じ。
    - 板が `BBS_ID=on` なら、スレで `off` にできない。スレ立て人も staff も同じ。
    - 書くとき（管理画面・#16 のコマンド）は誤りにし、解決のとき（投稿）は弱める値を無いものとして板の値を使う（解決のときの判定は、スレの値を読む実装（Q43 の後）と同時に入れる）。
    - スレの `BBS_SLIP` は、板が承認した方式で、必須の部品を保つものにだけ変えられる（2026-12-23 暫定決定。承認の書き方は Q49）。末尾の桁数が同じでも、開示が同じとはみなさない。
    - コアの生成元はスレの設定で変えられない（投稿者の分類だけで決まる）。
  - `BBS_SLIP`・`BBS_ASN_NICKNAMES` はスレごとに変えてよい（#16 の権限の範囲。スレ立て人はスレ立てのときだけ）。ただし `vvvv`・`vvvvvv`・`1`・`2` は誰も書けない。
  - 保存済みの不正な設定は、その段を無いものとして次の段に下がり、投稿は失敗させない。管理画面とコマンドでは誤りにする（管理画面は書き換えたキーだけを見る。旧 Q20）。
  - プールの検証：半角カンマ区切り、トリム・重複除去、最大 256 件・16 文字、安全な JIS X 0208（CP932 拡張を除く）と ASCII 英数字。制御文字・区切り・HTML のメタ文字、`★`・`☆`・`◆`・`◇` は不正（2026-12-16 暫定方針 Q6）。
  - 鍵：秘密値から目的別に導いた HMAC の鍵。秘密値が無ければ新しい部品を作らない（公開の値・生の値で代わりに作らない）。
  - 識別子は投稿時に描画して dat に保存し、後から書き換えない。
  - 連投規制の `shiki` は表示から分け、移行前は従来の `checked` と同じ値を使う（2026-12-16 暫定方針 Q11）。新しい部品を規制・認証の入力にしない。
  - スレ主の照合（`(主)`）も表示から分ける（2026-12-23 再レビュー）。今は `ThreadOwner(ip, shikibetsu, account)` の `shikibetsu` に名前欄の識別子をそのまま入れ、空でない項目が 1 つでも一致すれば `(主)` を付けている。`BBS_SLIP` の板で表示の文字列を入れると、別人が同じ `ﾜｯﾁｮｲW` などで一致してしまう。
    - 利用者の指示（2026-12-23）：「主表示については内部の aid を使う形にする（非認証はセッションで識別。aid を非認証でも発行するならそちらで）。現行仕様は認証の無い時期に決めた暫定仕様だった」。
    - 認証済みの投稿者：スレ主の照合は、記録の `account`（`SHA-256(accountKey + ":" + saltHash)`。今もスレ立てで保存している）の一致だけで行う。IP・識別子（表示の文字列も従来の方式の識別子も）は照合に使わない。新しい部品は照合に使わない。
    - 認証していない投稿者（2026-12-24 暫定決定 Q52）：未認証のセッションか aid ができるまでは、スレ立てのとき（>>1）の `(主)` だけを、今の付けない条件（`!no`・`BBS_DISABLE_NUSI`）に従って付ける。未認証の返信はスレ主と一致しない。IP・`PON` の Cookie からスレ主を推しはからない。#112 でセッションによる照合ができても、それは表示だけに使い、スレ立て人の権限には使わない。移行した過去のスレ主に権限を与えるには、確かめたアカウントとの対応が要る。
    - 既存のスレ主の記録はそのまま使う。認証済みの人が立てたスレは記録の `account` で照合できる。
    - 適用する範囲：全板（2026-12-24 暫定決定 Q53。スレ主表示の仕様（[トリップ・ID廃止とスレ主表示.md](../トリップ・ID廃止とスレ主表示.md) §2.4）を改訂する）。
    - 入れる順序：アカウントだけの照合は、新しい表示（`BBS_SLIP`）より前か同時に入れる。新しい表示を先に入れると、今の `markNusi` が `context.shikibetsu`（表示の文字列）を `ThreadOwner` に入れているので、別人に `(主)` が付きうる。従来の方式の識別子は、連投規制の入力にだけ使う。
    - スレ立て人だけに許すコマンドの認可は、今と同じくアカウントの照合（`ownedBy`）だけで行う。
- 入出力
  - 入力：AS・地域、端末の 5 軸（16 桁スリップと短縮 ID だけで使う）、Lv、認証の状態と内部の識別情報（`aid`。#112 の後は `username`）、専ブラか・UA 解析の端末種別、板 ID、投稿時刻、板とスレの設定、秘密値 `salt`。
  - 出力：dat 第 1 フィールド（名前欄）の ` </b>(スリップ)<b>` と、ID 欄。ID 欄の置き場所は Q32 で、推奨は第 3 フィールド（日付欄）の末尾の ` ID:…`。dat の 5 フィールドと区切りは変えない。
- 制約事項
  - 新しい保存先・保存形式は作らない。#112・#72 の DB の変更と、連合の標準の確定・実装はしない。
  - 他のサーバーには描画した識別子だけを渡す（#74 別案「連合時IDをidentiferとして扱う」）。生の内部 ID・ネットワーク属性は渡さない。配送そのものは #11。
  - Client-ID 認証・`username`・公開で投稿する切替は今のコードに無い（#112）。それらの行は #112 の実装まで現れない。
- 対象範囲
  - 対象：3 つの設定の解決、名前欄のスリップ・ID 欄・末尾の描画（`off`・`checked`・`vvv`・`vvvvv`）、`BBS_ASN_NICKNAMES`、鍵付き派生、板の必須条件の制約、管理画面の検証、スレ立て時の書き写しの除外、ドキュメント（`docs/posting-identifier.md`）、テスト。
  - 対象外：全板の既定の切替（独立した PR）、`vvvv`・`vvvvvv`、警告ユーザーの専用の名前（旧 Q28。別に設計）、#58 のスレタイの実装（PR #120）、#16 のコマンドの実装（PR #109）、連合の判定と配送（#11）、#112 の認証の追加。

1.2 既存実装

- `bbs/.../service/posting/PostingService.scala`
  - `makeShikibetsu`：`BBS_ID_SHIKIBETSU`（既定 `checked`）で名前欄の識別子を作る。キャップは `★`。
  - `identifierAxes`：端末の 5 軸（認証済で端末ハッシュがあればそれ、無ければ UA 解析表）。
  - `threadSettings`：返信では `context.settings = 板設定.merged(スレ設定)`。
  - `postRateCheck`：`BBS_ID_SHIKIBETSU=checked` なら名前欄の識別子を `shiki` に使う。
- dat の日付欄：[トリップ・ID廃止とスレ主表示.md](../トリップ・ID廃止とスレ主表示.md) で ` ID:xxxxxxxx` を廃止し、日付だけになっている。`BBS_ID` を読む処理は無い（既存のスナップショットに `BBS_ID = off` の板がある）。
- `bbs/.../handler/AdminHandler.scala`：板の SETTING.TXT の保存で `validateCreationSettings` を呼ぶ。識別子の検証は無い。
- `common/.../domain/identity/`：`ShikibetsuMode`・`ShikibetsuSeeds`・`ShikibetsuFormat`（`checked`・`phoebe`・`levelMark`）・`IdentifierAxes`・`DateSalt.window`。
- `common/.../domain/posting/PostForm.isMonazilla`、`bbs/.../domain/posting/UserAgentTable.profile`、`bbs/util/SjisEncoding`（CP932 の表）。
- `bbs/.../service/posting/ports/Hasher`：`sha1Base64`・`sha256Hex`。HMAC は無い。
- `PostingAccount.user`：`accountKey`（`aid`）・`displayId`（公開のユーザー ID）。`username`・Client-ID・公開で投稿する切替は無い。
- `PostRateSettings.NotCopiedToThread`：スレ立て時に板設定をスレ設定へ書き写すときの除外キー。
- 既存機能への影響：`BBS_SLIP` の無い板は何も変わらない（名前欄・日付欄・規制とも）。`BBS_SLIP` を書いた板だけ名前欄の識別子が変わり、`BBS_ID=on` なら ID 欄が出る（Q32）。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

- 取得：板設定（R2 の `<板>/SETTING.TXT`）とスレ設定（Thread DO）から `BBS_SLIP`・`BBS_ID`・`BBS_ID_RESET`・`BBS_ASN_NICKNAMES`。スレの値の読み出しは、本番の SETTING.TXT とスレ設定の確認（Q43）が済むまで入れない。UA 解析表・認証の結果は既存のまま。
- 書き込み：名前欄と ID 欄は既存の dat の 1 行として Thread DO の `addRes` で書く。識別子だけの保存はしない。管理画面の SETTING.TXT の保存は既存のまま（検証が増える）。
- スレ立て時の書き写し：`BBS_SLIP`・`BBS_ID`・`BBS_ASN_NICKNAMES` を `NotCopiedToThread` に足す。`BBS_ID_RESET` は今は書き写されている（従来の方式の日付窓）。足すと従来の方式の既存スレの動きも変わるので、Q43 で確認する。

2.2 データ型

新しい保存型は無い。設定値の検証で `<`・`>`・`=`・改行を入れないので、スレ設定の保存形式（`キー=値<>`）と衝突しない。

2.3 インターフェース

```scala
trait Hasher {
  // 既存の sha1Base64・sha256Hex はそのまま

  /** HMAC-SHA-256 の 16 進。key は秘密値から導いた鍵で、ログや応答に出さない */
  def hmacSha256Hex(key: String, message: String): Future[String]
}
```

- 鍵：派生する部品（明示したプールのニックネーム、16 桁スリップ、短縮 ID、末尾、コア）を 1 つでも出す投稿でだけ、1 回 `slipKey = hmacSha256Hex(saltHash, "3ch-slip-key/2")` を求める。`BBS_SLIP=off` かつ `BBS_ID=off` の板など、派生する部品が無い投稿では求めない（秘密値が無くても投稿できる）。派生する部品が要るのに生の `salt` が空・空白だけなら、求めずに描画を失敗にする（5 章）。
- 失敗は Future の失敗（想定外の障害）。

2.4 データ整合性

- 識別子は Worker で投稿前に描画し、`addRes` で dat と一緒に書く。スレの設定の変更と並行した 1 件が古い設定で描画されても、規制に使わないので害は小さい（ロックの中で描画し直さない）。
- 不変条件：dat に書いた識別子は書き換えない。どの部品も生の AS・地域・IP・`aid`・`username` を含まない（公開で投稿する `@username` を除く）。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | レイヤー |
| --- | --- | --- |
| `common/.../domain/identity/SlipMode` | `BBS_SLIP` の語（`off`・`checked`・`vvv`・`vvvvv`）と、未公開・廃止の語 | common/domain |
| `common/.../domain/identity/IdentifierPolicy` | 板とスレの 4 つの設定から実効値を決める。板の必須条件を守る | common/domain |
| `common/.../domain/identity/IdentifierSettingsCheck` | 管理画面・コマンドで書く値の検証 | common/domain |
| `common/.../domain/identity/AsnNicknamePool` | プールの解析・既定・選択 | common/domain |
| `common/.../domain/identity/IdentifierPeriod` | 日・暦月・`BBS_ID_RESET` の窓 | common/domain |
| `common/.../domain/identity/IdentifierDerivation` | HMAC のメッセージ（ドメイン分離）と、ハッシュから添字・文字への変換 | common/domain |
| `common/.../domain/identity/PublicIdentifierFormat` | 名前欄のスリップ・ID 欄・末尾の組み立て | common/domain |
| `bbs/.../service/posting/PublicIdentifierRenderer` | 派生値をハッシュで求めて組み立てる | bbs/service |
| `PostingService` | 投稿者の分類、従来の方式との振り分け、名前欄と日付欄への付加、規制用の値 | bbs/service |
| `AdminHandler` | 検証の誤りを文にして保存を拒否する | bbs/handler |

3.2 データ型

```scala
package io._3ch.common.domain.identity

/** BBS_SLIP の公開済みの語。強さの順序は持たない */
enum SlipMode(val value: String) {
  case Off extends SlipMode("off")
  case Checked extends SlipMode("checked")
  case Vvv extends SlipMode("vvv")
  case Vvvvv extends SlipMode("vvvvv")

  /** 末尾の桁数。off は 0、checked は 1、vvv 以上は 2 */
  def suffixLength: Int
}

object SlipMode {
  def parse(value: String): Option[SlipMode]

  /** 書けない語。誤りの文を分けるためだけに使う */
  val Unreleased: Set[String] = Set("vvvv", "vvvvvv")
  val Retired: Set[String] = Set("1", "2")
}

/** 実効の設定 */
final case class IdentifierPolicy(
    scheme: IdentifierScheme,
    idVisible: Boolean,
    resetSeconds: Long,
    nicknames: NicknameSource
)

enum IdentifierScheme {
  /** BBS_SLIP が無い板。今の BBS_ID_SHIKIBETSU */
  case Legacy(mode: ShikibetsuMode)
  case Slip(mode: SlipMode)
}

enum NicknameSource {
  case Explicit(pool: AsnNicknamePool)
  case Default
}

/** 投稿者の分類。公開アカウント・Client-ID は #112 で足す（今のコードに無い状態の case は作らない） */
enum PosterIdentity {
  /** ログイン済み。core はコアの生成元（今は aid） */
  case Account(core: String)
  case Anonymous
}

/** 描画の入力 */
final case class IdentifierSubject(
    asn: String,
    region: String,
    axes: IdentifierAxes,
    lv: Int,
    poster: PosterIdentity,
    marker: ClientMarkerInput
)

final case class ClientMarkerInput(monazilla: Boolean, smartphone: Boolean)

/** 描画の結果。slip は名前欄の括弧の中身（空なら括弧を付けない）、id は ID 欄（None なら付けない） */
final case class PublicIdentifier(slip: String, id: Option[String])

/** 期間。code をメッセージに入れ、日・月・窓の番号が同じでも別の値にする */
enum IdentifierPeriod(val code: String) {
  case Day(index: Long) extends IdentifierPeriod("d")
  case Month(index: Long) extends IdentifierPeriod("m")
  case Reset(index: Long, seconds: Long) extends IdentifierPeriod("r" + seconds)
}

enum IdentifierSettingError {
  case UnknownSlip(value: String)
  case UnreleasedSlip(value: String)
  case RetiredSlip(value: String)
  case InvalidId(value: String)
  case InvalidReset(value: String)
  case InvalidNicknames(reason: NicknamePoolError)
}
```

- `PosterIdentity` の公開アカウントの 2 つの投稿の仕方と Client-ID は、#112 で `username`・公開の切替・Client-ID が入るときに case を足す。今は使う所が無いので作らない。それまで、ログイン済みは全員「認証のみ」の行で描画する（Q40）。
- メッセージに入れる属性名：`nickname`・`region`・`axis-E`〜`axis-X`・`compact-*`・`core`・`suffix-a`・`suffix-r`。
- `AsnNicknamePool`・`NicknamePoolError` は旧版の 3.2・3.3 と同じ（`parse(raw, jisX0208)`・`pick(index)`）。組み込みの `Default` のプールは作らない（Q50）。

3.3 インターフェース

```scala
object IdentifierPolicy {
  /**
   * 板とスレの設定から実効値を決める。スレの値は板の必須条件を弱めない範囲だけ使う。
   * thread は Q43 が決まるまで空を渡す。連合の 7 日の下限は #11 で判定の入力ができてから足す
   */
  def resolve(board: BbsSettings, thread: BbsSettings, jisX0208: Int => Boolean): IdentifierPolicy
}

object IdentifierSettingsCheck {
  /** 管理画面：前の SETTING.TXT と比べ、書き換えたキーだけを検証する */
  def checkBoard(previous: BbsSettings, next: BbsSettings, jisX0208: Int => Boolean): Either[IdentifierSettingError, Unit]
}

object IdentifierPeriod {
  def dayOf(unixtime: Long): IdentifierPeriod.Day

  /** 日本時間の暦月。年 × 12 ＋ (月 − 1) */
  def monthOf(unixtime: Long): IdentifierPeriod.Month

  /** floor((unixtime + 32400) / seconds) */
  def resetOf(unixtime: Long, seconds: Long): IdentifierPeriod.Reset
}

object IdentifierDerivation {
  /** "3ch-slip/2|" + attribute + "|" + board + "|" + period.code + ":" + index + "|" + value.length + ":" + value */
  def message(attribute: String, board: BoardId, period: IdentifierPeriod, value: String): String
  def index(hex: String): Long
  def base62(hex: String, n: Int): String
  def base64(hex: String, n: Int): String
}

object PublicIdentifierFormat {
  val DefaultName: String = "ﾜｯﾁｮｲ"
  def marker(input: ClientMarkerInput): String

  /** 16 桁スリップ RR-DDDDDDDDDDDDDDDL */
  def sixteen(region: String, axes: Seq[String], lv: Int): String

  /** ID 欄。core が None なら ???（Q37） */
  def id(core: Option[String], suffix: String): String
}
```

```scala
package io._3ch.bbs.service.posting

/** 鍵の要る描画。方式は policy.scheme の Slip から取る（Slip で派生する部品があるときだけ呼ぶ） */
final class PublicIdentifierRenderer(hasher: Hasher, key: String) {
  def render(policy: IdentifierPolicy, board: BoardId, unixtime: Long, subject: IdentifierSubject)
      : Future[PublicIdentifier]
}

/** 鍵の要らない描画（common の純粋関数）。派生する部品が 1 つも無いときの結果。両方 off なら PublicIdentifier("", None)、ID だけ出してコアが無いなら ID:??? */
object PublicIdentifierPlan {
  /** 派生する部品が要るなら None。要らなければ鍵なしで決まる結果 */
  def keyless(policy: IdentifierPolicy, poster: PosterIdentity): Option[PublicIdentifier]
}
```

- #16 のコマンドで「スレの値が板の必須条件を弱めないか」を見る関数と、その誤り（`WeakerThanBoard` など）は、#16 の実装で繋ぐときに足す（今は使う所が無いので作らない）。
- Scala 3 の注意：`dayOf` などの戻り値を `IdentifierPeriod.Day` にするには `new IdentifierPeriod.Day(...)` で作る（enum の `apply` は親の型に広がる）。`suffixLength` は `match` で実装する。

3.4 関数の組み合わせ

```scala
// PostingService（抜粋）
val policy = IdentifierPolicy.resolve(board.settings, BbsSettings.empty /* Q43 まで */, Sjis.isJisX0208)
policy.scheme match {
  case IdentifierScheme.Legacy(mode) => // 今の makeShikibetsu のまま。日付欄も今のまま
  case IdentifierScheme.Slip(mode) =>
    for {
      identifier <- PublicIdentifierPlan.keyless(policy, poster) match {
        case Some(fixed) => Future.successful(fixed)          // 鍵なしの分岐。秘密値が無くても通る
        case None        => slipKey().flatMap(key => renderer(key).render(policy, board.id, unixtime, subject)) // salt が空・HMAC の失敗なら失敗
      }
      axes <- if (needsAxes(mode, poster)) identifierAxes(account, request) else Future.successful(IdentifierAxes(Map.empty))
      identifier <- renderer(key).render(policy, board.id, unixtime, subject)
    } yield context.copy(
      form = context.form.copy(name = withSlip(context.form.name, suffix, identifier.slip)),
      dateId = identifier.id,         // 日付欄の末尾に " " + id を付ける（Q32）
      moderationShikibetsu = legacyChecked // 規制用。従来の checked の値（表示しない）
    )
}

// PublicIdentifierRenderer.render（vvv の例）
val name   = nickname(policy)  // Explicit ならニックネーム（日替わり）、Default なら ﾜｯﾁｮｲ
val mark   = PublicIdentifierFormat.marker(subject.marker)
val slip   = s"$name$mark ${sixteen}" // 公開アカウントの行は #112 で s"$name$mark" にする
val suffix = suffixA + suffixR // 暦月・板、各 1 文字。checked は 1 桁（Q38）、off は空
val core   = subject.poster match {
  case PosterIdentity.Account(c) if policy.idVisible =>
    Some(base62(hmac("core", resetOf(unixtime, policy.resetSeconds), c), coreLength))
  case _ => None
}
val id     = if (!policy.idVisible && suffix.isEmpty) None else Some(PublicIdentifierFormat.id(core, suffix))
```

- `needsAxes`：16 桁スリップか短縮 ID を出すときだけ 5 軸を求める。#114 の経路では端末ハッシュが無いので、UA 解析だけになる。
- `context.dateId`：`PostingContext` に足す。日付欄を組み立てる既存の処理で、日付の後に付ける。
- ハッシュの回数（`vvv`・認証のみ）：ニックネーム 0〜1、16 桁スリップ 6、末尾 2、コア 1。今の `phoebe`（7 回）と同程度。連投規制の入力のための従来の方式の識別子（`checked` なら 4 回）は別に要る。
- 失敗したときの影響：識別子の描画は、連投規制の判定と記録・Thread DO への書き込み（`updateThread`）より前の段にある。描画が失敗すると投稿はそこで止まり、規制の記録・スレ立て規制の記録・`addRes` は行われない（予約や記録が残らない）。
- `PublicIdentifierPlan.keyless`：明示したプールのニックネーム・16 桁スリップ・短縮 ID・末尾・コアのどれも出さないとき、鍵なしの結果を返す。
- `markNusi`：照合を `ThreadOwner.matches`（空でない項目のどれか）から、アカウントの一致（`ownedBy` と同じ）に変える。全板。未認証は >>1 だけ（1.1）。新しい表示より前か同時に入れる。

3.5 業務ルール

- 解決
  - `BBS_SLIP`：スレ → 板。空・知らない語・未公開・廃止の語は無いものとして次へ。どちらも無ければ `Legacy`（既定の切替前）。
  - `BBS_ID`：`on`・`off`（Q41）。キーと値はトリムして読む。板が `on` ならスレの `off` は無視する。どちらも無ければ Q41 の既定。
  - `BBS_ID_RESET`：正の整数の秒。範囲は Q44。実効値は max(板, スレ, 連合なら 604800)。板の値が無ければ今の既定 86400。
  - `BBS_ASN_NICKNAMES`：スレ → 板。どちらも無い・不正なら `NicknameSource.Default`（表示名は `ﾜｯﾁｮｲ`。組み込みのプールは持たない。Q50）。
- コア：`base62(HMAC(slipKey, message("core", board, Reset(index, seconds), source)), 長さ)`。
- 末尾：`A` = `base62(HMAC(slipKey, message("suffix-a", board, Month, asn)), 1)`、`R` = 同じ形で `"suffix-r"` と地域。
- 表示名・16 桁スリップ・短縮 ID：日替わり。ニックネームは AS の HMAC の 48 bit を件数で割った余り、5 軸は軸ごとの HMAC の 3 文字（欠損は `000`）、県は 2 文字、Lv は `levelMark`。
- 暦月の境界：日本時間の毎月 1 日 0:00:00。`monthOf` は `unixtime + 32400` を日の番号にしてから、グレゴリオ暦の計算で年と月を求める（`java.time` を使わない純粋関数）。
- コアが無いとき（`BBS_ID=off` で末尾だけ出す、ログインしていない投稿者）：ID 欄は `ID:???` ＋末尾（Q37）。
- 名前欄：`slip` が空でなければ ` </b>(slip)<b>`。`(@ユーザーID)`・`(主)` は今と同じ順で付ける。
- 日付欄：`id` があれば日付の後に半角空白と `id`（Q32）。

# 4. UI・画面項目

4.1 UI

- 投稿の画面：構成は変えない。名前欄の識別子と、日付欄の ID（Q32 で日付欄にする場合）が出る。Web 版も dat の値をそのまま描画するので、Web と dat で同じ文字列になる。
- 管理画面：板の SETTING.TXT の保存で、識別子の設定の誤りを既存の誤りの表示で出す。

4.2 画面項目

管理画面の誤りの文（案。実装で調整する）

- `UnknownSlip`：「BBS_SLIP の値が正しくありません。off・checked・vvv・vvvvv のどれかを書いてください。」
- `UnreleasedSlip`：「BBS_SLIP の vvvv・vvvvvv はまだ使えません。」
- `RetiredSlip`：「BBS_SLIP の 1・2 は使えません。vvv を使ってください。」
- `InvalidId`：「BBS_ID は on か off を書いてください。」
- `InvalidReset`：「BBS_ID_RESET は秒数で書いてください（範囲は Q44 で決める）。」
- `InvalidNicknames`：「BBS_ASN_NICKNAMES が正しくありません。」に理由を足す。

4.3 イベント・操作

板設定の保存（既存の操作）で `IdentifierSettingsCheck.checkBoard` を呼び、誤りがあれば保存しない。

4.4 画面状態

該当なし（新しい画面状態は無い）。

# 5. 異常系

- 保存済みの設定の誤り（4 つのキー）：その段を無いものとして次へ。投稿は続け、通知しない。
- 保存済みのスレの値が板の必須条件を弱める：その値を無視して板の値を使う。
- 管理画面での誤り：保存しない。4.2 の文を出す。
- 秘密値が無い：派生する部品が要る投稿だけを失敗にする（想定外の障害の応答。秘密値の中身はログに出さない）。鍵なしの分岐（両方 off、コアの無い `ID:???` だけ）は通る。従来の方式の板は今のまま。既定の切替の後は全板に効くので、切替の PR で `salt` を必須として起動確認に入れる。
- HMAC の失敗：投稿を失敗にする（書き込み前）。
- AS・地域の欠け：今の既定値（`0000`・`catv?`）で作る。該当する投稿者は、同じ板・同じ月に同じ末尾になる。
- 端末情報の欠け：16 桁スリップの軸を `000` にする（今と同じ）。新しく端末情報を取りには行かない（#114）。
- UA 解析表が無い：スマートフォンと判定できないので印は `W`。

# 6. 非機能要件

- 性能：HMAC は 1 投稿で 10 回程度。R2・DO の追加の読み出しは無い（管理画面の保存で前の SETTING.TXT を 1 回読む）。
- 可用性：保存済みの不正な設定で投稿を止めない。
- セキュリティ：目的別の鍵（`saltHash` をキャップなどで使う既存の用途とは、鍵の導出のラベル `3ch-slip-key/2` で分ける）と、属性・板・期間ごとのドメイン分離。
- 残る結び付き：末尾 `A`・`R` は板・月ごとに AS・地域の組を表すので、ある投稿の AS・地域が分かると、同じ板・同じ月の同じ末尾の投稿が同じ組だと分かる（#74 別案の「匿名化した県名表示」の性質）。`docs/posting-identifier.md` に書く。生の内部 ID を出さない。コアは `BBS_ID_RESET` の周期の間だけ同じで、周期をまたいで突き合わせられない。連合する板では 7 日以上続く。印は表示だけ。
- 互換性：dat の 5 フィールドは変えない。日付欄に ` ID:…` を戻すと、専ブラの ID 抽出がそのまま使える（Q32）。`BBS_SLIP` の無い板は何も変わらない。
- 保守性：規則は common の純粋関数に置く。
- 運用：秘密値が無いときの失敗をログに残す。
- アクセシビリティ・リソース：該当なし（画面の構造を変えない。追加の保存も無い）。

# 7. その他

7.1 テスト観点

- 暦月の境界：日本時間の 1 月 31 日 23:59:59 と 2 月 1 日 0:00:00、うるう年の 2 月 29 日、12 月から 1 月への年またぎで、末尾が変わり、コアは変わらない（`BBS_ID_RESET` が長いとき）。
- `BBS_ID_RESET` の境界：周期の前後でコアが変わる。
- Q43 の後（スレの値を読む実装と同時に）：保存済みのスレの値が板より短くても板の値になる。板が `on` ならスレの `off` は無視される。#11 の後：連合する板で 7 日より短い値が 7 日になる。
- 板の分離：同じ投稿者の板 A と板 B のメッセージが違う（板 ID が入る）。
- ID を出さない板：`BBS_ID=off` で `ID:???AR`（Q37）、`BBS_SLIP=off` で末尾が無い、両方 off で何も付かない。
- 従来の設定：`BBS_SLIP` の無い板で、名前欄・日付欄・既存の golden・スナップショットの識別子の部分がバイト単位で変わらない。ただし Q53 により、従来の方式の板の新しい返信でも、IP だけで一致していた `(主)` は付かなくなる（意図した変更。過去の dat はそのまま）。共有 IP のフィクスチャ（同じ IP・別アカウント、同じ IP・未認証）で、`(主)` が付かないことを確かめる。`BBS_ID_SHIKIBETSU` の各値。保存済みの `BBS_SLIP=1`・`2` が無視され、Q48 の結論の方式で描画される。過去の dat（どの方式で書かれたものも）を読み直しても変わらない。
- データの欠け：AS・地域が無い、端末ハッシュが無い（#114 の経路を含む）、UA 解析表が無い、秘密値が無い（派生する部品が要る投稿は失敗し、鍵なしの分岐と従来の板は通る）。
- Web と dat の一致：同じ投稿の名前欄・日付欄が、Web 版の表示と dat（Shift_JIS）で一致する。`ﾜｯﾁｮｲ`・`W`・`WW`・ニックネームが数値文字参照にならない。
- 規制の入力が変わらない：連投規制の `shiki`・スレ立て規制・BAN・認証の入力が、`BBS_SLIP` の有無で同じ。
- スレ主の照合：表示が同じ（`ﾜｯﾁｮｲW`）別のアカウントの 2 人で、`(主)` が付かない。同じ IP の別アカウントでも付かない。スレ主のアカウントなら、IP やニックネームの一覧が変わっても付く。既存の記録（`account` あり）のスレで付く。未認証の人が立てたスレ・未認証の返信は Q52 の結論どおり。スレ立て人だけのコマンドがアカウントの一致だけで認可される。
- 鍵：`BBS_SLIP=off` かつ `BBS_ID=off` の板で、秘密値が無くても投稿できる。派生する部品が要る板で、HMAC が失敗したら Thread DO の `addRes` を呼ばない（書き込み前に失敗する）。
- 派生の入力と固定値：固定の Hasher で、各部品のメッセージの板・月の番号・窓の番号・値が期待どおりで、決めた入力から期待した出力（固定値）になる。末尾やニックネームのような短い値は、板・期間が違っても偶然一致しうるので、テストは「出力が違う」ではなく「メッセージが違う」で確かめる。
- `BBS_SLIP` を初めて書く板の短い `BBS_ID_RESET`（Q51）：管理画面の誤り、解決のときの丸め、従来の識別子と連投規制の入力が生の値を使い続けること。
- 鍵なし・鍵ありの両方：両方 off の板で秘密値が無くても投稿でき、派生する部品が要る板で秘密値が無い・HMAC が失敗すると、連投規制の記録・スレ立て規制の記録・`addRes` が 1 つも残らない。
- 公開のハンドル（Q54・Q55）：この板のハンドル `ID:@username-h8`、`checked` の 1 文字、`BBS_SLIP=off`（末尾なし）、他サーバーのハンドルで `-` を含むドメイン（`@user@my-host.example`）でも区切りが一意に読める、同じアカウントが公開・非公開を切り替えても末尾が同じ。
- #58 の列：Client-ID・未認証の `ID:???AR` だけの投稿でスレタイの印が付かない。
- 過去ログの目次：`PostingService.updateSubback` は `context.shikibetsu` を `ArchiveIndexText.threadIndex` に渡し、目次に書いている。この欄には公開の値（名前欄に出した識別子）だけを入れ、規制用の値 `moderationShikibetsu` は入れない。両方 off の出力と末尾だけの出力で、目次に `moderationShikibetsu` が出ないことを確かめる。
- 他サーバーのハンドル：`checked`（`ID:@user@my-host.example/h`）・`vvv`（`/h8`）・`off`（区切りも末尾も無し）を、Web 版と Shift_JIS の dat の両方で確かめる。
- 投稿者の分類：ログイン済み（`aid` のコア）、未ログイン（`ID:???`）、キャップ（`★`、ID なし）。公開アカウントと Client-ID は #112 の実装のときに足す。
- 純粋関数の単体テスト：`SlipMode`、`IdentifierPolicy`（必須条件の各規則）、`IdentifierSettingsCheck`、`IdentifierPeriod`（日・月・窓。`dayOf` が `DateSalt.window(_, "86400")` と一致する）、`IdentifierDerivation`（ドメイン分離、非 ASCII の値の長さの前置）、`AsnNicknamePool`、`PublicIdentifierFormat`。
- `Hasher.hmacSha256Hex` が RFC 4231 の既知の値と一致する（workerd）。
- 管理画面：書き換えた不正なキーだけが拒否され、保存済みの値を変えない保存は通る。

7.2 設計上の判断

- D1 3 つの設定に責務を分ける：12/22 暫定決定どおり。`BBS_SLIP` で周期を決める案（旧 Q22 の `=2`）は採らない。
- D2 末尾を暦月にし、`BBS_ID_RESET` から切り離す：#74 別案の「匿名化した県名表示的なイメージ」で、日替わりより長く、コアとは別の周期にする。
- D3 板の必須条件は、書くときと解決のときの両方で守る：保存済みの値で弱まらないようにするため（12/22 暫定決定「including stored overrides」）。解決のときの判定は、スレの値を読む実装（Q43 の後）と同時に入れる。
- D4 公開アカウント・Client-ID の case を今は作らない：`username`・Client-ID が今のコードに無く、使う所の無い型になるため（AGENTS.md の未使用コードの規則）。設計の表には行として残す。
- D5 鍵とメッセージの版を `/2` にする：旧版（`/1`）とメッセージの形が違うので版で分ける。旧版は実装されていないので互換の問題は無い。
- D6 規制の入力は表示から分ける：旧版の D6 と同じ。
- D7 スレ主の照合を内部の aid にする（利用者の指示 2026-12-23）：表示の部品は別人でも一致しうる（既定の `ﾜｯﾁｮｲ` と印）。IP・識別子による一致は、認証の無い時期の暫定の仕様だった。

7.3 未決事項・確認事項

旧版の Q1〜Q31 の扱いは 7.4 の表にまとめた。残る確認事項：

- 2026-12-23 の再レビュー（保留）の暫定決定で、Q32〜Q48 の方向が決まった。最終確定は人間のレビューで行う。
  - Q32：ID 欄は、`BBS_SLIP` を書いた板（オプトインした板）で dat の日付欄に出す。
  - Q33：`vvv` の 16 桁スリップは `RR-` ＋端末 5 軸＋Lv の形。
  - Q34：コアは 8 文字。
  - Q35：公開のハンドル（`ID:@username`）は、投稿ごとの明示的な同意があるときだけ出す。名前欄の `(@ユーザーID)` と二重に出さない。従来の方式の板の `!id` は今のまま。
  - Q36（2026-12-23 の利用者のコメントで変更）：公開のハンドルの投稿にも末尾を付ける。公開と非公開を切り替えた自演を防ぐ面があり、末尾の範囲（AS・地域の組）は広いので許容する。`username` の長さが決まっていないので、区切りの記号を挟む（推奨は `ID:@MontereyLangit-h8`。形は Q54）。連合で配送するときは、末尾を別の形で載せる必要がある（#11 で扱う）。
  - Q37：末尾だけ出せるときは `ID:???` ＋末尾。
  - Q38・Q39：`checked` は AS と地域をまとめた 1 文字の末尾で、名前欄のスリップは出さない。
  - Q40：#112 まではログイン済みを「認証のみ」として描画する。
  - Q41：コア（`BBS_ID`）の既定は `off`。既定の切替は別に行う。
  - Q42：#58 に渡すのは、実際に ID 欄に出た仮名のコア＋末尾だけ（★の付く場合）。
  - Q43：書き写された値は、本番の設定の棚卸しまで読まない。
  - Q44：`BBS_ID_RESET` は 86400〜2678400 秒。連合する板では 7 日の下限を足す。
  - Q45：コアは物理板ごと（`BBS_ID_GROUP` に従わない）。
  - Q46：末尾 `A`・`R` は日本時間の月替わり、表示名・端末の部品は日替わり。
  - 2026-12-16 の決定どおり、明示したプールが無ければ表示名は `ﾜｯﾁｮｲ`。
  - Q47：板が承認した方式で、必須の部品を保つものだけ、スレで選べる。末尾の桁数だけでは、開示が同じだとは言えない（Q49）。
  - Q48：保存済みの `1` は解決のときに無視する。新しく `1`・`2` を書くことは拒否する。
- Q49（2026-12-24 暫定決定）板が承認する方式：明示の許可一覧 `BBS_SLIP_THREAD_MODES`（カンマ区切り）。無ければスレで方式を変えられない。必須の部品を保つかを、保存のときと解決のときに確かめる。スレの値を読む実装（Q43 の後）と #16 の実装で入れる。
- Q50（2026-12-24 暫定決定）11 件はコードに組み込まず、`docs/posting-identifier.md` に例として載せる。
- Q52（2026-12-24 暫定決定）未認証：セッションか aid ができるまでは、>>1 の `(主)` だけを今の付けない条件に従って付け、未認証の返信は一致させない。IP・`PON` から推しはからない。将来のセッションによる照合は表示だけ。移行したスレ主の権限には確かめたアカウントの対応が要る（1.1）。
- Q53（2026-12-24 暫定決定）全板に入れる。新しい表示より前か同時に入れる（1.1）。
- Q54（2026-12-24 暫定決定）この板のハンドルは、文法が一意になる形で `ID:@username-h8` を優先する（`username` に `-` を使えないことが前提。#112）。内部と連合では、ハンドルと末尾を別の値として持つ。
- Q55（2026-12-25 暫定決定）他サーバーのハンドルの表示の文法では `/` を予約する。例 `ID:@user@my-host.example/h8`。`-` を含むドメインを保ち、末尾も空白で区切られた同じ欄に入る。連合ではハンドルと末尾を別の値として持つ。この板のハンドルの `-` は、#112 で `username` の文法が一意になると確かめられてから使う。`BBS_SLIP=off` では末尾も区切りの記号も付けない。
- Q51（2026-12-24 暫定決定）`BBS_SLIP` を初めて書く板で範囲外の `BBS_ID_RESET` は、管理画面の保存で拒否する。保存済みの値を読むときは、新しいコアの周期だけ範囲に丸める。従来の方式の識別子・連投規制の入力は生の値を使う。
- Q56（2026-12-28 実装時の確認事項）`WW`（スマートフォンの専ブラ）の判定方法：判定は UA 解析表の端末種別で行う方針だが、表のラベル（R2 の `ua-profiles.json`）のどの値をスマートフォンとみなすかが決まっていない。
  - 選択肢：(a) 端末種別のラベルが決めた語（例 `SP`）と一致するとき。(b) 表の行に印を足す（表の書式の変更）。(c) UA の `Mobile`・`iPhone`・`Android` を直接見る。
  - 推奨：(a)。表の書式を変えず、表のデータだけで調整できる。使う語を決めてほしい。
  - 決まるまで、専ブラの印は `W` だけを付ける。

7.4 特記事項

- 実装進捗（2026-12-28）
  - [x] common の純粋関数と単体テスト（`SlipMode`・`AsnNicknamePool`・`IdentifierPolicy`・`IdentifierSettingsCheck`・`IdentifierPeriod`・`IdentifierDerivation`・`PublicIdentifierFormat`）
  - [x] `Hasher.hmacSha256Hex` と `PublicIdentifierRenderer`
  - [x] `PostingService`（名前欄・日付欄・連投規制の入力）、管理画面の検証、書き写しの除外
  - [x] スレ主の照合をアカウントだけにする
  - [x] `docs/posting-identifier.md`、スレ主表示の仕様の改訂
  - [ ] `WW`（Q56 の決定後）
  - [ ] スレ設定の値の読み出し（Q43 の本番の棚卸し後）。公開アカウント・Client-ID の表示（#112 の後）
- 設計からの差分（軽微）
  - `IdentifierPolicy.resolve` は板設定だけを受け取り、従来の方式の板は `None` を返す。スレの値はまだ読まないので `thread` 引数を作らない。そのため `IdentifierScheme`・`NicknameSource` は作らず、方式は `SlipMode`、ニックネームは `Option[AsnNicknamePool]` にした。
  - `PublicIdentifierPlan.keyless` は `PublicIdentifier.keyless` にした。`IdentifierSubject` は bbs の描画の入力にし、`ClientMarkerInput` は専ブラかの真偽値にした（Q56 まで）。
  - `checked` の末尾は、AS と県をまとめた属性 `suffix-ar` から作る。
  - 管理画面の `BBS_ID_RESET` は、`BBS_SLIP` を指定した板だけで検証する（従来の方式の板の挙動を変えないため）。

- 旧版の確認事項の扱い

  | 旧 | 扱い |
  | --- | --- |
  | Q1（`vvvv`・`vvvvvv`） | 未公開のまま。反映済み |
  | Q2（新しい標準 `1`） | 廃止（12/22 暫定決定・#120 の指示）。`vvv` が代わる |
  | Q3（`W`・`WW`、国コード） | 反映済み。国コードは出さない |
  | Q4（鍵・文字集合・`BBS_ID_GROUP`/`RESET`） | 鍵・`GROUP` は反映済み。`BBS_ID_RESET` はコアの周期に使う（12/22 暫定決定） |
  | Q5・Q6（プール） | 反映済み |
  | Q7（>>1 に効かせる） | 反映済み（#16 で繋ぐ） |
  | Q8（#16 との順序） | 反映済み。#16 側の変更は下 |
  | Q9（`A` 表示・置き換え） | 保留のまま |
  | Q10（`vvvvv` の分け方） | 反映済み |
  | Q11（連投規制） | 反映済み |
  | Q12（既存スレの値） | Q43 に統合 |
  | Q13（ドキュメント） | 反映済み |
  | Q14（`1` の周期）・Q22（`=2`） | 廃止。`BBS_ID_RESET` が代わる |
  | Q15・Q30（`username` が無い間） | Q40 に統合 |
  | Q16（`1` の Lv） | 廃止。Lv は 16 桁スリップの末尾 |
  | Q17（鍵の作り方） | 導出のまま（DB を変えない）。PHOEBE の設計のランダム salt は #112 で検討 |
  | Q18（`1` の前半） | 廃止。末尾 `A`・`R` が代わる |
  | Q19（後退時の印） | 廃止。全員が同じ書式で印を持つ |
  | Q20（管理画面の範囲） | 反映済み（書き換えたキーだけ） |
  | Q21（許可する方式の集合） | 板の必須条件の規則で扱う |
  | Q23 | Q32 |
  | Q24 | 12/22 暫定決定で決着（`BBS_ID` は表示、`BBS_ID_RESET` はコア）。値は Q41 |
  | Q25（未認証） | 表に推奨案（16 桁スリップ、`ID:???AR`）を書いた。未決で、Q37 で確認 |
  | Q26（値の名前） | 決着（`vvv`） |
  | Q27（staff が ID を消せるか） | 決着（誰も弱められない） |
  | Q28（警告ユーザー） | 対象外（別に設計） |
  | Q29 | Q44 |
  | Q31（連合の 7 日） | 決着（板ごと。保存済みのスレの値にも効く） |

- #16（PR #109）の設計で必要な変更：
  - `BBS_SLIP` の値から `1` を外して `vvv` を含める。`vvvv`・`vvvvvv`・`1`・`2` は誰も書けない。
  - `BBS_ID` を足す。スレ立て人・staff とも `off` にはできず、`on` にはできる。
  - `BBS_ID_RESET` を足す。板の値以上、連合なら 7 日以上。
  - `BBS_ASN_NICKNAMES` を足し、コマンドではカンマの前後の空白を誤りにする。
- #58（PR #120）との対応：Q42。#58 は >>1 で確定した文字列を写すだけで、本書の値を作り直さない。9 桁は #58 で作る。
- 段階 1 の実装の分け方（案）：(1) common の純粋関数とテスト、(2) `Hasher.hmacSha256Hex` と描画、(3) `PostingService`（名前欄・日付欄）・管理画面の検証・統合テスト・ドキュメント。既定の切替は別の PR。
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

（2026-12-19 までの記録の節番号・Q 番号は、2026-12-22 の書き直しの前の版のもの）

- 2026-12-12 AI セルフレビュー（テンプレート §8 の観点）
  - 指摘：`off` で `(@ユーザーID)` を付けるかがあいまい → D5・3.4 に明記。
- 2026-12-12 AI サブエージェントレビュー（この時点の Q の番号・選択肢は 2026-12-16 の改訂で置き換えた）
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
- 2026-12-16 利用者の暫定方針（PR #121 のコメント。実装の承認ではない）
  - Q1〜Q13 の方針を受け、7.3 の各項に「方針」として記録し、本文に反映した。
  - 新しい標準 `BBS_SLIP=1`（`ﾜｯﾁｮｲ NN-UUUUUU`）を追加：前半は AS・県から日替わり、後半は内部のアカウント識別情報から週ごと（Q14）、未ログインは従来の 16 桁方式に後退、端末情報を使わない（1.1・3.2〜3.5・D10）。
  - `vvvv`・`vvvvvv` を未公開とし、管理画面の保存とコマンドで設定できないようにした（`IdentifierSettingsCheck`・`SlipMode.Unreleased`・4.2・D11）。
  - 専ブラの印 `W`・`WW` を追加し、表示だけに使うことを明記（3.5・6 章）。国コードは出さない。
  - `1` は Base62、旧方式は Base64。秘密値が無ければ新しい方式の投稿を失敗にし、別の値で代わりに作らない（2.3・5 章）。
  - プールの文字を JIS X 0208（安全なもの）と ASCII 英数字にし、判定関数を呼び出し元から渡す（3.5・D12）。
  - `1` の表示名は `BBS_ASN_NICKNAMES` を明示したときだけニックネームにする（`NicknameSource`）。
  - 連合への配送では描画した識別子だけを渡すことを 1.1・6 章に記録（配送は #11）。
  - #16（PR #109）側で必要な変更と、#58（PR #120）との関係を 7.4 に記録。
  - 新しい確認事項：Q3 の細目、Q6 の「安全な」の範囲、Q12 の選択肢、Q14 周期、Q15 内部識別情報、Q16 Lv の表示、Q17 鍵の作り方（PHOEBE の設計のランダム salt との差）、Q18 前半の材料。
- 2026-12-16 AI サブエージェントレビュー（暫定方針の反映後）
  - High：`1` の板で未ログインは従来の方式に下がるので、専ブラの印がほとんど出ない → Q19 を追加（推奨：従来の識別子の後ろに印）。
  - High：スレの値を読む実装が、Q12（確認が済むまで進めない）と食い違う → 3.4・3.5 で、Q12 が決まるまでスレの段を渡さないと明記。
  - High：管理画面で既存の不正な行まで拒否するのは、暫定方針の「新規設定」を超える AI の判断 → Q20 を追加し、変わったキーだけを拒否する案（`check(previous, next, …)`）に変更。
  - Medium：`accountKey` を持つ人をすべて `1` の対象とするのは確定ではない → 1.1 を暫定と明記、Q15 に正式登録前のアカウントを追記。
  - Medium：`SlipFormat.standard` が Q16 の推奨と合わない → 後半は Q16 の結論で呼び出し元が組み立てると明記。
  - Medium：期間の種類がメッセージに入らない → `IdentifierPeriod`（`Day`・`Week`）を型にし、`code` をメッセージに入れる。
  - Medium：コマンドの厳しい検証（カンマの前後の空白）が未定義 → 7.4 に #16 で足す純粋関数として記録（先に作らない）。
  - Medium：鍵の失敗が `off` や後退にも及ぶ、`saltHash` では空を判定できない → 鍵は必要な方式だけで求め、生の `salt` の空・空白を見る。切替後の影響を 5 章に記録。
  - Medium：Shift_JIS の表は CP932 なので NEC・IBM 拡張文字が通る → `isJisX0208` で 13 区と 89 区以降を除くと明記。
  - Medium：#74 の「許可する方式の集合」 → Q21 を追加。
  - Low：ハッシュの回数を訂正。後退した従来の識別子の国コードを Q3 に注意として追記。旧レビュー記録の Q 番号が古いことを明記。テスト観点を追加（HMAC の既知の値、板・方式をまたぐ後半、非 ASCII の長さの前置、`salt` が空のときの `off`・後退、`W`・`ﾜｯﾁｮｲ` の Shift_JIS、保存済み `vvvv` の再保存、CP932 だけの文字、従来方式の golden、`dayOf` と `DateSalt` の一致）。
- 2026-12-16 利用者の備考（PR #121 のコメント）
  - 「さんGなど一部の板では後半を 1 日ごとに変えたい。別の設定または `BBS_SLIP=2` などで対応」→ Q14 に注記し、Q22 を追加（推奨：`BBS_SLIP=2`）。決まるまで実装しない。
- 2026-12-19 利用者の詳細設計レビュー（保留。対象 `5b1902f4`）と #74 のコメント（2026-12-16・2026-12-17）
  - 指摘：#74 の新しい案（`vvv` の ID 末尾に AS・地域の文字、アカウント由来の部分の周期は `BBS_ID`・`BBS_ID_RESET` で制御）は、Q22 の `BBS_SLIP=2` と設定の責務が違う。どちらも実装に進めない → Q22 を保留にし、7.4 に「実装に進まない」と明記。
  - 指摘：表示形式・生成元・更新周期を分ける → 1.1 に「再構成案」として 3 つの軸の表と部品の定義を追加。
  - 指摘：公開アカウントと認証のみの表示例 → 1.1 に表示例の表を追加（未認証は Q25）。
  - 指摘：連合時の最低継続期間 → 1.1 に `max(BBS_ID_RESET, 7 日)` の案を追加（連合の判定は #11。Q31）。
  - 指摘：板の必須条件をスレ設定が弱めない制約 → 1.1 に制約の案を追加（`BBS_ID_RESET` は板の値より短くできない、ID 欄を消せない（Q27）、生成元はスレで変えない、書くときと解決のときの両方で判定）。
  - 指摘：#16 の許可値と #58 のタイトル表示に使う部分の対応 → 1.1 に 2 つの対応表を追加。
  - #74 のコメントから：ID 欄の置き場所（Q23）、`BBS_ID` の役割（Q24）、値の名前（Q26）、警告ユーザーの専用の名前（Q28）、`BBS_ID_RESET` の範囲（Q29）、`username` が無い間の扱い（Q30）を確認事項に追加。Q4・Q14 に、再構成案との食い違いを注記。
- 2026-12-22 利用者の詳細設計レビュー（保留。対象 `5b66af7380`）
  - 指摘（Blocking）：3 つの軸の表がまだ A・R を日替わりにしている。#74 別案（編集後）は物理板ごとに 1 か月、ID の表示と末尾を分け、公開のハンドルを提案している。#120 で `1` を `vvv` に置き換える指示がある。旧版の節・#109 のコマンドのキー・#120 のスレタイの入力が一貫しない → 全体を書き直した。
  - 12/22 暫定決定を反映：`1` を新しく書けなくし `2` は足さない（`SlipMode.Retired`）、`BBS_ID`（表示）・`BBS_ID_RESET`（コア）・`BBS_SLIP`（スリップと末尾）に分ける、末尾は板ごと・日本時間の暦月、連合の 7 日を保存済みのスレの値にも適用、スレ立て人も staff も板の最低条件を弱められない、生のアカウント ID を出さない、#114 の経路で端末情報を取らない。
  - 残りの作業：旧版の表を、公開アカウント・認証のみ・Client-ID・未認証の単一の表に置き換えた（1.1）。`@username` と仮名の表示（Q35・Q36）、コアの長さ（Q34）、ID を出さない・末尾だけの表示（Q37）、#58 が使える値（Q42）を確認事項にした。テスト観点に暦月の境界・板の分離・ID を出さない板・従来の設定・データの欠け・Web と dat の一致・規制の入力が変わらないことを入れた（7.1）。既定の切替は別の PR のまま。
  - 旧版の Q1〜Q31 の扱いを 7.4 の表にまとめた。
- 2026-12-22 AI サブエージェントレビュー（書き直しの後）
  - High：スレの値を Q43 まで読まないのに、保存済みのスレの値を延ばす規則とテストを決定として書いていた → 規則は設計として残し、スレの値を読む実装と同時に入れると明記。テストも Q43 の後の条件付きにした。
  - High：未決のものを決定として書いていた（コアの範囲と `BBS_ID_GROUP`、表示名などの日替わり、7.4 の Q25） → Q45・Q46 を追加し、Q25 の行を未決に直した。
  - High：#58 の 9 桁の元が #120 の設計（従来の識別子全体）と食い違う → 表の欄を「#58 が定める（Q33・Q42）」にし、Q42 で #120 の T1〜T8・Q16〜Q18 を挙げた。
  - Medium：スレの `BBS_SLIP=off` で末尾が消えるのは弱める変更に当たりうる → Q47 を追加。
  - Medium：使う所の無い引数・型（`federated`、`WeakerThanBoard`、`render` の `mode`） → 削除し、#11・#16 で繋ぐときに足すと明記。
  - Medium：`BBS_ID` の既定 `off` と Q37 の `ID:???AR` の組み合わせで、日付欄の ID が既定で戻る → Q41 に注記。
  - Medium：保存済みの `BBS_SLIP=1` の扱いと過去の dat のテストが無い → Q48 とテスト観点を追加。
  - Low：Scala 3 の enum の戻り値の型・`suffixLength` の実装を 3.3 に注記。末尾が AS・地域の組を表すことによる結び付きと、鍵のラベルによる用途の分離を 6 章に追記。Q44 の検証を書き換えたキー・`BBS_SLIP` の板だけに限った。
- 2026-12-23 利用者の詳細設計の再レビュー（保留。対象 `0ce01fb05c`）
  - Blocking：表示と規制の入力は分けたが、スレ主の照合（`(主)`）が未定。今は `ThreadOwner` に名前欄の識別子を入れ、空でない項目が 1 つでも一致すれば付くので、別人が同じ表示名と `W` で一致しうる → スレ主の照合値を、表示しない従来の方式の識別子に分けた（1.1 業務ルール・3.4・D7）。既存の記録はそのまま使え、スレ立て人のコマンドの認可はアカウントだけ。テストを追加（同じ表示の別人、ニックネームの変更、`BBS_SLIP` を書く前のスレ）。
  - Blocking：既定のプール（`ﾜｯﾁｮｲ` と 11 件）が 1.1 と 3.5 で食い違う → 明示したプールが無ければ `ﾜｯﾁｮｲ` に揃え、組み込みのプールを持たない（Q50）。
  - Blocking：3.4 がどの `Slip` の方式でも鍵を求める → 派生する部品を出すときだけ求める（2.3・3.4 `needsKey`）。両方 off の板は秘密値が無くても投稿できる。
  - 7.1：板・月の入力と固定値の確かめ方を追加。短い値は偶然一致しうるので、「メッセージが違う」で確かめる。
  - 暫定決定 Q32〜Q48 を 7.3 に記録し、本文の該当箇所（状態・周期・コアの範囲・公開のハンドル・`checked`）を直した。Q47 から、板が承認する方式の書き方を Q49 に分けた。
  - 残りの確認：`BBS_SLIP` を初めて書く板の短い `BBS_ID_RESET` の扱いを Q51 に書いた。テストに、両方 off で秘密値が無いとき、派生の失敗で書き込まないことを入れた。PR の概要を新しい表に合わせて書き直す。
- 2026-12-23 利用者のコメント（PR #121）：「主表示については内部の aid を使う形にする（非認証はセッションで識別）。現行仕様は認証の無い時期に決めた暫定仕様」
  - 直前の版の「従来の方式の識別子をスレ主の照合値にする」案を取り消し、認証済みはアカウントの一致だけで照合する設計に変えた（1.1 業務ルール・3.4・D7・7.1）。
  - 今のコードに未認証のセッションが無いので、#112 までの未認証の扱いを Q52 に、全板に入れるか `BBS_SLIP` の板だけかを Q53 に書いた。
- 2026-12-23 利用者のコメント（PR #121）：公開のハンドルの投稿にも末尾を付ける。連合の配送では別に載せる。`username` の長さが固定でないので区切りの記号を挟む（`ID:@MontereyLangit-h8` が良さそう。名前欄に入れる別案もある）
  - 表の公開で投稿する行と Q36 を変更し、形の選択肢と区切りの記号の条件（`username` に使える文字）を Q54 に書いた。連合の配送での載せ方は #11 で扱うと記録した。
- 2026-12-24 利用者の詳細設計の再レビュー（保留。対象 `d4f3423ae8`）
  - 指摘 1：スレ主の照合をアカウントだけにする決定を入れたのに、Q53 で別の PR にしていた。PR の概要・3.4・7.1 に従来の照合が残っていた → 全板・新しい表示より前か同時に入れると明記（1.1・3.4）。従来の方式の識別子は連投規制の入力だけに使う。PR の概要と 7.1 を直した。
  - 指摘 2：2.3・7.1 は両方 off なら鍵なしとしたのに、5 章・7.1 は `BBS_SLIP` の板すべてで失敗としていた。3.3 は鍵を String で受け、3.4 は省略可能な鍵を作っていた → 鍵なしの分岐（`PublicIdentifierPlan.keyless`。common の純粋関数）と、鍵ありの描画（`PublicIdentifierRenderer`）に分けた。派生が要るのに失敗したら書き込み前に止まり、記録が残らないことを 3.4・7.1 に書いた。
  - 暫定決定 Q49〜Q54 を 7.3 に記録した。他サーバーのハンドルの区切りを Q55 に分けた。
  - #58 の列：Client-ID・未認証の末尾だけの行を「付けない」にした（#120 の合意した優先順位）。#112 の staff の★は作成者の印と別に扱うと書いた。
- 2026-12-25 利用者の詳細設計レビュー（オプトインの設計として承認。対象 `cf9133490c`）
  - Q55 の暫定決定（他サーバーのハンドルは `/`、連合ではハンドルと末尾を別に持つ、この板の `-` は #112 で `username` の文法が確かめられてから、`off` では区切りも付けない）を 7.3 に記録した。
  - 実装時の確認：7.1 の「従来の設定はバイト単位で変わらない」を、Q53 で IP だけの `(主)` が付かなくなる点で限定し、共有 IP のフィクスチャを足した。過去ログの目次に公開の値だけを書き、`moderationShikibetsu` を出さないテストを足した。他サーバーのハンドルの `checked`・`vvv`・`off` を Web と Shift_JIS で確かめるテストを足した。

- 2026-12-28 実装レビュー（サブエージェント）
  - High：`salt` が未設定だとハンドラが文字列 `"undefined"` を渡し、推測できる鍵で識別子を作っていた。設定の有無をハンドラで判定して `PostingService` に渡し、ハンドラのテストを足した。従来の方式の板の入力は変えない。
  - Medium：管理画面の `BBS_ID_RESET` の検証が、使えない `BBS_SLIP`（`1` など）を指定済みの板も `BBS_SLIP` の板と数えていた。有効な方式かで判定し、テストを足した。
  - Low：[トリップ・ID廃止とスレ主表示.md](../トリップ・ID廃止とスレ主表示.md) の冒頭の要約が旧いスレ主の条件のままだった。直した。
  - テストの不足：`checked`・`vvvvv`・ニックネームの一覧・`W`・キャップのテストを足した。HMAC の失敗と Shift_JIS で表示が変わらないテストも足した。固定の Hasher に対する固定値のテストは未追加（派生のメッセージの形はテストしている）。

- 2026-12-28 Codex レビュー（対象 `f8cd0114`。IntelliJ inspect は IDE の起動ロックのエラーで実行できず省略。次回再度レビューする）
  - P2：`bbs/src/main/scala/io/_3ch/bbs/util/SjisEncoding.scala` の `jisX0208`（83〜84 行付近）が、デコーダーの結果の `U+FFFD`（未割り当ての Shift_JIS のバイト対。例：`0x81 0xAD`）も JIS X 0208 の文字として集めてしまう。`isJisX0208(0xfffd)` が true になり、管理者が `U+FFFD` を含むニックネームを保存でき、投稿の Shift_JIS 出力が不正になるおそれがある（AGENTS.md の文字制限に反する）。`U+FFFD` を集合から除き、`isJisX0208(0xfffd)` が false になる負のテストを `SjisEncodingSuite` に足すこと。
  - Scala の全テスト・結合テストは Codex 側では未実行。

- 2026-12-29 Codex レビュー（対象 `d30333a`。コードは `f8cd0114` から変更なし。IntelliJ inspect は起動後に結果を出力せず終了したため省略。次回再度レビューする）
  - P2（前回から継続・未対応）：`bbs/src/main/scala/io/_3ch/bbs/util/SjisEncoding.scala` の `jisX0208`（83 行付近）が、デコーダーの結果の `U+FFFD`（例：`0x81 0xAD`）も JIS X 0208 の文字として集める。`BBS_ASN_NICKNAMES` に `U+FFFD` を含めて管理画面の検証を通せてしまう。`U+FFFD` を除き、`isJisX0208(0xfffd)` が false になる負のテストを `SjisEncodingSuite` に足すこと。
  - P3（新規）：`bbs/src/main/scala/io/_3ch/bbs/service/posting/PublicIdentifierRenderer.scala` 77 行付近。`PostingRequest.from` は空の `cf.region` を `Some("")` のまま保つため、`PostingService.initial` の `catv?` への代替が働かない。`vvv` 方式で `token` が空の欠損値を返し、設計の `RR-` ではなく `-` で始まる識別子になる。空の地域情報を設計どおりの代替値に正規化してから派生し、地域情報が無い場合とは別にテストを足すこと。
  - Scala の全テスト・結合テストは Codex 側では未実行。
