詳細設計書：BBSMENU（/bbsmenu.html）への更新の反映

- 設計者：Claude（夜間タスク）
- 関連Issue：#50（関連：#10 管理画面 SPA 化、#72 次世代ストレージ）
- 関連する機能要件・外部設計：
  - Issue #50「[バグ] BBSMENUへの更新が反映されない」（本文は「キャッシュの問題か？」のみ）
  - PR #119 の暫定方針コメント（2026-12-16、Q1〜Q9 への回答）
  - docs/既知不具合台帳.md KB-05（HTTP ヘッダ）、KB-07（headline の ETag 競合）
  - docs/現行システム仕様書.md §10 の `/bbsmenu.html` 行（Cache API、`max-age=60, s-maxage=60`）
  - AGENTS.md §5（Monazilla 互換・Shift_JIS 出力の維持）

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - 板一覧（BBSMENU）`/bbsmenu.html` に、板名の変更・板の並び・更新日の更新が、妥当な時間内（最大約 2 分）に Web ブラウザと専ブラの双方へ反映されるようにする。
  - 実際に観測された更新の種類とクライアントは未確認（Q1 回答）。原因を断定せず、1.2 の原因候補 C1〜C5 をすべて対処し、「板名変更」「板の並び」「更新日」のそれぞれを「通常の GET」と「条件付き GET」で再現・確認するテストを用意する。
- 入出力
  - 入力：`GET /bbsmenu.html`（`If-None-Match`・`If-Modified-Since` 任意）。データ源は R2 `headline.txt`。
  - 出力：Shift_JIS の HTML。200 には `Cache-Control`・`ETag`・`Last-Modified` を付ける。条件に合えば 304（同じ 3 ヘッダー、本文なし）。
  - `Last-Modified` は `headline.txt` 1 行目の UNIX 秒を HTTP 標準の GMT 形式で出す。本文の「更新日」は同じ時刻を JST で表示する（Q3 回答）。
  - 管理画面 `POST /admin/board?bbs={bbs}`（`action=save`）：`BBS_TITLE` が headline の形式に合わなければ保存を拒否する（Q6 回答）。保存後、BBSMENU の板名へ反映する（C3 対処）。
- 業務ルール
  - BBSMENU の板の並びと板名は `headline.txt` の 2 行目以降（`板ID<>板名<>最終更新<>key<>本文抜粋`）に従う。並びは「sage でない最終投稿が新しい板順」で、これは v5 から変えない。
  - headline に書く板名は板の `SETTING.TXT` の `BBS_TITLE`（板レベルの正本）だけとし、スレ設定の `BBS_TITLE` は使わない（Q8 回答）。
  - 板名は headline の既存形式に合う値（空でなく、`<>`・改行（CR/LF）を含まない）に限る。管理画面の保存で拒否し、既に保存されている不正な値は headline に書かない（Q6 回答。不正値の扱いは Q11）。`BBS_TITLE` が未設定のときは従来どおり `undefined`。
  - 専ブラが読み取る HTML の構造（カテゴリ見出し・板リンク・改行）は変えない。HTML への出力は従来どおりエスケープする。
- 制約事項
  - Monazilla 互換：本文のバイト列は「更新日」の時刻部分（JST 化）を除き変えない。200／304 の条件付き応答は維持する。
  - 保存形式：`headline.txt` の形式（1 行目 UNIX 時刻、以降 5 項目の行）は変えない。新しいストレージキーを追加しない。
  - #72 で BBSMENU の正本が変わる予定のため、旧 R2（headline.txt）連携の改修は小さく限定する（7.4）。
- 対象範囲
  - 対象：`BbsMenuHandler` のキャッシュ・条件付き応答、更新日の JST 表示、管理画面保存時の板名検証と headline 板名同期、投稿時の headline 板名を板レベルに限定、テスト、運用手順と KB 台帳の記録。
  - 対象外：
    - `headline.txt` の ETag 競合による投稿時の更新ドロップ（KB-07。#72/#14）
    - 投稿の無い新設板を BBSMENU に出すこと（Q4 回答：#72 の板ディレクトリまで現状維持）
    - `/headline/subject.txt`・`/{bbs}/subject.txt`・`/{bbs}/kako/subject.txt` のキャッシュヘッダー（Q5 回答：別 Issue）
    - 管理画面の同期失敗の画面表示（Q7 回答：別途）
    - 管理画面 POST の Origin/CSRF 検査（別 Issue 候補）

1.2 既存実装

- 関連するクラス・モジュール・関数
  - `bbs/src/main/scala/io/_3ch/bbs/handler/monazilla/BbsMenuHandler.scala`：`@route("bbsmenu.html")`。`PublicRequest.cached` で Cache API（`caches.default`）を通し、R2 `headline.txt` から `BbsMenuView` を描画、`MonazillaRenderer.respond` で応答。`extra = Seq("max-age" -> "60", "s-maxage" -> "60")`。
  - `bbs/src/main/scala/io/_3ch/bbs/handler/PublicRequest.scala` `cached`：キーは `new Request(url, request)`。当たればそれを返し、外れれば処理して 200 のときだけ `cache.put`。
  - `bbs/src/main/scala/io/_3ch/bbs/handler/Responses.scala` `plain`：`If-Modified-Since` 以前なら 304（`Last-Modified` だけ付ける）。200 の `Last-Modified`・`Accept-Ranges` は `kind == "plain"` のときだけ付け、HTML（BBSMENU）の 200 には付かない。`extra` は同名ヘッダーを消してから追加する。
  - `common/src/main/scala/io/_3ch/common/domain/posting/ArchiveIndexText.scala` `headline`：投稿時に先頭へ板の行を足し、同じ板の旧行を除き、1 行目を投稿時刻にする。板名はそのまま連結する。
  - `bbs/src/main/scala/io/_3ch/bbs/service/posting/PostingService.scala` `updateHeadline`：sage でない投稿のときだけ `headline.txt` を更新。板名は `context.settings.get("BBS_TITLE")`。返信ではスレ設定を重ねた設定（`context.settings.merged(snapshot.settings)`）なので、スレ設定の `BBS_TITLE` が板名を上書きし得る。板レベルの設定は同じ処理内の `board.settings`（`PostingBoard`）にある。
  - `bbs/src/main/scala/io/_3ch/bbs/repository/BoardRepository.scala` `getBoardSettings`：`BbsSettings.create(text, BoardId)` で `SETTING.TXT` を解析（`<DIR_NAME>` 置換あり）。
  - `bbs/src/main/scala/io/_3ch/bbs/repository/ArchiveIndexRepository.scala`：`read`（ETag 付き）、`writeIndex`（条件付き・成否を返す）、`writeHeadline`（成否を返さない）。
  - `bbs/src/main/scala/io/_3ch/bbs/handler/AdminHandler.scala` `/admin/board` `save`：`ThreadCreationSettings` の検証後に `head.txt` と `SETTING.TXT` を R2 に保存するだけで、`headline.txt` には触れない。成功時は 303 で同じ画面へ戻り、結果表示の画面は無い。例外は共通の 400「処理できませんでした」画面になる。
  - `bbs/src/main/scala/io/_3ch/bbs/views/BbsMenuView.scala`：scalajs-react の VDOM で描画するため、板名はテキストとしてエスケープされる。更新日はハンドラが `toLocaleString("ja-JP")`（Workers の既定タイムゾーンは UTC）で整形した文字列。
- 現状の実装・仕様（「反映されない」原因候補。どれが実際の原因かは断定しない）
  - C1（キャッシュヘッダー）：`Cache-Control` が無く、非標準の `max-age`／`s-maxage` ヘッダーだけを出す（KB-05 は「固定済」だが、BBSMENU はテストで裸ヘッダーが固定されたまま）。鮮度を明示しないため、Workers Cache API の保持期間が `Cache-Control` で決まらない（既定の保持期間は未確認、7.4）。現行の 200 には `Last-Modified` も無いのでブラウザのヒューリスティック鮮度（RFC 9111 §4.2.2）は通常働かないが、C5 の対処で `Last-Modified` を付けると働き得るため、`Cache-Control` と同時に直す必要がある。
  - C2（既存キャッシュ）：Cache API のエントリは無効化されない。応答ヘッダーを直しても、修正前に入ったエントリはキーが同じなので残る。
  - C3（板名の同期なし）：管理画面で `BBS_TITLE` を変えても、その板で sage でない投稿があるまで `headline.txt` の板名は古いまま。`Last-Modified` も進まない。
  - C4（更新日の表示）：「更新日」が UTC の時刻で表示され、JST の利用者には 9 時間古く見える。
  - C5（検証子）：200 に `Last-Modified`・`ETag` が無いため、クライアントは正しい条件付き GET ができない。一方 `If-Modified-Since` は秒単位でしか比べないため、`Last-Modified` と同じ秒の値で 304 を返すと、同じ秒の 2 回目以降の更新が届かない（7.2 D11）。
  - 参考：スレ設定の `BBS_TITLE` を持つスレへの返信で、BBSMENU の板名がスレの値に変わる（Q8 回答で不整合と判断）。
  - 参考：板の追加は、その板で最初の sage でない投稿があるまで BBSMENU に出ない（v5 と同じ）。投稿時の ETag 競合で `headline.txt` の更新が落ちる（KB-07）。
  - 参考：Issue 起票（2026-11-04）時点では R2 の手動 `bbsmenu.html` を優先する経路（v5 由来、`cache-control: no-store`）が残っていた。管理画面の手動保存（`/admin/menu`）は 75425267 で、R2 `bbsmenu.html` を読む経路は 5e4c5636 で削除済み。
- 再利用する処理
  - `ArchiveIndexRepository.read`、`BbsSettings.create`、`Responses.response`、`WebHasher.sha256Hex`（ETag 用）、`MonazillaRenderer.markup`・`respondHtml`。
- 変更・削除する処理
  - `BbsMenuHandler`：`Cache-Control`・`ETag`・`Last-Modified` を付け、条件付き応答を自前で判定する（C1・C5）。版付きのキャッシュキーを使う（C2）。更新日を JST で整形する（C4）。
  - `PublicRequest.cached`：キャッシュキーの URL を指定できる引数を足す（既定値で従来どおり）。
  - `AdminHandler` `save`：`BBS_TITLE` の検証と、保存後の板名同期（C3）。
  - `PostingService.updateHeadline`：板名を `board.settings` から取る（Q8）。`ArchiveIndexText.headline` に渡す板名を `BoardTitle.forHeadline` で決める（Q6）。
- 既存機能への影響
  - `PublicRoutesSuite` の BBSMENU テスト（裸ヘッダー・`cache-control` 無し・304 の確認）、`RendererShellSuite` の BBSMENU 出力固定テスト（更新日の時刻部分）、`tests/bbsmenu.test.js`、Monazilla ルーティング統合テスト。
  - `PostingSuite`・`PostingSnapshotSuite` の headline 期待値（スレ設定の `BBS_TITLE` を使う例があれば変わる）。
  - `/headline/subject.txt` は `headline.txt` を読むため、C3 の同期で板名と 1 行目時刻（`Last-Modified`）が変わる。行の並び・他の項目は変わらない。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

- 取得：R2 `ch3www` の `headline.txt`（本文と ETag）。`{bbs}/SETTING.TXT` は保存直後の内容が手元にあるので再取得しない。
- 取得条件：C3 の同期は管理画面 `action=save` で `SETTING.TXT` の保存が成功した後だけ。
- 書き込み：`headline.txt`。対象板の行が存在し、板名が新しい板名と異なるときだけ、その行の 2 項目目と 1 行目の時刻を書き換える。
- 更新条件：読み込んだ ETag と一致するときだけ書く（`etagMatches`）。不一致なら読み直して再計算し、最大 3 回まで試す。
- データ間の関連：`SETTING.TXT` の `BBS_TITLE`（板レベル）→ `headline.txt` 該当行の板名 → BBSMENU・`/headline/subject.txt`。

2.2 データ型

- 既存：`io._3ch.bbs.domain.posting.StoredIndex(text: String, etag: Option[String])`（`bbs/src/main/scala/io/_3ch/bbs/domain/posting/ArchiveIndexFile.scala`）。`service/board` から `domain/posting` の型を参照するが、型の移動は #72 まで行わない（7.2 D6）。
- 新規の型は 3.2 の `TitleSyncOutcome` と `BoardTitleError`。`service/board` パッケージを新設する。

2.3 インターフェース

`ArchiveIndexStore` は投稿処理のポートなので変えず、管理画面の同期用に小さなポートを `service/board/ports` に置く。実装は `ArchiveIndexRepository` に足す。

```scala
package io._3ch.bbs.service.board.ports

/** headline.txt の読み書き（R2）。書き込みは ETag 条件付きで成否を返す */
trait HeadlineStore {

  /** 無ければ None */
  def read(): Future[Option[StoredIndex]]

  /** etag が一致するときだけ書く。書けたら true。対象の新規作成はしない（ETag の無い対象は呼び出し側が書かない） */
  def replace(value: String, etag: String): Future[Boolean]
}
```

```scala
// ArchiveIndexRepository に追加
/** 管理画面の板名同期のポート */
def headlineStore(e: WorkerEnv): HeadlineStore
```

- 事後条件：`replace` が true のとき、R2 の `headline.txt` は `value`。
- 異常時：R2 の例外はそのまま失敗した Future として返す（呼び出し側で扱う）。

2.4 データ整合性

- トランザクション境界：`SETTING.TXT` の保存と `headline.txt` の同期は別オブジェクトで、原子的ではない。`SETTING.TXT` を先に保存し、同期は後で行う。同期に失敗しても `SETTING.TXT` は保存済み（再同期手順は 6 章 運用・監視）。
- 排他制御：ETag 条件付き書き込み（楽観的排他）。投稿処理の `writeHeadline` と競合した場合、こちらが負ければ読み直して再試行する。こちらが勝った直後に投稿側の書き込みが ETag 不一致で落ちるのは既存の KB-07 と同じ性質で、本設計では悪化させない。
- 不変条件：行の順序・件数・他の板の行・対象行の 3〜5 項目目は変えない。1 行目は「同期時刻と現在の 1 行目の大きいほう」にする。現在時刻より先には進めない（Q9 回答）。
- 冪等性：板名が既に一致していれば書かない。同じ設定での再保存は、headline が古いときだけ書く。
- キャッシュとの整合性：同期後も Cache API の既存エントリは最大 60 秒（`s-maxage`）残る。即時の無効化は行わない（7.2 D3）。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | レイヤー | 依存先 |
| --- | --- | --- | --- |
| `BoardTitle`（common） | headline に書ける板名かの判定と、headline に書く板名の決定（純粋関数） | domain（common） | なし |
| `ArchiveIndexText.retitle`・`laterUnixtime`（common） | headline.txt の板名書き換えと 1 行目時刻の決定（純粋関数） | domain（common） | なし |
| `ConditionalGet`（bbs/handler） | `If-None-Match`／`If-Modified-Since` の評価（純粋関数、RFC 9110 §13） | handler（HTTP 規則） | なし |
| `BoardTitleSync`（bbs/service/board） | 板名同期のユースケース（読み込み・再計算・条件付き書き込み・再試行） | service | `HeadlineStore`、`ArchiveIndexText` |
| `ArchiveIndexRepository.headlineStore` | `HeadlineStore` の R2 実装 | repository | `WorkerEnv` |
| `AdminHandler`（`/admin/board` `save`） | 保存前に板名を検証し、保存後に時刻を 1 回読んで `BoardTitleSync` を呼ぶ。同期の失敗は保存の失敗にせず構造化ログを出す | handler | `BoardTitle`、`BoardTitleSync`、`BbsSettings`、`BoardId` |
| `BbsMenuHandler` | 描画・ETag 計算・条件付き応答・キャッシュヘッダー・版付きキャッシュキー・JST の更新日 | handler | `MonazillaRenderer`、`PublicRequest`、`ConditionalGet`、`WebHasher` |
| `PostingService.updateHeadline` | 板レベルの `BBS_TITLE` を `BoardTitle.forHeadline` で headline に書く | service | `ArchiveIndexText`、`BoardTitle` |

3.2 データ型

```scala
package io._3ch.bbs.service.board

/** 板名同期の結果 */
enum TitleSyncOutcome {
  /** headline.txt を書き換えた */
  case Updated
  /** 板の行が無い、headline.txt が無い、または板名が既に同じ */
  case Unchanged
  /** ETag 競合が規定回数続いた、または ETag が取れない */
  case Conflicted
}
```

```scala
package io._3ch.common.domain

/** headline に書けない板名 */
enum BoardTitleError {
  /** 空（headline の行が BBSMENU から消え、次の投稿で行ごと失われる） */
  case Empty
  /** headline の区切り `<>` を含む */
  case Separator
  /** 改行（CR/LF）を含む */
  case LineBreak
}
```

3.3 インターフェース

```scala
// common/src/main/scala/io/_3ch/common/domain/BoardTitle.scala
object BoardTitle {

  val Undefined = "undefined"

  /** headline の 1 項目として書けるか */
  def validate(title: String): Either[BoardTitleError, String]

  /** headline に書く板名。未設定は undefined、書けない値も undefined（Q11）。undefined の決定はここだけで行う */
  def forHeadline(title: Option[String]): String
}
```

```scala
// common/src/main/scala/io/_3ch/common/domain/posting/ArchiveIndexText.scala
/**
  * headline.txt の bbs の行の板名を title にし、1 行目を unixtime にする。
  * bbs の行が無いか板名が既に title なら None。ほかの行・行順・ほかの項目は変えない
  */
def retitle(unixtime: String, bbs: String, title: String, current: String): Option[String]

/** headline.txt の 1 行目の時刻と now の大きいほう。1 行目が数値でなければ now */
def laterUnixtime(now: Long, current: String): Long

// 既存の headline は title を Option[String] から String に変え、undefined の補完を BoardTitle.forHeadline に移す
def headline(unixtime: String, bbs: String, title: String, key: String, message: String, current: Option[String]): String
```

```scala
// bbs/src/main/scala/io/_3ch/bbs/handler/ConditionalGet.scala
object ConditionalGet {

  /**
    * 304 を返すか。空文字列のヘッダーは無いものとして扱う。
    * If-None-Match があればそれだけで判定し（弱い比較、`*` を含む）、If-Modified-Since は無視する。
    * 無ければ If-Modified-Since（HTTP-date のみ。読めない値と nowSeconds より後の値は無視）と比べ、lastModified がそれより前の秒のときだけ true。
    * 同じ秒では更新の有無を判別できないため false（本文付きの 200）
    */
  def notModified(
      etag: String,
      lastModifiedSeconds: Long,
      ifNoneMatch: Option[String],
      ifModifiedSince: Option[String],
      nowSeconds: Long
  ): Boolean
}
```

```scala
// bbs/src/main/scala/io/_3ch/bbs/handler/PublicRequest.scala
/**
  * 応答を Cache API に通す。keyUrl を与えると、キーはその URL だけの GET 要求にする（クライアントの条件付きヘッダーを含めない）。
  * 応答・公開 URL は変えない。keyUrl が無ければ従来どおり
  */
def cached(keyUrl: Option[String] = None)(work: => Future[Response]): Future[Response]
```

```scala
// bbs/src/main/scala/io/_3ch/bbs/service/board/BoardTitleSync.scala
final class BoardTitleSync(store: HeadlineStore) {

  /**
    * 競合したら読み直して最大 MaxAttempts 回試す。1 行目の時刻は now と現在の 1 行目の大きいほうにし、Last-Modified を戻さない。
    * R2 の例外は失敗した Future のまま返す
    */
  def sync(now: Long, bbs: String, title: String): Future[TitleSyncOutcome]
}

object BoardTitleSync {
  val MaxAttempts = 3
}
```

3.4 関数の組み合わせ

```scala
// BoardTitleSync.sync
def sync(now: Long, bbs: String, title: String): Future[TitleSyncOutcome] = {
  def attempt(n: Int): Future[TitleSyncOutcome] =
    store.read().flatMap {
      case None => Future.successful(TitleSyncOutcome.Unchanged)
      case Some(current) =>
        // 読み直すたびに現在の 1 行目と比べ、投稿が書いた新しい時刻より前に戻さない
        val unixtime = ArchiveIndexText.laterUnixtime(now, current.text).toString
        (ArchiveIndexText.retitle(unixtime, bbs, title, current.text), current.etag) match {
          case (None, _)                => Future.successful(TitleSyncOutcome.Unchanged)
          case (Some(_), None)          => Future.successful(TitleSyncOutcome.Conflicted) // ETag が取れない対象には書かない
          case (Some(next), Some(etag)) =>
            store.replace(next, etag).flatMap { written =>
              if written then Future.successful(TitleSyncOutcome.Updated)
              else if n < BoardTitleSync.MaxAttempts then attempt(n + 1)
              else Future.successful(TitleSyncOutcome.Conflicted)
            }
        }
    }
  attempt(1)
}
```

```scala
// AdminHandler /admin/board save（概略）
case "save" =>
  val settings = blank(data.settings)
  validateCreationSettings(settings)
  val parsed = BoardId.create(bbs).toOption.map(id => BbsSettings.create(settings, id)) // 投稿処理と同じ解析
  parsed.flatMap(_.get("BBS_TITLE")).foreach(t => BoardTitle.validate(t).left.foreach(e => fail(AdminText.boardTitleError(e))))
  for {
    _ <- e.ch3www.put(s"$bbs/head.txt", blank(data.head)).toFuture
    _ <- e.ch3www.put(s"$bbs/SETTING.TXT", settings).toFuture
    _ <- parsed.fold(Future.unit)(s => syncTitle(e, bbs, BoardTitle.forHeadline(s.get("BBS_TITLE")))) // 成功時は従来どおり 303
  } yield ()

private def syncTitle(e: WorkerEnv, bbs: String, title: String): Future[Unit] = {
  val now = (js.Date.now() / 1000).toLong // 時刻はハンドラで 1 回だけ読む
  BoardTitleSync(ArchiveIndexRepository.headlineStore(e))
    .sync(now, bbs, title)
    .map(outcome => if outcome == TitleSyncOutcome.Conflicted then logSync(bbs, "conflicted"))
    .recover { case _ => logSync(bbs, "failed") } // 保存の失敗にしない
}
```

```scala
// BbsMenuHandler（概略）
private val CacheKeyVersion = "2" // 修正前の Cache API エントリを使わないための内部キー（応答には出さない）

// 200 を作ってキャッシュに通し（当たり・外れとも 200 が返る）、条件付き判定はその後で必ず行う
private def serve(req: PublicRequest): Future[Response] =
  req.cached(Some(keyUrl(req)))(render(req)).map { ok =>
    val nowSeconds = (js.Date.now() / 1000).toLong
    def present(name: String) = Option(req.header(name)).filter(_.nonEmpty) // 無いヘッダーは "" で返るため
    val etag = ok.headers.get("ETag")
    val modified = new js.Date(ok.headers.get("Last-Modified"))
    if ok.status == 200 && etag != null &&
      ConditionalGet.notModified(etag, (modified.getTime() / 1000).toLong, present("if-none-match"), present("if-modified-since"), nowSeconds)
    then Responses.response(null, 304, js.Dictionary(Seq("Cache-Control", "ETag", "Last-Modified").map(n => n -> ok.headers.get(n))*))
    else ok
  }

private def render(req: PublicRequest): Future[Response] = guard("/bbsmenu.html") {
  read(req.env, "headline.txt").flatMap {
    case None       => Future.successful(notFound("/bbsmenu.html"))
    case Some(text) =>
      // 板の並び（boards）・更新時刻（modified）は既存の headline 解析をそのまま使う（新しい型は作らない）
      val (boards, modified) = ...
      val html = MonazillaRenderer.markup(BbsMenuView(boards, jst(modified)).rawElement)
      WebHasher.sha256Hex(html).map { hex =>
        MonazillaRenderer.respondHtml(
          html,
          modified = modified,
          extra = Seq("Cache-Control" -> "max-age=60, s-maxage=60", "ETag" -> ("\"" + hex + "\""), "Last-Modified" -> modified.toUTCString())
        ) // since は渡さない（条件付き判定は serve で行う）
      }
  }
}
```

- 同期は `SETTING.TXT` の保存が成功した後に、同じリクエスト内で待って実行する（303 で戻った画面の再読み込み時点で反映済みにするため。`waitUntil` にはしない）。
- 板 ID が `BoardId` の形式（英数字 1〜16 文字）でなければ検証も同期もしない。管理画面の板 ID（`[a-zA-Z0-9_-]{1,80}`）や BBSMENU の行（`-`・`_` を許す）より狭いが、投稿処理はそのような板への投稿を `ForbiddenBoard` で拒否するため、v6 でその板の行が headline に新しく書かれることは無い。v5 から残る行があれば、その板名は同期されない（7.4）。
- 投稿処理（新規スレ・返信とも）：`updateHeadline(recorded)` を `updateHeadline(recorded, board.settings)` にし、`BoardTitle.forHeadline(boardSettings.get("BBS_TITLE"))` を `ArchiveIndexText.headline` に渡す。
- 管理画面：検証を通った値か未設定なので、`forHeadline` の結果は保存した値か `undefined`。
- キャッシュに当たった場合も外れた場合も、条件付き判定はキャッシュから得た 200 の `ETag`・`Last-Modified` で行う。条件付き要求でも 200 をキャッシュに入れるので、検証子を常に送るクライアントばかりでもキャッシュが働く。
- ETag は描画済み HTML 文字列の SHA-256。headline の内容・更新日の表記・View のコードのどれが変わっても値が変わる。

3.5 業務ロジック

- `BoardTitle.validate`：空なら `Empty`、`<>` を含めば `Separator`、CR か LF を含めば `LineBreak`、それ以外は `Right`（前後の空白は `BbsSettings` の解析で既に除かれている）。空を拒否するのは、空の板名の行が BBSMENU から消え（`validHead`）、次の投稿で headline から行ごと失われ（`headline` の `f(1).nonEmpty`）、`retitle` でも戻せないため（headline の既存形式に合わない値）。
- `BoardTitle.forHeadline`：`None` → `undefined`。`validate` が `Left` → `undefined`（既に保存されている不正な値で headline の区切りを壊さないため。Q11 で確認中）。それ以外はその値。
- `laterUnixtime`：1 行目を整数として読めればそれと `now` の大きいほう、読めなければ `now`。
- `retitle` の判定
  - 2 行目以降を `JsText.trim` してから `<>` で分割し、`headline` と同じ条件（5 項目以上、板 ID 形式、板名が空でない）を満たし `f(0) == bbs` の最初の行を対象にする。
  - 対象行の `f(1) == title` なら None。
  - 書き換え後の行は `f.take(5)` を `<>` で結合する（`headline` の出力形式と同じ）。対象行以外の行は元の文字列のまま残す（`headline` のような再整形・301 行での切り詰めはしない）。
  - 1 行目を `unixtime` に置き換える。1 行目しか無い・空の `headline.txt` は対象行が無いので None。
- `ConditionalGet.notModified`
  - `If-None-Match` があれば：`*` なら true。カンマ区切りの各値を、`W/` を除いて `etag` と比べ（弱い比較）、どれかが一致すれば true。`If-Modified-Since` は見ない。
  - 無ければ：`If-Modified-Since` を HTTP-date（IMF-fixdate、RFC 850 形式、asctime 形式）として読み、`lastModifiedSeconds < その秒`（厳密に前）のときだけ true。同じ秒なら false（本文付きの 200）。HTTP-date でない値、`nowSeconds` より後の値は無視して false（RFC 9110 §13.1.3）。
  - エッジが圧縮時に強い ETag を `W/"…"` にして返すことがあるため、弱い比較で一致させる。
  - 同じ秒の扱い（D11）：`Last-Modified` と `If-Modified-Since` が同じ秒のときは、その秒のうちに更新が 2 回あったかを判別できないため、304 にせず本文付きの 200 を返す。時刻は未来へ進めない（Q9 回答）。`If-None-Match` を送るクライアントは ETag で判定され、この影響を受けない（`If-None-Match` 優先は維持）。
  - 結果として、直前の `Last-Modified` をそのまま `If-Modified-Since` に入れて ETag を送らないクライアントには、変更が無くても 200 を返す。BBSMENU は数 KB で、エッジのキャッシュ（60 秒）から返るため R2 の読み込みは増えない（6 章）。
- 更新日（C4）：`toLocaleString("ja-JP", { timeZone: "Asia/Tokyo" })`。表記の形式（`2023/11/15 7:13:20` 形式）は変えず、時刻だけ JST にする。`Last-Modified` は `toUTCString()`（GMT）のまま。
- キャッシュキー（C2）：`PublicRequest.cached(Some(...))` に、要求 URL へ固定の内部クエリ（例：`__v=2`。名前は実装時に定数で決める）を付けた URL を渡す。公開 URL・応答は変えない。
- 板の並び：既存どおり headline の行順。投稿による並びの変化は、キャッシュ期限（最大約 2 分）後に反映される。
- 1 行目しか無い（板の行が無い）`headline.txt`：既存どおり `modified` は要求時刻になるため、キャッシュに外れるたびに `Last-Modified`・ETag・更新日が変わる。板が 1 つも無い状態に限られるので変えない。

# 4. UI・画面項目

4.1 UI

- BBSMENU の画面構成・レイアウトは変えない。
- 管理画面 `/admin/board` の画面・遷移も変えない。保存を拒否したときは既存の 400「処理できませんでした」画面に理由を出す。同期の失敗は画面に出さず構造化ログだけにする（画面表示は Q7 回答で別途）。

4.2 画面項目

［BBSMENU の更新日］

- 表示・入力形式：テキスト「更新日 {日時}」
- データ型：String
- データ取得元：`headline.txt` 1 行目
- 表示条件：常時
- 初期値：該当なし
- 入力制約：該当なし
- 変更：JST で表示する（形式は従来どおり）。

［管理画面 SETTING.TXT の BBS_TITLE］

- 表示・入力形式：既存の SETTING.TXT テキストエリア（変更なし）
- データ型：String
- 設定先：R2 `{bbs}/SETTING.TXT`
- 入力制約：設定するなら空でなく、`<>`・改行を含まない（新規。未設定は従来どおり可）。違反時の文言：
  - `Empty`：「板名（BBS_TITLE）を空にはできません。」
  - `Separator`：「板名（BBS_TITLE）に <> は使えません。」
  - `LineBreak`：「板名（BBS_TITLE）に改行は使えません。」

4.3 イベント・操作

［板設定の保存］

- 発生条件：管理画面 `/admin/board` で「保存」（`action=save`）
- 呼び出す関数・API：`BoardTitle.validate` → R2 保存 → `BoardTitleSync.sync`
- 画面への反映：成功時は既存どおり 303 で同じ画面へ戻る。検証で拒否したときは 400 画面（何も保存しない）。
- 画面遷移：既存どおり

4.4 画面状態

- 初期表示・データ取得中・データなし・入力中：既存どおり（変更なし）。
- エラー時：板名の検証エラーは保存前に 400 画面。同期失敗は保存自体を失敗扱いにせず、構造化ログだけ出す（5 章）。`SETTING.TXT` 保存の失敗は既存どおり 400 画面。

# 5. 異常系

［板名が headline の形式に合わない（保存時）］

- 発生箇所：`AdminHandler` `save`
- 発生条件：`BBS_TITLE` が空、または `<>` か改行を含む
- エラー型・例外：`BoardTitleError` → `fail`（既存の 400 画面）
- 処理継続・中断：保存しない（`head.txt`・`SETTING.TXT` とも）
- 利用者への通知：400 画面に理由（4.2）
- データ・システム状態への影響：なし
- 復旧方法：板名を直して再保存

［保存済みの不正な板名（投稿時・同期時）］

- 発生箇所：`BoardTitle.forHeadline`
- 発生条件：検証の導入前に保存された `BBS_TITLE` が空、または `<>` か改行を含む
- 処理継続・中断：headline には `undefined` を書く（区切りを壊さない。Q11 で確認中）。投稿は続ける
- 利用者への通知：BBSMENU の板名が `undefined` になる
- 復旧方法：管理画面で板名を直して保存

［headline.txt の ETag 競合が続く］

- 発生箇所：`BoardTitleSync.sync`
- 発生条件：3 回続けて書き込みが ETag 不一致
- エラー型・例外：`TitleSyncOutcome.Conflicted`
- 処理継続・中断：同期を中断。`SETTING.TXT` の保存は成功扱い（303）
- 利用者への通知：なし（構造化ログ。画面表示は別途）
- データ・システム状態への影響：`headline.txt` の板名は古いまま
- 復旧方法：再同期手順（6 章 運用・監視）。次の sage でない投稿でも反映される

［headline.txt が無い・ETag が取れない］

- 発生箇所：`BoardTitleSync.sync`
- 発生条件：R2 に `headline.txt` が無い（`Unchanged`）、ETag が無い（`Conflicted`）
- 処理継続・中断：書かない。新規作成もしない
- 利用者への通知：なし（ETag が無いときだけ構造化ログ）
- データ・システム状態への影響：なし
- 復旧方法：投稿で `headline.txt` が作られると反映

［R2 の読み書き例外（同期時）］

- 発生箇所：`HeadlineStore.read`／`replace`
- 発生条件：R2 障害
- エラー型・例外：失敗した Future
- 処理継続・中断：`syncTitle` 内の `recover` で捕捉し、保存は成功扱い
- 利用者への通知：なし（構造化ログ）
- データ・システム状態への影響：`headline.txt` は変わらないか、書けていれば新しい内容（R2 の put は原子的）
- 復旧方法：再同期手順

［ETag 計算の失敗（BBSMENU 配信時）］

- 発生箇所：`WebHasher.sha256Hex`
- 発生条件：Web Crypto の例外（通常は起きない）
- 処理継続・中断：既存の `guard` で 500
- 復旧方法：再要求

［BBSMENU 生成時のその他の異常］

- 既存どおり（`headline.txt` が無ければ 404、例外は 500）。

# 6. 非機能要件

性能・スケーラビリティ

- BBSMENU：R2 1 回読みと Cache API は変わらない。キャッシュに外れたときだけ SHA-256 を 1 回計算する（数 KB の HTML）。`Cache-Control` によりエッジでの保持期間が 60 秒に定まる。エッジで最大 60 秒経った応答をブラウザがさらに 60 秒使い得るため、反映の遅れは最大で約 2 分（`Age` ヘッダーは付けない）。
- 管理画面保存：R2 の読み書きが最大 3 往復増える（管理操作のみ、頻度は低い）。

可用性・信頼性

- 同期の失敗は板設定の保存を妨げない。再同期手順と自然回復経路（次の投稿）がある。

セキュリティ

- 同期は Basic 認証済みの管理画面 POST からだけ実行する。公開経路から `headline.txt` を書き換える経路は追加しない。
- 板名は headline の区切りを壊さない値に限り、HTML では従来どおりエスケープして出す。
- 管理画面 POST に Origin/CSRF 検査が無いこと（`AdminHandler` は `origin` を読むが使っていない）は本 Issue では変えない（別 Issue 候補、7.4）。

保守性・拡張性

- 板名の規則・headline の書き換え・条件付き GET の判定は純粋関数にし、DO・R2 に依存させない。`AdminHandler` の R2 直接操作は既存のまま（管理画面の SPA 化 #10 で整理する）。
- #72 で不要になる部分を 7.4 に挙げ、移行時に消せるようにする。

互換性

- 本文バイト列：更新日の時刻部分だけ変わる（UTC → JST）。
- ヘッダー：裸の `max-age`／`s-maxage` をやめ、`Cache-Control`・`ETag`・`Last-Modified` を出す。304 にも同じ 3 ヘッダーを付ける。非標準ヘッダーを読む専ブラは確認されていない（7.4）。
- `If-None-Match` を送るクライアントは ETag で、送らないクライアントは `If-Modified-Since` で判定する。従来は `Last-Modified` 以前の日時で 304 だったが、同じ秒は 200 にする（D11）。
- `headline.txt` の形式は変えない。投稿時の板名は板レベルの値になる（スレ設定の `BBS_TITLE` を持つスレへの返信で板名が変わらなくなる）。

アクセシビリティ

- 該当なし（BBSMENU の表示構造を変えないため）。

運用・監視

- 同期の結果が `Conflicted`、または例外のとき、`console.error` に 1 行の JSON を出す：`{"event":"headline_title_sync","board":"<板ID>","outcome":"conflicted|failed"}`。本文・板名・個人情報・例外の詳細メッセージは出さない。
- 再同期手順（docs/admin.md に追記）：上のログが出た、または BBSMENU の板名が古いままのときは、`/admin/board?bbs=<板ID>` を開き、内容を変えずに「保存」する。同期は冪等で、headline の板名が既に正しければ何も書かない。反映はキャッシュの期限（最大約 2 分）後。

リソース・コスト

- R2 の操作が管理画面保存時に数回増えるのみ。

# 7. その他

7.1 テスト観点

- 再現・確認（Q1 回答：板名変更・板の並び・更新日 × 通常 GET・条件付き GET）
  - 板名変更：管理画面で保存 → `/bbsmenu.html` が新しい板名を返す。直前の応答の `ETag` を `If-None-Match` に、`Last-Modified` を `If-Modified-Since` に入れた要求がどちらも 200 になる。
  - 板の並び：別の板に sage でない投稿 → 並びが変わり、直前の検証子での条件付き要求が 200 になる。sage の投稿では変わらず 304。
  - 更新日：JST で表示され、`Last-Modified` は GMT。
  - 変更が無いとき：同じ検証子での条件付き要求が 304（`ETag`・`Last-Modified`・`Cache-Control` 付き、本文・`Content-Length`・`Content-Type` なし）。
  - キャッシュに当たった場合：一致する `If-None-Match` で 304、古い検証子で 200、`If-None-Match` と `If-Modified-Since` の両方では前者で判定。
  - 条件付き要求でキャッシュに外れた場合も 200 がキャッシュに入る。キャッシュのキーにクライアントの `If-None-Match`・`If-Modified-Since` が含まれない。
- 正常系
  - `BbsMenuHandler`：200 に `Cache-Control: max-age=60, s-maxage=60`・`ETag`・`Last-Modified` があり、裸の `max-age`／`s-maxage` が無い。本文は更新日の時刻部分以外は従来と同じ。
  - `ArchiveIndexText.retitle`：対象行の板名だけが変わり、1 行目が `unixtime` になる。ほかの行・行順・3〜5 項目目は変わらない。
  - `BoardTitleSync.sync`：板名が変わる → `Updated` で書き込み 1 回。`save` は従来どおり 303。
  - 投稿：新規スレでも、スレ設定に `BBS_TITLE` があるスレへの返信でも、headline の板名は板レベルの値。
  - 管理画面：`BBS_TITLE` が未設定で headline が既に `undefined` のとき、headline に書かない。
- 反映時間（Q2 回答）
  - 応答・キャッシュ済みエントリの `Cache-Control` が `s-maxage=60`。
  - `HandlerTestKit` の Cache API テストダブルに時計を渡して `s-maxage` を守らせ、60 秒以内は古いエントリ、60 秒を過ぎると新しい内容が返ることを確かめる。
  - 版付きキーにより、修正前のキーに入れた古いエントリ（`Cache-Control` 無し）が使われない。
  - 本番相当のエッジでの反映時間は、デプロイ権限のある人が確認する手順として 7.4 に記録する（本タスクでは実施しない）。
- 異常系
  - 対象板の行が無い・`headline.txt` が無い → `Unchanged`、書き込みなし。
  - ETag 不一致が 1・2 回 → 再試行して `Updated`。3 回 → `Conflicted`、構造化ログ、303、`SETTING.TXT` は保存済み。
  - R2 例外 → 構造化ログのみ、保存は成功扱い。
  - 1 行目が投稿で `now` より新しい時刻になった後の再試行 → 1 行目は投稿の時刻のまま（戻らない、未来へ進めない）。
  - `BBS_TITLE` が空、または `<>`・CR・LF を含む → 400、何も保存しない。
- 境界値
  - `ConditionalGet`：`*`、複数値、`W/"<hash>"` と強い ETag の一致、一致なし、空文字列のヘッダー（無いものとして扱い、`If-Modified-Since` で判定）、`If-None-Match` と `If-Modified-Since` の両方（前者優先）、HTTP-date の 3 形式、HTTP-date でない日付（`2023-11-15` など JS は読める形式）、現在時刻より後の日付、`Last-Modified` と同じ秒（200）・1 秒後（304）・1 秒前（200）。
  - 1 行目しか無い `headline.txt`：200 に 3 ヘッダーが付き、`Last-Modified` は要求時刻。
  - 同秒更新の再現（Q10 保留時の指摘で追加）：時計を固定した秒 S で初版を取得（`Last-Modified` = S）→ 同じ秒 S に板名を再変更（1 行目は S のまま）→ キャッシュテストダブルの時計を 60 秒以上進めて失効 → `If-Modified-Since: <S>` だけで再取得 → 200 で最新の板名が返る。
  - 同じ手順で、初版の ETag を `If-None-Match` に入れ、`If-Modified-Since` に S より後の日時を入れた要求 → 200（`If-None-Match` 優先、ETag 不一致）。最新版の ETag なら 304。
  - 変更が無い状態で `If-Modified-Since` が `Last-Modified` より後の秒 → 304。
  - 1 行目だけの `headline.txt`、空文字、末尾改行の有無、前後空白付きの行、5 項目を超える行、同じ板 ID の行が複数ある（最初の行だけ）。
  - `BBS_TITLE` が無い → `undefined`、保存済みの空・不正値 → `undefined`。`<DIR_NAME>` を含む板名、キーの前後空白（投稿処理の解析と同じ結果になること）。
  - 板 ID が `BoardId` の形式でない → 検証・同期しない。
- 業務ルール・互換性
  - 板名に `&`・`<`・`"` を含む場合、BBSMENU の HTML ではエスケープされる（現行どおり）。
  - 板名が同じなら書かない（冪等）。`saveCreationLimit` では同期しない。
- 不変条件
  - `retitle` の結果を `headline`（投稿時）に通しても、ほかの板の行が失われない。
- 状態遷移：該当なし（状態を持たない）
- データ整合性・並行実行
  - 同期中に投稿が `headline.txt` を更新（テスト用 R2 で ETag を途中で変える）→ 同期が読み直して投稿後の内容に板名を反映する。
- 既存機能への影響
  - `PublicRoutesSuite` の BBSMENU テストを新しいヘッダー前提に更新。`RendererShellSuite`・`tests/bbsmenu.test.js`・Monazilla ルーティング統合テスト・`PostingSuite`・`PostingSnapshotSuite` が通る。

7.2 設計上の判断

- D1：非標準ヘッダーを標準の `Cache-Control: max-age=60, s-maxage=60` に置き換える（Q2 回答）
  - 採用理由：KB-05 の方針に合い、ブラウザのヒューリスティック鮮度と Cache API の保持期間を 60 秒に限定できる。値は現行・v5 の意図した 60 秒を維持する。
- D2：管理画面保存時に `headline.txt` の該当行だけ板名を書き換える
  - 代替案 A：BBSMENU 生成時に全板の `SETTING.TXT` を読む（板数分の R2 読み込みが毎回発生し、#72 の改修と重なる）。
  - 代替案 B：同期しない（投稿で直るのを待つ）。
  - 採用理由：既存の形式と並びの規則を保ったまま、保存直後に反映でき、変更が小さい。未投稿の板に行を作らない（Q4 回答）。
- D3：Cache API の明示的な削除（`caches.default.delete`）は行わない
  - 採用理由：Cache API はデータセンター単位で効果が限定的。60 秒の保持期間と D5 で足りる。
- D4：1 行目の時刻は「同期時刻と現在の 1 行目の大きいほう」（Q9 回答）
  - 採用理由：`Last-Modified` を進めないと `If-Modified-Since` を送る専ブラに板名変更が届かない。現在時刻より先には進めない。
- D5：キャッシュキーを一度だけ変える（Q2 回答）
  - 採用理由：Cache API のキーは要求 URL で決まり、応答ヘッダーを変えても修正前のエントリは置き換わらない。保持期間が不明でも、デプロイ直後から修正が効く。
- D6：`HeadlineStore` は `domain/posting.StoredIndex` をそのまま使う
  - 採用理由：headline.txt は投稿処理のファイルで、型を移すと投稿側の変更が広がる。境界の整理は #72 で行う。
- D7：ETag を描画済み HTML の SHA-256 にする（Q2・Q9 回答「ETag で同秒更新を検出」）
  - 代替案：R2 `headline.txt` の ETag をそのまま使う。
  - 採用理由：R2 の ETag は View や更新日の表記の変更（デプロイ）を反映しない。HTML のハッシュなら出力が同じとき同じ値、違うとき違う値になり、誤った 304 を避けられる。
- D10：条件付き判定をキャッシュの外側で行い、キャッシュのキーから条件付きヘッダーを除く
  - 検討事項：`PublicRequest.cached` は当たりをそのまま返すため、判定を `work` の中に置くとキャッシュに当たった要求（60 秒以内の大半）で判定されない。キーにクライアントのヘッダーが入ると、`cache.match` が自分で 304 を返すかどうか（未確認）に挙動が左右される。
  - 採用理由：当たり・外れとも同じ規則で判定でき、テストダブルと本番の差が小さくなる。条件付き要求の外れでも 200 をキャッシュできる。
- D11：`If-Modified-Since` は `Last-Modified` より後の秒のときだけ 304 にする（同じ秒は 200）
  - 検討事項：`Last-Modified` は秒精度で、時刻を未来へ進めない（Q9 回答）ため、同じ秒に 2 回更新されると版を区別できない。同じ秒で 304 を返すと、初版を持つ専ブラはキャッシュが失効しても次の更新まで古い一覧を使い続ける（#50 の症状そのもの）。
  - 採用案：同じ秒は「判別できない」として本文付きの 200（2026-12-19 のレビュー指摘）。
  - 代替案：(a) 残存影響として受け入れる（旧推奨、保留された） (b) 応答を生成した秒と `Last-Modified` が同じときは `Last-Modified` を付けない（付与の方針と合わず、`Date` を `If-Modified-Since` に使うクライアントには効かない）。
  - 採用理由：誤った 304 を確実に避けられる。代償は、`Last-Modified` をそのまま返すだけで ETag を使わないクライアントでは 304 が返らなくなること。BBSMENU は小さく、エッジのキャッシュから返るので負荷は小さい。
- D8：条件付き GET の判定を BBSMENU 内で行い、`Responses.plain` は変えない
  - 採用理由：`Responses.plain` は dat・subject.txt と共有しており、変えると Q5 の範囲外の経路に影響する。判定は純粋関数 `ConditionalGet` にし、ほかの経路で必要になったら再利用する。
- D9：保存済みの不正な板名は `undefined` として headline に書く（Q6 回答「区切りを破壊しない」。Q11 の回答待ち）
  - 代替案：前の行の板名を残す／全角に置き換える。
  - 採用理由：未設定時と同じ既存の扱いで、新しい表記規則を作らない。管理画面で直せば反映される。

7.3 未決事項・確認事項

2026-12-16 の暫定方針で Q1〜Q9 に回答を得た（下記）。Q10 は 2026-12-19 のレビューで残存影響案が保留され、D11 で設計を変えた。実装の承認（`design-approved`）はまだ。

- Q1（回答済み）：観測された更新種別・クライアントは未確認。板名変更・板の並び・更新日 × 通常 GET・条件付き GET を再現対象にし、原因を断定しない → 1.1・7.1。
- Q2（回答済み）：`Cache-Control: max-age=60, s-maxage=60` と一度のキャッシュキー変更を採用。200 にも `Last-Modified` を付け、ETag と同秒更新を考慮して誤った 304 を避ける。反映時間の検証を追加 → 3.4・3.5・7.1・D5・D7。
- Q3（回答済み）：更新日は JST。HTTP の `Last-Modified` は GMT のまま → 3.5。
- Q4（回答済み）：未投稿の板は現状維持（#72 の板ディレクトリまで）。
- Q5（回答済み）：対象は BBSMENU に限定。subject.txt 等は別 Issue。
- Q6（回答済み）：`<>` 等をそのまま連結しない。保存時に検証し、HTML ではエスケープする。互換性をテストする → `BoardTitle`・D9・7.1。
- Q7（回答済み）：保存は成功扱い。同期失敗は構造化ログで記録し、再同期手順を明示する。管理 UI の表示は別途 → 6 章 運用・監視。
- Q8（回答済み）：板の表示名は板レベルの正本だけを使い、スレ設定の上書きを防ぐ → 3.4（投稿処理の変更）。
- Q9（回答済み）：板名変更で更新情報を進める。ETag で同秒変更も検出し、時刻を不自然に未来へ進めない → D4・D7。
- Q10（2026-12-19 のレビューで残存影響案を保留 → D11 で対応）：同じ秒に 2 回更新されたとき、`If-Modified-Since` だけの専ブラに 304 を返し続ける問題。`Last-Modified` と同じ秒の `If-Modified-Since` には本文付きの 200 を返すことにし、`If-None-Match` 優先は維持した。
  - 確認事項：その代償として、`Last-Modified` をそのまま送り返すだけで ETag を使わないクライアントには、変更が無くても毎回 200 になる（エッジのキャッシュから返る）。これでよいか。
- Q11：保存済みの不正な板名（空、`<>`・改行を含む）を headline に `undefined` と書く扱い（D9）でよいか。あわせて、保存時に空の `BBS_TITLE` を拒否してよいか（空の行は BBSMENU から消え、次の投稿で headline から失われるため、「既存形式に適合しない値」として扱った）。
  - 推奨案：どちらもはい。理由：未設定時と同じ既存の扱いで、管理画面で直せば反映される。

7.4 特記事項

- Workers Cache API が `Cache-Control` の無い応答をどれだけ保持するか、`cache.match` が条件付き要求に対して自分で 304 を返すかは、設計時の実行環境から Cloudflare の文書に接続できず確認していない。D10 でキーから条件付きヘッダーを除くため、後者は本設計の挙動に影響しないはずだが、実装時に文書と workerd で確認し、結果をここに追記する。
- エッジの圧縮で強い ETag が `W/"…"` に変わることがある。弱い比較で一致させる（3.5）。
- `BoardId` に合わない板 ID（`-`・`_` を含む、17 文字以上）の行が v5 から headline に残っていれば、その板名は同期されない（3.4）。本番の headline に該当行があるかは確認していない。
- エッジでの反映時間の確認手順（デプロイ権限のある人が実施）：デプロイ後、管理画面で板名を変更し、`curl -sI https://<ホスト>/bbsmenu.html` を 30 秒ごとに実行して `ETag` が変わるまでの時間を記録する。2 分を超える場合はこの設計を見直す。
- 本番環境で実際にどの原因が起きていたかは確認していない（本番操作は行わない）。
- #72 との重複：#72 で BBSMENU の正本が板ディレクトリに移ると、`BoardTitleSync`・`HeadlineStore`・`ArchiveIndexText.retitle`・管理画面の同期呼び出しは不要になる。`BoardTitle`（板名の規則）、`ConditionalGet`、キャッシュヘッダー、JST 表示は移行後も使える。そのため headline 連携の部分は最小限にとどめた。
- 実装時に docs/既知不具合台帳.md へ KB-45 として本件（C1〜C5 と対処）を記録し、KB-05 の「固定済」に BBSMENU と subject.txt 系が未対応だったことを注記する。subject.txt 系は別 Issue にする（Q5 回答）。
- 実装時に docs/admin.md に再同期手順と板名の入力制約を、docs/現行システム仕様書.md §10 の `/bbsmenu.html`・`/admin/menu` 行に v6 の現状を追記する。
- 調査中に見つけた別件：管理画面の POST に Origin/CSRF 検査が無い（`AdminHandler` で `origin` を読むが使っていない）。別 Issue の候補（2026-12-16 の方針で確認済み）。
- 依存の追加はない。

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

- （セルフレビュー）初稿で `ArchiveIndexStore` に成否付きの書き込みを足す案にしていたが、投稿処理のポートに管理画面用の操作が混ざるため、`service/board/ports/HeadlineStore` に分けた。
- （セルフレビュー）`retitle` が `headline` と同じ再整形・301 行切り詰めをすると、板名変更だけで行が消え得るため、対象行以外は元の文字列のまま残すと明記した。
- （セルフレビュー）`BoardId` の生成子は private のため、初稿の `BoardId(bbs)` を改めた。
- （AIレビュー・高）管理画面の保存は成功時 303 で結果画面が無く、`save` は `Future[Unit]` のため、注意文の表示案は成り立たない → 画面表示をやめてログのみにし、同期は局所の `recover` で保存の失敗にしないと明記。
- （AIレビュー・高）板名の解析が投稿処理と異なり、管理画面と投稿で板名が交互に書き換わり得る → 投稿処理と同じ `BbsSettings.create` に揃えた。
- （AIレビュー・高）デプロイ前に Cache API に入ったエントリは応答ヘッダーを変えても残る → D5（キャッシュキーを一度変える）を追加。
- （AIレビュー・中）再試行で `Last-Modified` が戻り得る → 1 行目は `now` と現在値の大きいほう（`laterUnixtime`）にし、テストを追加。
- （AIレビュー・中）「既存の Origin 検査」という誤記 → 訂正し、検査が無いことを 6 章・7.4 に記録。
- （AIレビュー・中）1 行目の意味の変更が未決事項に無い → Q9 を追加。
- （AIレビュー・中）テスト観点の不足（キャッシュ当たり、条件付き要求、解析の一致、303、既存テスト） → 7.1 に追加。
- （AIレビュー・中）反映遅れの上限の過小評価 → 約 2 分と訂正。
- （AIレビュー・低）削除コミットの誤り → `bbsmenu.html` 読み込み経路は 5e4c5636 と訂正。
- （AIレビュー・低）`replace` の Doc と型の矛盾、`service/board` 新設と `StoredIndex` の参照 → Doc を直し、2.2 と D6 に記載。
- （AIレビュー・低）`ThreadCreationSettings` への依存 → `BbsSettings` に変えて解消。
- （利用者・2026-12-16 暫定方針）Q1〜Q9 の回答を反映：
  - 再現対象を板名変更・板の並び・更新日 × 通常・条件付き GET にし、原因を断定しない書き方に改めた（1.1・1.2・7.1）。
  - 200 に `Last-Modified` が付いていなかったこと（C5）を追加。`ETag`（HTML の SHA-256）と `If-None-Match` を優先する条件付き GET（`ConditionalGet`）を設計した（D7・D8）。
  - 反映時間のテスト（時計付きのキャッシュテストダブル）と、エッジでの確認手順を追加した。
  - 更新日を JST、`Last-Modified` を GMT とした。
  - `BoardTitle` で保存時に `<>`・改行を拒否し、保存済みの不正値は `undefined` として書くことにした（D9、Q11）。HTML エスケープの互換テストを追加した。
  - 同期失敗の構造化ログと再同期手順を 6 章に追加した。
  - 投稿時の headline 板名を板レベルの `BBS_TITLE` に限定した。
  - 時刻を未来へ進めない方針の下で残る同秒更新の影響を Q10 とした。
  - #72 との重複を 7.4 に整理した。
- （AIレビュー・高）キャッシュに当たった要求で条件付き判定が行われず、キーにクライアントの条件付きヘッダーが入る → 判定をキャッシュの外側に移し、キーから条件付きヘッダーを除いた（D10）。当たりの場合のテストを追加。
- （AIレビュー・中）`req.header` は無いヘッダーを `""` で返すため、`Some("")` で `If-None-Match` があると誤判定する → 空文字列は無いものとして扱うと明記し、テストを追加。
- （AIレビュー・中）条件付き要求の外れでキャッシュが入らない → 200 を作ってキャッシュに入れてから判定する形にした（D10）。
- （AIレビュー・中）圧縮で ETag が弱くなる → 弱い比較のテストと 7.4 の注記を追加。
- （AIレビュー・中）空の `BBS_TITLE` を許すと保存で板の行が失われ得る → 空を拒否（`Empty`）し、Q11 に含めた。
- （AIレビュー・低）`forHeadline` の戻り値と `headline` の引数の型が合わない → `headline` の板名を `String` にし、`undefined` の決定を `BoardTitle` に一本化。
- （AIレビュー・低）`If-Modified-Since` の日付解析が緩い → HTTP-date のみ、現在時刻より後は無視（`nowSeconds`）とし、テストを追加。
- （AIレビュー・低）1 行目しか無い headline の期待値、`BoardId` と管理画面・BBSMENU の板 ID 規則の違い、C1 のヒューリスティック鮮度の書き方、Q11 前提の箇所の明示、新規スレ・未設定時・304 のヘッダーのテスト → それぞれ 3.4・3.5・1.2・5 章・7.1・7.4 に反映。
- （利用者・2026-12-19 詳細設計レビュー、対象 d89ab75c）Q10 の同秒更新を残存影響として残す案は #50 の症状を再現し得るため保留 → `If-Modified-Since` は `Last-Modified` より後の秒のときだけ 304、同じ秒は本文付きの 200 に変更（D11、3.3・3.5）。`If-None-Match` 優先は維持。7.1 に「初版取得 → 同秒に再更新 → キャッシュ失効後に旧日時だけで再取得 → 最新の板名」のテストを追加。Q10 は代償（ETag を使わず `Last-Modified` を送り返すだけのクライアントは毎回 200）の確認に改めた。
