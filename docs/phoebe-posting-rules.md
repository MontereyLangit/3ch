# PHOEBE 投稿規則の接続

投稿担当はサーバーで解決したデータだけを渡す。ここに記す関数は照合・判定のみを行う。規制の保存、計数、HTTP応答、投稿への最終接続は呼び出し側が担う。

## 投稿の可否

1. 認証情報の読み込み失敗は未登録扱いにしない。板・回線の既存規制と該当する焼期限を集め、`PostingAccess.check(denied, status, burnedUntil, nowMillis)` を呼ぶ。
2. `Smb48.remaining(audit.lastPosted, nowMillis, intervalSeconds)` の値があれば投稿を拒否する。間隔の設定キーは未確定。既存のSamba24と二重適用しない。Account DO 内で成功投稿だけを記録し、並行投稿も直列化する。
3. スレ立て時のみ `BoardCreationPolicy.check(creating, duplicateTitle, recentOwner, recentGroup, asnOnly)` に渡す。新DBの広域TATESUGIは ThreadRepository.findTatesugi の結果、本人向けJUNBANは内部IDの一致を使う。非公開の内部IDを公開用createrIdに保存しない。従来の ThreadCreationRateLimit はキーの意味が逆なので重ねて適用しない。件数や期間の抽出は呼び出し側の責務。

## スレ設定

```scala
val owner = storedOwner.exists(_.matches(poster))
val change = PhoebeCommand.parse(message)
  .flatMap(_.request(owner, boardStaff, boardLevel, verifiedLv))
  .flatMap(_.next(threadSettings.get("BBS_PHOEBE")))
```

ThreadOwner.account にはスレ立て時と投稿時の内部アカウントIDを入れる。IP、公開識別子、空の旧記録は一致条件にならない。権限は投稿先の板で確認する。Thread DO の書き込み時に最新設定を使って再判定し、投稿が成立した場合だけ設定を保存する。

## 識別子

`AsnNickname.resolve(boardSettings, threadSettings)` で候補を得る。ASNを秘匿する表示方式でのみ、`AsnNickname.input(boardId, epochSeconds, asn)` にサーバーの鍵付きハッシュを適用し、先頭32ビットを `AsnNickname.select(pool, digest)` に渡す。入力や生のASNを公開せず、投稿時点の表示名を固定する。既存datには遡及しない。週替わりのアカウント部分や表示モードの決定は別途必要。
