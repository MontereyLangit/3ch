詳細設計書：BBSMENU（/bbsmenu.html）への更新の反映

- 設計者：Claude（夜間タスク）
- 関連Issue：#50（関連：#10 管理画面 SPA 化、#72 次世代ストレージ）
- 関連する機能要件・外部設計：
  - Issue #50「[バグ] BBSMENUへの更新が反映されない」（本文は「キャッシュの問題か？」のみ）
  - docs/既知不具合台帳.md KB-05（HTTP ヘッダ）、KB-07（headline の ETag 競合）
  - docs/現行システム仕様書.md §10 の `/bbsmenu.html` 行（Cache API、`max-age=60, s-maxage=60`）
  - AGENTS.md §5（Monazilla 互換・Shift_JIS 出力の維持）

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - 板一覧（BBSMENU）`/bbsmenu.html` に、板の追加・板名の変更・板一覧の並びなどの更新が、妥当な時間内に Web ブラウザと専ブラの双方へ反映されるようにする。
  - Issue 本文は「キャッシュの問題か？」のみで、再現手順・「更新」の対象（板名変更か、板の追加か、並び順か）・観測した経路（Web／専ブラ・どの専ブラか）が書かれていない。本設計は既存実装の調査で見つかった「反映されない」原因候補（1.2 の C1〜C4）を整理し、Issue の範囲（反映されないことの修正）に収まる対処を提案する。どの原因を対象とするかは 7.3 Q1 で確認する。
- 入出力
  - 入力：`GET /bbsmenu.html`（`If-Modified-Since` 任意）。データ源は R2 `headline.txt`。
  - 出力：Shift_JIS の HTML。`Last-Modified` は `headline.txt` 1 行目の UNIX 時刻。
  - 管理画面 `POST /admin/board?bbs={bbs}`（`action=save`）で `SETTING.TXT` の `BBS_TITLE` を変えたとき、BBSMENU の板名へ反映する（C3 対処。Q2 で確認）。
- 業務ルール
  - BBSMENU の板の並びと板名は `headline.txt` の 2 行目以降（`板ID<>板名<>最終更新<>key<>本文抜粋`）に従う。並びは「sage でない最終投稿が新しい板順」で、これは v5 から変えない。
  - 専ブラが読み取る HTML の構造（カテゴリ見出し・板リンク・改行）は変えない。
- 制約事項
  - Monazilla 互換：本文のバイト列は、更新日表記（Q3）を除き変えない。HTTP 200／304 の条件付き応答は維持する。
  - 保存形式：`headline.txt` の形式（1 行目 UNIX 時刻、以降 5 項目の行）は変えない。新しいストレージキーを追加しない。
- 対象範囲
  - 対象：`BbsMenuHandler` のキャッシュ関連ヘッダー、管理画面の板設定保存時の `headline.txt` 板名同期、テスト、KB 台帳の記録。
  - 対象外：`headline.txt` の ETag 競合による投稿時の更新ドロップ（KB-07。ストレージ改修 #72/#14 の範囲）、板が 1 件も投稿されていない新設板を BBSMENU に出す仕組み（Q4）、`/headline/subject.txt`・`/{bbs}/subject.txt` のキャッシュヘッダー（Q5）。

1.2 既存実装

- 関連するクラス・モジュール・関数
  - `bbs/src/main/scala/io/_3ch/bbs/handler/monazilla/BbsMenuHandler.scala`：`@route("bbsmenu.html")`。`PublicRequest.cached` で Cache API（`caches.default`）を通し、R2 `headline.txt` から `BbsMenuView` を描画、`MonazillaRenderer.respond` で応答。`extra = Seq("max-age" -> "60", "s-maxage" -> "60")`。
  - `bbs/src/main/scala/io/_3ch/bbs/handler/PublicRequest.scala` `cached`：キャッシュに当たればそれを返し、外れれば処理して 200 のときだけ `cache.put`。
  - `bbs/src/main/scala/io/_3ch/bbs/handler/Responses.scala` `plain`：`If-Modified-Since` 以前なら 304。`extra` を同名ヘッダーを消してから追加する。
  - `common/src/main/scala/io/_3ch/common/domain/posting/ArchiveIndexText.scala` `headline`：投稿時に先頭へ板の行を足し、同じ板の旧行を除き、1 行目を投稿時刻にする。
  - `bbs/src/main/scala/io/_3ch/bbs/service/posting/PostingService.scala` `updateHeadline`：sage でない投稿のときだけ `headline.txt` を更新。板名は投稿時点の `BBS_TITLE`（無ければ `undefined`）。
  - `bbs/src/main/scala/io/_3ch/bbs/repository/ArchiveIndexRepository.scala`：`read`（ETag 付き）、`writeIndex`（条件付き・成否を返す）、`writeHeadline`（成否を返さない）。
  - `bbs/src/main/scala/io/_3ch/bbs/handler/AdminHandler.scala` `/admin/board` `save`：`head.txt` と `SETTING.TXT` を R2 に保存するだけで、`headline.txt` には触れない。成功時は 303 で同じ画面へ戻し、結果表示の画面は無い。例外は共通の 400「処理できませんでした」画面になる。
  - `bbs/src/main/scala/io/_3ch/bbs/repository/BoardRepository.scala` `getBoardSettings`：投稿処理は `BbsSettings.create(text, BoardId)` で `SETTING.TXT` を解析し（`<DIR_NAME>` 置換あり）、`PostingService` はさらにスレ設定を重ねた `context.settings.get("BBS_TITLE")` を headline に書く（無ければ `undefined`、空なら空文字列。空の板名の行は `validHead` で BBSMENU に出ない）。
  - `bbs/src/main/scala/io/_3ch/bbs/views/BbsMenuView.scala`：更新日を `toLocaleString("ja-JP")` で表示（Workers の既定タイムゾーンは UTC）。
- 現状の実装・仕様（「反映されない」原因候補）
  - C1（キャッシュヘッダー）：応答に `Cache-Control` が無く、非標準の `max-age`／`s-maxage` ヘッダーだけを出す（KB-05 は「固定済」だが、BBSMENU は現行テスト `bbsmenu.html: headline.txtありならheadlineから生成し、bareなmax-age/s-maxage` で裸ヘッダーが固定されたまま）。このため
    - ブラウザ・HTTP キャッシュを持つ専ブラは `Last-Modified` からのヒューリスティック鮮度（RFC 9111 §4.2.2。一般に経過時間の 10% 程度）を使い得る。例：最終投稿から 10 時間経っていれば最大 1 時間程度、再検証せずに古い一覧を使う。
    - Workers Cache API（`cache.put`）の保持期間が `Cache-Control` で決まらない。保持期間の既定動作は本設計時点で公式文書を確認できていない（7.4）。
  - C2（Cache API の無効化なし）：板名を変えても `caches.default` の該当エントリは消されず、C1 の保持期間が切れるまで古い HTML を返し続ける（データセンターごと）。
  - C3（板名の同期なし）：管理画面で `BBS_TITLE` を変えても、その板で sage でない投稿があるまで `headline.txt` の板名は古いまま。`Last-Modified` も変わらないため、`If-Modified-Since` を送るクライアントは 304 を受け取り続ける。
  - C4（更新日の表示）：「更新日」が UTC の時刻で表示されるため、JST の利用者には 9 時間古く見え、「更新されていない」と受け取られ得る。
  - 参考：板の追加は、その板で最初の sage でない投稿があるまで BBSMENU に出ない（v5 と同じ）。投稿時の ETag 競合で `headline.txt` の更新が落ちる（KB-07）。
  - 参考：Issue 起票（2026-11-04）時点では R2 の手動 `bbsmenu.html` を優先する経路（v5 由来、`cache-control: no-store`）が残っており、管理画面の手動保存が古いまま優先されていた可能性がある。管理画面の手動保存（`/admin/menu`）は 2026-11-29 の 75425267 で、R2 `bbsmenu.html` を優先して読む経路は 5e4c5636 で削除済みで、現行コードには無い。
- 再利用する処理
  - `ArchiveIndexRepository.read`／`writeIndex`（ETag 条件付き書き込みと成否）、`BbsSettings.create`（投稿処理と同じ `SETTING.TXT` の解析）、`Responses.plain` の `extra`。
- 変更・削除する処理
  - `BbsMenuHandler` の `extra`（C1）と、キャッシュキー（D5）。`PublicRequest.cached` にキー指定の引数を足す（他の呼び出し元は既定値で従来どおり）。
  - `AdminHandler` の `save` 後に板名同期を呼ぶ（C3）。
  - `BbsMenuView` の更新日表記（C4。Q3 で承認された場合だけ）。
- 既存機能への影響
  - `PublicRoutesSuite` の BBSMENU ヘッダーのテスト、`RendererShellSuite` の BBSMENU 出力固定テスト（更新日表記を変える場合）、`tests/bbsmenu.test.js` 等の Node テスト。
  - `/headline/subject.txt` は `headline.txt` を読むため、C3 の同期で板名と 1 行目時刻（`Last-Modified`）が変わる。行の並び・他の項目は変わらない。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

- 取得：R2 `ch3www` の `headline.txt`（本文と ETag）、`{bbs}/SETTING.TXT`（保存直後の内容は手元にあるので再取得しない）。
- 取得条件：C3 の同期は管理画面 `action=save` で `SETTING.TXT` の保存が成功した後だけ。
- 書き込み：`headline.txt`。対象板の行が存在し、板名が新しい `BBS_TITLE`（無ければ `undefined`）と異なるときだけ、その行の 2 項目目と 1 行目の時刻を書き換える。
- 更新条件：読み込んだ ETag と一致するときだけ書く（`writeIndex` と同じ `etagMatches`）。不一致なら読み直して再計算し、最大 3 回まで試す。
- データ間の関連：`SETTING.TXT` の `BBS_TITLE` → `headline.txt` 該当行の板名 → BBSMENU・`/headline/subject.txt`。

2.2 データ型

- 既存：`io._3ch.bbs.domain.posting.StoredIndex(text: String, etag: Option[String])`（`bbs/src/main/scala/io/_3ch/bbs/domain/posting/ArchiveIndexFile.scala`）。`service/board` から `domain/posting` の型を参照することになるが、headline.txt は投稿処理が主に書くファイルであり、型の移動は本 Issue では行わない（7.2 D6）。
- 新規の型は 3.2 の `TitleSyncOutcome` だけ。`service/board` パッケージは新設する。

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

- トランザクション境界：`SETTING.TXT` の保存と `headline.txt` の同期は別オブジェクトで、原子的ではない。`SETTING.TXT` を先に保存し、同期は後で行う。同期に失敗しても `SETTING.TXT` は保存済みのまま（次の sage でない投稿で板名は正しくなる）。
- 排他制御：ETag 条件付き書き込み（楽観的排他）。投稿処理の `writeHeadline` と競合した場合、こちらが負ければ読み直して再試行する。こちらが勝った直後に投稿側の書き込みが ETag 不一致で落ちるのは既存の KB-07 と同じ性質で、本設計では悪化させない（投稿側は元から落ち得る）。
- 不変条件：行の順序・件数・他の板の行・対象行の 3〜5 項目目は変えない。1 行目は同期時刻の UNIX 秒にする（`Last-Modified` を進め、304 で古い一覧が残るのを防ぐ）。
- 冪等性：同じ板名で再実行しても、板名が既に一致していれば書かない。
- キャッシュとの整合性：同期後も Cache API の既存エントリは最大 `s-maxage`（60 秒、C1 対処後）残る。即時の無効化は行わない（7.2 D3）。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | レイヤー | 依存先 |
| --- | --- | --- | --- |
| `ArchiveIndexText.retitle`（common） | headline.txt の板名書き換え（純粋関数） | domain（common） | なし |
| `BoardTitleSync`（bbs/service/board） | 板名同期のユースケース（読み込み・再計算・条件付き書き込み・再試行） | service | `HeadlineStore`、`ArchiveIndexText` |
| `ArchiveIndexRepository.headlineStore` | `HeadlineStore` の R2 実装 | repository | `WorkerEnv` |
| `AdminHandler`（`/admin/board` `save`） | 保存後に時刻を 1 回読み、投稿処理と同じ解析で `BBS_TITLE` を取り出して `BoardTitleSync` を呼ぶ。同期の失敗は保存の失敗にせずログだけ出す | handler | `BoardTitleSync`、`BbsSettings`、`BoardId` |
| `BbsMenuHandler` | `Cache-Control` を出し、版付きのキャッシュキーを使う | handler | `MonazillaRenderer`、`PublicRequest` |

3.2 データ型

```scala
package io._3ch.bbs.service.board

/** 板名同期の結果 */
enum TitleSyncOutcome {
  /** headline.txt を書き換えた */
  case Updated
  /** 板の行が無い、または板名が既に同じ */
  case Unchanged
  /** ETag 競合が規定回数続いた */
  case Conflicted
}
```

3.3 インターフェース

```scala
// common/src/main/scala/io/_3ch/common/domain/posting/ArchiveIndexText.scala
/**
  * headline.txt の bbs の行の板名を title にし、1 行目を unixtime にする。
  * bbs の行が無いか板名が既に title なら None。ほかの行・行順・ほかの項目は変えない
  */
def retitle(unixtime: String, bbs: String, title: String, current: String): Option[String]

/** headline.txt の 1 行目の時刻と now の大きいほう。1 行目が数値でなければ now */
def laterUnixtime(now: Long, current: String): Long
```

```scala
// bbs/src/main/scala/io/_3ch/bbs/handler/PublicRequest.scala（D5。Q2 で (e) が承認された場合）
/** 応答を Cache API に通す。keyUrl を与えるとキャッシュのキーにだけその URL を使う（応答・公開 URL は変えない） */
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
          case (None, _)                  => Future.successful(TitleSyncOutcome.Unchanged)
          case (Some(_), None)            => Future.successful(TitleSyncOutcome.Conflicted) // ETag が取れない対象には書かない
          case (Some(next), Some(etag))   =>
            store.replace(next, etag).flatMap { written =>
              if written then Future.successful(TitleSyncOutcome.Updated)
              else if n < BoardTitleSync.MaxAttempts then attempt(n + 1)
              else Future.successful(TitleSyncOutcome.Conflicted)
            }
        }
    }
  attempt(1)
}

// AdminHandler /admin/board save（概略）
for {
  _ <- e.ch3www.put(s"$bbs/head.txt", head).toFuture
  _ <- e.ch3www.put(s"$bbs/SETTING.TXT", settings).toFuture
  _ <- syncTitle(e, bbs, settings) // save の型は従来どおり Future[Unit]。成功時は従来どおり 303
} yield ()

private def syncTitle(e: WorkerEnv, bbs: String, settings: String): Future[Unit] =
  BoardId.create(bbs).toOption.fold(Future.unit) { id =>
    val now = (js.Date.now() / 1000).toLong // 時刻はハンドラで 1 回だけ読む
    // 投稿処理（BoardRepository.getBoardSettings → PostingService.updateHeadline）と同じ解析・同じ既定値
    val title = BbsSettings.create(settings, id).get("BBS_TITLE").getOrElse("undefined")
    BoardTitleSync(ArchiveIndexRepository.headlineStore(e))
      .sync(now, bbs, title)
      .map {
        case TitleSyncOutcome.Conflicted => console.error(s"headline title sync conflicted: $bbs")
        case _                           => ()
      }
      .recover { case _ => console.error(s"headline title sync failed: $bbs") } // 保存の失敗にしない
  }
```

- 同期は `SETTING.TXT` の保存が成功した後に、同じリクエスト内で待って実行する（303 で戻った画面の再読み込み時点で反映済みにするため。`waitUntil` にはしない）。
- 板 ID が `BoardId` の形式（英数字 1〜16 文字）でなければ、投稿処理でもその板の headline は作られないため同期しない。

3.5 業務ロジック

- `laterUnixtime(now: Long, current: String): Long`（common、`ArchiveIndexText`）：1 行目を整数として読めればそれと `now` の大きいほう、読めなければ `now`。
- `retitle` の判定
  - 2 行目以降を `JsText.trim` してから `<>` で分割し、`headline` と同じ条件（5 項目以上、板 ID 形式、板名が空でない）を満たし `f(0) == bbs` の最初の行を対象にする。
  - 対象行の `f(1) == title` なら None。
  - 書き換え後の行は `f.take(5)` を `<>` で結合する（`headline` の出力形式と同じ）。対象行以外の行は元の文字列のまま残す（`headline` のような再整形・301 行での切り詰めはしない）。
  - 1 行目を `unixtime` に置き換える。1 行目しか無い・空の `headline.txt` は対象行が無いので None。
- 板名 `title` が `<>` や改行を含む場合も、投稿時の `headline`（`BBS_TITLE` をそのまま書く）と同じく加工しない（Q6）。
- `BBS_TITLE` が無いときは投稿時と同じく `undefined`、空のときは空文字列を書く（空の板名の行は BBSMENU に出ない。投稿時と同じ）。
- 投稿処理はスレ設定を重ねた `BBS_TITLE` を書くため、スレ設定で `BBS_TITLE` が上書きされたスレに投稿があると板名はそのスレの値に戻る。これは既存の投稿処理の挙動で、本設計では変えない（Q8）。

C1 の対処（`BbsMenuHandler`）

- `extra` を `Seq("Cache-Control" -> "max-age=60, s-maxage=60")` にし、裸の `max-age`／`s-maxage` ヘッダーは出さない（Q2）。値 60 秒は現行・v5 の意図した値を維持する。
- 304 応答には従来どおり `extra` を付けない（`Responses.plain` の既存動作）。
- D5（Q2 (e)）：`req.cached(Some(<要求 URL に固定の内部クエリを付けたもの>))` とし、修正前の `Cache-Control` の無いエントリを使わない。内部クエリの名前・値は実装時に決め、コード中の定数にする。

C4 の対処（Q3 で承認されたときだけ）

- `BbsMenuHandler` で更新日を `toLocaleString("ja-JP", { timeZone: "Asia/Tokyo" })` で整形して `BbsMenuView` に渡す。表記の形式（`2023/11/15 7:13:20` 形式）は変えず、時刻だけ JST にする。

# 4. UI・画面項目

4.1 UI

- BBSMENU の画面構成・レイアウトは変えない。
- 管理画面 `/admin/board` の画面・遷移も変えない。現行の保存は成功時に 303 で同じ画面へ戻るだけで結果表示の仕組みが無いため、同期の失敗は画面に出さずログだけにする（失敗の画面表示は Q7）。

4.2 画面項目

［BBSMENU の更新日］

- 表示・入力形式：テキスト「更新日 {日時}」
- データ型：String
- データ取得元：`headline.txt` 1 行目
- 表示条件：常時
- 初期値：該当なし
- 入力制約：該当なし
- 変更：Q3 で承認された場合だけ JST 表記にする。

4.3 イベント・操作

［板設定の保存］

- 発生条件：管理画面 `/admin/board` で「保存」（`action=save`）
- 呼び出す関数・API：R2 保存 → `BoardTitleSync.sync`
- 画面への反映：なし（既存どおり 303 で同じ画面へ戻る）
- 画面遷移：既存どおり

4.4 画面状態

- 初期表示・データ取得中・データなし・入力中：既存どおり（変更なし）。
- エラー時：同期失敗は保存自体を失敗扱いにせず、ログだけ出す（5 章）。`SETTING.TXT` 保存の失敗は既存どおり 400 画面。

# 5. 異常系

［headline.txt の ETag 競合が続く］

- 発生箇所：`BoardTitleSync.sync`
- 発生条件：3 回続けて書き込みが ETag 不一致
- エラー型・例外：`TitleSyncOutcome.Conflicted`
- 処理継続・中断：同期を中断。`SETTING.TXT` の保存は成功扱い（303）
- 利用者への通知：なし（`console.error` に板 ID と結果だけ。画面表示は Q7）
- データ・システム状態への影響：`headline.txt` の板名は古いまま
- 復旧方法：再保存、または次の sage でない投稿で自然に反映

［headline.txt が無い・ETag が取れない］

- 発生箇所：`BoardTitleSync.sync`
- 発生条件：R2 に `headline.txt` が無い（`Unchanged`）、ETag が無い（`Conflicted`）
- 処理継続・中断：書かない。新規作成もしない
- 利用者への通知：なし（ETag が無いときだけ `console.error`）
- データ・システム状態への影響：なし
- 復旧方法：投稿で `headline.txt` が作られると反映

［R2 の読み書き例外］

- 発生箇所：`HeadlineStore.read`／`replace`
- 発生条件：R2 障害
- エラー型・例外：失敗した Future
- 処理継続・中断：`AdminHandler` の `syncTitle` 内の `recover` で捕捉し、保存は成功扱い（既存の `SETTING.TXT` 保存失敗は従来どおり 400 画面）
- 利用者への通知：なし（`console.error`）
- データ・システム状態への影響：`headline.txt` は変わらないか、書けていれば新しい内容（R2 の put は原子的）
- 復旧方法：再保存

［BBSMENU 生成時の異常］

- 既存どおり（`headline.txt` が無ければ 404、例外は 500）。変更なし。

# 6. 非機能要件

性能・スケーラビリティ

- BBSMENU：変更なし（R2 1 回読み、Cache API）。`Cache-Control` によりエッジでの保持期間が 60 秒に定まる。エッジで最大 60 秒経った応答をブラウザがさらに 60 秒使い得るため、反映の遅れは最大で約 2 分（`Age` ヘッダーは付けない）。
- 管理画面保存：R2 の読み書きが最大 3 往復増える（管理操作のみ、頻度は低い）。

可用性・信頼性

- 同期の失敗は板設定の保存を妨げない。自然回復経路（次の投稿）がある。

セキュリティ

- 同期は Basic 認証済みの管理画面 POST からだけ実行する。公開経路から `headline.txt` を書き換える経路は追加しない。
- 調査中に、`AdminHandler` が `origin` ヘッダーを読むだけで検査していない（管理画面 POST に Origin/CSRF 検査が無い）ことを確認した。本 Issue の範囲外のため変更せず、7.4 に記録する。

保守性・拡張性

- 板名の書き換え規則は common の純粋関数にし、DO・R2 に依存させない。`AdminHandler` の R2 直接操作は既存のまま（管理画面の SPA 化 #10 で整理する）。新しい同期処理は service/repository に置き、移行時に再利用できるようにする。

互換性

- 本文バイト列：C4 を採用しない限り変えない。採用時は更新日の時刻部分だけ変わる。
- ヘッダー：裸の `max-age`／`s-maxage` をやめて `Cache-Control` を出す（Q2）。非標準ヘッダーを読む専ブラは確認されていない（7.4）。
- `headline.txt` の形式は変えない。

アクセシビリティ

- 該当なし（BBSMENU の表示構造を変えないため）。

運用・監視

- 同期の `Conflicted`／例外は `console.error` に板 ID と結果だけを出す（本文・個人情報は出さない）。

リソース・コスト

- R2 の Class A/B 操作が管理画面保存時に数回増えるのみ。

# 7. その他

7.1 テスト観点

- 正常系
  - `ArchiveIndexText.retitle`：対象行の板名だけが変わり、1 行目が `unixtime` になる。ほかの行・行順・3〜5 項目目は変わらない。
  - `BoardTitleSync.sync`：板名が変わる → `Updated` で書き込み 1 回。
  - `BbsMenuHandler`：200 応答に `Cache-Control: max-age=60, s-maxage=60` があり、`max-age`／`s-maxage` ヘッダーが無い。本文バイト列は従来と同じ（C4 不採用時）。
  - 管理画面 `save` 後に `/bbsmenu.html`（キャッシュを空にした状態）と `/headline/subject.txt` が新しい板名を返し、`Last-Modified` が進む。`save` は従来どおり 303 を返す。
  - `PublicRequest.cached` を通した状態：板名変更後、キャッシュ済みエントリが無ければ新しい板名、キャッシュ済みなら（テストダブル上で）エントリが新しい `Cache-Control` を持つ。
  - キャッシュ済みエントリに対する `If-Modified-Since` 付き要求の挙動（キャッシュ当たりの場合 200 を返す現行挙動を変えないこと）。
- 異常系
  - 対象板の行が無い・`headline.txt` が無い → `Unchanged`、書き込みなし。
  - ETag 不一致が 1・2 回 → 再試行して `Updated`。3 回 → `Conflicted`、ログのみで 303、`SETTING.TXT` は保存済み。
  - R2 例外 → ログのみ、保存は成功扱い（303）。
  - 1 行目が投稿で `now` より新しい時刻に更新された後の再試行 → 1 行目は投稿の時刻のまま（戻らない）。
- 境界値
  - 1 行目だけの `headline.txt`、空文字、末尾改行の有無、前後空白付きの行、5 項目を超える行、同じ板 ID の行が複数ある（最初の行だけ）。
  - `BBS_TITLE` が無い → `undefined`、空 → 空文字列。`<DIR_NAME>` を含む板名、キーの前後空白（投稿処理の解析と同じ結果になること）。
  - 板 ID が `BoardId` の形式でない → 同期しない。
- 業務ルール
  - 板名が同じなら書かない（冪等）。
  - `saveCreationLimit` では同期しない。
- 不変条件
  - `retitle` の結果を `headline`（投稿時）に通しても、ほかの板の行が失われない。
- 状態遷移：該当なし（状態を持たない）
- データ整合性
  - 投稿処理の `writeHeadline` との競合（テスト用 R2 で ETag を途中で変える）。
- 並行実行
  - 同期中に投稿が `headline.txt` を更新 → 同期が読み直して投稿後の内容に板名を反映する。
- 既存機能への影響
  - `PublicRoutesSuite` の BBSMENU テスト（裸ヘッダーを確かめる 505 行付近のテストと、`cache-control` が無いことを確かめる 490 行付近のテスト）を `Cache-Control` 前提に更新。`RendererShellSuite`・`tests/bbsmenu.test.js`・Monazilla ルーティング統合テストが通る。
  - 304（`If-Modified-Since`）の既存テストが通る。

7.2 設計上の判断

- D1：C1 は非標準ヘッダーを標準の `Cache-Control` に置き換える
  - 代替案：裸ヘッダーも残す／`no-store` にする。
  - 採用理由：KB-05 の方針（正式な `Cache-Control` への統一）に合い、ブラウザのヒューリスティック鮮度と Cache API の保持期間を 60 秒に限定できる。`no-store` は v5 の Cache API 利用意図と負荷対策を失う。値は v5／現行の意図した 60 秒を維持し、新しい値を決めない。
- D2：C3 は管理画面保存時に `headline.txt` の該当行だけ板名を書き換える
  - 代替案 A：BBSMENU 生成時に全板の `SETTING.TXT` を読む（板数分の R2 読み込みが毎回発生し、並びや存在の基準も変わる）。
  - 代替案 B：同期しない（投稿で直るのを待つ）。
  - 採用理由：既存の形式と並びの規則を保ったまま、保存操作の直後に反映できる。行が無い板（未投稿の新設板）に行を作らないのは、`headline` の行は最終投稿の key と本文を持つ形式で、投稿の無い行を作ると `/headline/subject.txt` に存在しないスレが出るため（Q4）。
- D3：Cache API の明示的な削除（`caches.default.delete`）は行わない
  - 代替案：保存時に `/bbsmenu.html` のキャッシュを削除する。
  - 採用理由：Cache API はデータセンター単位で、管理者のリクエストが通ったデータセンターしか消えず効果が限定的。D1 で保持期間が 60 秒に定まれば十分と判断した（Q2 で確認）。
- D4：1 行目の時刻を同期時刻（ただし現在の 1 行目より前にはしない）にする
  - 採用理由：`Last-Modified` を進めないと `If-Modified-Since` を送る専ブラが 304 を受け続け、板名変更が届かない（C3 の一部）。1 行目の意味が「最終投稿時刻」から「最終更新時刻（投稿または板名変更）」に広がるため Q9 で確認する。
- D5：デプロイ前に Cache API に入ったエントリの扱い
  - 検討事項：Cache API のキーは要求 URL で決まり、応答ヘッダーを変えても既存エントリは置き換わらない。`Cache-Control` の無いエントリがどれだけ残るかは未確認（7.4）。
  - 採用案：`BbsMenuHandler` が使うキャッシュキーを一度だけ変える（キー用 URL に固定の版を示す内部クエリを付ける。応答・公開 URL は変えない）。これにより修正前のエントリは使われず、自然に消える。
  - 代替案：何もしない（既存エントリの保持期間次第）／デプロイ後に手動でキャッシュを消す（Cache API の `delete` はデータセンター単位で、全データセンターに届かない）。
  - 採用理由：既存エントリの保持期間が不明でも、デプロイ直後から修正が効く。ただし `PublicRequest.cached` にキーの指定を足す変更になるため Q2 で確認する。
- D6：`HeadlineStore` は `domain/posting.StoredIndex` をそのまま使う
  - 採用理由：headline.txt は投稿処理のファイルで、型を移すと投稿側の変更が広がる。境界の整理はストレージ改修（#72）で行う。

7.3 未決事項・確認事項

- Q1：Issue の「更新」は何を指し、どの経路で観測したか
  - 選択肢：(a) 管理画面での板名変更 (b) 板の追加 (c) 一覧の並び（最近書き込みのあった板の順） (d) 更新日の表示 (e) 当時の手動 `bbsmenu.html`（削除済み経路）の内容。観測経路は Web／専ブラ（名前）。
  - 推奨案：(a) と、キャッシュ一般（C1）を対象にする。理由：現行コードで確実に「反映されない」状態を作るのは C1 と C3。(e) なら既に解消済みの可能性がある。
- Q2：キャッシュヘッダーと既存キャッシュの扱い
  - 選択肢：(a) `Cache-Control: max-age=60, s-maxage=60` のみ（裸ヘッダー廃止） (b) (a) に加えて裸ヘッダーも残す (c) KB-05 記載の `public, max-age=5, s-maxage=1` (d) 保存時に Cache API の削除も行う。既存エントリについて (e) キャッシュキーを一度変える（D5） (f) 何もしない。
  - 推奨案：(a) と (e)。理由：現行の値を保ち、非標準ヘッダーは効果が無い。(c) は値の変更でエッジ負荷が増える。(d) はデータセンター単位でしか効かない（D3）。(e) は既存エントリの保持期間が不明でも確実に効く。
- Q3：更新日を JST 表記にするか（C4）
  - 選択肢：(a) JST にする（本文バイト列の時刻部分だけ変わる） (b) 現状維持（UTC）。
  - 推奨案：(a)。理由：利用者は日本時間で読むため、9 時間古く見えることが「反映されない」誤認の原因になり得る。ただし出力の変更なので承認が必要。
- Q4：投稿の無い新設板を BBSMENU に出すか
  - 選択肢：(a) 本 Issue の対象外（現行・v5 どおり、初投稿で出る） (b) 板一覧の別の情報源（板の登録簿）を設ける。
  - 推奨案：(a)。理由：(b) は新しいストレージと一覧の基準の変更を伴い、#72 のストレージ設計（板 DO・D1 ディレクトリ）で扱うのが適切。必要なら別 Issue にする。
- Q5：`/{bbs}/subject.txt`・`/{bbs}/kako/subject.txt` の裸ヘッダー（KB-05 の残り）も直すか
  - 推奨案：本 Issue では BBSMENU だけにし、KB-05 の状態を「一部未対応」に訂正して記録する。理由：Issue の範囲外で、subject.txt は専ブラの巡回負荷に直結するため別途判断が要る。
- Q6：`BBS_TITLE` に `<>` が含まれる場合
  - 推奨案：投稿時の `headline` と同じく加工しない（現状どおり）。理由：既存の書き込み規則と揃える。検証・置換は別途の判断。
- Q7：同期の失敗を管理画面に表示するか
  - 選択肢：(a) 表示しない（ログのみ。本設計） (b) 303 の戻り先にクエリ（例：同期失敗の印）を付けて板管理画面に注意文を出す。
  - 推奨案：(a)。理由：現行の管理画面に結果表示の仕組みが無く、(b) は新しい UI 仕様になる。管理画面は SPA 化（#10）で作り直す予定。失敗しても次の投稿で自然に直る。
- Q8：スレ設定で `BBS_TITLE` を上書きしたスレへの投稿が headline の板名を書き換える既存挙動
  - 推奨案：本 Issue では変えない。理由：投稿処理の既存挙動で、BBSMENU の板名がスレの値に変わる可能性はあるが、Issue の範囲外。問題であれば別 Issue にする。
- Q9：headline.txt 1 行目（BBSMENU の「更新日」と `/headline/subject.txt` の `Last-Modified`）を板名変更でも進めてよいか
  - 選択肢：(a) 進める（本設計、D4） (b) 進めない（板名変更は `If-Modified-Since` を送る専ブラに次の投稿まで届かない）。
  - 推奨案：(a)。理由：進めないと C3 の対処が 304 を受ける専ブラに効かない。

7.4 特記事項

- Workers Cache API が `Cache-Control` の無い応答をどれだけ保持するかは、設計時の実行環境から Cloudflare の文書（developers.cloudflare.com）へ接続できず確認していない。実装時に文書と本番相当の挙動で確認し、結果をこの節に追記する。
- 本番環境で実際にどの原因が起きていたかは確認していない（本番操作は行わない）。
- 実装時に docs/既知不具合台帳.md へ KB-45 として本件（C1〜C4 と対処）を記録し、KB-05 の「固定済」に BBSMENU（と Q5 の範囲）が未対応だったことを注記する。
- docs/現行システム仕様書.md §10 の `/bbsmenu.html` 行（データ源「R2 `bbsmenu.html` or `headline.txt`」）と `/admin/menu` 行は削除済み機能を含むため、実装時に v6 の現状に注記する。
- 調査中に見つけた別件：管理画面の POST に Origin/CSRF 検査が無い（`AdminHandler` で `origin` を読むが使っていない）。本 Issue では変えず、別 Issue での対応を提案する。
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
- （AIレビュー・高）管理画面の保存は成功時 303 で結果画面が無く、`save` は `Future[Unit]` のため、注意文の表示案は成り立たない → 画面表示をやめてログのみにし、同期は局所の `recover` で保存の失敗にしないと明記。画面表示は Q7。
- （AIレビュー・高）板名の解析が投稿処理と異なり、管理画面と投稿で板名が交互に書き換わり得る → 投稿処理と同じ `BbsSettings.create` と既定値（無ければ `undefined`、空は空文字列）に揃えた。スレ設定の上書きは Q8。
- （AIレビュー・高）デプロイ前に Cache API に入ったエントリは応答ヘッダーを変えても残る → D5（キャッシュキーを一度変える）を追加し Q2 に含めた。
- （AIレビュー・中）再試行で `Last-Modified` が戻り得る → 1 行目は `now` と現在値の大きいほう（`laterUnixtime`）にし、テストを追加。
- （AIレビュー・中）「既存の Origin 検査」という誤記 → 訂正し、検査が無いことを 6 章・7.4 に記録。
- （AIレビュー・中）1 行目の意味の変更が未決事項に無い → Q9 を追加。
- （AIレビュー・中）テスト観点の不足（キャッシュ当たり、条件付き要求、解析の一致、303、490 行付近の既存テスト） → 7.1 に追加。
- （AIレビュー・中）反映遅れの上限の過小評価 → 約 2 分と訂正。
- （AIレビュー・低）削除コミットの誤り → `bbsmenu.html` 読み込み経路は 5e4c5636 と訂正。
- （AIレビュー・低）`replace` の Doc と型の矛盾、`service/board` 新設と `StoredIndex` の参照 → Doc を直し、2.2 と D6 に記載。
- （AIレビュー・低）`ThreadCreationSettings` への依存 → `BbsSettings` に変えて解消。
