# 投稿識別子（BBS_SLIP・BBS_ID・BBS_ASN_NICKNAMES）

板の SETTING.TXT に `BBS_SLIP` を書いた板だけが使う公開識別子の仕様です（[#74](https://github.com/MontereyLangit/3ch/issues/74)、設計は `docs/design/issue-74-posting-identifier-modes.md`）。`BBS_SLIP` の無い板は、従来の `BBS_ID_SHIKIBETSU` のままです。

## 設定

| キー | 値 | 決めるもの |
| --- | --- | --- |
| `BBS_SLIP` | `off`・`checked`・`vvv`・`vvvvv` | 名前欄のスリップと ID の末尾 |
| `BBS_ID` | `on`・`off`（既定 `off`） | ID 欄にコアを出すか |
| `BBS_ID_RESET` | 86400〜2678400（秒、既定 86400） | コアの更新周期 |
| `BBS_ASN_NICKNAMES` | 半角カンマ区切り | AS ニックネームの一覧 |

- `1`・`2` は廃止、`vvvv`・`vvvvvv` は未公開で、管理画面の保存で拒否します。保存済みの値は無いものとして扱います
- 管理画面は書き換えたキーだけを検証します。`BBS_ID_RESET` は `BBS_SLIP` の板だけで検証し、`BBS_SLIP` を初めて指定するときは保存済みの値も検証します
- 保存済みの範囲外の `BBS_ID_RESET` は、コアの周期だけ範囲に丸めます。従来の識別子と連投規制の入力は変わりません
- スレ設定の値は読みません。`BBS_SLIP`・`BBS_ID`・`BBS_ASN_NICKNAMES` は、スレ立て時にスレ設定へ書き写しません

## 表示

| `BBS_SLIP` | 名前欄 | 末尾 |
| --- | --- | --- |
| `off` | なし | なし |
| `checked` | なし | 1 文字（AS と地域） |
| `vvv` | `(表示名[W] RR-DDDDDDDDDDDDDDDL)` | 2 文字（AS、地域） |
| `vvvvv` | `(表示名[W] aarr-dddd)` | 2 文字（AS、地域） |

- 表示名は `ﾜｯﾁｮｲ` です。`BBS_ASN_NICKNAMES` を指定した板では、AS から選んだニックネームにします
- `W` は専ブラからの投稿に付けます。表示だけで、規制や認証には使いません
- ID 欄は dat の日付欄の末尾に ` ID:コア末尾` として付けます。コアはログイン済みの投稿者の 8 文字で、出せない場合は `ID:???末尾` です。`BBS_ID` が `off` で末尾が無ければ付けません
- キャップの投稿は名前欄に `★` を出し、ID 欄を付けません

ニックネームの一覧の例：`赤座,歳納,船見,吉川,杉浦,池田,大室,古谷,松本,西垣,なもり`

1 件は 16 文字以内、256 件以内です。使える文字は ASCII の英数字と JIS X 0208（`★☆◆◇` を除く）です。

## 更新周期と結び付き

- 名前欄の部品は日本時間の日替わりです
- 末尾は日本時間の暦月ごとに変わります。同じ板・同じ月の同じ末尾は、同じ AS・地域の組を表します。ある投稿の AS・地域が分かると、同じ末尾の投稿も同じ組だと分かります
- コアは `BBS_ID_RESET` の周期で変わります
- どの値も板ごとに別です。派生には秘密値 `salt` から導いた鍵を使い、`salt` が無い環境では、派生する部品が要る投稿は失敗します

## 今後の実装で加える規則

- 連合する板では、コアの周期を 7 日以上にします（[#11](https://github.com/MontereyLangit/3ch/issues/11)）
- スレ設定の値を読むときは、板の必須条件を弱める値（短い `BBS_ID_RESET`、`BBS_ID=on` の板での `off`）を使いません。方式の変更は板の `BBS_SLIP_THREAD_MODES` にある方式だけにします
- 公開ハンドルと Client-ID の表示は、[#112](https://github.com/MontereyLangit/3ch/pull/112) の認証の実装と合わせて加えます
