詳細設計書：投稿者ログへの接続情報（送信元ポート等）の記録

- 設計者：Claude（夜間タスク）
- 関連Issue：#44
- 関連する機能要件・外部設計：#44 本文、docs/現行システム仕様書.md §3.2（投稿者ログ形式）、docs/admin.md（投稿者ログの保持・閲覧）、#72（次世代ストレージ。人手対応専用）、#97（投稿スナップショットテストの整理）

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - CGNAT・DS-Lite 等の共有 IPv4 環境での発信者情報開示対応や不正投稿の調査に備え、成功した投稿（スレ立てを含む）の投稿者ログに接続情報を追加で記録する。
- 入出力
  - 入力：bbs.cgi へのリクエストのヘッダと `request.cf`。

    | 項目（Issue） | 取得元 | 本設計での扱い |
    | --- | --- | --- |
    | `source_ip` | `CF-Connecting-IP` | 既存の `IP:{host}` に記録済み（加工なし）。変更しない |
    | `source_port` | Transform Rule が付ける `X-3ch-Source-Port`（`cf.edge.client_port`） | 新規。信頼できる経路のときだけ採用 |
    | `destination_ip` | `X-3ch-Destination-IP`（`cf.edge.server_ip`） | 新規。同上 |
    | `destination_port` | `X-3ch-Destination-Port`（`cf.edge.server_port`） | 新規。同上 |
    | `transport_protocol` | `request.cf.httpProtocol` から判定（HTTP/3 → UDP、HTTP/1.x・HTTP/2 → TCP） | 新規 |
    | `received_at` | リクエスト受信時刻（UTC、ミリ秒） | 新規。投稿処理の開始時に1回読む時計の値 |
    | `cf_ray_id` | `CF-Ray` ヘッダ | 新規 |

  - 出力：Thread DO の `log` に追記する1行（§3.5 の書式）。dat・subject.txt・公開 API・Web 画面・エラー画面には出さない。
- 業務ルール
  - 対象は Web 版・Monazilla（bbs.cgi）で成功した投稿。両者は同じ `PostingService.post` を通る。拒否した投稿は記録しない（現行どおり log は書かない）。
  - 各ポートは 1〜65535 の整数として検証し、取得できない値・不正な値は記録しない（「NULL」相当として `-` を書く）。
  - 公開用識別子（ID・識別子・スレタイの投稿者ID等）の生成に送信元ポートを使わない。
  - 投稿者ログは非公開。参照は既存の管理画面（ログ閲覧）に限る。
- 制約事項
  - Workers の `request.cf` には送信元ポートが無いため、Cloudflare の Request Header Transform Rules（Set dynamic）でヘッダを付ける必要がある。ルールの設定・プラン確認・実機検証は利用者（人間）の作業で、本設計ではアプリ側の受け取りと手順の記述だけを行う。
  - `cf.edge.server_ip` は BYOIP 利用者以外では意味のある値にならない可能性がある（Issue 記載）。取得できなければ `-` を記録する。
  - 保存先は現行の Thread DO の `log`（KV 形式の文字列）。新しい DB スキーマは #72（人手対応専用）の範囲で、本設計では扱わない。
- 対象範囲
  - 対象：接続情報の取得・検証、ヘッダ偽装への対策、log 行への追記、テスト、運用手順（Transform Rules の設定内容と検証手順）の docs 記述。
  - 対象外：保持期間による自動削除、管理者の閲覧監査、ActivityPub（未実装）、新ストレージへの移行（#72・#27）。理由と確認事項は 7.3。

1.2 既存実装

- 関連するクラス・モジュール・関数
  - `bbs/.../service/posting/PostingRequest.scala`：`PostingRequest.from(request)` がヘッダと `request.cf`（asn・country 等）を読む境界。`host` は `CF-Connecting-IP` に転送ヘッダを `<…>` で付けた表示用の値。
  - `bbs/.../service/posting/PostingService.scala`：`initial` で `ports.clock.nowMillis()` を1回読み `PostingContext.time`（ミリ秒の文字列）にする。`userInfo = UserInfo(...)` を作り、`updateThread` で `DatLineFormatter.logLine(number, userInfo.text)` を `ports.threads.addRes` に渡す。
  - `common/.../domain/posting/UserInfo.scala`：`text` は `UID:{uid} IP:{host} AS{asn}-{country},{region},{city}Device:{device} UA:{userAgent}`。log 行のほか、PHOEBE 上限ルール（`rules.cap(lv, userInfo.text)`）と規制判定（`ModerationInput`）の対象文字列にも使う。
  - `common/.../domain/posting/DatLineFormatter.scala`：`logLine(number, userInfo)` = `{number}<>{userInfo}`、`renumberLog` は先頭のレス番号だけを置き換える。
  - `bbs/.../durable/Thread.scala`：`addRes` が `dat`・`log`・`modifiedAt` 等を1回の `storage.put` で保存する。スレ移動・旧スレの取り込みは `log` 文字列を丸ごとコピーする。
  - `bbs/.../handler/AdminHandler.scala`：管理画面で `log` をそのまま表示する。
- 現状の実装・仕様
  - 送信元ポート・宛先・Ray ID・受信時刻・プロトコルは記録していない。
  - `wrangler.jsonc` に `routes`・`workers_dev` の指定が無く、workers.dev 経由の到達を設定で塞いでいない（既定は有効）。
- 再利用する処理：`PostingRequest.from` の cf 読み出し、`PostingContext.time`、`DatLineFormatter.logLine`、Thread DO の `addRes`。
- 変更・削除する処理：`PostingRequest`（接続情報の追加）、`PostingService.updateThread`（log 行の組み立て）。削除はなし。
- 既存機能への影響
  - log 行の書式が変わる（§3.5、先頭に接続情報が付く）。既存行は書き換えない。
  - `UserInfo.text` は変えないので、規制・PHOEBE ルールの照合対象は変わらない。
  - 投稿スナップショット（`tests/snapshots/posting/`、log を含むもの約155件）を更新する必要がある。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

- 取得：なし（接続情報はリクエストから得る）。
- 書き込み：Thread DO の `log` キーに、成功した投稿の log 行を追記する（現行の `addRes` と同じ）。
- 更新条件：現行どおり `addRes` が受理したとき（`ThreadWriteGuard` 等を通過）。拒否・失敗時は書かない。
- データ間の関連：log 行の先頭のレス番号で dat の行と対応する（`renumberLog` が確定番号に置き換える。現行どおり）。板・スレは DO 名（`{bbs}/{key}`）で対応する。

2.2 データ型

- ストレージの型は変えない（`log` は LF 区切りの文字列）。行の書式だけを拡張する（§3.5）。

2.3 インターフェース

- 変更なし。`ThreadStore.addRes(board, key, datLine, logLine, posting)` と Thread DO の `addRes(datLine, logLine, posting)` はそのまま使い、`logLine` の中身だけが変わる。

2.4 データ整合性

- トランザクション境界：dat と log は Thread DO の同じ `storage.put` で保存されるため、投稿受理とログ保存は原子的。ログだけ失敗して投稿が残る状態は起きない（Issue の「投稿受理とログ保存の整合性」はこれで満たし、別途の再試行処理は設けない）。
- 排他制御：現行の `locked` のまま。
- 不変条件：log の各行は `{レス番号}<>` で始まる。新書式でも満たす。
- 冪等性：現行どおり（変更なし）。
- キャッシュとの整合性：該当なし（log はキャッシュしない）。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | レイヤー | 依存先 |
| --- | --- | --- | --- |
| `ConnectionInfo`（新規、common） | 接続情報の値と、検証済みの値から log 用文字列を作る純粋関数 | domain（common/domain/posting） | なし |
| `ConnectionInfo` の部品関数（`port`・`rayId`・`ipAddress`・`transport`） | 生の文字列を検証して型付きの値にする | domain（同上） | なし |
| `PostingRequest`（変更） | ヘッダ・cf・URL を読み、信頼できる経路かを判定し、生の接続情報を持つ | service/posting（境界） | `external.web.Request`、`ConnectionInfo` |
| `PostingService`（変更） | 受信時刻と `PostingRequest` の値から `ConnectionInfo` を作り、log 行に付ける | service/posting | `ConnectionInfo`、`DatLineFormatter` |

3.2 データ型

```scala
package io._3ch.common.domain.posting

/** 投稿者ログに残す接続情報。取得できない・不正な値は None */
final case class ConnectionInfo(
    receivedAtMillis: Long,
    rayId: Option[String],
    httpProtocol: Option[String],
    transport: Option[Transport],
    sourcePort: Option[Int],
    destinationIp: Option[String],
    destinationPort: Option[Int]
) {

  /** log 行に書く文字列。値が無い欄は - にする（§3.5） */
  def text: String
}

/** Transform Rules が付けるヘッダの検証前の値。無いヘッダは空文字列 */
final case class EdgeHeaders(sourcePort: String, destinationIp: String, destinationPort: String)

/** 転送に使ったプロトコル */
enum Transport {
  case Tcp, Udp
}
```

`PostingRequest` に足すフィールド（生の値。検証は `ConnectionInfo` 側）：

```scala
    rayId: String,                 // CF-Ray。無ければ空文字列
    httpProtocol: Option[String],  // request.cf.httpProtocol
    edge: Option[EdgeHeaders]      // 信頼できる経路のときだけ Some（EdgeHeaders は common）
```

```scala
object PostingRequest {

  /** X-3ch-* ヘッダを信頼するか。URL のホスト名が本番ホスト（www.3ch.io・www.3chbbs.com）のときだけ true */
  def trustsEdgeHeaders(hostname: String): Boolean
}
```

3.3 インターフェース

```scala
object ConnectionInfo {

  /** 生の値を検証して組み立てる。信頼できないヘッダは edge = None で渡す */
  def of(
      receivedAtMillis: Long,
      rayId: String,
      httpProtocol: Option[String],
      edge: Option[EdgeHeaders]
  ): ConnectionInfo

  /** 1〜65535 の10進整数だけを受け付ける。符号・空白・先頭の 0・範囲外は None */
  def port(raw: String): Option[Int]

  /** CF-Ray の形（英数字とハイフン、1〜64 文字）だけを受け付ける */
  def rayId(raw: String): Option[String]

  /** IPv4 または IPv6 の文字種と長さ（45 文字以下）だけを受け付ける。正規化はしない */
  def ipAddress(raw: String): Option[String]

  /** HTTP/3 は Udp、HTTP/1.0・HTTP/1.1・HTTP/2 は Tcp、それ以外は None */
  def transport(httpProtocol: String): Option[Transport]
}
```

- `EdgeHeaders` は検証前の値の入れ物なので common に置き、`ConnectionInfo.of` の引数にする（bbs → common の依存は既存と同じ向き）。
- 経路の判定は `PostingRequest.from` の中で行う（§3.5）。

3.4 関数の組み合わせ

```scala
// PostingRequest.from（境界）
val edge =
  Option.when(PostingRequest.trustsEdgeHeaders(new URL(request.url).hostname))(
    EdgeHeaders(header("x-3ch-source-port"), header("x-3ch-destination-ip"), header("x-3ch-destination-port"))
  )
PostingRequest(..., rayId = header("cf-ray"), httpProtocol = metadata("httpProtocol"), edge = edge)

// PostingService.initial：受信時刻は既存の nowMillis を1回だけ読む（PostingContext.time と同じ値）
// PostingService.updateThread
val connection = ConnectionInfo.of(spaced.time.toDouble.toLong, request.rayId, request.httpProtocol, request.edge)
val logLine = DatLineFormatter.logLine(spaced.number.toString, connection.text + " " + userInfo.text)
ports.threads.addRes(board.id, form.key, dat, logLine, posting)
```

- `updateThread` に `request: PostingRequest`（または作成済みの `ConnectionInfo`）を渡す引数を1つ足す。`ConnectionInfo` は `post` の先頭近くで作って値として渡し、時計を再度読まない。
- 規制判定・PHOEBE 上限・識別子生成（`identify`・`makeShikibetsu`）には `ConnectionInfo` を渡さない。

3.5 業務ルール

- log 行の書式（新）：

  ```
  {レス番号}<>Recv:{受信時刻ミリ秒} Ray:{Ray ID} Proto:{httpProtocol}/{TCP|UDP} SrcPort:{送信元ポート} DstIP:{宛先IP} DstPort:{宛先ポート} UID:{uid} IP:{host} AS...（以降は現行の userInfo.text）
  ```

  - 例：`3<>Recv:1765197296789 Ray:8f1a2b3c4d5e6f70-NRT Proto:HTTP/2/TCP SrcPort:51234 DstIP:- DstPort:443 UID: IP:192.0.2.1 AS...`
  - 値が無い欄は `-`。`Proto` は `{httpProtocol か -}/{TCP・UDP か -}`。
  - 接続情報を `UID:` の前に置く理由：後ろの欄（host・Device・UA）は利用者が送る任意の文字列を含みうるため、末尾に足すと境界が曖昧になる。前に置けば、検証済みの固定書式の欄（空白を含まない）だけが先に並び、機械的に切り出せる（7.2）。
  - 受信時刻は UNIX エポックからのミリ秒（UTC）。ISO 8601 文字列にしない理由は 7.2。
- ヘッダ偽装への対策（信頼できる経路の判定）：
  - Transform Rules の Set は同名のヘッダを上書きするので、ルールが適用される経路では利用者の送った値は残らない。
  - ルールが適用されない経路（workers.dev、ローカル、ルールの対象外のホスト）では利用者が同名ヘッダを送れるため、リクエスト URL のホスト名が本番ホスト（`www.3ch.io`・`www.3chbbs.com`。既存の Referer 検査と同じ集合）のときだけ `X-3ch-*` を採用する。それ以外は `edge = None` で、各欄は `-`。
  - 内部サブリクエスト（Worker から自分自身への fetch 等）は現状 bbs.cgi に対して行っていない。将来行う場合も本番ホスト名で呼ぶと偽装可能になるため、その時点で別途検討する（7.4）。
  - `CF-Connecting-IP`・`CF-Ray`・`request.cf` は Cloudflare が付け、利用者が上書きできないため経路判定の対象外。
- 検証：
  - ポート：`^[1-9][0-9]{0,4}$` かつ 65535 以下。
  - Ray ID：`^[0-9A-Za-z-]{1,64}$`。
  - IP：`^[0-9A-Fa-f:.]{2,45}$`（IPv4・IPv6 の文字種だけ。log の区切りを壊す文字を入れないための検査で、厳密な構文検査はしない）。
  - httpProtocol：`^[A-Za-z0-9./]{1,16}$` に合わないものは `-`。
- 公開用識別子：`ConnectionInfo` は `identify`・`makeShikibetsu` に渡らないので、識別子は送信元ポートに依存しない（テストで確かめる。7.1）。

# 4. UI・画面項目

4.1 UI

該当なし（新しい画面・表示項目は作らない。管理画面の「投稿者ログ」は log を生のまま表示するので、追記した欄もそのまま見える）。

4.2 画面項目

該当なし（同上）。

4.3 イベント・操作

該当なし（同上）。

4.4 画面状態

該当なし（同上）。投稿エラー画面に出す `host` は変えず、接続情報は出さない。

# 5. 異常系

［X-3ch-* ヘッダが無い・不正］

- 発生箇所：`ConnectionInfo.of`
- 発生条件：Transform Rules 未設定、値が範囲外・数値でない、`cf.edge.server_ip` が空など
- エラー型・例外：なし（None にする）
- 処理継続・中断：継続。投稿は通常どおり受理する
- 利用者への通知：なし
- データ・システム状態への影響：該当欄が `-` になる
- 復旧方法：Transform Rules の設定を見直す（運用手順）

［信頼できない経路から X-3ch-* ヘッダが送られた］

- 発生箇所：`PostingRequest.from`
- 発生条件：workers.dev・ローカル等、本番ホスト以外の URL への投稿
- エラー型・例外：なし（`edge = None`）
- 処理継続・中断：継続。ヘッダの値は記録しない
- 利用者への通知：なし（拒否すると経路の判定方法を利用者に知らせることになるため）
- データ・システム状態への影響：該当欄が `-`
- 復旧方法：不要

［CF-Ray・httpProtocol が無い］

- 発生箇所：`ConnectionInfo.of`
- 発生条件：ローカル開発、テスト
- エラー型・例外：なし
- 処理継続・中断：継続
- 利用者への通知：なし
- データ・システム状態への影響：`Ray:-`、`Proto:-/-`
- 復旧方法：不要

［log の保存失敗］

- 現行どおり。dat と同じ `put` なので、失敗すれば投稿自体が失敗（既存の内部エラー）になる。本設計で新たな失敗点は増えない。

# 6. 非機能要件

性能・スケーラビリティ

- 1投稿あたり log が約 100 バイト増える。Thread DO の値サイズは現行の dat 上限内で問題にならない見込み（dat 1行より小さい）。処理は文字列の検証と連結だけ。

可用性・信頼性

- 接続情報の取得に失敗しても投稿は止めない。

セキュリティ

- 偽装対策は §3.5。log は非公開で、dat・公開 API・エラー画面・`console.log` に出さない。
- 送信元ポートは個人の特定に近い情報なので、新たなログ出力（Workers Logs 等）には含めない。

保守性・拡張性

- 検証と書式は common の純粋関数にまとめ、単体テストする。新ストレージ（#72）で列に分けるときは、§3.5 の固定書式から機械的に移せる。

互換性

- dat・subject.txt・Monazilla の応答は変わらない。
- log の既存行は書き換えない。新旧の行が混在し、新しい行は `<>` の直後が `Recv:` で始まるかで判別できる。
- log 行を解析しているコードは現状ない（管理画面は生表示）。

アクセシビリティ

- 該当なし（UI 変更なし）。

運用・監視

- Transform Rules の設定内容と検証手順を `docs/admin.md`（または新規の運用 docs）に書く：
  - ルール：対象ホスト（`www.3ch.io`・`www.3chbbs.com`）、Set dynamic で §1.1 の3ヘッダ。
  - 検証：HTTP/1.1・HTTP/2・HTTP/3、IPv4・IPv6 で投稿し、管理画面のログで各欄を確認する。
- 設定・検証は利用者が行う。本タスクは実施しない。

リソース・コスト

- Transform Rules の利用可否・ルール数の上限は契約プランに依存する（利用者が確認）。

# 7. その他

7.1 テスト観点

- 正常系
  - Transform ヘッダ・CF-Ray・httpProtocol が揃った本番ホストへの投稿（スレ立て・レス）で、log 行が §3.5 の書式になる。
  - HTTP/1.1・HTTP/2 → TCP、HTTP/3 → UDP。
- 異常系
  - ヘッダ欠損・数値でない・範囲外 → `-`、投稿は成功。
  - 本番ホスト以外（127.0.0.1、`*.workers.dev`）への投稿で X-3ch-* を送っても記録されない。
  - 値に `<>`・改行・空白を含む偽装 → 検証で弾かれ `-`。
- 境界値
  - ポート `0`・`1`・`65535`・`65536`・`01`・`+80`・` 80`・空文字列。
  - Ray ID 64 文字・65 文字、IP 45 文字・46 文字。
- 業務ルール
  - 識別子（`makeShikibetsu` の結果）と `UserInfo.text` が送信元ポートの有無・値によって変わらない。
  - 拒否された投稿では log が増えない（既存）。
- 不変条件
  - 新しい log 行も `{番号}<>` で始まり、`renumberLog` が番号だけを置き換える。
- 状態遷移
  - 該当なし（状態を持たない）。
- データ整合性
  - dat と log の行数が投稿ごとに1行ずつ増える（既存の storage-atomicity テストで担保。変更がないことを確認）。
- 並行実行
  - 該当なし（既存の Thread DO のロックに変更なし）。
- 既存機能への影響
  - 投稿スナップショット（log を含む約155件）を既存の更新手順（`--include-tags=update`）で更新し、差分が log 行の先頭の接続情報だけであることを確認する。
  - dat・subject.txt・応答本文のスナップショットに差分が無い。
  - 管理画面の投稿者ログ表示・スレ移動・旧スレ取り込みが従来どおり動く。

7.2 設計上の判断

- 検討事項：保存先
  - 採用案：既存の Thread DO `log` 行に追記する。
  - 代替案：(a) Thread DO に別キー（例：`connections`）を追加する。(b) #72 の新 DB スキーマに列を追加する。
  - 採用理由：dat と同じ `put` で原子的に保存でき、移動・取り込み・管理画面表示が既存のコピー処理のまま対応する。(a) は移動・取り込み・管理画面の変更が増える。(b) は #72 が人手対応専用で、本 Issue だけで新スキーマを作れない。
- 検討事項：log 行内の位置
  - 採用案：`{番号}<>` の直後、`UID:` の前。
  - 代替案：`UA:` の後ろ（末尾）、または `<>` で区切った新しい欄。
  - 採用理由：末尾は UA の任意文字列と境界が曖昧になる。`<>` 区切りの新欄は「2番目の欄が userInfo」という現行仕様書（§3.2）の前提を変える。先頭なら固定書式の欄だけが並ぶ。
- 検討事項：受信時刻の表現
  - 採用案：エポックミリ秒の整数。
  - 代替案：ISO 8601（`2026-12-08T12:34:56.789Z`）。
  - 採用理由：common は JVM/JS 共通の純粋コードで、`java.time` を Scala.js で使うには依存の追加が要る。エポックミリ秒は UTC・ミリ秒精度の要件を満たし、既存の `PostingContext.time` と同じ値をそのまま使える。
- 検討事項：`UserInfo.text` に含めるか
  - 採用案：含めない（log 行を組み立てるときだけ前に付ける）。
  - 採用理由：`UserInfo.text` は規制ルール・PHOEBE 上限の照合対象で、ポートや Ray ID を入れると既存ルールの一致結果が変わりうる。
- 検討事項：偽装ヘッダの判定方法
  - 採用案：リクエスト URL のホスト名が本番ホストのときだけ採用する。
  - 代替案：Transform Rules で秘密の固定値ヘッダも付け、Worker 側で Secret と照合する。
  - 採用理由：秘密値の新設・管理（Secret の設定は人手）が不要で、Set が同名ヘッダを上書きする性質と合わせれば十分。ただしルールの対象ホストとアプリの本番ホスト集合がずれると偽装が通るため、7.3 Q3 で確認する。

7.3 未決事項・確認事項

- Q1：保存先を現行の Thread DO `log` 行の拡張とし、新ストレージ（#72）での列化は #72 側で扱う方針でよいか。
  - 選択肢：A. 現行 log 行を拡張（本設計）／B. #72 の新スキーマ完成まで本 Issue を保留／C. Thread DO に別キーを追加。
  - 推奨：A。#72 は人手対応専用で、本 Issue から新スキーマに手を出せない。A は追記だけで既存データを書き換えず、後で機械的に移せる。
- Q2：log 行の書式（§3.5、接続情報を `UID:` の前に置く、エポックミリ秒、欠損は `-`）でよいか。
  - 選択肢：A. 本設計どおり／B. 末尾に付ける／C. 受信時刻を ISO 8601 にする。
  - 推奨：A（7.2 の理由）。
- Q3：X-3ch-* を信頼する条件を「URL のホスト名が `www.3ch.io`・`www.3chbbs.com`」としてよいか。Transform Rules はこの2ホストを対象に設定する前提でよいか。また workers.dev を無効化（`workers_dev: false`）する予定はあるか。
  - 選択肢：A. ホスト名判定（本設計）／B. 秘密の固定値ヘッダを追加で照合（Secret の追加が必要）／C. A に加えて workers.dev を無効化。
  - 推奨：A。C は `wrangler.jsonc` の変更でデプロイ設定に関わるため、本 Issue では行わず利用者の判断に委ねる。
- Q4：保持期間（原則3か月）と削除処理。現行の投稿者ログには保持期間による削除が無く、スレ削除後も保持する仕様（docs/admin.md）。接続情報だけを3か月で消す処理を本 Issue で作るか。
  - 選択肢：A. 本 Issue では作らず、#72（公開投稿と非公開の監査データを分けて約3か月保持）に委ねる／B. 本 Issue で log の接続情報欄を定期的に消す処理を作る。
  - 推奨：A。B は既存の log 文字列を書き換える処理になり、AGENTS.md の「保存済みデータを書き換えない」方針と #72 の範囲に触れる。プライバシーポリシーとの整合は利用者が確認する。
- Q5：管理者による投稿者ログ閲覧の監査記録。docs/admin-spa-auth-plan.md では管理 SPA（#10）の範囲で設計済み。本 Issue では扱わない方針でよいか。
  - 推奨：扱わない（#10 の範囲。現行の管理画面に監査記録を新設すると #10 と重複する）。
- Q6：Issue の受け入れ条件のうち「契約プラン・本番ドメインでの Transform Rules の利用可否」「HTTP/1.1・2・3、IPv4/IPv6 での実機検証」は利用者の作業とし、本タスクは手順を docs に書くまでとしてよいか。
  - 推奨：はい。Cloudflare ダッシュボードの設定と本番での確認はこのタスクでは行えない。
- Q7：ActivityPub 経由の投稿の扱い（Issue「配送元サーバーと実際の投稿者の接続情報を区別する」）。ActivityPub（#11）は未実装のため、本 Issue では扱わず #11 の設計で引き継ぐ方針でよいか。
  - 推奨：はい。未実装機能のためのコードは置かない（AGENTS.md）。#11 にこの要件をコメントで残す。

7.4 特記事項

- 投稿スナップショット（約155件）の更新が必要。#97（スナップショットの整理）と同時期に進む場合は差分が衝突しうるので、実装時に develop の状態を確認する。
- 将来 Worker 内部から bbs.cgi へのサブリクエストを行う場合、本番ホスト名で呼ぶと X-3ch-* が信頼されてしまう。その際は経路判定を見直す。
- 実装は `design-approved` 付与後に行う。依存の追加はなし。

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

（AI レビューの指摘と対応をここに記録する）
