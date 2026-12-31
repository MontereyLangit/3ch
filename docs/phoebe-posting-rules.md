# PHOEBE 投稿規則の接続

[認証サービス](auth-backend.md) と [掲示板仕様](bd/BBS.md) を使う。以下は12月31日時点の投稿側の仮決定と変更箇所。

## bbs.cgi の認証と確認

- `PostingUserResolver.live` は Web で同一 Origin と認証済み Web Session を要求する。既存の Referer 検査も残す。専ブラでは Client Session のみ使う。セッション不正・停止・失効・認証基盤の障害は拒否し、匿名に切り替えない。`AUTH_SECRET` がない場合も拒否する。
- `PostingService.readForm` はメール欄の最初の `!#` 以降を専ブラトークンとして分離する。画面・投稿・規制ルールへ渡さない。トークン未使用時と、Lv0 を許す板で Cookie がない専ブラには `2ch_X:cookie` と hidden の `_confirm` を返す。専ブラは元の投稿にこの値を追加して再送する。
- 投稿先・本文・資格情報・IP・UA 等に結び付けた署名を5分間有効とする。スレ立てで仮採番した時刻は再送時に変化するため署名に含めない。再検証後に認証側の引換または匿名発行を呼ぶ。発行後に投稿規制に掛かっても Cookie は返す。確認のみではセッションを発行しない。
- `PhoebeLevel` はスレの `BBS_PHOEBE`（明示的な0を含む）を優先し、スレに指定がなければ板の値を使う。両方とも未指定なら0、採用した値が不正なら拒否する。専ブラの未認証アカウントは Lv2 まで成長できるため、既存セッションは Lv1・2 も実際の Lv で判定する。
- 名前欄の公開指定と登録名があり、投稿先で有効な Role を持つときだけ公開名に★を付ける。Role からキャップ・規制免除・設定引き下げ権限は導出しない。

## 成功と記録

- Thread DO のレスと投稿者ログの同時保存、既存の `ThreadWriteService.settle` の直近投稿保存を使う。接続情報は `PostingRequest` で取得できた範囲に限る。`cf.edge` のポートと宛先 IP は存在し妥当な場合のみ使う。実環境での提供は未確認。任意の転送ヘッダーは使わない。通信方式と Ray ID は現行ログに列がない。
- `PostingActivity.written` は Written の実レス番号でのみ Account DO の最新投稿・経験値・最終投稿・規制状態を記録する。件数と本文長は当面1時間の固定窓とし、本文長は整形後の文字列長とする。Account DO の同一トランザクションで最新100件の板・キー・レス番号を照合し、再配送時は更新しない。別のレス番号を持つ HTTP 再投稿は別投稿となる。
- 直近の Lv 開始から必要時間と同数の成功投稿の両方を満たしたら D1 の旧 Lv 一致を条件に一段昇格し、経験値をリセットする。Lv2→3 と Lv9→10 は認証側に限定する。Lv0・1 は23・529時間、Lv3〜8は [PHOEBE](bd/PHOEBE.md) のメール確認別の式に従う。
- 成功は投稿者ログと直近投稿、昇格・確認・拒否・吸い込みは LOGGING D1 の account_logs で区別する。未確定 ID は NULL。投稿確定後の Account DO・ログ・更新 Cookie の失敗では元の投稿結果を維持し、失敗した処理名を Workers Logs に残す。ストア間の一括保証や自動修復はない。並行した全板集計や昇格とリセットの間の競合には再照合が必要。

## 規制

- 認証時に停止と焼を検査し、その後に既存の deny.cgi と ngwords.cgi、スレ立て、連投の判定へ進む。任意の KV `POSTING_BANS` のキーは種別（account または ip）、コロン、`AuthCrypto.mac("burn-" + kind, value)` の順。値は解除時刻の Unix ミリ秒。IP は SessionCookie.client と同じ正規形を使う。Lv10 では IP 焼のみ除外する。未設定なら照会なし、設定済みで不正値や読み込み失敗なら拒否。自動焼・解除時刻の延長や管理画面からの登録は未接続。
- `BBS_SMB48` を1〜86400秒にした板で、全板の Account DO 最終成功時刻と板の直近履歴・投稿枠を照合する。旧 Samba24 との重複を避けるため未指定・0は従来判定とする。既存の規制段階を尊重する。補助リストや全板をまたぐ同時投稿の排他は未接続。
- `ThreadCreationLimit` は PHOEBE 経由では `BBS_THREAD_INTERVAL`（秒、既定0）と、`BBS_THREAD_TATESUGI` の件数・期間で同名、同一アカウント、同一IP、回線グループを検査する。期限一致で解除。時刻と進行中の投稿を照合できる既存の recent_posts と板の投稿枠を使う。端末単位の集計は未接続。[BBS.md](bd/BBS.md) の廃止方針に従い、旧 JUNBAN の UA 一致を PHOEBE に重ねない。ASN 単独照合の指定は既存の `BBS_THREAD_JUNBAN_AS_ONLY` を使う。

## スレ設定

`PostingService.updateThread` は有効な先頭レスの内部 Account ID が一致する場合とスレ立て時にのみ、`!バルサン`、`!SETTING:BBS_PHOEBE=n` と旧コロン形式で本人の Lv まで引き上げる。板の `BBS_THREAD_SETTINGS` は未指定または on が対象。スレ立て時の >>1 は板設定で、返信は変更前のスレ設定（未指定なら板設定）で判定する。コマンドの変更は投稿成功後の次のレスから有効になる。作成時はスレ登録時、返信時は成功後に D1 の設定が以前と一致する場合だけ反映する。DDL で設定の正本が threads.setting_txt のため。競合時は設定を上書きせず post_setting_conflict を記録する。

## 識別子

`AsnNickname.resolve(boardSettings, threadSettings)` で候補を得る。ASNを秘匿する表示方式でのみ、`AsnNickname.input(boardId, epochSeconds, asn)` にサーバーの鍵付きハッシュを適用し、先頭32ビットを `AsnNickname.select(pool, digest)` に渡す。入力や生のASNを公開せず、投稿時点の表示名を固定する。既存datには遡及しない。週替わりのアカウント部分や表示モードの決定は別途必要。
