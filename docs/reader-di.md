# サーバーの依存性注入に Reader を使う

[#122](https://github.com/MontereyLangit/3ch/issues/122) に基づき、`bbs` で新設・再設計するユースケースは、必要な依存を型で宣言し、実行時にまとめて受け取る。対象には PHOEBE のルール取得や判定を組み合わせる処理も含む。判定自体が純粋関数なら、そのまま使う。

## 既存の依存関係と移行範囲

| 箇所 | 依存の組み立てと処理 | 方針 |
| --- | --- | --- |
| 板トップ | `BoardHandler` がリクエストごとに `BoardIndexEnv` を組み立てる | `BoardHandler.load` が板設定・ヘッダー・スレッド一覧・セッションを並行取得し、`BoardIndexView` に渡す `BoardIndexProps` を直接組み立てる |
| 投稿 | `Posting` が `PhoebeRuleRepository.store(env)` などを `PostingPorts` にまとめて `PostingService` に渡す | 既存のポートを再利用し、機能を再設計するときに必要なものだけを環境に含める |
| 認証 | `AuthHandler` が `AccountRepository` などを生成し、退会などのサービスに渡す | 単純なコンストラクタ注入は維持し、複数の処理で依存を共有するときに移行する |
| 永続化 | `BoardRepository` は R2 や DO の Promise を Future に変換する。`durable.Board` はインスタンスの state からストレージを操作する | バインディングの解決、RPC 変換、ロック、トランザクションは引き続き実装側で扱う |

## 型の選択

同期処理には `cats.data.Reader[Env, A]`、非同期処理には ReaderT に相当する `cats.data.Kleisli[Future, Env, A]` を直接使う。Cats の合成操作を利用することで、既存の `scala.concurrent.Future` を維持しながら、同じ環境を複数の処理で共有できる。

Scala.js 版の `cats-core` は `build.sbt` の `bbs` にだけ追加する。hx4s、`common`、`bbs-client` には DI の仕組みを持ち込まない。

## 書き方

ユースケース名に `Env` を付けた不変の型に、必要なポートや関数をまとめる。値を取得する関数は `getSettings` のように `get` で始める。取得元の詳細は依存を受け取る側に関係ないので、`load` や `fetch` は使わない。板 ID などの入力は処理の引数にする。ハンドラまたはリクエストごとのファクトリが Cloudflare のバインディングから具体的な依存を組み立てる。

## データを取得する SSR 画面の実装規約

画面を新設・改修するときは [板トップの実装](../ch3/src/main/scala/io/_3ch/bbs/handler/BoardHandler.scala) を手本にする。画面固有の読み取りと表示には次の流れを使う。

```text
BoardIndexEnv → Kleisli[Future, BoardIndexEnv, BoardIndexProps] → BoardIndexProps → BoardIndexView
```

画面やエンドポイントの名前を付けた関数を、リクエスト受付から画面描画までの入口にする。板トップなら `index()`、`bbs.cgi` なら `bbscgi()` のように命名する。`bbs.cgi` は `Posting.bbscgi` が受け付ける。その他の命名は [命名規約](naming.md) に従う。

Props を組み立てる関数は役割に合わせて命名する。データ取得が中心なら `load`、入力や取得結果から表示内容を決めるなら `resolve` が目安になる。両方を用意する必要はない。

1. 入口の関数が入力を検証し、無効なら読み取りを始めずに応答する。板 ID、検索語、並び順などの入力は `load` や `resolve` の引数にする。
2. 同じメソッドで画面専用の `Env` を組み立てる。必要な取得関数、時計、表示用の設定だけを渡す。Hono Context やバインディングの解決はここで済ませ、セッションは表示に必要な項目に絞る。
3. ハンドラと同じファイルに `Env` と Props を組み立てる関数を置き、テストから参照する場合は `private[handler]` にする。戻り値の型は `Kleisli[Future, Env, Props]` とし、実行時に依存を受け取ってビュー用の `Props` を直接組み立てる。取得結果を詰め替えるだけの中間モデルや ViewModel は作らない。
4. ルートメソッド内で `.run(env)` し、得られた `Props` をビューに渡す。レイアウト用の `RenderProps`、描画、キャッシュ制御などの HTTP 処理もここにまとめる。描画だけを別の `render` 関数に切り出す必要はない。

次は `BoardHandler.index` の表示処理の抜粋。セッションに応じて表示が変わるため、認証が有効なときは応答の共有キャッシュを防ぐ。

```scala
(for {
  props <- load(board, query, sort).run(env)
  res <- {
    val layout = new RenderProps {}
    layout.title = props.title
    layout.authModal = props.authEnabled
    c.renderPage(BoardIndexView.Component(props).rawElement, layout).toFuture
  }
} yield {
  if props.authEnabled then {
    res.headers.set("Cache-Control", "private, no-cache")
    res.headers.append("Vary", "Cookie")
  }
  res
}).toJSPromise
```

複数の画面や API で共有するユースケースは `service/` に置き、業務判断はドメインに残す。投稿や認証の操作では業務結果を返し、表示する画面側で `Props` に変換する。静的なページに空の `Env` を追加する必要はない。

## 合成とテスト

- `Kleisli` を `map` や `flatMap` で合成する箇所では、`import cats.instances.future.*` と `ExecutionContext` を用意する。依存を使う処理は `run` まで開始しない。独立した読み取りは `run` の中で先に各 Future を開始する。`(env.getSettings(board), env.getHeadText(board)).mapN { ... }` と書けば、一時変数を使わずに並行して取得できる。`for` の中で順に `env` から取ると直列になる。
- 業務上の拒否は `Either` や専用の結果型で返す。インフラの失敗は Future の失敗として呼び出し元に伝える。HTTP 応答への変換と JavaScript の Promise への変換はハンドラで行う。
- isolate 内で共有できるのはリクエストに依存しない値だけ。環境、セッション、リクエスト固有の関数や実行中の Future をグローバルに保存しない。DO の状態はそのインスタンスに閉じる。DI コンテナや可変のサービス一覧は設けない。
- テストでは Hono Context や実バインディングを作らず、偽の依存を渡す。同じプログラムを異なる環境で並行実行して結果が混ざらないこと、読み取り失敗が伝わることを確かめる。
