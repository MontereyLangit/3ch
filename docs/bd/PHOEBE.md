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
> ID/PASS 方式は廃止し、ID とメールアドレスを入力してメールの確認コードで認証する方式に変えた。以下の「ID/PASS」「Password」はこの方式に読み替える（`accounts.password` は使わない）。実装は [auth-backend.md](../auth-backend.md) を参照する。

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
      - Accountに紐づけるDeviceは最大1件。最初に登録したDeviceとの対応は以後更新しない（正式登録済みAccountでも同様）。
    - 認証状態・認証手段の管理
      - OAuthIdentity、password、client_id のいずれも存在しないAccountは未認証と判定する。
      - Client-IDはTurnstile認証時のUAを保持する。Webセッションでは認証時のUAと異なるUAによる利用を拒否する。専ブラトークンおよび専ブラセッションにはこのUA一致制約を適用しない。
      - 認証画面に、ブラウザの変更・バージョンアップ等によるUAの変化によってClient-ID認証が利用できなくなる（失効する）可能性がある旨を明記する。
      - Client-IDからID/PASS、OAuth、またはその両方へのUpgradeを認める。Upgrade後はclient_idを解除し、Client-IDへのダウングレードは認めない。
      - ID/PASSとOAuthは併用可能。OAuthIdentityは複数登録可能で、登録数の上限は設けない。複数のOAuthプロバイダの信頼度は最も高いものを採用する。
      - 正式登録済みAccountについて、最後の認証手段の解除は禁止する。
      - OAuthIdentityの解除を理由とした既存Lvの再評価・引き下げは行わない。
    - 認証信頼度管理
      - 認証試行制限・不正認証検知
  - 専ブラ用トークン
    - トークン発行・更新・失効
      - ClientTokenはSessionに先行して発行する。初回利用時の投稿確認を経て専ブラSessionを発行し、1対1で紐づける。以降、同一Tokenで別のSessionを発行することはできない。
      - 紐づけ済みのSessionとClientTokenは、いずれかが失効した場合に他方も失効させ、再利用不可とする。未連携のTokenも個別に失効可能とする。
      - アカウントに対し5個まで、同一UAは2個までとする
        - Accountごとに上限を変更可能とする。上限緩和の申請機能は設けず、運営スレ・メールで依頼を受け、管理者が設定を変更する。変更操作はAdminAuditに記録する。
        - 超えた場合は発行古いものから無効化
    - 有効期限・Scope管理
      - クライアント識別
  - Authorization
    - Role・Permission
      - rolesを権限マスタとし、独立したPermissionマスタは設けない。
      - account_rolesごとにtarget_boardsを指定可能とする。指定された板内でのみ当該Roleの権限を行使でき、NULL（指定なし）の場合は全板を対象とする。全板対象であること自体は、板に属さないシステム操作の権限を追加付与するものではない。
    - Admin Account
    - Deleter
    - 板単位・システム全体の権限
    - 公開投稿の名前欄の★表示
      - ローカルでは投稿先の板で有効なRoleを持つAccountが公開投稿した場合のみ、名前の末尾に★を付ける。匿名投稿には付けない。
      - 外部から受信した名前に含まれる★はすべて☆に変換する。署名検証を経て投稿者と確認できた外部ActorのURIが管理者の登録リストに一致する場合のみ、変換後の名前の末尾に★を付ける。
      - ★は表示専用とし、外部Actorに管理権限や投稿規制の免除を与えない。
  - セッション
    - WrtAgreementKey Cookieによるセッション維持（Sessionの存在とAccountの認証済み状態は別概念）
    - Session発行タイミング
      - Web版: 投稿には常に認証を要求し、認証成功時にWeb Sessionを発行する。
      - 専ブラ（未認証）: 認証不要板への初回書き込み時に投稿確認画面を表示し、同時に未認証AccountのSessionを発行する。そのCookieを付けた再送を確認済みとする。
      - 専ブラ（認証済み）: 発行済みClientTokenを初めて利用して書き込む際に投稿確認画面を表示し、同時にSessionを発行してTokenに紐づける。
    - 有効期限・更新・失効
    - 同時セッション数制限（Account単位の設定で変更可能）
    - 個別・全セッションの強制ログアウト
  - 内部アカウント
    - Client IDから正式アカウントへの移行
    - 認証手段の追加・変更・解除
    - アカウント復旧
    - アカウント停止・削除
    - Lv管理・Lv変動履歴
      - Lvの正本はD1のaccounts.lvとし、経験値等の高頻度更新状態はAccount DOに保持する。
  - 端末管理
    - Device ID生成
    - デバイスフィンガープリント
    - 端末とAccountの対応管理
  - Audit
    - 認証・セッションログ
      - 認証失敗時はAuthFailedLogに記録する。AccountやDeviceを特定できない場合でも記録する。
    - アカウント操作ログ
    - 投稿者情報ログ
    - Lv変動・規制ログ
    - 管理者操作ログ
      - AdminAuditに操作主体のAccount、操作時に該当したRole、対象操作の文字列を記録する。
    - 保存期限・自動削除
  - Actor
    - 板Group Actor @bbs_${boardname}@3ch.io
    - 公開Actor (<- Account mode Post) @${username}@3ch.io
    - 板匿名Actor (<- 774 mode Post) @774_${boardname}@3ch.io
    - ActivityPub外部Actor
    - 公開Actorは正式アカウント登録時（Client-IDからのUpgradeを含む）に生成する。板Group Actor・板匿名Actorは板登録時に生成する。初回利用時の遅延生成は採用しない。外部Actorは外部から取得したものを管理する。
    - 自演防止用の公開識別子(名前欄のものでActorではない)はusernameを基に板別・週毎のランダムsaltを使いハッシュ値で生成する。usernameを持たない未認証・Client-ID認証利用者は従来の16桁識別子を利用する。従来識別子の生成仕様はSLIP側の設計を参照する。
## Data
- accounts -> PHOEBE D1
  - id: 内部で使うAccount ID。PKEY
  - username: ユーザーが決める（ID/PASSのID。OAuthの場合は連携先のusernameを初期候補とし、別途決めてもらう）=preferredUsername。固定 UNIQUE。正式登録前はNULL可
  - devices_id: 最初に紐づけたDevice。NULL可（信頼済みOAuthでの登録時は取得しない）。一度紐づけたら更新しない
  - name
  - password: ID/PASS認証手段を持たない場合NULL。OAuthとの併用可
  - email: NULL可
  - client_id: Client-ID認証時のUA。NULL可。Web SessionにのみUA一致制約を適用する
  - lv: 現在のLv（0～10）。D1を正本とする
  - session_limit: Accountごとの同時セッション数上限
  - client_token_limit: Accountごとの専ブラトークン数上限（既定5）
  - client_token_per_ua_limit: Accountごとの同一UAの専ブラトークン数上限（既定2）
  - note: 運営用備考欄
- actors -> ACTIVITYPUB D1
  - type: public / board_group / board_anonymous / external
- external_actor_caps -> ACTIVITYPUB D1
  - actors_id: ★表示対象の外部Actor URI（主キー、actors.idを参照）。Actor削除時に登録も削除する。
  - created_at: 登録時刻
- actor_keys -> ACTIVITYPUB D1
  - actor署名用の鍵
  - 名無し: 固定匿名Actor＋本文末尾の投稿者識別子という方式であれば、投稿者ごとに鍵ペアを生成する必要はない
- actor_follows -> ACTIVITYPUB D1
  - actor間の購読関係
- actor_blocks -> ACTIVITYPUB D1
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
  - board_id
  - thread_key
  - res_no
  - 利用者や管理者がセッション毎の最新N件分の書き込みを見れるようにするためのもの
- client_tokens -> Account DO
  - accounts_id ※sessionより前に発行される関係でこちらにも持たせる
  - user_agent
  - 専ブラ連携時、セッションを発行しclient_tokensと紐づけ、UAを登録
- account_icons
  - accounts_id
  - name: 公開URLに使うランダムな名前（画像はR2の `icons/<name>.png`）
- devices
  - アカウントと紐づけられた端末情報（一部OAuthなど紐づかない場合もある）
  - いくつかの属性ごとに列分ける
- roles
  - REGULATER, DELETER, INSPECTOR
  - 必要な権限を割り当てる方式(ADMINは用意しない)
- account_roles
  - target_boards: カンマ区切りで板ID格納。NULLは全板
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
- auth_failed_logs
  - account_id: 特定できる場合のみ
  - ip
  - user_agent
  - device_id: 取得できる場合のみ
  - 認証失敗時刻等
- admin_audits
  - account_id: 操作主体のAccount
  - roles: 操作時に該当したRole
  - operation: 対象操作の文字列
  - 操作時刻等
- logs（投稿者情報ログ） -> Thread DO。[BBS.md](BBS.md) を参照
 


## 概念ER図

PHOEBEの概念データモデル。D1 / Durable Objectsの配置、物理的なPK・FK、型、インデックス等はここでは表現しない。BoardおよびPostは掲示板側の外部エンティティとする。関連の多重度に加え、詳細仕様で定める業務制約を適用する。

### 全体

```mermaid
erDiagram
    Account }o..o| Device : uses
    Account ||..o{ OAuthIdentity : links
    OAuthProvider ||..o{ OAuthIdentity : provides
    Account ||..o{ EmailVerification : requests

    Account ||..o{ Session : owns
    Account ||..o{ ClientToken : owns
    ClientToken o|..o| Session : binds
    Account ||..o| AccountExp : accumulates
    Account ||..o| AccountPostAudit : maintains

    Account ||..o{ AccountRole : assigned
    Role ||..o{ AccountRole : defines
    AccountRole }o..o{ Board : targets

    Account o|..o| Actor : represents
    Board o|..o{ Actor : represents
    Actor ||..o| ExternalActorCap : marks
    Actor ||..o{ ActorKey : has
    Actor }o..o{ Actor : follows
    Actor }o..o{ Actor : blocks

    Account ||..o{ LatestPost : tracks
    Session o|..o{ LatestPost : tracks
    Post ||..o{ LatestPost : referenced

    Account o|..o{ AccountLog : audited
    Session o|..o{ SessionLog : audited
    ClientToken o|..o{ ClientTokenLog : audited
    EmailVerification o|..o{ MailSendLog : associated
    Account o|..o{ AuthFailedLog : associated
    Device o|..o{ AuthFailedLog : associated
    Account ||..o{ AdminAudit : performs
    Role }o..o{ AdminAudit : exercised
    Post ||..o{ PosterLog : audited
```

### 認証・セッション・信頼性

```mermaid
erDiagram
    Account }o..o| Device : uses
    Account ||..o{ OAuthIdentity : links
    OAuthProvider ||..o{ OAuthIdentity : provides
    Account ||..o{ EmailVerification : requests
    Account ||..o{ Session : owns
    Account ||..o{ ClientToken : owns
    ClientToken o|..o| Session : binds
    Account ||..o| AccountExp : accumulates
    Account ||..o| AccountPostAudit : maintains

    Account {
        attribute id
        attribute username
        attribute name
        attribute password
        attribute email
        attribute client_id
        attribute lv
        attribute session_limit
        attribute client_token_limit
        attribute client_token_per_ua_limit
        attribute note
    }
    Device {
        attribute fingerprint
    }
    OAuthProvider {
        attribute trustLevel
    }
    Session {
        attribute isDisabled
        attribute lastPosted
        attribute expiresAt
    }
    ClientToken {
        attribute userAgent
        attribute scope
        attribute expiresAt
    }
```

- Accountは未認証、Client-ID、ID/PASS、OAuthを共通に扱う。認証状態は保有する認証手段から導出する。
- DeviceはAccountあたり0～1件。最初の紐づけ後は変更不可。
- SessionとClientTokenの関連は連携前およびWeb・未認証専ブラSessionを含めると0～1対0～1。連携済みの認証済み専ブラでは1対1であり、失効も連動する。関連するAccountは一致しなければならない。
- AccountExpはLv増減のための状態、AccountPostAuditは投稿規制の判定状態であり、監査ログとは区別する。

#### 認証状態遷移

```mermaid
stateDiagram-v2
    state "未認証" as Unauthenticated
    state "Client-ID認証" as ClientId
    state "ID/PASS" as Password
    state "OAuth" as OAuth
    state "ID/PASS + OAuth" as Both

    [*] --> Unauthenticated
    Unauthenticated --> ClientId : Turnstile認証
    Unauthenticated --> Password : 本登録
    Unauthenticated --> OAuth : OAuth登録
    ClientId --> Password : Upgrade
    ClientId --> OAuth : Upgrade
    ClientId --> Both : Upgrade
    Password --> Both : OAuth追加
    OAuth --> Both : ID/PASS追加
    Both --> Password : OAuth全解除
    Both --> OAuth : Password解除
```

正式登録後に最後の認証手段を解除する遷移は存在しない。OAuthの追加・一部解除はOAuthIdentityの件数が変化するだけであり、解除のみを理由としてLvは再評価しない。

### Authorization

```mermaid
erDiagram
    Account ||..o{ AccountRole : assigned
    Role ||..o{ AccountRole : defines
    AccountRole }o..o{ Board : targets
```

- Roleを権限マスタとし、独立したPermissionエンティティは設けない。
- 管理者は専用のAccount種別ではなくRoleを付与されたAccountとして表現する。
- AccountRoleの対象板は概念上多対多。target_boardsがNULLの場合は全板に適用する。

### ActivityPub Actor

```mermaid
classDiagram
    Actor <|-- PublicActor
    Actor <|-- BoardGroupActor
    Actor <|-- AnonymousActor
    Actor <|-- ExternalActor
    Account "1" -- "0..1" PublicActor
    Board "1" -- "1" BoardGroupActor
    Board "1" -- "1" AnonymousActor
    ExternalActor "1" -- "0..1" ExternalActorCap
    Actor "1" -- "0..*" ActorKey
```

- Actorの特殊化を示す概念図。物理的にサブタイプ別テーブルを設けることを意味しない。
- 正式登録済みAccountは公開Actorを1件持つ。未認証・Client-ID段階は公開Actorを持たない。
- BoardはGroup Actor・板匿名Actorを各1件持つ。
- ローカルActorは登録時に生成する。匿名投稿者ごとのActorや鍵ペアは生成しない。
- 管理者は外部Actorを全板共通の★表示リストに登録・解除できる（AP-19・AP-22）。登録・判定時に `actors.type = 'external'` を確認し、表示名やユーザー名では照合しない。
- 外部ActorはローカルAccount・Boardを必須としない。
- 自演防止用公開識別子はActorではなく導出値として扱う。

### Audit・投稿履歴

```mermaid
erDiagram
    Account ||..o{ LatestPost : tracks
    Session o|..o{ LatestPost : tracks
    Post ||..o{ LatestPost : referenced
    Account o|..o{ AccountLog : audited
    Session o|..o{ SessionLog : audited
    ClientToken o|..o{ ClientTokenLog : audited
    EmailVerification o|..o{ MailSendLog : associated
    Account o|..o{ AuthFailedLog : associated
    Device o|..o{ AuthFailedLog : associated
    Account ||..o{ AdminAudit : performs
    Role }o..o{ AdminAudit : exercised
    Post ||..o{ PosterLog : audited
```

| エンティティ | 責務 |
| --- | --- |
| AccountPostAudit | bbs.cgiのリアルタイム投稿規制判定に用いる状態 |
| LatestPost | Account・Session単位で最新N件の投稿を参照するための履歴 |
| PosterLog | 個々のレスに付随する投稿者情報ログ |
| AuthFailedLog | 認証失敗・不正認証試行の記録 |
| AdminAudit | 管理操作と操作時の権限の記録 |

監査ログのAccount・Session等との関連は概念上の参照を表し、削除済み・未特定の主体の記録保持を妨げる物理FK制約を要求するものではない。認証失敗ログはAccount・Deviceともに不明でも記録できる。AdminAuditのRoleは操作時点の情報を保持する。

## Storage

- **PHOEBE D1** はAccount、パスワード、OAuthプロバイダーと連携情報、メール認証、端末、Lv、権限の正本とする。Misskey等のOAuth連携情報もここに保存する。
- **ACTIVITYPUB D1** はローカル・外部Actor、外部Actorの★表示リスト、署名鍵、購読・ブロック関係、レスと投稿（Object URI）の対応、配送待ちのActivityの正本とする。投稿の本文は持たない（正本はThread DO）。連合の動作は [ActivityPub_Threadiverse_Textboard.md](ActivityPub_Threadiverse_Textboard.md)。WebFinger、署名検証、配送先の検索はこのDBで完結する。
- **LOGGING D1** は投稿者ログ以外のPHOEBE関連ログを保存する。
- **Account DO** はSession、Token、経験値、一時的な規制データ、直近の投稿履歴を管理する。必要に応じてPHOEBE D1の情報をキャッシュし、D1への非同期更新の再試行には `outbox_events` の利用を検討する。
- **Thread DO** はレスごとの投稿者ログを保存する。表は掲示板側の `logs`（[BBS.md](BBS.md)）で、`logs.actor_id` はACTIVITYPUB D1の `actors.id`（Actor URI）を論理参照する。

`actors.accounts_id` はPHOEBE D1の `accounts.id`、`actors.board_id` は板IDを論理参照する。DBをまたぐ外部キーやJOINは使わない。公開Actorを引く場合はAccount IDをACTIVITYPUB D1のAP-06に渡す。正式登録・板登録時のActor作成（AP-01）は別DBへの書き込みとなるため、再試行時は既存ActorをAP-06・AP-05で確認し、不足分だけを作成する。

## DDL
[DDL.sql](DDL.sql) の PHOEBE D1・ACTIVITYPUB D1・LOGGING D1・Account DO の節。掲示板側（BBS D1・Board DO・Thread DO と、LOGGING D1 の `recent_posts`）は [BBS.md](BBS.md) を参照。

## 想定SQL一覧と実行計画

詳細仕様から想定される問い合わせ・更新を、[DDL.sql](DDL.sql) を適用したローカルの D1 / SQLite-backed Durable Object で実行し、結果と `EXPLAIN QUERY PLAN` を記録したもの。SQLは設計段階の想定であり、実装済みの処理ではない。

### 検証方法

- `node scripts/phoebe-sql-check.mjs docs/bd/PHOEBE.md` で再生成する（`npm run hx4s:setup` 済みで wrangler が node_modules にあること）。下の BEGIN/END マーカーの間を置き換える。期待と異なる結果が1件でもあれば終了コード1。
- Wrangler の `createTestHarness` で一時ディレクトリにローカル Worker を起動し、PHOEBE D1・ACTIVITYPUB D1・LOGGING D1・Account DO（`new_sqlite_classes`）を別々のストレージとして持たせる。DDL のセクションごとに各ストレージへ適用する。本番の wrangler.jsonc・本番データには触れない。
- 想定クエリごとにテストデータに対する結果（件数・値）を確かめる。あわせて、制約による拒否（username・検証済みメールの一意性、sessions と client_tokens の Account 一致・1対1、使用中トークンの削除禁止、板Actorの重複など）とログ INSERT の冪等性も確認している。
- パラメータは `?1`, `?2` …（D1・DO の `sql.exec` とも利用可）。時刻はUnixミリ秒。Account DO の各表は Account ごとのインスタンスに閉じるため、`accounts_id` で絞り込まない。
- `sqlite_version()` は D1・DO とも認可されないため、ランタイムの版（wrangler・workerd）を記録する。インデックスは DDL にあるもの（PK・UNIQUE・部分UNIQUE）だけで、ANALYZE は実行していない。

### 実行計画の所見

実行計画の要約で `SCAN` はテーブル（または索引）全体の走査を表す。インデックス名の付かない `SEARCH t` も、min/max や索引の無い条件で表全体を読むため走査として扱った。

PHOEBE D1

- 全件走査になるのは P-06（`accounts.devices_id`）、P-09・P-17（`email_verifications` の Account・期限）、P-22～P-25（`oauth_identities.accounts_id`）、P-34（`account_roles.roles_id`）。
- 優先度が高いのは、認証状態の導出・OAuth 解除・パスワード解除で毎回読む `oauth_identities(accounts_id)`（P-22～P-25）。P-06・P-09・P-17・P-34 は管理画面・バッチ・再送制限で、件数が増えるまでは許容できる。
- username（`COLLATE NOCASE` の UNIQUE）は等価検索・前方一致 LIKE（P-30）ともインデックスを使う。検証済みメール（P-13）は部分インデックスを使う。Role の板判定（P-33）・剥奪（P-35）は `uq_account_roles_scope` を使う。
- 検証済みメールの部分UNIQUEインデックスは大文字小文字を区別する（`ALICE@example.com` と `alice@example.com` を別に登録できた）。DDL のコメントどおり、アプリケーションで正規化したメールアドレスを保存する必要がある。

ACTIVITYPUB D1

- WebFinger（AP-03）と板Actorの検索（AP-05）は部分UNIQUEインデックスを使う。公開Actorの検索（AP-06）は `actors.accounts_id` のUNIQUEインデックスを使う。
- 送信署名鍵の取得（AP-08）と配送先一覧（AP-13）は配送時に繰り返し読むため、`idx_actor_keys_active` と `idx_actor_follows_following` を用意した。
- レスと外部の投稿の対応（`objects`）は、Object URI の主キー（AP-23～AP-25・AP-29）、板・スレッド・レス番号の `uq_objects_post`（AP-26）、投稿者ごとの `idx_objects_actor`（AP-27）、スレ立てだけの `idx_objects_threads`（AP-28）で引く。
- 配送するActivity（`outbound_activities`）は主キーで取得し（AP-31）、期限切れの削除（AP-32）は `idx_outbound_activities_created` を使う。
- ブロック元の逆引き（AP-18）は複合主キーの索引全体を走査する。件数に応じて `actor_blocks(blocked_id)` を検討する。
- ★表示判定（AP-20）は主キー検索。管理画面の一覧（AP-21）は登録リストを起点にし、初回は空文字列、次ページは前ページ末尾のActor URIを渡す。

LOGGING D1

- 認証試行のたびに数える IP 単位の件数（L-12・L-19・L-20）は、`auth_failed_logs`・`session_logs`・`client_token_logs` の `(ip, created_at)` を使う。IPv6 の /64 は `LIKE` だとインデックスが使われないため、`:` から `;` までの文字の範囲で指定する。/64 の範囲では `created_at` をインデックスで絞れず、その /64 の保存中の記録をすべて読む。
- ほかの参照と削除は全件走査（L-07～L-11、L-13～L-18）。
- それ以外の参照は管理・調査用で、本番投入前に `(accounts_id, created_at)`、`(sessions_id)`、`(client_tokens_id, created_at)`、`(email_verifications_id)`、`(devices_id, created_at)`、`admin_audits(created_at)`・`(target_type, target_id, created_at)` などを検討する。保存期限切れの削除（L-18）は各表の `created_at` にインデックスが無いと、バッチごとに表全体を読む。

Account DO

- `client_tokens`・`sessions`・`outbox_events` の件数・一覧・上限超過の失効（A-04、A-06、A-11～A-16、A-20、A-34、A-36）は全件走査だが、走査範囲は1 Account の行に限られる。失効・期限切れ行の削除（A-31、A-32）を続ければ件数は上限＋失効履歴程度に収まる。DO は読んだ行数で課金されるため、削除を止めると走査コストが増える。
- `latest_posts` の新しい順（A-28）は INTEGER PRIMARY KEY を逆順に読んで LIMIT で止まるため、要約上は SCAN でも読む行数は N 件程度。Session 別（A-29）と、Session 削除時の `ON DELETE SET NULL`（A-31 の `SCAN latest_posts`）は全件走査だが、A-30 で N 件に切り詰める前提では小さい。
- 使用中トークンの削除は外部キー（RESTRICT）で拒否されるため、削除は Session → トークンの順に行う（A-31 → A-32）。A-32 の存在確認は `sessions.client_tokens_id` の UNIQUE インデックスを使う。

### SQL一覧

<!-- BEGIN phoebe-sql-check: node scripts/phoebe-sql-check.mjs の出力。手で編集しない -->

検証環境: Wrangler createTestHarness（workerd）上のローカルD1 ×3（PHOEBE / ACTIVITYPUB / LOGGING）、SQLite-backed Durable Object（Account）。wrangler 4.170.0、workerd 1.20261129.1。DDLは docs/bd/DDL.sql をセクションごとに各ストレージへ適用した。ANALYZE は実行していない。

結果: 想定クエリ 130 件、補助ステップ（テストデータ投入・制約違反・冪等性の確認）を含め 204 ステップ中 204 件が期待どおり。

#### PHOEBE D1

| ID | 用途 | 結果 | 実行計画の要約 |
| --- | --- | --- | --- |
| P-01 | 端末登録（フィンガープリントが既存なら何もしない） | OK | — |
| P-02 | フィンガープリントから端末IDを取得 | OK | INDEX/PK |
| P-03 | 未認証Account作成（専ブラ初回書き込みの投稿確認時） | OK | — |
| P-04 | 端末の初回紐づけ（紐づけ済みなら更新しない） | OK | INDEX/PK |
| P-05 | Client-ID認証（Turnstile成功時のUAを保存） | OK | INDEX/PK |
| P-06 | 端末に紐づくAccount一覧（端末とAccountの対応管理・複垢調査） | OK | SCAN accounts / TEMP B-TREE |
| P-07 | username重複確認（大文字小文字無視） | OK | INDEX/PK |
| P-08 | メール認証の発行 | OK | — |
| P-09 | メール認証の再送制限（Account単位の直近発行数） | OK | SCAN email_verifications |
| P-10 | メール認証トークンの照会 | OK | INDEX/PK |
| P-11 | メール認証の失敗回数加算 | OK | INDEX/PK |
| P-12 | メール認証の消費（未消費・期限内・試行上限内のみ） | OK | INDEX/PK |
| P-13 | 検証済みメールアドレスの重複確認・アカウント復旧時の検索 | OK | INDEX/PK |
| P-14 | Client-IDからID/PASSへのUpgrade（client_id解除） | OK | INDEX/PK |
| P-15 | ID/PASSログイン（usernameから資格情報取得） | OK | INDEX/PK |
| P-16 | メールアドレス変更の反映 | OK | INDEX/PK |
| P-17 | 期限切れメール認証の削除（バッチ） | OK | SCAN email_verifications |
| P-18 | OAuthプロバイダ登録 | OK | — |
| P-19 | issuerからOAuthプロバイダ取得（コールバック時） | OK | INDEX/PK |
| P-20 | OAuthログイン（provider + subject からAccount取得） | OK | INDEX/PK |
| P-21 | OAuthIdentity登録（新規登録・追加連携） | OK | — |
| P-22 | Accountの認証状態・OAuth最大信頼度の導出（キャッシュ再構築時） | OK | SCAN i, i |
| P-23 | 連携済みOAuthIdentity一覧 | OK | SCAN i / TEMP B-TREE |
| P-24 | OAuthIdentity解除（最後の認証手段は解除不可） | OK | SCAN oauth_identities |
| P-25 | パスワード解除（OAuthIdentityが残る場合のみ） | OK | SCAN oauth_identities |
| P-26 | Account取得（Account DOキャッシュの再構築・セッション解決時） | OK | INDEX/PK |
| P-27 | Lv更新（楽観的排他：旧Lv一致時のみ） | OK | INDEX/PK |
| P-28 | セッション・専ブラトークン上限の変更（管理者） | OK | INDEX/PK |
| P-29 | アカウント停止・削除（論理） | OK | INDEX/PK |
| P-30 | 管理画面のusername前方一致検索 | OK | INDEX/PK |
| P-31 | Role付与 | OK | — |
| P-32 | AccountのRole一覧（認可キャッシュ） | OK | INDEX/PK |
| P-33 | 板に対するRole保有判定（NULLは全板） | OK | INDEX/PK |
| P-34 | Role保有者一覧（管理画面） | OK | SCAN ar / TEMP B-TREE |
| P-35 | Role剥奪 | OK | INDEX/PK |
| P-36 | アイコンの登録・変更 | OK | — |
| P-37 | アイコンの取得 | OK | INDEX/PK |
| P-38 | アイコンの削除 | OK | INDEX/PK |

##### P-01 端末登録（フィンガープリントが既存なら何もしない）

```sql
INSERT INTO devices(id, fingerprint, platform, architecture, hardware_concurrency, screen_width, screen_height, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
ON CONFLICT(fingerprint) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### P-02 フィンガープリントから端末IDを取得

```sql
SELECT id FROM devices WHERE fingerprint = ?1;
```

```text
SEARCH devices USING INDEX sqlite_autoindex_devices_2 (fingerprint=?)
```

##### P-03 未認証Account作成（専ブラ初回書き込みの投稿確認時）

```sql
INSERT INTO accounts(id, devices_id, created_at, updated_at) VALUES (?1, ?2, ?3, ?3);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### P-04 端末の初回紐づけ（紐づけ済みなら更新しない）

```sql
UPDATE accounts SET devices_id = ?2, updated_at = ?3 WHERE id = ?1 AND devices_id IS NULL;
```

```text
SEARCH accounts USING INDEX sqlite_autoindex_accounts_1 (id=?)
```

##### P-05 Client-ID認証（Turnstile成功時のUAを保存）

```sql
UPDATE accounts SET client_id = ?2, updated_at = ?3
WHERE id = ?1 AND username IS NULL AND password IS NULL AND status = 'active';
```

```text
SEARCH accounts USING INDEX sqlite_autoindex_accounts_1 (id=?)
```

##### P-06 端末に紐づくAccount一覧（端末とAccountの対応管理・複垢調査）

```sql
SELECT id, username, lv, status, created_at FROM accounts WHERE devices_id = ?1 ORDER BY created_at;
```

```text
SCAN accounts
USE TEMP B-TREE FOR ORDER BY
```

##### P-07 username重複確認（大文字小文字無視）

```sql
SELECT 1 AS taken FROM accounts WHERE username = ?1;
```

```text
SEARCH accounts USING COVERING INDEX sqlite_autoindex_accounts_2 (username=?)
```

##### P-08 メール認証の発行

```sql
INSERT INTO email_verifications(id, accounts_id, email, purpose, token_hash, created_at, expires_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### P-09 メール認証の再送制限（Account単位の直近発行数）

```sql
SELECT count(*) AS n FROM email_verifications WHERE accounts_id = ?1 AND created_at > ?2;
```

```text
SCAN email_verifications
```

##### P-10 メール認証トークンの照会

```sql
SELECT id, accounts_id, email, purpose, attempts, expires_at, consumed_at
FROM email_verifications WHERE token_hash = ?1;
```

```text
SEARCH email_verifications USING INDEX sqlite_autoindex_email_verifications_2 (token_hash=?)
```

##### P-11 メール認証の失敗回数加算

```sql
UPDATE email_verifications SET attempts = attempts + 1 WHERE id = ?1 AND consumed_at IS NULL;
```

```text
SEARCH email_verifications USING INDEX sqlite_autoindex_email_verifications_1 (id=?)
```

##### P-12 メール認証の消費（未消費・期限内・試行上限内のみ）

```sql
UPDATE email_verifications SET consumed_at = ?2
WHERE id = ?1 AND consumed_at IS NULL AND expires_at > ?2 AND attempts < ?3
RETURNING accounts_id, email, purpose;
```

```text
SEARCH email_verifications USING INDEX sqlite_autoindex_email_verifications_1 (id=?)
```

##### P-13 検証済みメールアドレスの重複確認・アカウント復旧時の検索

```sql
SELECT id, username, status FROM accounts WHERE email = ?1 AND email_verified_at IS NOT NULL;
```

```text
SEARCH accounts USING INDEX uq_accounts_verified_email (email=?)
```

##### P-14 Client-IDからID/PASSへのUpgrade（client_id解除）

```sql
UPDATE accounts
SET username = ?2, password = ?3, email = ?4, email_verified_at = ?5, client_id = NULL, updated_at = ?5
WHERE id = ?1 AND password IS NULL AND status = 'active';
```

```text
SEARCH accounts USING INDEX sqlite_autoindex_accounts_1 (id=?)
```

##### P-15 ID/PASSログイン（usernameから資格情報取得）

```sql
SELECT id, password, status, lv FROM accounts WHERE username = ?1;
```

```text
SEARCH accounts USING INDEX sqlite_autoindex_accounts_2 (username=?)
```

##### P-16 メールアドレス変更の反映

```sql
UPDATE accounts SET email = ?2, email_verified_at = ?3, updated_at = ?3 WHERE id = ?1 AND status = 'active';
```

```text
SEARCH accounts USING INDEX sqlite_autoindex_accounts_1 (id=?)
```

##### P-17 期限切れメール認証の削除（バッチ）

```sql
DELETE FROM email_verifications
WHERE id IN (SELECT id FROM email_verifications WHERE expires_at <= ?1 LIMIT ?2);
```

```text
SEARCH email_verifications USING COVERING INDEX sqlite_autoindex_email_verifications_1 (id=?)
LIST SUBQUERY 1
  `-- SCAN email_verifications
```

##### P-18 OAuthプロバイダ登録

```sql
INSERT INTO oauth_providers(id, name, issuer, trust_level, is_enabled, created_at, updated_at)
VALUES (?1, ?2, ?3, ?4, 1, ?5, ?5);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### P-19 issuerからOAuthプロバイダ取得（コールバック時）

```sql
SELECT id, trust_level, is_enabled FROM oauth_providers WHERE issuer = ?1;
```

```text
SEARCH oauth_providers USING INDEX sqlite_autoindex_oauth_providers_2 (issuer=?)
```

##### P-20 OAuthログイン（provider + subject からAccount取得）

```sql
SELECT a.id, a.status, a.lv
FROM oauth_identities i JOIN accounts a ON a.id = i.accounts_id
WHERE i.oauth_providers_id = ?1 AND i.subject = ?2;
```

```text
SEARCH i USING INDEX sqlite_autoindex_oauth_identities_2 (oauth_providers_id=? AND subject=?)
SEARCH a USING INDEX sqlite_autoindex_accounts_1 (id=?)
```

##### P-21 OAuthIdentity登録（新規登録・追加連携）

```sql
INSERT INTO oauth_identities(id, accounts_id, oauth_providers_id, subject, preferred_username, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### P-22 Accountの認証状態・OAuth最大信頼度の導出（キャッシュ再構築時）

```sql
SELECT a.id, a.status, a.lv, a.username,
       a.client_id IS NOT NULL AS has_client_id,
       a.password IS NOT NULL AS has_password,
       (SELECT count(*) FROM oauth_identities i WHERE i.accounts_id = a.id) AS oauth_count,
       (SELECT max(p.trust_level) FROM oauth_identities i
          JOIN oauth_providers p ON p.id = i.oauth_providers_id
         WHERE i.accounts_id = a.id AND p.is_enabled = 1) AS oauth_trust
FROM accounts a WHERE a.id = ?1;
```

```text
SEARCH a USING INDEX sqlite_autoindex_accounts_1 (id=?)
CORRELATED SCALAR SUBQUERY 1
  `-- SCAN i
CORRELATED SCALAR SUBQUERY 2
  `-- SEARCH i
  `-- SEARCH p USING INDEX sqlite_autoindex_oauth_providers_1 (id=?)
```

##### P-23 連携済みOAuthIdentity一覧

```sql
SELECT i.id, p.name, i.preferred_username, i.created_at
FROM oauth_identities i JOIN oauth_providers p ON p.id = i.oauth_providers_id
WHERE i.accounts_id = ?1 ORDER BY i.created_at;
```

```text
SCAN i
SEARCH p USING INDEX sqlite_autoindex_oauth_providers_1 (id=?)
USE TEMP B-TREE FOR ORDER BY
```

##### P-24 OAuthIdentity解除（最後の認証手段は解除不可）

```sql
DELETE FROM oauth_identities
WHERE id = ?1 AND accounts_id = ?2
  AND ((SELECT password FROM accounts WHERE id = ?2) IS NOT NULL
       OR (SELECT count(*) FROM oauth_identities WHERE accounts_id = ?2) > 1);
```

```text
SEARCH oauth_identities USING INDEX sqlite_autoindex_oauth_identities_1 (id=?)
SCALAR SUBQUERY 1
  `-- SEARCH accounts USING INDEX sqlite_autoindex_accounts_1 (id=?)
SCALAR SUBQUERY 2
  `-- SCAN oauth_identities
```

##### P-25 パスワード解除（OAuthIdentityが残る場合のみ）

```sql
UPDATE accounts SET password = NULL, updated_at = ?2
WHERE id = ?1 AND password IS NOT NULL
  AND EXISTS (SELECT 1 FROM oauth_identities WHERE accounts_id = ?1);
```

```text
SEARCH accounts USING INDEX sqlite_autoindex_accounts_1 (id=?)
SCALAR SUBQUERY 1
  `-- SCAN oauth_identities
```

##### P-26 Account取得（Account DOキャッシュの再構築・セッション解決時）

```sql
SELECT id, username, devices_id, name, email, email_verified_at, client_id, lv,
       session_limit, client_token_limit, client_token_per_ua_limit, status, updated_at
FROM accounts WHERE id = ?1;
```

```text
SEARCH accounts USING INDEX sqlite_autoindex_accounts_1 (id=?)
```

##### P-27 Lv更新（楽観的排他：旧Lv一致時のみ）

```sql
UPDATE accounts SET lv = ?3, updated_at = ?4 WHERE id = ?1 AND lv = ?2 RETURNING lv;
```

```text
SEARCH accounts USING INDEX sqlite_autoindex_accounts_1 (id=?)
```

##### P-28 セッション・専ブラトークン上限の変更（管理者）

```sql
UPDATE accounts SET session_limit = ?2, client_token_limit = ?3, client_token_per_ua_limit = ?4, updated_at = ?5
WHERE id = ?1;
```

```text
SEARCH accounts USING INDEX sqlite_autoindex_accounts_1 (id=?)
```

##### P-29 アカウント停止・削除（論理）

```sql
UPDATE accounts SET status = ?2, updated_at = ?3 WHERE id = ?1 AND status <> ?2;
```

```text
SEARCH accounts USING INDEX sqlite_autoindex_accounts_1 (id=?)
```

##### P-30 管理画面のusername前方一致検索

```sql
SELECT id, username, lv, status FROM accounts WHERE username LIKE ?1 ORDER BY username LIMIT ?2;
```

```text
SEARCH accounts USING INDEX sqlite_autoindex_accounts_2 (username>? AND username<?)
```

##### P-31 Role付与

```sql
INSERT INTO account_roles(id, accounts_id, roles_id, target_boards, created_at) VALUES (?1, ?2, ?3, ?4, ?5);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### P-32 AccountのRole一覧（認可キャッシュ）

```sql
SELECT ar.roles_id, ar.target_boards FROM account_roles ar WHERE ar.accounts_id = ?1;
```

```text
SEARCH ar USING INDEX uq_account_roles_scope (accounts_id=?)
```

##### P-33 板に対するRole保有判定（NULLは全板）

```sql
SELECT EXISTS (
  SELECT 1 FROM account_roles
  WHERE accounts_id = ?1 AND roles_id = ?2
    AND (target_boards IS NULL OR instr(',' || target_boards || ',', ',' || ?3 || ',') > 0)
) AS allowed;
```

```text
SCAN CONSTANT ROW
SCALAR SUBQUERY 1
  `-- SEARCH account_roles USING INDEX uq_account_roles_scope (accounts_id=? AND roles_id=?)
```

##### P-34 Role保有者一覧（管理画面）

```sql
SELECT ar.accounts_id, a.username, ar.target_boards, ar.created_at
FROM account_roles ar JOIN accounts a ON a.id = ar.accounts_id
WHERE ar.roles_id = ?1 ORDER BY ar.created_at;
```

```text
SCAN ar
SEARCH a USING INDEX sqlite_autoindex_accounts_1 (id=?)
USE TEMP B-TREE FOR ORDER BY
```

##### P-35 Role剥奪

```sql
DELETE FROM account_roles WHERE accounts_id = ?1 AND roles_id = ?2 AND coalesce(target_boards, '') = coalesce(?3, '');
```

```text
SEARCH account_roles USING INDEX uq_account_roles_scope (accounts_id=? AND roles_id=? AND <expr>=?)
```

##### P-36 アイコンの登録・変更

```sql
INSERT INTO account_icons(accounts_id, name, updated_at) VALUES (?1, ?2, ?3)
ON CONFLICT(accounts_id) DO UPDATE SET name = excluded.name, updated_at = excluded.updated_at;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### P-37 アイコンの取得

```sql
SELECT name FROM account_icons WHERE accounts_id = ?1;
```

```text
SEARCH account_icons USING INDEX sqlite_autoindex_account_icons_1 (accounts_id=?)
```

##### P-38 アイコンの削除

```sql
DELETE FROM account_icons WHERE accounts_id = ?1;
```

```text
SEARCH account_icons USING INDEX sqlite_autoindex_account_icons_1 (accounts_id=?)
```

#### ACTIVITYPUB D1

| ID | 用途 | 結果 | 実行計画の要約 |
| --- | --- | --- | --- |
| AP-01 | ローカルActor作成（正式登録時の公開Actor・板登録時の板Actor） | OK | — |
| AP-02 | 外部Actorの取得結果をupsert | OK | — |
| AP-03 | WebFinger: ローカルActorをusernameで解決（大文字小文字無視） | OK | INDEX/PK |
| AP-04 | ActorをURIで取得（署名検証・配送時） | OK | INDEX/PK |
| AP-05 | 板のGroup Actor・匿名Actor取得 | OK | INDEX/PK |
| AP-06 | Accountの公開Actor取得 | OK | INDEX/PK |
| AP-07 | Actor鍵の登録 | OK | — |
| AP-08 | Actorの有効な署名鍵取得（送信署名用） | OK | INDEX/PK |
| AP-09 | keyIdから公開鍵取得（受信署名検証） | OK | INDEX/PK |
| AP-10 | Actor鍵の失効 | OK | INDEX/PK |
| AP-11 | Follow受信（再送は無視） | OK | — |
| AP-12 | Follow承認・拒否（Activity IDと、フォローされる側で特定） | OK | INDEX/PK |
| AP-13 | 配送先inbox一覧（承認済みフォロワー、sharedInbox優先で重複排除） | OK | INDEX/PK / TEMP B-TREE |
| AP-14 | フォロー中一覧 | OK | INDEX/PK / TEMP B-TREE |
| AP-15 | Undo Follow | OK | INDEX/PK |
| AP-16 | Block登録 | OK | — |
| AP-17 | 受信Activityのブロック判定 | OK | INDEX/PK |
| AP-18 | Actorをブロックしているローカル Actor一覧 | OK | SCAN actor_blocks USING COVERING INDEX sqlite_autoindex_actor_blocks_1 |
| AP-19 | 外部Actorの★表示を登録 | OK | INDEX/PK |
| AP-20 | 受信時の★表示判定 | OK | INDEX/PK |
| AP-21 | ★表示対象の外部Actor一覧（管理画面） | OK | INDEX/PK |
| AP-22 | 外部Actorの★表示を解除 | OK | INDEX/PK |
| AP-23 | 外部投稿の書き込み権の確保（重複取り込みの防止） | OK | — |
| AP-35 | 書き込めたか分からない投稿を、書き込み先を残してすぐに確保し直せるようにする | OK | INDEX/PK |
| AP-24 | 書き込んだレス番号の記録 | OK | INDEX/PK |
| AP-25 | Object URIから対応するレスを取得 | OK | INDEX/PK |
| AP-26 | レスから対応する投稿を取得 | OK | INDEX/PK |
| AP-27 | 外部Actorの直近の投稿数（受信の流量制限） | OK | INDEX/PK |
| AP-28 | 板のoutboxに出すスレッド一覧 | OK | INDEX/PK |
| AP-29 | 投稿の削除を記録 | OK | INDEX/PK |
| AP-30 | 配送するActivityを保存 | OK | — |
| AP-31 | 配送するActivityを取得 | OK | INDEX/PK |
| AP-32 | 保存期間を過ぎたActivityの削除 | OK | INDEX/PK |
| AP-33 | 外部Actorをフォローした板のGroup Actor | OK | INDEX/PK / TEMP B-TREE |
| AP-34 | フォロワーがいるサーバごとの、フォロワー1人のinbox（返信・編集・削除の直接配送） | OK | INDEX/PK / TEMP B-TREE |

##### AP-01 ローカルActor作成（正式登録時の公開Actor・板登録時の板Actor）

```sql
INSERT INTO actors(id, type, accounts_id, board_id, preferred_username, name, inbox, outbox, followers, following, created_at, updated_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?11);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### AP-02 外部Actorの取得結果をupsert

```sql
INSERT INTO actors(id, type, preferred_username, name, inbox, shared_inbox, document_json, fetched_at, created_at, updated_at)
VALUES (?1, 'external', ?2, ?3, ?4, ?5, ?6, ?7, ?7, ?7)
ON CONFLICT(id) DO UPDATE SET
  preferred_username = excluded.preferred_username, name = excluded.name, inbox = excluded.inbox,
  shared_inbox = excluded.shared_inbox, document_json = excluded.document_json,
  fetched_at = excluded.fetched_at, updated_at = excluded.updated_at;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### AP-03 WebFinger: ローカルActorをusernameで解決（大文字小文字無視）

```sql
SELECT id, type, inbox FROM actors
WHERE preferred_username = ?1 COLLATE NOCASE AND type <> 'external';
```

```text
SEARCH actors USING INDEX uq_actors_local_username (preferred_username=?)
```

##### AP-04 ActorをURIで取得（署名検証・配送時）

```sql
SELECT id, type, accounts_id, board_id, preferred_username, name, inbox, shared_inbox, outbox, followers, following, fetched_at
FROM actors WHERE id = ?1;
```

```text
SEARCH actors USING INDEX sqlite_autoindex_actors_1 (id=?)
```

##### AP-05 板のGroup Actor・匿名Actor取得

```sql
SELECT id, preferred_username, inbox FROM actors WHERE board_id = ?1 AND type = ?2;
```

```text
SEARCH actors USING INDEX uq_actors_board_type (board_id=? AND type=?)
```

##### AP-06 Accountの公開Actor取得

```sql
SELECT id, preferred_username FROM actors WHERE accounts_id = ?1;
```

```text
SEARCH actors USING INDEX sqlite_autoindex_actors_2 (accounts_id=?)
```

##### AP-07 Actor鍵の登録

```sql
INSERT INTO actor_keys(id, actors_id, public_key, private_key_encrypted, created_at) VALUES (?1, ?2, ?3, ?4, ?5);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### AP-08 Actorの有効な署名鍵取得（送信署名用）

```sql
SELECT id, public_key, private_key_encrypted FROM actor_keys
WHERE actors_id = ?1 AND revoked_at IS NULL ORDER BY created_at DESC LIMIT 1;
```

```text
SEARCH actor_keys USING INDEX idx_actor_keys_active (actors_id=?)
```

##### AP-09 keyIdから公開鍵取得（受信署名検証）

```sql
SELECT actors_id, public_key, revoked_at FROM actor_keys WHERE id = ?1;
```

```text
SEARCH actor_keys USING INDEX sqlite_autoindex_actor_keys_1 (id=?)
```

##### AP-10 Actor鍵の失効

```sql
UPDATE actor_keys SET revoked_at = ?2 WHERE id = ?1 AND revoked_at IS NULL;
```

```text
SEARCH actor_keys USING INDEX sqlite_autoindex_actor_keys_1 (id=?)
```

##### AP-11 Follow受信（再送は無視）

```sql
INSERT INTO actor_follows(follower_id, following_id, activity_id, status, created_at, updated_at)
VALUES (?1, ?2, ?3, 'pending', ?4, ?4)
ON CONFLICT(follower_id, following_id) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### AP-12 Follow承認・拒否（Activity IDと、フォローされる側で特定）

```sql
UPDATE actor_follows SET status = ?3, updated_at = ?4 WHERE activity_id = ?1 AND following_id = ?2 AND status = 'pending';
```

```text
SEARCH actor_follows USING INDEX sqlite_autoindex_actor_follows_1 (activity_id=?)
```

##### AP-13 配送先inbox一覧（承認済みフォロワー、sharedInbox優先で重複排除）

```sql
SELECT DISTINCT coalesce(a.shared_inbox, a.inbox) AS inbox
FROM actor_follows f JOIN actors a ON a.id = f.follower_id
WHERE f.following_id = ?1 AND f.status = 'accepted';
```

```text
SEARCH f USING INDEX idx_actor_follows_following (following_id=? AND status=?)
SEARCH a USING INDEX sqlite_autoindex_actors_1 (id=?)
USE TEMP B-TREE FOR DISTINCT
```

##### AP-14 フォロー中一覧

```sql
SELECT following_id, status FROM actor_follows WHERE follower_id = ?1 ORDER BY created_at;
```

```text
SEARCH actor_follows USING INDEX sqlite_autoindex_actor_follows_2 (follower_id=?)
USE TEMP B-TREE FOR ORDER BY
```

##### AP-15 Undo Follow

```sql
DELETE FROM actor_follows WHERE follower_id = ?1 AND following_id = ?2;
```

```text
SEARCH actor_follows USING INDEX sqlite_autoindex_actor_follows_2 (follower_id=? AND following_id=?)
```

##### AP-16 Block登録

```sql
INSERT INTO actor_blocks(blocker_id, blocked_id, created_at) VALUES (?1, ?2, ?3)
ON CONFLICT(blocker_id, blocked_id) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### AP-17 受信Activityのブロック判定

```sql
SELECT EXISTS (SELECT 1 FROM actor_blocks WHERE blocker_id = ?1 AND blocked_id = ?2) AS blocked;
```

```text
SCAN CONSTANT ROW
SCALAR SUBQUERY 1
  `-- SEARCH actor_blocks USING COVERING INDEX sqlite_autoindex_actor_blocks_1 (blocker_id=? AND blocked_id=?)
```

##### AP-18 Actorをブロックしているローカル Actor一覧

```sql
SELECT blocker_id FROM actor_blocks WHERE blocked_id = ?1;
```

```text
SCAN actor_blocks USING COVERING INDEX sqlite_autoindex_actor_blocks_1
```

##### AP-19 外部Actorの★表示を登録

```sql
INSERT INTO external_actor_caps(actors_id, created_at)
SELECT id, ?2 FROM actors WHERE id = ?1 AND type = 'external'
ON CONFLICT(actors_id) DO NOTHING;
```

```text
SEARCH actors USING INDEX sqlite_autoindex_actors_1 (id=?)
```

##### AP-20 受信時の★表示判定

```sql
SELECT EXISTS (
  SELECT 1 FROM external_actor_caps c JOIN actors a ON a.id = c.actors_id
  WHERE c.actors_id = ?1 AND a.type = 'external'
) AS starred;
```

```text
SCAN CONSTANT ROW
SCALAR SUBQUERY 1
  `-- SEARCH c USING COVERING INDEX sqlite_autoindex_external_actor_caps_1 (actors_id=?)
  `-- SEARCH a USING INDEX sqlite_autoindex_actors_1 (id=?)
```

##### AP-21 ★表示対象の外部Actor一覧（管理画面）

```sql
SELECT c.actors_id, a.name, c.created_at FROM external_actor_caps c CROSS JOIN actors a ON a.id = c.actors_id
WHERE c.actors_id > ?1 AND a.type = 'external' ORDER BY c.actors_id LIMIT ?2;
```

```text
SEARCH c USING INDEX sqlite_autoindex_external_actor_caps_1 (actors_id>?)
SEARCH a USING INDEX sqlite_autoindex_actors_1 (id=?)
```

##### AP-22 外部Actorの★表示を解除

```sql
DELETE FROM external_actor_caps WHERE actors_id = ?1;
```

```text
SEARCH external_actor_caps USING INDEX sqlite_autoindex_external_actor_caps_1 (actors_id=?)
```

##### AP-23 外部投稿の書き込み権の確保（重複取り込みの防止）

```sql
INSERT INTO objects(id, actors_id, board_id, thread_key, res_no, community, created_at, deleted_at)
VALUES (?1, ?2, ?3, ?4, NULL, NULL, ?5, NULL)
ON CONFLICT(id) DO UPDATE SET created_at = excluded.created_at
WHERE objects.res_no IS NULL AND objects.created_at < ?6
RETURNING id, actors_id, board_id, thread_key, res_no, community, created_at, deleted_at;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### AP-35 書き込めたか分からない投稿を、書き込み先を残してすぐに確保し直せるようにする

```sql
UPDATE objects SET created_at = 0 WHERE id = ?1 AND res_no IS NULL;
```

```text
SEARCH objects USING INDEX sqlite_autoindex_objects_1 (id=?)
```

##### AP-24 書き込んだレス番号の記録

```sql
UPDATE objects SET thread_key = ?2, res_no = ?3 WHERE id = ?1 AND res_no IS NULL;
```

```text
SEARCH objects USING INDEX sqlite_autoindex_objects_1 (id=?)
```

##### AP-25 Object URIから対応するレスを取得

```sql
SELECT board_id, thread_key, res_no FROM objects WHERE id = ?1;
```

```text
SEARCH objects USING INDEX sqlite_autoindex_objects_1 (id=?)
```

##### AP-26 レスから対応する投稿を取得

```sql
SELECT id FROM objects WHERE board_id = ?1 AND thread_key = ?2 AND res_no = ?3;
```

```text
SEARCH objects USING INDEX uq_objects_post (board_id=? AND thread_key=? AND res_no=?)
```

##### AP-27 外部Actorの直近の投稿数（受信の流量制限）

```sql
SELECT count(*) AS n FROM objects WHERE actors_id = ?1 AND created_at >= ?2;
```

```text
SEARCH objects USING COVERING INDEX idx_objects_actor (actors_id=? AND created_at>?)
```

##### AP-28 板のoutboxに出すスレッド一覧

```sql
SELECT o.id FROM objects o JOIN actors a ON a.id = o.actors_id
WHERE o.board_id = ?1 AND o.res_no = 1 AND o.deleted_at IS NULL AND a.type <> 'external' ORDER BY o.created_at DESC LIMIT ?2;
```

```text
SEARCH o USING INDEX idx_objects_threads (board_id=?)
SEARCH a USING INDEX sqlite_autoindex_actors_1 (id=?)
```

##### AP-29 投稿の削除を記録

```sql
UPDATE objects SET deleted_at = ?2 WHERE id = ?1 AND deleted_at IS NULL;
```

```text
SEARCH objects USING INDEX sqlite_autoindex_objects_1 (id=?)
```

##### AP-30 配送するActivityを保存

```sql
INSERT INTO outbound_activities(id, actors_id, activity_json, created_at) VALUES (?1, ?2, ?3, ?4)
ON CONFLICT(id) DO UPDATE SET activity_json = excluded.activity_json, created_at = excluded.created_at;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### AP-31 配送するActivityを取得

```sql
SELECT actors_id, activity_json FROM outbound_activities WHERE id = ?1;
```

```text
SEARCH outbound_activities USING INDEX sqlite_autoindex_outbound_activities_1 (id=?)
```

##### AP-32 保存期間を過ぎたActivityの削除

```sql
DELETE FROM outbound_activities WHERE created_at < ?1;
```

```text
SEARCH outbound_activities USING COVERING INDEX idx_outbound_activities_created (created_at<?)
```

##### AP-33 外部Actorをフォローした板のGroup Actor

```sql
SELECT a.id FROM actor_follows f
JOIN actors m ON m.id = f.follower_id JOIN actors a ON a.board_id = m.board_id AND a.type = 'board_group'
WHERE f.following_id = ?1 AND f.status = 'accepted' AND m.type = 'board_anonymous' ORDER BY f.created_at, a.id;
```

```text
SEARCH f USING INDEX idx_actor_follows_following (following_id=? AND status=?)
SEARCH m USING INDEX sqlite_autoindex_actors_1 (id=?)
SEARCH a USING INDEX uq_actors_board_type (board_id=? AND type=?)
USE TEMP B-TREE FOR ORDER BY
```

##### AP-34 フォロワーがいるサーバごとの、フォロワー1人のinbox（返信・編集・削除の直接配送）

```sql
SELECT min(a.inbox) AS inbox
FROM actor_follows f JOIN actors a ON a.id = f.follower_id
WHERE f.following_id = ?1 AND f.status = 'accepted' GROUP BY coalesce(a.shared_inbox, a.inbox);
```

```text
SEARCH f USING INDEX idx_actor_follows_following (following_id=? AND status=?)
SEARCH a USING INDEX sqlite_autoindex_actors_1 (id=?)
USE TEMP B-TREE FOR GROUP BY
```

#### LOGGING D1

| ID | 用途 | 結果 | 実行計画の要約 |
| --- | --- | --- | --- |
| L-01 | セッションログ記録（id重複は再送とみなし無視） | OK | — |
| L-02 | 専ブラトークン利用ログ記録 | OK | — |
| L-03 | アカウント操作・Lv変動ログ記録 | OK | — |
| L-04 | メール送信ログ記録 | OK | — |
| L-05 | 認証失敗ログ記録（Account・Device不明でも記録） | OK | — |
| L-06 | 管理者操作ログ記録 | OK | — |
| L-07 | Accountのセッションログ（新しい順） | OK | SCAN session_logs / TEMP B-TREE |
| L-08 | Sessionのログ | OK | SCAN session_logs / TEMP B-TREE |
| L-09 | 専ブラトークンの利用履歴 | OK | SCAN client_token_logs / TEMP B-TREE |
| L-10 | Account操作・Lv変動履歴 | OK | SCAN account_logs / TEMP B-TREE |
| L-11 | メール認証ごとの送信結果 | OK | SCAN mail_send_logs / TEMP B-TREE |
| L-12 | IP単位の直近認証失敗数（試行制限・不正検知） | OK | INDEX/PK |
| L-13 | Account単位の直近認証失敗数 | OK | SCAN auth_failed_logs |
| L-14 | Device単位の認証失敗履歴 | OK | SCAN auth_failed_logs / TEMP B-TREE |
| L-15 | 管理者操作ログ一覧（新しい順） | OK | SCAN admin_audits / TEMP B-TREE |
| L-16 | 操作主体別の管理者操作ログ | OK | SCAN admin_audits / TEMP B-TREE |
| L-17 | 対象別の管理者操作ログ | OK | SCAN admin_audits / TEMP B-TREE |
| L-18 | 保存期限切れログの削除（バッチ、各ログテーブル同形） | OK | SCAN session_logs |
| L-19 | IP単位の直近のセッション発行数（認証手段別の試行制限） | OK | INDEX/PK |
| L-20 | IP単位の直近の専ブラトークン利用失敗数 | OK | INDEX/PK |

##### L-01 セッションログ記録（id重複は再送とみなし無視）

```sql
INSERT INTO session_logs(id, accounts_id, sessions_id, event, auth_method, ip, user_agent, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8) ON CONFLICT(id) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### L-02 専ブラトークン利用ログ記録

```sql
INSERT INTO client_token_logs(id, accounts_id, client_tokens_id, sessions_id, result, reason, ip, user_agent, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9) ON CONFLICT(id) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### L-03 アカウント操作・Lv変動ログ記録

```sql
INSERT INTO account_logs(id, accounts_id, event, old_lv, new_lv, details_json, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7) ON CONFLICT(id) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### L-04 メール送信ログ記録

```sql
INSERT INTO mail_send_logs(id, email_verifications_id, accounts_id, recipient_hash, result, reason, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7) ON CONFLICT(id) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### L-05 認証失敗ログ記録（Account・Device不明でも記録）

```sql
INSERT INTO auth_failed_logs(id, accounts_id, devices_id, ip, user_agent, auth_method, reason, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8) ON CONFLICT(id) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### L-06 管理者操作ログ記録

```sql
INSERT INTO admin_audits(id, accounts_id, roles, operation, target_type, target_id, details_json, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8) ON CONFLICT(id) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### L-07 Accountのセッションログ（新しい順）

```sql
SELECT id, sessions_id, event, auth_method, ip, user_agent, created_at
FROM session_logs WHERE accounts_id = ?1 ORDER BY created_at DESC LIMIT ?2;
```

```text
SCAN session_logs
USE TEMP B-TREE FOR ORDER BY
```

##### L-08 Sessionのログ

```sql
SELECT event, ip, user_agent, created_at FROM session_logs WHERE sessions_id = ?1 ORDER BY created_at;
```

```text
SCAN session_logs
USE TEMP B-TREE FOR ORDER BY
```

##### L-09 専ブラトークンの利用履歴

```sql
SELECT result, reason, sessions_id, ip, user_agent, created_at
FROM client_token_logs WHERE client_tokens_id = ?1 ORDER BY created_at DESC LIMIT ?2;
```

```text
SCAN client_token_logs
USE TEMP B-TREE FOR ORDER BY
```

##### L-10 Account操作・Lv変動履歴

```sql
SELECT event, old_lv, new_lv, details_json, created_at
FROM account_logs WHERE accounts_id = ?1 ORDER BY created_at DESC LIMIT ?2;
```

```text
SCAN account_logs
USE TEMP B-TREE FOR ORDER BY
```

##### L-11 メール認証ごとの送信結果

```sql
SELECT result, reason, created_at FROM mail_send_logs WHERE email_verifications_id = ?1 ORDER BY created_at;
```

```text
SCAN mail_send_logs
USE TEMP B-TREE FOR ORDER BY
```

##### L-12 IP単位の直近認証失敗数（試行制限・不正検知）

```sql
SELECT count(*) AS n FROM auth_failed_logs WHERE (ip = ?1 OR (ip > ?1 || ':' AND ip < ?1 || ';')) AND created_at > ?2;
```

```text
MULTI-INDEX OR
  `-- INDEX 1
    `-- SEARCH auth_failed_logs USING COVERING INDEX idx_auth_failed_logs_ip (ip=? AND created_at>?)
  `-- INDEX 2
    `-- SEARCH auth_failed_logs USING COVERING INDEX idx_auth_failed_logs_ip (ip>? AND ip<?)
```

##### L-13 Account単位の直近認証失敗数

```sql
SELECT count(*) AS n FROM auth_failed_logs WHERE accounts_id = ?1 AND created_at > ?2;
```

```text
SCAN auth_failed_logs
```

##### L-14 Device単位の認証失敗履歴

```sql
SELECT ip, auth_method, reason, created_at FROM auth_failed_logs WHERE devices_id = ?1 ORDER BY created_at DESC LIMIT ?2;
```

```text
SCAN auth_failed_logs
USE TEMP B-TREE FOR ORDER BY
```

##### L-15 管理者操作ログ一覧（新しい順）

```sql
SELECT id, accounts_id, roles, operation, target_type, target_id, created_at
FROM admin_audits WHERE created_at < ?1 ORDER BY created_at DESC LIMIT ?2;
```

```text
SCAN admin_audits
USE TEMP B-TREE FOR ORDER BY
```

##### L-16 操作主体別の管理者操作ログ

```sql
SELECT operation, target_type, target_id, roles, created_at
FROM admin_audits WHERE accounts_id = ?1 ORDER BY created_at DESC LIMIT ?2;
```

```text
SCAN admin_audits
USE TEMP B-TREE FOR ORDER BY
```

##### L-17 対象別の管理者操作ログ

```sql
SELECT accounts_id, operation, roles, created_at
FROM admin_audits WHERE target_type = ?1 AND target_id = ?2 ORDER BY created_at DESC;
```

```text
SCAN admin_audits
USE TEMP B-TREE FOR ORDER BY
```

##### L-18 保存期限切れログの削除（バッチ、各ログテーブル同形）

```sql
DELETE FROM session_logs WHERE id IN (SELECT id FROM session_logs WHERE created_at < ?1 LIMIT ?2);
```

```text
SEARCH session_logs USING COVERING INDEX sqlite_autoindex_session_logs_1 (id=?)
LIST SUBQUERY 1
  `-- SCAN session_logs
```

##### L-19 IP単位の直近のセッション発行数（認証手段別の試行制限）

```sql
SELECT count(*) AS n FROM session_logs WHERE (ip = ?1 OR (ip > ?1 || ':' AND ip < ?1 || ';'))
AND created_at > ?2 AND event = ?3 AND auth_method = ?4;
```

```text
MULTI-INDEX OR
  `-- INDEX 1
    `-- SEARCH session_logs USING INDEX idx_session_logs_ip (ip=? AND created_at>?)
  `-- INDEX 2
    `-- SEARCH session_logs USING INDEX idx_session_logs_ip (ip>? AND ip<?)
```

##### L-20 IP単位の直近の専ブラトークン利用失敗数

```sql
SELECT count(*) AS n FROM client_token_logs WHERE (ip = ?1 OR (ip > ?1 || ':' AND ip < ?1 || ';'))
AND created_at > ?2 AND result = 'failure';
```

```text
MULTI-INDEX OR
  `-- INDEX 1
    `-- SEARCH client_token_logs USING INDEX idx_client_token_logs_ip (ip=? AND created_at>?)
  `-- INDEX 2
    `-- SEARCH client_token_logs USING INDEX idx_client_token_logs_ip (ip>? AND ip<?)
```

#### Account DO（SQLite）

| ID | 用途 | 結果 | 実行計画の要約 |
| --- | --- | --- | --- |
| A-01 | 初期化：経験値の単一行 | OK | — |
| A-02 | 初期化：投稿規制状態の単一行 | OK | — |
| A-03 | 専ブラトークン発行 | OK | — |
| A-04 | 有効な専ブラトークン数 | OK | SCAN client_tokens |
| A-05 | トークンハッシュからトークン取得（初回利用・投稿時） | OK | INDEX/PK |
| A-06 | 同一UAの有効な紐づけ済みトークン数 | OK | SCAN client_tokens |
| A-07 | トークンの紐づけ（未紐づけ・未失効・期限内のみ） | OK | INDEX/PK |
| A-08 | 専ブラSession発行（トークンと1対1） | OK | — |
| A-09 | Web Session発行 | OK | — |
| A-10 | Sessionハッシュから認証状態を解決（紐づくトークンの状態を含む） | OK | INDEX/PK |
| A-11 | 有効なSession数 | OK | SCAN sessions |
| A-12 | 同時セッション数上限超過分を古い順に失効 | OK | SCAN sessions / TEMP B-TREE |
| A-13 | 失効したSessionに紐づくトークンを連動失効 | OK | SCAN sessions |
| A-14 | トークン上限超過分を発行の古い順に失効 | OK | SCAN client_tokens / TEMP B-TREE |
| A-15 | 失効・期限切れトークンに紐づくSessionを連動失効 | OK | SCAN client_tokens |
| A-16 | Session一覧（ユーザー設定画面） | OK | SCAN sessions / TEMP B-TREE |
| A-17 | Session最終投稿時刻の更新 | OK | INDEX/PK |
| A-18 | 個別ログアウト | OK | INDEX/PK |
| A-19 | 未連携トークンの個別失効 | OK | INDEX/PK |
| A-20 | トークン一覧（ユーザー設定画面） | OK | SCAN client_tokens / TEMP B-TREE |
| A-21 | 投稿規制状態の取得（bbs.cgi） | OK | INDEX/PK |
| A-22 | 書き込み後の投稿規制状態の保存（ドメインで計算した値） | OK | INDEX/PK |
| A-23 | スレ立て後の投稿規制状態の保存 | OK | INDEX/PK |
| A-24 | 経験値の取得 | OK | INDEX/PK |
| A-25 | 書き込みによる経験値加算 | OK | INDEX/PK |
| A-26 | Lv変動時の経験値リセット | OK | INDEX/PK |
| A-27 | 最新投稿の記録 | OK | — |
| A-28 | Accountの最新N件 | OK | SCAN latest_posts |
| A-29 | Sessionの最新N件 | OK | SCAN latest_posts |
| A-30 | 最新N件を超えた古い履歴の削除 | OK | SCAN latest_posts |
| A-31 | 期限切れSessionの削除（バッチ、latest_posts.sessions_idはNULL化） | OK | SCAN sessions, latest_posts |
| A-32 | Sessionの紐づかない期限切れトークンの削除（バッチ） | OK | SCAN t |
| A-33 | Outboxイベント登録（D1反映・監査ログ） | OK | — |
| A-34 | 送信期限に達したOutboxイベント取得 | OK | SCAN outbox_events / TEMP B-TREE |
| A-35 | Outbox再試行のスケジュール | OK | INDEX/PK |
| A-36 | 次回アラーム時刻 | OK | SCAN outbox_events |
| A-37 | Outbox送信完了 | OK | INDEX/PK |

##### A-01 初期化：経験値の単一行

```sql
INSERT INTO account_exps(id, post_count, lv_started_at, updated_at) VALUES (1, 0, ?1, ?1)
ON CONFLICT(id) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### A-02 初期化：投稿規制状態の単一行

```sql
INSERT INTO account_post_audits(id) VALUES (1) ON CONFLICT(id) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### A-03 専ブラトークン発行

```sql
INSERT INTO client_tokens(id, accounts_id, token_hash, scope, created_at, expires_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### A-04 有効な専ブラトークン数

```sql
SELECT count(*) AS n FROM client_tokens WHERE revoked_at IS NULL AND expires_at > ?1;
```

```text
SCAN client_tokens
```

##### A-05 トークンハッシュからトークン取得（初回利用・投稿時）

```sql
SELECT id, accounts_id, user_agent, scope, expires_at, bound_at, revoked_at
FROM client_tokens WHERE token_hash = ?1;
```

```text
SEARCH client_tokens USING INDEX sqlite_autoindex_client_tokens_2 (token_hash=?)
```

##### A-06 同一UAの有効な紐づけ済みトークン数

```sql
SELECT count(*) AS n FROM client_tokens
WHERE user_agent = ?1 AND revoked_at IS NULL AND expires_at > ?2;
```

```text
SCAN client_tokens
```

##### A-07 トークンの紐づけ（未紐づけ・未失効・期限内のみ）

```sql
UPDATE client_tokens SET bound_at = ?2, user_agent = ?3
WHERE id = ?1 AND bound_at IS NULL AND revoked_at IS NULL AND expires_at > ?2
RETURNING id;
```

```text
SEARCH client_tokens USING INDEX sqlite_autoindex_client_tokens_1 (id=?)
```

##### A-08 専ブラSession発行（トークンと1対1）

```sql
INSERT INTO sessions(id, accounts_id, client_tokens_id, session_hash, type, user_agent, created_at, expires_at)
VALUES (?1, ?2, ?3, ?4, 'client', ?5, ?6, ?7);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### A-09 Web Session発行

```sql
INSERT INTO sessions(id, accounts_id, session_hash, type, user_agent, created_at, expires_at)
VALUES (?1, ?2, ?3, 'web', ?4, ?5, ?6);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### A-10 Sessionハッシュから認証状態を解決（紐づくトークンの状態を含む）

```sql
SELECT s.id, s.type, s.user_agent, s.is_disabled, s.expires_at, s.revoked_at, s.client_tokens_id,
       t.revoked_at AS token_revoked_at, t.expires_at AS token_expires_at
FROM sessions s LEFT JOIN client_tokens t ON t.id = s.client_tokens_id
WHERE s.session_hash = ?1;
```

```text
SEARCH s USING INDEX sqlite_autoindex_sessions_3 (session_hash=?)
SEARCH t USING INDEX sqlite_autoindex_client_tokens_1 (id=?) LEFT-JOIN
```

##### A-11 有効なSession数

```sql
SELECT count(*) AS n FROM sessions WHERE is_disabled = 0 AND expires_at > ?1;
```

```text
SCAN sessions
```

##### A-12 同時セッション数上限超過分を古い順に失効

```sql
UPDATE sessions SET is_disabled = 1, revoked_at = ?1
WHERE id IN (
  SELECT id FROM sessions WHERE is_disabled = 0 AND expires_at > ?1
  ORDER BY created_at DESC, id DESC LIMIT -1 OFFSET ?2
)
RETURNING id, client_tokens_id;
```

```text
SEARCH sessions USING COVERING INDEX sqlite_autoindex_sessions_1 (id=?)
LIST SUBQUERY 1
  `-- SCAN sessions
  `-- USE TEMP B-TREE FOR ORDER BY
```

##### A-13 失効したSessionに紐づくトークンを連動失効

```sql
UPDATE client_tokens SET revoked_at = ?1
WHERE revoked_at IS NULL
  AND id IN (SELECT client_tokens_id FROM sessions WHERE revoked_at IS NOT NULL AND client_tokens_id IS NOT NULL)
RETURNING id;
```

```text
SEARCH client_tokens USING INDEX sqlite_autoindex_client_tokens_1 (id=?)
LIST SUBQUERY 1
  `-- SCAN sessions
```

##### A-14 トークン上限超過分を発行の古い順に失効

```sql
UPDATE client_tokens SET revoked_at = ?1
WHERE id IN (
  SELECT id FROM client_tokens WHERE revoked_at IS NULL AND expires_at > ?1
  ORDER BY created_at DESC, id DESC LIMIT -1 OFFSET ?2
)
RETURNING id;
```

```text
SEARCH client_tokens USING COVERING INDEX sqlite_autoindex_client_tokens_1 (id=?)
LIST SUBQUERY 1
  `-- SCAN client_tokens
  `-- USE TEMP B-TREE FOR ORDER BY
```

##### A-15 失効・期限切れトークンに紐づくSessionを連動失効

```sql
UPDATE sessions SET is_disabled = 1, revoked_at = ?1
WHERE revoked_at IS NULL
  AND client_tokens_id IN (SELECT id FROM client_tokens WHERE revoked_at IS NOT NULL OR expires_at <= ?1)
RETURNING id;
```

```text
SEARCH sessions USING INDEX sqlite_autoindex_sessions_2 (client_tokens_id=?)
LIST SUBQUERY 1
  `-- SCAN client_tokens
```

##### A-16 Session一覧（ユーザー設定画面）

```sql
SELECT id, type, user_agent, is_disabled, last_posted, created_at, expires_at, revoked_at
FROM sessions ORDER BY created_at DESC;
```

```text
SCAN sessions
USE TEMP B-TREE FOR ORDER BY
```

##### A-17 Session最終投稿時刻の更新

```sql
UPDATE sessions SET last_posted = ?2 WHERE id = ?1 AND is_disabled = 0;
```

```text
SEARCH sessions USING INDEX sqlite_autoindex_sessions_1 (id=?)
```

##### A-18 個別ログアウト

```sql
UPDATE sessions SET is_disabled = 1, revoked_at = ?2 WHERE id = ?1 AND revoked_at IS NULL RETURNING client_tokens_id;
```

```text
SEARCH sessions USING INDEX sqlite_autoindex_sessions_1 (id=?)
```

##### A-19 未連携トークンの個別失効

```sql
UPDATE client_tokens SET revoked_at = ?2 WHERE id = ?1 AND revoked_at IS NULL AND bound_at IS NULL;
```

```text
SEARCH client_tokens USING INDEX sqlite_autoindex_client_tokens_1 (id=?)
```

##### A-20 トークン一覧（ユーザー設定画面）

```sql
SELECT id, user_agent, scope, created_at, expires_at, bound_at, revoked_at FROM client_tokens ORDER BY created_at DESC;
```

```text
SCAN client_tokens
USE TEMP B-TREE FOR ORDER BY
```

##### A-21 投稿規制状態の取得（bbs.cgi）

```sql
SELECT last_posted_message, last_posted_message2, last_created_subject, last_created_message,
       last_posted, last_created, recently_posts_lengths, recently_posts_counts,
       recently_thread_creations_counts, recently_posts_count_started, recently_thread_creations_count_started
FROM account_post_audits WHERE id = 1;
```

```text
SEARCH account_post_audits USING INTEGER PRIMARY KEY (rowid=?)
```

##### A-22 書き込み後の投稿規制状態の保存（ドメインで計算した値）

```sql
UPDATE account_post_audits SET
  last_posted_message2 = last_posted_message, last_posted_message = ?1, last_posted = ?2,
  recently_posts_lengths = ?3, recently_posts_counts = ?4, recently_posts_count_started = ?5
WHERE id = 1;
```

```text
SEARCH account_post_audits USING INTEGER PRIMARY KEY (rowid=?)
```

##### A-23 スレ立て後の投稿規制状態の保存

```sql
UPDATE account_post_audits SET
  last_created_subject = ?1, last_created_message = ?2, last_created = ?3,
  recently_thread_creations_counts = ?4, recently_thread_creations_count_started = ?5
WHERE id = 1;
```

```text
SEARCH account_post_audits USING INTEGER PRIMARY KEY (rowid=?)
```

##### A-24 経験値の取得

```sql
SELECT post_count, lv_started_at, updated_at FROM account_exps WHERE id = 1;
```

```text
SEARCH account_exps USING INTEGER PRIMARY KEY (rowid=?)
```

##### A-25 書き込みによる経験値加算

```sql
UPDATE account_exps SET post_count = post_count + 1, updated_at = ?1 WHERE id = 1 RETURNING post_count, lv_started_at;
```

```text
SEARCH account_exps USING INTEGER PRIMARY KEY (rowid=?)
```

##### A-26 Lv変動時の経験値リセット

```sql
UPDATE account_exps SET post_count = 0, lv_started_at = ?1, updated_at = ?1 WHERE id = 1;
```

```text
SEARCH account_exps USING INTEGER PRIMARY KEY (rowid=?)
```

##### A-27 最新投稿の記録

```sql
INSERT INTO latest_posts(sessions_id, board_id, thread_key, res_no, created_at)
VALUES (?1, ?2, ?3, ?4, ?5);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### A-28 Accountの最新N件

```sql
SELECT sessions_id, board_id, thread_key, res_no, created_at FROM latest_posts ORDER BY id DESC LIMIT ?1;
```

```text
SCAN latest_posts
```

##### A-29 Sessionの最新N件

```sql
SELECT board_id, thread_key, res_no, created_at FROM latest_posts WHERE sessions_id = ?1 ORDER BY id DESC LIMIT ?2;
```

```text
SCAN latest_posts
```

##### A-30 最新N件を超えた古い履歴の削除

```sql
DELETE FROM latest_posts
WHERE id <= (SELECT id FROM latest_posts ORDER BY id DESC LIMIT 1 OFFSET ?1);
```

```text
SEARCH latest_posts USING INTEGER PRIMARY KEY (rowid<?)
SCALAR SUBQUERY 1
  `-- SCAN latest_posts
```

##### A-31 期限切れSessionの削除（バッチ、latest_posts.sessions_idはNULL化）

```sql
DELETE FROM sessions WHERE id IN (SELECT id FROM sessions WHERE expires_at <= ?1 LIMIT ?2);
```

```text
SEARCH sessions USING COVERING INDEX sqlite_autoindex_sessions_1 (id=?)
LIST SUBQUERY 1
  `-- SCAN sessions
SCAN latest_posts
```

##### A-32 Sessionの紐づかない期限切れトークンの削除（バッチ）

```sql
DELETE FROM client_tokens
WHERE id IN (
  SELECT t.id FROM client_tokens t
  WHERE t.expires_at <= ?1 AND NOT EXISTS (SELECT 1 FROM sessions s WHERE s.client_tokens_id = t.id)
  LIMIT ?2
);
```

```text
SEARCH client_tokens USING COVERING INDEX sqlite_autoindex_client_tokens_1 (id=?)
LIST SUBQUERY 2
  `-- SCAN t
  `-- CORRELATED SCALAR SUBQUERY 1
    `-- SEARCH s USING COVERING INDEX sqlite_autoindex_sessions_2 (client_tokens_id=?)
SEARCH sessions USING INDEX sqlite_autoindex_sessions_2 (client_tokens_id=?)
```

##### A-33 Outboxイベント登録（D1反映・監査ログ）

```sql
INSERT INTO outbox_events(id, type, payload_json, created_at, next_attempt_at) VALUES (?1, ?2, ?3, ?4, ?4);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### A-34 送信期限に達したOutboxイベント取得

```sql
SELECT id, type, payload_json, attempts FROM outbox_events
WHERE next_attempt_at <= ?1 ORDER BY next_attempt_at, id LIMIT ?2;
```

```text
SCAN outbox_events
USE TEMP B-TREE FOR ORDER BY
```

##### A-35 Outbox再試行のスケジュール

```sql
UPDATE outbox_events SET attempts = attempts + 1, next_attempt_at = ?2 WHERE id = ?1;
```

```text
SEARCH outbox_events USING INDEX sqlite_autoindex_outbox_events_1 (id=?)
```

##### A-36 次回アラーム時刻

```sql
SELECT min(next_attempt_at) AS next_at FROM outbox_events;
```

```text
SEARCH outbox_events
```

##### A-37 Outbox送信完了

```sql
DELETE FROM outbox_events WHERE id = ?1;
```

```text
SEARCH outbox_events USING INDEX sqlite_autoindex_outbox_events_1 (id=?)
```

<!-- END phoebe-sql-check -->
