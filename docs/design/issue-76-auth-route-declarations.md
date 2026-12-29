詳細設計書：認証 API の宣言的ルーティング（`@route`）への移行

- 設計者：Claude（夜間タスク）
- 関連Issue：#76（本 Issue）、#9、#73、#72、#77、#78、PR #112
- 関連する機能要件・外部設計：Issue #76 の Scope / Requirements、`docs/auth-integration.md`

> **実装前の確認が必要です（7.3 Q1）**：レビュー中の PR #112（`feature/phoebe`）は `handler/auth/` を全削除し、`app/server.ts` の認証 API の登録も削除しています。本設計は現在の `develop`（`7cb4adc`）が対象です。

# 1. 仕様・既存実装

1.1 仕様

- 機能概要：手書きの振り分け（`app/server.ts` の 3 行と `AuthHandler.handle`）で処理している認証 API の 19 件を、`@route` と hx4s の生成ルートに移す。ハンドラは責務ごとに分ける。
- 入出力：URL、メソッド、要求の形式（`application/x-www-form-urlencoded`）、応答の JSON・状態・ヘッダー・Cookie は変えない。
- 業務ルール：変更しない。`service/`・`domain/`・`repository/`・`durable/` は触らない。
- 制約事項：新しいルーティング DSL を作らない。依存を追加しない。hx4s は変えない。
- 対象範囲：`handler/auth/`、`Main.scala` の `authApi` export、`app/server.ts`、`PublicRoutes`（末尾スラッシュの互換と、一致しない認証 POST の受け皿）、認証 API を呼ぶ island の URL、関連テストと文書。

1.2 既存実装

- 関連：
  - `app/server.ts`：`app.get("/auth/session/")`、`app.get("/auth/google/callback/")`、`app.post("/auth/*")` が `authApi` を呼ぶ。
  - `handler/auth/AuthHandler`：拒否理由（`AuthApiError`）、HTTP 共通処理、画面 4 件（`@route` 済み）、`handle`（パスとメソッドの分岐）、各 API の本体。
  - `handler/auth/AccountMailHandler`、`GoogleHandler`：`AuthHandler` の共通処理を import して使う。
- 現状の挙動（維持する対象）：
  - `handle` は、認証が無効なら HTML の 404。GET は `/auth/session` と `/auth/google/callback` だけ。それ以外は「POST か（405）→ Origin 完全一致（403）→ Content-Type（400）→ 本文の解析（400）→ パス分岐（不明は 404 JSON）」の順。
  - `app.post("/auth/*")` は末尾スラッシュの有無を区別しない。**ブラウザの island はスラッシュ無し**（例 `/auth/login`）、統合テストはスラッシュ付きで呼ぶ。
  - `GET /auth/session` は `appendTrailingSlash` が 301 でスラッシュ付きにする。
  - Hono は HEAD を GET の経路で処理するが、`request.method` は `HEAD` のままなので、`HEAD /auth/session/`・`/auth/google/callback/` は 405。
- 生成ルートの制約（honox 0.1.64 と固定版の hx4s で確認）：
  - `auth/login/index` は `POST /auth/login/` だけ、`auth/login` は `POST /auth/login` だけを登録する。一致しない形は `publicHandler` に落ちて 404。
  - 同じ URL になる 2 ファイル（`auth/login` と `auth/login/index`）は、hx4s の codegen が重複としてエラーにする。
  - 同じ `filePath` の GET と POST は 1 ファイルにまとまるので、画面と API は共存できる。
- 再利用する処理：`AccountMailHandler`、`GoogleHandler` の本体、service 層すべて。
- 削除する処理：`AuthHandler.handle`、`Main.authApi`、`app/server.ts` の認証 API の 3 行と `authApi` の import、手書きの型宣言 `app/scalajs-server.d.ts` の `authApi`。
- 既存機能への影響：`bbs/src/test/.../handler/auth/` は、`AuthHandler.handle` に加えて `safeReturn`・`keys`・`hashing`・`withdrawal` も参照している（`AuthHandlerSuite`、`AccountUpgradeSuite`、`AccountWithdrawSuite`、`AuthCapSuite`、`AuthSignInTestKit`）。参照先を 3.1 の移動先に直し、`AuthSignInTestKit.send` にはパスから入口を選ぶテスト用の対応表を置く。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

該当なし（ストレージの読み書きは変えない）。

2.2 データ型

該当なし（既存の型のみ）。

2.3 インターフェース

該当なし（Repository・DO の RPC は変えない）。

2.4 データ整合性

該当なし（処理の順序と呼び出す service は現状のまま）。

# 3. 内部関数インターフェース

3.1 責務分割

すべて `bbs` の `handler/auth/`。依存先は `service/`・`repository/`・`views/` で、現状から増えない。

| オブジェクト | 責務 | `@route`（`filePath`、メソッド） | export 名 |
| --- | --- | --- | --- |
| `AuthHttp`（新規） | 拒否理由、応答・Cookie・ヘッダー、GET/POST の共通の前処理、セッション確認 | なし | なし |
| `AuthChecks`（新規） | Turnstile・端末申告・エッジ防御・keyIp・鍵・利用可能な ID | なし | なし |
| `AuthPageHandler`（新規） | 画面の SSR | `auth/index`、`auth/account/index`、`auth/email/verify/index`、`auth/reset/index`（GET） | 現行の 4 名を維持 |
| `RegistrationHandler`（新規） | 認証・登録・ログイン | `auth/verify/index`、`auth/register/index`、`auth/login/index`（POST） | `authVerifyApi`、`authRegisterApi`、`authLoginApi` |
| `SessionHandler`（新規） | 表示用セッション、ログアウト、同意、退会 | `auth/session/index`（GET）、`auth/logout/index`、`auth/agree/index`、`auth/account/index`（POST） | `authSessionApi`、`authLogoutApi`、`authAgreeApi`、`authWithdrawApi` |
| `TokenHandler`（新規） | 専ブラ用キー | `auth/token/issue/index`、`auth/token/revoke/index`（POST） | `authTokenIssueApi`、`authTokenRevokeApi` |
| `CapHandler`（新規） | キャップ | `auth/cap/issue/index`、`auth/cap/revoke/index`、`auth/cap/reissue/index`（POST） | `authCapIssueApi`、`authCapRevokeApi`、`authCapReissueApi` |
| `AccountMailHandler`（既存） | メールとパスワード | `auth/email/index`、`auth/email/verify/index`、`auth/password/index`、`auth/reset/request/index`、`auth/reset/index`（POST） | `authEmailApi`、`authEmailVerifyApi`、`authPasswordApi`、`authResetRequestApi`、`authResetApi` |
| `GoogleHandler`（既存） | Google ログイン | `auth/google/start/index`（POST）、`auth/google/callback/index`（GET） | `authGoogleStartApi`、`authGoogleCallbackApi` |

API は GET 2 件と POST 17 件の計 19 件。`AuthHandler` は分割後に残るものが無いので削除する。

`AuthHandler` の関数の移動先：

| 移動先 | 関数 |
| --- | --- |
| `AuthHttp` | `AuthApiError`、`Refused`、`now`、`header`、`json`、`secure`、`message`、`reason`、`failure`、`notFound`、`origin`、`safeReturn`、`fields`、`claims`、`signed`、`current`、`managed` |
| `AuthChecks` | `keyIp`、`device`、`edge`、`human`、`available`、`keys`、`hashing` |
| `AuthPageHandler` | `notice`、`page`、`tokenPage`、`account` |
| `RegistrationHandler` | `signedIn`、`verify`、`register`、`login`、`pause` |
| `SessionHandler` | `logout`、`withdraw`、`withdrawal`（`GoogleHandler` も使うので `private[auth]`） |
| `TokenHandler` | `issueToken` |
| `CapHandler` | `capIssuing`、`cap`（操作ごとの 3 関数に分ける） |

`secure` は `PublicRoutes`（`handler` パッケージ）も使うので `private[handler]` にする。

#112 との対応（暫定。作り直し後の API がまだ無いので、実装の承認前に更新する）：

| API（件数） | 扱い | 根拠 |
| --- | --- | --- |
| `cap/issue`・`cap/revoke`・`cap/reissue`（3） | 廃止予定。#112 の後に作り直す対象へ含めない | [#112 の廃止方針](https://github.com/MontereyLangit/3ch/pull/112#issuecomment-8006934981)（キャップは公開投稿機能で代替し、★表示にする） |
| `token/issue`・`token/revoke`（2） | 置き換え予定。形は未定 | #77（使い捨てトークンとセッション）、回数制限は #78 |
| `session`、`logout`、`agree`、`account`、`verify`、`register`、`login`（7） | 未定 | #112 はハンドラと登録を削除する。作り直しの API は未定義 |
| `email`、`email/verify`、`password`、`reset/request`、`reset`（5） | 未定 | 同上 |
| `google/start`、`google/callback`（2） | 未定 | 同上 |

本書の 3.1 の表は現在の `develop` の 19 件の一覧で、作り直し後の対象を確定するものではない。

API ごとの前提条件（現状のまま移す）：

| API | セッション | 同意の版の確認 | その他 |
| --- | --- | --- | --- |
| `session` | `current`（専ブラ結合も可）。`Refused` は `null` | なし | |
| `logout` | `current`（専ブラ結合も可） | なし | 失敗しても Cookie を消す |
| `agree` | `managed` | 本文の `agreement` が現行版 | |
| `token/issue` | `managed` | あり | |
| `token/revoke` | `managed` | **なし** | `id` の形式 |
| `cap/*` | `managed` | あり | `revoke`・`reissue` は `id` の形式 |
| `account`（退会） | `managed` | なし | `action=delete`、種別ごとの本人確認 |
| `email`、`password` | `managed` | なし | ID・パスワードのアカウントのみ |
| `email/verify` | `managed` は任意（同じアカウントなら Cookie を再発行） | なし | リンクのトークン |
| `verify`、`register`、`login`、`reset*`、`google/*` | 現状の各関数のまま | 現状のまま | |

3.2 データ型

```scala
/** 前処理を通った認証 API の POST 要求 */
private[auth] final case class AuthPost(
    request: Request,
    env: WorkerEnv,
    config: AuthSettings,
    repository: AccountRepository,
    form: Map[String, String],
    time: Double
)
```

`AuthApiError` と `Refused` は定義を変えずに `AuthHttp` 側へ移す。

3.3 インターフェース

```scala
object AuthHttp {
  /**
    * 認証が有効なら POST の前処理をして run を呼ぶ
    *
    * 無効なら HTML の 404。Origin の完全一致、Content-Type、本文の解析の順に確かめ、失敗は JSON の応答にする
    */
  private[auth] def post(c: HonoContextFacade)(run: AuthPost => Future[Response]): js.Promise[Response]

  /** 認証が有効なら run を呼ぶ。GET 以外（HEAD を含む）は 405 */
  private[auth] def get(c: HonoContextFacade)(
      run: (Request, WorkerEnv, AuthSettings, AccountRepository, Double) => Future[Response]
  ): js.Promise[Response]
}
```

入口はエンドポイントの名前にする。例：

```scala
object RegistrationHandler {
  /** ID とパスワードでログインする */
  @route("auth/login/index", "POST")
  @JSExportTopLevel("authLoginApi", "server")
  def login(c: HonoContextFacade): js.Promise[Response] = AuthHttp.post(c)(signIn)

  private def signIn(input: AuthPost): Future[Response]
}
```

一致しない認証 POST の受け皿と、末尾スラッシュの互換（`PublicRoutes`）。生成ルートに一致しなかった要求だけがここに届く。

```scala
/** 生成ルートに一致しなかった要求の扱い */
private[handler] enum UnmatchedAuth {
  case Redirect(location: String)
  case Validate
  case NotAuth
}

/** スラッシュ無しで受け付けている認証 POST のパス。認証 API の `@route` の POST と一致させる（テストで照合） */
private[handler] val AuthPostAliases: Set[String]

private[handler] def unmatchedAuth(method: String, path: String, search: String, enabled: Boolean): UnmatchedAuth
```

| 条件（上から順） | 結果 |
| --- | --- |
| POST でない、または `path` が `/auth` でも `/auth/` 始まりでもない | `NotAuth`（現状の振り分けを続ける） |
| 認証が有効で、`path` が `AuthPostAliases` にある | `Redirect(path + "/" + search)`（相対、308） |
| それ以外 | `Validate`：`AuthHttp.post` の前処理を通し、すべて通れば 404 JSON `auth:not-found` |

`AuthPostAliases` は 3.1 の POST 17 件の固定の一覧で、エンドポイントの振り分けには使わない。308 には認証 API と同じヘッダー（`secure`）を付ける。`/auth/session`・`/auth/google/callback` への POST は一覧に無いので、スラッシュの有無によらず `Validate` になる。

3.4 関数の組み合わせ

検証の順序（現状の `handle` と同じ）：

1. 認証が無効 → HTML の 404
2. `Origin` の完全一致 → 不一致は 403
3. `Content-Type` が `application/x-www-form-urlencoded` を含む → 違えば 400
4. 本文の解析 → 不正な `%` は 400
5. `run`（受け皿では 404 JSON）

`PublicRoutes` は `HonoContextFacade` を持たないので、本体は `(Request, WorkerEnv)` を受け、`post(c)` はそれを呼ぶ。

```scala
def post(c)(run) = postRequest(c.request, c.env)(run)

def postRequest(request, env)(run) = AuthEnv.settings(env) match {
  case None         => js.Promise.resolve(notFound(request))
  case Some(config) => Future.unit.flatMap { _ =>
      checkOrigin(request); checkContentType(request)
      fields(request).flatMap(form => run(AuthPost(request, env, config, new AccountRepository(env), form, now)))
    }.recover { case error => failure(error) }.toJSPromise
}

// 受け皿。PublicRoutes（auth の外）にはこの入口だけを公開し、拒否はここで作る
private[handler] def unmatchedPost(request: Request, env: WorkerEnv): js.Promise[Response] =
  postRequest(request, env)(_ => Future.failed(Refused(AuthApiError.NotFound)))
```

`postRequest`・`AuthPost`・`Refused`・`AuthApiError` は `private[auth]` のままにする。

時刻は現状どおり要求ごとに 1 回読む。API ごとの確認は 3.1 の表のとおり各ハンドラに移す。

3.5 業務ロジック

- 判定条件・バリデーション・状態遷移は変えない。
- `logout` は失敗しても Cookie を消す処理（自前の `recover`）を保つ。
- `session` は `Refused` を `null` の JSON にする処理を保つ。
- island の URL はスラッシュ付きに変える（`/auth/session` は 301 が無くなり、POST は 308 を通らない）。`AccountNavIsland` などの画面へのリンクは対象外。
- 308 は、配信前に開いたままのタブの island と、スラッシュ無しで呼ぶ既存の利用のためのもの。リダイレクトに追従できず契約を保てない利用者が見つかった場合は、308 の代わりに直接の別名登録を使う。

# 4. UI・画面項目

4.1 UI

該当なし（画面は変えない）。

4.2 画面項目

該当なし。

4.3 イベント・操作

フォーム送信と `fetch` の送り先がスラッシュ付きになるだけで、操作と画面の反映は変えない。

4.4 画面状態

該当なし（変えない）。

# 5. 異常系

| ケース | 現状 | 移行後 |
| --- | --- | --- |
| 認証が無効で 19 件・未知のパスを呼ぶ | HTML の 404 | 同じ（POST はスラッシュ無しでも 308 にしない） |
| POST の Origin 不一致 / Content-Type 違い / 不正な `%` | 403 / 400 / 400（JSON） | 同じ（登録済みのスラッシュ無しは 308 の後） |
| `/auth/` 配下の未知のパス（`/auth`、`/auth/` を含む）への正しい POST | 404 JSON `auth:not-found` | 同じ。308 にしない |
| GET 専用の `session`・`callback` への POST | 上の 2 行と同じ順で確認し、404 JSON | 同じ |
| HEAD で `session`・`callback` | 405 | 同じ。`callback` は HEAD で OAuth の処理を実行しない |
| POST の API を GET で呼ぶ | 公開側の 404（スラッシュ無しは先に 301） | 同じ |
| Google の設定なしで `google/start` | 404 JSON | 同じ |

唯一の差は、認証が有効な状態で登録済みの POST 17 件をスラッシュ無しで呼ぶと、検証の前に 308 が返ること（手動でリダイレクトを扱う利用者には見える）。

利用者への通知・データへの影響・復旧方法は現状と同じ（状態を書く処理は変えない）。

# 6. 非機能要件

- セキュリティ：Origin の完全一致、Content-Type、管理用セッション（`managed`）、同意確認、`Cache-Control: private, no-store` などを保つ。共通の前処理を通さない POST の入口を作らない。308 の送り先は `/auth/` で始まる相対パスに限る。
- 互換性：公開 URL とスラッシュの有無の両方を受け付ける。OAuth のリダイレクト URI（`/auth/google/callback/`）は変えない。
- 性能：スラッシュ無しの POST だけ 1 往復増える。
- 保守性：パスの文字列分岐が無くなり、経路は宣言で追える。
- 可用性、アクセシビリティ、運用・監視、コスト：該当なし（変化なし）。

# 7. その他

7.1 テスト観点

- 正常系：19 件がスラッシュ付きで現状と同じ応答を返す（workerd 統合テスト）。
- 配線：19 件すべてについて、生成ルートのファイル → メソッド → export 名の組を 3.1 の表と比べる（`cap/revoke` と `cap/reissue` の取り違えなどは、テスト用の対応表を使う Scala テストでは見つからない）。
- 前提条件（表駆動）：セッション無しは 401。専ブラ結合のセッションは `managed` の API で拒否し、`logout` では受け付ける。同意の版が古いと `token/issue`・`cap/*` は拒否し、`token/revoke` は通る。
- 互換（実 workerd）：登録済みのスラッシュ無しの POST を、手動（現在の統合テストの `redirect: 'manual'`）と追従の両方で確かめる。308 の `Location`、追従後のクエリ・メソッド・本文・Origin・Cookie が保たれること。認証が無効なら 308 にしない。
- 受け皿（実 workerd）：未知のパスと `session`・`callback` への POST を、スラッシュ有り・無しの両方で呼ぶ。認証無効、Origin 不一致、Content-Type 違い、不正なフォーム、正しい要求のそれぞれで、状態・本文・Content-Type・キャッシュ系ヘッダー・`Set-Cookie` が無いことを確かめる。
- 一覧の照合：生成ルートの POST export を列挙し、各パスのスラッシュ無しが 308 になること。`AuthPostAliases` が 3.1 の 17 件と一致すること（過不足の両方を検出）。
- 互換（メール未設定）：作り直し後も残るメール関連の経路は、送信先が無ければ 503 のまま（`docs/auth-integration.md`。現状の対象は `email`・`email/verify`・`reset/request`・`reset`。`password` はメール無しで使える）。
- 異常系：5 章の表の各行。特に 17 件の POST すべてで、Origin 不一致が 403（表駆動）。HEAD の `callback` で OAuth の副作用（外部呼び出し、Cookie、アカウント作成）が無いこと。
- 境界値：`/auth`、`/auth/`、`/auth/login//`、HEAD、PUT。
- 共存：`auth/account`・`auth/email/verify`・`auth/reset` の GET（画面）と POST（API）。
- 既存機能への影響：island のテストの URL、`generated-app.test.js`、`bbs` の認証テスト。テストは `req.raw` と `env` を持つ最小の context を作って入口を呼ぶ。
- 不変条件・状態遷移・データ整合性・並行実行：該当なし（service 以下を変えない。既存テストで確認）。

7.2 設計上の判断

- ファイル名は `index`（スラッシュ付きを正とする）：既存の画面・`appendTrailingSlash`・OAuth のリダイレクト URI・統合テストと揃う。代案は 7.3 Q2。
- 互換の 308 は `PublicRoutes`（Scala）に置く：手書きの TypeScript に分岐を足さない。対象は登録済みの POST 17 件の固定の一覧に限り、生成ルートとの一致をテストで確かめる。
- Reader による DI は入れない：経路の移行で、ユースケースの作り直しではない。依存の受け渡しを変えるとレビューの差分が混ざる（AGENTS.md は新規・再設計が対象）。
- 認証の共通処理は `AuthHttp`（HTTP）と `AuthChecks`（検証・鍵）に分ける：`AuthHandler` に残すと、全ハンドラが画面側のオブジェクトに依存する。
- ドキュメント：`AGENTS.md` 4 章の「Authentication API dispatch is handled in app/server.ts and AuthHandler (#76)」と、`docs/auth-integration.md` を更新する。

7.3 未決事項・確認事項

Q1〜Q4 は 2026-12-29 の設計レビュー（[PR #143](https://github.com/MontereyLangit/3ch/pull/143#issuecomment-8162658944)）の暫定判断を反映しています。

**Q1. PR #112 との順序**：(a) #112 と認証 API の作り直しを待ち、本書の方式を当てる。実装の承認前に、19 件の「維持・置き換え・廃止」の対応表（3.1）を確定し、承認されたスコープ変更へのリンクを付ける。**現時点では作り直し後の API が無いため、未定の行が残っています。**

**Q2. スラッシュ無しの POST**：(a) スラッシュ付きで登録し、island もスラッシュ付きにする。308 は登録済みの POST の別名に限る（3.3）。

**Q3. 一致しない認証 POST**：(b) 生成ルートの後ろに受け皿を 1 つ残し、`AuthHttp` の同じ検証と失敗応答を通す。エンドポイントの振り分け表は持たない。

**Q4. ハンドラの分け方**：3.1 の案のまま。`AuthHttp`・`AuthChecks` を共有して、Cookie・キャッシュ・セッション・エラーの挙動を揃える。

7.4 特記事項

- #77・#78 は専ブラ認証と回数制限を作り直す予定で、`token/*` の経路は変わる可能性があります。本設計は現行の API だけを扱います。
- 実装は、#112 の後に 3.1 の対応表を確定し、`design-approved` が付いてから始めます。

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

AI レビュー（セルフレビューと別エージェント、2026-12-29）。高の指摘はなし。

| 重要度 | 指摘 | 対応 |
| --- | --- | --- |
| 中 | `token/*` の全体に同意確認があるように読める（実際は `token/revoke` に無い） | 3.1 に API ごとの前提条件の表を追加 |
| 中 | 前提条件を確かめるテスト観点が無い | 7.1 に表駆動の観点を追加 |
| 低 | `secure` は `private[auth]` なので `PublicRoutes` から呼べない | `private[handler]` と明記 |
| 低 | `app/scalajs-server.d.ts` の `authApi` が削除対象に無い | 1.2 に追加 |
| 低 | 関数の移動先と、テストが参照する関数が不足 | 3.1 と 1.2 に追記 |
| 低 | 経路と export の取り違えを検出するテストが無い | 7.1 に配線の観点を追加 |

設計レビュー（2026-12-29、`04292b20a3`、保留）。

| 指摘 | 対応 |
| --- | --- |
| 未知の POST を HTML の 404 にすると、現状の契約（403・400・404 JSON）が変わる | 受け皿を追加（3.3、3.4、5、7.3 Q3） |
| `/auth/` 全体の 308 は未知の POST も検証前に転送する | 登録済みの POST の別名に限定（3.3、7.3 Q2） |
| 19 件の維持・置き換え・廃止の対応が必要 | 暫定の対応表を追加（3.1）。未定の行は #112 の後に確定 |
| workerd テストの観点 | 7.1 に追加 |

設計再レビュー（2026-12-30、`ad061a81a8`、API の作り直し待ちで保留）。

| 指摘 | 対応 |
| --- | --- |
| `PublicRoutes` に `private[auth]` の型を触らせない | `AuthHttp.unmatchedPost` だけを `private[handler]` で公開（3.4） |
| メール未設定の 503 を互換テストに含める | 7.1 に追加 |
| 置き換え後の API が決まったら、元のメソッド・パスごとに後継か廃止、要求項目・認可・失敗応答を対応付け、別名と export の一覧を作り直す | 作り直し後に対応（Q1 の残り） |
