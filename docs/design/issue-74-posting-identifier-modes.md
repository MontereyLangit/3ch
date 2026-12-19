詳細設計書：投稿識別子の表示方式（BBS_SLIP）と板・スレごとの AS ニックネーム（BBS_ASN_NICKNAMES）

- 設計者：Claude（夜間タスク）
- 関連Issue：#74（本 Issue）。関係するもの：#16（スレコマンドと `!SETTING`。PR #109 で設計中）、#58（スレタイに付ける投稿者 ID。PR #120 で設計中）、#112・#75（PHOEBE・認証とアカウントの再設計。人間が設計）、#72（次世代ストレージ。人手対応専用）、#11（ActivityPub）
- 関連する機能要件・外部設計：
  - #74 本文「Requirements」「Architecture」「Identifier display modes (updated design)」
  - PR #121 での利用者の暫定方針（2026-12-16。以下「暫定方針」。実装の承認ではない）
  - PHOEBE の設計（PR #112 のブランチの `docs/bd/PHOEBE.md`。人間が設計中。「自演防止用の公開識別子は username を基に板別・週毎のランダム salt を使いハッシュ値で生成する。username を持たない未認証・Client-ID 認証利用者は従来の 16 桁識別子を利用する」）
  - [auth-phoebe-rate-limit-design.md](../auth-phoebe-rate-limit-design.md) §5（`phoebe` 書式・5 軸・`BBS_ID_SHIKIBETSU`）、§8（連投規制の `shiki`）
  - [トリップ・ID廃止とスレ主表示.md](../トリップ・ID廃止とスレ主表示.md) §2.3（名前欄の `(@ユーザーID)`）
  - [post-rate-limit.md](../post-rate-limit.md)（`shiki` を照合に使う条件）
  - PR #109 の設計書 `docs/design/issue-16-thread-commands.md`（`BBS_SLIP` のキーと権限。D12・Q15〜Q17）

# 1. 仕様・既存実装

1.1 仕様

> **2026-12-19 時点の状態：保留（再構成中）。** PR #121 の詳細設計レビュー（保留。対象 `5b1902f4`）と #74 の 2026-12-17 のコメントを受け、識別子を「表示形式」「生成元」「更新周期」の 3 つの軸に分けて整理し直した（下の「再構成案」）。再構成案の各項目は確認事項（7.3 Q23〜Q31）が残る案で、確定ではない。下の「機能概要」以降と §2〜§3 は 2026-12-16 版の内容のままで、再構成案が確定したら書き直す。食い違うところは再構成案を優先して読む。`BBS_SLIP=2`（Q22）も再構成案も、実装には進めない。

- 再構成案（2026-12-19）
  - 入力
    - #74 の 2026-12-17 のコメント：「vvv: 旧3chと同じくID末尾につける案 -> (ﾜｯﾁｮｲWW) / ID: UUUUUU(username)A(asn)R(region)」「認証のみ: (ﾜｯﾁｮｲWW H5-ab8cd3e2a9c90ae*) / ID: UUUUUU(aid)A(asn)R(region)」「UUUUUUのみ長期？UUUUUU部分はBBS_SLIPではなくBBS_ID / BBS_ID_RESET(連合時7day以上)で制御」
    - #74 の 2026-12-16 のコメント：「Marked User by asn and/or region has dedicated name (ex `警告ユーザー丸の内OCN`)」
    - PR #121 のレビュー（2026-12-19）：表示形式・生成元・更新周期を分ける。公開アカウントと認証のみの表示例、連合時の最低継続期間、板の必須条件をスレ設定が弱めない制約、#16 の許可値と #58 のタイトル表示に使う部分の対応付け。
  - 3 つの軸

    | 軸 | 決めること | 設定（案） | 部品 |
    | --- | --- | --- | --- |
    | 表示形式 | どの部品を名前欄・ID 欄のどこに出すか、表示名と印 | `BBS_SLIP`（方式）、`BBS_ASN_NICKNAMES`（表示名の一覧） | 表示名（`ﾜｯﾁｮｲ`・ニックネーム・警告ユーザー名）、印（`W`・`WW`）、端末トークン（`H5-ab8cd3e2a9c90ae*`）、ID 欄 |
    | 生成元 | ID 欄の `UUUUUU` を何から作るか | 設定ではなく投稿者の認証状態で決まる | 公開アカウント：`username`。認証のみ：`aid`（内部の認証主体キー `accountKey`）。未認証：7.3 Q25 |
    | 更新周期 | 各部品がいつ変わるか | `UUUUUU`：`BBS_ID_RESET`（`BBS_ID` の役割は 7.3 Q24）。それ以外：日替わり（固定） | `UUUUUU`：`BBS_ID_RESET` 秒ごと。連合する板では 7 日以上。`A`・`R`・表示名・端末トークン：日本時間の日替わり |

  - 部品の定義（案）
    - 表示名：既定は `ﾜｯﾁｮｲ`。`BBS_ASN_NICKNAMES` を明示した板・スレではニックネーム。AS・地域で印の付いた投稿者は専用の名前（例 `警告ユーザー丸の内OCN`。7.3 Q28）。
    - 印：`W`（専ブラ）・`WW`（スマートフォンの専ブラ）。表示だけ（暫定方針 Q3）。
    - 端末トークン：`県 2 文字-端末 5 軸 × 3 文字 Lv`（今の `vvv` の後半）。認証のみの投稿者だけに出す（例のとおり）。
    - ID 欄：`ID:UUUUUUAR`（8 文字）。`UUUUUU` は生成元から 6 文字、`A` は AS から 1 文字、`R` は地域から 1 文字。どこに出すか（dat の日付欄に戻すか）は 7.3 Q23。
  - 表示例（案。`ID:` を dat の日付欄に出す場合）

    | 投稿者 | 名前欄 | 日付欄 |
    | --- | --- | --- |
    | 公開アカウント・専ブラ・スマートフォン | `名無しさん </b>(ﾜｯﾁｮｲWW)<b>` | `2026/12/17(木) 12:34:56.78 ID:f3b8AAkR` |
    | 公開アカウント・Web | `名無しさん </b>(ﾜｯﾁｮｲ)<b>` | `… ID:f3b8AAkR` |
    | 認証のみ・専ブラ・スマートフォン | `名無しさん </b>(ﾜｯﾁｮｲWW H5-ab8cd3e2a9c90ae*)<b>` | `… ID:Qx7pLm3c` |
    | 未認証 | 7.3 Q25 | 7.3 Q25 |

    - `UUUUUU` は同じ人・同じ板なら `BBS_ID_RESET` の周期の間は同じ。`A`・`R` は日替わりなので、同じ人でも日が変わると `ID:` の末尾 2 文字が変わる。
    - 公開アカウントの `@username`（名前欄の `(@ユーザーID)`）は今と同じく、投稿者が `!id`・`showid` で出すときだけ付く。`UUUUUU` から `username` は逆算できない。
  - 連合時の最低継続期間（案）
    - 連合する板では、`UUUUUU` の実効の周期を `max(BBS_ID_RESET, 604800)`（7 日）にする。他のサーバーから見て、同じ人の投稿が少なくとも 7 日は同じ `UUUUUU` で続く。
    - 「連合する板」の判定は #11 で決まる（今のコードには無い）。#11 の実装までは、この規則は設計だけで、コードは書かない。
    - 他のサーバーに渡すのは描画した識別子だけ。生の `username`・`aid`・AS・地域は渡さない（暫定方針）。
  - 板の必須条件をスレ設定が弱めない制約（案）
    - 生成元と更新周期は板の必須条件として扱い、スレ設定では弱められない：
      - スレの `BBS_ID_RESET` は、板の値より短くできない（短くすると、同じ人を追える期間が短くなる）。連合する板では 7 日より短くできない。
      - 板が ID 欄を出す方式なら、スレで ID 欄を出さない方式（`off` など）に変えられない（7.3 Q27）。
      - スレで `UUUUUU` の生成元を変える設定は作らない（生成元は認証状態だけで決まる）。
    - 表示形式のうち飾りの部分（表示名の一覧、`checked` のニックネームなど）は、#16 の権限の範囲でスレごとに変えてよい。
    - 判定は、#16 のコマンドで書くとき（Worker の `ThreadCommandPolicy`）と、投稿で実効値を解決するとき（`IdentifierPolicy.resolve`）の両方で行う。解決のときは、弱める値を無いものとして板の値を使う（保存済みの値で弱まらないようにするため）。
  - #16 の許可値との対応（案。#16 の設計書の表をこの形に直す必要がある。7.4）

    | キー | 値（案） | スレ立て人 | staff | 弱めない制約 |
    | --- | --- | --- | --- | --- |
    | `BBS_SLIP` | 方式の名前（7.3 Q26 で決める）。未公開の `vvvv`・`vvvvvv` は誰も書けない | スレ立てのときだけ。板が ID 欄を出す方式なら、ID 欄を出す方式の中から | いつでも。ID 欄を消す方式への変更は Q27（推奨：staff だけ可） | スレ立て人は ID 欄を消せない |
    | `BBS_ID_RESET` | 秒数（正の整数。上限は 7.3 Q29） | スレ立てのときだけ、板の値以上 | いつでも、板の値以上 | 板の値・連合の 7 日より短くできない |
    | `BBS_ID` | 7.3 Q24 で役割が決まってから | — | — | — |
    | `BBS_ASN_NICKNAMES` | 一覧（3.5 の検証）。空は上書きの解除 | スレ立てのときだけ | いつでも。解除は staff だけ | 飾りなので無し |

  - #58（スレタイの作成者表示 ID）との対応（案）

    | 部品 | #58 で使うか | 理由 |
    | --- | --- | --- |
    | 生成元（`username`・`aid`、未認証は #58 の Q1） | 使う。#58 の「投稿者識別子の生成に用いる内部識別情報」に当たる | 表示形式・Lv・連携状態に依存しない（#58 の要件） |
    | 更新周期 `BBS_ID_RESET` | 使わない。#58 は日替わり・板単位で固定 | #58 の要件「公開識別子と同様に日替わり・板単位」 |
    | 表示名・印・端末トークン・`A`・`R` | 使わない | #58 の要件「表示形式・Lv・連携状態の変更に依存させない」 |
    | 鍵 | 同じ秘密値から、#58 専用の用途ラベルで分けた鍵 | `UUUUUU` とタイトルの数字を突き合わせられないようにする |

    - #58 の数字は `UUUUUU` と同じ生成元から作るが、用途ラベル・周期（日替わり）・書式（10 進 9 桁）が違うので、値は一致しない。#58 の Q1 で (b')（#74 の生成元）を選ぶ場合の対応がこの表になる。

- 機能概要
  - 名前欄の末尾に付ける公開識別子（以下「識別子」）の表示方式を、板とスレの設定 `BBS_SLIP` で選べるようにする。
  - 方式（暫定方針 Q1・Q2）
    - `1`：新しい標準（暫定）。内部匿名の基本形。例 `(ﾜｯﾁｮｲ 82-f3b8AA)`。
    - `off`・`checked`・`vvv`・`vvvvv`：#74 の表の方式。`1` とは別の方式として残す。
    - `vvvv`・`vvvvvv`（ネットワーク情報を出す方式）：初期段階では公開しない。管理画面とコマンドから新しく設定できないようにし、保存済みの値は無いものとして扱う（管理画面で拒否する範囲は 7.3 Q20）。
    - 従来の `BBS_ID_SHIKIBETSU`（既定 `checked`。16 桁の UA ハッシュを含む `JP.AA.CC DD-XXXXXXXXXXXXXXXX`。以下「従来の 16 桁方式」）も残す。
  - `checked`・`vvv`・`vvvvv` の先頭に付ける「AS ニックネーム」を、AS 番号から日替わり・板ごとに決める。候補の一覧（プール）は設定 `BBS_ASN_NICKNAMES` で板とスレごとに変えられ、無ければ組み込みの既定プール（11 件）を使う。`1` の表示名は既定で `ﾜｯﾁｮｲ` で、`BBS_ASN_NICKNAMES` を明示したときだけそのプールのニックネームにする（暫定方針 Q5）。
  - 専ブラ（Monazilla）経由の投稿には表示用の印 `W`、スマートフォンの専ブラなら `WW` を付ける（暫定方針 Q3。細目は 7.3 Q3）。
  - 全板の既定を `1` に切り替えるのは、12 月のリリース判断に合わせた独立した PR で行う。既存の設定と dat は遡って変えない（暫定方針 Q2）。
- 入出力
  - 入力：投稿の接続元（AS 番号・県）、端末の 5 軸（[auth-phoebe-rate-limit-design.md](../auth-phoebe-rate-limit-design.md) §5.2 と同じ。`vvv`・`vvvvv`・`checked` だけで使う）、認証の Lv、内部のアカウント識別情報（`1` だけで使う。7.3 Q15）、専ブラ経由かどうかと UA 解析表の端末種別（印だけで使う）、板 ID、投稿時刻、板設定（SETTING.TXT）とスレ設定の `BBS_SLIP`・`BBS_ASN_NICKNAMES`、秘密値 `salt`。
  - 出力：dat 第 1 フィールド（名前欄）末尾の ` </b>(識別子)<b>`。dat の構造・区切り・エスケープ・文字コードの扱いは変えない。管理画面の SETTING.TXT の保存で、識別子の設定に誤りがあれば保存を拒否して理由を出す。
- 業務ルール
  - 実効値の解決（#74 Requirements）
    - `BBS_ASN_NICKNAMES`：スレの値 → 板の値 → 組み込みの既定プール。値が無い・空・不正なら次の段に下がる。
    - `BBS_SLIP`：スレの値 → 板の値 → 既定（切替前は従来の 16 桁方式。切替後は `1`）。方式同士に強さの順序を置かない（#74）。
  - `1` の書式（暫定方針 Q2。周期・Lv の細目は 7.3 Q14〜Q17 で人間が最終確定）
    - `表示名[印] NN-UUUUUU`。`NN` は AS・県から作る日替わりの 2 文字。`UUUUUU` は内部のアカウント識別情報から作る 6 文字で、少なくとも 1 週間（暫定目標 1 か月）同じ値が続く。
    - 内部のアカウント識別情報を持たない投稿者（未ログイン。将来の Client-ID 認証を含む）は、従来の 16 桁方式で描画する（PHOEBE の設計どおり）。どのアカウントを「持つ」とみなすかは暫定で、7.3 Q15 で確定する。後退した識別子に専ブラの印を付けるかは 7.3 Q19。
    - 文字は英数字（Base62）。
    - 端末情報を使わない。信頼済みの OAuth では端末情報を取らないため（暫定方針 Q9）。
  - ニックネームの割り当て：AS 番号を、板 ID と投稿日（日本時間）を混ぜた鍵付きハッシュにかけ、プールの件数で割った余りで選ぶ。同じ AS でも板・スレ（プールが違えば）・日付が違えば別のニックネームになる。別の AS が同じニックネームになることもある。ニックネームは一意な ID でも本人の証明でもない。
  - 派生する公開値はすべて、方式・属性・開示範囲ごとに分けた HMAC で作る。物理板ごとで、`1` の `UUUUUU` 以外は日本時間の日替わり（#74 Privacy、暫定方針 Q4）。旧 `BBS_ID_GROUP`・`BBS_ID_RESET` は新しい方式に効かない。
  - HMAC の鍵は秘密値から作る。秘密値が無いときに、公開の値や生の値で代わりに作らない（暫定方針 Q4）。
  - プールの検証：半角カンマ区切り、各項目の前後空白を除く、空の項目は捨てる、重複は最初の 1 つだけ残す、1 項目 1〜16 文字・最大 256 項目。使える文字は安全な JIS X 0208 の文字と ASCII 英数字。制御文字・区切り・HTML のメタ文字は不正（暫定方針 Q6。細目は 3.5・7.3 Q6）。
  - 保存済みの設定が不正なら、その段を丸ごと無いものとして次の段に下がり、投稿は失敗させない。スレコマンドでは不正な値をはっきりした誤りとして拒否する（暫定方針 Q6）。管理画面では、新しく書いた・書き換えた値だけを拒否する案を推奨する（7.3 Q20）。
  - 識別子は投稿時に描画して dat に保存し、後で設定が変わっても書き換えない（#74「Freeze the rendered public identifier」）。
  - 表示する識別子は規制・認証の入力にしない。表示方式を変えても規制を弱めない。移行前は、連投規制に従来の `checked` と同じ入力を使い続ける（暫定方針 Q11。7.2 D6）。
  - 専ブラ・スマートフォンの印は表示だけに使い、規制・認証・Lv の判定には使わない（UA による不確実な判定を信頼情報にしない。暫定方針 Q3）。
  - キャップの投稿は今と同じく `★`（方式によらない）。
- 制約事項
  - #74「This feature should remain independent of the authentication/account database redesign」。新しい保存先・保存形式は作らない。#112・#72 の DB の変更と、連合の標準の確定・実装は本 Issue で行わない（暫定方針）。
  - 識別子を他のサーバーに配送するとき、生の内部 ID やネットワーク属性は配送しない。外部への匿名表示は「発行元サーバー名＋識別子」、公開投稿は `@username` 系とする方針だが、配送そのものは #11 で扱う（暫定方針 Q2）。本書は配送を実装しない。
  - `vvvv`・`vvvvvv` の描画、アカウント連携の `A` 表示と AS・県の置き換え（旧 `vvv` の追加設計）は保留（暫定方針 Q1・Q9）。
- 対象範囲
  - 対象：`BBS_SLIP` の解決と `1`・`off`・`checked`・`vvv`・`vvvvv` の描画、専ブラの印、`BBS_ASN_NICKNAMES` の解析・解決・割り当て、鍵付き派生、管理画面の保存時の検証、スレ立て時の書き写しの除外、ドキュメント（`docs/posting-identifier.md`）、テスト。
  - #16 との接続：有効な方式と `BBS_ASN_NICKNAMES` をスレコマンドで設定する部分は、#16 の実装で繋ぐ（暫定方針 Q8）。
  - 対象外：`vvvv`・`vvvvvv` の描画と投稿前の告知、全板の既定の切替（独立した PR）、ActivityPub への配送（#11）、識別子の別保存（#72）、Client-ID 認証の導入（#112）、旧 `metadent` の互換（現行コードに存在しないので移行は不要。1.2）。

1.2 既存実装

- 関連するクラス・モジュール・関数
  - `bbs/.../service/posting/PostingService.scala`
    - `makeShikibetsu`：`BBS_ID_SHIKIBETSU`（既定 `checked`）で書式を選び、`NameField.withIdentity` で名前欄に付ける。キャップは `★`。
    - `identifierAxes`：端末の 5 軸。認証済で端末ハッシュがあればそれ、無ければ UA 解析表（R2 の `ua-profiles.json`）。
    - `threadSettings`：返信では `context.settings = 板設定.merged(スレ設定)`。スレだけの設定は context に残らない。
    - `postRateCheck`：`context.settings` の `BBS_ID_SHIKIBETSU`（既定 `checked`。既定の設定の文字列にも `checked` がある）を読み、`PostRateSettings.shikiSource` で `checked` のとき名前欄に付けた識別子 `context.shikibetsu` を照合に使う。`BBS_SLIP` を足すと、何もしなければ新しい表示用の文字列がそのまま照合に入ってしまう（7.2 D6）。
  - `bbs/.../handler/AdminHandler.scala`：板の SETTING.TXT の保存（`action=save`）で `validateCreationSettings` を呼んでから R2 に書く。識別子の設定の検証はまだ無い。スレ設定を管理画面で編集する経路は無い。
  - `common/.../domain/identity/`：`ShikibetsuMode`（`checked`・`raw`・`ken`・`city`・`as`・`phoebe`、それ以外は非表示）、`ShikibetsuSeeds`（`値 + group + date + saltHash` の種）、`ShikibetsuFormat`（`checked`・`phoebe`・`plain`）、`IdentifierAxes`、`DateSalt.window`（日本時間で `BBS_ID_RESET` 秒ごとの窓）。
  - `common/.../domain/posting/NameField.withIdentity`：`name + userSuffix + " </b>(識別子)<b>"`。識別子が空でも `()` を付ける（KB-09。現行の癖として固定）。
  - `common/.../domain/posting/PostForm.isMonazilla`：専ブラからの投稿か（既存）。
  - `bbs/.../domain/posting/UserAgentTable.profile`：UA 解析表の OS・ブラウザ・端末種別（表のラベルは R2 のデータ次第）。
  - `bbs/.../domain/posting/moderation/PostRateSettings.copiedToThread` / `NotCopiedToThread`：スレ立て時に板設定をスレ設定へ書き写す。除外キー以外はすべて写る。
  - `bbs/.../service/posting/ports/Hasher`：`sha1Base64`・`sha256Hex` だけ。HMAC は認証側（`hash/AuthHmac.scala`）にあり、投稿側の port には無い。
  - `bbs/.../service/posting/ports/PostingAccounts.PostingAccount`：`user: Option[PostingUser]`（`accountKey` は内部の認証主体キー、`displayId` は公開のユーザー ID）、`lv`、`device`。今のコードに Client-ID 認証と `username` は無い（#112 で設計中）。
  - `bbs/util/SjisEncoding`：Shift_JIS の表。表に無い文字は数値文字参照 `&#...;` にする。
  - `common/.../domain/BbsSettings`：`get`・`orElse`（空は既定）・`merged`。
- 現状の実装・仕様
  - `BBS_SLIP`・`BBS_ASN_NICKNAMES` を読む処理は無い。`metadent` という方式も無い（#74 の「If already persisted or accepted by a development version」に当たるものは無い）。
  - 既定の識別子は `checked`（`JP.AA.CC DD-XXXXXXXXXXXXXXXX`）。`phoebe`（`JP.AA CC-EEEFFFGGGZZZXXXD`）は板で明示したときだけ。
  - 識別子の種は `BBS_ID_GROUP`（既定は板 ID）と `BBS_ID_RESET`（既定 86400 秒）で決まる。
  - スレ設定を投稿で変える仕組みは今は `PhoebeCommand`（`!バルサン`・`!SETTING:BBS_PHOEBE:n`）だけ。一般の `!SETTING` は #16 で設計中。
- 再利用する処理
  - `IdentifierAxes`・`identifierAxes`、`ShikibetsuFormat.levelMark`（Lv の 0〜9・`*`）、`DateSalt.window`（日本時間の日の番号）、従来の 16 桁方式の算出（`makeShikibetsu` の `Checked` の分岐）、`NameField.withIdentity`、`BoardId`、`SjisEncoding` の表。
- 変更・削除する処理
  - `makeShikibetsu`：実効の `BBS_SLIP` があれば新しい描画（3.3 `PublicIdentifierRenderer`）に任せ、無ければ今の `BBS_ID_SHIKIBETSU` の分岐のまま（既定の切替前）。
  - `PostingContext`：スレだけの設定 `threadSettings` と、規制用の値 `moderationShikibetsu` を持つ。
  - `postRateCheck`・`PostRateSettings.shikiSource`：表示用の識別子ではなく規制用の値で決める（7.2 D6）。
  - `PostingIdentity`：描画の入力 `IdentifierSubject` を作るメソッドを足す（7.2 D9）。
  - `Hasher`：`hmacSha256Hex` を足す（7.2 D3）。
  - `AdminHandler` の板設定の保存：識別子の設定の検証を足す（3.3 `IdentifierSettingsCheck`）。
  - `PostRateSettings.NotCopiedToThread`：`BBS_SLIP`・`BBS_ASN_NICKNAMES` を足す。
  - 削除する処理は無い。
- 既存機能への影響
  - `BBS_SLIP` を書いていない板は、既定の切替前は何も変わらない。
  - 管理画面で、`BBS_SLIP` に知らない値・未公開の値、`BBS_ASN_NICKNAMES` に不正な値を新しく書いた（書き換えた）SETTING.TXT は保存できなくなる（今は保存できるが読まれない。7.3 Q20）。
  - Monazilla：識別子の文字が変わるだけ。`ﾜｯﾁｮｲ`（半角カナ）は Shift_JIS の 1 バイト文字で出る。プールの文字は Shift_JIS で表せる文字に限るので、数値文字参照にならない。
  - 連投規制・スレ立て規制・BAN・認証の入力は変わらない。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

- 取得
  - 板設定：R2 `ch3www` の `<板>/SETTING.TXT`（既存の `ports.settings.boardSettings`）から `BBS_SLIP`・`BBS_ASN_NICKNAMES`。
  - スレ設定：返信は Thread DO の既存の読み出し（`ports.threads.readForReply` の `ThreadSnapshot.settings`）から同じ 2 キー（既存スレに書き写された値の扱いは 7.3 Q12）。
  - UA 解析表：既存の `ports.agents.load()`（R2 の `ua-profiles.json`）。
  - 内部のアカウント識別情報：既存の認証の結果（`PostingAccount.user.accountKey`）。新しい読み出しは無い。
- 書き込み
  - 識別子は今と同じく名前欄の一部として dat に書く（Thread DO の既存の `addRes`）。識別子だけを別に保存しない。
  - 管理画面の SETTING.TXT の保存は既存のまま（検証が増えるだけ）。
  - スレ設定への書き込みは #16 のスレコマンドの経路だけ。本書で新しい書き込みは作らない。
- データ間の関連
  - スレ設定の 2 キーは板設定を上書きする。本書の実装後のスレ立てでは書き写さないので、新しいスレのスレ設定にあるのはコマンドで明示した値だけになる。
  - ただし、実装前に立ったスレには、除外キー以外の板設定がすべて書き写されている（7.3 Q12）。

2.2 データ型

- 既存：`BbsSettings`、`ThreadSnapshot`、Thread DO のスレ設定の保存形式（`キー=値<>` の列）。
- 新しい保存型は無い。値に `<`・`>`・`=`・改行が入らないことを検証で保証するので、スレ設定の保存形式と衝突しない。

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
- 鍵：`saltHash`（`sha256Hex(salt)`）は `digest`・キャップ・Cookie の種などにも連結して使われている。目的を分けるため、投稿ごとに 1 回 `slipKey = hmacSha256Hex(saltHash, "3ch-slip-key/1")` を求め、識別子の派生にはこの `slipKey` だけを使う（7.2 D3）。WebCrypto の `CryptoKey` の取り込みは 1 投稿で使い回せるよう実装で工夫する。
- `salt` が空（未設定）なら `slipKey` を作らない。新しい方式の描画は失敗にする（5 章。公開の値や生の値で代わりに作らない）。
- `salt` を変えると、すべての識別子とニックネームの割り当てが変わる（今の識別子と同じ）。
- 失敗時は Future の失敗（今の `sha256Hex` と同じ扱い。想定外の障害）。

2.4 データ整合性

- トランザクション境界・排他制御：変更なし。識別子は Worker で投稿前に描画し、既存の `addRes` で dat と一緒に書く。
- スレの途中で staff が `BBS_SLIP` を変えた直後に並行して投稿された返信は、変更前の値で描画されることがある。識別子は表示だけで規制に使わないため、ロックの中で描画し直さない（7.2 D7）。
- 不変条件
  - dat に書いた識別子は後から書き換えない。
  - 公開値はすべて (方式, 属性, 開示範囲, 物理板, 期間) で分けた HMAC から作る。生の AS・県・IP・内部 ID を出さない。
- 冪等性・キャッシュ：該当なし（新しい書き込みもキャッシュも無い。UA 解析表のキャッシュは既存のまま）。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | レイヤー | 依存先 |
| --- | --- | --- | --- |
| `common/.../domain/identity/SlipMode` | `BBS_SLIP` の公開済みの方式と設定語の読み書き | common/domain（純粋） | なし |
| `common/.../domain/identity/AsnNicknamePool` | プールの解析・検証・既定プール・添字からの選択 | common/domain（純粋） | なし |
| `common/.../domain/identity/IdentifierPolicy` | 板とスレの設定から実効の方式とプールを決める | common/domain（純粋） | `BbsSettings`・`SlipMode`・`AsnNicknamePool`・`ShikibetsuMode` |
| `common/.../domain/identity/IdentifierSettingsCheck` | 管理画面・コマンドで書く値の検証（誤りを値で返す） | common/domain（純粋） | `SlipMode`・`AsnNicknamePool` |
| `common/.../domain/identity/IdentifierPeriod` | 日本時間の日・週（・月）の番号 | common/domain（純粋） | なし |
| `common/.../domain/identity/IdentifierDerivation` | HMAC に渡すメッセージ（ドメイン分離）を作る。ハッシュ値から添字・トークンを切り出す | common/domain（純粋） | なし |
| `common/.../domain/identity/SlipFormat` | 各方式の文字列の組み立て、専ブラの印 | common/domain（純粋） | `ShikibetsuFormat.levelMark` |
| `bbs/.../service/posting/PublicIdentifierRenderer` | 派生値をハッシュで求め、方式に応じて識別子を描画する | bbs/service | `Hasher`・上の domain |
| `PostingService.makeShikibetsu` | 旧方式と新方式の振り分け、従来の 16 桁方式への後退、名前欄への付加、規制用の値 | bbs/service | `PublicIdentifierRenderer` |
| `AdminHandler`（板設定の保存） | `IdentifierSettingsCheck` の誤りを利用者向けの文に変えて保存を拒否する | bbs/handler | `IdentifierSettingsCheck` |

`SlipMode` は #16 の設計書（PR #109）でも同名の型を定義している。定義は本書の `common/.../domain/identity/SlipMode` の 1 か所にし、#16 のレジストリはそれを参照する（7.4）。

3.2 データ型

```scala
package io._3ch.common.domain.identity

/** BBS_SLIP の公開済みの表示方式。value は設定に書く語。強さの順序は持たない */
enum SlipMode(val value: String) {
  /** 新しい標準（暫定）。内部匿名の基本形 */
  case Standard extends SlipMode("1")
  case Off extends SlipMode("off")
  case Checked extends SlipMode("checked")
  case Vvv extends SlipMode("vvv")
  case Vvvvv extends SlipMode("vvvvv")
}

object SlipMode {

  /** 設定語を読む。公開済みの 5 語だけ受け付け、それ以外（未公開の語を含む）は None */
  def parse(value: String): Option[SlipMode]

  /** 未公開の語（vvvv・vvvvvv）。管理画面とコマンドで「未対応」と知らせるためだけに使う */
  val Unreleased: Set[String] = Set("vvvv", "vvvvvv")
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

/** プールの出どころ。1 の表示名は Explicit のときだけニックネームにする */
enum NicknameSource {
  case Explicit(pool: AsnNicknamePool)
  case Default
}

/** 実効の識別子の方式 */
enum IdentifierScheme {
  /** BBS_SLIP が無いときの従来の BBS_ID_SHIKIBETSU（既定の切替前） */
  case Legacy(mode: ShikibetsuMode)
  case Slip(mode: SlipMode)
}

/** 実効の方式とプール */
final case class IdentifierPolicy(scheme: IdentifierScheme, nicknames: NicknameSource)

/** 管理画面・コマンドで書く値の誤り */
enum IdentifierSettingError {
  case UnknownSlip(value: String)
  case UnreleasedSlip(value: String)
  case InvalidNicknames(reason: NicknamePoolError)
}

/** 派生値の属性。HMAC のメッセージに混ぜて、属性ごとに別の値にする */
enum IdentifierAttribute(val code: String) {
  case AsnNickname extends IdentifierAttribute("asn-nick")
  case CombinedNickname extends IdentifierAttribute("combined-nick")
  case Region extends IdentifierAttribute("region")
  case Axis(axis: IdentifierAxis) extends IdentifierAttribute("axis-" + axis.code)
  case CompactAsn extends IdentifierAttribute("compact-asn")
  case CompactRegion extends IdentifierAttribute("compact-region")
  case CompactDeviceEnv extends IdentifierAttribute("compact-dev-env")
  case CompactDeviceSoft extends IdentifierAttribute("compact-dev-soft")
  /** 1 の前半。AS と県 */
  case Network extends IdentifierAttribute("network")
  /** 1 の後半。内部のアカウント識別情報 */
  case Account extends IdentifierAttribute("account")
}

/** 開示範囲。将来ネットワーク情報を出す方式を足すときに、出さない方式と値を分ける */
enum DisclosureScope(val code: String) {
  case Standard extends DisclosureScope("std")
}

/** 派生の期間。code をメッセージに入れ、日と週の番号が同じでも別の値にする */
enum IdentifierPeriod(val code: String) {
  case Day(index: Long) extends IdentifierPeriod("d")
  case Week(index: Long) extends IdentifierPeriod("w")
}

/** 派生の範囲 */
final case class IdentifierScope(mode: SlipMode, board: BoardId, period: IdentifierPeriod)

/** 専ブラの印の材料。表示だけに使う */
final case class ClientMarkerInput(monazilla: Boolean, smartphone: Boolean)

/** 描画に使う投稿者の属性。account は内部のアカウント識別情報で、無ければ 1 は従来の 16 桁方式に下がる */
final case class IdentifierSubject(
    asn: String,
    region: String,
    axes: IdentifierAxes,
    lv: Int,
    account: Option[String],
    marker: ClientMarkerInput
)
```

- `IdentifierScope.mode` を HMAC のメッセージに入れるので、同じ投稿者でも方式が違えば値が違う（方式をまたいだ突合を防ぐ。#74）。
- `DisclosureScope` は今は 1 値だけ。値を分ける仕組みをメッセージの形に残しておくためで、`Network` は `vvvv`・`vvvvvv` の設計のときに足す。1 値の enum が不要なら、メッセージの固定の文字列にする（実装時に決め 7.4 に記録する）。
- `IdentifierAttribute.Axis` は enum の引数付き case（`values` は持たないが使わない）。WartRemover の制約で書けなければ、5 軸それぞれの case にする。
- `IdentifierSubject` は `PostingIdentity` から作る：`PostingIdentity.identifierSubject(axes, lv, account, marker): IdentifierSubject`（7.2 D9）。

3.3 インターフェース

```scala
object AsnNicknamePool {

  /** 組み込みの既定プール：赤座,歳納,船見,吉川,杉浦,池田,大室,古谷,松本,西垣,なもり */
  val Default: AsnNicknamePool

  /** 1 件の最大文字数（コードポイント数） */
  val MaxLength: Int = 16

  /** 最大件数 */
  val MaxEntries: Int = 256

  /**
   * 設定値を読む。値が無い・空・空の項目だけなら Right(None)（次の段に下がる）。
   * 前後空白を除き、空の項目を捨て、重複は最初の 1 つを残す。1 件でも不正なら Left。
   * jisX0208 はコードポイントが JIS X 0208 で表せるか（Shift_JIS の表は bbs にあるので呼び出し元が渡す）
   */
  def parse(raw: Option[String], jisX0208: Int => Boolean): Either[NicknamePoolError, Option[AsnNicknamePool]]
}

object IdentifierPolicy {

  /**
   * 板とスレの設定から実効値を決める。thread は返信ならスレ設定、スレ立てならスレ立ての投稿で検証済みのコマンドの値（7.3 Q7）。
   * BBS_SLIP・BBS_ASN_NICKNAMES とも、スレ → 板 → 既定の順で、無い・空・不正な段は飛ばす
   */
  def resolve(board: BbsSettings, thread: BbsSettings, jisX0208: Int => Boolean): IdentifierPolicy
}

object IdentifierSettingsCheck {

  /** SETTING.TXT 全体のうち BBS_SLIP・BBS_ASN_NICKNAMES を検証する。キーが無い・空なら通す */
  def check(previous: BbsSettings, next: BbsSettings, jisX0208: Int => Boolean): Either[IdentifierSettingError, Unit]
}

object IdentifierPeriod {

  /** 日本時間の暦日。番号は DateSalt.window(unixtime, "86400") と同じ */
  def dayOf(unixtime: Long): IdentifierPeriod.Day

  /** 日本時間の月曜 0 時で区切った週（7.3 Q14。月にするなら Month を足す） */
  def weekOf(unixtime: Long): IdentifierPeriod.Week
}

object IdentifierDerivation {

  /**
   * HMAC に渡すメッセージ。版・開示範囲・方式・属性・板・期間・値を区切り文字で連結する。
   * 値は最後に置き、長さを前置する
   */
  def message(scope: IdentifierScope, attribute: IdentifierAttribute, disclosure: DisclosureScope, value: String): String

  /** 16 進のハッシュの先頭 12 桁（48 bit）を非負の数にする */
  def index(hex: String): Long

  /** 16 進のハッシュから Base64 の文字（旧方式と同じ集合）を n 文字作る。checked・vvv・vvvvv で使う */
  def base64(hex: String, n: Int): String

  /** 16 進のハッシュから Base62（0-9 A-Z a-z）を n 文字作る。1 で使う */
  def base62(hex: String, n: Int): String
}

object SlipFormat {

  /** 1 の既定の表示名 */
  val StandardName: String = "ﾜｯﾁｮｲ"

  /** 専ブラの印。専ブラでなければ空、専ブラなら W、スマートフォンの専ブラなら WW（7.3 Q3） */
  def marker(input: ClientMarkerInput): String

  /** 1：表示名＋印、半角空白、前半 2 文字、-、後半 6 文字。後半の中身（Lv を含めるか）は 7.3 Q16 の結論に従い、呼び出し元が組み立てる */
  def standard(name: String, marker: String, network: String, tail: String): String

  /** checked：ニックネームだけ */
  def checked(nickname: String): String

  /** vvv：ニックネーム＋印、半角空白、県トークン 2 文字、-、端末 5 軸 × 3 文字、Lv 表示 */
  def vvv(nickname: String, marker: String, region: String, axes: Seq[String], indicator: String): String

  /** vvvvv：ニックネーム＋印、半角空白、短縮 ID aarr-dddd */
  def vvvvv(nickname: String, marker: String, compact: String): String

  /** 短縮 ID。各引数は 2 文字 */
  def compact(asn: String, region: String, deviceEnv: String, deviceSoft: String): String
}
```

```scala
package io._3ch.bbs.service.posting

/** BBS_SLIP の識別子を描画する。key は slipKey */
final class PublicIdentifierRenderer(hasher: Hasher, key: String) {

  /**
   * 方式に応じて識別子を返す。Off は空。Standard で subject.account が無いときは None を返し、
   * 呼び出し元が従来の 16 桁方式で描画する
   */
  def render(mode: SlipMode, nicknames: NicknameSource, board: BoardId, unixtime: Long, subject: IdentifierSubject)
      : Future[Option[String]]
}
```

3.4 関数の組み合わせ

```scala
// PostingService（抜粋。既存の段の並びは変えない）
private def makeShikibetsu(context: PostingContext, board: PostingBoard, account: PostingAccount, request: PostingRequest)
    : Future[PostingContext] = {
  val policy = IdentifierPolicy.resolve(board.settings, context.threadSettings, Sjis.isJisX0208)
  val legacy = () => legacyShikibetsu(ShikibetsuMode.Checked, context, account, request) // 従来の 16 桁方式（今の分岐を移す）
  val shikibetsu: Future[String] =
    if (context.cap.isDefined) Future.successful("★")
    else policy.scheme match {
      case IdentifierScheme.Legacy(mode) => legacyShikibetsu(mode, context, account, request)
      case IdentifierScheme.Slip(mode) =>
        for {
          key <- if (needsKey(mode)) slipKey() else Future.successful("") // Off は鍵を使わない。salt が空なら失敗（5 章）
          axes <- if (mode == SlipMode.Standard) Future.successful(IdentifierAxes(Map.empty)) else identifierAxes(account, request)
          smartphone <- if (context.form.isMonazilla) smartphoneOf(request) else Future.successful(false)
          subject = context.identity.identifierSubject(
            axes, account.lv, account.user.map(_.accountKey), ClientMarkerInput(context.form.isMonazilla, smartphone))
          rendered <- PublicIdentifierRenderer(ports.hasher, key).render(mode, policy.nicknames, board.id, unixtime(context), subject)
          value <- rendered.fold(legacy())(Future.successful)
        } yield value
    }
  for {
    value <- shikibetsu
    moderation <- moderationShikibetsu(policy, value, legacy) // 7.2 D6
  } yield {
    val suffix = PostingUser.nameSuffix(account.user, context.form.showId, context.cap.isDefined)
    context.copy(
      shikibetsu = value,
      moderationShikibetsu = moderation,
      form = context.form.copy(name = nameWith(policy, context.form.name, suffix, value))
    )
  }
}

// PublicIdentifierRenderer.render（抜粋）
def render(mode, nicknames, board, unixtime, subject) = {
  def hmac(attr: IdentifierAttribute, period: IdentifierPeriod, value: String) =
    hasher.hmacSha256Hex(key, IdentifierDerivation.message(IdentifierScope(mode, board, period), attr, DisclosureScope.Standard, value))
  val day = IdentifierPeriod.dayOf(unixtime)
  val marker = SlipFormat.marker(subject.marker)
  def nickname(pool: AsnNicknamePool) = hmac(AsnNickname, day, subject.asn).map(h => pool.pick(IdentifierDerivation.index(h)))
  val pool = nicknames match { case NicknameSource.Explicit(p) => p; case NicknameSource.Default => AsnNicknamePool.Default }
  mode match {
    case SlipMode.Off => Future.successful(Some(""))
    case SlipMode.Standard =>
      subject.account match {
        case None => Future.successful(None)
        case Some(account) =>
          for {
            name <- nicknames match {
              case NicknameSource.Explicit(p) => nickname(p)
              case NicknameSource.Default     => Future.successful(SlipFormat.StandardName)
            }
            network <- hmac(Network, day, subject.asn + "|" + subject.region).map(IdentifierDerivation.base62(_, 2))
            tail <- hmac(Account, IdentifierPeriod.weekOf(unixtime), account).map(IdentifierDerivation.base62(_, 6)) // Q16 (b) なら 5 文字＋levelMark
          } yield Some(SlipFormat.standard(name, marker, network, tail))
      }
    case SlipMode.Checked =>
      hmac(CombinedNickname, day, combined(subject)).map(h => Some(SlipFormat.checked(pool.pick(IdentifierDerivation.index(h)))))
    case SlipMode.Vvv =>
      for {
        nick <- nickname(pool)
        region <- hmac(Region, day, subject.region).map(IdentifierDerivation.base64(_, 2))
        axes <- Future.traverse(IdentifierAxis.values.toSeq)(axisToken(day, subject.axes, _))
      } yield Some(SlipFormat.vvv(nick, marker, region, axes, ShikibetsuFormat.levelMark(subject.lv)))
    case SlipMode.Vvvvv =>
      // nick・aa・rr・env・soft を同じ形で求め、SlipFormat.vvvvv(nick, marker, SlipFormat.compact(aa, rr, env, soft))
  }
}
```

- `context.threadSettings`：`threadSettings` の段で `snapshot.settings` を入れる。スレ立ては、#16 の実装後はスレ立ての投稿で検証済みのコマンドの値（7.3 Q7）、それまでは空。
  - ただし、7.3 Q12 が決まるまでは、`IdentifierPolicy.resolve` にスレの段を渡さない（空を渡す）。スレの段を読む実装は Q12 の結論の後に入れる。
- `needsKey`・`slipKey`：`Off` 以外で鍵を使う。鍵は投稿ごとに 1 回だけ求める（未ログインの `1` は後退するが、後退の判定に鍵は要らないので、後退する投稿では求めない）。`slipKey` は `PostingService` が持つ生の `salt` を見て、空または空白だけなら失敗にする（`saltHash` からは空かどうかが分からないため）。
- `nameWith`：`Slip(Off)` では識別子の ` </b>()<b>` だけを付けない。`(@ユーザーID)` の ` </b>(@uid)<b>` と、後の段の `(主)` は今と同じく付ける（7.2 D5）。それ以外は `NameField.withIdentity`。
- `smartphoneOf`：UA 解析表の端末種別がスマートフォンを表すラベルか（7.3 Q3）。表が無ければ false。
- `Sjis.isJisX0208`：`bbs/util/SjisEncoding` の表で、コードポイントが JIS X 0208 の 2 バイト文字として表せるかを返す関数（3.5）。表は `TextDecoder("sjis")`（CP932）から作るので、NEC 特殊文字（13 区。先頭バイト 0x87）と NEC 選定・IBM 拡張文字（89 区以降。先頭バイト 0xED 以降）は除く（①・㈱ などを通さない）。
- `moderationShikibetsu`：旧モードが `checked` の板では、`Legacy(Checked)` なら表示と同じ値、`Slip` なら `legacy()` で求めた値（表示しない）。それ以外は空。`postRateCheck` はこれを使う：

```scala
mode = policy.scheme match {
  case IdentifierScheme.Legacy(m) => m
  case IdentifierScheme.Slip(_)   => ShikibetsuMode.parse(context.settings.orElse("BBS_ID_SHIKIBETSU", "checked"))
}
source = PostRateSettings.shikiSource(mode, context.cap.isDefined, context.moderationShikibetsu)
```

```scala
// AdminHandler の板設定の保存（抜粋）
case "save" =>
  val settings = blank(data.settings)
  validateCreationSettings(settings)
  // 前の SETTING.TXT は saveCreationLimit と同じく R2 から読む（無ければ既定の設定の文字列）
  IdentifierSettingsCheck.check(previous, BbsSettings.create(settings, boardId), Sjis.isJisX0208).left.foreach(error => fail(message(error)))
  // 以下は既存の保存
```

- ハッシュの呼び出し（鍵の導出 1 回を除く）：`1` は 2〜3 回（表示名をニックネームにするとき 3 回。後退時は従来の 16 桁方式の 4 回）、`vvv` は 7 回、`vvvvv` は 5 回。旧モードが `checked` の板では、`BBS_SLIP` の方式でも規制用の値に 4 回足す。今の `phoebe`（7 回）と同程度。

3.5 業務ルール

- `IdentifierPolicy.resolve`
  - `BBS_SLIP`：`thread.get("BBS_SLIP").map(_.trim).flatMap(SlipMode.parse)` → 板 → 既定（スレの段は 7.3 Q12 の後。#74 の「許可する方式の集合」は 7.3 Q21）。空・知らない語・未公開の語（`vvvv`・`vvvvvv`）・`VVV`・`metadent` は無いものとして次の段へ。
  - 既定：切替前は `IdentifierScheme.Legacy(ShikibetsuMode.parse(merged.orElse("BBS_ID_SHIKIBETSU", "checked")))`。切替の PR で `Slip(Standard)` にする。
  - `BBS_ASN_NICKNAMES`：スレの `parse` が `Right(Some)` なら `Explicit`、`Right(None)`・`Left` なら板、同様に無ければ `Default`。
- `IdentifierSettingsCheck.check`：前の SETTING.TXT と比べ、値が変わったキーだけを見る（7.3 Q20）。`BBS_SLIP` が空でなく `parse` できないとき、`Unreleased` の語なら `UnreleasedSlip`、それ以外は `UnknownSlip`。`BBS_ASN_NICKNAMES` の `parse` が `Left` なら `InvalidNicknames`。
- `AsnNicknamePool.parse`
  - 区切りは半角カンマ `,` だけ。全角の `、` は区切りにしない（項目の文字として不正になる）。
  - 各項目は前後の空白（半角・全角）を除く。空は捨てる。重複は最初を残す。
  - 文字数はコードポイントで数え、1〜16。
  - 使える文字（暫定方針 Q6）：ASCII 英数字 `A-Z a-z 0-9`、または JIS X 0208 で表せる文字のうち次を除くもの。除くもの：空白（全角空白を含む）、区切りに使う記号の全角形（`，`・`、`・`＝`）、キャップ・トリップ・識別子の印に紛らわしい記号（`★`・`☆`・`◆`・`◇`。7.3 Q6）。ASCII の記号（`<`・`>`・`&`・`"`・`'`・`(`・`)`・`,`・`=`・`*` など）、制御文字、半角カナ、絵文字は不正。
  - 項目数は重複と空を除いた後で 256 まで。
- 期間と板
  - 日：`IdentifierPeriod.day`（日本時間の 0 時区切り。`BBS_ID_RESET` を読まない）。
  - 週：`floor((unixtime + 32400 + 3 * 86400) / 604800)`（日本時間の月曜 0 時区切り。1970-01-01 は木曜）。7.3 Q14 で月にする場合は、日本時間の暦月の番号（年 × 12 ＋ 月）を日の番号から暦の計算で求める純粋関数にする。
  - 板：`BoardId.create(context.form.bbs)`（物理板 ID。`BBS_ID_GROUP` を読まない）。
- 派生値
  - メッセージは `"3ch-slip/1|" + disclosure + "|" + mode + "|" + attribute + "|" + board + "|" + period + "|" + value.length + ":" + value`。
  - ニックネームの添字は `index(hmac)`（48 bit）を件数で割った余り。偏りは無視できる。
  - `base64` は旧方式と同じ集合（`A-Z a-z 0-9 + /`）、`base62` は英数字。どちらも 48 bit の値を基数で順に割って作る（`base62` の 6 文字は 62^6 ≒ 5.7×10^10 通りで、48 bit に収まる）。
  - `1` の前半は AS と県をまとめた 1 つの値から 2 文字（暫定方針「ASN/県由来」。7.3 Q18）。後半は内部のアカウント識別情報から週ごとに 6 文字（7.3 Q14〜Q16）。
  - 端末 5 軸（`vvv`）：欠損した軸は今と同じく `000`。それ以外は軸ごとに `Axis(axis)` の HMAC を 3 文字。
  - `checked` の結合値：AS・県・5 軸の値（欠損は空）を `|` で連結。Lv は混ぜない。
  - `vvvvv` の `dddd`：前 2 文字は端末・環境（E・G 軸）、後 2 文字はソフトウェア（F・Z・X 軸）から（暫定方針 Q10）。
  - Lv 表示（`vvv`）：`ShikibetsuFormat.levelMark(lv)`。`1` の Lv は 7.3 Q16。
- 専ブラの印（暫定方針 Q3。細目は 7.3 Q3）
  - `form.isMonazilla` が false なら空。true なら `W`。true で UA 解析表の端末種別がスマートフォンなら `WW`。
  - `1`・`vvv`・`vvvvv` の表示名・ニックネームの直後に付ける。`checked` と `off` には付けない。
- 書式（例）
  - `1`：`ﾜｯﾁｮｲ 82-f3b8AA`、専ブラなら `ﾜｯﾁｮｲW 82-f3b8AA`、プールを明示した板なら `船見 82-f3b8AA`
  - `checked`：`船見`
  - `vvv`：`船見W H5-ab8cd3e2a9c90ae*`
  - `vvvvv`：`船見W aB3c-9DeF`
  - 国コードは出さない（暫定方針 Q3）。
- スレ立て時の書き写し：`NotCopiedToThread` に `BBS_SLIP`・`BBS_ASN_NICKNAMES` を足す。

# 4. UI・画面項目

4.1 UI

- 投稿の画面：構成・部品は変えない。名前欄の識別子の文字が変わるだけ。
- 管理画面（板の SETTING.TXT の保存）：既存の誤りの表示（`fail` の文）で、識別子の設定の誤りを出す。新しい部品は無い。
- `vvvv`・`vvvvvv` の投稿前の告知は、その方式を公開するときに別に設計する（暫定方針 Q1）。

4.2 画面項目

管理画面の SETTING.TXT の誤りの文

- 表示・入力形式：既存の誤りの表示
- データ型：文字列
- データ取得元・設定先：`IdentifierSettingError` から作る
- 表示・入力条件：保存した SETTING.TXT の `BBS_SLIP`・`BBS_ASN_NICKNAMES` が不正なとき
- 初期値：該当なし
- 入力制約：文の案（実装で調整する）
  - `UnknownSlip`：「BBS_SLIP の値が正しくありません。1・off・checked・vvv・vvvvv のどれかを書いてください。」
  - `UnreleasedSlip`：「BBS_SLIP の vvvv・vvvvvv はまだ使えません。」
  - `InvalidNicknames`：「BBS_ASN_NICKNAMES が正しくありません。」に理由（件数・文字数・使えない文字）を足す。

4.3 イベント・操作

板設定の保存

- 発生条件：管理者が板の設定画面で保存する（既存）
- 呼び出す関数・API：`IdentifierSettingsCheck.check`
- 画面への反映：誤りがあれば保存せず、4.2 の文を出す。誤りが無ければ今と同じ。
- 画面遷移：今と同じ

4.4 画面状態

該当なし（新しい画面状態は無い。誤りの表示は既存のもの）。

# 5. 異常系

保存済みの設定の誤り（`BBS_SLIP`）

- 発生箇所：`IdentifierPolicy.resolve`
- 発生条件：知らない語・未公開の語・大文字・空（管理画面の検証を入れる前に保存された値、または R2 を直接書いた値）
- エラー型・例外：なし（`SlipMode.parse` が None）
- 処理継続・中断：継続。次の段の値を使う。
- 利用者への通知：なし（投稿者の責任ではないため）。
- データ・システム状態への影響：なし。
- 復旧方法：板管理者が SETTING.TXT を直す。

保存済みの設定の誤り（`BBS_ASN_NICKNAMES`）

- 発生箇所：`AsnNicknamePool.parse`
- 発生条件：257 件以上、17 文字以上の項目、使えない文字
- エラー型・例外：`Left(NicknamePoolError)`
- 処理継続・中断：継続。その段を丸ごと無いものとして次の段（最後は既定プール）を使う。
- 利用者への通知：なし。
- 復旧方法：板管理者が直す。スレの値は staff がスレコマンドで消す（#16）。

管理画面での設定の誤り

- 発生箇所：`AdminHandler` の板設定の保存
- 発生条件：3.5 の `IdentifierSettingsCheck` の誤り
- エラー型・例外：`Left(IdentifierSettingError)` を既存の `fail` に変える
- 処理継続・中断：中断。保存しない。
- 利用者への通知：4.2 の文。
- データ・システム状態への影響：なし（保存しない）。
- 復旧方法：管理者が値を直して保存し直す。保存済みの SETTING.TXT に `vvvv` などが既にある板は、その行を直さないと保存できない。

秘密値が無い

- 発生箇所：`slipKey`
- 発生条件：`salt` が空（環境の設定漏れ）
- エラー型・例外：Future の失敗（設定の誤りを表す例外。秘密値の中身はログに出さない）
- 処理継続・中断：`BBS_SLIP` の方式では中断。従来の方式（`BBS_ID_SHIKIBETSU`）は今と同じ動き。
- 利用者への通知：今の想定外の障害と同じ応答。
- データ・システム状態への影響：書き込み前なので無し。
- 復旧方法：Wrangler の secret（ローカルは `.dev.vars`）に `salt` を設定する。
- 注意：既定を `1` に切り替えた後は、`salt` が無いと全板で（キャップと `off` 以外の）投稿が失敗する。切替の PR で、開発環境の起動確認（`scripts/ci-dev-smoke.mjs`）とドキュメントに `salt` の設定を必須として書く。

HMAC の失敗

- 発生箇所：`Hasher.hmacSha256Hex`
- 発生条件：WebCrypto の障害（通常は起きない）
- エラー型・例外：Future の失敗
- 処理継続・中断：中断。`PostingService.post` の想定外の障害として扱う（拒否ではない）。
- 利用者への通知：今と同じ障害応答。
- 復旧方法：再投稿。

接続元の情報の欠け

- 発生箇所：`PostingService.initial`（既存）
- 発生条件：Cloudflare の `asn`・`region` が無い
- 処理継続・中断：継続。今と同じ既定値（AS は `0000`、県は `catv?`）で派生するので、該当する投稿者は同じ板・同じ日に同じニックネーム・前半 2 文字・県トークンになる（今の識別子と同じ性質）。

UA 解析表の読み込み失敗

- 既存のまま（最後に読めた表、無ければ `000`）。専ブラの印はスマートフォンと判定できないので `W` になる。

# 6. 非機能要件

性能・スケーラビリティ

- 1 投稿あたりの HMAC は最大 8 回（鍵の導出＋`vvv`）、規制用の値の SHA-256 系が最大 4 回。WebCrypto の非同期呼び出しで、今の `phoebe` と同程度。R2・DO の追加の読み出しは無い。

可用性・信頼性

- 保存済みの不正な設定で投稿を止めない（5 章）。秘密値が無いときだけは、新しい方式の投稿を失敗にする（安全側）。

セキュリティ

- 鍵は既存の秘密値 `salt` から目的別に導いた `slipKey`。鍵を知らない者が AS・県・内部 ID から識別子を逆算できない。秘密値が無いときに別の値で代わりに作らない。
- 方式・属性・開示範囲ごとにメッセージを分け、同じ投稿者でも方式・属性が違えば別の値にする。
- どの方式も生の AS・県・IP・内部 ID を出さない。`1` の後半は内部 ID から作るが、HMAC の出力の 6 文字だけを出す。
- 他のサーバーへの配送（#11）では、描画した識別子だけを渡し、生の内部 ID・ネットワーク属性・他の方式の値は渡さない（暫定方針）。
- 専ブラ・スマートフォンの印は UA などの申告に基づく表示で、信頼情報として使わない。
- ニックネームは HTML に効く文字と紛らわしい記号を使えないので、dat・Web の出力を壊さず、キャップやトリップに似せられない。
- 鍵・salt・生の属性をログ・応答・設計書に出さない。

保守性・拡張性

- 方式の判定・書式は common の純粋関数に置き、単体テストで固定する。`vvvv`・`vvvvvv` を公開するときは、`SlipMode` の case、開示範囲 `Network`、描画、告知の UI を足す。

互換性

- dat の 5 フィールド・区切り・名前欄の ` </b>(...)<b>` の形は変えない。Shift_JIS 変換は既存のまま。
- 既定の切替前は既存の板の識別子は変わらない。切替の PR で変わる（過去の dat はそのまま）。
- 連投規制の `shiki` には表示用の識別子を渡さず、`BBS_SLIP` を書いても従来の `checked` の値で今と同じく照合する（7.2 D6）。

アクセシビリティ

- 該当なし（画面の構造を変えない）。

運用・監視

- 秘密値が無いときの失敗は、秘密値の中身を含めずに Workers のログに残す。設定の誤りは管理画面の保存で知らせる。

リソース・コスト

- 追加のストレージ・リクエストは無い。

# 7. その他

7.1 テスト観点

- 正常系
  - `SlipModeSuite`：公開済みの 5 語、`vvvv`・`vvvvvv`・`VVV`・`metadent`・空・`vv` は None、`Unreleased`。
  - `AsnNicknamePoolSuite`：既定プール（11 件）、`赤座,歳納`、前後空白・全角空白、空の項目、重複、`pick` の余り。
  - `IdentifierPolicySuite`：スレ → 板 → 既定の各段、スレが空・不正・未公開なら板、両方無ければ従来方式、`Explicit` と `Default`。
  - `IdentifierSettingsCheckSuite`：各誤り、キーが無い・空なら通る。
  - `IdentifierPeriodSuite`：日本時間の日・週の境界（日曜 23:59:59 と月曜 0:00:00、1970-01-05）。
  - `IdentifierDerivationSuite`：メッセージの形、`index`・`base64`・`base62` の境界、方式・属性・板・期間・値のどれかを変えると別のメッセージになること。
  - `SlipFormatSuite`：各方式の文字列、印の 3 通り。
  - `PublicIdentifierRendererSuite`（固定の Hasher）：同じ入力で同じ識別子。`1` の前半は日で変わり後半は同じ週の中で変わらない。週が変わると後半が変わる。`account` が無いと None。`Explicit` のときだけ `1` の表示名がニックネームになる。`checked` が Lv で変わらない。欠損軸の `000`。同じ投稿者の `vvv` と `vvvvv` と `1` のトークンが一致しない。
  - `PostingServiceSuite`：板の `BBS_SLIP=1` と `vvv`、スレの上書き、未ログインの `1` が従来の 16 桁方式になる、`off` で識別子の `()` が付かず `(@uid)` は付く、キャップは `★`、専ブラの `W`・`WW`、連投規制の `shiki` に旧 `checked` の値が入る、`salt` が空だと `BBS_SLIP` の板の投稿が失敗し従来方式の板は通る。
  - `AdminHandlerSuite`：`BBS_SLIP=vvvv`・`BBS_SLIP=x`・不正なプールの保存が拒否され、R2 に書かれない。
  - `HasherSuite`（workerd）：`hmacSha256Hex` が RFC 4231 の既知の値と一致する。
  - `PublicIdentifierRendererSuite` の追加：同じアカウントでも板・方式が違えば後半が違う。長さの前置が非 ASCII の値でも区切りを曖昧にしない。`IdentifierPeriod.dayOf` が `DateSalt.window(_, "86400")` と同じ番号になる。
  - `PostingServiceSuite` の追加：`salt` が空でも `off` と未ログインの後退は通る。`BBS_SLIP` の無い板では従来の 16 桁方式がバイト単位で今と同じ（golden を変えない）。
  - `AdminHandlerSuite` の追加：保存済みの `BBS_SLIP=vvvv` を変えずに他の行を保存すると通る（Q20 (a)）。
- 異常系：プールの 257 件・17 文字・`<`・`&`・`(`・`★`・半角カナ・制御文字・絵文字・JIS X 0208 に無い漢字・CP932 だけにある文字（①・㈱）で板に下がる。HMAC の失敗で Future が失敗する。
- 端末情報の欠け：未ログイン、認証済で端末ハッシュが無い（UA 解析に下がる）、UA 解析表が無い（E・F・G が `000`。印は `W`）。部分一致（5 軸のうち一部だけ同じ投稿者同士で、同じ軸のトークンだけが一致する）。`1` が端末情報を使わないこと（端末ハッシュの有無で `1` の値が変わらない）。
- 境界値：プール 1 件と 256 件、項目 1 文字と 16 文字、日本時間の日・週の境界。
- 業務ルール：同じ AS が板 A と板 B で別のニックネームになりうる、別の AS が同じニックネームになりうる（1 件のプール）。
- 不変条件：どの方式の出力にも生の AS・県・内部 ID が含まれない。
- 状態遷移：板の `BBS_SLIP` を変えても、それ以前の dat は変わらない（統合テスト）。
- データ整合性：スレ立てで `BBS_SLIP`・`BBS_ASN_NICKNAMES` がスレ設定に書き写されない。
- 並行実行：該当なし（2.4）。
- 既存機能への影響
  - `BBS_SLIP` の無い板で、既存の `PostingSnapshotSuite`・`PostingSuite`・golden が変わらない。
  - Monazilla：Shift_JIS の dat に `ﾜｯﾁｮｲ`・`W`・`WW` と既定プールの漢字が数値文字参照にならずに出る（workerd の統合テスト）。
  - 認証・BAN・スレ立て規制：入力が変わらない（`BBS_SLIP` の有無で `ThreadCreationLimit`・`ModerationInput`・認証の結果が同じ）。

7.2 設計上の判断

- D1 新しい方式を `BBS_ID_SHIKIBETSU` の値に足さず、別キー `BBS_SLIP` にする
  - 採用：別キー。#74 が「Retain the traditional `BBS_SLIP` naming」と指定し、#16 の設計もそのキーで権限を決めている。従来の 16 桁方式は `BBS_ID_SHIKIBETSU` のまま残す（暫定方針 Q2）。
- D2 派生の範囲を物理板と日本時間の期間に固定する
  - 採用：新しい方式は `BBS_ID_GROUP`・`BBS_ID_RESET` を読まない（暫定方針 Q4）。`1` の後半だけは週の番号を使う。
- D3 鍵付きハッシュを HMAC-SHA-256 にし、目的別の鍵を使う
  - 採用：`Hasher` に `hmacSha256Hex` を足し、`saltHash` から識別子専用の鍵 `slipKey` を導く（2.3）。秘密値が無ければ作らない。
  - 代替：PHOEBE の設計の「板別・週毎のランダム salt」を保存して使う（7.3 Q17）。保存先が要るので #112・#72 の DB の変更に依存する。
- D4 ニックネームの選択とトークンに 48 bit を使う
  - 採用：16 進 12 桁を `Long` に読む（Scala.js の `Long` は 64 bit を模擬するので正確）。`Double` を経由しない。
- D5 `off` では識別子の ` </b>()<b>` を付けない（`(@ユーザーID)`・`(主)` は付ける）
  - 採用：#74 の表の `off` は「(no identifier)」。今の `BBS_ID_SHIKIBETSU=d` の空の `()`（KB-09）は既存の板の dat の互換のため残すが、新しい方式には持ち込まない。
- D6 連投規制の `shiki` に表示用の識別子を渡さない
  - 問題：今の `postRateCheck` は `BBS_ID_SHIKIBETSU=checked`（既定）なら名前欄の識別子をそのまま照合に使う。`BBS_SLIP` の板でそのままにすると、新しい表示用の文字列が照合に入る。
  - 採用：表示とは別の規制用の値 `moderationShikibetsu` にし、旧モードが `checked` の板では従来の `checked` の値を表示せずに求めて使う（暫定方針 Q11）。新しい PHOEBE 側の規制は人間の設計に従う。
- D7 識別子を Thread DO のロックの中で描画し直さない
  - 採用：識別子は表示だけで、規制・認証に使わない。ロックの中で描画すると UA 解析表・HMAC を DO に持ち込むことになる。
- D8 保存済みの不正な設定は段ごとに捨てて次の段に下がる。書くときは誤りにする
  - 採用：#74「Invalid values must not cause posting failures」と暫定方針 Q6。不正な項目だけを捨てる案は、打ち間違いでプールが黙って変わるので採らない。
- D9 `IdentifierSubject` を `PostingIdentity` から作る
  - 採用：#74「Integrate it into `PostingIdentity`」。描画の純粋関数は common にあり、bbs/domain の型に依存できないので、入力は common の `IdentifierSubject` にする。結果は `PostingIdentity` や Account に保存しない。
- D10 `1` は端末情報を使わない
  - 採用：暫定方針 Q9「新 PHOEBE では信頼済 OAuth で端末情報を取らないため、端末必須設計にしない」。前半は AS・県、後半は内部のアカウント識別情報だけで作る。
- D11 未公開の方式を enum に入れない
  - 採用：`vvvv`・`vvvvvv` は `SlipMode` の case にせず、管理画面とコマンドで「未対応」と知らせるための語の集合 `Unreleased` だけを置く。描画の無い case を作らない（AGENTS.md の未使用コードの規則）。
- D12 JIS X 0208 の判定を呼び出し元から渡す
  - 採用：Shift_JIS の表は `bbs/util/SjisEncoding` にあり、common の純粋関数から使えない。`parse` などに判定関数を渡し、規則は common に置く。

7.3 未決事項・確認事項

2026-12-16 の暫定方針で方向が決まったものは「方針」として残す。最終確定は人間のレビューで行う。

- Q1 段階分け（`vvvv`・`vvvvvv`）
  - 方針：別段階。初期段階では公開しない。管理画面とコマンドから新しく設定できないようにする。→ 1.1・3.5・4.2・D11 に反映。
- Q2 既定の方式
  - 方針：新しい標準を `BBS_SLIP=1` とする（暫定）。`off`・`checked`・`vvv`・`vvvvv` は別の方式として残し、従来の 16 桁方式も残す。全板の既定の切替は、12 月のリリース判断に合わせた独立した PR にする。既存の設定と dat は遡って変えない。→ 1.1・3.5 に反映。
- Q3 `W` と国コード
  - 方針：`W` は Monazilla 経由の表示用の印、スマートフォンなら `WW`（暫定）。UA だけの不確実な判定を信頼情報にしない。国コードは初期段階では出さない。
  - 確認したいこと：
    - (i) 印を付けるのは専ブラ経由の投稿だけで、Web 版のスマートフォンには付けない、でよいか（本書はそう読んだ）。
    - (ii) スマートフォンの判定は UA 解析表の端末種別（R2 の `ua-profiles.json` のラベル）で行い、表のラベルのどれをスマートフォンとみなすかは表のデータで決める、でよいか。代わりに Client Hints の `Sec-CH-UA-Mobile` を使う案もあるが、専ブラは送らないことが多い。
    - (iii) 印を付ける方式は `1`・`vvv`・`vvvvv`（表示名・ニックネームの直後）でよいか。
  - 推奨：(i)〜(iii) とも上のとおり。
  - 注意：`1` で後退した従来の 16 桁方式には `JP.` の国コードが残る（従来の書式のまま。国コードを出さないのは新しい方式だけ）。それでよいか。
- Q4 派生の範囲・文字集合・鍵（2026-12-19：「旧 `BBS_ID_RESET` は新方式に適用しない」は、再構成案の `UUUUUU` だけ `BBS_ID_RESET` を使う案と食い違う。Q24 で整理する。`BBS_ID_GROUP` は引き続き新方式に適用しない）
  - 方針：旧 `BBS_ID_GROUP`・`BBS_ID_RESET` は新しい方式に適用しない。`1` は英数字（Base62 等）、`checked`・`vvv`・`vvvvv` は従来の文字集合（Base64）。ドメイン分離した秘密鍵の HMAC を使い、秘密値が無いときに公開鍵や生の値で代わりに作らない。→ 2.3・3.5・5 章・D2・D3 に反映。
- Q5 既定プール
  - 方針：11 件の既定プールを採用。`1` の既定の表示名は `ﾜｯﾁｮｲ` で、ニックネームは `BBS_ASN_NICKNAMES` の明示で選ぶ。→ `NicknameSource` に反映。
  - 注意：`checked` はニックネームだけを出すので、既定プールでは 1 つの板で 11 通りしか見分けられない。
- Q6 プールの検証
  - 方針：半角カンマ区切り、トリム・重複除去、最大 256 件・16 文字、安全な JIS X 0208 相当＋ASCII 英数字を許す。制御文字・区切り・HTML のメタ文字は拒否。保存済みの無効な設定は段ごと後退、コマンドは明示的な誤り。→ 3.5・D8・D12 に反映。
  - 確認したいこと：「安全な」の範囲として、空白・区切り記号の全角形（`，`・`、`・`＝`）と、キャップ・トリップに紛らわしい `★`・`☆`・`◆`・`◇` を除く案（3.5）でよいか。半角カナは JIS X 0208 ではないので、プールに `ﾜｯﾁｮｲ` のような半角カナは書けない（全角の `ワッチョイ` は書ける）。それでよいか。
  - 推奨：上のとおり。
- Q7 スレ立てのコマンドで決めた方式を >>1 に効かせるか
  - 方針：作成時に有効な設定を >>1 の表示にも適用する。→ 3.3 `IdentifierPolicy.resolve` の `thread` に反映（#16 の実装で繋ぐ）。
- Q8 #16 との順序とコマンドの規則
  - 方針：描画を先に設計・実装し、#16 で有効な方式（`1`・`off`・`checked`・`vvv`・`vvvvv`）と `BBS_ASN_NICKNAMES` の設定コマンドを繋ぐ。スレ立て人はスレ立てのときだけ、staff は権限の範囲内。空の値による解除は staff だけ。コマンドの値のカンマの前後に空白は書けない（誤りにする）。→ 7.4 に #16 側で必要な変更を記録。
- Q9 アカウント連携の `A` と置き換え
  - 方針：旧 `vvv` の追加設計として保留。新しい PHOEBE では信頼済みの OAuth で端末情報を取らないので、端末情報を必須にしない。→ D10。
- Q10 短縮 ID の `dddd` の分け方
  - 方針：旧 `vvvvv` の E・G と F・Z・X の分け方を暫定で採用。`1` とは別。
- Q11 連投規制の `shiki`
  - 方針：表示から分離し、移行前は従来の `checked` と同じ規制の入力を保つ。新しい PHOEBE 側の規制は人間の設計に従う。→ D6。
- Q12 既存スレに書き写された値
  - 方針：本番の SETTING.TXT を事前に確認する。既存の書き写された値を無条件に新しい `BBS_SLIP` の上書きと解釈せず、明示した設定との区別・移行を検討し、確認の後に決める。
  - 選択肢（確認の後に選ぶ）：
    - (a) 本番の SETTING.TXT に 2 キーが無ければ、書き写された値は存在しないので、スレの値をそのまま上書きとして読む。
    - (b) 2 キーがあった板は、実装の時点より前に立ったスレ（スレキーの作成時刻で判定。境界の時刻は実装の PR で定数にする）のスレの値を読まない。
    - (c) #16 のコマンドで書いたことを示す印をスレ設定に足す（スレ設定の保存内容が変わるので、#72 との調整と移行の計画が要る）。
  - 推奨：確認の結果が「無い」なら (a)、「ある」なら (b)。(c) は保存内容の変更になるので避ける。確認が済むまで、本項に関わる実装（スレの値の読み出し）は進めない。
- Q13 ドキュメント
  - 方針：`docs/posting-identifier.md` に書く。
- Q14 `1` の後半の周期（2026-12-19：再構成案で `BBS_ID_RESET` による制御に置き換わる見込み。Q24・Q29）
  - 質問：暫定方針は「少なくとも 1 週間、暫定目標 1 か月」、PHOEBE の設計は「週毎」。どちらにするか。
  - 選択肢：(a) 週（日本時間の月曜 0 時区切り）、(b) 暦月（日本時間の 1 日 0 時区切り）、(c) 固定の 28 日など。
  - 推奨：(a)。PHOEBE の設計と揃い、「少なくとも 1 週間」を満たす。(b) にする場合も `IdentifierPeriod` に月の関数を足すだけで済む。
  - 利用者の備考（2026-12-16）：さんGなど一部の板では後半も 1 日ごとに変えたい。別の設定を設けるか、`BBS_SLIP` の値を足す（`=2` など）。→ Q22。
  - 注意：周期の境界では、前半と後半がともに変わる。境界をまたいで同じ人かどうかは見分けられない（意図どおり）。
- Q15 `1` の後半の元にする内部識別情報と後退の条件
  - 質問：PHOEBE の設計は正式登録の `username` を元にするが、今のコードに `username` と Client-ID 認証は無い（#112 で設計中）。本 Issue の実装では、認証主体の内部キー `accountKey`（公開しない値）を元にし、ログインしていない投稿者を従来の 16 桁方式に下げる、でよいか。
  - 補足：PHOEBE の設計では、正式登録前のアカウント（`username` がまだ無い）も後退の対象になる。今のコードではログイン済みのアカウントをすべて「持つ」とみなすので、(a) の間は正式登録前に当たる人も `1` の後半が出る。
  - 選択肢：(a) 今は `accountKey`、#112 の実装で `username`（または正式登録のアカウントの内部 ID）に差し替え、Client-ID 認証の投稿者を後退の条件に足す、(b) #112 の実装を待って `1` を実装する。
  - 推奨：(a)。`accountKey` はアカウントごとに変わらず公開されない。差し替えると後半の値が一度変わるが、周期の境界で変わるのと同じ性質で、過去の dat は変わらない。差し替えのときはメッセージの版を上げる。
- Q16 `1` の後半の Lv の表示
  - 質問：PHOEBE の設計は「識別 ID の後半部分末尾に 0〜9・`*` で Lv を表示」とするが、暫定方針の例 `82-f3b8AA` は末尾が英字で、Lv の位置が読み取れない。
  - 選択肢：(a) 後半 6 文字はすべて内部識別情報から作り、Lv を出さない、(b) 後半の 5 文字を内部識別情報から作り、6 文字目を Lv（`0`〜`9`・`*`）にする、(c) 6 文字の後に Lv を足して 7 文字にする。
  - 推奨：(b)。PHOEBE の設計と例の 6 文字の両方に合う。Lv は変わりうるので、同じ人でも Lv が上がると末尾だけ変わる。判断に迷うので、人間に決めてほしい。
- Q17 鍵の作り方（PHOEBE の設計との差）
  - 質問：PHOEBE の設計は「板別・週毎のランダム salt」とする。本書は保存先を作らないため、秘密値から (板, 週) を混ぜた HMAC で導く。この差を受け入れるか。
  - 選択肢：(a) 本書の導出のまま、(b) #112・#72 の DB でランダム salt を保存してから `1` を実装する。
  - トレードオフ：(a) は保存が要らず、どの Worker でも同じ値になる。秘密値が漏れると過去の週の値も再計算できる。(b) は週ごとの salt を消せば過去の値を再計算できなくなるが、保存と生成の競合の扱いが要る。
  - 推奨：(a)。本 Issue では DB を変えない（暫定方針）。(b) にする場合は #112 で設計し、本書の `Account` の属性の導出だけを差し替える。
- Q18 `1` の前半の材料
  - 質問：「ASN/県由来の日替わり」の 2 文字を、AS と県をまとめた 1 つの値から作る案でよいか。代わりに 1 文字ずつ AS・県から作る案もある。
  - 推奨：まとめた 1 つの値。1 文字ずつだと、県だけ・AS だけの一致が見え、開示の度合いが上がる。
- Q22 後半を日替わりにする板（さんGなど）（2026-12-19：保留。再構成案では、さんGなどの日替わりは板の `BBS_ID_RESET=86400` で表せるので、`BBS_SLIP=2` は不要になる見込み。Q24 の結論で閉じる）
  - 質問：一部の板で `1` の後半 6 文字を 1 日ごとに変えたい（利用者の備考）。どう設定するか。
  - 選択肢：
    - (a) `BBS_SLIP=2` を足す。`1` と同じ書式で、後半の周期だけ日にする。`SlipMode` に `Daily("2")` の case を足し、HMAC のメッセージの方式の欄で `1` と値を分ける。
    - (b) 別の設定（例：`BBS_SLIP_ACCOUNT_RESET=daily`。キー名は要確認）を足し、`1` の後半の周期を板・スレで選べるようにする。
  - 推奨：(a)。解決する設定が `BBS_SLIP` の 1 つのままで、#16 のレジストリにも値を 1 つ足すだけで済む。(b) は周期だけの設定が増え、`1` 以外の方式では意味を持たない組み合わせができる。
  - 決まるまでは、どちらも実装しない。(a) に決まれば、`SlipMode`・`IdentifierSettingsCheck`・#16 のレジストリ（スレ立て人が選べる値に含めるか）・テストに足す。
- Q19 後退した識別子に専ブラの印を付けるか
  - 質問：`1` の板で未ログインの投稿者は従来の 16 桁方式に下がる。専ブラの投稿者の多くは未ログインなので、後退した識別子に印が無いと、`W`・`WW` はほとんど出ない。
  - 選択肢：(a) 付けない（従来の書式を変えない）、(b) 従来の識別子の後ろに半角空白と印を付ける（例 `JP.AA.CC DD-XXXXXXXXXXXXXXXX W`）、(c) `1` の板だけ、後退した識別子の前に `ﾜｯﾁｮｲ[印] ` を付ける。
  - 推奨：(b)。従来の識別子の部分はそのままで、`1` の板で印の意味が揃う。`BBS_SLIP` の無い板（従来の方式）には付けない。
- Q20 管理画面で拒否する範囲
  - 質問：暫定方針は「未対応値を管理者・コマンドから新規設定できないようにする」「コマンドは明示エラー」。管理画面の保存で、SETTING.TXT に既にある不正な値・`vvvv` も保存のたびに拒否するか。
  - 選択肢：(a) 前の SETTING.TXT と比べ、新しく書いた・書き換えたキーだけを拒否する（保存済みの値は投稿のときに無視される）、(b) 保存のたびに全体を検証し、既存の不正な行も直さないと保存できない。
  - 推奨：(a)。暫定方針の「新規設定」に合い、本番の SETTING.TXT の確認（Q12）の前でも、既存の板の保存を止めない。前の SETTING.TXT の読み出しは既存の `saveCreationLimit` と同じ方法で行う。
- Q21 許可する方式の集合
  - 質問：#74 は「許可する方式の集合でスレ・板の設定を解決する」とする。本書は、誰がどの方式を書けるかを #16 のコマンドの権限（スレ立て人はスレ立てのときだけ、未公開の方式は誰も書けない）と管理画面の検証で決め、解決はスレ → 板の上書きにしている。板ごとに許す方式を変える設定（キー名を含む）が要るか。
  - 推奨：今は要らない。#16 の権限と未公開の方式の拒否で、ネットワーク情報を出す方式を誰も選べない。板ごとの集合が必要になったら、キーの名前と既定を決めてから足す（使わない設定を先に作らない）。

- Q23 ID 欄の置き場所
  - 質問：#74 の 2026-12-17 の案「(ﾜｯﾁｮｲWW) / ID: UUUUUU…」の `ID:` を、dat の日付欄に戻すか。[トリップ・ID廃止とスレ主表示.md](../トリップ・ID廃止とスレ主表示.md) は日付欄の `ID:xxxxxxxx` を廃止し、日付欄を日付だけにしている。
  - 選択肢：(a) 日付欄に ` ID:UUUUUUAR` を戻す（専ブラの ID 抽出・ID の色分けがそのまま使える。廃止の文書を改訂する。dat の 5 フィールドは変わらない）、(b) 名前欄の識別子の中に入れる（例 `(ﾜｯﾁｮｲWW f3b8AAkR)`。日付欄は今のまま）、(c) Web 版だけに出し、dat には出さない。
  - 推奨：(a)。「旧3chと同じくID末尾につける」の意図に最も近く、専ブラで ID として扱われる。廃止の理由は「IP ベースで識別子として弱い」ことで、今回の `UUUUUU` はアカウント由来なのでその理由に当たらない。ただし日付欄の互換（Monazilla の解析、`BBS_ID` の扱い）に関わるので、人間に決めてほしい。
- Q24 `BBS_ID` と `BBS_ID_RESET` の役割
  - 質問：案は `UUUUUU` の周期を「`BBS_ID` / `BBS_ID_RESET`」で制御するとする。今のコードは `BBS_ID` を読まず（既存のスナップショットに `BBS_ID = off` の板がある）、`BBS_ID_RESET`（既定 86400）は従来の 16 桁方式の日付窓に使っている。
  - 選択肢：(a) `BBS_ID` は ID 欄を出すか（`on`・`off`）、`BBS_ID_RESET` は `UUUUUU` の周期。従来方式の日付窓と同じキーを共有する、(b) 新しいキー（例 `BBS_ID_ACCOUNT_RESET`）を足し、従来方式の `BBS_ID_RESET` と分ける。
  - 推奨：(a)。案の文言どおりで、さんGなどは `BBS_ID_RESET=86400` で日替わりにでき、Q22 の `BBS_SLIP=2` が要らなくなる。既存の板の `BBS_ID_RESET` が新しい方式の周期にもなるので、切替の前に本番の値を確かめる（Q12 と同じ確認でよい）。既存の `BBS_ID = off` の板で ID 欄を出さなくなる点も、切替の前に確かめる。
- Q25 未認証の投稿者
  - 質問：再構成案の例は公開アカウントと認証のみだけ。未認証の投稿者の名前欄と ID 欄をどうするか。PHOEBE の設計は「username を持たない未認証・Client-ID 認証利用者は従来の 16 桁識別子」とするが、例では認証のみ（`aid`）にも `UUUUUU` がある。
  - 選択肢：(a) 名前欄は従来の 16 桁方式、ID 欄は出さない、(b) 名前欄は `(ﾜｯﾁｮｲ[印] 端末トークン)`、ID 欄は出さない、(c) ID 欄を IP などから作る（廃止の理由に当たるので推奨しない）。
  - 推奨：(a)。PHOEBE の設計に合い、IP 由来の ID を復活させない。認証のみが `aid` で `UUUUUU` を持つことは例に従い、PHOEBE の設計の「Client-ID は 16 桁」とは、Client-ID 認証を #112 で入れるときに揃える（人間に確認したい）。
- Q26 `BBS_SLIP` の値の名前
  - 質問：2026-12-16 の暫定方針の新しい標準 `BBS_SLIP=1`（`ﾜｯﾁｮｲ NN-UUUUUU`）と、2026-12-17 の「vvv: 旧3chと同じく…」の案は、どちらも `ﾜｯﾁｮｲ`＋アカウント由来の `UUUUUU` で、同じものを指しているように読める。再構成案を新しい標準とし、値の名前を `1` にするか、`vvv` の意味を置き換えるか。
  - 選択肢：(a) 再構成案を `BBS_SLIP=1` とし、#74 の表の `vvv`（ニックネーム＋端末トークン）はそのまま別の方式として残す、(b) `vvv` を再構成案の意味に置き換え、`1` は作らない。
  - 推奨：(a)。#74 の表の `vvv` を前提にした設計（#16 の許可値など）を壊さず、2026-12-16 の「新標準を `BBS_SLIP=1`」に合う。
- Q27 ID 欄を出さない方式へのスレでの変更
  - 質問：板が ID 欄を出す方式のとき、スレ立て人や staff がスレで `off`（識別子を出さない）などに変えられるか。#16 の設計（PR #109）はスレ立て人に `off` を許している。
  - 選択肢：(a) 誰も変えられない（ID 欄は板の必須条件）、(b) staff だけ変えられる、(c) 今の #16 の設計のまま、スレ立て人も変えられる。
  - 推奨：(b)。レビューの「板の必須条件をスレ設定が弱めない」に合わせ、スレ立て人には弱めさせない。運営の判断が要る場面だけ staff に残す。
- Q28 警告ユーザーの専用の名前
  - 質問：#74 の 2026-12-16 のコメント「AS・地域で印の付いた投稿者に専用の名前（例 `警告ユーザー丸の内OCN`）」の、印の付け方と名前の作り方。
  - 確認したいこと：(i) 印のデータは何か（今の BAN・規制のルール（R2 の規制ルール）に新しい種類を足すか、別の一覧か）、(ii) 名前の後半（`丸の内OCN`）は地域と AS の名前を出すのか。出すならネットワーク情報の開示になるので、暫定方針 Q1 の「ネットワーク明示開示は別段階」との関係、(iii) 警告ユーザーにも `UUUUUU` を出すか。
  - 推奨：本 Issue の初期段階には入れず、(i)〜(iii) が決まってから別に設計する（印のデータは規制の設計に関わるので、#112 など人間の設計と揃える）。
- Q29 `BBS_ID_RESET` の範囲
  - 質問：`UUUUUU` の周期として、`BBS_ID_RESET` に書ける値の下限・上限をどうするか。
  - 推奨：下限 86400（1 日。さんGなど）、上限 2678400（31 日。2026-12-16 の「暫定目標 1 か月」）。連合する板では下限を 604800（7 日）にする。範囲外は、保存済みなら範囲に丸め、管理画面・コマンドでは誤りにする。日本時間の 0 時を起点に周期で区切る（今の `DateSalt.window` と同じ形）。
- Q30 公開アカウントの `UUUUUU` の元
  - 質問：公開アカウントは `username` から作る案だが、今のコードに `username` は無い（#112）。Q15 と同じく、#112 までは `accountKey` で作り、#112 で `username` に差し替えてよいか。差し替えると公開アカウントの `UUUUUU` が一度変わる。
  - 推奨：そのとおり。ただし、公開アカウントと認証のみを区別できるのも #112 の後なので、それまでは全員が「認証のみ」の表示（名前欄に端末トークンあり）になる。この間の表示を受け入れるか確認したい。
- Q31 連合時の 7 日の適用範囲
  - 質問：「連合時7day以上」は、板が連合するときの `UUUUUU` の下限でよいか。スレ単位の連合（#11 の設計次第）があればスレにも適用するか。
  - 推奨：板単位で適用し、スレは板の値より短くできない（上の制約）ので、スレにも自動的に効く。判定のキーは #11 で決める。

7.4 特記事項

- 2026-12-19 のレビュー（保留）により、再構成案（1.1）の確認事項 Q23〜Q31 が決まるまで、設計の書き直しと実装に進まない。再構成案が決まったら、§2〜§3（型・シグネチャ）を書き直し、#16（PR #109）の許可値の表と #58（PR #120）の Q1 の選択肢 (b') を、1.1 の対応表に合わせて直す必要がある（それぞれの設計の更新で扱う）。

- これは設計の更新で、実装の承認ではない。実装は Issue に `design-approved` が付いてから行う。
- PR #109（#16）の設計書で必要になる変更（本書では直さず、#16 の設計の更新で扱う）：
  - `BBS_SLIP` の値に `1` を足し、`vvvv`・`vvvvvv` は staff も含めて誰も設定できない（未対応の誤り）にする。
  - `SlipMode` は本書の common の型を参照する。
  - `BBS_ASN_NICKNAMES` をレジストリに足す（スレ立て人はスレ立てのときだけ、staff は権限の範囲内、空の値による解除は staff だけ、カンマの前後の空白は誤り）。検証は `AsnNicknamePool.parse` を使う。
  - スレ立ての投稿で検証したコマンドの値を、識別子の描画に渡す（Q7）。
  - コマンドの値の検証は、カンマの前後の空白も誤りにする厳しい形（`AsnNicknamePool.parse` の前に空白の有無を見る純粋関数）にする。この関数は #16 で繋ぐときに common に足す（それまで使わないので先に作らない）。
- PR #120（#58）との関係：スレタイの作成者表示 ID は本書の識別子とは別の値で、秘密値を用途のラベルで分けて使う点は本書と同じ考え方。本書の変更で #58 の設計を変える必要は無い。#58 の Q1 の選択肢 (b')（#74 の識別子の元）を選ぶ場合は、`1` の後半の元（Q15）が決まってから合わせる。
- 段階 1 の実装の分け方（案）：(1) common の純粋関数とテスト、(2) `Hasher.hmacSha256Hex` と `PublicIdentifierRenderer`、(3) `PostingService` への組み込み・管理画面の検証・`NotCopiedToThread`・統合テスト・ドキュメント。既定の `1` への切替は別の PR。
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
