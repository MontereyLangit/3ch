# 認証・アカウントのバックエンド

`service/auth/` の使い方と、実装時の仮決定をまとめる。ストレージの設計は [bd/PHOEBE.md](bd/PHOEBE.md)、依存の渡し方は [reader-di.md](reader-di.md)。
画面は [account-ui.md](account-ui.md)。[auth-integration.md](auth-integration.md) は削除済みの旧実装の文書で、ここの内容が優先する。

## APIの共通型

`ch3-common` の `io._3ch.ch3.common.model.auth` で認証APIの型を共有する。
`AuthPayload` はブラウザが送る要求を定義し、`AuthPayload.Reader` はJSONの型を確認して各要求を読み取る。
端末情報の検証や操作の認可はサーバーが行う。
`AuthResponse.scala` の各型は公開する情報だけを持つ。専ブラトークンの状態は `ClientTokenState` で共有し、サーバーの `SessionPolicy.resolveTokenState` が判定する。

## 設定

| 名前 | 種類 | 内容 | 無いとき |
| --- | --- | --- | --- |
| `AUTH_SECRET` | secret | 32文字以上の乱数。Cookie・トークンの暗号化と、確認コードのハッシュに使う | `AuthDependencies.from(env)` が `None` を返し、認証をすべて使えない |
| `TURNSTILE_SITE_KEY` | vars | 認証画面に渡すサイトキー | 状態の API が空文字列を返す |
| `TURNSTILE_SECRET_KEY` | secret | Turnstile のサーバー検証 | Client-ID 認証、メールの登録とログイン、専ブラトークンの発行を拒否する |
| `MAIL_SENDER` | Service binding | メールを送る Worker。`send({to, subject, text})` を RPC で受ける | メール認証を拒否する |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | vars / secret | Google の OAuth クライアント。承認済みのリダイレクト URI は `https://<ホスト>/auth/oauth/google/callback/` | Google を候補に出さない |
| `MISSKEY_HOSTS` | vars | ログインを受け付ける Misskey のホスト名（コンマ区切り）。事前登録は要らないが、Misskey が `https://<ホスト>/auth/oauth/client/` を読めること | Misskey を候補に出さない |

`AUTH_SECRET` を変えると、発行済みの Cookie、専ブラトークン、送信済みの確認コードがすべて無効になる。
D1 は `PHOEBE_DB` と `LOGGING_DB` を使う。ローカルの secret は Git 管理外の `.dev.vars` に書く。本番の設定とメールの提供元はまだ決まっていない。

## bbs.cgi からの呼び出し

依存は `AuthDependencies.from(env)` で組み立てる。返るのは `Option[AuthDependencies]` で、投稿には `posting` と `clientTokens`、`sessions` を使う。

```scala
import io._3ch.ch3.di.AuthDependencies
import io._3ch.ch3.middleware.SessionCookie
import io._3ch.ch3.service.auth.{ClientTokenService, PostingAuthenticationService, SessionService}

AuthDependencies.from(env).map { auth =>
  val client = SessionCookie.client(request)        // CF-Connecting-IP と User-Agent
  val cookie = SessionCookie.read(request)          // WrtAgreementKey
  PostingAuthenticationService.authenticate(auth.posting)
    .run(PostingAuthenticationService.Attempt(cookie, token, client)) // token はメール欄の !# に続く文字列。無ければ None
}
```

結果は `PostingAuthenticationService.Outcome` で返る。

| 結果 | 意味 | 投稿側の処理 |
| --- | --- | --- |
| `Active(context)` | 有効なセッションがある | `context` を使って規制を判定する。**認証が必要な板では `context.isAuthenticated` も確かめる** |
| `Restricted(context)` | アカウントが停止中か削除済み | 投稿を拒否する。`PostingAccess.check` には `Some(context.status)` を渡す |
| `ConfirmToken(profile)` | トークンは未使用で有効 | `ClientTokenService.redeem` で引き換え、Cookie を付けて投稿確認画面を出す |
| `TokenRejected(reason)` | トークンが使えない | 投稿を拒否する。Cookie や未認証の投稿に切り替えない |
| `Anonymous(reason)` | 有効なセッションもトークンも無い | Web 版と認証必須の板では認証を求める。認証不要の板の専ブラには `issueAnonymous` でセッションを発行し、Cookie を付けて投稿確認画面を出す |

投稿確認画面と一緒にセッションを発行する処理は次の2つ。どちらも成功すると `SessionService.Issued(context, credential)` を返す。この要求では書き込まず、Cookie を付けた再送が `Active` になることで確認済みとする。

| 処理 | 入力 | 戻り値 |
| --- | --- | --- |
| `ClientTokenService.redeem(auth.clientTokens)` | `Attempt(token, client)` | `Either[ClientTokenRejection, SessionService.Issued]` |
| `PostingAuthenticationService.issueAnonymous(auth.posting)` | `client` | `Either[AuthRejection, SessionService.Issued]` |

- 応答には `SessionCookie.issueForPosting(request, issued.credential.value, issued.context.session.expiresAt, now)` を `Set-Cookie` として付ける。
  HTTPS、開発用のホスト（`localhost`・`127.0.0.1`）、HTTP の専ブラ（KB-53）のどれでもなければ `None` になる。引換でトークンは使用済みになるので、**引き換える前に** `None` にならないことを確かめる。
- `authenticate` は `ConfirmToken` を返してもトークンを使用済みにしない。使用済みになるのは `redeem` の時点。
- 引換済みのトークンがメール欄に残っていても、その引換で発行した Cookie が一緒に届けば `Active` になる。
- `issueAnonymous` は、板が認証不要か、専ブラかを確かめない。投稿側で確かめてから呼ぶ。
- トークンの利用は `client_token_logs` に記録する。投稿側で記録する必要はない。
- 投稿が成立したら `SessionService.renew(auth.sessions).run(context)` を呼ぶ。`Some(期限)` が返ったら、受け取った Cookie と同じ値で `SessionCookie.issueForPosting` をやり直す。

### 受け渡す情報

`AuthContext` はサーバーの内部だけで使う。内部アカウント ID を画面、island の props、dat に出さない。

| 項目 | 内容 |
| --- | --- |
| `accountId` | 内部アカウント ID（UUID）。スレ主の判定、`logs.account_id`、`PostActivityRepository` に使う |
| `isAuthenticated` / `isRegistered` | 認証手段を持つか / メールか OAuth で正式に登録しているか |
| `profile.state` | 持っている認証手段。`AuthTrust.strongest` で最も信頼度の高いものを得る |
| `sessionType` | `Web` か `Client`（専ブラ） |
| `session.id` | `logs.sessions_id`、`latest_posts.sessions_id` に使う |
| `lv` | 現在の Lv（D1 の `accounts.lv`） |
| `rolesOn(board)` | その板で行使できる権限。停止中のアカウントでは空 |
| `status` | アカウントの状態。`Active` 以外は規制中 |

連投などの投稿規制の状態は含めない。`PostActivityRepository.findPostAudit(env)(context.accountId)` で読む。

### エラー

- 利用者の入力や状態による拒否は、上の結果型か `Either` の `Left` で返る。理由の `code` はログ用の値なので、文言は handler で決める。
- D1 や DO の読み書きに失敗すると `Future` が失敗する。**未認証として扱わず**、投稿を受け付けないこと。
- 監査ログの保存だけが失敗したときは処理を続け、Workers Logs に `auth_log_failed` を残す。

## セッションと専ブラトークン

| 項目 | 仕様 |
| --- | --- |
| Cookie | `WrtAgreementKey`。`HttpOnly; SameSite=Lax; Path=/`、HTTPS では `Secure`。投稿で HTTP の専ブラに渡すものは `HttpOnly; Path=/` だけ（KB-53） |
| 値 | 内部アカウント ID を AES-GCM で暗号化した59文字。DO には SHA-256 のハッシュだけを保存する。改竄した値は DO を呼ばずに拒否する |
| 期限 | 最後の利用から Web は30日、専ブラは90日。未使用のトークンは発行から24時間 |
| 上限 | セッションは `accounts.session_limit`（既定5）、トークンは `client_token_limit`（既定5）。同じ User-Agent は、どちらも `client_token_per_ua_limit`（既定2） |
| 上限を超えたとき | 古いものから失効させる。同じ User-Agent のトークンは引換の古い順 |
| User-Agent | Web のセッションは、発行時と完全に一致しなければ拒否する。専ブラには適用しない |
| 失効 | セッションとトークンは一緒に失効する。全セッションの失効では、未使用のトークンも失効させる |
| トークンの発行 | 認証済みの有効なアカウントだけ。24時間に10件まで |

## Web の API

どれも `/auth/api/` の下にあり、**末尾の `/` まで含めて呼ぶ**（無いとリダイレクトで POST が GET になる）。応答は JSON で、`Cache-Control: no-store` を付ける。

- POST は `Content-Type: application/json` のオブジェクトで送る。`Origin` が自サイトと違えば403（`origin_mismatch`）、本文が壊れていれば400（`invalid_body`）。
- 拒否は `{"error": "<コード>"}` で返る。コードは `AuthRejection` の `code`、HTTP ステータスとの対応は `AuthRequest.status`。
- 認証に成功すると `Set-Cookie: WrtAgreementKey=...` を付け、それまでのセッションを失効させる。
- 専ブラの Cookie はどの API でもログイン中とみなさない（ログアウトと状態の取得を除く）。
- 「要ログイン」の API は認証済みの Web のセッションだけを受け付ける。無ければ401（`sign_in_required`）。

| メソッドとパス | 本文 | 応答 |
| --- | --- | --- |
| GET `session/` | — | `{enabled, status, account, turnstileSiteKey, email, providers: [{key, name}]}`。`status` は `anonymous`・`active`・`restricted`。`account` は下の形か `null`。認証が無効なら `{enabled: false}` |
| POST `client-id/` | `{turnstileToken, device}` | `{account}` |
| POST `email/register/` | `{username, email, turnstileToken, device}` | `{handle}` |
| POST `email/login/` | `{username, email, turnstileToken}` | `{handle}` |
| POST `email/change/`（要ログイン） | `{email}` | `{handle}` |
| POST `email/verify/` | `{handle, code}` | `{account}` |
| POST `username/`（要ログイン） | `{username}` | `{username}` |
| GET `icon/`（要ログイン） | — | `{path?}`。設定していなければ `path` は無い |
| POST `icon/`（要正式登録） | `{image}` | `{path}`。`image` は base64 の PNG（縦横 256px、300KB まで） |
| POST `icon/remove/`（要ログイン） | `{}` | `{}` |
| POST `oauth/start/` | `{provider, returnPath, link?}` | `{url}`。画面をこの URL に移動させる。連携の追加では `link: true` |
| POST `logout/` | `{all?}` | `{}`。`all: true` で全端末 |
| GET `sessions/`（要ログイン） | — | `{sessions: [{id, kind, userAgent, createdAt, expiresAt, lastPosted, current}], limit}`。`limit` は同時セッション数の上限 |
| POST `sessions/revoke/`（要ログイン） | `{id}` | `{revoked}` |
| GET `client-tokens/`（要ログイン） | — | `{tokens: [{id, state, createdAt, expiresAt, usedAt, userAgent}], limit, perUserAgentLimit}`。`state` は `unused`・`linked`・`expired`・`revoked`。使えなくなったトークンも、期限から7日間は返す |
| POST `client-tokens/`（要ログイン） | `{turnstileToken}` | `{id, token, expiresAt}`。`token` は一度だけ返す。専ブラのメール欄には `!#` を付けて入れる |
| POST `client-tokens/revoke/`（要ログイン） | `{id}` | `{revoked}` |
| GET `identities/`（要ログイン） | — | `{identities: [{id, provider, username, createdAt}]}` |
| POST `identities/unlink/`（要ログイン） | `{id}` | `{}` |

`account` は `{authenticated, registered, username?, needsUsername, hasEmail, method, lv, staff?}`。`staff` は管理の権限を1つでも持つときだけ `true`（表示用で、認可には使わない）。`needsUsername` が `true` なら `username/` で決めてもらう。

アイコンは PHOEBE D1 の `account_icons` に名前、R2 の `icons/<名前>.png` に画像を置き、`/auth/icon/<名前>/` で公開する。名前は変更のたびに作り直すランダムな値で、内部アカウント ID とは関係しない。前の画像は消すが、画像の URL は長くキャッシュされるので、すでに受け取った相手には残る。

`device` は `{os, cores, ram, screen, dpr, colorDepth, webgl, fonts, touch, arch}`。`os` は `navigator.userAgent`、`screen` は `1920x1080` の形、`arch` は `navigator.platform`。取得できない項目は省く。
**OAuth を選んだ利用者からは端末情報を取得しない。** 取得の処理は Client-ID かメールの登録を選んだ後に動かす。

Misskey は OAuth 2.0（認可コードと PKCE）を使う。MiAuth は、攻撃者が始めた認証を他人に承認させ、その結果を攻撃者が受け取れるので使わない。

OAuth は `/auth/oauth/<provider>/callback/` に戻り、`returnPath` へリダイレクトする。URL の `#` の後に、成功なら `auth=ok`（候補があれば `&username=...`）、失敗なら `auth_error=<コード>` を付ける。

メールの登録とログインは、メールアドレスが登録済みかどうかや、ID との組み合わせが正しいかどうかによらず `{handle}` を返す。画面には「入力が正しければメールが届く」と出す。

## 管理操作の監査

管理操作の前に `AdminAuditService.authorize(deps).run(Input(context, role, board, operation, targetType, targetId, details))` を呼ぶ。
対象の板でその権限を持つときだけ `true` を返し、行使した権限の写しと一緒に `admin_audits` に記録する。`false` か `Future` の失敗なら操作を行わない。
`deps` は `AuditLogRepository.add(env)`、ID の生成、現在時刻で組み立てる。管理画面は `service/auth/AdminAccess` から呼ぶ。操作と権限の対応は `AdminOperation`、使い方は [admin.md](admin.md)。

## 記録

| 表 | 内容 |
| --- | --- |
| `session_logs` | `issued`（認証の成功。`auth_method` に認証手段）、`revoked`、`limit_exceeded`、`email_requested` |
| `client_token_logs` | 専ブラトークンの引換の成否 |
| `account_logs` | `AccountEvent` の値。作成、認証手段の変更、端末の紐づけ、専ブラトークンの発行と失効、Lv の変更 |
| `auth_failed_logs` | 認証の失敗。アカウントを特定できなくても記録する |
| `mail_send_logs` | メール送信の成否。宛先は鍵付きハッシュ |

確認コード、トークン、Cookie の平文は残さない。登録済みのメールアドレスでの要求と、一致しないログインは記録するが、応答の違いから登録の有無が分からないように、失敗の制限には数えない。記録すると制限が延びるので、試行制限による拒否は記録しない。期限切れは `issued` の時刻から分かるので、記録しない。

## 仮決定

仕様が決まっていなかったので、次のように決めた。変えるときは括弧内のコードを直す。

| 項目 | 決めた内容 |
| --- | --- |
| セッションの User-Agent の上限 | 専用の列が無いので、トークンと同じ `client_token_per_ua_limit` を使う |
| Web の User-Agent 一致 | Client-ID だけでなく、メールと OAuth の Web セッションにも適用する。ブラウザの更新のたびにログインが要る（`SessionPolicy.check`） |
| 認証直後の Lv | Client-ID・メール・信頼済みでない OAuth は3、信頼済み OAuth は10。現在の Lv より低ければ変えない（`AuthTrust`） |
| 信頼済みの条件 | `oauth_providers.trust_level` が10。Google は10、Misskey の各ホストは3で自動登録する。変えるときは行を更新する |
| 信頼済みでない OAuth | 新規登録には、先に Client-ID 認証を求める（`device_verification_required`）。OAuth の経路では、どのプロバイダでも端末情報を受け取らない |
| 端末情報 | Client-ID 認証とメールでの登録に必須。旧実装の照合規則と識別子を使う。iOS の機種表とエッジ防御（ASN・TLS）は使わない |
| 多くのアカウントを持つ端末 | 6件目から `device_shared` を記録するだけで、拒否しない |
| 試行制限（1時間、IPv4 は1件・IPv6 は /64） | 失敗20回、Client-ID 認証10回、確認メール10回、未認証セッション10回、トークンの引換の失敗10回（`AuthRatePolicy`） |
| 確認コード | 数字8桁、10分、5回まで。同じアカウントか宛先に1分1通・1時間5通・24時間10通（`OneTimeCode`） |
| ログインの確認コード | `email_verifications.purpose` に「ログイン」が無いので、`register` として保存する。スキーマは変えていない |
| 登録中のユーザー名 | 保存する列が無いので、暗号化した `handle` に入れて利用者に預ける。先に確認を終えた人のものになる |
| ユーザー名 | 小文字の英数字と `_` の3～16文字。予約語と板名は使えない |
| メールアドレスの変更 | 変更前のアドレスに知らせる。変更前のアドレスの承認は求めない |
| 停止中のアカウント | セッションは残し、ログアウト以外の操作を拒否する |
| 使えなくなった専ブラトークンの保存 | 本人が状態を確かめられるように、期限から7日間 Account DO に残す（`AccountV2DurableObject.tokenRetention`）。[bd/PHOEBE.md](bd/PHOEBE.md) の A-32 は期限切れをすぐ消す想定だった |

## 残っている課題

- **判断が必要:** 同じ Google アカウントを、連携、解除、別のアカウントへの連携と使い回すと、Lv10 のアカウントをいくつも作れる。「解除で Lv を下げない」と「信頼済み OAuth は Lv10」の両方を満たした結果なので、解除した外部アカウントの再利用を制限するかを決める。
- **判断が必要:** ユーザー名とメールアドレスを知る人が、ログインの確認コードを繰り返し要求すると、送信回数の上限に達し、本人が最長24時間ログインできなくなる（毎回 Turnstile が要る）。上限を緩めると、迷惑メールに使われやすくなる。

- `auth_failed_logs`・`session_logs`・`client_token_logs` の `(ip, created_at)` と、`accounts(devices_id)`・`oauth_identities(accounts_id)`・`email_verifications` にインデックスが無く、認証のたびに表を走査する。本番の前に、[bd/PHOEBE.md](bd/PHOEBE.md) の所見に沿って追加する。
- 接続元ごとの回数は記録を数える方式なので、同時に届いた要求はわずかに上限を超える（#78 が求める原子的な計数ではない）。確認コードの試行回数、送信回数、トークンの引換は原子的に制限する。
- 登録を途中でやめた未認証のアカウントと、古い監査ログを消す定期処理が無い。
- 使い捨てメールのドメインの拒否、アカウントの復旧・退会は実装していない。
- Google、Misskey、Turnstile の実サービスと、実際の専ブラでは確認していない。
