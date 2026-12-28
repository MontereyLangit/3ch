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
- 対象範囲：`handler/auth/`、`Main.scala` の `authApi` export、`app/server.ts`、`PublicRoutes`（末尾スラッシュの互換のみ）、認証 API を呼ぶ island の URL、関連テストと文書。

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

末尾スラッシュの互換（`PublicRoutes`）：

```scala
/** スラッシュの無い認証 API への POST を、本文を保つ 308 でスラッシュ付きへ送る先を返す */
private[handler] def authSlashLocation(method: String, path: String, search: String): Option[String]
```

条件は `method == "POST"`、`path` が `/auth/` で始まり `/` で終わらないこと。戻り値は `path + "/" + search`（相対）。`PublicRoutes.fetch` は認証が有効なときだけ使い、308 にする。応答には認証 API と同じヘッダー（`secure`）を付ける。

3.4 関数の組み合わせ

```scala
def post(c)(run) = AuthEnv.settings(c.env) match {
  case None         => js.Promise.resolve(notFound(c.request))
  case Some(config) => Future.unit.flatMap { _ =>
      // Origin 不一致は 403、Content-Type 違いは 400
      fields(c.request).flatMap(form => run(AuthPost(c.request, c.env, config, new AccountRepository(c.env), form, now)))
    }.recover { case error => failure(error) }.toJSPromise
}
```

時刻は現状どおり要求ごとに 1 回読む。API ごとの確認は 3.1 の表のとおり各ハンドラに移す。

3.5 業務ロジック

- 判定条件・バリデーション・状態遷移は変えない。
- `logout` は失敗しても Cookie を消す処理（自前の `recover`）を保つ。
- `session` は `Refused` を `null` の JSON にする処理を保つ。
- island の URL はスラッシュ付きに変える（`/auth/session` は 301 が無くなり、POST は 308 を通らない）。`AccountNavIsland` などの画面へのリンクは対象外。
- 308 は、配信前に開いたままのタブの island と、スラッシュ無しで呼ぶ既存の利用のためのもの。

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
| 認証が無効で 19 件を呼ぶ | HTML の 404 | 同じ（POST はスラッシュ無しでも 308 にせず 404） |
| POST の Origin 不一致 / Content-Type 違い / 不正な `%` | 403 / 400 / 400（JSON） | 同じ（スラッシュ無しは 308 の後） |
| HEAD で `session`・`callback` | 405 | 同じ。`callback` は HEAD で OAuth の処理を実行しない |
| POST の API を GET で呼ぶ | 公開側の 404（スラッシュ無しは先に 301） | 同じ |
| `/auth/` 配下の未知のパス（`/auth`、`/auth/`、`session`・`callback` への POST を含む） | 確認後に 404 JSON `auth:not-found`（Origin 不一致は 403） | **公開側の HTML 404**（7.3 Q3） |
| Google の設定なしで `google/start` | 404 JSON | 同じ |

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
- 互換：スラッシュ無しの POST が 308 になり、追従すると本文・Cookie・Origin が保たれて成功する。クエリが残る。認証が無効なら 308 にしない。
- 異常系：5 章の表の各行。特に 17 件の POST すべてで、Origin 不一致が 403（表駆動）。
- 境界値：`/auth`、`/auth/`、`/auth/login//`、HEAD、PUT。
- 共存：`auth/account`・`auth/email/verify`・`auth/reset` の GET（画面）と POST（API）。
- 既存機能への影響：island のテストの URL、`generated-app.test.js`、`bbs` の認証テスト。テストは `req.raw` と `env` を持つ最小の context を作って入口を呼ぶ。
- 不変条件・状態遷移・データ整合性・並行実行：該当なし（service 以下を変えない。既存テストで確認）。

7.2 設計上の判断

- ファイル名は `index`（スラッシュ付きを正とする）：既存の画面・`appendTrailingSlash`・OAuth のリダイレクト URI・統合テストと揃う。代案は 7.3 Q2。
- 互換の 308 は `PublicRoutes`（Scala）に置く：手書きの TypeScript に分岐を足さない。19 件の一覧を持たず、規則で扱う。
- Reader による DI は入れない：経路の移行で、ユースケースの作り直しではない。依存の受け渡しを変えるとレビューの差分が混ざる（AGENTS.md は新規・再設計が対象）。
- 認証の共通処理は `AuthHttp`（HTTP）と `AuthChecks`（検証・鍵）に分ける：`AuthHandler` に残すと、全ハンドラが画面側のオブジェクトに依存する。
- ドキュメント：`AGENTS.md` 4 章の「Authentication API dispatch is handled in app/server.ts and AuthHandler (#76)」と、`docs/auth-integration.md` を更新する。

7.3 未決事項・確認事項

**Q1. PR #112 との順序は？**（実装前に必要）
PR #112 は `handler/auth/` の全ファイルと `tests/integration/auth.test.js` を削除しています。
- (a) #112 の後、認証 API を作り直した時点で、本設計の経路の方式を当てる
- (b) #76 を先に入れ、#112 側で取り込む
- (c) #76 は #112 側の作り直しに含め、本 PR は閉じる
- 推奨：(a)。(b) は削除されるコードの整理になり、#112 で全ファイルが変更と削除の競合になります。(a) では 3.1 の表を作り直し後の API に合わせて見直します。

**Q2. スラッシュ無しの POST の扱いは？**
- (a) スラッシュ付きで登録し、無しは 308。island もスラッシュ付きにする
- (b) スラッシュ無しで登録し（`auth/login.ts`）、付きを 308
- (c) 両方を直接受ける（hx4s の変更か、手書きの登録を残す必要がある）
- 推奨：(a)。理由は 7.2。認証 API を呼ぶのは自サイトの画面だけで、`fetch` とフォームは 308 に追従します。

**Q3. `/auth/` 配下の未知の POST が、JSON ではなく HTML の 404 になってよいですか？**
- (a) よい
- (b) 受け皿を残して 404 JSON を返す
- 推奨：(a)。画面はこれらを呼びません。(b) は Issue が削除を求めるパス分岐が残ります。Issue の「エラーの意味を保つ」に対する例外になるので確認します。

**Q4. ハンドラの分け方は 3.1 でよいですか？**
- 推奨：このまま。Issue の挙げる区分（登録・ログイン、セッション、専ブラ、アカウント、キャップ）に沿います。同意と退会は対象が少ないので `SessionHandler` に置きます。

7.4 特記事項

- #77・#78 は専ブラ認証と回数制限を作り直す予定で、`token/*` の経路は変わる可能性があります。本設計は現行の API だけを扱います。
- 実装は `design-approved` と Q1 の回答が揃ってから始めます。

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
