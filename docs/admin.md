# 管理画面

`/admin/` にアクセスします。本番は HTTPS で使用してください。次のどちらかで認証します。

| 認証 | 操作できる範囲 | 記録 |
| --- | --- | --- |
| 権限を付与されたアカウントの Web のセッション | 付与された権限と板だけ | `LOGGING_DB` の `admin_audits`。操作の前に記録し、記録できなければ操作しない |
| サーバーの管理者の HTTP Basic 認証（ユーザー名は `admin`。`ADMIN_USER` で変更可能。パスワードは `ADMIN_PASSWORD`） | すべて | Workers Logs の `admin_operation`（`admin_audits` はアカウントが必須のため） |

- `ADMIN_PASSWORD` を設定しなければ、アカウントの権限だけで操作する運用になります。`ADMIN_PASSWORD` も `AUTH_SECRET` も無ければ 503 を返します。
- 両方を満たすときはアカウントの権限を優先し、権限が及ばない操作だけをサーバーの管理者の操作として扱います。
- アカウントのセッションでの変更は、`Origin` が自サイトのときだけ受け付けます。専ブラのセッションと停止中のアカウントは使えません。
- 権限が無いか、対象外の板なら 403 を返します。

## 権限

| 権限（`roles.id`） | できること |
| --- | --- |
| `REGULATER` | 板設定・head.txt・スレ立て規制の保存。全板の権限なら、アクセス規制と NG ワードの閲覧と保存 |
| `DELETER` | スレッドの停止・停止解除・削除・移動、過去ログ目次への載せ直し、レスの編集・あぼーん。移動には、移動先の板の権限も要る |
| `INSPECTOR` | 投稿者情報の閲覧（閲覧も記録する） |

どれか1つの権限が板に及べば、その板のスレ一覧とスレッドの本文を開けます。
権限を付与する画面はまだ無いので、D1 に直接書きます。`target_boards` は板 ID のコンマ区切りで、`NULL` なら全板です。ローカルでは次のように付与します。

```bash
npx wrangler d1 execute ch3-phoebe --local --command "INSERT INTO account_roles(id, accounts_id, roles_id, target_boards, created_at) SELECT lower(hex(randomblob(16))), id, 'DELETER', 'news', unixepoch() * 1000 FROM accounts WHERE username = 'alice'"
```

ローカル起動:

1. `npm run hx4s:setup`（依存の導入。hx4s の checkout の準備は [development.md](development.md) の「hx4s」）
2. `.dev.vars` に `ADMIN_PASSWORD="任意の長いパスワード"` を設定（Git 管理対象外）。
3. `npm run dev`
4. `http://127.0.0.1:8787/admin/` を開く。

本番のパスワードは `npx wrangler secret put ADMIN_PASSWORD --config wrangler.jsonc` で設定します。
設定は `wrangler.jsonc` です（旧 `wrangler.toml` は削除済み）。

## 操作

- 板管理: 板名を指定し、BBS D1 の `boards` に head.txt と SETTING.TXT の内容を保存します。SETTING.TXT は設定行だけを保存し、空行・`=` の無い行・重複した設定名（後の値を残す）は除きます。公開時は既存の Shift_JIS 変換を使用します。
- 連合（`ACTIVITYPUB_ORIGIN` を設定した環境だけ）: 板管理で、板が外部の Actor をフォロー・解除し、Actor をブロック・解除します。`REGULATER` の権限が要ります。フォローした Actor のスレッドは板に取り込みます。詳細は [ActivityPub 連合掲示板](bd/ActivityPub_Threadiverse_Textboard.md)。
- スレ管理: 公開スレ一覧、削除・移動済み一覧、key 直接指定から選択できます。
- スレ削除: 本文・投稿者ログを保持し、公開 dat と一覧から除外します。key は再使用しません。
- スレ移動: 板と10桁のkeyを指定します。本文・投稿者ログ・スレ設定・停止状態を引き継ぎます。使用済みkeyへの上書きは拒否します。元のデータも管理者向けに保持します。
- 移動が途中で失敗した場合: 移動先に写す前なら、元スレへの投稿を再び受け付けます。写した後なら元スレへの投稿を止めたままにするので、同じ移動先を指定して再実行してください。移動先には移動元を記録し、別のスレからの移動は、内容が同じでも使用済みとして拒否します。
- 過去ログ目次: スレ立ての後に目次（R2 の `{板}/thread/{keyの上4桁}/subject.txt` と `{板}/thread/subject.txt`）を更新できなくても、投稿は成功にします。`account_logs` に `post_archive_index_failed:板/key` が残るので、スレッドの画面の「過去ログ目次に載せ直す」で補ってください。登録済みなら何も変えません。`DELETER` の権限が要ります。`post_headline_failed:板/key`（headline.txt）は次の書き込みで更新されるので、操作は要りません。
- 看板画像: SETTING.TXT の `BBS_TITLE_PICTURE` に、画像の https の URL か `/` で始まるこのサイトのパスを書きます。スレッドフィードの先頭に小さく出し、ActivityPub の板のアイコンにも使います。
- スレ停止: 閲覧を許可し、投稿を拒否します。停止解除も可能です。板の `BBS_HEISA=checked` は新規スレ作成・返信の両方を拒否します。
- レス削除: あぼーん化し、レス番号とスレタイトル、投稿者ログを保持します。
- レス編集: 名前・メール・本文をテキストとして編集します。HTML はエスケープします。投稿日時・投稿者ログは変更しません。
- ログ閲覧: 管理画面内で dat と投稿者情報、存在する場合は旧形式ログを確認できます。

## 規制ルール

板管理の「スレ立て規制」で照合するスレ立ての件数と期間、県で分けずAS全体を対象にするASNを設定できます。
期間内に、同じアカウント・IP・回線（AS、県。海外は海外全体）・端末からスレが立っていれば拒否します。スレ立ての間隔と同名スレの期間は、板設定に直接書きます。
件数0でその規制を無効にします。詳細と旧設定形式の扱いは [bbs.cgi スレ立て規制](thread-creation-regulation.md) を参照してください。

アクセス規制は既存の `deny.cgi`、NGワードは `ngwords.cgi` に保存します。
1行につき `板の正規表現<>投稿者情報の正規表現<>NGワードの正規表現<>動作`。5列目に回避レベルを書けます（`板<>対象<>NG<>動作<>回避レベル`）。
空欄は全対象。空行と `#` で始まるコメント行は無視します。

```
^sandbox$<>IP:192\.0\.2\.1(?: |$)<><>deny
^sandbox$<><>禁止語|宣伝サイト<>deny
^sandbox$<>AS1234-<><>TateDame
```

動作は `deny` または空欄（拒否）、`mark`（注意表示）、`TateDame`（スレ立てのみ禁止）、`md5`（詳細非公開で拒否）です。
NGワードは名前・メール・本文・タイトルに適用し、数値文字参照も検査します。
回避レベルはその行を適用しない投稿者の段階で、`admin`（管理者）、`staff`（管理・削除・規制の権限者）、`privileged`（staff とキャップ付きの投稿）、`l10`（privileged と Lv10）、`login`（privileged と認証済）のいずれかです。
省略・空欄は `privileged` で、4列の行は従来どおり（キャップは対象外）に加えて権限者の名無し投稿も対象外になります。ほかの値は保存できません。
`admin` の投稿はどの行にもかかりません。saku板は対象外、`BBS_NO_MADAKANA=checked` は注意表示に変更、`BBS_NGWORD_PASS=checked` はNGを除外します。
識別子システムは従来通り無効のため、UIDではなくIP・AS番号等を利用してください。

連投規制とスレ立て規制の免除は SETTING.TXT の `BBS_RENTOU_PASS`・`BBS_THREAD_PASS` に同じ回避レベルで書きます（既定はどちらも `privileged`。知らない値も `privileged`）。
`BBS_THREAD_PASS` はスレ設定へ書き写しません。専用フォームはまだ無いので SETTING.TXT を直接編集してください。

## テスト

`npm test` で改修範囲の単体テストと統合テストを実行します。
統合テストは Wrangler を実際に起動し、一時的なローカル D1 / R2 / Durable Objects に対して HTTP リクエストで確認します。本番ストレージは使用しません。
