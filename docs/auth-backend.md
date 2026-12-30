# 認証・アカウントのバックエンド

`service/auth/` の使い方と、実装時の仮決定をまとめる。ストレージの設計は [bd/PHOEBE.md](bd/PHOEBE.md)、依存の渡し方は [reader-di.md](reader-di.md)。
[auth-integration.md](auth-integration.md) は削除済みの旧実装の文書で、ここの内容が優先する。

## 有効化

`AUTH_SECRET`（32文字以上の secret）が無い環境では、`AuthDependencies.from(env)` が `None` を返し、認証を使えない。
値を変えると、発行済みの Cookie と専ブラトークンがすべて無効になる。

## bbs.cgi からの呼び出し

依存は `AuthDependencies.from(env)` で組み立てる。返るのは `Option[AuthDependencies]` で、投稿には `posting` と `clientTokens`、`sessions` を使う。

```scala
import io._3ch.bbs.AuthDependencies
import io._3ch.bbs.handler.auth.SessionCookie
import io._3ch.bbs.service.auth.{ClientTokenService, PostingAuthenticationService, SessionService}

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
| `ConfirmToken(profile)` | トークンは未使用で有効 | 投稿確認画面を出す。確認の後の要求で `ClientTokenService.redeem` を呼ぶ |
| `TokenRejected(reason)` | トークンが使えない | 投稿を拒否する。Cookie や未認証の投稿に切り替えない |
| `Anonymous(reason)` | 有効なセッションもトークンも無い | Web 版と認証必須の板では認証を求める。認証不要の板の専ブラには投稿確認画面を出し、確認の後に `issueAnonymous` を呼ぶ |

投稿確認の後に使う処理は次の2つ。どちらも成功すると `SessionService.Issued(context, credential)` を返すので、投稿の続きには `context` をそのまま使える。

| 処理 | 入力 | 戻り値 |
| --- | --- | --- |
| `ClientTokenService.redeem(auth.clientTokens)` | `Attempt(token, client)` | `Either[ClientTokenRejection, SessionService.Issued]` |
| `PostingAuthenticationService.issueAnonymous(auth.posting)` | `client` | `Either[AuthRejection, SessionService.Issued]` |

- 応答には `SessionCookie.issue(request.url, issued.credential.value, issued.context.session.expiresAt, now)` を `Set-Cookie` として付ける。
  HTTPS か開発用のホスト（`localhost`・`127.0.0.1`）でなければ `None` になる。引換でトークンは使用済みになるので、**引き換える前に** `None` にならないことを確かめる。
- `authenticate` は `ConfirmToken` を返してもトークンを使用済みにしない。確認画面にトークンを埋め込む場合も、確認の後にもう一度同じ手順で検証する。
- 引換済みのトークンがメール欄に残っていても、その引換で発行した Cookie が一緒に届けば `Active` になる。
- `issueAnonymous` は、板が認証不要か、専ブラかを確かめない。投稿側で確かめてから呼ぶ。
- トークンの利用は `client_token_logs` に記録する。投稿側で記録する必要はない。
- 投稿が成立したら `SessionService.renew(auth.sessions).run(context)` を呼ぶ。`Some(期限)` が返ったら、受け取った Cookie と同じ値で `SessionCookie.issue` をやり直す。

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
| Cookie | `WrtAgreementKey`。`HttpOnly; SameSite=Lax; Path=/`、HTTPS では `Secure` |
| 値 | 内部アカウント ID を AES-GCM で暗号化した59文字。DO には SHA-256 のハッシュだけを保存する。改竄した値は DO を呼ばずに拒否する |
| 期限 | 最後の利用から Web は30日、専ブラは90日。未使用のトークンは発行から24時間 |
| 上限 | セッションは `accounts.session_limit`（既定5）、トークンは `client_token_limit`（既定5）。同じ User-Agent は、どちらも `client_token_per_ua_limit`（既定2） |
| 上限を超えたとき | 古いものから失効させる。同じ User-Agent のトークンは、引換の古い順 |
| User-Agent | Web のセッションは、発行時と完全に一致しなければ拒否する。専ブラには適用しない |
| 失効 | セッションとトークンは一緒に失効する。全セッションの失効では、未使用のトークンも失効させる |
| トークンの発行 | 認証済みの有効なアカウントだけ。24時間に10件まで |
