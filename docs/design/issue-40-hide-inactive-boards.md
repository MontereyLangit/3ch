詳細設計書：板一覧（BBSMENU）から使われていない板を自動で隠す

- 設計者：Claude（夜間タスク）
- 関連Issue：#40
- 関連する機能要件・外部設計：
  - #40 本文：運用情報板 >>88「板一覧が使われてない板で溢れてるから消した方がいいよぉ」、>>89（管理人）「自動で消すようにするか」
  - `docs/現行システム仕様書.md` §3.6（`headline.txt` の形式）、§11 の `/bbsmenu.html`
  - `docs/handler-rendering.md`「BBSMENU（Web と専ブラの共用）」
  - 関連：#50（BBSMENU への更新が反映されない。キャッシュの問題の疑い）、`docs/既知不具合台帳.md` KB-05・KB-07

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - 板一覧（`/bbsmenu.html`）に、一定期間使われていない板を載せない。判定は自動で行い、管理画面での手作業は要らない（>>89「自動で消す」）。
  - 「使われていない」の定義と期間は Issue に無い。本書は「`headline.txt` に記録された板の最終 age 書き込み時刻が、表示期間より古い板を隠す」を推奨案とする（7.3 Q1・Q2）。
  - 隠すのは一覧への掲載だけで、板そのもの（板top、subject.txt、dat、書き込み、SETTING.TXT）は変えない。隠れた板に sage でない書き込み（スレ立てを含む）があると、次の一覧の生成から再び載る。
  - 本書で「age 書き込み」は `SageRule.sage` が偽の書き込みを指す。メール欄の sage だけでなく、`BBS_FORCE_SAGE` の期限を過ぎたスレへの返信と、`BBS_LIVE` 板の返信の 9 割も sage になり headline を更新しない。スレ立ては常に age。
- 入出力
  - 入力：R2 `headline.txt`（変更しない）、リクエスト時刻、`If-Modified-Since`。
  - 出力：`/bbsmenu.html`（Shift_JIS の HTML。形式は変えず、載る板の行が減る）。
- 業務ルール
  - 表示する：`now < 最終age時刻 + 表示期間`。境界の `now = 最終age時刻 + 表示期間` から隠す。
  - 最終age時刻（headline の 3 項目目）が数値として読めない行は、従来どおり表示する（判定できない板を勝手に隠さない。7.2 D3）。
  - 最終age時刻が未来（時計のずれ等）の行は表示する（上の式から自然にそうなる）。
  - 常に表示する板（除外リスト）を設けるかは 7.3 Q3。
  - 並び順・見出し・リンク先・「更新日」の書式は変えない。
- 制約事項
  - Monazilla 互換：BBSMENU の HTML 構造（`<b>` 見出し、`<a>` と `<br>` の並び、改行、Shift_JIS、`max-age`/`s-maxage` 60、304）を変えない。
  - 保存形式を変えない：`headline.txt` の書き込み（`ArchiveIndexText.headline`）、Board/Thread DO、R2 のキーは変更しない。
  - 現在時刻は handler（境界）で 1 回だけ読み、純粋関数に渡す。
- 対象範囲
  - `/bbsmenu.html` の生成（`BbsMenuHandler`）と、判定の純粋関数（common）、そのテスト、`docs/現行システム仕様書.md`・`docs/handler-rendering.md` の追記。
  - 対象外：`/headline/subject.txt`（全体ヘッドラインはそのまま。7.3 Q4）、板の削除や書き込み禁止、管理画面、#50 のキャッシュ不具合の修正。

1.2 既存実装

- 関連するクラス・モジュール・関数
  - `bbs/src/main/scala/io/_3ch/bbs/handler/monazilla/BbsMenuHandler.scala`：R2 `headline.txt` を読み、2 行目以降を `<>` で分割し `PublicSupport.validHead` で絞り、`(板ID, 板名)` の並びを `BbsMenuView` に渡す。`Last-Modified` は 1 行目の時刻（無ければ処理開始時刻）。応答は `req.cached` でエッジキャッシュに入る。
  - `bbs/src/main/scala/io/_3ch/bbs/views/BbsMenuView.scala`：Web と専ブラ共用の HTML。Web では `bbs-menu` island（`bbs-client/.../BbsMenuClient.scala`）が DOM を読み取って描き直す。
  - `common/src/main/scala/io/_3ch/common/domain/posting/ArchiveIndexText.scala`：`headline`。age 書き込み（sage でない投稿）のたびに、その板の行を先頭に置き、同じ板の古い行を消す。1 行目の更新時刻のあとに、新しい行 1 + 既存から最大 300 の板の行（1 板 1 行）を残す。3 項目目はその投稿の unixtime。
  - `PostingService.updateHeadline`：`context.sage` なら headline を更新しない。吸い込み（swallow）された投稿も更新しない。ETag 競合（KB-07）で headline の書き込みが落ちると、その投稿は反映されない。
- 現状の実装・仕様
  - BBSMENU は「最近 age 書き込みのあった板」の順に、headline に残っている板をすべて載せる。SETTING.TXT が無い板にも書き込めるため（既定の設定で動く）、試しに作られた板などが一覧に残り続ける。これが Issue の「溢れている」状態。
  - headline の 3 項目目（最終 age 時刻）は BBSMENU では使っていない。
- 再利用する処理：`headline.txt` の読み出し（`PublicSupport.read`）、`validHead`、`BbsMenuView`、`MonazillaRenderer.respond`、`req.cached`。
- 変更・削除する処理：`BbsMenuHandler.serve` の板の抽出部分と `modified` の算出。削除する処理は無い。
- 既存機能への影響
  - 専ブラも同じ HTML を読むため、専ブラの板一覧からも隠れる（7.3 Q4）。登録済みの板 URL はそのまま使える。
  - Web の `bbs-menu` island は DOM から読むだけなので変更不要。件数表示・検索は載った板だけが対象になる。ただし板が 0 件だと `BbsMenuClient.read`（`boardCount > 0`）が何もしないため、Tailwind の画面に置き換わらず、元の一覧（見出しだけ）がそのまま見える（§4.4）。
  - BBSMENU の応答は `Cache-Control` を出さず、裸の `max-age`・`s-maxage` ヘッダだけを出している（`PublicRoutesSuite` が `cache-control` 無しを確認している。KB-05 は固定済とされるがこの経路は未変更）。`req.cached` は 200 を URL 単位で Cache API に入れ、書き込みでも消さない。キャッシュの寿命はこのヘッダでは制御できていない可能性があり、#50（更新が反映されない）の原因候補である（§2.4・7.3 Q6）。
  - `PublicRoutesSuite` の BBSMENU テストは headline の時刻が 1700000000（2023 年）の固定データを使っている。時計を固定するか時刻を合わせる修正が要る（7.1）。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

- 取得：R2（`ch3www`）`headline.txt` を従来どおり 1 回読む。取得条件・形式は変えない。
- 更新：なし（書き込みは発生しない）。
- データ間の関連：headline の 1 行 = 1 板。3 項目目が最終 age 時刻（秒）。

2.2 データ型

既存の型を使う（R2 の `String` 本文）。新しい保存用の型は無い。

2.3 インターフェース

該当なし（Repository・DO・R2 のインターフェースは変えない。`PublicSupport.read` をそのまま使う）。

2.4 データ整合性

- 読み取りのみで、トランザクション・排他は不要。
- 判定はリクエスト時刻に依存するため、同じ `headline.txt` でも時刻が進むと結果が変わる。キャッシュとの整合は §3.5「Last-Modified」と 7.2 D2 で扱う。
- エッジキャッシュ（`req.cached`）に入った応答は従来どおり再利用される。現在の応答は `Cache-Control` を持たないため、キャッシュの寿命は 60 秒に制御されていない可能性がある（§1.2）。その場合、キャッシュに残る間は隠すべき板も載り続ける。新しい書き込みが一覧に出ない #50 と同じ原因で、本件の効果も本番で確認できない（7.3 Q6）。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | レイヤー | 依存先 |
| --- | --- | --- | --- |
| `BoardMenu`（新規、`common/.../domain/BoardMenu.scala`） | 板一覧に載せる板の判定と、一覧の更新時刻の算出。純粋関数 | domain（common、JVM/JS 共通） | なし |
| `BbsMenuHandler`（変更） | headline の読み出し、現在時刻の取得、`BoardMenu` の呼び出し、View への受け渡しと応答 | handler | `BoardMenu`、`BbsMenuView`、`PublicSupport` |
| `BbsMenuView`（変更なし） | HTML の描画 | views | — |

service 層は作らない。R2 の 1 ファイルを読んで純粋関数を 1 つ呼ぶだけで、既存の BBSMENU も handler 内で完結しているため（7.2 D4）。

3.2 データ型

```scala
package io._3ch.common.domain

/**
 * 板一覧に載せる候補の 1 板（headline.txt の 1 行）
 * @param board 板 ID（headline の 1 項目目。validHead を通ったもの）
 * @param title 板名（2 項目目）
 * @param lastAged 最終 age 書き込みの unixtime（秒、3 項目目）。数字だけでなければ None
 */
final case class MenuBoard(board: String, title: String, lastAged: Option[Long])

/**
 * 板一覧に載せる板と、一覧が最後に変わった時刻
 * @param boards 載せる板（headline の順のまま）
 * @param modified 一覧が最後に変わった unixtime（秒）。headline の時刻が読めず、隠れた板も無ければ None
 */
final case class BoardMenuListing(boards: Seq[MenuBoard], modified: Option[Long])
```

`board` は `BoardId` にしない。`BoardId` は英数字 16 文字までで、headline の `validHead`（`-`・`_` を許す）より狭く、型を変えると今載っている板が消えるため。

3.3 インターフェース

```scala
object BoardMenu {

  /** 最終 age 書き込みからこの秒数が過ぎた板を一覧から隠す（値は 7.3 Q2） */
  val ActiveSeconds: Long

  /** 3 項目目を最終 age 時刻として読む。数字だけでないか、MaxUnixtime を超えれば None */
  def lastAged(field: String): Option[Long]

  /**
   * now 時点で一覧に載せる板と、一覧の更新時刻を決める。
   * lastAged が None の板と、now < lastAged + activeSeconds の板を載せる。
   * modified は headlineUpdated と、now までに隠れた板が隠れた時刻（lastAged + activeSeconds）のうち最大のもの
   * @param headlineUpdated headline.txt 1 行目の時刻。読めなければ None
   */
  def listing(boards: Seq[MenuBoard], headlineUpdated: Option[Long], now: Long, activeSeconds: Long): BoardMenuListing
}
```

- `MaxUnixtime` は `lastAged + activeSeconds` が `Long` であふれないための上限（例：`99999999999`、西暦 5138 年）。これを超える値は判定できない行として扱い、表示する（D3）。`private` 定数にする。
- `activeSeconds` を引数にするのはテストで境界を指定するため。本番の呼び出しは `ActiveSeconds` を渡す。
- 7.3 Q3 で除外リストが承認された場合のみ、`listing` に `pinned: Set[String]` を足し、`pinned` に含まれる板は期間にかかわらず載せる（除外リストを使わないなら引数も定数も作らない）。

3.4 関数の組み合わせ

```scala
// BbsMenuHandler.serve（変更後の要点）
val requested = new js.Date()                       // 既存の fallback。現在時刻はここで 1 回だけ読む
val now = (requested.getTime() / 1000).toLong
read(req.env, "headline.txt").map {
  case None       => notFound("/bbsmenu.html")       // 従来どおり
  case Some(text) =>
    val rows = text.split("\n", -1)
    val updated = if rows.length > 1 then date(rows(0), true) else requested  // 従来どおり（ミリ秒の Date）
    val candidates = rows.drop(1).map(row => trim(row).split("<>", -1)).filter(validHead)
      .map(f => MenuBoard(f(0), f(1), BoardMenu.lastAged(f(2)))).toSeq
    val updatedSeconds = Option(updated.getTime()).filterNot(_.isNaN).map(ms => (ms / 1000).toLong)
    val shown = BoardMenu.listing(candidates, updatedSeconds, now, BoardMenu.ActiveSeconds)
    // 隠れた時刻が headline の時刻より新しいときだけ置き換える。それ以外は従来の Date（Invalid Date やミリ秒を含む）のまま
    val modified = shown.modified.filter(s => updatedSeconds.forall(_ < s)).fold(updated)(s => new js.Date(s * 1000d))
    val view = BbsMenuView(shown.boards.map(b => b.board -> b.title), toLocaleString(updated))  // 更新日の表示は 7.3 Q7
    MonazillaRenderer.respond(view, modified = modified, since = req.header("if-modified-since"), extra = 従来どおり)
}
```

- 1 行目の時刻が数値でない（`parseInt` が NaN）場合、`headlineUpdated` は None。隠れた板が無ければ `modified` も None で、従来どおり `Invalid Date`（304 を返さない）。隠れた板があれば隠れた時刻だけで決める。0（1970 年）を渡すと、以後どの `If-Modified-Since` にも 304 を返し古い一覧が残るため、使わない。
- `MonazillaRenderer.respond` に渡す `modified` だけを置き換え、「更新日」の表示は従来どおり headline の時刻とする案を推奨する（7.3 Q7）。
- `validHead` は 5 項目以上を保証するので `f(2)` は常にある。

3.5 業務ロジック

- 表示判定：`lastAged.forall(t => now < t + activeSeconds)`。
- `lastAged`：`field` が `^[0-9]+$` に合い `toLongOption` で読めれば `Some`。空・負号・小数・空白入りは `None`（trim 済みの行を分割しているので前後の空白は無い）。
- 更新時刻（Last-Modified）：
  - `hiddenAt = boards.flatMap(b => b.lastAged.map(_ + activeSeconds)).filter(_ <= now)`
  - `modified = (headlineUpdated.toList ++ hiddenAt).maxOption`
  - `If-Modified-Since` は秒単位、`modified` も秒単位なので、`Responses.plain` のミリ秒比較で境界がずれない。
  - 理由：headline が変わらなくても時間の経過で板が消えると一覧が変わる。従来の「headline の 1 行目の時刻」のままだと、専ブラやブラウザの `If-Modified-Since` に 304 を返し続け、古い一覧が残る。消えた時刻を含めれば、消えた後の最初の取得で 200 を返せる（7.2 D2）。
  - 隠れた板が無ければ従来と同じ値になる。
- 並び順：headline の順（最近 age の順）のまま。フィルタだけを行う。
- 全部隠れた場合：板の行が 0 件の HTML を 200 で返す（`headline.txt` が無いときの 404 とは区別する）。

# 4. UI・画面項目

4.1 UI

- 画面の構成・見た目は変えない（`BbsMenuView` と `bbs-menu` island はそのまま）。一覧に載る板が減るだけ。
- 「一定期間使われていない板は表示していません」などの注記を足すかは Issue に無いので足さない（7.3 Q5）。

4.2 画面項目

［板リンク］

- 表示・入力形式：従来どおり `<a href="https://www.3ch.io/{板ID}/">{板名}</a><br>`
- データ型：`MenuBoard`
- データ取得元・設定先：R2 `headline.txt`
- 表示・入力条件：§3.5 の表示判定を満たす板だけ
- 初期値・入力制約：該当なし（表示のみ）

［更新日］

- 表示・入力形式：従来どおり `更新日 {toLocaleString("ja-JP")}`
- データ取得元：従来どおり headline 1 行目の時刻（推奨。7.3 Q7）。隠れた時刻を含めるかは Q7 で決める

4.3 イベント・操作

該当なし（新しい操作は無い。検索・開閉は既存の island のまま）。

4.4 画面状態

- 正常表示：載せる板の一覧。
- データなし：`headline.txt` が無ければ従来どおり 404。あるが全部隠れた場合は見出しだけの一覧（200）。このとき Web の island は板 0 件で何もしないので、スタイルの無い元の HTML が見える。全部隠れるのは全板で表示期間を超えて age が無い場合だけで、実運用ではまず起きないため、この挙動を受け入れる（変更は Issue の範囲外）。
- エラー時：従来どおり `guard` が 500 を返す。
- 初期表示・取得中・編集中：該当なし（SSR の静的 HTML）。

# 5. 異常系

［headline の最終 age 時刻が読めない行］

- 発生箇所：`BoardMenu.lastAged`
- 発生条件：3 項目目が空・数字以外
- エラー型・例外：例外にしない（`None`）
- 処理継続・中断：継続。その板は表示する
- 利用者への通知：なし
- データ・システム状態への影響：なし
- 復旧方法：その板に sage でない書き込み（スレ立てを含む）があると正しい行に置き換わる

［headline.txt が読めない（R2 障害）］

- 発生箇所：`PublicSupport.read`
- 発生条件・処理：従来どおり。`guard` で 500、キャッシュには入らない
- データへの影響：なし

［書き込みがあるのに隠れる板］

- 発生箇所：`BoardMenu.listing`（判定材料の headline 側）
- 発生条件：返信がすべて sage（メール欄、`BBS_FORCE_SAGE` を過ぎた古いスレ、`BBS_LIVE` の 9 割）、吸い込み、headline の ETag 競合で書き込みが落ちた
- エラー型・例外：なし（仕様上の限界）
- 処理継続・中断：継続。その板は隠れる
- 利用者への通知：なし
- 復旧方法：その板でのスレ立てか sage でない返信。メール欄を空にするだけでは、`BBS_FORCE_SAGE` を過ぎたスレでは戻らない（7.3 Q1）

［headline の時刻が極端に大きい］

- 発生条件：3 項目目が `MaxUnixtime` を超える（`Long` のあふれを防ぐ）
- 処理：判定できない行として表示する

［時計のずれ］

- 発生条件：投稿時の unixtime がリクエスト時刻より未来
- 処理：`now < lastAged + activeSeconds` なので表示する。隠すのが遅れるだけで、誤って隠すことは無い

# 6. 非機能要件

性能・スケーラビリティ

- 追加の I/O は無い（R2 の読み出しは従来の 1 回だけ）。判定は最大約 300 行の線形処理。

可用性・信頼性

- 判定できない行は表示側に倒す（誤って板を隠さない）。

セキュリティ

- 該当なし（公開済みの headline のデータだけを使う。秘匿情報・認可に関係しない）。

保守性・拡張性

- 判定は common の純粋関数に置き、JVM/JS 両方の munit でテストする。表示期間は 1 か所の定数。

互換性

- BBSMENU の HTML 構造・文字コード・ヘッダは変えない。`headline.txt` と `/headline/subject.txt` は変えない。
- `Last-Modified` は「隠れた時刻」を含めて従来以上の値になるだけで、時刻が戻ることは無い。

アクセシビリティ

- 該当なし（マークアップを変えない）。

運用・監視

- ログ・設定の追加は無い。表示期間を変えるにはコード変更とデプロイが要る（7.3 Q2）。

リソース・コスト

- 増加なし。

# 7. その他

7.1 テスト観点

- `BoardMenuSuite`（common、JVM/JS）
  - 正常系：期間内の板は載り、期間外の板は隠れる。headline の順を保つ。
  - 境界値：`now = lastAged + activeSeconds - 1` は表示、`now = lastAged + activeSeconds` は非表示。`lastAged > now` は表示。
  - 異常系：`lastAged` が空・`abc`・`-1`・`1.5`・`17 00`・`MaxUnixtime + 1`・`9223372036854775807` は `None` になり表示される。
  - 更新時刻：隠れた板が無ければ `headlineUpdated`。隠れた板があれば `max(headlineUpdated, lastAged + activeSeconds)`。複数あれば最大。
  - 全部隠れる場合は空の `boards`。
  - `headlineUpdated` が None：隠れた板が無ければ `modified` は None、あれば隠れた時刻の最大。
  - `Long` は Scala.js でエミュレートされるため、`BoardMenuSuite` は common の共有テスト（JVM と JS の両方）に置く。
- `PublicRoutesSuite`（handler、JS）
  - 既存の BBSMENU テスト（304 のテストを含む）を `HandlerTestKit.withFixedTime` で headline の時刻に近い固定時刻にして実行し、HTML の完全一致テストは変えない。固定時計は引数なしの `new Date()` だけを差し替え、handler の `new js.Date()` はこれに当たる。
  - 隠れていた板に新しい age の行が入ると再び載り、`Last-Modified` が進むこと。
  - headline の 1 行目が数値でない場合：隠れた板が無ければ従来どおり `Invalid Date`（304 にならない）、あれば隠れた時刻。
  - headline が 1 行以下なら従来どおり処理開始時刻を使う。
  - 古い板と新しい板が混ざった headline で、古い板のリンクが出ないこと。
  - 古い板が隠れた直後の時刻を `If-Modified-Since` に入れると 304、headline の時刻だけを入れると 200（隠れた分の更新が伝わる）。
  - `/headline/subject.txt` は古い板も含めて従来どおり返す。
- 既存機能への影響：`tests/bbsmenu.test.js`（island の hydrate）、`MonazillaRoutingSuite`、Node の統合テストが通ること。

7.2 設計上の判断

- D1 判定の材料
  - 検討事項：「使われていない」を何で判定するか。
  - 採用案：`headline.txt` の最終 age 時刻。
  - 代替案：(a) 各板の Board DO / subject.txt を読み、sage を含む最終書き込み時刻やスレ数で判定する。(b) 管理画面で手動の非表示リストを持つ。
  - 採用理由：追加の I/O と保存形式の変更が無く、既に一覧の元データにある。(a) は一覧の取得ごとに最大 300 板分の DO/R2 アクセスが要る（または新しい集計の保存が要り、Phase 1 の保存形式維持に反する）。(b) は >>89「自動で消す」に合わない。sage だけで使われる板が隠れる弱点は 7.3 Q1 で確認する。
- D2 Last-Modified に隠れた時刻を含める
  - 採用理由：時間経過だけで一覧が変わるため、従来の値のままだと 304 で古い一覧が残る。値は単調に増え、隠れた板が無ければ従来と同じになる。
  - 代替案：`Last-Modified` を常に現在時刻にする（304 が効かなくなり、専ブラの取得が毎回 200 になる）。採らない。
  - 「更新日」の表示には使わない（推奨。誰も書き込んでいない時刻が「更新日」に出るのを避ける。7.3 Q7）。
- D3 判定できない行は表示する
  - 採用理由：現状の一覧から理由なく板が消えるのを避ける。
- D4 service 層を作らない
  - 採用理由：I/O 1 回と純粋関数 1 回で、既存の BBSMENU も handler で完結している。AGENTS.md の「機械的な層分けを避ける」に従う。業務判定は common の domain に置く。
- D5 表示期間をコード定数にする
  - 代替案：wrangler.jsonc の `vars`、R2 の設定ファイル。
  - 採用理由：使われる設定は 1 つで、変更頻度も低い見込み。使われない設定経路を増やさない（AGENTS.md）。運用で頻繁に変える必要があれば Q2 で選び直す。

7.3 未決事項・確認事項

- Q1「使われていない」の定義
  - 質問：何をもって使われていないとするか。
  - 選択肢：(A) 最終 age 書き込みからの経過時間（headline）。(B) sage も含む最終書き込みからの経過時間（各板の読み出しが必要）。(C) スレ数・書き込み数などの量。
  - 推奨案：(A)。理由は D1。弱点：返信がすべて sage になる板（`BBS_FORCE_SAGE` を過ぎた古いスレだけの板、`BBS_LIVE` の板の 9 割の返信、メール欄 sage）、吸い込み、headline の ETag 競合では、書き込みがあっても隠れうる。戻すにはスレ立てか sage でない返信が要る。この弱点を受け入れるか、(B) のために新しい集計（保存形式の変更）を別 Issue にするかを決めてほしい。
- Q2 表示期間
  - 質問：最終 age 書き込みから何日で隠すか。設定の置き場所はコード定数でよいか。
  - 選択肢：7 日／30 日／90 日。
  - 推奨案：30 日（コード定数）。理由：週 1 回程度の板を消さず、試しに作られて放置された板は 1 か月で消える。本番の `headline.txt` の最終 age 時刻の分布は確認していない（本タスクは本番データを読まない）。`/headline/subject.txt` の 3 項目目を日数ごとに数えれば、各案で何板が隠れるか分かるので、管理人の判断材料にしてほしい。
- Q3 常に表示する板（除外リスト）
  - 質問：運用情報板（operate）・削除依頼板（saku）・荒らし報告板（arashi）など、期間にかかわらず一覧に残す板を設けるか。
  - 選択肢：(A) 設けない。(B) コード定数で固定の一覧を持つ。
  - 推奨案：(B) で上の 3 板。ガイドから案内している窓口の板が一覧から消えるのを避けるため。ただし headline に行が無い板（300 板の外に押し出された板）は板名が分からないので、除外リストでも表示できない。不要なら (A) とし、引数・定数を作らない。
- Q4 対象の範囲（専ブラ）
  - 質問：専ブラが読む BBSMENU からも隠してよいか。`/headline/subject.txt` は対象外でよいか。
  - 選択肢：(A) Web・専ブラ共通の BBSMENU で隠す。(B) Web の island だけで隠す（HTML に時刻を持たせて専ブラ互換の HTML を変えるか、island が `/headline/subject.txt` を追加で取得する。後者はリクエストが 1 回増え、JS の無い Web 表示では隠れない）。
  - 推奨案：(A)、headline は対象外。BBSMENU は 1 つの HTML を共用しており、専ブラの利用者も同じく一覧の溢れの影響を受けるため。登録済みの板 URL は使い続けられる。
- Q5 隠したことの案内
  - 質問：一覧に「一定期間使われていない板は表示していません」等の注記を出すか。
  - 推奨案：出さない（Issue に無い）。必要なら文言を指定してもらう。
- Q6 #50 との関係（依存）
  - 質問：BBSMENU の応答は `Cache-Control` を持たず、`req.cached` のキャッシュ寿命が制御されていない可能性がある（§1.2・§2.4）。そうなら本件を入れても、キャッシュに残る間は隠すべき板が載り続け、本番で効果を確認できない。どう扱うか。
  - 選択肢：(A) 本件はコードとテストだけを完了とし、本番での確認は #50 の修正後とする。(B) #50 を先に直す。(C) 本件に BBSMENU の `Cache-Control` 修正を含める（専ブラ・Cache API の挙動が変わるので #50 の調査が要る）。
  - 推奨案：(A)。#50 の原因は未確定で、キャッシュ方式の変更は本件の範囲を超える。本件の受け入れ確認（本番）は #50 の解決に依存することを PR に明記する。
- Q7「更新日」の表示
  - 質問：「更新日」は現在「最後に age 書き込みがあった時刻」を意味する。板が隠れた時刻を含めると、誰も書き込んでいない時刻が出る。どちらにするか。
  - 選択肢：(A) 更新日は従来どおり headline の時刻、`Last-Modified` だけ隠れた時刻を含める。(B) 両方に隠れた時刻を含める。
  - 推奨案：(A)。表示の意味を変えず、キャッシュの再検証だけを正しくする。

7.4 特記事項

- `headline.txt` の 1 行目が数値でない場合、従来から `Last-Modified` が `Invalid Date` になる。本件では挙動を変えず、`listing` には 0 を渡して隠れた時刻だけで更新時刻を決める（その場合の `Last-Modified` は隠れた板があれば有効な日時になる）。既存の不整合として記録のみ。
- エッジキャッシュは URL 単位で 1 つなので、隠す処理の反映はキャッシュの残り時間だけ遅れる。現在の応答は裸の `max-age`・`s-maxage` ヘッダだけで `Cache-Control` が無く、残り時間が 60 秒に収まる保証は無い（7.3 Q6）。
- 実装計画（承認後）：① `BoardMenu` とテスト（common）、② `BbsMenuHandler` の変更と `PublicRoutesSuite`、③ 仕様書（`docs/現行システム仕様書.md` §3.6・§11、`docs/handler-rendering.md`）の追記。依存の追加は無い。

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

- セルフレビュー（§8 の観点）
  - 1 行目の時刻が数値でないときの `headlineUpdated` の扱いが未定義だった → §3.4 と 7.4 に追記した。
  - 除外リストを無条件に設計に入れると Issue に無い仕様の追加になる → 7.3 Q3 の承認時のみ作る条件付きにした。
- サブエージェントレビュー（9 件、すべて対応）
  1. 高：キャッシュの記述が実装と違う（`Cache-Control` 無し、寿命が 60 秒に制御されていない可能性）→ §1.2・§2.4・7.4 を直し、Q6 を依存として選択肢つきに書き直した。
  2. 中：1 行目が数値でないとき 0 を渡すと 1970 年になり 304 が続く → `headlineUpdated: Option[Long]`、`modified: Option[Long]` にし、隠れた板が無ければ従来の `Invalid Date` を保つ（§3.2〜3.5）。
  3. 中：「age で書けば戻る」は不正確（`BBS_FORCE_SAGE`・`BBS_LIVE`・吸い込み・ETag 競合）→ §1.1・§1.2・§5・Q1 に追記し、復旧手段を「スレ立てか sage でない返信」に直した。
  4. 中：「更新日」の意味が変わるのに確認事項に無い → Q7 を追加し、推奨案（更新日は従来どおり、`Last-Modified` だけ変える）を疑似コードに反映した。
  5. 低：全部隠れると island が置き換えない → §1.2・§4.4 に記載し、受け入れるとした。
  6. 低：3 項目目が巨大だと `Long` があふれて隠れる → `MaxUnixtime` を超える値を None にし、テストを追加した。
  7. 低：テスト観点の不足 → 再表示、1 行目が数値でない場合、1 行以下、固定時計の使い方、JVM/JS 共有テストを §7.1 に追加した。
  8. 低：headline の行数の記述 → 「1 行目 + 最大 301 板」に直した。
  9. 低：Q2 に本番の分布を未確認と明記し、Q4(B) に `/headline/subject.txt` を取得する案と不採用理由を足した。

- Codex レビュー（2026-12-07、ドキュメントのみの変更のため IntelliJ inspect は省略）
  1. 高：キャッシュヒット時は R2 読み込みも時刻判定も走らない（§2.4、Q6）。`PublicRequest.cached` は保存済み応答をそのまま返し、`max-age`/`s-maxage` が個別ヘッダーの現行実装では 60 秒以内の反映を受け入れ条件にできない。#50 を公開条件にするか、許容遅延と検証条件を確定する。
  2. 高：200 応答には `Last-Modified` が付かない（§3.4–3.5、§7.1）。`MonazillaRenderer` は `Responses.plain` に `"html"` を渡し、`Last-Modified` を付けるのは 304 と `"plain"` の 200 のみ。再掲載でヘッダーが進むテストは現状の変更範囲では成立しない。200 にも付けるかを明記し、初回取得から再検証までを通しで確認する。
  3. 中：一覧が変わっても 304 になる場合がある（§3.5、D2）。1 行目の時刻が未来にずれていると `max(headlineUpdated, hiddenAt)` は板が消えても変わらない。秒単位のため、非表示境界と再掲載が同じ秒だと同値になる。成立条件を明記し、両ケースをテストに加える。
  4. 中：常時表示の例外が更新時刻の式に反映されていない（§3.3・3.5、Q3）。例外リスト採用時は、例外板を非表示判定と `hiddenAt` 集計の両方から除外する。
  5. 中：「単調増加」「空一覧」の記述が条件付き応答と矛盾する（§3.5、§6、D2、§7.4）。`modified` は現在のファイルから再計算するため R2 の旧版復元などで後退し得る。全板が隠れても有効な `If-Modified-Since` があれば 304 になり得る。空一覧の無条件取得は 200、同一一覧の再検証は 304、ファイル欠落は 404 と区別する。§7.4 の「0 を渡す」は §3.4 の `None` に統一する。
  6. 中：テスト観点の不足（§7.1）。同一 `headline.txt` で「境界直前に取得 → 境界以後に直前の時刻で再検証して 200 とリンク消失 → 再検証で 304 → age 更新でリンク復帰」の通しテストと、キャッシュ保存済み応答のケースを追加する。
  7. 低：「最大 300 行」は読み取り側の保証ではない（§1.2、§6）。`ArchiveIndexText.headline` は新規 1 行＋既存最大 300 行を残すため板行は最大 301 行で、`BbsMenuHandler` は R2 の全行を読む。計算量は入力行数に比例すると記述する。
