# senbra-sim

2ch互換掲示板に、主要な専用ブラウザ（専ブラ）の通信を再現してアクセスし、互換性を確かめるコマンドラインツールとライブラリ。
依存パッケージは無く、Node.js 22.12 以上だけで動く。

アプリそのものは動かさない。要求の形（URL、ヘッダ、項目の順序、文字の送り方、Cookie の扱い、差分取得）を再現し、応答を専ブラと同じように解釈できるかを調べる。
**ここで通っても、実機で動く保証にはならない。** 根拠の強さは下の表のとおり専ブラごとに違う。

## 使い方

```bash
# 読み取りだけ
node cli.mjs --url http://127.0.0.1:8787 --board news

# スレ立てと返信も試す（実際に書き込む）
node cli.mjs --url http://127.0.0.1:8787 --board news --write

# 1つだけ、結果を JSON で
node cli.mjs --url http://127.0.0.1:8787 --board news --profile chmate --json
```

3ch のリポジトリでは `npm run senbra -- --url … --board …` でも動く。ほかのオプションは `node cli.mjs --help`、専ブラの一覧は `--list`。

- 失敗があると終了コードは 1、使い方の誤りなどは 2。△は、動くが直すとよい点。
- ローカル以外への `--write` は `--allow-remote-write` を付けないと拒否する。**自分が管理していない掲示板に書き込まないこと。**
- 連投規制に当たるときは `--interval` を延ばす。接続元の IP を見る掲示板を手元で試すときは、
  `--header 'CF-Connecting-IP: 192.0.2.{n}'` のように専ブラごとに値を変えられる。
- 掲示板の側で、スレ立ての間隔の規制を緩めておく。既定の8種類が続けてスレを立てる。

ライブラリとしては `index.mjs` から `SenbraClient`・`checkRead`・`checkWrite`・`profiles` を使う。
テストの例は `test/` と、リポジトリの `tests/integration/senbra.test.js` にある。

## 確かめること

| 検査 | 内容 |
| --- | --- |
| BBSMENU | カテゴリと板の URL を取り出せるか |
| SETTING.TXT | Shift_JIS の `項目=値` として読めるか |
| subject.txt | 全行が `キー.dat<>題名 (レス数)` か |
| dat の全文・更新確認・Range | 5項目の形式、`Last-Modified`、304、206、`Accept-Ranges` |
| スレ立て・返信 | 応答の題名と `2ch_X` の判定、確認画面での Cookie の保存と再送 |
| 文字 | 2バイト目が `5C` の文字、IBM 拡張文字、絵文字（数値文字参照）、異体字セレクタが、送ったとおりに dat に出るか |
| 差分と全文の一致 | 書き込みのたびに取った差分が、取り直した全文と同じか |
| エラーの判定 | 本文の無い投稿を、専ブラがエラーと判定できるか |

差分は取得済みの末尾を1バイト重ねて `Range` で求め、改行で始まらなければ全文を取り直す（あぼーんの検知）。

## 専ブラごとの根拠

確度は `measured`（通信の記録がある）、`reported`（利用者の報告か、再現したコードがある）、`assumed`（アプリ固有の値が見つからない）の3段階。
2027-01-01 に調べた。

| 専ブラ | 確度 | 再現していること | 根拠 |
| --- | --- | --- | --- |
| ChMate | measured | 常に HTTP で接続、`/test/bbs.cgi?guid=ON`、UA、`Secure` 付きの Cookie を保存しない、異体字セレクタを UTF-8 の生バイトで送る | [battle_board の通信記録][battle] |
| Siki | reported | 書き込み用の UA を `Monazilla/1.00` で始まる値に設定した状態 | [battle_board][battle]、[Siki wiki][siki] |
| Siki（既定の UA） | measured | Chrome の UA。既定の実行には含めない（`--profile siki-default`） | [battle_board][battle] |
| Jane Xeno | reported | UA、`Referer` が板の URL、項目の順序 | 5ch の利用者の報告、[5chBrowser][5chbrowser] |
| Jane Style | measured | UA、ヘッダ、`Referer`、項目の順序 | [2chAPIProxy のヘッダの記録][proxy] |
| したらばStorm、Twinkle、ThreadMaster、Geschar | assumed | 一般的な専ブラの通信。UA は [5ch wiki][access] の推奨する形にアプリ名を入れた**推測** | [Storm][storm]、[Twinkle][twinkle]、[ThreadMaster][threadmaster]、[Geschar][geschar] の配布ページ（通信の仕様は書かれていない） |

- 差分取得と `gzip` の扱いは [5ch wiki][access]、書き込み結果の判定は [JDim][jdim] の動作を参考にした。JDim のコードは写していない。
- ChMate が保存しない Cookie は、`Secure` と `SameSite` の両方が付いたもので確認されている。どちらが原因かは切り分けられていないので、`Secure` だけで保存しないものとして扱う。
- Geschar が外部の掲示板に対応しているかは確認できていない。

通信を記録できたら、`lib/profiles.mjs` の値と `confidence`、この表をあわせて直す。

## 再現していないこと

- Jane 系の HTTP/1.0。Node.js の HTTP クライアントを使うので HTTP/1.1 で送る。
- TLS のバージョンや暗号、接続の使い回し、プロキシ、各アプリの設定。
- アプリの中の表示（画像、アンカー、NG、したらばなど別方式の掲示板）。
- `https://` の掲示板を `http://` の手元の URL で代用すると、`Secure` 付きの Cookie はどの専ブラでも保存されない。

[battle]: https://github.com/nikaiai2025/battle_board
[siki]: https://wikiwiki.jp/siki-app/
[5chbrowser]: https://github.com/VipperNanashi/5chBrowser
[proxy]: https://github.com/onihusube/2chAPIProxy
[access]: https://info.5ch.io/index.php/Monazilla/develop/access
[jdim]: https://github.com/JDimproved/JDim
[storm]: https://play.google.com/store/apps/details?id=jp.everystorm.shitarabastorm
[twinkle]: https://apps.apple.com/jp/app/twinkle/id463142843
[threadmaster]: https://apps.apple.com/jp/app/threadmaster/id6455370741
[geschar]: https://apps.apple.com/jp/app/geschar/id6463354609
