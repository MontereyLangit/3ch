詳細設計書：投稿者ログへの接続情報（送信元ポート等）の記録

- 設計者：Claude（夜間タスク）
- 関連Issue：#44
- 関連する機能要件・外部設計：#44 本文、PR #113 の暫定方針コメント（2026-12-16）、#72（次世代ストレージ。人手対応専用）、#112（PHOEBE 周り・保存形式の変更予定）、#10（管理 SPA・閲覧監査）、#11（ActivityPub）、docs/現行システム仕様書.md §3.2（現行の投稿者ログ形式）、docs/admin.md

> 2026-12-16 の暫定方針を受けて改訂した。旧 `log` 文字列への追記はやめ、接続情報の抽出・検証・信頼境界を独立した部品として設計する。保存先（新しい投稿者ログ `poster_logs` の物理設計）は #72・#112 の人間設計に委ね、本設計では保存先に求める契約だけを書く。暫定方針は実装承認ではない。

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - CGNAT・DS-Lite 等の共有 IPv4 環境での発信者情報開示対応や不正投稿の調査に備え、成功した投稿（スレ立てを含む）ごとに接続情報を非公開の投稿者ログへ記録する。
  - 本設計の範囲は、リクエストから接続情報を取り出し、検証し、信頼できる値だけを型付きの値（`ConnectionInfo`）にするところまで。永続化は #72・#112 の投稿者ログ（`poster_logs`）に委ねる（§2）。
- 入出力
  - 入力：bbs.cgi へのリクエストのヘッダ、`request.cf`、リクエスト URL、Worker の環境変数（秘密マーカー。§3.5）。

    | 項目（Issue） | 取得元 | 型 | 取得できない・信頼できないとき |
    | --- | --- | --- | --- |
    | `source_ip` | `CF-Connecting-IP` | 検証済み IP 文字列 | NULL |
    | `source_port` | 入口（Transform Rule）が上書きする `X-3ch-Source-Port`（`cf.edge.client_port`） | 1〜65535 の整数 | NULL |
    | `destination_ip` | 同 `X-3ch-Destination-IP`（`cf.edge.server_ip`） | 検証済み IP 文字列 | NULL |
    | `destination_port` | 同 `X-3ch-Destination-Port`（`cf.edge.server_port`） | 1〜65535 の整数 | NULL |
    | `transport_protocol` | `request.cf.httpProtocol` から判定（HTTP/3 → UDP、HTTP/1.x・HTTP/2 → TCP） | TCP / UDP | NULL |
    | `received_at` | 投稿処理の開始時に1回読む時計の値 | UTC エポックミリ秒（整数） | 常にある |
    | `cf_ray_id` | `CF-Ray` ヘッダ | 検証済み文字列 | NULL |

  - 出力：`ConnectionInfo`（§3.2）。投稿者ログの保存先へ渡す。dat・subject.txt・公開 API・Web 画面・エラー画面・規制用の `UserInfo` には入れない。
- 業務ルール
  - 対象は Web 版・Monazilla（bbs.cgi）で成功した投稿。両者は同じ `PostingService.post` を通る。拒否した投稿は記録しない。連投規制で吸い込んだ投稿（`ThreadWriteResult.Swallowed`）を記録するかは保存先の設計（#72・#112）に合わせる（7.3 Q2）。
  - 値は検証し、取得できない・不正・入口の保証を確認できない値は NULL にする。偽装されうる値を記録しない。
  - 生の IP・ポートは非公開の投稿者ログにだけ渡す。既存の規制用 `UserInfo`・公開 dat・公開識別子の生成には混ぜない。
  - 投稿と投稿者ログは原子的に保存し、ログの永続化に失敗したら成功応答を返さない（§2.4）。
- 制約事項
  - Workers の `request.cf` には送信元ポートが無いため、Cloudflare 入口（Request Header Transform Rules）で値を付ける必要がある。ルールの設定・契約プランでの利用可否・HTTP/1.1・2・3／IPv4・IPv6・偽装ヘッダの本番確認は利用者（人間）の作業。本タスクは確認済みとみなさない。
  - `cf.edge.server_ip` は BYOIP 以外では意味のある値にならない可能性がある。取れなければ NULL。
  - #72・#112 の DB・移行・本番設定は自動で変更しない。
- 対象範囲
  - 対象：接続情報の抽出・検証・信頼境界の判定（`ConnectionInfo`・`EdgeTrust`）、保存先に求める契約、テスト観点、入口設定と本番確認の手順（docs）。
  - 対象外：`poster_logs` の物理設計・移行・保持期間 3 か月の削除処理（#72・人間設計）、旧 `log` 文字列への追記（別途承認が必要）、管理者の閲覧監査（#10）、ActivityPub（#11）。

1.2 既存実装

- 関連するクラス・モジュール・関数
  - `bbs/.../service/posting/PostingRequest.scala`：`PostingRequest.from(request)` がヘッダと `request.cf`（asn・country 等）を読む境界。`connectingIp` は `CF-Connecting-IP` をそのまま持つ（検証なし）。`host` は表示用で、転送ヘッダを `<…>` で付ける。
  - `bbs/.../service/posting/PostingService.scala`：`initial` で `ports.clock.nowMillis()` を1回読む。`UserInfo` を作り、`updateThread` で `DatLineFormatter.logLine(number, userInfo.text)` を `ports.threads.addRes` に渡す。
  - `common/.../domain/posting/UserInfo.scala`：`text` は現行 log 行の本体で、PHOEBE 上限ルールと規制判定の照合対象でもある。
  - `bbs/.../durable/Thread.scala`：`addRes` が `dat`・`log` 等を1回の `storage.put` で保存する。
  - `wrangler.jsonc`：`workers_dev`・`preview_urls`・`routes` の指定が無い（既定で workers.dev とプレビュー URL が有効になりうる）。
- 現状の実装・仕様
  - 送信元ポート・宛先・Ray ID・受信時刻・転送プロトコルは記録していない。`CF-Connecting-IP` は検証せずに log へ入る。
- 再利用する処理：`PostingRequest.from` の cf 読み出し、`initial` で読む時計の値。
- 変更・削除する処理：`PostingRequest` に接続情報の生の値と信頼判定の結果を足す（実装時）。現行の `log`・`UserInfo`・dat は変えない。
- 既存機能への影響
  - 本設計の範囲では保存形式を変えないので、dat・log・スナップショットへの影響は無い。
  - #112 が `PostingContext`・`PostingRequest` 周りを変更中のため、実装は #112 の取り込み後に行う（7.4）。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

- 取得：なし（接続情報はリクエストから得る）。
- 書き込み：#72・#112 で設計される非公開の投稿者ログ（`poster_logs`）に、成功した投稿1件につき1件。物理設計（テーブル・列・キー）は人間設計に従い、本設計では決めない。
- 保存先に求める契約（本設計から保存先への要求）：
  - §1.1 の7項目を個別の値として保存できる。NULL を表せる（`-` などの文字列で代用しない）。
  - 板・スレッド・レス番号と対応付けられる。
  - 投稿（公開レス）と同じトランザクション境界で保存される（§2.4）。
  - 公開データ（dat・公開 API・ActivityPub 配送）と分離される。
  - 保持期間（原則 3 か月）・削除・例外保全は #72 の人間設計に従う。
- 旧形式（現行 `log` 文字列）への追記は行わない。必要と判断された場合は別途承認を得て、そのときだけ欠損を `-` で書く（暫定方針 Q1・Q2）。

2.2 データ型

- 保存先の型は #72・#112 で決まる。本設計からは §3.2 の `ConnectionInfo` を渡す。

2.3 インターフェース

- 本設計では新しいポートを先に作らない（使われないコードを置かないため。AGENTS.md）。#72・#112 の投稿者ログが develop に入った時点で、次の形で結合する。
- 前提にする保存先（2026-12-19 時点。PR #112 の `feature/phoebe` ブランチにある草案 `docs/bd/PHOEBE_DDL.sql`。人間の設計で未マージのため、変われば合わせる）
  - 名前の不一致（2026-12-23 のレビュー）：#72 の案では同じ役割の表が `post_audit`（`res_no` 主キー、`created_at`・`expires_at`、非公開の `payload`）、#112 の草案では `poster_logs`。本設計ではどちらも「レスごとに1件の、非公開で正となる記録」の候補名として扱う。表の名前だけで準備ができたと判断しない。結合の前に保存先の担当者と最終的な対応を確かめ、保持・削除の経路が二重にならないようにする。
  - `poster_logs` はスレッドごとの SQLite-backed DO にあり、主キーは `res_no`。板・スレッドは DO の識別で決まる。
  - 既存の `ip` 列（外部連合の投稿では NULL）に `ConnectionInfo.sourceIp` を入れる。
- 保存先の設計に求める列（本設計からの要求。DDL は人間の設計なので本タスクでは変更しない）

  | `ConnectionInfo` | 列（案） | 型・制約（案） |
  | --- | --- | --- |
  | `sourceIp` | `ip`（既存） | TEXT、NULL 可 |
  | `sourcePort` | `source_port` | INTEGER、NULL 可、1〜65535 |
  | `destinationIp` | `destination_ip` | TEXT、NULL 可 |
  | `destinationPort` | `destination_port` | INTEGER、NULL 可、1〜65535 |
  | `transport` | `transport` | TEXT、NULL 可、'TCP'・'UDP' のどちらか |
  | `rayId` | `cf_ray_id` | TEXT、NULL 可 |
  | `receivedAtMillis` | `received_at` | INTEGER、NOT NULL（UTC エポックミリ秒） |

  草案の `created_at` との関係（同じ値にするか、保存時刻として別に持つか）は 7.3 Q7。
- 呼び出しの流れ
  1. `PostingService.post` が `ConnectionInfo` を1回作る（§3.4）。
  2. 公開レスの書き込み要求（現行の `ThreadPosting`）に `connection: ConnectionInfo` を足し、Thread DO への RPC で渡す。RPC 用の変換は `durable/codec`（現行の `PostingCodec` と同じ場所）に置き、DO の中で型付きの値に戻す。
  3. Thread DO は、公開レスの行と `poster_logs` の行を同じ `storage.transactionSync` の中で書く。`res_no` はこのトランザクションで確定したレス番号。
  4. どちらかの書き込みが失敗すればトランザクション全体を取り消し、RPC を失敗させる。`PostingService` は既存の `addRes` 失敗と同じく内部エラーを返し、成功応答を返さない。
- #72 の物理設計で公開レスと `poster_logs` が同じ DO に置かれない場合は、この流れは使えない。その場合は §2.4 の要求（成功応答の前にログを確定させる手順）を保存先の設計で示してもらい、結合のしかたを見直す。

2.4 データ整合性

- トランザクション境界（保存先への要求）：投稿（公開レス）と投稿者ログを同じ原子的な保存単位で保存できること。同じ単位にできない物理設計なら、成功応答の前にログの永続化を確定させる手順（と、片方だけ残ったときの整合の取り方）を保存先の設計で示すこと。DO をまたぐ原子性は仮定しない。物理配置は #72・#112 の人間設計で決める（参考：現行の Thread DO は dat と log を1回の `put` で保存している）。
- 失敗時：投稿者ログの永続化に失敗したら投稿も保存せず、成功応答を返さない（現行の `addRes` 失敗と同じく内部エラー）。ログだけ失敗して投稿が残る状態を作らない。
- 排他制御・冪等性：保存先の設計に従う。`ConnectionInfo` は値なので再試行しても同じ内容になる。
- キャッシュとの整合性：該当なし（非公開ログはキャッシュしない）。

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | レイヤー | 依存先 |
| --- | --- | --- | --- |
| `ConnectionInfo`（新規、common） | 接続情報の値と、生の文字列を検証して作る純粋関数 | domain（common/domain/posting） | なし |
| `IpAddress`（新規、common） | IPv4・IPv6 の文字列表現の妥当性検証 | domain（同上） | なし |
| `EdgeTrust`（新規、bbs） | 入口の保証を確認できるか（ホスト名・秘密マーカー）を判定する | service/posting（境界） | なし（値を受け取るだけ） |
| `PostingRequest`（変更、bbs） | ヘッダ・cf・URL を読み、信頼判定の結果と生の値を持つ | service/posting（境界） | `EdgeTrust` |
| `PostingService`（変更、bbs） | 受信時刻と `PostingRequest` から `ConnectionInfo` を1回作り、保存先へ渡す | service/posting | `ConnectionInfo` |

3.2 データ型

```scala
package io._3ch.common.domain.posting

// 配置：ConnectionInfo.scala に ConnectionInfo・Transport・RawConnection・RawEdgeHeaders、
// IpAddress.scala に IpAddress とその companion、PortNumber.scala に PortNumber とその companion を置く（opaque type は定義ファイルの中でだけ中身が見えるため）

/** 投稿者ログに残す接続情報。取得できない・不正・信頼できない値は None */
final case class ConnectionInfo(
    receivedAtMillis: Long,
    rayId: Option[String],
    transport: Option[Transport],
    sourceIp: Option[IpAddress],
    sourcePort: Option[PortNumber],
    destinationIp: Option[IpAddress],
    destinationPort: Option[PortNumber]
)

/** リクエストから読んだ検証前の値。無いヘッダ・cf の値は空文字列 */
final case class RawConnection(connectingIp: String, rayId: String, httpProtocol: String, edgeHeaders: Option[RawEdgeHeaders])

/** 入口（Transform Rule）が上書きするヘッダの検証前の値。入口の保証を確認できたときだけ作る */
final case class RawEdgeHeaders(sourcePort: String, destinationIp: String, destinationPort: String)

/** 転送に使ったプロトコル */
enum Transport {
  case Tcp, Udp
}

/** 妥当性を検証した IP アドレスの文字列表現。正規化はせず受け取った表記のまま持つ */
opaque type IpAddress = String
extension (ip: IpAddress) def value: String = ip

/** 1〜65535 のポート番号（依存先の「ports」と区別するため PortNumber とする） */
opaque type PortNumber = Int
extension (port: PortNumber) def value: Int = port
```

```scala
package io._3ch.bbs.service.posting

// PostingRequest に足すフィールド（既存テストが直接組み立てているので既定値を付ける）。
// 既存の PostingPorts.edge・PostingService.edge（EdgeDefense）と名前が重ならないよう connection とする
    connection: RawConnection = RawConnection("", "", "", None)

object PostingRequest {
  /** Request から読む。edgeMarker は Worker のシークレット（未設定なら None） */
  def from(request: Request, edgeMarker: Option[String]): PostingRequest
}
```

```scala
package io._3ch.bbs.external.cloudflare

// Env ファサード（Bindings.scala）に足す。handler/Posting.scala で Option にして PostingRequest.from に渡す
val EDGE_MARKER: js.UndefOr[String]
```

3.3 インターフェース

```scala
object ConnectionInfo {

  /** 検証前の値を検証して組み立てる。edgeHeaders が None なら入口由来の3項目は None */
  def of(receivedAtMillis: Long, raw: RawConnection): ConnectionInfo

  /** CF-Ray の形（英数字とハイフン、1〜64 文字）だけを受け付ける */
  def rayId(raw: String): Option[String]

  /** HTTP/3 は Udp、HTTP/1.0・HTTP/1.1・HTTP/2 は Tcp、それ以外は None */
  def transport(httpProtocol: String): Option[Transport]
}

object IpAddress {

  /** IPv4（0〜255 の10進4組、先頭の 0 なし）または IPv6（RFC 4291 のテキスト表記。:: 省略・末尾の IPv4 埋め込みを含む。ゾーン ID は不可）だけを受け付ける */
  def parse(raw: String): Option[IpAddress]
}

object PortNumber {

  /** 1〜65535 の10進整数だけを受け付ける。符号・空白・先頭の 0・範囲外は None */
  def parse(raw: String): Option[PortNumber]
}

object EdgeTrust {

  /**
   * 入口由来ヘッダを信頼するか。次をすべて満たすときだけ true
   * - URL のホスト名が本番ホスト（www.3ch.io・www.3chbbs.com）
   * - 秘密マーカーが設定されており、入口が上書きするマーカーヘッダと一致する
   * 比較は両方を SHA-256 で固定長にしてから全バイトを比べる（長さの違いで早く分岐しない）
   */
  def trusted(hostname: String, markerHeader: String, expectedMarker: Option[String]): Boolean
}
```

- 検証前の値は `RawConnection`・`RawEdgeHeaders`（common）で受け、同じ型の引数が並ぶ取り違えを防ぐ。欠損は検証前は空文字列、検証後は `Option` に揃える。
- `EdgeTrust` は依存の無い純粋な判定だが、Cloudflare 入口に固有の境界判定なので common ではなく bbs の service/posting に置く。SHA-256 は既存の `Hasher` ポートではなく同期的に計算できる実装を使う（実装時に決める。軽微な差分なら 7.4 に記録）。
- common は JVM/JS 共通の純粋コードなので、検証は `js.RegExp` ではなく文字単位の判定で書く。
- マーカーの値はログ・エラー・例外メッセージに出さない。

3.4 関数の組み合わせ

```scala
// PostingRequest.from（境界）。secure 判定で作っている URL を再利用する
val url = new URL(request.url)
// Worker 経由（CF-Worker 付き）では実投稿者を確認できないので、送信元の IP・ポートを両方とも渡さない
val viaWorker = header("cf-worker").nonEmpty
val trusted = !viaWorker && EdgeTrust.trusted(url.hostname, header("x-3ch-edge-marker"), edgeMarker)
val edgeHeaders = Option.when(trusted)(
  RawEdgeHeaders(header("x-3ch-source-port"), header("x-3ch-destination-ip"), header("x-3ch-destination-port"))
)
val connectingIp = if (viaWorker) "" else header("cf-connecting-ip")
PostingRequest(..., connection = RawConnection(connectingIp, header("cf-ray"), metadata("httpProtocol").getOrElse(""), edgeHeaders))

// PostingService.initial：nowMillis は1回だけ読み、PostingContext.receivedAtMillis: Long にも持たせる
//   （既存の time: String は dat・エラー画面向けの表現で、型付きの Long が要るため二重に持つ。time を receivedAtMillis から導出する形に揃える）
// PostingService.post：ConnectionInfo を1回作り、投稿者ログの保存先へ投稿と同じ書き込みで渡す
val connection = ConnectionInfo.of(checked.receivedAtMillis, request.connection)
// 保存の呼び出し形は #72・#112 の投稿者ログの設計に合わせる
```

- `edgeMarker` は Worker のシークレット `EDGE_MARKER`（未設定なら None で、入口由来の値は常に NULL）。値の設定は利用者が行う。
- `CF-Worker` ヘッダ付きのリクエスト（他ゾーンの Worker から本番ホストへのリクエスト）は別の信頼境界とする。入口のルールが適用されてマーカーが一致しても、接続元は Cloudflare 側で実投稿者ではないため、`CF-Connecting-IP` と入口由来の値をどちらも採用しない。`source_ip` と `source_port` はともに NULL になる（2026-12-19 のレビューで決定）。
- この判定は投稿者ログに渡す値だけに効く。既存の `connectingIp`（`host`・識別子・規制で使う値）は変えない。
- 規制判定・PHOEBE 上限・識別子生成（`identify`・`makeShikibetsu`）・`accounts.posted`・連投規制・EdgeDefense には `ConnectionInfo` も新フィールドも渡さない。
- 内部サブリクエスト（Worker 内からの呼び出し）は別の信頼境界とする。内部の呼び出し元が bbs.cgi の処理を使う場合は `edgeHeaders = None` で呼び、外部から受けた `X-3ch-*` を転送しない。現状そのような呼び出しは無い。

3.5 業務ルール

- 信頼境界（暫定方針 Q3）
  - 入口（Cloudflare）で、クライアントが送った同名ヘッダ（`X-3ch-Source-Port`・`X-3ch-Destination-IP`・`X-3ch-Destination-Port`・`X-3ch-Edge-Marker`）を先に除去（Remove）してから、信頼できる値を設定（Set）する。Set の結果が空になる場合（`cf.edge.server_ip` が無いなど）にクライアント由来の値が残らないようにするため。
  - マーカーと3ヘッダは同じ1つのルールで設定する。別ルールにすると、マーカーだけが付きポートが上書きされない状態が起こりうる。
  - アプリは、ホスト名が本番ホストで、かつ入口が付ける秘密マーカーが一致するときだけ入口由来の値を採用する。ホスト名だけでは信頼しない。マーカーが一致しない・未設定なら、入口の保証を確認できないので NULL にする（拒否はしない）。
  - 判定の主はマーカーで、ホスト名は多重防御（マーカーが漏れた場合や、ルールの対象外のホストに誤ってマーカーが付いた場合に備える）。そのため workerd 統合テスト（127.0.0.1）では信頼される経路を通せず、信頼される経路は `EdgeTrust` の単体テストと、`PostingRequest.from` にホスト名とマーカーを与える単体テストで確かめる（7.1）。
  - `CF-Connecting-IP` は Cloudflare の Pseudo IPv4 を「Overwrite headers」にしていると疑似 IPv4（240.0.0.0/4）に置き換わり、加工前の IP ではなくなる。本番確認で Pseudo IPv4 の設定を確かめる（§6、7.3 Q6）。
  - workers.dev・プレビュー URL 等の迂回経路は、設定で無効化するか（`workers_dev: false`・`preview_urls: false`）、アプリで拒否する。どちらにするかは本番設定に関わるので利用者が判断する（7.3 Q3）。いずれの場合も、迂回経路ではマーカーが付かないため入口由来の値は NULL になる。
  - `CF-Connecting-IP`・`CF-Ray`・`request.cf` は Cloudflare が付け、クライアントが上書きできないので信頼判定の対象外。ただし値は §3.3 で検証する。
- 検証
  - ポート：`PortNumber.parse`。IP：`IpAddress.parse`（形式の妥当性。正規化しない）。Ray ID：英数字とハイフン 1〜64 文字。転送プロトコル：§3.3 の `transport`。
- 受信時刻
  - UTC エポックミリ秒。厳密なリクエスト到着時刻ではなく、`initial` が時計を読んだ処理開始時刻（差はミリ秒程度）。
- 公開識別子への非依存
  - `ConnectionInfo` は識別子の生成に渡らないので、識別子は送信元ポートに依存しない（テストで確かめる）。

# 4. UI・画面項目

4.1 UI

該当なし（画面を追加・変更しない。管理画面での投稿者ログの表示は #10・#72 の範囲）。

4.2 画面項目

該当なし（同上）。

4.3 イベント・操作

該当なし（同上）。

4.4 画面状態

該当なし（同上）。投稿エラー画面に出す `host` は変えず、接続情報は出さない。

# 5. 異常系

［入口由来ヘッダが無い・不正］

- 発生箇所：`ConnectionInfo.of`
- 発生条件：Transform Rule 未設定、値が範囲外・数値でない、`cf.edge.server_ip` が空など
- エラー型・例外：なし（None）
- 処理継続・中断：継続。投稿は通常どおり受理する
- 利用者への通知：なし
- データ・システム状態への影響：該当項目が NULL
- 復旧方法：入口の設定を見直す（運用手順）

［入口の保証を確認できない（ホスト名が本番でない・マーカー不一致・マーカー未設定）］

- 発生箇所：`EdgeTrust.trusted`
- 発生条件：workers.dev・プレビュー・ローカル、ルールの無効化や誤設定、クライアントによる偽装
- エラー型・例外：なし（`edgeHeaders = None`）
- 処理継続・中断：継続（迂回経路をアプリで拒否する案を採る場合は、その拒否だけ別途。7.3 Q3）
- 利用者への通知：なし
- データ・システム状態への影響：入口由来の3項目が NULL。偽装値は記録しない
- 復旧方法：入口の設定・シークレットを見直す

［Worker 経由のリクエスト（CF-Worker 付き）］

- 発生箇所：`PostingRequest.from`
- 発生条件：他ゾーンの Worker から本番ホストへの投稿
- エラー型・例外：なし（`connectingIp` を空文字列、`edgeHeaders = None` にする）
- 処理継続・中断：継続
- 利用者への通知：なし
- データ・システム状態への影響：マーカーが一致していても、`source_ip`・`source_port` をはじめ入口由来の値がすべて NULL。中継元の IP を実投稿者の値として記録しない
- 復旧方法：不要

［CF-Connecting-IP・CF-Ray・httpProtocol が無い・不正］

- 発生箇所：`ConnectionInfo.of`
- 発生条件：ローカル開発、テスト、想定外の値
- エラー型・例外：なし
- 処理継続・中断：継続
- 利用者への通知：なし
- データ・システム状態への影響：該当項目が NULL
- 復旧方法：不要

［投稿者ログの永続化に失敗］

- 発生箇所：保存先（#72・#112）
- 発生条件：ストレージの障害
- エラー型・例外：保存先の失敗（現行の `addRes` 失敗と同じ扱い）
- 処理継続・中断：中断。投稿も保存しない
- 利用者への通知：既存の内部エラー応答。成功応答は返さない
- データ・システム状態への影響：投稿・ログとも残らない
- 復旧方法：利用者が再投稿する

# 6. 非機能要件

性能・スケーラビリティ

- 文字列の検証とマーカーの比較だけで、投稿処理への影響は無視できる。保存量は保存先の設計による。

可用性・信頼性

- 接続情報の取得に失敗しても投稿は止めない。ログの永続化の失敗は投稿の失敗とする（§2.4）。

セキュリティ

- 信頼境界は §3.5。偽装されうる値は NULL にし、記録しない。
- 秘密マーカーはシークレットとして扱い、ログ・エラー・コミット・Issue に出さない。
- 生の IP・ポートは非公開の投稿者ログにだけ渡す。`console.log`・Workers Logs 等の新たな出力に含めない。
- マーカー・`X-3ch-*` ヘッダをエラー画面・ログ・外部への fetch に流さない。現状、リクエストヘッダを列挙・転送する処理は無い（実装時に `PostingRequest.from` 以外でヘッダを丸ごと扱う箇所が無いことを確かめる）。
- 管理者による閲覧の権限制御・監査は #10 の範囲。権限制御の無い閲覧機能は追加しない。

保守性・拡張性

- 抽出・検証・信頼判定を保存先から独立した純粋な部品にし、#72・#112 の保存先がどの形でも結合できるようにする。

互換性

- dat・subject.txt・Monazilla の応答・現行の `log`・`UserInfo` は変えない。

アクセシビリティ

- 該当なし（UI 変更なし）。

運用・監視

- 入口の設定と本番確認の手順を docs（`docs/admin.md` など）に書く。設定と確認は利用者が行い、本タスクは確認済みとみなさない。
  - ルール：本番ホスト（`www.3ch.io`・`www.3chbbs.com`）に対し、1つのルールで、クライアント由来の4ヘッダを Remove してから、Set dynamic で入口由来の3ヘッダ、Set static で秘密マーカーを付ける。
  - 確認：契約プランでの利用可否。HTTP/1.1・HTTP/2・HTTP/3、IPv4・IPv6 での取得値。偽の `X-3ch-*`・マーカーを付けた投稿で上書きされること。workers.dev・プレビュー経由で値が NULL になる（または拒否される）こと。本番ホストの経路（Custom Domain・Routes）でルールが Worker より前に適用されること。Set の値が空のときや同名ヘッダを複数送ったときにもクライアント由来の値が残らないこと。マーカーだけが付く状態が起きないこと。Pseudo IPv4 が無効、または「Add header」のみであること。
- ActivityPub（#11）では配送元サーバーの接続情報と実際の投稿者の情報を混同しない（#11 の設計に引き継ぐ）。

リソース・コスト

- Transform Rules の利用可否・ルール数の上限は契約プランに依存する（利用者が確認）。

# 7. その他

7.1 テスト観点

- 正常系
  - `ConnectionInfo.of`：全項目が揃った入力で、各項目が型付きの値になる。HTTP/1.1・HTTP/2 → Tcp、HTTP/3 → Udp。
  - `EdgeTrust.trusted`：`www.3ch.io`・`www.3chbbs.com` ＋マーカー一致で true。
  - `PostingRequest.from`：本番ホストの URL とマーカー一致のヘッダを与えると、入口由来の値が `RawEdgeHeaders` に入り、`ConnectionInfo` の各項目になる。
- 異常系
  - `EdgeTrust.trusted`：ホスト名が `127.0.0.1`・`x.workers.dev`・`www.3ch.io.evil.example`、マーカー不一致・空・未設定のそれぞれで false。
  - 入口由来ヘッダの欠損・不正値で該当項目が None、投稿は成功。
  - 数字以外・範囲外・形式外の値（改行・空白・区切り文字を含むものを含む）で None。
  - クライアントが偽の `X-3ch-*` を送り、マーカーが不一致・無しのとき、入口由来の値は採用されない。
  - `CF-Worker` 付きのリクエストでは、本番ホストでマーカーが一致し、`CF-Connecting-IP` と `X-3ch-Source-Port` に妥当な値があっても、`sourceIp` と `sourcePort` がともに None になる（`PostingRequest.from` から `ConnectionInfo.of` までを通す単体テスト）。入口由来の他の項目も None。
  - マーカーや生の接続情報が、エラー応答・`host`・`UserInfo.text` に出ない。
- 境界値
  - `PortNumber.parse`：`0`・`1`・`65535`・`65536`・`01`・`+80`・` 80`・空文字列。
  - `IpAddress.parse`：`0.0.0.0`・`255.255.255.255`・`256.0.0.1`・`01.2.3.4`・`::`・`::1`・`2001:db8::1`・`::ffff:192.0.2.1`・`1::2::3`・9 組の IPv6・`fe80::1%eth0`。
  - Ray ID 64 文字・65 文字。
  - マーカーの長さ違い（定数時間比較でも長さ違いは false）。
- 業務ルール
  - 識別子（`makeShikibetsu` の結果）と `UserInfo.text` が接続情報の有無・値によって変わらない。
  - 拒否された投稿では `ConnectionInfo` が保存先へ渡らない。
- 不変条件
  - 入口の保証が無いとき、入口由来の3項目は必ず None。
- 状態遷移
  - 該当なし（状態を持たない）。
- データ整合性
  - 投稿者ログの永続化が失敗したとき、投稿も残らず成功応答を返さない。次の3か所で確かめる（いずれも保存先の実装と同時に追加する）。
    - sbt の単体テスト：`ConnectionInfo` の RPC 用変換の往復（`durable/codec`）。`PostingServiceSuite` で `ThreadStore.addRes` を失敗させ、結果が `Posted` にならないこと。
    - workerd 統合テスト（Vitest、`tests/integration/`）：本番の Thread DO を使い、先に同じ `res_no` の `poster_logs` 行を置いて挿入を主キーの重複で失敗させる。本番コードに試験用の失敗フックは足さない。公開レスが増えていないこと、bbs.cgi の応答が成功ではない（既存の内部エラー応答）ことを確かめる。試験用の行の準備は既存の試験用 Worker（`tests/integration/support/`）で行う。
    - 既存の `tests/integration/storage-atomicity.test.js`：SQLite-backed DO の `transactionSync` で SQL と KV がまとめて取り消されることを既に確かめている。新しい試験はこの前提の上に、実際の Thread DO での取り消しを確かめる。
- 並行実行
  - 該当なし（値の組み立てだけ。保存の並行性は保存先の設計）。
- 既存機能への影響
  - 既存の投稿スナップショット・dat・log・応答に差分が無い。
  - `PostingServiceSuite`・`PostingAccountServiceSuite` が新フィールドの既定値でそのまま通る。

7.2 設計上の判断

- 検討事項：保存先
  - 採用案：旧 `log` 文字列には追記せず、#72・#112 の `poster_logs` に委ねる。本設計は保存先への契約だけを書く。
  - 代替案：旧 `log` 行の先頭に固定書式で追記する（初版の案）。
  - 採用理由：12 月末に #72・#112 で保存形式の変更が予定されており、旧形式への先行追加は二重の移行になる（暫定方針 Q1）。
- 検討事項：信頼境界
  - 採用案：本番ホスト名に加え、入口が上書きする秘密マーカーの一致を条件にする。確認できない値は NULL。
  - 代替案：本番ホスト名だけで信頼する（初版の案）。
  - 採用理由：ホスト名だけでは、ルールの無効化・誤設定時にクライアントの偽装値を本物として記録してしまう（暫定方針 Q3）。マーカーならルールが外れても NULL になり安全側に倒れる。
- 検討事項：欠損の表し方
  - 採用案：`Option`（保存先では NULL）。
  - 採用理由：暫定方針 Q2。`-` は旧形式に書く場合だけ。
- 検討事項：IP の検証
  - 採用案：IPv4・IPv6 の形式の妥当性を検証し、表記は正規化しない。
  - 代替案：文字種だけの検査（初版）、正規化して保存。
  - 採用理由：暫定方針 Q2 の「IP は妥当性検証」。正規化は受け取った値を変えるので、開示対応の証跡としては元の表記を残す。
- 検討事項：先に保存ポートを作るか
  - 採用案：作らない。保存先が決まってから結合する。
  - 採用理由：保存先の無いポートや抽出コードは使われないコードになる（AGENTS.md）。

7.3 未決事項・確認事項

- 2026-12-16 の暫定方針で回答済み（設計に反映）
  - Q1 旧 log への先行追加は見送り。保存先は #72・#112 の人間設計。
  - Q2 UTC エポックミリ秒、ポート 1〜65535、IP は妥当性検証、欠損は NULL（旧形式の場合だけ `-`）。生 IP は非公開ログだけ。
  - Q3 ホスト名だけで信頼しない。入口で同名ヘッダを除去・上書き、迂回経路を無効化または拒否、内部サブリクエストは別の信頼境界、秘密マーカーを検討、確認できない値は NULL。
  - Q4 保持は原則 3 か月。削除・例外保全は #72 の人間設計。
  - Q5 閲覧監査は #10。権限制御の無い閲覧機能は追加しない。
  - Q6 プラン・Transform Rules の利用可否、HTTP/1.1・2・3／IPv4・IPv6・偽装ヘッダの試験は人間の本番確認。確認済みとみなさない。destination_ip など取れない項目は NULL。
  - Q7 ActivityPub は #11。配送元と実投稿者の情報を混同しない。
- 2026-12-22 の設計承認（`design-approved`）時の暫定決定（PR #113 コメント）
  - 新 Q1：A。#72・#112 の保存経路（`poster_logs`）を待って、保存まで一緒に実装する。現行の `log` は変えない。
  - 新 Q2：A。公開レスの行が無い吸い込み投稿は記録しない。
  - 新 Q5：A（2026-12-19 に決定済み）。
  - 新 Q7：A。`received_at` は `created_at` と別に持つ。保存が遅れても観測した受信時刻が変わらないようにするため。
  - 新 Q8：§2.3 の6列を、NULL 可の `ip` と並べて使う。DDL は人間のレビューを経て決める。
  - 入口由来の値が取れない・信頼できないときは NULL（変更なし）。
  - 新 Q3（迂回経路）・Q4（秘密マーカー）・Q6（Pseudo IPv4）：本番のマーカー設定・別の入口・Pseudo IPv4・プロトコルの確認は保守者が行う。
- 新たな確認事項（2026-12-22 に上記のとおり暫定決定）
  - Q1（実装の時期）：保存先（`poster_logs`）が無いまま抽出・検証部品だけを実装すると、使われないコードになる。
    - 選択肢：A. #72・#112 の投稿者ログが develop に入ってから、保存まで一緒に実装する／B. 先に `ConnectionInfo`・`IpAddress`・`PortNumber`・`EdgeTrust` と単体テストだけを入れる。
    - 推奨：A。AGENTS.md の「現在のタスクで使うコードだけを書く」に沿う。B を選ぶ場合は、未使用の期間を許容する旨の承認が要る。
  - Q2（吸い込み投稿）：連投規制で吸い込んだ投稿（利用者には成功に見え、公開レスは保存されない）を投稿者ログに残すか。
    - 選択肢：A. 残さない（現行の log と同じ）／B. 残す（調査対象になりうるため）。
    - 推奨：A。公開レスと対応しないログになるため。#72 の保存先の設計で B が必要なら合わせる。
  - Q3（迂回経路）：workers.dev・プレビュー URL を、設定（`wrangler.jsonc` の `workers_dev: false`・`preview_urls: false`）で無効化するか、アプリで拒否するか。
    - 選択肢：A. 設定で無効化（本番設定の変更で利用者の作業）／B. アプリで、本番ホスト以外への bbs.cgi の投稿を拒否（ローカル開発の扱いを別途決める必要がある）／C. どちらもせず、マーカーで NULL にするだけ。
    - 推奨：A。アプリの挙動を変えずに迂回を塞げる。設定変更はデプロイ設定に関わるので、本タスクでは行わない。
  - Q4（秘密マーカー）：マーカーを採用してよいか。採用する場合のヘッダ名（案：`X-3ch-Edge-Marker`）とシークレット名（案：`EDGE_MARKER`）。
    - 推奨：採用。ルールの無効化・誤設定時にも偽装値を記録しないため。値の生成・設定は利用者が行う。
  - Q5（他ゾーンの Worker からのリクエスト）：2026-12-19 のレビューで A に決定。Worker 経由では `source_ip` と `source_port` をともに NULL にする（§3.4・§5・7.1 に反映）。
  - Q6（Pseudo IPv4）：Pseudo IPv4 を「Overwrite headers」にしている場合の扱い。
    - 選択肢：A. 本番で Pseudo IPv4 を無効または「Add header」にすることを前提とし、疑似アドレス（240.0.0.0/4）は NULL にする／B. `CF-Connecting-IPv6` を読んで元の IPv6 を記録する。
    - 推奨：A。設定の確認は利用者の作業。B は取得元を増やすので、要るなら Issue で決める。
  - Q7（受信時刻と `created_at`）：`poster_logs` 草案の `created_at`（NOT NULL）と `received_at` の関係。
    - 選択肢：A. `received_at` を別の列にし、`created_at` は保存時刻とする／B. `created_at` に処理開始時刻を入れ、別の列を作らない。
    - 推奨：A。`expires_at` の基準になる保存時刻と、開示対応で使う受信時刻を分けておくため。列を足すかどうかは保存先の人間設計で決める。
  - Q8（列の追加）：§2.3 の6列（`source_port`・`destination_ip`・`destination_port`・`transport`・`cf_ray_id`・`received_at`）を `poster_logs` に足してもらえるか。名前・型は案で、DDL は人間の設計で決める。

7.4 特記事項

- #112（PHOEBE 周り）が `PostingContext`・`PostingRequest` 等を変更中のため、実装は #112 と #72 の投稿者ログが develop に入った後、その形に合わせて行う（2026-12-22 の暫定決定）。
- 実装を始める前・永続化を有効にする前に確かめること（2026-12-22 のレビュー）
  - 現行の #112 の DDL に §2.3 の6列が無い。人間の DDL レビューで足されたことを確かめる。
  - 保持期間、公開側へ直列化されないこと、スレ立てとレスの両方での取り消しを確かめる。
  - 保持の試験に、遅れた書き込み・再試行した書き込みを含める。再試行しても元の受信時刻（`received_at`）が保たれ、合意した保持期間が延びないこと、期限切れの削除が非公開の記録だけを消すことを確かめる。試験では再試行の前に元の `expires_at` を記録し、再試行の後に比べて、保持期間が誤って延びたことを検出できるようにする。期限切れの削除の後も、公開レスと隣のレスの非公開の記録が残ることを確かめる（2026-12-24 のレビュー）。
  - `post_audit`（#72）と `poster_logs`（#112）のどちらが正の記録になるかを保存先の担当者と確かめ、レスごとに1件だけ保存されることを確かめる。削除の経路は保存先の担当者が決めた1つだけを使う。
  - 公開レスと `poster_logs` の行が別の DO になった場合は、結合の前に §2.4 を見直す。
- 初版（2026-12-08）の旧 `log` 行への追記案は、暫定方針 Q1 により採らない。
- 依存の追加はなし。実装は `design-approved` 付与後に行う。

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

- 2026-12-08 セルフレビュー（テンプレート §8 の観点）
  - `ConnectionInfo.text` を extension から case class のメソッドに変更。`trustsEdgeHeaders` のシグネチャを明記。（2026-12-16 の改訂で `text` は廃止、`trustsEdgeHeaders` は `EdgeTrust.trusted` に置換）
- 2026-12-08 サブエージェントレビュー（10件、すべて対応。1・2・6・7・9・10 の対応内容の一部は、2026-12-16 の改訂で旧 log 書式とホスト名だけの判定をやめたため、現行版には残っていない）
  1. Medium：ルールが外れると偽装値を記録する性質が Q3 に無い → §3.5「限界」と Q3 の前提に明記、B 案の利点を記載、運用手順に偽ヘッダの上書き確認を追加。
  2. Medium：ホスト名判定が成り立つ理由が無い → §3.5 に Host ヘッダとゾーン選択の前提、ローカルの限界を追記。
  3. Medium：受信時刻の受け渡しが2通りで矛盾 → `PostingContext.receivedAtMillis: Long` を足し、`post` で `ConnectionInfo` を1回作る形に統一。処理開始時刻であることを明記。
  4. Medium：信頼経路でヘッダを採用するケースの試験が無い → 7.1 に単体テスト・統合テスト・既存テストの既定値を追記。
  5. Low：吸い込み投稿の扱いが無い → 明記。
  6. Low：`Proto:HTTP/2/TCP` が曖昧 → 欄を分割（2026-12-16 の改訂で log 書式自体を廃止）。
  7. Low：型と配置 → `EdgeHeaders` を bbs の境界側に移し、common では `js.RegExp` を使わないと明記。本番ホストを定数1つにまとめ、URL を再利用。
  8. Low：エポックミリ秒の採用理由が過大 → 修正。
  9. Low：新書式の記載先と経路の前提 → 運用手順に追記。
  10. Low：新フィールドの流れる先 → log 行以外で使わないと明記。
- 2026-12-16 利用者の暫定方針（PR #113 コメント、Q1〜Q7）
  - Q1：旧 `log` への追記をやめ、保存先を #72・#112 に委ねる構成に改訂（§1・§2・7.2）。保存先への契約を §2.1 に記載。
  - Q2：欠損を `Option`／NULL に統一、IP の妥当性検証（`IpAddress.parse`）を追加、`UserInfo`・dat に入れないことを明記。
  - Q3：信頼条件をホスト名＋秘密マーカーに変更（`EdgeTrust`）。迂回経路・内部サブリクエストの扱いを §3.4・§3.5 に記載。新たな確認事項 Q3・Q4 を追加。
  - Q4〜Q7：対象外として §1.1・§6・7.3 に記録。
  - 原子性：永続化失敗時に成功応答を返さないことを §2.4・§5 に明記。
  - 新たな確認事項 Q1（実装の時期）・Q2（吸い込み投稿）を追加。
- 2026-12-16 サブエージェントレビュー（改訂版、18件、すべて対応）
  1. Medium：§2.4 が保存先の物理配置を決めつけている → 保存先への要求の形に書き直し、現行の `put` は参考と明記。
  2. Low：Set の結果が空のときクライアント値が残りうる → 入口で Remove してから Set する手順にし、本番確認項目に追加。
  3. Low：7.3 の Q6 に「取れない項目は NULL」が無い → 追記。
  4. Medium：Pseudo IPv4 で `CF-Connecting-IP` が疑似アドレスになる → §3.5・§6 に記載、新たな確認事項 Q6 を追加。
  5. Medium：他ゾーンの Worker からのリクエスト（`CF-Worker`）が信頼済みになる → 別の信頼境界として入口由来の値を採用しない。§3.4・7.1 に追加、新たな確認事項 Q5 を追加。
  6. Low：マーカーとポートのルールが別だと片方だけ外れる → 同じ1ルールで設定すると明記し、確認項目に追加。
  7. Low：定数時間比較の書き方が不正確、マーカーの流出経路 → SHA-256 で固定長にしてから比較と明記。§6 に流さない先と確認方法を追加。
  8. Low：ホスト名判定を残す理由と、信頼経路の試験方法 → §3.5 に多重防御の理由と試験方法を追記。
  9. Medium：`PostingRequest.from` が env を受け取らない → `from(request, edgeMarker)` と Env の `EDGE_MARKER` を §3.2 に明記。
  10. Medium：同じ型が3つ並ぶ組 → `RawConnection`・`RawEdgeHeaders` を common に置き、`ConnectionInfo.of(receivedAtMillis, raw)` に変更。欠損の表し方を揃えた。
  11. Medium：opaque type の値の取り出しと配置 → extension `value` と配置ファイルを明記。
  12. Low：`Port`・`edge` の名前が既存と紛らわしい → `PortNumber`・`connection` に改名。
  13. Low：`time` と `receivedAtMillis` の二重保持 → 理由と、`time` を導出する形に揃えることを明記。
  14. Low：`EdgeTrust` を bbs に置く理由 → 追記。
  15. Medium：7.1 に信頼経路の採用・`www.3chbbs.com`・偽ヘッダ無視・非出力の試験が無い → 追加。
  16. Medium：旧版を参照するレビュー記録 → 注記を追加。
  17. Low：`<>` 前提の試験観点が残っている → 一般的な検証観点に言い換え。
  18. Low：§2.4 の現行 `put` の扱い → 1 と合わせて参考と明記。
- 2026-12-19 利用者の設計レビュー（PR #113 コメント、対象 `0fbf2d9e`、保留）
  1. `CF-Worker` 付きのとき `edgeHeaders` は None になるが、`CF-Connecting-IP` は `RawConnection` に入り、中継元の IP が `source_ip` として記録されうる → Worker 経由では `connectingIp` を空文字列にし、`source_ip`・`source_port` をともに NULL にした（§3.4・§5）。7.3 Q5 は A で決定と記録。
  2. マーカーが一致していても両方が欠損するテストを追加 → 7.1 の異常系に追加。
  3. `poster_logs` との結合方法を明確に → §2.3 に、PR #112 の草案 DDL を前提にした列の対応・RPC の流れ・同じ DO でない場合の扱いを追加。新たな確認事項 Q7（`created_at` との関係）・Q8（列の追加）を追加。
  4. ログ保存の失敗時に投稿も残らないことをどこで確かめるか → 7.1 のデータ整合性に、sbt の単体テスト・workerd 統合テスト（主キーの重複で挿入を失敗させる）・既存の storage-atomicity テストとの関係を追加。
- 2026-12-22 利用者の設計レビュー（PR #113 コメント、対象 `0540b94ee1`、既存の承認を維持）
  - 前回の中継・原子性の指摘は §2.3〜2.4・§3.4・7.1 で解消済みと確認された。
  - 暫定決定を 7.3 に、実装前に確かめることを 7.4 に記録した。
- 2026-12-23 利用者の設計再レビュー（PR #113 コメント、対象 `dcc3c4a43c`、既存の承認を維持）
  - #72 の `post_audit` と #112 の `poster_logs` の名前の不一致 → §2.3 に、どちらもレスごとに1件の非公開の記録の候補名として扱い、結合前に保存先の担当者と対応を確かめると記録。
  - `received_at` を保存時刻と別に持つ → 変更なし（7.3 新 Q7 で決定済み）。
  - 保持の試験に遅れた書き込み・再試行を含める → 7.4 に追加。
- 2026-12-24 利用者の設計再レビュー（PR #113 コメント、対象 `95c4f45c59`、既存の承認を維持、設計変更の要求なし）
  - 試験の詳細（再試行前の `expires_at` の記録と比較、削除後に公開レスと隣の非公開の記録が残ること）と、削除経路を1つにすることを 7.4 に追記。
