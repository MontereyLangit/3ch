# PHOEBE

## 旧3ch

```https://w.atwiki.jp/3chjp/pages/34.html
 PHOEBE（フィービー）は、荒らし対策のため、
スマートフォンからの書きこみを制限しておくシステムです。
スマートフォンのほか、

    公衆Wi-Fi
    MVNO/WiMAX1（一部）、GoogleChrome SPDYプロクシー

にも適用されるようです。

掲示板システム開発スレ in [[運用情報]]（超臨時） Part1
https://qb6.3chan.jp/test/read.cgi/operatex/1676641232/4
4 : †nore★：2023/02/18(土) 00:24:49 ID:???[2]
PHOEBEとやらを暫定で付けた。

・末尾0以外が対象
※末尾0でも手動で対象に入れる場合もある
・鍵を使ってるので基本1週間以内にリセット
・目安
発行から
～600s -> 0
～3600s -> 1
～18000s -> 2
～82800s -> 3
以降は23時間ごとに1増える


「!バルサン」を使用するとレベル2以下は書き込めないスレに変化し、「!SETTING:BBS_PHOEBE:〇」を使用するとレベル〇以下は書き込めないスレに変化する。
```

## 概要
- アカウント・認証・認可周りの基盤（セッション・専ブラ連携も含め） -> 5chでいうBEとか
  - https://github.com/MontereyLangit/3ch/issues/75
- 要は認証済ユーザーのLv制機能＝投稿者の信頼性を測る。
- Lv0～10まであり、Lvに応じて様々な制限・規制がかかる。また、識別IDの後半部分末尾に0~9,\*で表示(10は\*で表示)。
- 未認証ユーザーはL0～L2まで(上がりづらくする)。Google など信頼済みOAuthは(複垢量産が難しいので)10固定。
  - L0～L1 -> 23h, L1～L2 -> 23^2h
- その他のユーザーについては、3~9(メール認証で上がりやすく)で、指定した条件(ISP(ASN)、地域、端末情報、UA等)に当てはまる場合L0～9。
  - メール認証ずみ: L3～4 -> 23h, 4～5 -> 23 \* 2h, 5～6 -> 23 \* 3h ... 23にLv - 2を掛ける / メール認証無し: L3～4 -> 23h, 4～5 -> 23 \* 2h, 5～6 -> 23 \* 2^2h ... 23に2^(Lv - 3)を掛ける。
- Lv上がるためには、上記の時間+上記の時間回分書き込み数が必要。例：メール認証済みでLv3 -> 4上がるためには、23時間+23回の書き込みが必要。

## 詳細仕様
- 要素:
  - 認証/登録・ログイン
    - 方式:
      - 認証のみ(Client ID)
        - Turnstile
      - 本登録(ID/PASS)
        - E-mail認証
      - OAuth(Google, Misskey等その他ActivityPub系)
        - OAuthプロバイダの信頼性管理 
    - 端末情報取得
      - 偽造ブラウザ規制
      - 信頼できるOAuthプロバイダでの登録時は取得しない
    - 認証信頼度管理
      - 認証試行制限・不正認証検知
  - 専ブラ用トークン
    - トークン発行・更新・失効
      - 1セッション1トークンとする。発行後、最初の専ブラ登録時に紐付け、以降同じトークンを使った専ブラ登録はできない
      - アカウントに対し5個まで、同一UAは2個までとする
        - 上限緩和リクエストで変更できるようにする
        - 超えた場合は発行古いものから無効化
    - 有効期限・Scope管理
      - クライアント識別
  - Authorization
    - Role・Permission
    - Admin Account
    - Deleter
    - 板単位・システム全体の権限
    - Cap発行、管理
      - 対象板指定できるようにする
      - 権限により規制回避指定も可
  - セッション
    - WrtAgreementKey Cookieによる認証状態維持
    - 有効期限・更新・失効
    - 同時セッション数制限
    - 個別・全セッションの強制ログアウト
  - 内部アカウント
    - Client IDから正式アカウントへの移行
    - 認証手段の追加・変更・解除
    - アカウント復旧
    - アカウント停止・削除
    - Lv管理・Lv変動履歴
  - 端末管理
    - Device ID生成
    - デバイスフィンガープリント
    - 端末とAccountの対応管理
  - Audit
    - 認証・セッションログ
    - アカウント操作ログ
    - 投稿者情報ログ
    - Lv変動・規制ログ
    - 管理者操作ログ
    - 保存期限・自動削除
  - Actor
    - 板Group Actor @bbs_${boardname}@3ch.io
    - 公開Actor (<- Account mode Post) @${username}@3ch.io
    - 板匿名Actor (<- 774 mode Post) @774_${boardname}@3ch.io
    - ActivityPub外部Actor
    - 自演防止用の公開識別子(名前欄のものでActorではない)はusernameを基に板別・週毎のランダムsaltを使いハッシュ値で生成
## Data
- accounts
  - id: 内部で使うAccount ID。PKEY
  - username: ユーザーが決める（ID/PASSのID。OAuthの場合は連携先のusernameを初期候補とし、別途決めてもらう）=preferredUsername。固定 UNIQUE
  - devices_id 信頼済みOAuthの場合NULL
  - name
  - password Client IDまたはOAuthの場合NULL
  - email: NULL可
  - client_id: 認証のみの際に使うClient-ID。NULL可
  - note: 運営用備考欄
- actors
  - typeいれる
- actor_keys
  - actor署名用の鍵
  - 名無し: 固定匿名Actor＋本文末尾の投稿者識別子という方式であれば、投稿者ごとに鍵ペアを生成する必要はない
- actor_follow
  - actor間の購読関係
- actor_blocks
  - actor間のブロック関係
- account_exps: Lv増減に使うアカウント経験値 -> Account DO
- account_post_audits: bbs.cgi規制用の各種書き込み記録 -> Account DO
  - last_posted_message: FlyRibbon規制用の前回投稿本文
  - last_posted_message2: FlyRibbon規制用の前々回投稿本文
  - last_created_subject: スレ立て規制用の前回スレ立てタイトル
  - last_created_message　スレ立て規制用の前回スレ立て本文
  - last_posted: FlyRibbon規制用の最終投稿時刻
  - last_created: スレ立て規制用の最終スレ立て時刻
  - recently_posts_lengths: 書き杉浦規制用の直近書き込み容量合計
  - recently_posts_counts: 書き杉浦規制用の直近書き込み数合計
  - recently_thread_creations_counts: 書き杉浦規制用の直近スレ立て数合計
  - recently_posts_count_started: 書き杉浦規制用の直近書き込み計測の開始時刻
- sessions -> Account DO
  - accounts_id
  - client_tokens_id 専ブラのみ
  - is_disabled
  - last_posted: 最終投稿時刻
- latest_posts -> Account DO
  - sessions_id NULL可。
  - caps_id NULL可。
  - board_id
  - thread_key
  - res_no
  - 利用者や管理者がセッション毎の最新N件分の書き込みを見れるようにするためのもの
- client_tokens -> Account DO
  - accounts_id ※sessionより前に発行される関係でこちらにも持たせる
  - user_agent
  - 専ブラ連携時、セッションを発行しclient_tokensと紐づけ、UAを登録
- devices
  - アカウントと紐づけられた端末情報（一部OAuthなど紐づかない場合もある）
  - いくつかの属性ごとに列分ける
- roles
  - REGULATER, DELETER, INSPECTOR
  - 必要な権限を割り当てる方式(ADMINは用意しない)
- account_roles
- caps
  - name
  - target_boards: カンマ区切りで板ID格納。NULLは全板
  - cap_roles_id
  - last_posted: 最終投稿時刻
- cap_roles
  - ADMIN, NORMAL, PLUS(記者CAP)から１つ
- account_caps
- oauth_identities
  - OAuth認証情報　複数可
  - accounts_id
  - oauth_providers
  - ...
- oauth_providers
- session_logs
  - tokenのログは含まない（紐づけ失敗が載らないので）
- client_token_logs
  - 投稿時の!#{token}が使われた際に記録
- account_logs
  - アカウント発行(新規認証)や退会、停止、Lv増減などのログ
- email_verifications
  - アカウントにメール登録・更新する際のメール認証時に使う。
- mail_send_logs
- poster_logs -> Thread DO
 

## Storage
- NOTE: SessionやTokenまわり、一時的な規制データ等はAccount DOに持たせる。Account情報やパスワード認証系、OAuth identify, 端末情報、Lv、権限やCap、Actor等は正本をD1に持ち(更新は非同期)、必要あればAccount DOにキャッシュする形で。各レスに付随するログはThread DO、それ以外のPHOEBE関連ログはD1
