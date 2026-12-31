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

内部のアカウント ID、端末、IP などは、どの応答にも配送にも含めない。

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
| 正式登録済み、`!id` あり | 公開 Actor の投稿。投稿者が分かるので ID は付けない |
| 正式登録済み、`!id` なし | `THREADIVERSE_774_POST=allowed` のときだけ `@774_{板ID}` の投稿。本文の末尾に `ID:xxxxxxxxAR` を付ける |
| 正式登録していない、キャップ、メール欄に `sage` | 配送しない |

- メール欄の `sage` でもスレッドは上がる。`BBS_FORCE_SAGE` と `BBS_LIVE` による sage は従来どおり。
- `>>1` は `Page`（題名付き）、返信は `Note`。返信先は本文の最初の `>>N`、無ければ `>>1`。`>>1` を連合していないスレッドの返信は配送しない。
- 板の Group は FEP-1b12 に従い、投稿者の Activity を `Announce` で包んで中継する。これを読めない Mastodon などのために、新しいスレッドは投稿自体の `Announce` も送り、編集と削除は投稿者からも直接送る。
- 管理画面でのレスの編集・あぼーん、スレッドの削除を `Update`・`Delete` で伝える。スレッドの削除では `>>1` の `Delete` だけを送り、残りのレスは取得されたときに 410 を返す。
- 投稿の処理の中では Queue に入れるだけで、配送の失敗は投稿の結果に影響しない。応答なし、408、429、5xx は間隔を倍にしながら 10 回まで再試行する。

## 受信

- HTTP 署名（draft-cavage、RSA-SHA256）を必須とし、`(request-target)`、`host`、`date`、`digest` への署名、本文のダイジェスト、1 時間以内の日時を確かめる。
- 投稿は、署名した Actor と同じサーバのものだけ埋め込みの内容を使い、それ以外は元のサーバから取得し直す。取得先は HTTPS だけで、IP アドレス、ドットの無いホスト名、自サイトは拒否する。
- 書き込み先は、返信なら返信先のスレッド、それ以外は宛先の板か、投稿者（または共有した Actor）をフォローした板の新しいスレッド。1 つの投稿は 1 つの板にだけ書き込む。
- 題名が無ければ本文の 1 行目を題名にする。返信には `>>N` を補う。名前の後の ID は `ID:@user@domain`、匿名 Actor の投稿は `ID:xxxxxxxxAR@domain`。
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

`tests/federation/` で確かめる（手順は [development.md](../development.md)）。2026-12-31 に次の版で、フォロー、双方向のスレ立てと返信、いいね、編集（Misskey を除く）、削除、板からのフォロー、フォロー解除が通った。

| サーバ | 版 |
| --- | --- |
| Mastodon | 4.3.23 |
| Misskey | 2026.12.1 |
| Lemmy | 0.19.8 |

## 制限

- リアクション、仮想板、タグは対象外（BBS.md のとおり次の機能）。
- 外部から立ったスレッドは過去ログの目次に載らない。
- RFC 9421 の HTTP 署名と、Linked Data Signatures による検証には対応しない。
- 添付画像は取り込まず、URL を本文に足す。
