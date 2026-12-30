詳細設計書：専ブラ認証の使い切りトークンとセッション化

- 設計者：Claude（夜間タスク）
- 関連Issue：#77（本 Issue）、#75（PHOEBE の保存先）、#78（認証のレート制限）、#72（保存層。人間が担当）
- 関連する機能要件・外部設計：
  - #77 本文とコメント（`DedicatedBrowserTokens` → `MonazillaTokens`）
  - `docs/bd/PHOEBE.md`・`docs/bd/PHOEBE_DDL.sql`（#112 の `feature/phoebe`、コミット `0b9351c`。**未マージの草案**。以下「PHOEBE 草案」）
  - `docs/auth-phoebe-rate-limit-design.md` §3・§6.3（現行の認証の設計）

> この設計は認証の流れ・判定規則・保存層への要求までを定めます。テーブル定義は #112 の PHOEBE 草案（人間が作成中）が正で、本書は定義しません。草案の列と SQL に対して必要な点は 2.5 にまとめます。
> #112 は現行の認証コード（`service/auth/`・`handler/auth/`・`Account` DO など）を削除するため、**実装は #112 が `develop` に入ってから**です（7.3 Q1）。本書のモジュール配置は暫定です。

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - 専ブラの認証を「再利用できるキー」から「1 回だけ使える初回認証トークン（以下トークン）＋専ブラセッション」へ変える。
- 流れ
  1. 認証済みの Web 利用者が、Turnstile の確認と発行回数の制限を通ってトークンを発行する。平文は発行時に一度だけ表示する。
  2. 専ブラでメール欄に `!#{トークン}` を入れて書き込む。
  3. サーバは書き込み確認画面（`■ 書き込み確認 ■`）を返す。この時点ではトークンを消費しない（PHOEBE 草案の「初回利用時の投稿確認」）。
  4. 専ブラが確認して再送すると、サーバはトークンの消費とセッションの作成を原子的に行い、署名付き Cookie を返して書き込みを続ける。
  5. 以後は Cookie で認証する。トークンは二度と認証に使えない。
- 入出力
  - 入力：bbs.cgi のメール欄の `!#{トークン}`、Cookie、User-Agent。Web の発行・一覧・失効の要求。
  - 出力：書き込み確認画面、セッション Cookie、既存の書き込み結果画面。
- 有効化の条件：#78 の試行制限が入るまで、この方式を有効にしない（7.3 Q9）。
- 業務ルール
  - トークンは使い切り。保存するのはダイジェストだけ。
  - トークンとセッションは 1 対 1。片方が失効したらもう片方も失効する。
  - 専ブラセッションの上限はアカウントあたり 5、同じ UA の区分は 2（アカウントごとに変更可。PHOEBE 草案）。超えた分は作成の古いセッションから失効する（同時刻は ID の順。7.3 Q2・Q3）。同じ区分の上限、専ブラ全体の上限、Web を含む上限の順に適用する。
  - 未使用のトークンは 1 個だけ。新しく発行すると前の未使用トークンは失効する（現行どおり。7.3 Q11）。
  - 利用規約の現在の版に同意していないアカウントは認証しない（現行どおり）。
  - トークンを明示した書き込みは、どの段階で失敗しても拒否し、別の認証情報や匿名の投稿に切り替えない。
  - 認証情報は 1 つに決める。有効な専ブラセッションの Cookie と、対でないトークンの併用は拒否する。キャップとトークンの併用も拒否する（7.3 Q13）。
  - 保存層や試行制限を確認できないときは、トークンの有無にかかわらず拒否する。
  - トークンの照会の前に、接続元ごとの試行を数える（#78）。
  - UA の一致を必須にする（7.3 Q4）。
- 制約事項
  - bbs.cgi の Shift_JIS、HTTP 200 と `<!-- 2ch_X:… -->` のマーカーを維持する。
  - HTTPS の要求だけでトークンと Cookie を扱う（現行どおり）。
  - 認証が無効な環境の動作は変えない。
- 対象範囲
  - 対象：トークンの発行・消費、専ブラセッションの作成・照合・失効、書き込み確認画面、アカウント画面の一覧と失効。
  - 対象外：テーブル定義と移行（#75/#112）、レート制限の再設計（#78）、未認証専ブラのセッション（PHOEBE 草案の別の項目）、Web セッションの方式、キャップ（専ブラトークンとの併用の扱いを除く）。

1.2 既存実装（`develop` の現状）

| 対象 | 現状 |
| --- | --- |
| `common/domain/account/DedicatedBrowserTokens` | 未使用は 24 時間で失効。初回の書き込みで UA に紐付き、**同じ UA から何度でも使える**。紐付け済みは 5 個まで。同じ UA の新しいキーは古いキーを置き換える。6 個目の UA は拒否（`auth:token:limit`） |
| `common/domain/account/CookieCodec`・`SessionClaims` | Cookie は署名付き（`__Host-ch3s_sid`）。専ブラは `t:{tokenId}:{UA ハッシュ 16 桁}` を持ち、**トークンに**結び付く |
| `service/auth/TokenIssuing` | 発行は 1 日 10 回まで。平文は 20 文字（`a-z2-7`）。Turnstile はない |
| `service/auth/PostingAuthentication` | キャップ → `!#` のトークン → Cookie の順。トークンが拒否されたら Cookie を見ない |
| `service/posting/PostingService` | 認証で得た Cookie は、後段の拒否（`Rejected`）の応答にも `Set-Cookie` で付く |
| `common/domain/PostingResponse` | 書き込み確認画面の title `■ 書き込み確認 ■` を解釈できる。**サーバにこの画面を返す処理はない** |
| `DedicatedBrowserLabel` | UA から製品名・版・OS を表示用に取り出す |

- 再利用する処理：トークンの生成と書式、HMAC によるダイジェストと索引、`MailCommands` の解析と除去、`DedicatedBrowserLabel`、発行回数の制限、`PostingService` の `Set-Cookie` の付け方。
- 変更・削除する処理：`DedicatedBrowserTokens`（`MonazillaTokens` に置き換える）、`SessionBinding`（トークンとの結び付きをやめる）、`PostingAuthentication` の専ブラ分岐、`PostingAccountService`（`session.binding` を使う Cookie の再発行と、`AccountPost.tokenId` の記録）、`TokenIssuing` の呼び出し元（Turnstile を追加）、`PostingAuthenticationRequest`（`capKey` は照合に成功したキャップでしか入らないため、キャップ指定の有無 `capSpecified` を追加）。
- 既存機能への影響：専ブラの利用者は、Cookie を失うとトークンの再発行が必要になる。Cookie を保持しない専ブラはキー認証を使えなくなる。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

PHOEBE 草案の表を使う。本書は表を追加・変更しない。

| 操作 | 読む | 書く（草案の SQL ID） |
| --- | --- | --- |
| 発行 | `client_tokens`（未使用のもの） | 前の未使用トークンを失効（A-19）、`client_tokens` に追加（A-03） |
| 確認画面 | `client_tokens`（A-05） | なし（利用ログのみ） |
| 消費 | `client_tokens`（A-05・A-06）、上限値 | 紐付けと期限の更新（A-07）、`sessions` に追加（A-08）、超過分を失効（A-12〜A-15） |
| 照合 | `sessions` と紐付くトークン（A-10） | なし |
| 書き込み成功 | 同上（有効性を再確認） | `last_posted`（A-17）、セッションとトークンの期限の延長 |
| 書き込みの記録 | — | `latest_posts`（`sessions_id` 付き） |
| 失効 | `sessions`・`client_tokens` | A-18・A-19 と連動の A-13・A-15 |
| 利用記録 | — | `client_token_logs`・`session_logs`（L-01・L-02） |

2.2 データ型

`MonazillaToken`・`MonazillaSession` は 3.2 を参照。保存形式との対応は `durable/codec/` に置く。

2.3 インターフェース

保存層への要求を port で表す。`MonazillaStore` の実装先は #112 の Account DO、`MonazillaTokenIndex` は現行の `AccountIndex` DO と同じ形を作業上の前提にする（7.3 Q5）。

```scala
/** 専ブラのトークンとセッションの正本。更新は 1 アカウント内で原子的に行う */
trait MonazillaStore {

  /** 前の未使用トークンを失効させて発行する */
  def issue(aid: String, tokenId: String, tokenHash: String, now: Double): Future[Either[AccountRejection, Unit]]

  /** アカウントの状態・同意の版・提示されたダイジェスト・トークンが消費できるかを確かめる。状態は変えない */
  def check(reference: TokenReference, tokenHash: String, now: Double): Future[Either[AccountRejection, Unit]]

  /**
    * トークンを消費してセッションを作る
    *
    * 状態・同意の版・ダイジェストの再確認、紐付け、作成、超過分の失効を 1 つの transactionSync で行う
    * 同じトークンへの 2 回目以降は TokenUsed
    */
  def redeem(reference: TokenReference, tokenHash: String, session: NewSession, userAgent: String, now: Double): Future[Either[AccountRejection, MonazillaAccount]]

  /** Cookie のセッションを照合する。状態も期限も変えない。アカウントの制限をセッションの失効より先に判定する */
  def inspect(aid: String, sessionHash: String, userAgent: String, now: Double): Future[Either[SessionFailure, MonazillaAccount]]

  /** 書き込みの成功後に有効性を再確認し、セッションとトークンの期限を一緒に延ばす。失効済みなら延ばさない */
  def renew(aid: String, sessionId: String, now: Double): Future[Either[SessionFailure, Double]]

  /** トークン・セッション・全件のいずれかを失効させ、対になる方も失効させる */
  def revoke(aid: String, target: RevokeTarget, now: Double): Future[Either[AccountRejection, Unit]]
}

/** トークンのダイジェストから持ち主を引く索引。認証の根拠にはしない */
trait MonazillaTokenIndex {

  /** 未確定で登録する。別の持ち主が使っていれば false */
  def reserve(tokenHash: String, reference: TokenReference, now: Double): Future[Boolean]

  def confirm(tokenHash: String, reference: TokenReference, now: Double): Future[Unit]

  /** 確定した登録だけを返す */
  def lookup(tokenHash: String): Future[Option[TokenReference]]

  /** 登録が reference を指しているときだけ消す */
  def remove(tokenHash: String, reference: TokenReference): Future[Unit]
}

/** 試行の制限。閾値と数え方の単位は #78 が定める */
trait MonazillaAttempts {

  /** 照会の前に、接続元（信頼できる IP、IPv6 はプレフィックス）の試行を数える。書式違いや存在しないトークンも数える */
  def beforeLookup(source: AttemptSource, now: Double): Future[Either[AccountRejection, Unit]]

  /** 持ち主が分かった後に、アカウントを含めた制限を確かめる */
  def afterLookup(source: AttemptSource, aid: String, now: Double): Future[Either[AccountRejection, Unit]]
}
```

- 発行の順序：索引の `reserve` → `MonazillaStore.issue` → 索引の `confirm` → `MonazillaStore.check` で有効性を確認 → 平文を返す。どれかが失敗したら平文を返さない。
- 並行発行：A の `issue` の後に B の発行が A を失効させた場合、A は最後の `check` で失敗する。索引を `remove` し、`auth:token:revoked` として再発行を求める。`check` の後の発行による失効は、通常の置き換えになる。
- 失敗の回復：途中で失敗したら、トークンの失効と `remove` を試みる。残った未確定の登録は `lookup` に出ない。未使用の期限（24 時間）を過ぎた未確定の登録は消してよい。Account DO に残った未使用トークンは、次の発行で失効する。
- 索引が古くても、`check`・`redeem` が正本のダイジェストと照合するので、別のトークンは認証されない。
- PHOEBE 草案の `client_tokens.token_hash` は Account DO 内の一意制約で、アカウントを特定できないため、索引が必要になる。
- 使用済み・失効したトークンも、行が残る間は索引に残す（現行は失効したキーを索引から外す）。行を削除するとき（A-32）に索引も `remove` する。

2.4 データ整合性

- トランザクション境界：消費・セッション作成・連動失効は 1 つの Account DO の `transactionSync`。期限の延長も同じ。索引と Account DO の間は原子的ではない（2.3 の順序で扱う）。
- 失敗の区別：transaction が失敗すれば何も変わらない。commit の後に RPC の応答を失った場合は、呼び出し側は失敗に見えても状態は変わっている。利用者にはアカウント画面で確かめて失効・再発行してもらい、投稿を自動では再実行しない。
- 排他制御：Account DO で直列化する。同時の消費は先の 1 件だけが成功し、残りは `TokenUsed`。
- 不変条件
  - 有効な紐付け済みトークンと有効な専ブラセッションは 1 対 1。
  - 有効な専ブラセッションは上限以下、同じ UA の区分も上限以下。未使用の有効なトークンは 1 個以下。
  - 平文のトークンと Cookie の秘密値は保存・ログに残さない。
- 冪等性：消費は冪等にしない。応答を失った再送は拒否し、再発行で回復する。ログの追加は `id` の重複を無視する。
- スレ DO との関係：認証と書き込みは別の DO で、原子的ではない。消費後に書き込みが失敗しても、セッションは有効のまま。

2.5 PHOEBE 草案への要求（#112 の設計者の判断が必要）

- **期限の更新**：A-07 は `client_tokens.expires_at` を変えないため、未使用の期限（24 時間）のままになる。A-15 は期限切れのトークンに紐付くセッションを失効させるので、紐付くセッションが止まる。発行から 24 時間で失効するため、消費の直前に発行したトークンでなければ、認証の直後にも止まりうる。消費のときと延長のたびに、`client_tokens.expires_at` と `sessions.expires_at` を同じ値に更新する必要がある。
- **UA**：草案の `user_agent`（生の文字列・非公開）をそのまま保存する。照合は完全一致、区分と表示名は読み出した値から domain で計算する。列は増やさないが、A-06 の `user_agent = ?1` では区分を数えられないため、有効な行を読んで数える。
- **Cookie の秘密値**：`sessions.session_hash` には、Cookie に入れる乱数の秘密値の HMAC を保存し、A-10 で引く。
- **失効の理由**：草案に列がない。本書は理由を保存しない（現行の画面は理由を区別している。7.3 Q12）。
- **直近の書き込み**：`latest_posts` には板・スレ・レス番号しかなく、現行の画面にある件名と本文の抜粋がない（7.3 Q12）。
- **トークンのダイジェスト**：Q6 の判定のため、`inspect` は紐付くトークンの `token_hash` も読む（A-10 の列の追加）。
- **同時セッション数**：Web を含む `session_limit`（A-12）は Web セッション側の規則で、消費の transaction でも適用する。超過で専ブラセッションが失効したら、対のトークンも失効させる（A-13）。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | 層 | 依存先 |
| --- | --- | --- | --- |
| `common/domain/account/MonazillaTokens` | 発行・消費・照合・失効・上限の判定 | domain | なし |
| `common/domain/account/CookieCodec` | セッション Cookie と確認 Cookie の書式 | domain | なし |
| `service/auth/MonazillaAuthentication` | 認証情報の選択、試行の確認、確認画面か消費か照合かを決める | service | port |
| `service/auth/TokenIssuing` | 発行回数の制限と発行 | service | port |
| `handler/auth/` の発行・失効 | Turnstile、Origin、認可 | handler | service |
| `service/posting/PostingService` | 認証結果が確認要求なら書き込まずに返す | service | port |
| `durable/`（#112） | 保存と直列化 | 基盤 | domain |

3.2 データ型

```scala
final case class MonazillaToken(
    id: String,
    hash: String,
    issuedAt: Double,
    expiresAt: Double,
    userAgent: Option[String] = None, // 消費時に確定
    revokedAt: Option[Double] = None
)

final case class MonazillaSession(
    id: String,
    tokenId: String,
    hash: String, // Cookie の秘密値の HMAC
    userAgent: String,
    createdAt: Double,
    expiresAt: Double,
    revokedAt: Option[Double] = None
)

final case class NewSession(id: String, hash: String)

/** Stale は失効・期限切れ・不明・UA 不一致。Restricted は凍結・BAN・削除・未同意 */
enum SessionFailure {
  case Stale(reason: AccountRejection)
  case Restricted(reason: AccountRejection)
}

/** 値は PHOEBE D1 の accounts から読み、Account DO がキャッシュする */
final case class MonazillaLimits(sessions: Int = 5, perFamily: Int = 2)

final case class MonazillaState(tokens: Vector[MonazillaToken], sessions: Vector[MonazillaSession])

enum RevokeTarget {
  case Token(id: String)
  case Session(id: String)
  case All
}
```

- `MonazillaAccount` はアカウントの ID と表示情報・セッション ID・対のトークンのダイジェストの組。
- `AttemptSource` は信頼できる接続元の値（#44 の接続情報の扱いと同じく、クライアントが送った値は使わない）。
- 時刻の単位は現行に合わせて秒（`Double`）で書く。PHOEBE 草案はミリ秒なので、codec で変換する。
- `AccountRejection` に `TokenUsed`（`auth:token:used`）と `CredentialConflict`（`auth:credential:conflict`）を追加する。`TokenLimit` は使わなくなる。

3.3 インターフェース

```scala
object MonazillaTokens {
  val unusedLifetime: Double = 86400

  /** 前の未使用トークンを失効させ、新しい未使用トークンを足す */
  def issue(state: MonazillaState, tokenId: String, hash: String, now: Double): Either[AccountRejection, MonazillaState]

  /** 未使用・未失効・期限内であることを確かめる。使用済みは TokenUsed */
  def redeemable(state: MonazillaState, tokenId: String, now: Double): Either[AccountRejection, MonazillaToken]

  /**
    * トークンを紐付けてセッションを作る
    *
    * セッションとトークンの期限は同じ値にする。超過分は、同じ区分、専ブラ全体の順に、作成の古いセッションから対のトークンごと失効させる
    */
  def redeem(
      state: MonazillaState,
      tokenId: String,
      session: NewSession,
      userAgent: String,
      limits: MonazillaLimits,
      now: Double
  ): Either[AccountRejection, (MonazillaState, MonazillaSession)]

  /** セッションが有効で UA が一致することを確かめる。状態は変えない */
  def inspect(state: MonazillaState, sessionHash: String, userAgent: String, now: Double): Either[AccountRejection, MonazillaSession]

  /** 有効なセッションと対のトークンの期限を now から 365 日にする */
  def renew(state: MonazillaState, sessionId: String, now: Double): Either[AccountRejection, MonazillaState]

  /** 対のトークンとセッションを失効させる。既に失効していれば元の時刻を残す */
  def revoke(state: MonazillaState, target: RevokeTarget, now: Double): Either[AccountRejection, MonazillaState]
}
```

```scala
/** 検証済みの Cookie の秘密値。要求の処理中だけ持ち、保存もログ出力もしない */
final case class SessionHandle(aid: String, sessionId: String, secret: String)

/** 専ブラの認証結果 */
enum MonazillaResult {
  case Confirm(cookie: String)                                  // 確認画面を返す
  case Authenticated(account: MonazillaAccount, session: SessionHandle, cookie: Option[String])
  case Anonymous
  case Rejected(reason: AuthenticationFailure)
}

/** メール欄のトークンと Cookie から認証結果を決める */
def authenticate(request: PostingAuthenticationRequest): Kleisli[Future, MonazillaEnv, MonazillaResult]
```

`MonazillaEnv` は `MonazillaStore`、鍵の生成と HMAC、Cookie の署名と検証、利用規約の版、`MonazillaTokenIndex`、`MonazillaAttempts` を持つ。アカウントの状態と同意の版は `check`・`redeem`・`inspect`・`renew` のすべてで確かめる。消費より前に確かめるので、同意していないアカウントのトークンは消費されない。

3.4 関数の組み合わせ

```scala
// 疑似コード。専ブラの要求だけを扱う。保存層・索引・試行制限の障害は、どこで起きても Rejected(Unavailable)
authenticate(request) =
  if request.capSpecified && request.token.isDefined then Rejected(CredentialConflict)   // 照会も消費もしない
  else if request.capSpecified then キャップで決める（現行どおり）
  else
    current = Cookie があれば inspect(c)            // 読み取りのみ
    current が Restricted なら Rejected(その理由)
    request.token match
      case None =>
        current が成功 => Authenticated(cookie = None)
        それ以外      => Anonymous                  // Cookie なし、または Stale
      case Some(t) =>                                // この分岐の失敗はすべて Rejected
        current match
          case 成功(a) if hmac(t) == a.tokenHash => Authenticated(cookie = None)   // Q6。照会しないので試行に数えない
          case 成功(_)                          => Rejected(CredentialConflict)   // 別の認証情報。確認も消費もしない
          case なし・Stale                      => firstUse(t)

firstUse(t) =
  attempts.beforeLookup(source) が Left なら Rejected(その理由)   // 照会しない。確認画面の要求と再送を、それぞれ 1 回と数える
  ref = index.lookup(hmac(t))  なければ Rejected(TokenUnknown)
  attempts.afterLookup(source, ref.aid) が Left なら Rejected(その理由)   // 確認も消費もしない
  if 確認 Cookie が t・UA に一致し期限内 then redeem(ref, hmac(t)) => Authenticated(cookie = 新しいセッション)
  else check(ref, hmac(t)) => Confirm(確認 Cookie)
```

- トークンのない要求に付いた確認 Cookie は無視する。
- `!#` があるのに専ブラでない・HTTPS でない要求は、現行どおり拒否する。
- `Confirm` は `PostingService` で書き込みの前に打ち切る。スレ・規制の計数・投稿記録には何も書かない。
- 新しいセッションの Cookie は、後段で拒否しても `Set-Cookie` で返る（現行の仕組み）。既存のセッションは、認証の段では Cookie を出し直さない。
- `inspect` は、アカウントの制限（凍結・BAN・削除・未同意）をセッションの状態より先に判定する。期限切れや UA 不一致と重なる場合も `Restricted` を返し、匿名の投稿にしない。
- 認証の段は、検証した秘密値（消費のときは新しく作った秘密値）を `SessionHandle` として `PostingAccount` に持たせ、投稿の成功後まで渡す。
- 書き込みが成功したら、`PostingAccountService` が `renew` を呼び、成功したときだけ `SessionHandle` の秘密値と新しい期限で作った Cookie を返す。拒否された書き込みでは延長しない。延長の失敗は書き込みの成否に含めない。
- PHOEBE の未認証専ブラセッションの Cookie は「認証済みの認証情報」ではないので、併用の拒否に当たらず、`firstUse` に進む（7.3 Q14）。

3.5 業務ロジック

- 確認 Cookie：`1.{トークン HMAC の先頭 32 桁}.{UA ハッシュ先頭 16 桁}.{期限}.{署名}`。名前は `__Host-ch3s_confirm`、有効 10 分、属性はセッション Cookie と同じ。サーバには保存しない。署名の対象にはセッション Cookie と別の用途の鍵を使い、互いに流用できないようにする。確認の対象は「この専ブラを認証すること」で、投稿の内容には結び付けない。10 分以内なら板や本文が違っても確認済みになる（消費にはトークン自体が必要。7.3 Q15）。
- セッション Cookie：署名付きで、アカウントの特定に必要な値・乱数の秘密値（保存は HMAC だけ）・期限を持つ。トークン ID は持たせない。UA は保存した値と照合する。名前と Web セッションとの共通書式は #112 の設計に合わせる（7.3 Q7）。失効は Cookie ではなく保存先の状態で判定する。版と、セッションの種類（専ブラ）を明示する（#112 の Cookie の方式に合わせる。7.3 Q7）。
- UA の区分（`family`）：UA から `Monazilla/1.00` を除き、版番号を除いた製品名と OS 名を取り出す。取り出せない UA は UA 全体を区分にする（7.3 Q4）。区分の値は保存せず、上限の判定のたびに計算する。照合は消費の時の UA 全体との完全一致で、トークンを発行した Web の Client-ID とは関係しない。
  - `Monazilla/1.00 JaneStyle/4.23 (Windows NT 10.0)` と `… JaneStyle/4.24 (Windows NT 10.0)`：区分は同じ（`JaneStyle`・Windows）。照合は一致しないので再発行が必要。
  - `Monazilla/1.00 ExampleApp/1.0 (Android 15)` と `… (Windows NT 10.0)`：OS が違うので別の区分。
  - `Monazilla/1.00`（製品名と版がない）：UA 全体が区分。
  - UA がない：専ブラと判定されないので、トークンは拒否する（`auth:token:not-dedicated`）。
- 期限：未使用トークンは発行から 24 時間。消費の時に、セッションとトークンの期限を消費から 365 日にそろえる。書き込みの成功のたびに両方を延ばす。照合だけ・拒否された書き込みでは延ばさない（7.3 Q8）。
- 状態遷移
  - トークン：未使用 → 紐付け済み → 失効。未使用 → 失効（期限・手動・超過）。
  - セッション：有効 → 失効（手動・超過・期限・対のトークンの失効）。
- アカウント側の操作
  - 凍結・BAN：照合と消費を拒否する。
  - パスワードの再設定・退会：全トークンと全セッションを失効させる。
  - Web のログアウト：専ブラセッションには影響しない。個別の失効と全セッションの失効は Account 画面から行う。
- 発行：Turnstile の検証に成功した要求だけが、発行回数（現行の 1 日 10 回）を消費する。
- 利用記録：消費の成功と失敗は `client_token_logs`、セッションの発行と失効は `session_logs`。平文・ダイジェストは残さない。

# 4. UI・画面項目

4.1 UI

- 書き込み確認画面（専ブラ向け、Shift_JIS）：title `■ 書き込み確認 ■`、`<!-- 2ch_X:cookie -->`。本文は「このまま書き込むと、この専用ブラウザを認証します。認証キーは 1 回だけ使えます。」と送信ボタン。hidden には、`!#` の除去や整形をする**前**の、専ブラが送ったフォームの値を HTML エスケープして入れる（除去後の値を使うと、再送にトークンがなくなる）。
- アカウント画面（`/auth/account/`）：キーの発行（Turnstile）、未使用キーの一覧、専ブラセッションの一覧。既存の画面の構成と見た目に合わせる。作り直しは #112 に従う。

4.2 画面項目

| 項目 | 形式・型 | 取得元 | 条件・制約 |
| --- | --- | --- | --- |
| 発行した認証キー | 20 文字の文字列 | 発行の応答 | 発行直後に一度だけ。GET・SSR・ブラウザ保存に残さない |
| 未使用キー | 発行日時・期限 | 保存先 | 有効なものだけ |
| 専ブラセッション | `label`・認証日時・最終書き込み・期限 | 保存先 | 生の UA は出さない |
| 直近の書き込み | 板・スレ・レス番号、5 件まで | 保存先（`latest_posts`） | 本人だけ。件名と抜粋は Q12 |

4.3 イベント・操作

| 操作 | 条件 | 呼び出し | 画面 |
| --- | --- | --- | --- |
| キーを発行 | ログイン済み・Turnstile 成功 | 発行 API | キーを表示し一覧を更新。送信中はボタンを無効にする |
| 未使用キーを無効化 | 本人 | 失効 API（`Token`） | 一覧から外す |
| セッションを失効 | 本人 | 失効 API（`Session`） | 一覧から外す |
| すべて失効 | 本人 | 失効 API（`All`） | 両方の一覧を空にする |

4.4 画面状態

- 初期表示：SSR で一覧を出す。データ取得中は該当なし（一覧は SSR）。
- データなし：「認証した専用ブラウザはありません」。
- 入力・送信中：ボタンを無効にする。
- エラー時：既存の認証画面のエラー表示を使う。

# 5. 異常系

| ケース | 発生条件 | 結果（コード） | 状態への影響 | 復旧 |
| --- | --- | --- | --- | --- |
| 利用規約に未同意 | 現在の版に同意していない | 拒否（現行の同意のコード） | **トークンは消費しない** | Web で同意して再送 |
| 不明なトークン | 索引にない・書式違い | 拒否（`auth:token:unknown`） | なし | 再発行 |
| 使用済み | 対でない要求が再利用 | 拒否（`auth:token:used`） | 既存のセッションは止めない | 再発行 |
| 失効・期限切れ | 手動・超過・24 時間 | 拒否（`auth:token:revoked`） | なし | 再発行 |
| 認証情報の併用 | 有効な別のセッション＋トークン、キャップ＋トークン | 拒否（`auth:credential:conflict`） | **何も変えない** | どちらかを外す。セッションは Web で失効するか Cookie を消す |
| 試行の制限 | #78 の閾値を超えた | 拒否（#78 のコード） | トークンは消費しない | 時間を置く |
| 試行制限・索引を確認できない | 障害 | 拒否（`Unavailable`） | トークンは消費しない | 再試行 |
| 古い Cookie（トークンなし） | 失効・期限切れ・不明 | 匿名扱い | なし | 再発行 |
| アカウントの制限 | 凍結・BAN・削除・未同意 | 拒否 | なし | 運営への連絡・同意 |
| 確認 Cookie を返さない専ブラ | Cookie を保持しない | 毎回確認画面 | **トークンは消費しない** | 対応する専ブラを使う |
| 消費後の応答を失った | 通信断・commit 後の RPC 応答の喪失 | 拒否か応答なし。再送は `auth:token:used` | **消費とセッション作成は確定している** | アカウント画面で確かめ、失効して再発行。投稿は自動で再実行しない |
| 消費後に書き込みが拒否 | NG ワードなど | 投稿の拒否。`Set-Cookie` は返す | セッションは有効 | そのまま再投稿 |
| 消費後に保存層の障害 | スレ DO の失敗 | 500 系。`Set-Cookie` が返らない可能性がある | セッションは残る | 再発行 |
| 同時の消費 | 二重送信 | 1 件だけ成功、他は `used` | 1 セッション | 成功した応答の Cookie を使う |
| UA の不一致 | 専ブラの更新 | Cookie は匿名扱い（現行どおり）。消費前の確認 Cookie の不一致は確認画面を出し直す。使用済みトークンの併記は `auth:token:used` | なし | 再発行 |
| 認証の保存先の障害 | DO などの失敗（トークンがなくても同じ） | 拒否（`Unavailable`）。匿名に切り替えない | transaction の失敗なら変化なし。応答の喪失なら変わっている場合がある | アカウント画面で確かめて再試行 |

# 6. 非機能要件

- 性能：通常の書き込みは照合と延長の 2 回の Account DO 呼び出し。初回は試行制限と索引の呼び出しが加わる。
- 可用性・信頼性：消費は原子的。障害時は認証を通さない。
- セキュリティ：使い切り、ダイジェスト保存、署名・`Secure`・`HttpOnly`・`SameSite=Lax`、UA の照合、発行時の Turnstile、失効の即時反映。平文のトークンは確認画面の hidden に含まれる（専ブラ自身が送った値を同じ要求元に返すだけ）。応答はキャッシュさせない（`Cache-Control: no-store`）。
- 保守性：判定は純粋関数に置き、保存先を port で分ける。
- 互換性：`!#` の書式と既存のエラーマーカーを保つ。旧来の「キーを入れたままにする」使い方は Q6 の案で、Cookie がある限り続けられる。
- アクセシビリティ：一覧の操作はボタンにし、対象が分かるラベルを付ける。
- 運用・監視：利用ログで失敗の理由を追える。
- リソース・コスト：失効行は PHOEBE 草案の削除バッチ（A-31・A-32）に任せる。

# 7. その他

7.1 テスト観点

- 正常系：発行 → 確認画面 → 消費 → Cookie だけで書き込み。
- 異常系：5 章の全ケース。
- 境界値：5 個目と 6 個目、同じ区分の 2 個目と 3 個目、期限ちょうど（24 時間・10 分・365 日）。
- 業務ルール：拒否されたトークンで匿名や Cookie に切り替えない。メール欄に残ったトークンは対のセッションだけ通す。他人の Cookie とトークンの組は通さない。
- 不変条件：トークンとセッションの 1 対 1、連動失効。認証の 24 時間後もセッションが有効。
- 同意：未同意のアカウントはトークンでも Cookie でも拒否し、トークンを消費しない。
- 確認画面：hidden の値で再送すると `!#` が残っている。
- データ整合性：消費の途中の失敗で、紐付けだけ・セッションだけが残らない（workerd の統合テスト）。
- 並行実行：同じトークンの同時消費は 1 件だけ成功。
- 既存機能への影響：Web の認証、キャップ、認証無効の環境、`PostingResponse.classify` が確認画面を `NeedsCookie` と判定すること。
- workerd の統合テスト
  - 併用した認証情報（別アカウントの Cookie、同じアカウントの対でないトークン、キャップ）で、状態が一切変わらない。
  - 古い索引と、発行の途中の失敗。並行発行で失効した側に平文を返さない。
  - 制限中のアカウントの期限切れ・UA 不一致の Cookie が匿名にならない。
  - 照合に失敗するキャップ指定とトークンの併用を拒否する。
  - 試行制限の呼び出し順（照会の前）と、制限の障害。
  - 未使用の期限の直前の消費と、その 24 時間後のセッション。
  - 延長と失効の競合（失効が勝ち、延長で復活しない）。
  - 区分の上限と Web を含む上限が重なる場合の失効の順。
  - パスワードの再設定・凍結・退会・ログアウト。
- 実機確認（人間）：主な専ブラ（ChMate・JaneStyle・Siki など）で、Shift_JIS の確認画面の再送、拒否の応答での Cookie の保持、応答を失った後の回復。

7.2 設計上の判断

| 検討事項 | 採用案 | 代替案 | 理由 |
| --- | --- | --- | --- |
| 消費の時点 | 確認画面の再送時 | 最初の要求で消費 | Cookie を持てない専ブラがトークンを失わない。PHOEBE 草案の投稿確認と一致 |
| 確認の状態 | 署名付き Cookie（保存しない） | 保存層に保留状態を持つ | 表を増やさず、Cookie の保持も同時に確かめられる |
| 上限超過 | 古いものを失効 | 新規を拒否 | #77 の提案と PHOEBE 草案が一致。Cookie を失った利用者が詰まらない |
| 認証の位置 | 現行の認証段 | 書き込みの直前に消費 | Lv などの判定にアカウントが必要 |

7.3 未決事項・確認事項

「暫定」は 2026-12-30 の設計レビュー（PR #144）で示された暫定方針で、本書はそれに従って書いています。設計の承認（`design-approved`）ではありません。

| # | 質問 | 選択肢 | 方針と理由 |
| --- | --- | --- | --- |
| Q1 | 実装の順序と担当 | (a) #112 の後に AI が実装 (b) #112 に含めて人間が実装 (c) 現行コードに先に実装 | 暫定：#112 の後に段階を分けて実装。保存層・移行・実装の担当は人間の確認待ち |
| Q2 | 5 と 2 の上限をいつ何に適用するか | (a) 消費の時に専ブラセッションへ (b) 発行の時にトークンの合計へ（草案の A-14） | 暫定：(a)。区分、専ブラ全体、Web を含む上限の順 |
| Q3 | 超過時の扱い | (a) 古い順に失効 (b) 拒否 | 暫定：(a)。同時刻は ID の順 |
| Q4 | UA の扱い | (a) 照合は完全一致、上限は版を除く区分 (b) 照合しない (c) 照合も区分 | 暫定：(a)。消費の時の専ブラの UA と照合し、発行した Web の Client-ID とは関係しない |
| Q5 | トークンからアカウントを引く索引 | (a) `AccountIndex` と同じ形 (b) PHOEBE D1 に表を足す (c) トークンに経路情報を含める | 暫定：(a) を作業上の前提にする。保存層の担当の確認待ち |
| Q6 | 消費後もメール欄にトークンが残る場合 | (a) 対のセッションの Cookie があるときだけ余分な値として許す (b) 常に拒否 | 暫定：(a) |
| Q7 | Cookie の名前と書式 | (a) 現行を版 2 にする (b) 草案の `WrtAgreementKey` | 暫定：#112 で作り直す Cookie の方式に従い、版と種類を明示し、署名などの保護を保つ。名前は #112 で決まる |
| Q8 | セッションの期限 | (a) 365 日・書き込みの成功で延長 (b) 固定 | 暫定：(a) |
| Q9 | 試行のレート制限 | (a) #78 が入るまで有効にしない (b) 本 Issue で暫定の制限 | 暫定：(a)。閾値は決めない |
| Q10 | 発行済みの現行キー | (a) 利用状況を確かめてから廃止 (b) 移行 | 暫定：(a)。利用者がいれば告知し、認証した画面から再発行してもらう。再利用できるキーは引き継がない。利用状況の確認は人間 |
| Q11 | 未使用キーの数 | (a) 1 個・24 時間（現行） (b) 複数 | 暫定：(a) |
| Q12 | 失効の理由と、直近の書き込みの件名・抜粋 | (a) 草案の列の範囲（本人だけの最小の一覧） (b) 列を足して残す | 暫定：(a)。非公開の投稿内容を重ねて持たない |
| Q13 | キャップとトークンの併用 | (a) 拒否（キャップだけは現行どおり） (b) キャップを優先（現行） | 未決定。レビューの提案は (a) で、本書は (a) で書いた。現行は併用できるので動作が変わる |
| Q14 | 未認証専ブラセッションを持つ利用者がトークンを使う場合 | (a) 新しい Cookie で置き換え、古いセッションは期限まで残す (b) 消費の時に失効させる (c) Lv などを引き継ぐ | 未決定。推奨は (a)。別アカウント（別の DO）なので原子的に失効できず、引き継ぎは #77 にない |
| Q15 | 確認 Cookie を投稿の内容にも結び付けるか | (a) 認証することの確認だけ (b) 板・スレ・件名・本文のハッシュも照合する | 未決定。推奨は (a)。消費にはトークンが必要で、内容を変えられる相手は元々トークンを持つ。(b) は専ブラが再送で本文を整形すると確認を繰り返す |

7.4 特記事項

- 実装前に、#112 の反映後のコードと DDL で 1.2・2 章・3.1 を見直す。
- 専ブラが確認画面を自動で再送するか、エラー応答の `Set-Cookie` を保持するかは未確認。実機で確かめるまで本番に展開しない。
- 実装進捗：未着手。

# 8. 詳細設計レビュー

- [ ] 機能要件・外部設計と整合している。
- [ ] 既存実装・影響範囲を把握している。
- [ ] データの取得元・更新先が明確である。
- [ ] 関数の責務・型・インターフェースが適切である。
- [ ] 関数の組み合わせによって仕様を実現できる。
- [ ] UI・画面項目・操作が明確である。
- [ ] 業務ルール・異常系に漏れがない。
- [ ] データ整合性・非機能要件を考慮している。
- [ ] 必要なテスト観点が定義されている。
- [ ] AIによる意図しない仕様追加・変更がない。
- [ ] 設計者が設計判断とその理由を説明できる。

レビュー指摘・対応記録

AI（サブエージェント）レビュー 1 回目。指摘はすべて反映した。

| 重要度 | 指摘 | 対応 |
| --- | --- | --- |
| 高 | 利用規約の同意の確認が抜けていた | 1.1・3.3・5・7.1 に追加。消費より前に確認 |
| 高 | トークンを明示した要求が匿名に切り替わる分岐があった | 3.4 でトークンありの失敗はすべて拒否 |
| 高 | Cookie のセッションとトークンの対応を判定できない。使用済みが索引から外れる | `resolve` が対のトークン ID を返す。索引は行の削除まで残す |
| 高 | 確認画面の hidden から `!#` が落ちる | 除去・整形の前の値を使う |
| 高 | 草案の SQL のままでは 24 時間でセッションが失効する | 2.5 に要求として記載 |
| 高 | 草案の列と型が合わない（UA・失効理由・`session_hash`） | 型を草案に合わせ、残る差を 2.5・Q12 に記載 |
| 中 | キーの発行だけで使用中の専ブラが失効しうる | 上限を消費の時に適用（Q2） |
| 中 | 未使用キーの置き換えを黙って変えていた | 現行どおりに戻し Q11 に記載 |
| 中 | `session_limit` とアカウントごとの上限の扱いが曖昧 | 2.5・3.2 に記載 |
| 中 | 全件の失効がない | `RevokeTarget.All` を追加 |
| 中 | キャップの優先順がない | 3.4 に追加 |
| 低 | `PostingAccountService` と `latest_posts` の漏れ | 1.2・2.1・4.2 に追加 |

設計レビュー（PR #144、`0ca2eb9583`、変更の依頼）への対応。

| 指摘 | 対応 |
| --- | --- |
| 1. 認証情報の選択。別アカウントの Cookie が消費に進む。照合が期限を延ばす | 照合を読み取りだけにし、対のトークンはダイジェストで判定。併用は照会・確認・消費の前に拒否。障害は常に `Unavailable`。古い Cookie とアカウントの制限を区別。キャップ併用と未認証セッションを 3.4・Q13・Q14 に記載 |
| 2. `owner(t)` の前後の確認と索引の契約 | 2.3 に `MonazillaAttempts`・`MonazillaTokenIndex` と発行の順序・回復を追加。消費で正本のダイジェストを再確認。公開に成功してから平文を返す |
| 3. 期限と失敗の意味 | 消費の時に両方の期限をそろえ、書き込みの成功でだけ延長して Cookie を出し直す。rollback と応答の喪失を区別 |
| 暫定方針（Q1〜Q12） | 7.3 に「暫定」として記載 |
| 残りの確認（テスト・実機） | 7.1 に追加。#112 との保存層・Cookie の突き合わせは、#112 が未マージのため未完了 |

Codex CLI レビュー（`90235b5`、2026-12-30）。前回の指摘 1・3 は解消、指摘 2 は一部解消（拒否時の制御と並行発行が残る）。IntelliJ inspect は文書のみの変更のため省略。

| 重要度 | 節 | 指摘 | 対応 |
| --- | --- | --- | --- |
| 高 | 2.3、3.4 | 試行制限の `beforeLookup`・`afterLookup` は `Either` を返すが、疑似コードで戻り値を捨てている。`Left` で即時拒否し、後続の照会・消費を禁止する分岐を明記する | 3.4 で `Left` は即時拒否と明記。後続の照会・確認・消費をしない |
| 高 | 2.3–2.4、3.5 | 並行発行で失効済みトークンを返し得る（発行 A の `issue` 後に発行 B が A を失効させ、その後 A の `confirm` が成功）。発行の直列化または公開時の有効性確認と、競合時の応答を定義する | 2.3 に公開前の有効性確認と競合時の応答を追加 |
| 中 | 3.2–3.4、5 | 凍結・BAN と期限切れ・UA 不一致が重なったとき、`Stale` が先に判定されると匿名投稿に移行し得る。`Restricted` との優先順位を明記する | 2.3・3.4 で `Restricted` を優先 |
| 中 | 1.2、3.4、7.3 Q13 | 現行の `capKey` は照合成功時だけ設定される。無効なキャップ指定とトークンの併用も拒否するなら、指定の有無を認証処理へ渡す必要がある | 1.2・3.4 で指定の有無 `capSpecified` を渡す |
| 中 | 2.3、3.3–3.4 | Cookie 再発行に必要な秘密値の受け渡しが未定義。`MonazillaAccount` は秘密値を持たず、`renew` も期限しか返さない。検証済みの秘密値を投稿成功後までどこで保持するか定義する | 3.3・3.4 に `SessionHandle` を追加 |
| 中 | 3.5、4.1、6 | 確認 Cookie が投稿内容に紐付いていない。10 分以内なら別の板・スレ・本文でも確認済みとして消費できる。初回認証への同意だけを確認する仕様か、投稿内容も対象かを明確にする | 3.5 に「認証の確認だけ」と明記し、Q15 に記載（未決定） |
| 低 | 2.5、3.3 | 失効理由の保存方針が矛盾（2.5 は保存しない、`revoke` の説明は元の理由を残す） | 3.3 を「元の時刻を残す」に修正 |
| 低 | 2.5 | 期限の説明に旧記述が残る（「認証の 24 時間後にセッションが止まる」が直後の「発行から 24 時間」と矛盾） | 2.5 の旧記述を削除 |
