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
      - rolesおよびcap_rolesを権限マスタとし、独立したPermissionマスタは設けない。
      - account_rolesごとにtarget_boardsを指定可能とする。指定された板内でのみ当該Roleの権限を行使でき、NULL（指定なし）の場合は全板を対象とする。Capの対象板指定と同じ方式とする。全板対象であること自体は、板に属さないシステム操作の権限を追加付与するものではない。
    - Admin Account
    - Deleter
    - 板単位・システム全体の権限
    - Cap発行、管理
      - 対象板指定できるようにする
      - 権限により規制回避指定も可
  - セッション
    - WrtAgreementKey Cookieによるセッション維持（Sessionの存在とAccountの認証済み状態は別概念）
    - Session発行タイミング
      - Web版: 投稿には常に認証を要求し、認証成功時にWeb Sessionを発行する。
      - 専ブラ（未認証）: 認証不要板への初回書き込み時に投稿確認画面を表示し、確認時に未認証AccountのSessionを発行する。
      - 専ブラ（認証済み）: 発行済みClientTokenを初めて利用して書き込む際に投稿確認画面を表示し、確認時にSessionを発行してTokenに紐づける。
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
- accounts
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
  - target_boards: カンマ区切りで板ID格納。NULLは全板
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
- poster_logs -> Thread DO
 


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
    Account }o..o{ Cap : holds
    CapRole ||..o{ Cap : defines
    Cap }o..o{ Board : targets

    Account o|..o| Actor : represents
    Board o|..o{ Actor : represents
    Actor ||..o{ ActorKey : has
    Actor }o..o{ Actor : follows
    Actor }o..o{ Actor : blocks

    Account ||..o{ LatestPost : tracks
    Session o|..o{ LatestPost : tracks
    Cap o|..o{ LatestPost : used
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

### Authorization・Cap

```mermaid
erDiagram
    Account ||..o{ AccountRole : assigned
    Role ||..o{ AccountRole : defines
    AccountRole }o..o{ Board : targets
    Account }o..o{ Cap : holds
    CapRole ||..o{ Cap : defines
    Cap }o..o{ Board : targets
```

- RoleとCapRoleは別の権限マスタとする。独立したPermissionエンティティは設けない。
- 管理者は専用のAccount種別ではなくRoleを付与されたAccountとして表現する。
- AccountRole・Capの対象板は概念上多対多。target_boardsがNULLの場合は全板に適用する。
- AccountとCapの多対多関連は論理設計ではaccount_capsに対応する。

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
    Actor "1" -- "0..*" ActorKey
```

- Actorの特殊化を示す概念図。物理的にサブタイプ別テーブルを設けることを意味しない。
- 正式登録済みAccountは公開Actorを1件持つ。未認証・Client-ID段階は公開Actorを持たない。
- BoardはGroup Actor・板匿名Actorを各1件持つ。
- ローカルActorは登録時に生成する。匿名投稿者ごとのActorや鍵ペアは生成しない。
- 外部ActorはローカルAccount・Boardを必須としない。
- 自演防止用公開識別子はActorではなく導出値として扱う。

### Audit・投稿履歴

```mermaid
erDiagram
    Account ||..o{ LatestPost : tracks
    Session o|..o{ LatestPost : tracks
    Cap o|..o{ LatestPost : used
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
- NOTE: SessionやTokenまわり、一時的な規制データ等はAccount DOに持たせる。Account情報やパスワード認証系、OAuth identify, 端末情報、Lv、権限やCap、Actor等は正本をD1に持ち(更新は非同期)、必要あればAccount DOにキャッシュする形で。各レスに付随するログはThread DO、それ以外のPHOEBE関連ログはD1

## DDL
### BBS D1

### PHOEBE D1

### LOGGING D1

### Account DO

### Thread DO
