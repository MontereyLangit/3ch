詳細設計書：Web 版の 3chiko.html 全廃（トップページ・read.cgi・過去ログ倉庫の SSR 化）

- 設計者：Claude（夜間タスク）
- 関連Issue：#17（本 Issue）、#31（新 UI 検討）、#12（スレッドフィード）、#7（Monazilla View 移行。PR #94 で実装済み）、#45（未使用実装の削除）、#73・#76（宣言的ルーティング・層分け）、#53（E2E）、#59（バンドルサイズ）
- 関連する機能要件・外部設計：
  - #17 本文「板topおよびMonazilla系画面は移行終わっている段階のはず。残るはトップページ, スレ, 過去ログ周り」、同コメント（2026-11-19：read.cgi の UI、配色）
  - #31 コメント（2026-11-03）「read.cgi もほぼ確定（v6 ベースでスレッドフィード流用）」
  - `docs/ui/3ch-board-thread-v2.html`（スレッド画面のモック。`page='thread'`）
  - `docs/ui/板top_書き込み欄と投稿後更新の方針.md`（書き込み欄と投稿後の更新）
  - `docs/auth-phoebe-rate-limit-design.md` §3.8「read.cgi（新 UI 化後）」
  - `docs/handler-rendering.md`、`docs/islands-ssr.md`、`docs/global-thread.md`、`docs/ドメイン移行.md`
  - AGENTS.md §3 Phase 1「Remove 3chiko.html only after all dependent routes have replacements」

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - 現在 `public/3chiko.html`（ブラウザ側の JavaScript で dat・subject.txt を同期 XHR で取得し `innerHTML` で描画する旧 Web クライアント）が担っている次の 4 種類の画面を、板 top と同じ HonoX SSR（`c.renderPage`）に置き換える。
    1. トップページ `/`
    2. スレッド表示 `/test/read.cgi/{bbs}/{key}/`
    3. 過去ログ倉庫の一覧 `/{bbs}/kako/`
    4. 過去ログ倉庫の帯ごとのスレッド一覧 `/{bbs}/kako/{band}/`（`{band}` はスレッド番号の先頭 4 桁。旧画面・`ArchiveHandler` の「year」と同じもの）
  - すべての置き換えが終わった時点で `public/3chiko.html`、`handler/LegacyFrontend.scala`、`PublicRoutes` の対応分岐を削除する（「全廃」）。
- 入出力
  - 入力：HTTP GET のパス（`bbs`・`key`・`band`・表示範囲 `range`）、Cookie（ログイン状態。認証が有効な場合のみ）。
  - 出力：UTF-8 の HTML（`text/html; charset=UTF-8`）。Shift_JIS は使わない（Web 向けのため。Monazilla 向けの dat・subject.txt・bbs.cgi の応答は変更しない）。
- 業務ルール
  - スレッドの本文は Thread DO の公開データ（`getPublicData`）から取得する。専ブラ向け `/{bbs}/dat/{key}.dat` と同じデータ源とし、非表示（hidden）・削除済みで dat が空のスレッドは 404 とする。
  - 全板共通スレ（`GlobalThread.kindOf(key).isDefined`。924/900 始まり）は、どの板の URL からでも板 `924` の Thread DO を読む（`docs/global-thread.md` と `DatHandler` の現行規則）。
  - 過去ログ倉庫の一覧は R2 の `{bbs}/thread/subject.txt`、帯ごとの一覧は `{bbs}/thread/{band}/subject.txt` を読む。帯ごとの一覧からは Board DO `getRemoved()` に含まれるスレッドを除く（`ArchiveHandler.year` の現行規則）。
  - 投稿は既存の `/test/bbs.cgi` に POST する（変更しない）。read.cgi の書き込み欄は既存の `PostingFormJs` 島（`threadKey` 指定）を使う。
- 制約事項
  - Monazilla 互換（dat・subject.txt・SETTING.TXT・BBSMENU・bbs.cgi の応答、Shift_JIS、Range、304）を変更しない。
  - 保存形式（DO・R2・KV）を変更しない。読み取りのみ。
  - 公開 URL（`/test/read.cgi/{bbs}/{key}/`、`/{bbs}/kako/`、`/{bbs}/kako/{band}/`、`/`）を維持する。末尾スラッシュ無しは `app/server.ts` の `appendTrailingSlash({ alwaysRedirect: true })` が既に末尾スラッシュ付きへリダイレクトしている（変更しない）。
  - 新しい依存パッケージは追加しない。
  - 公開ページにプレースホルダー（未実装機能の表示）を新たに出さない（AGENTS.md §4 Web UI）。
- 対象範囲
  - 対象：上記 4 画面の SSR 化、表示に必要な純粋な解析処理（dat・本文・過去ログ一覧）、ルート宣言、テスト、関連ドキュメント更新、3chiko.html の削除。
  - 対象外：
    - スレッドフィード（#12）、書き込みレス一覧（#21）、スレタイ検索（#18）。
    - モック `3ch-board-thread-v2.html` にあるクライアント側機能（スレ内検索、表示設定、返信ボタン、番号コピー、さらに古いレスの追加読み込み、おすすめスレのサイドバー）。7.3 Q4 参照。
    - 投稿後のレス追記（`板top_書き込み欄と投稿後更新の方針.md` で「未決」とされている取得方式）。
    - 管理画面（#10）、BBSMENU（#7 で完了）。

1.2 既存実装

- 関連するクラス・モジュール・関数（パスは `bbs/src/main/scala/io/_3ch/bbs/` 起点）
  - `handler/PublicRoutes.scala`：ファイルルートに一致しなかった要求の振り分け。`/`、`^/test/read\.cgi/[a-zA-Z0-9\-_]+/[0-9]{10}/$`、`^/[a-zA-Z0-9\-_]+/kako(/.*)?$`（`/subject.txt` で終わるものを除く）を `LegacyFrontend.view` に渡している。先頭に `//TODO: 3chiko.html spaをhonoxのssr化（3chiko.htmlはwebclient=3chiko場合のみ）`。
  - `handler/LegacyFrontend.scala`：`env.ASSETS.fetch("/3chiko.html")` で静的ファイルを返すだけ。
  - `app/routes/index.ts`（手書き）：`app.all('/', (c) => publicHandler(c))`。
  - `public/3chiko.html`：トップページ（リンク一覧、利用規約、削除ガイドライン等の静的 HTML）、read.cgi（dat を正規表現で解析。名前はメール欄があれば `mailto:` リンク、無ければ緑の太字。`&gt;&gt;n` を `#n` へのリンク、`https?://` を自動リンク）、板 top（v6 では板 top が先に一致するので未使用）、過去ログ倉庫の一覧・帯一覧。
  - 板 top の SSR：`Main.boardIndexHandler`（`@route("[bbs]/index")`）→ `handler/BoardHandler.index/render` → `BoardRepository.getBoardSettings/getHeadText/getMergedSubjects`・`SessionReader.fromRequest` → `components/BoardIndexComponent`（島：`SiteHeaderJs`、`BoardDetailsJs`、`ThreadListJs`）→ `c.renderPage(element.rawElement, RenderProps)`。認証有効時のみ `Cache-Control: private, no-cache` と `Vary: Cookie`。
  - `components/ThreadComponent.scala`：`ThreadPost`・`ThreadProps` を持つスレッド表示部品。どこからも使われていない。本文をプレーンテキストとして表示するため dat 中の `<br>` 等を正しく表示できず、アンカー・自動リンク・メール欄も無い。
  - `components/layout/`：`HeaderComponent`（`SiteHeaderJs` 島）、`FooterComponent`、`RightSidebarComponent`（「新着レス一覧」は `ComingSoon.notice`）。
  - `handler/monazilla/DatHandler.scala`：`THREAD_DO.get(idFromName(s"$owner/$key")).getPublicData(owner, key)` を直接呼ぶ。owner は全板共通スレなら `GlobalThread.board`。旧ドメインかつ `DomainMigration.key` のときは移行案内の dat を返す。
  - `handler/monazilla/ArchiveHandler.scala`：`years`（`[bbs]/kako/subject.txt`。エッジキャッシュ 86400 秒）と `year`（`[bbs]/kako/[year]/subject.txt`。`getRemoved()` で除外し、先頭 6 フィールドに絞る。`no-store`）。どちらも処理は private で `Response` を返す。
  - `repository/ArchiveIndexRepository.scala`：`subjectFile`、`archiveListFile`、`read(file, e): Future[Option[StoredIndex]]`。
  - `repository/ThreadRepository.scala`：`stub(board, key, e)` 等。公開データ取得の関数は無い。
  - `common/.../domain/ThreadKey.scala`（`parse`）、`common/.../domain/BoardId`（`create`）、`common/.../domain/BbsSubjects.scala`（subject.txt の解析）。dat の解析は common・bbs のどちらにも無い（書き出しの `DatLineFormatter` のみ）。
- 現状の実装・仕様
  - read.cgi は範囲指定（`l50`、`1-100`、`{n}` 等）を受け付けない。一方、`components/AccountPostView.scala` は `/test/read.cgi/{bbs}/{key}/{resNum}` 形式のリンクを生成しており、現在 404 になる。
  - `webclient=3chiko` の切り替えは TODO コメントのみで実装は無い。
- 再利用する処理
  - `BoardId.create`、`ThreadKey.parse`、`GlobalThread.kindOf/board`、`BoardRepository.getBoardSettings`、`SessionReader.fromRequest`、`ArchiveIndexRepository.read/archiveListFile`、`PublicSupport.board(e, bbs).getRemoved()`、`PublicText.respond404`、`HeaderComponent`・`FooterComponent`、`PostingFormJs` 島と `BoardIndexComponent` 内の `PostingFormProps` 組み立て、`DomainMigration`。
- 変更・削除する処理
  - 追加：common の解析（`DatThread`、`PostBody`、`ReadRange`、`ArchiveListing`）、`service/reading/`、`handler/ThreadPageHandler`・`ArchivePageHandler`・`TopPageHandler`、`components/ThreadPageComponent`・`ArchivePageComponent`・`TopPageComponent`、`Main.scala` の `@route` 5 件、`ThreadRepository.publicDat`。
  - 変更：`DatHandler` の Thread DO 読み出しを `ThreadRepository.publicDat` 経由にする（応答は不変）。`BoardIndexComponent` の `PostingFormProps` 組み立てを共通関数へ抽出（出力不変）。
  - 削除：`public/3chiko.html`、`handler/LegacyFrontend.scala`、`PublicRoutes` の `/`・read.cgi・kako 分岐と TODO、手書きの `app/routes/index.ts`（生成ルートに置き換え。7.3 Q7）、未使用の `components/ThreadComponent.scala`（`ThreadPageComponent` に置き換え）。
- 既存機能への影響
  - `PublicRoutesSuite` の 3chiko.html を期待するテスト（4 件）を新しい期待値に置き換える。
  - 専ブラ向けの応答は変えない（`DatHandler` は内部の読み出し経路のみ変更）。
  - `/` の応答が静的ファイルから SSR になるため、Workers の CPU 時間がわずかに増える（6 章）。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

- 取得
  - Thread DO（`THREAD_DO`、名前 `{owner}/{key}`）：`getPublicData(owner, key)` の `dat`（Shift_JIS 変換前の文字列）・`modifiedAt`。owner は全板共通スレなら `924`、それ以外は要求の板。
  - R2 `ch3www`：`{bbs}/SETTING.TXT`（板名・書き込み欄の設定。`BoardRepository.getBoardSettings` 経由）、`{bbs}/thread/subject.txt`（帯一覧）、`{bbs}/thread/{band}/subject.txt`（帯ごとのスレッド一覧）。
  - Board DO：`getRemoved()`（削除済みスレッド番号）。
  - Account 系 DO：`SessionReader.fromRequest`（認証有効時のみ。既存処理）。
- 取得条件：パスの `bbs` が `BoardId.create` に、`key` が数字 10 桁かつ `ThreadKey.parse` に、`band` が数字 4 桁に一致すること。一致しなければストレージを読まずに 404。
- 書き込み：なし。
- データ間の関連：帯ごとの一覧の各行の `key` が read.cgi の `{key}` になる。Thread DO は帯ごとの一覧に載っていない番号でも（旧データの遅延取り込みを含めて）dat を返し得る。read.cgi は一覧への掲載を条件にしない（現行 3chiko.html と同じ）。

2.2 データ型

- 既存：`BoardId`、`ThreadKey`（common）、`StoredIndex`（`ArchiveIndexRepository`）、`WorkerEnv`。
- 新規（`repository/ThreadRepository.scala` に置く）

```scala
/** Thread DO の公開データのうち画面表示に使うもの。dat は空でない */
final case class PublicThreadDat(
    dat: String,
    modifiedAt: Option[Double]
)
```

2.3 インターフェース

```scala
object ThreadRepository {
  /**
   * 公開用の dat を読む。全板共通スレは板 924 の Thread DO から読む
   *
   * - dat が空（未作成・非表示・削除済み）なら None
   * - DO 呼び出しの失敗は失敗した Future のまま返す（握りつぶさない）
   */
  def publicDat(
      board: BoardId,
      key: ThreadKey,
      env: WorkerEnv
  ): Future[Option[PublicThreadDat]]
}

object ArchiveIndexRepository {
  /** `{board}/thread/{band}/subject.txt` のパス。既存の subjectFile(board, key) は key の先頭 4 桁を使うので、帯を直接受ける版を足す */
  def bandSubjectFile(board: String, band: String): String
}
```

- 帯一覧・帯ごとの一覧の取得は既存の `ArchiveIndexRepository.read(file, e)` を使う（新しい関数は作らない）。
- `getRemoved()` は既存の `PublicSupport.board(e, bbs).getRemoved()` と同じ呼び出しを `service/reading` のポート実装（3.3）から行う。

2.4 データ整合性

- トランザクション境界：読み取りのみで、DO・R2 をまたぐ原子性は不要。帯ごとの一覧と `getRemoved()` は別々に読むため、削除直後に一瞬だけ削除済みスレが一覧に出る（または逆）可能性があるが、現行 `ArchiveHandler.year` と同じ性質であり許容する。
- 排他制御：不要（DO 側の既存の直列化に従う）。
- 不変条件：Web 画面に出すスレッドの内容は、同じ時点の `/{bbs}/dat/{key}.dat` と同じデータ源から作る。
- 冪等性：GET のみ。副作用は無い（Thread DO の旧データ遅延取り込みは既存の `getPublicData` の挙動であり、dat 配信と同じ）。
- キャッシュとの整合性：エッジキャッシュは使わない（6 章、7.3 Q8）。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | レイヤー | 依存先 |
| --- | --- | --- | --- |
| `common/.../domain/thread/DatThread` | dat 全文を型付きのスレッドに解析する | ドメイン（純粋、JVM/JS 共通） | `PostBody` |
| `common/.../domain/thread/PostBody` | dat の本文（HTML エスケープ済み・`<br>` 区切り）を表示用トークン列に変換する | ドメイン（純粋） | なし |
| `common/.../domain/thread/ReadRange` | read.cgi の表示範囲の解析と適用 | ドメイン（純粋） | なし |
| `common/.../domain/archive/ArchiveListing` | 過去ログ倉庫の subject.txt（帯一覧・帯ごとの一覧）の解析と削除済みの除外 | ドメイン（純粋） | `ThreadKey` |
| `bbs/.../service/reading/ReadingService` | 画面ごとのデータ取得と解析の組み合わせ。結果を型で返す | サービス | `reading/ports` のポート、上記ドメイン |
| `bbs/.../service/reading/ports/*` | `ThreadDatSource`、`ArchiveIndexSource` | サービス（ポート） | なし |
| `bbs/.../repository/ReadingSources` | ポートの実装（Thread DO・R2・Board DO） | リポジトリ | `ThreadRepository`、`ArchiveIndexRepository`、`PublicSupport.board` |
| `bbs/.../handler/ThreadPageHandler`・`ArchivePageHandler`・`TopPageHandler` | パスの検証、サービス呼び出し、結果から HTTP 応答への変換（404・500・キャッシュヘッダー） | ハンドラ | サービス、`SessionReader`、`BoardRepository.getBoardSettings`、コンポーネント |
| `bbs/.../components/ThreadPageComponent`・`ArchivePageComponent`・`TopPageComponent` | SSR の表示（scalajs-react VDOM DSL） | 表示 | layout、`IslandComponents.PostingFormJs` |

- `PublicRequest`・`PublicSupport.guard` は `PublicRoutes` 由来の補助であり、新しいハンドラは板 top（`BoardHandler`）と同じく `HonoContextFacade` を直接受ける。

3.2 データ型

```scala
package io._3ch.common.domain.thread

/** dat の 1 レス。number は 1 始まりの行番号。name・mail・date は dat の値（HTML エスケープ済み）をタグ除去・実体参照の復元をした平文 */
final case class DatPost(
    number: Int,
    name: String,
    mail: String,
    date: String,
    body: PostBody
)

/** dat 全体。title は第 1 行の第 5 フィールドを平文にしたもの。posts は空でない */
final case class DatThread(
    title: String,
    posts: Vector[DatPost]
)

/** 本文の表示用トークン */
enum BodyToken {
  /** 平文（表示時に React がエスケープする） */
  case Text(value: String)
  /** 改行（dat の `<br>`） */
  case LineBreak
  /** `>>n` のアンカー。text は表示文字列（`>>12` など） */
  case Anchor(text: String, number: Int)
  /** http/https の URL */
  case Url(href: String)
}

final case class PostBody(tokens: Vector[BodyToken])

/** read.cgi の表示範囲 */
enum ReadRange {
  case All
  /** `/{n}/` */
  case Single(number: Int)
  /** `/{from}-{to}/`、`/{from}-/`、`/-{to}/` */
  case Between(from: Int, to: Option[Int])
  /** `/l{n}/`：第 1 レスと最新 n 件 */
  case Latest(count: Int)
}
```

```scala
package io._3ch.common.domain.archive

/** 帯一覧の 1 行（`NNNN<>最初のスレッド番号`） */
final case class ArchiveBand(band: String, firstKey: String)

/** 帯ごとの一覧の 1 行（先頭 2 フィールド。key<>subject） */
final case class ArchivedThread(key: ThreadKey, title: String)
```

```scala
package io._3ch.bbs.service.reading

/** read.cgi の表示に必要なデータ */
final case class ThreadPage(
    board: BoardId,
    owner: BoardId,
    key: ThreadKey,
    thread: DatThread,
    range: ReadRange,
    visible: Vector[DatPost]
)

/** 読み取り系の画面の結果。NotFound は 404、それ以外の失敗は Future の失敗（500） */
enum ReadingResult[+A] {
  case Found(value: A)
  case NotFound
}
```

3.3 インターフェース

```scala
// common/.../domain/thread/DatThread.scala
object DatThread {
  /**
   * dat 全文を解析する。行は `\n` 区切りで、末尾の空行は無視する
   *
   * - フィールド（`<>` 区切り）が 4 未満の行は、番号を保ったまま「あぼーん」相当の空レス（name・date・body が空）として扱う
   * - 有効な行が 1 行も無ければ None
   */
  def parse(dat: String): Option[DatThread]
}

// common/.../domain/thread/PostBody.scala
object PostBody {
  /** dat の本文フィールド（前後の空白 1 つずつを除いたもの）をトークン列にする。詳細は 3.5 */
  def parse(escapedHtml: String): PostBody

  /** dat の name・date・title 等をタグ除去・実体参照の復元をした平文にする */
  def plain(escapedHtml: String): String
}

// common/.../domain/thread/ReadRange.scala
object ReadRange {
  /** パスの範囲部分（末尾スラッシュ無し）を解析する。形式に合わなければ None（3.5） */
  def parse(segment: String): Option[ReadRange]

  /** 範囲に含まれるレスを番号順に返す。範囲外は空 */
  def select(posts: Vector[DatPost], range: ReadRange): Vector[DatPost]
}

// common/.../domain/archive/ArchiveListing.scala
object ArchiveListing {
  /** `{bbs}/thread/subject.txt`。先頭行（更新時刻）を除き、`NNNN<>...` の形の行だけを返す */
  def bands(text: String): Vector[ArchiveBand]

  /** `{bbs}/thread/{band}/subject.txt`。先頭行を除き、key が 10 桁で removed に含まれない行だけを返す。title は PostBody.plain 済み */
  def threads(text: String, removed: Set[String]): Vector[ArchivedThread]
}

// bbs/.../service/reading/ports/ThreadDatSource.scala
trait ThreadDatSource {
  /** 公開用 dat。空なら None */
  def publicDat(board: BoardId, key: ThreadKey): Future[Option[String]]
}

// bbs/.../service/reading/ports/ArchiveIndexSource.scala
trait ArchiveIndexSource {
  /** 帯一覧の本文。ファイルが無ければ None */
  def bandList(board: BoardId): Future[Option[String]]
  /** 帯ごとの一覧の本文。ファイルが無ければ None */
  def bandThreads(board: BoardId, band: String): Future[Option[String]]
  /** 削除済みスレッド番号 */
  def removed(board: BoardId): Future[Set[String]]
}

// bbs/.../repository/ReadingSources.scala（ハンドラが given として渡す）
object ReadingSources {
  /** ThreadRepository.publicDat を使う実装 */
  def threadDat(env: WorkerEnv): ThreadDatSource
  /** ArchiveIndexRepository.read と Board DO getRemoved() を使う実装 */
  def archiveIndex(env: WorkerEnv): ArchiveIndexSource
}

// bbs/.../service/reading/ReadingService.scala
object ReadingService {
  /** 全板共通スレの読み出し先の板 */
  def ownerOf(board: BoardId, key: ThreadKey): BoardId

  def thread(board: BoardId, key: ThreadKey, range: ReadRange)(using ThreadDatSource): Future[ReadingResult[ThreadPage]]

  def archiveBands(board: BoardId)(using ArchiveIndexSource): Future[ReadingResult[Vector[ArchiveBand]]]

  def archiveThreads(board: BoardId, band: String)(using ArchiveIndexSource): Future[ReadingResult[Vector[ArchivedThread]]]
}

// bbs/.../handler/ThreadPageHandler.scala
object ThreadPageHandler {
  /** `/test/read.cgi/{bbs}/{key}/` */
  def index(c: HonoContextFacade): js.Promise[Response]
  /** `/test/read.cgi/{bbs}/{key}/{range}/` */
  def range(c: HonoContextFacade): js.Promise[Response]
}

// bbs/.../handler/ArchivePageHandler.scala
object ArchivePageHandler {
  /** `/{bbs}/kako/` */
  def bands(c: HonoContextFacade): js.Promise[Response]
  /** `/{bbs}/kako/{band}/` */
  def threads(c: HonoContextFacade): js.Promise[Response]
}

// bbs/.../handler/TopPageHandler.scala
object TopPageHandler {
  /** `/` */
  def index(c: HonoContextFacade): js.Promise[Response]
}
```

- `Main.scala` に追加するルート（`docs/handler-rendering.md` の形式。ルート名は生成規則に合わせて実装時に確定）

```scala
@route("index")                                   // → TopPageHandler.index
@route("test/read.cgi/[bbs]/[key]/index")         // → ThreadPageHandler.index
@route("test/read.cgi/[bbs]/[key]/[range]/index") // → ThreadPageHandler.range
@route("[bbs]/kako/index")                        // → ArchivePageHandler.bands
@route("[bbs]/kako/[band]/index")                 // → ArchivePageHandler.threads
```

- コンポーネントの props（Scala の case class。SSR 専用で島には渡さない）

```scala
final case class ThreadPageProps(
    boardTitle: String,
    page: ThreadPage,
    postingForm: PostingFormProps,   // threadKey = key、returnPath = /test/read.cgi/{bbs}/{key}/
    session: Option[SessionView],
    authEnabled: Boolean
)
final case class ArchiveBandsProps(board: BoardId, boardTitle: String, bands: Vector[ArchiveBand])
final case class ArchiveThreadsProps(board: BoardId, boardTitle: String, band: String, threads: Vector[ArchivedThread])
```

3.4 関数の組み合わせ

```scala
// ReadingService.thread
def thread(board: BoardId, key: ThreadKey, range: ReadRange)(using src: ThreadDatSource): Future[ReadingResult[ThreadPage]] = {
  val owner = ownerOf(board, key)
  src.publicDat(owner, key).map { dat =>
    dat.flatMap(DatThread.parse) match {
      case None => ReadingResult.NotFound
      case Some(thread) => ReadingResult.Found(ThreadPage(board, owner, key, thread, range, ReadRange.select(thread.posts, range)))
    }
  }
}

// ThreadPageHandler（index は range = ReadRange.All、range は ReadRange.parse の None を 404）
def render(c: HonoContextFacade, rawBbs: String, rawKey: String, range: Option[ReadRange]): js.Promise[Response] = {
  val parsed = for {
    board <- BoardId.create(rawBbs).toOption
    key   <- Option.when(rawKey.matches("^[0-9]{10}$"))(rawKey).flatMap(ThreadKey.parse(_).toOption)
    r     <- range
  } yield (board, key, r)
  parsed match {
    case None => notFound(path)
    case Some((board, key, r)) =>
      // 以下 3 つは並行に開始する
      val pageF     = ReadingService.thread(board, key, r)
      val settingsF = BoardRepository.getBoardSettings(board, c.env)
      val sessionF  = SessionReader.fromRequest(c)
      for {
        page     <- pageF
        settings <- settingsF
        session  <- sessionF
        res      <- page match {
          case ReadingResult.NotFound => migrationOrNotFound(...)   // 旧ドメインかつ DomainMigration.key なら移行案内の dat を DatThread.parse して表示（DatHandler と同じ条件）
          case ReadingResult.Found(p) => c.renderPage(ThreadPageComponent(...).rawElement, RenderProps(title = p.thread.title, authModal = ...)).toFuture
        }
      } yield withCacheHeaders(res, authEnabled)   // BoardHandler と同じ
  }
}

// ReadingService.archiveThreads
def archiveThreads(board: BoardId, band: String)(using src: ArchiveIndexSource) =
  for {
    removed <- src.removed(board)
    text    <- src.bandThreads(board, band)
  } yield text.fold(ReadingResult.NotFound)(t => ReadingResult.Found(ArchiveListing.threads(t, removed)))
```

- `ArchivePageHandler.bands/threads`・`TopPageHandler.index` も同じ形（パス検証 → サービス → `c.renderPage` → キャッシュヘッダー）。`TopPageHandler` はストレージを読まず、`SessionReader` のみ使う（ヘッダーのログイン表示のため）。
- 板名（`BBS_TITLE`）は `BoardRepository.getBoardSettings` の既存の既定値（`???＠3ch掲示板`）をそのまま使う。

3.5 業務ロジック

- dat 行の分解（`DatThread.parse`）
  - `name<>mail<>date<> message <>title` の 5 フィールド。message の前後の空白 1 つずつ（Monazilla 形式の区切り）を除いて `PostBody.parse` に渡す。
  - title は第 1 行のもののみ使う。
  - 行番号はファイル中の行の順（1 始まり）。旧データ取り込み時の「あぼーん」行も 1 行として数える（番号を詰めない）。
- 本文の変換（`PostBody.parse`）。dat の本文は投稿時に `FormSanitizer` で HTML エスケープされ、改行が `<br>` になっている。旧データには他のタグが含まれ得る。
  1. `<br>`（大文字小文字・`<br/>`・`<br />` を含む）で分割し、間に `LineBreak` を入れる。
  2. 各断片から `<...>` のタグを除去する（タグの中身は捨て、表示しない）。
  3. 実体参照を復元する：`&lt;` `&gt;` `&amp;` `&quot;` `&#39;` `&apos;` と数値参照（`&#NNN;`、`&#xHH;`。サロゲート・制御文字・範囲外は復元せずそのまま）。それ以外の名前付き参照はそのまま残す。
  4. 復元後の文字列から、旧 3chiko.html と同じ規則でトークンを切り出す。
     - アンカー：`>>` の直後に数字 1 桁以上（`>>([0-9]+)`）。`number` が 1 以上のときだけ `Anchor`。
     - URL：`https?://[\w!?/+\-_~;.,*&@#$%()'\[\]]+`（旧画面の正規表現と同じ文字クラス）。
     - それ以外は `Text`。
  - 表示側は `Text` を React のテキストとして出す（再エスケープされる）。`dangerouslySetInnerHTML` は使わない。
- `PostBody.plain`：上記 2・3 のみ行い、`<br>` は空白 1 つにする。name・mail・date・title・過去ログのタイトルに使う。
- 名前欄の表示：mail が空でなければ `<a href={"mailto:" + mail}>` で名前を囲む（旧画面と同じ）。href は React が属性エスケープする。mail が空なら名前を強調表示のみ。
- アンカーのリンク先：`visible` に含まれる番号なら `#{n}`、含まれなければ `/test/read.cgi/{bbs}/{key}/{n}/`。
- URL のリンク：`<a href={href} rel="nofollow ugc noopener noreferrer">`。`target` は付けない（旧画面と同じく同じタブ）。
- 範囲の解析（`ReadRange.parse`）。2ch 系 read.cgi の慣例のうち次の形だけ受け付ける（7.3 Q2）。
  - `{n}` → `Single(n)`、`{a}-{b}` → `Between(a, Some(b))`、`{a}-` → `Between(a, None)`、`-{b}` → `Between(1, Some(b))`、`l{n}` → `Latest(n)`。
  - 数値は 1〜99999 の十進。`a > b` は None。それ以外の形（`n` 接尾辞、カンマ区切り等）は None（404）。
- 範囲の適用（`ReadRange.select`）：`Latest(n)` は第 1 レスと最後の n 件（重複なし、番号順）。それ以外は番号の範囲で絞り込む。結果が空でも 200 とし、「該当するレスはありません」を表示する（4.4）。
- 帯一覧（`ArchiveListing.bands`）：先頭行を除き、`^[0-9]{4}<>` で始まる行のみ。並び順はファイルの順。
- 帯ごとの一覧（`ArchiveListing.threads`）：`ArchiveHandler.year` と同じ条件（6 フィールド以上、key が 10 桁、`removed` に含まれない）。

# 4. UI・画面項目

4.1 UI

- 共通
  - 板 top と同じ `HeaderComponent`（`SiteHeaderJs` 島。ログイン表示）と `FooterComponent` を使う。右サイドバー（`RightSidebarComponent`）は使わない（「新着レス一覧」が ComingSoon のプレースホルダーであるため。7.3 Q5）。
  - Tailwind のクラスで書き、角丸は使わない（AGENTS.md）。全体の背景は `#fafafa`、スレッド本文の領域は `#EFEFEF`（#17 コメント）。
  - レスポンシブ：本文領域は `max-w-[960px]` の中央寄せ 1 カラム。幅 480px 以下では余白を詰める（板 top の既存の区切りに合わせる）。
  - JavaScript が無くても閲覧できる（SSR のみで本文・リンク・範囲切り替えが動く）。書き込み欄は板 top と同じく `details`/`summary` の SSR 表示で、JS 無しでもフォーム送信できる（`PostingFormJs` の既存挙動）。
- read.cgi（モック `3ch-board-thread-v2.html` のスレッド画面を、クライアント側機能を除いて SSR で再現する）

```text
┌ ヘッダー（SiteHeaderJs）──────────────────────────────┐
│ 3ちゃんねる › {板名}                         （パンくず） │
│ {スレッドタイトル}                               (h1)     │
│ {板名} · {レス数}レス                                    │
│ [← スレ一覧] [全部] [最新50] [1-100]        （リンク）   │
├ 本文（#EFEFEF）────────────────────────────────────┤
│ 1 名前：{名前(mail があれば mailto リンク)} ：{日付・ID} │
│   {本文（改行・>>n・URL リンク）}                        │
│ 2 ...                                                    │
├─────────────────────────────────────────┤
│ ▶ レスを書き込む（details。PostingFormJs、threadKey 付き）│
├ フッター ────────────────────────────────────────┤
```

- 過去ログ倉庫の一覧

```text
３ちゃんねる 過去ログ倉庫 / {板名}
[{板名}に戻る] [板一覧に戻る]
┌ 倉庫番号 ┬ 初スレ ┬ subject.txt ┐
│ {band}（/{bbs}/kako/{band}/ へのリンク） │ {firstKey} │ subject.txt へのリンク │
```

- 帯ごとのスレッド一覧

```text
３ちゃんねる 過去ログ倉庫 ({板名}) {band}
[掲示板に戻る] [板一覧に戻る] [過去ログ倉庫に戻る]
{key} {タイトル（read.cgi へのリンク）}
...
スレッド数 = {件数}
```

- トップページ：旧 3chiko.html のトップページと同じ内容（タイトル「[3ch] ３ちゃんねる掲示板へようこそ」、リンク一覧、利用規約、削除ガイドライン、投稿の心得、注意書き）を、ヘッダー・フッター付きのレイアウトで表示する。文面とリンク先は変えない（7.3 Q6）。
- コンポーネント構成

```text
ThreadPageComponent
  HeaderComponent / Breadcrumbs（内部関数） / ThreadActions（内部関数）
  PostList → PostItem（DatPost）→ PostBodyView（BodyToken）
  PostingFormJs（島。既存）
  FooterComponent
ArchivePageComponent（bands / threads の 2 関数）
TopPageComponent（リンク一覧は VDOM、規約等の長文は信頼できる定数 HTML。7.2）
```

4.2 画面項目

［スレッドタイトル］
- 表示・入力形式：h1 テキスト。`<title>` も同じ文字列（旧画面と同じくタイトルのみ）
- データ型：String
- データ取得元・設定先：`DatThread.title`
- 表示・入力条件：常時
- 初期値：なし
- 入力制約：該当なし（表示のみ）

［板名・パンくず］
- 表示・入力形式：テキストとリンク（`/{bbs}/`）
- データ型：String
- データ取得元・設定先：`SETTING.TXT` の `BBS_TITLE`（既定値は既存どおり）
- 表示・入力条件：常時
- 初期値：`BoardRepository` の既定値
- 入力制約：該当なし

［レス数］
- 表示・入力形式：テキスト
- データ型：Int
- データ取得元・設定先：`DatThread.posts.size`
- 表示・入力条件：常時
- 初期値：なし
- 入力制約：該当なし

［表示範囲リンク（全部・最新50・1-100・スレ一覧へ）］
- 表示・入力形式：リンク
- データ型：URL
- データ取得元・設定先：`/test/read.cgi/{bbs}/{key}/`、`.../l50/`、`.../1-100/`、`/{bbs}/`
- 表示・入力条件：常時。現在の範囲に対応するリンクは `aria-current="page"`
- 初期値：なし
- 入力制約：該当なし

［レス（番号・名前・日付・本文）］
- 表示・入力形式：article（`id="{番号}"`）。番号、名前（mailto リンクまたは強調）、日付欄（ID・スレ主表示等を含む dat の日付フィールドそのまま）、本文
- データ型：`DatPost`
- データ取得元・設定先：`ThreadPage.visible`
- 表示・入力条件：範囲内のレスのみ
- 初期値：なし
- 入力制約：該当なし

［書き込み欄］
- 表示・入力形式：`details`/`summary`（「レスを書き込む」）内の `PostingFormJs` 島
- データ型：`PostingFormProps`（`threadKey` = key、`returnPath` = `/test/read.cgi/{bbs}/{key}/`、`bbs` = 要求の板）
- データ取得元・設定先：送信先は既存の `/test/bbs.cgi`
- 表示・入力条件：常時（書き込み可否はサーバーの投稿処理が判定する。画面で可否を判定しない）
- 初期値：島の既存挙動
- 入力制約：島・サーバーの既存の検証

［過去ログ倉庫の帯一覧の行］
- 表示・入力形式：表の行（倉庫番号リンク、初スレ番号、subject.txt リンク）
- データ型：`ArchiveBand`
- データ取得元・設定先：`{bbs}/thread/subject.txt`
- 表示・入力条件：常時
- 初期値：なし
- 入力制約：該当なし

［帯ごとの一覧の行・スレッド数］
- 表示・入力形式：番号とタイトルのリンク、末尾に件数
- データ型：`ArchivedThread`、Int
- データ取得元・設定先：`{bbs}/thread/{band}/subject.txt` − `getRemoved()`
- 表示・入力条件：常時
- 初期値：なし
- 入力制約：該当なし

4.3 イベント・操作

［範囲リンク・アンカー・URL の選択］
- 発生条件：リンクの選択
- 呼び出す関数・API：通常のページ遷移（GET）またはページ内リンク `#n`
- 画面への反映：SSR の新しいページ、または該当レスへのスクロール
- 画面遷移：read.cgi（範囲違い）、外部 URL

［書き込み］
- 発生条件：書き込み欄の送信
- 呼び出す関数・API：既存 `PostingFormJs` → `/test/bbs.cgi`
- 画面への反映：既存挙動（JS 無しは bbs.cgi の結果画面から read.cgi へ戻る。投稿後のレス追記は対象外）
- 画面遷移：既存挙動

4.4 画面状態

- 初期表示：SSR で完成した HTML を返す。クライアントでの追加取得は無い。
- データ取得中：該当なし（SSR のため）。
- 正常表示：4.1 のとおり。
- データなし：
  - スレッドが存在しない・非表示：404（`PublicText.respond404`）。
  - 範囲内にレスが無い：200 で「該当するレスはありません」と範囲リンクを表示。
  - 過去ログの subject.txt が無い：404。ファイルはあるが行が 0 件：200 で空の表（帯一覧）／「スレッド数 = 0」（帯ごと）。
- 入力・編集中：書き込み欄のみ（既存島）。
- エラー時：5 章。

# 5. 異常系

［不正なパス（板名・スレッド番号・帯・範囲）］
- 発生箇所：各ハンドラのパス検証
- 発生条件：`BoardId.create` 失敗、key が 10 桁の数字でない・`ThreadKey.parse` 失敗、band が 4 桁の数字でない、`ReadRange.parse` が None
- エラー型・例外：Option/Either の失敗（例外は使わない）
- 処理継続・中断：ストレージを読まずに中断
- 利用者への通知：404 画面（パスは HTML エスケープして表示。`BoardHandler.notFound` と同じ）
- データ・システム状態への影響：なし
- 復旧方法：正しい URL へ

［スレッドが無い・非表示・削除済み］
- 発生箇所：`ReadingService.thread`
- 発生条件：`publicDat` が None、または `DatThread.parse` が None
- エラー型・例外：`ReadingResult.NotFound`
- 処理継続・中断：中断（旧ドメインかつ `DomainMigration.key` の場合のみ移行案内を表示）
- 利用者への通知：404
- データ・システム状態への影響：なし
- 復旧方法：該当なし

［Thread DO・R2・Board DO の呼び出し失敗］
- 発生箇所：リポジトリ（ポート実装）
- 発生条件：DO の例外、R2 の障害
- エラー型・例外：失敗した Future
- 処理継続・中断：中断
- 利用者への通知：500（板 top と同じく hx4s/Hono の既定のエラー応答。内部情報は出さない）
- データ・システム状態への影響：なし（読み取りのみ）
- 復旧方法：再読み込み

［dat の一部の行が壊れている］
- 発生箇所：`DatThread.parse`
- 発生条件：フィールド数不足
- エラー型・例外：例外にしない
- 処理継続・中断：継続。その行は番号を保った空レスとして表示
- 利用者への通知：空のレス
- データ・システム状態への影響：なし
- 復旧方法：管理者が dat を修正（既存手順）

［SETTING.TXT・セッションの取得失敗］
- 発生箇所：`BoardRepository.getBoardSettings`、`SessionReader.fromRequest`
- 発生条件：既存処理の失敗時の挙動に従う（設定は既定値にフォールバックする既存挙動）
- エラー型・例外：既存
- 処理継続・中断：既存と同じ
- 利用者への通知：既存と同じ
- データ・システム状態への影響：なし
- 復旧方法：既存と同じ

# 6. 非機能要件

性能・スケーラビリティ
- read.cgi は 1 要求につき Thread DO 1 回・R2（SETTING.TXT）1 回・（認証有効時）セッション読み取り。旧 3chiko.html はブラウザが dat を別要求で取得していたので、DO の読み取り回数は同じ。並行に開始する（3.4）。
- 大きなスレッド（1000 レス超もあり得る。自動 dat 落ちは無い方針）では HTML が大きくなる。既定は全件表示（旧画面と同じ）とし、範囲指定で軽くできるようにする（7.3 Q3）。
- 新しい島は追加しないため、クライアントバンドルは増えない。サーバーバンドルの増分は解析とコンポーネントのみ（#59 の観点で、ビルド後の `dist/index.js` のサイズ差を PR に記録する）。

可用性・信頼性
- 読み取りのみで、失敗時は 500。部分的な失敗（SETTING.TXT）は既存の既定値。

セキュリティ
- dat 由来の文字列はすべて「タグ除去・実体参照の復元 → React のテキストとして再エスケープ」で表示し、`dangerouslySetInnerHTML` を使わない（旧画面は `innerHTML` だった）。リンクは http/https と mailto のみ生成する。
- トップページの長文は、ソースに含まれる定数 HTML のみを生 HTML として挿入する（利用者入力を含まない）。
- 404 画面のパスは HTML エスケープする。
- 認証・認可：閲覧は公開。書き込みの認可は既存の bbs.cgi が行う。セッションはヘッダー表示にのみ使い、HTML・島の props に秘匿情報を出さない（既存 `SessionView` の範囲）。

保守性・拡張性
- 解析は common の純粋関数にし、JVM でも単体テストできる。将来のスレッドフィード（#12）・投稿後のレス追記で再利用できる。
- ポートを介すため、Phase 2 の SQLite Thread DO への移行（#72）時はポート実装の差し替えで済む。

互換性
- URL・末尾スラッシュの扱いを維持。`/{n}/` 形式（`AccountPostView` が生成）は 404 から表示可能になる。
- Monazilla 向けの応答は不変（`DatHandler` の既存テストで確認）。

アクセシビリティ
- 見出し構造（h1 = スレッドタイトル）、`lang="ja"`（既存レンダラ）、リンクのテキスト、`aria-current`。色だけに依存しない。

運用・監視
- 既存のログ方針に従い、新しいログは追加しない。

リソース・コスト
- `/` が静的配信から Worker の SSR になるため、トップページへの要求ごとに Worker の CPU 時間が加わる（ストレージ読み取りは無い）。

# 7. その他

7.1 テスト観点

- 正常系
  - `DatThread.parse`：5 フィールドの通常行、複数行、末尾改行の有無、title が第 1 行から取られる。
  - `PostBody.parse`：`<br>` の各表記、`&gt;&gt;12` → `Anchor(">>12", 12)`、URL（`&amp;` を含むクエリ）、アンカーと URL と文字列の混在、日本語。
  - `ReadRange.parse/select`：`5`、`1-100`、`50-`、`-10`、`l50`（第 1 レスを含み重複しない）、全件。
  - `ArchiveListing`：帯一覧、帯ごと（削除済みの除外、6 フィールド未満の除外）。
  - ハンドラ（`DurableTestKit`・`HandlerTestKit` を使う Scala テスト）：read.cgi の 200・タイトル・レス・アンカーのリンク先、全板共通スレを他板 URL で表示、過去ログ 2 画面、トップページ。
  - SSR・hydration：`IslandTestExports` に read.cgi の描画を追加し、`tests/board-top-hydration.test.js` と同じ方法で `PostingFormJs` が hydration エラー無しで動くことを確認する。
  - ルート解決：workerd の統合テスト（`tests/monazilla-routing.integration.test.js` と同じ形）で、`/`、`/test/read.cgi/{bbs}/{key}/`、`.../l50/`、`/{bbs}/kako/`、`/{bbs}/kako/{band}/` が新しいハンドラに届き、`/{bbs}/kako/subject.txt`・`/{bbs}/kako/{band}/subject.txt`・`/{bbs}/dat/{key}.dat`・`/test/bbs.cgi`・板 top が従来どおりであること。末尾スラッシュ無しがリダイレクトされること。
- 異常系
  - 不正な板名・key（9 桁、11 桁、英字）・band（3 桁）・範囲（`0`、`5-3`、`abc`、`l0`）→ 404。
  - dat が空・Thread DO が非表示 → 404。旧ドメインの `DomainMigration.key` → 移行案内。
  - subject.txt が無い → 404。DO・R2 の失敗 → 500。
- 境界値：範囲の上限 99999、`l` の件数がレス数以上、レス 1 件のスレッド、空の本文、フィールド不足行。
- 業務ルール：XSS（本文・名前・メール・タイトルに `<script>`、`&lt;script&gt;`、`javascript:` を含む mail、`"` を含む URL）が実行可能な HTML にならない。二重エスケープ（`&amp;lt;`）が出ない。
- 不変条件：表示するレスの番号は dat の行番号と一致する。
- 状態遷移：該当なし。
- データ整合性：read.cgi の内容が同じ `getPublicData` の dat と一致する。
- 並行実行：該当なし（読み取りのみ）。
- 既存機能への影響：`sbt test` 全体、`npm test`（pretest・生成物チェック含む）、`PublicRoutesSuite` の書き換え、`DatHandler` の既存テストが変わらず成功、`app/` の再生成差分の確認（手書きファイルの保全）。

7.2 設計上の判断

- 検討事項：本文の安全な表示方法
  - 採用案：dat の本文をトークン列に解析し、React のテキスト・要素として出す。
  - 代替案：dat の HTML（エスケープ済み）を `dangerouslySetInnerHTML` で出し、正規表現でリンクを足す（旧画面・#7 の投稿結果画面と同じ方式）。
  - 採用理由：旧データに想定外のタグが含まれ得るため、生 HTML の挿入は XSS の危険がある。トークン化すれば `>>n`・URL の判定を純粋関数でテストでき、#12 で再利用できる。
- 検討事項：解析処理の置き場所
  - 採用案：common の `domain/thread`・`domain/archive`。
  - 代替案：bbs の `domain/` または components 内。
  - 採用理由：プラットフォームに依存しない規則であり、将来クライアント側（投稿後の追記・#12）でも使う見込みがあるため（AGENTS.md「platform-independent rules belong in common/」）。
- 検討事項：ルーティング
  - 採用案：`Main.scala` の `@route` で生成ルートにする（`/` も含む）。
  - 代替案：`PublicRoutes` の分岐から新しいハンドラを呼ぶ。
  - 採用理由：#73・#76 の宣言的ルーティングの方針に沿い、`PublicRoutes` の手動分岐を減らす。
- 検討事項：トップページの長文
  - 採用案：リンク一覧と見出しは VDOM、規約・ガイドライン本文は現行の HTML 断片を定数として生 HTML で挿入。
  - 代替案：全文を VDOM DSL に書き直す。
  - 採用理由：約 30KB の旧式 HTML（`font`・`table` 等）を手で変換すると誤りが入りやすく、文面を変えない要件の確認が難しい。定数で利用者入力を含まないため安全性は保てる。文面の整理・再デザインは別途判断（7.3 Q6）。
- 検討事項：`components/ThreadComponent.scala` の扱い
  - 採用案：`ThreadPageComponent` に置き換えて削除する。
  - 代替案：拡張して使う。
  - 採用理由：本文をプレーンテキストとして扱う前提が dat の形式と合わず、`more` 等の未使用の項目がある。#45 と重複しないよう、本 Issue で置き換えと同時に削除する。

7.3 未決事項・確認事項

- Q1. 「全廃」の範囲：`PublicRoutes` の TODO にある「3chiko.html は `webclient=3chiko` の場合のみ残す」案は採らず、3chiko.html を完全に削除してよいか。
  - 選択肢：A. 完全に削除する。B. `?webclient=3chiko` のときだけ旧画面を返す。
  - 推奨：A。Issue の題名が「3chiko.html全廃」であり、`webclient` の分岐は現在どこにも実装されていない。B は旧クライアントの保守（inline script・同期 XHR）を残すことになる。
- Q2. read.cgi の範囲指定の受け付け：
  - 選択肢：A. 範囲指定を受け付けない（旧画面と同じ。全件のみ）。B. 3.5 の 5 形式（`{n}`、`{a}-{b}`、`{a}-`、`-{b}`、`l{n}`）を受け付ける。C. B に加えて `n` 接尾辞（第 1 レスを除く）なども受け付ける。
  - 推奨：B。`AccountPostView` が既に `/{n}` 形式のリンクを生成しており現在 404 になっていること、モックの「最新50」を JS 無しで実現できること、大きなスレッドの負荷を下げられること。C は使われている根拠が無い。
- Q3. 既定の表示件数：
  - 選択肢：A. 全件（旧画面と同じ）。B. 第 1 レス＋最新 50 件などに制限する（モックは最新 30 件＋追加読み込み）。
  - 推奨：A。追加読み込みは JS の島が必要で本 Issue の範囲外。範囲リンクで軽い表示に切り替えられる。B は #12（スレッドフィード流用）の検討と合わせて決めるのがよい。
- Q4. モックのクライアント側機能（スレ内検索、表示設定、返信・番号コピー、さらに古いレス、おすすめサイドバー、1000 レス到達の注意）：
  - 推奨：本 Issue では実装しない（新しい島とバンドル増を伴うため）。必要なら別 Issue に分ける。1000 レス到達の注意は書き込み可否の方針（自動 dat 落ち無し）と関わるため、文言を決めてから追加する。
- Q5. 右サイドバー：
  - 推奨：read.cgi・過去ログ・トップページでは使わない。「新着レス一覧」が ComingSoon のプレースホルダーであり、新しい公開ページにプレースホルダーを増やさないため。板 top と見た目を揃えたい場合は、#12 の実装後に追加する。
- Q6. トップページの内容：
  - 選択肢：A. 旧画面の文面・リンクをそのまま移す（リンク先 `https://www.3ch.io/html/...` 等も変えない）。B. 新しいポータル（板一覧・新着スレ等）にする。
  - 推奨：A。Issue にトップページの新しい内容の指定が無い。リンク先の一部（`/html/` 配下）がこの Worker で配信されていない可能性があるが、変更は別途判断とし、実装時に存在を確認して PR に記録する。
- Q7. `/` のルーティング：手書きの `app/routes/index.ts`（`app.all('/')`）を削除し、`@route("index")` の生成ルートに置き換えてよいか。
  - 推奨：置き換える。生成ルートは GET のみになるが、`/` への GET 以外は現在も 3chiko.html を返しているだけで、置き換え後は `app.all("*")` → `PublicRoutes` の 404 になる。手書きファイルの削除は生成マーカーを確認して行う（AGENTS.md）。
- Q8. キャッシュ：
  - 推奨：板 top と同じ（認証有効時のみ `private, no-cache` と `Vary: Cookie`、それ以外はヘッダー無し）。エッジキャッシュ（`s-maxage`）は、ログイン表示と書き込み直後の反映に影響するため本 Issue では入れない。性能改善は #14・#59 で扱う。
- Q9. 配色：#17 コメントの「ヘッダーの赤系の下線を `#646464` の 0.5px にする」は全画面共通の `HeaderComponent` の変更になる。また「（スレの背景を）角丸くして囲う？」は AGENTS.md の角丸を使わない方針と異なる。
  - 推奨：本 Issue では背景色（全体 `#fafafa`、スレッド本文 `#EFEFEF`）のみ反映し、角丸は使わない。ヘッダーの下線は全画面に影響するため、承認があれば本 Issue で変更する（承認が無ければ変更しない）。
- Q10. read.cgi の UI の参照先：#17 コメントは「UI は（hayabusa4.3chan.jp の）read.cgi に合わせる」、#12 コメントは「スレッドフィード UI は `3ch-board-thread-v2.html` のとおり」、#31 は「スレッドフィード流用」としている。
  - 推奨：レスの行の構成（番号・名前・日付の 1 行目、本文）は従来の read.cgi に合わせ、余白・文字サイズ・範囲リンクの配置はモックに合わせる（4.1 の図）。細部は実装後のスクリーンショットで確認する。
- Q11. `wrangler.jsonc` の `assets`（`binding: "ASSETS"`、`html_handling: "none"`）：
  - 推奨：静的ファイル（`/static/*`）の配信に必要なため `assets` は残し、3chiko.html に関するコメントのみ更新する。`ASSETS` binding・`Fetcher` 型・`html_handling` の整理は、他に使っていないことを確認したうえで別 Issue とする（設定変更を本 Issue に混ぜない）。

7.4 特記事項

- 実装は次の単位で分割し、それぞれビルド・テストを通してから push する。
  1. common の解析（`DatThread`、`PostBody`、`ReadRange`、`ArchiveListing`）と単体テスト
  2. read.cgi（ポート・リポジトリ・サービス・ハンドラ・コンポーネント・ルート、`DatHandler` の読み出し共通化、hydration テスト）
  3. 過去ログ倉庫の 2 画面
  4. トップページ（`/` の生成ルート化）
  5. 3chiko.html・`LegacyFrontend`・`PublicRoutes` の分岐・`ThreadComponent` の削除、`PublicRoutesSuite` の更新、ドキュメント更新（AGENTS.md のレイアウト表と §3 の記述、`docs/handler-rendering.md`、`docs/global-thread.md`、`docs/現行システム仕様書.md` の注記、`wrangler.jsonc` のコメント）
- 専ブラの実機確認は不要（Monazilla 向け応答を変更しないため）。Web 画面は wrangler dev で PC・スマートフォン幅のスクリーンショットを PR に添付する。
- 設計からの差分・実装進捗はここに追記する。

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

（セルフレビュー・サブエージェントレビュー後に追記）
