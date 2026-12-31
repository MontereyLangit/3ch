# ActivityPub連合掲示板(ActivityPub Threadiverse Textboard)

3ch の板を ActivityPub の Group として公開し、Mastodon・Misskey・Lemmy などと投稿をやり取りする。
要件は [#11](https://github.com/MontereyLangit/3ch/issues/11)、[BBS.md](BBS.md)、[PHOEBE.md](PHOEBE.md)。この文書は実装済みの動作をまとめたもの。

## 有効にする条件

`ACTIVITYPUB_ORIGIN`（例: `https://3ch.io`。末尾の `/` は付けない）と `AUTH_SECRET` の両方を設定した環境だけで動く。どちらかが無ければ、下の URL はすべて 404 を返し、配送も受信もしない。

- `ACTIVITYPUB_ORIGIN` は Actor と投稿の ID になるので、公開後は変えない。
- 秘密鍵は `AUTH_SECRET` から導いた鍵で暗号化して保存する。`AUTH_SECRET` を変えると署名できなくなる。
- 配送には Cloudflare Queues の `ch3-delivery` を使う（作り方は [development.md](../development.md)）。
- Actor は正式登録時と板の登録時に作る。この設定を有効にする前に作ったアカウントと板には Actor が無く、連合しない。

## Actor

| Actor | 種類 | 作成 | 用途 |
| --- | --- | --- | --- |
| `@bbs_{板ID}` | Group | 板の登録時 | 板。フォローを受け、スレッドと返信をフォロワーに中継する |
| `@774_{板ID}` | Person | 板の登録時 | 名無しの投稿の代理。板から外部 Actor へのフォローにも使う（Lemmy が Group からのフォローを受け付けないため） |
| `@{ユーザー名}` | Person | 正式登録時 | `!id` を付けた投稿の投稿者 |

板の 2 つの Actor の自己紹介（`summary`）は板名から作る（文面は `BoardActorSummary`）。`@bbs_{板ID}` には、案内の後に head.txt をタグを除いて載せる。空なら見出しも出さない。板設定を変えても `Update` は送らないので、相手のサーバには次に Actor を取得したときに反映される。

アイコンは次のとおり。変えたときの反映は自己紹介と同じ。

- `@bbs_{板ID}`: 板設定の `BBS_TITLE_PICTURE`。無ければ共通の既定の画像（`public/static/board_icon.png`）。
- `@774_{板ID}`: 全板共通の固定画像（`public/774.png`）。
- `@{ユーザー名}`: 正式登録した本人がアカウント設定の画面で設定した画像（[auth-backend.md](../auth-backend.md)）。

内部のアカウント ID、端末、IP などはどの応答にも配送にも含めない。

## URL

| URL | 内容 |
| --- | --- |
| `/.well-known/webfinger`、`/.well-known/nodeinfo`、`/nodeinfo/2.1` | Actor の検索とサーバの情報 |
| `/ap/actors/{name}/` | Actor。`inbox/`、`outbox/`、`followers/`、`following/` が続く。followers と following は件数だけを返す |
| `/ap/inbox/` | sharedInbox |
| `/ap/objects/{板ID}/{key}/{レス番号}/` | 投稿。削除した投稿は 410（Tombstone） |

## 設定（SETTING.TXT。スレッドごとに上書きできる）

| 設定 | 値 |
| --- | --- |
| `THREADIVERSE` | `federated`（既定）、`off`、`thread_only`、`inbox_only`（受信だけ）、`outbox_only`（配送だけ）。空と不正な値は `off` |
| `THREADIVERSE_774_POST` | `off`（既定）、`allowed` |

`thread_only` では、外部から届いた題名の無い投稿（返信を除く）をスレッドにしない。

## 配送

| 投稿 | 配送 |
| --- | --- |
| 正式登録済み、`!id` あり | 公開 Actor の投稿。3ch では ID が `ID:@ユーザー名` になる。投稿者が分かるので、本文の末尾に投稿者の表示は付けない |
| 正式登録済み、`!id` なし | `THREADIVERSE_774_POST=allowed` のときだけ `@774_{板ID}` の投稿。本文の末尾に投稿者の表示（下記）を付ける |
| 正式登録していない、キャップ、メール欄に `sage` | 配送しない |

- メール欄の `sage` でもスレッドは上がる。`BBS_FORCE_SAGE` と `BBS_LIVE` による sage は従来どおり。
- 返信は `Note`。返信先は本文の最初の `>>N`、無ければ `>>1`。`>>1` を連合していないスレッドの返信は配送しない。
- 板の Group は FEP-1b12 に従い、投稿者の Activity を `Announce` で包んで中継する。Misskey と Mastodon はこれを読めないので、新しいスレッドは投稿自体の `Announce` も送り、返信、編集、削除は投稿者からも板のフォロワーのサーバに直接送る。返信を `Announce` しないのは、フォロワーのホームを埋めないため。
- 直接送る先はサーバごとにフォロワー 1 人の inbox にする。Mastodon は、フォローしていない Actor の返信が sharedInbox に届いても捨てる。
- `>>1` は送り方で 2 つの形に分ける。Misskey は `name` があると題名とスレッドの URL を本文に足し、Mastodon は `Page` の本文を表示しないため。スレッドへはどちらも `url`（「リモートで表示」など）から移動できる。
  - Group が中継する `Create`・`Update` と、Lemmy（User-Agent が `Lemmy/` で始まる）による投稿の URL の取得: 題名付きの `Page`。
  - それ以外（ほかのサーバによる投稿の URL の取得、投稿者からの配送）: 本文の先頭の段落に `スレタイ: 題名` を書いた `Note`。`name` は付けず、`nameMap.ja` で題名を伝える。受け取る側の 3ch はこれを題名にし、本文の見出しを除く。
- 管理画面でのレスの編集・あぼーん、スレッドの削除を `Update`・`Delete` で伝える。スレッドの削除では `>>1` の `Delete` だけを送り、残りのレスは取得されたときに 410 を返す。
- 投稿の処理の中では Queue に入れるだけで、配送の失敗は投稿の結果に影響しない。応答なし、408、429、5xx は間隔を倍にしながら 10 回まで再試行する。

## レスアンカー（Threadiverse Textboard の標準仕様）

返信先は `inReplyTo` で表し、それと同じ意味しか無いアンカーは本文に含めない。Misskey などからの返信には元々アンカーが無いので、掲示板どうしの連合も同じ形にそろえる。

- 送る側: 返信先を指すアンカーを本文から除く。対象は本文の先頭にあり、改行か空白で本文と区切られ、本文に他のアンカーが無いものだけ。複数のアンカー、文の途中のアンカー、範囲は意味があるので、すべてスレッドのレスへのリンクとして残す。本文がアンカーだけのときも除かない。
- 受け取る側: `inReplyTo` の投稿に対応するレス番号を自分のスレッドで調べ、本文の先頭に `>>N` を補う。レス番号はサーバごとに違うので、本文の番号は信用しない。本文の最初のアンカーが同じ番号なら補わない。
- `>>1` への返信とスレッドへの書き込みは区別しない。どちらも `inReplyTo` は `>>1` の投稿で、受け取る側は `>>1` を補わない。
- Misskey 向けの本文（`_misskey_content`）に残すアンカーは `[>>N](URL)` の形にする。行頭の `>>N` は引用になるため。

## スレタイの作成者 ID（Threadiverse Textboard の標準仕様）

- 送る側: スレタイの末尾の `[ID:… ★]` は `name` に含めない。
- 受け取る側: 投稿者から `[ID:@user@domain ★]`（匿名 Actor なら `[ID:xxxxxxxxAR@domain ★]`）を復元してスレタイに付ける。掲示板以外（Misskey など）から立ったスレッドにも付ける。

## 匿名の投稿の投稿者表示（Threadiverse Textboard の標準仕様）

匿名 Actor の投稿には、本文のすぐ次の行に ID と名前欄の識別子類を付ける。

```
スレタイ: タイトル
本文
[ID:xxxxxxxxAR (ﾜｯﾁｮｲW) (主)]
```

- 送る側: ID、識別子、スレ主の印の順に並べ、無いものは省く。どれも無ければ全体を付けない。
- 受け取る側: 匿名 Actor（`774_` で始まるユーザー名）の投稿だけ、末尾の表示を本文から除いて、ID を `ID:xxxxxxxxAR@domain` に、識別子と `(主)` を名前欄に戻す。
  - `(主)` はスレ主と同じサーバから届いたものだけ付ける。`>>1` の投稿者情報が消えた後は付けない。
  - 識別子の `★` は `☆` に置き換える。このサイトの連投規制で使う 16 桁の識別子と同じ形のものは付けない。

## 受信

- HTTP 署名（draft-cavage、RSA-SHA256）を必須とし、`(request-target)`、`host`、`date`、`digest` への署名、本文のダイジェスト、1 時間以内の日時を確かめる。
- 投稿は、署名した Actor と同じサーバのものだけ埋め込みの内容を使い、それ以外は元のサーバから取得し直す。取得先は HTTPS だけで、IP アドレス、ドットの無いホスト名、自サイトは拒否する。
- 書き込み先は、返信なら返信先のスレッド、それ以外は宛先の板か、投稿者（または共有した Actor）をフォローした板の新しいスレッド。1 つの投稿は 1 つの板にだけ書き込む。
- 題名が無ければ本文の 1 行目を題名にする。名前の後の ID は `ID:@user@domain`、匿名 Actor の投稿は `ID:xxxxxxxxAR@domain`。
- 外部の名前の `★` は `☆` に置き換え、`external_actor_caps` に登録した Actor だけに `★` を付ける。
- 非公開の投稿、ブロックした Actor の投稿、閉鎖・停止中の板とスレッドへの投稿、アクセス規制と NG ワードに当たる投稿は書き込まない。
- Actor ごとに 1 分 10 レス、1 時間 3 スレッドまで。超えた投稿は 403 で断る。板がフォローした Actor のスレ立ては数えない。429 にしないのは、Lemmy が 429 の間、後続の配送をすべて止めるため。
- 編集は本文だけ、削除はあぼーんとして反映する。投稿者とスレッドの属する Group 以外から届いた削除は、元のサーバで消えたことを確かめる。
- いいねなどのリアクションは受け取って何もしない。

## 管理

板管理（[admin.md](../admin.md)）で、板からの外部 Actor のフォローとブロックを操作する。ブロックは板ごとで、相手のサーバには伝えない。

## 保存

ACTIVITYPUB D1 の `objects` がレスと投稿の対応、`outbound_activities` が配送待ちの Activity（7 日で削除）を持つ。投稿の本文の正本は Thread DO。表と SQL は [PHOEBE.md](PHOEBE.md)。

## 相互接続の確認

`tests/federation/` で確かめる（手順は [development.md](../development.md)）。2026-12-31 に次のバージョンで、フォロー、双方向のスレ立てと返信、いいね、編集（Misskey を除く）、削除、板からのフォロー、フォロー解除が通った。

| サーバ | バージョン |
| --- | --- |
| Mastodon | 4.3.23 |
| Misskey | 2026.12.1 |
| Lemmy | 0.19.8 |

## 制限

- リアクション、仮想板、タグは対象外（BBS.md のとおり次の機能）。
- 外部の利用者の返信は投稿者の署名を付けて送り直せないので、中継を読めない別のサーバ（Misskey・Mastodon）のフォロワーには届かない。
- 外部から立ったスレッドは過去ログの目次に載らない。
- RFC 9421 の HTTP 署名と、Linked Data Signatures による検証には対応しない。
- 添付画像は取り込まず、URL を本文に足す。
