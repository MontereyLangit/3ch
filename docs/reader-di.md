# サーバーの依存性注入に Reader を使う

[#122](https://github.com/MontereyLangit/3ch/issues/122) に基づき、`bbs` で新設・再設計するユースケースは、必要な依存を型で宣言し、実行時にまとめて受け取る。対象には PHOEBE のルール取得や判定を組み合わせる処理も含む。判定自体が純粋関数なら、そのまま使う。

## 既存の依存関係と移行範囲

| 箇所 | 依存の組み立てと処理 | 方針 |
| --- | --- | --- |
| 板トップ | 従来は `BoardHandler` が `BoardRepository` から設定・ヘッダー・スレッド一覧を取得 | 3 件の読み取りを `BoardIndex` にまとめる。セッション取得、クエリ解釈、SSR、キャッシュ制御はハンドラに残す |
| 投稿 | `Posting` が `PhoebeRuleRepository.store(env)` などを `PostingPorts` にまとめて `PostingService` に渡す | 既存のポートを再利用し、機能を再設計するときに必要なものだけを環境に含める |
| 認証 | `AuthHandler` が `AccountRepository` などを生成し、退会などのサービスに渡す | 単純なコンストラクタ注入は維持し、複数の処理で依存を共有するときに移行する |
| 永続化 | `BoardRepository` は R2 や DO の Promise を Future に変換する。`durable.Board` はインスタンスの state からストレージを操作する | バインディングの解決、RPC 変換、ロック、トランザクションは引き続き実装側で扱う |

## 型の選択

同期処理には `cats.data.Reader[Env, A]`、非同期処理には ReaderT に相当する `cats.data.Kleisli[Future, Env, A]` を直接使う。Cats の合成操作を利用することで、既存の `scala.concurrent.Future` を維持しながら、同じ環境を複数の処理で共有できる。

Scala.js 版の `cats-core` は `build.sbt` の `bbs` にだけ追加する。hx4s、`common`、`bbs-client` には DI の仕組みを持ち込まない。

## 書き方

ユースケース名に `Env` を付けた不変の型に、必要なポートや関数をまとめる。板 ID などの入力は処理の引数にする。ハンドラまたはリクエストごとのファクトリが Cloudflare のバインディングから具体的な依存を組み立てる。

```scala
import cats.data.Kleisli
import io._3ch.bbs.service.board.{BoardIndex, BoardIndexEnv}
import io._3ch.common.domain.BoardId
import scala.concurrent.{ExecutionContext, Future}

def loadPage(board: BoardId, env: BoardIndexEnv)(using ExecutionContext): Future[BoardIndex] = {
  val program: Kleisli[Future, BoardIndexEnv, BoardIndex] = BoardIndex.load(board)
  program.run(env)
}
```

- `Kleisli` を `map` や `flatMap` で合成する箇所では、`import cats.instances.future.*` と `ExecutionContext` を用意する。依存を使う処理は `run` まで開始しない。独立した読み取りは `run` の中で先に各 Future を開始する。板トップでは 3 件を並行して取得する。
- 業務上の拒否は `Either` や専用の結果型で返す。インフラの失敗は Future の失敗として呼び出し元に伝える。HTTP 応答への変換と JavaScript の Promise への変換はハンドラで行う。
- isolate 内で共有できるのはリクエストに依存しない値だけ。環境、セッション、リクエスト固有の関数や実行中の Future をグローバルに保存しない。DO の状態はそのインスタンスに閉じる。DI コンテナや可変のサービス一覧は設けない。
- テストでは Hono Context や実バインディングを作らず、偽の依存を渡す。同じプログラムを異なる環境で並行実行して結果が混ざらないこと、読み取り失敗が伝わることを確かめる。
