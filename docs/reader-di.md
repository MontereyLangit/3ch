# サーバーの依存性注入に Reader を使う

[#122](https://github.com/MontereyLangit/3ch/issues/122) に基づき、`bbs` で新設・再設計するユースケースは、必要な依存を型で宣言し、実行時にまとめて受け取る。対象には PHOEBE のルール取得や判定を組み合わせる処理も含む。判定自体が純粋関数なら、そのまま使う。

## 既存の依存関係と移行範囲

| 箇所 | 依存の組み立てと処理 | 方針 |
| --- | --- | --- |
| 板トップとスレッド一覧 | `BoardHandler` がリクエストごとに `BoardIndexEnv`・`SubbackEnv` を組み立てる | `BoardHandler.load`・`loadSubback` が板とスレッド一覧などを並行取得し、`BoardIndexView`・`SubbackView` に渡す props を直接組み立てる |
| 投稿 | `di/PostingDependencies` が必要な依存を `PostingPorts` にまとめ、`PostingHandler` が `PostingService` に渡す | 既存のポートを再利用し、機能を再設計するときに必要なものだけを環境に含める |
| 永続化 | `repository/impl/` の `object` が D1・DO・R2・KV の Promise を Future に変換し、行とドメインモデルを変換する。Service の `Dependencies` は `di/` の `ServiceDependencies` などで組み立てる | バインディングの解決、RPC 変換、トランザクションは引き続き実装側で扱う |

## 型の選択

同期処理には `cats.data.Reader[Env, A]`、非同期処理には ReaderT に相当する `cats.data.Kleisli[Future, Env, A]` を直接使う。Cats の合成操作を利用することで、既存の `scala.concurrent.Future` を維持しながら、同じ環境を複数の処理で共有できる。

Scala.js 版の `cats-core` は `build.sbt` の `bbs` にだけ追加する。hx4s、`common`、`bbs-client` には DI の仕組みを持ち込まない。

## 書き方

Application Service の依存は、次の節のとおり `Dependencies` で受け取る。画面固有の読み取りでは、画面名に `Env` を付けた不変の型に、必要なポートや関数をまとめる。値を取得する関数は `getBoard` のように `get` で始める。取得元の詳細は依存を受け取る側に関係ないので、`load` や `fetch` は使わない。板 ID などの入力は処理の引数にする。ハンドラまたはリクエストごとのファクトリが Cloudflare のバインディングから具体的な依存を組み立てる。

## Application Service と Repository

Repository の契約と実装は、trait と `Impl` ではなく関数の注入で分ける。各層の依存の範囲は [AGENTS.md](../AGENTS.md) の Design principles に従う。

- Application Service ごとに `Dependencies` を定義し、使う Repository の操作だけを関数として持たせる。この関数の型が契約になる。
- 複数の Application Service が同じ契約を使うときは、`repository/` 直下に型エイリアスとして切り出す。1か所でしか使わない契約は `Dependencies` に直接書く。
- 実装は `repository/impl/` の `object` にまとめる。最初の引数リストで `WorkerEnv` を受け取り、部分適用した関数をそのまま `Dependencies` に渡せるようにする。
- 実装は、利用するストレージよりも板・スレッド・レス・アカウントなどのドメイン分野で分ける。
- ドメインモデルと行の変換は Repository が行う。DO は `do/schema/` の行モデルだけを扱う。

次は書き方の例で、`ThreadService` はまだ無い。

```scala
// service/
object ThreadService {

  final case class Dependencies(
      findThread: (BoardId, ThreadKey) => Future[Option[Thread]],
      listPosts: (BoardId, ThreadKey) => Future[Vector[Post]]
  )

  def show(deps: Dependencies): Kleisli[Future, (BoardId, ThreadKey), Option[(Thread, Vector[Post])]] =
    Kleisli { (board, key) =>
      (deps.findThread(board, key), deps.listPosts(board, key)).mapN((thread, posts) => thread.map((_, posts)))
    }
}

// handler/ での組み立て
ThreadService.Dependencies(
  findThread = ThreadRepository.find(env),
  listPosts = PostRepository.listPosts(env)
)
```

契約を共有するときの型エイリアスは次の形にする。

```scala
// repository/
object ThreadRepository {
  type Find = (BoardId, ThreadKey) => Future[Option[Thread]]
}
```

### 状態に依存する業務ルール

DO は `model/` を参照しないので、業務ルールを判定しない。保存中の状態と照らす必要があるルールは、条件付き更新にする。

レスの追記では、`ThreadWriteService` がドメインの `ThreadState.writable` で「追記できる状態」（公開中で、最後のレス番号が判定に使ったものと同じ）を求め、`PostRepository.append` で DO に渡す。DO は同じトランザクションの中で現在の状態と比べ、一致したときだけ採番して追記し、追記前の状態を返す。一致しなかった理由は、返された状態から `ThreadState.writeRejection` で判定する。理由が無ければ、判定の後に他のレスが付いただけなので、レスを読み直して判定からやり直す。連投・コピペ・レス数の上限は、これで追記と同時に確定する。

## データを取得する SSR 画面の実装規約

画面を新設・改修するときは [板トップの実装](../ch3/src/main/scala/io/_3ch/bbs/handler/BoardHandler.scala) を手本にする。画面固有の読み取りと表示には次の流れを使う。

```text
BoardIndexEnv → Kleisli[Future, BoardIndexEnv, BoardIndexProps] → BoardIndexProps → BoardIndexView
```

画面やエンドポイントの名前を付けた関数を、リクエスト受付から画面描画までの入口にする。板トップなら `index()`、`bbs.cgi` なら `bbscgi()` のように命名する。`bbs.cgi` は `PostingHandler.bbscgi` が受け付ける。その他の命名は [命名規約](naming.md) に従う。

Props を組み立てる関数は役割に合わせて命名する。データ取得が中心なら `load`、入力や取得結果から表示内容を決めるなら `resolve` が目安になる。両方を用意する必要はない。

1. 入口の関数が入力を検証し、無効なら読み取りを始めずに応答する。板 ID、検索語、並び順などの入力は `load` や `resolve` の引数にする。
2. 同じメソッドで画面専用の `Env` を組み立てる。必要な取得関数、時計、表示用の設定だけを渡す。Hono Context やバインディングの解決はここで済ませ、セッションは表示に必要な項目に絞る。取得関数には Application Service（`service/`）の処理を渡し、Repository の処理を直接渡さない（呼び出しの向きは [AGENTS.md](../AGENTS.md) の Design principles）。
3. ハンドラと同じファイルに `Env` と Props を組み立てる関数を置き、テストから参照する場合は `private[handler]` にする。戻り値の型は `Kleisli[Future, Env, Props]` とし、実行時に依存を受け取ってビュー用の `Props` を直接組み立てる。取得結果を詰め替えるだけの中間モデルや ViewModel は作らない。
4. ルートメソッド内で `.run(env)` し、得られた `Props` をビューに渡す。レイアウト用の `RenderProps`、描画、キャッシュ制御などの HTTP 処理もここにまとめる。描画だけを別の `render` 関数に切り出す必要はない。

次は `BoardHandler.index` の表示処理の抜粋。セッションに応じて表示を変える画面では、ここで応答の共有キャッシュも防ぐ。

```scala
(for {
  props <- load(board, query, sort, tab).run(env)
  res <- {
    val layout = new RenderProps {}
    layout.title = props.title
    c.renderPage(BoardIndexView.Component(props).rawElement, layout).toFuture
  }
} yield res).toJSPromise
```

複数の画面や API で共有するユースケースは `service/` に置き、業務判断はドメインに残す。投稿や認証の操作では業務結果を返し、表示する画面側で `Props` に変換する。静的なページに空の `Env` を追加する必要はない。

## 合成とテスト

- `Kleisli` を `map` や `flatMap` で合成する箇所では、`import cats.instances.future.*` と `ExecutionContext` を用意する。依存を使う処理は `run` まで開始しない。独立した読み取りは `run` の中で先に各 Future を開始する。`(env.getBoard(board), env.getMergedSubjects(board)).mapN { ... }` と書けば、一時変数を使わずに並行して取得できる。`for` の中で順に `env` から取ると直列になる。
- 業務上の拒否は `Either` や専用の結果型で返す。インフラの失敗は Future の失敗として呼び出し元に伝える。HTTP 応答への変換と JavaScript の Promise への変換はハンドラで行う。
- isolate 内で共有できるのはリクエストに依存しない値だけ。環境、セッション、リクエスト固有の関数や実行中の Future をグローバルに保存しない。DO の状態はそのインスタンスに閉じる。DI コンテナや可変のサービス一覧は設けない。
- テストでは Hono Context や実バインディングを作らず、偽の依存を渡す。同じプログラムを異なる環境で並行実行して結果が混ざらないこと、読み取り失敗が伝わることを確かめる。
