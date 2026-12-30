# メソッドの命名規約

呼び出し側のコードだけで、読み取り・保存・検証・通信のどれを行うかを判断できるようにするための規約（[#98](https://github.com/MontereyLangit/3ch/issues/98)）。画面の入口と `Env` の書き方は [reader-di.md](reader-di.md)、説明の書き方は [scaladoc.md](scaladoc.md) に従う。

## 基本

- lowerCamelCase にする。
- サービス、リポジトリ、ストア、認証、検証、変換の操作は動詞で始める。
- 名前から分からない副作用、値が無いときの扱い、失敗時の動作は Scaladoc に書く。
- 読み取りに見える名前の処理で保存や加算をしない。必要なら、それが分かる名前にする。

| 動詞 | 用途 | 例 |
| --- | --- | --- |
| `find` | 無い場合がある 1 件の取得。`Option` を返す | `CapRepository.find` |
| `list` | 複数件の取得 | `listThreads` |
| `read` | ストレージ（R2、KV、DO）からの読み取り。無いときは既定値や専用の結果型で表す | `BoardRepository.readBoardSettings` |
| `fetch` | 外部サービスとの通信による取得 | `fetchKeys` |
| `create` / `update` / `delete` | 作成、更新、削除 | `PostingService.createPost` |
| `save` / `write` | 保存。`write` はファイル単位の書き込み | `ArchiveIndexStore.write` |
| `validate` / `check` | 入力の検証 / 状態やルールに基づく判定 | `PostingModeration.check` |
| `resolve` | 入力や取得結果からの値の決定 | `resolveIdentity` |
| `parse` / `serialize`、`decode` / `encode` | 文字列や外部形式との変換 | `parseDate` |

`listThreads`・`fetchKeys`・`resolveIdentity` と、次の表の `authenticate` などオブジェクト名のない例は、書き方の見本で実在しない。

業務の用語として定着した動詞（`issue`、`revoke`、`withdraw` など）はそのまま使う。

## ハンドラ

対象は `handler/`。HTTP のメソッドとパスは `@route` で示し、Scala のメソッド名には `get` や `post` を付けない。業務処理はサービスに置く。

| 種類 | 名前 | 例 |
| --- | --- | --- |
| 画面 | 画面やルートの名前 | `BoardHandler.index` |
| フォームの送信 | 操作を表す動詞 | `authenticate`、`updateSettings` |
| REST API | リソースへの操作 | `listThreads`、`createThread` |
| 専ブラ互換などのプロトコル | プロトコルの用語 | `DatHandler.dat`、`BbsMenuHandler.bbsMenu`、`Posting.bbscgi` |
| パスやメソッドによる振り分け | `dispatch` | `PublicRoutes.dispatch` |
| 内部の補助関数 | 動詞 | `serveDat`、`parseDate` |

`handle`、`entry`、`process` だけの名前は、何を受け付けるか分からないので使わない。

## 例外

次のものには動詞を付けない、または既存の名前を保つ。

- プロパティのような純粋な参照と判定（`title`、`resCount`、`isMonazilla`）、慣用の変換とファクトリ（`toString`、`of`、`from`、`fromCode`）。
- 実行環境からポートやスタブを組み立てる関数（`store(env)`、`settingsStore(env)`、`stub`、`boardStub`）。保存はしない。
- 応答や文言を組み立てる純粋な関数（`notFound`、`message`）。
- `Env` が持つ取得関数。取得元を隠すため `getSettings` のように `get` で始める（[reader-di.md](reader-di.md)）。
- 画面の Props を組み立てる関数。`load` か `resolve` にする（[reader-di.md](reader-di.md)）。
- React の hook とコンポーネント、override、ライブラリや外部仕様が決める名前。
- Durable Object の既存の RPC 名（`getDat`、`addRes` など）。Worker と DO の境界の契約で、文字列で呼び出すテストもあるため、命名だけを理由に変えない。
- `@JSExportTopLevel` の export 名。`app/` の手書きファイルや生成ルートが参照する。

## 改名するとき

- 公開パス、応答、dat・subject.txt の形式、保存データ、エラー文言を変えない。メソッド名と同じ文字列が画面や互換データに含まれることがあるので、一括置換の差分を確かめる。例: `PostingText` のエラー文言の `getBoardSettings`。
- 生成物は直接編集せず、宣言を直して生成し直す。
- 過去の経緯を記録した計画書やレビュー記録の名前は、当時のまま残す。
