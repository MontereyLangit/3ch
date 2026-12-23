# v6s 実装メモ（Scala.js 側の設計背景）

Scala.js 実装（`bbs/`）の doc コメントから移した背景情報。コメント側は「何をするか」だけを書き、
経緯・理由はこの文書の節を参照する（AGENTS.md 3.5）。Shift_JIS 変換は [sjis差異一覧.md](sjis差異一覧.md) 5章。

## 1. エントリポイントと export

### 1.1 `Main`（`bbs/.../Main.scala`）

HonoX のルート（`app/routes` 配下、codegen 生成の TypeScript）から `scalajs:server.js` 経由で
import されるエントリポイント関数群。TS 側はここで export した関数を1行呼ぶだけの薄い配線にする
（参照実装 ch3s-migration の `io._3ch.bbs.Main` と同じ方針）。

生成対象は `bbs.Main` の `@route` と `bbsclient.Main` の `@islands` で指定し、
同じ宣言の `@JSExportTopLevel` から export 名を取得する。既存 fetch の振り分けは
`app/routes/index.ts` に手書きで保持する。SSR の `rawElement` と Islands の違いは
[ルート・Islands アノテーション化レビュー](route-annotations-review.md)を参照。

`@islands` から SSR 用の `io._3ch.bbs.generated.IslandComponents` も生成する。
`IslandComponents.<export名>(props).rawElement` で HonoX の hydration 境界を付けた React 要素を取得できる。
生成 TSX を SSR 側から import する必要はない。利用方法と制約は [Scala からの Islands SSR](islands-ssr.md)を参照。

```scala
// bbs.Main（hx4s.annotation.route を import）
@route("_v6/health.ts")
@JSExportTopLevel("healthHandler", "server")
def healthHandler(c: js.Any): js.Promise[Response] = { /* handler 呼び出し */ }

// bbsclient.Main（hx4s.annotation.islands を import）
@islands("thread-view.tsx")
@JSExportTopLevel("ThreadView", "client")
val threadView = /* JS props を受ける React コンポーネント */
```

`@route` の第2引数は HTTP メソッド（省略時 `"GET"`）。同じファイルの GET / POST は
別の export 宣言に付けてまとめて生成できる。引数は文字列リテラルとし、export 名を
アノテーション側に重複して書かない。新しい Islands がない場合は `@islands` 宣言も不要。

`extends DurableObject` した DO クラスはクラス自体が JS 向けクラスになるため、公開メソッドが
`@JSExport` なしで素の名前のまま export される。`Main` のような独立関数にはこの仕組みが働かないため
`@JSExportTopLevel` が必要。

### 1.2 `V6PlaceholderDurableObject`（削除済み）

ビルド骨格の動作確認専用 DO（`ping` / `increment` のみ）と、それを呼ぶ `HealthHandler`（`GET /_v6/health`）は
役目を終えたため削除した（2026-11-03）。DO の named export ワークアラウンド（`vite.config.ts` の
`entryContentAfterHooks`）と `blockConcurrencyWhile` の実機検証は、現在は `Board` / `Thread` が担う。

## 2. Cloudflare facade（`external/cloudflare/Bindings.scala`）

ScalablyTyped は使わず、必要なメンバだけを手書きで宣言する（step 3 方針）。参照実装 ch3s-migration の
同名ファイルがベースで、参照実装にない次の2点を追加した
（[移植方針_step3_ScalaJS.md](移植方針_step3_ScalaJS.md) 「2. 参照実装に無く、今回作る必要があるもの」）。

- `blockConcurrencyWhile`: v5 `Thread.addRes` が前提とする排他制御。参照実装は `isLoaded` フラグで
  代用していたが、それでは同時実行時の競合を防げない。
- R2（`ch3www`）/ KV（`CAP`）バインディングの facade。

### 2.1 `R2Bucket.get` の戻り値を `js.UndefOr` にしない理由

実際の R2 は未存在キーに `null` を返す（`undefined` ではない）。`thread.js` の旧形式移行ロジックは
`object !== null` で判定しており、`js.UndefOr`（`undefined` の有無だけを見る）で受けると `null` を
「値あり」と誤認する。そのため null を取りうる生の `R2ObjectBody` として宣言し、呼び出し側で
`!= null` 比較する。

### 2.2 `blockConcurrencyWhile` が必要な理由

v5 `Thread.addRes` は、複数の投稿が同時に届いても「読み込み〜書き込み」が1つの排他区間で実行されることを
前提にしている。参照実装の `isLoaded` フラグだけでは、`storage.get` の await 中に別の呼び出しが割り込み、
初期値を2回読む競合が起こり得る。Workers 組み込みの `blockConcurrencyWhile` はコールバック完了まで同じ
DO インスタンスへの他のリクエスト処理をブロックするので、この競合が起きない。

### 2.3 `DurableObjectStorage` の複数キー版

実 Storage API は単体キー版と同名のオーバーロードとして次を提供する。

- `get(keys[])` → `Map<string, any>`（存在しないキーは Map に含まれない）
- `put(entries)` → 複数キーを単一トランザクションで書き込む

`thread.js` の `addRes`（`storage.put({dat, log, modifiedAt, ...})`）や `inspect`（`storage.get(['dat','log',...])`）は
この形を前提にしているため、Thread / Board DO の移植で追加した。

### 2.4 `ThreadDoStub`

`thread.js` 自身が兄弟スレッド（旧デュアル DO の移行経路）や移動先スレッドを `THREAD_DO` 越しに呼ぶ箇所で使う。

- `getDat` / `getLog` / `getSettings` は引数なしで呼ぶ箇所があるため、引数を `js.UndefOr` の既定値付きにした。
- `inspect` の戻り値はプレーンオブジェクト（`Object.fromEntries` 相当）なので `ThreadInspectResult` で受ける。

### 2.5 Hono / Fetch API の facade

どちらも参照実装 ch3s-migration の同名ファイルの方針を踏襲し、ScalablyTyped や scalajs-dom などの依存を
増やさず、実際に使うメンバだけを手書きで宣言する。`Response` は Workers / ブラウザ双方のグローバルに
実在するコンストラクタを `@JSGlobal` で直接参照する。Hono facade は骨格段階では `healthHandler` が
使わないメンバも、後続タスクで必要になる分だけ先に宣言してある。

## 3. `WebHash`（`hash/WebHash.scala`）

`src/common.js` の `sha1Base64` / `hash` の移植。

### 3.1 `common` ではなく `bbs` に置いた理由

この2関数は Web Crypto（`crypto.subtle.digest`）に依存する非同期処理で、`common`（cross project、
純粋関数のみ・I/O 禁止）には置けない。JVM 側に Web Crypto は無く、`java.security.MessageDigest` で
代替すると「プラットフォームごとに別の実装」になり、「本番コードは実際に動く一本の実装」という
step 3 方針から外れる。

### 3.2 KB-14 の二重エンコードを保持する

`sha1Base64` は内部で `new TextEncoder().encode(str)` を使う。呼び出し元が Shift_JIS バイト列を
文字列化したものを渡すと、それを再度 UTF-8 としてバイト化してから SHA-1 を取る「二重エンコード」になる。
本家 2ch と異なる 3ch 独自のトリップ値を生む既知の挙動なので、元の JS と同じく無条件に `TextEncoder` へ
委譲して保持する（「正しい」変換に直してはいけない。[移植方針_step3_ScalaJS.md](移植方針_step3_ScalaJS.md) R-02）。

### 3.3 MD5 / crypt(3) は npm ライブラリに委譲した後、いずれも廃止した（`hash/Md5.scala`, `hash/UnixCrypt.scala`）

2026-11-01 に、`common/` にあった自作の MD5（`Md5.scala`）と Unix crypt(3) DES（`UnixCrypt.scala`）を
npm ライブラリへの薄い facade に置き換えた。自作実装は v5 の JS をビット演算まで 1:1 で写したもので、
保守の対象として残す価値が無い。

- MD5: `@noble/hashes`（`@noble/hashes/legacy.js` の `md5`, `utils.js` の `bytesToHex`）。
  v2 系は文字列入力を受け付けないので、v5 と同じく `TextEncoder` で UTF-8 化してから渡す
  （孤立サロゲートが U+FFFD になる挙動はこれで保たれる）。
- crypt(3): `unix-crypt-td-js`（Tim Dumol 版）。v5 の `src/common.js` に同梱されていたのは同じ実装なので、
  KB-26（2文字未満の salt で NUL が混じる）を含めて出力は同一。**2026-11-02 のトリップ廃止で削除した**
  （`hash/UnixCrypt.scala`・`hash/Hex.scala`・golden `crypt.json` / `crypt-bytes.json` も削除。[トリップ・ID廃止とスレ主表示.md](トリップ・ID廃止とスレ主表示.md)）。
- 置き場所は `common/` ではなく `bbs/`: npm モジュールは Scala.js からしか呼べず、cross project の JVM 側では
  リンクできない。`bbs/` の他の `@JSImport` facade（`react-dom/server` 等）と同じ扱い。
- **2026-11-09 に MD5 を廃止した**（`hash/Md5.scala`・`hash/NobleHashes.scala`・`Md5Suite`・golden `md5.json`・npm `@noble/hashes` を削除）。
  Web Crypto は MD5 に対応しないため、`PostingHandler` の `md5(x)` は SHA-256 の16進（`WebHash.hash("SHA-256", x)`）に置き換えた。
  npm 依存を減らすのが理由。キャップは運用上 `#!xxx` 形式（ハッシュなし直指定）しか使っておらず、
  ハッシュ値（KV `CAP` のキー・PON Cookie・識別子・スレ主 owner・スレ立て規制のハッシュ）が変わっても影響が小さいと判断した。
  式は `docs/現行システム仕様書.md` §6.2 / §6.4 を参照（旧式は `v5-final` タグ）。

同日、残っていた `common/` の補助実装も置き換えた。

- `text/Utf8.scala`（`TextEncoder` の手書き再現）→ 各呼び出し元（`AdminHandler` / `Responses` / `Board`）で
  `bbs/external/web` の `TextEncoder` facade を直接使う。`common` に置いていた理由は JVM 側でも動かすためだったが、
  利用者は全て `bbs/` だった。
- `hash/HexToBinary.scala`（16進 → 1バイト1文字の文字列）→ `hash/Hex.scala`（`@noble/hashes` の `hexToBytes`。トリップ廃止で後に削除）。
  `unix-crypt-td-js` は鍵をバイト配列でも受け取るので、`UnixCrypt.crypt(Uint8Array, String)` に直接渡す。
  旧実装の「奇数長は末尾を切り捨てる」挙動は、呼び出し元が正規表現で 16 桁を保証しているため到達しない。
  `tests/golden/hex-to-binary.json` はこの不到達の挙動だけを固定していたので削除した（`v5-final` タグに残る）。
- `crypt/SaltChar.scala`（KB-19 の `translateSaltChar` 再現）→ 削除。v6 の `PostingHandler.processTrip` は
  これを呼ばず、JS `RegExp` と文字対応表でソルトを作っているため本番では未使用だった。
  `tests/golden/translate-salt-char.json` も同時に削除した（v5 の実測値は `v5-final` タグで参照できる）。

## 4. テストスイート（`bbs/src/test/`）

配置は層に合わせる。正規表現を使わない純粋な規則は `common/src/test`（JVM と JS の両方で動く。JavaScript の
`Number`・`trim`・`Object.keys` と同じ結果になるかは `common/src/test/scala-js` の `*RuntimeSuite` が実行環境と突き合わせる）、
`js.RegExp` を使う規則と投稿処理のドメインは `bbs/src/test/.../domain`、サービスは
`service/posting/PostingServiceSuite`、DO は `durable/`、R2・KV の読み書きは `repository/`、HTTP の入出力は `handler/` に置く。

`Test / parallelExecution` は `true` にしている。ハンドラのテストは `HandlerTestKit` で `Date`・`Math.random`・`caches` を
一時的に差し替えるが、Scala.js のテストアダプタ（`TestAdapter.getRunnerForThread`）は sbt のスレッドごとに別の JS 実行環境
（Node のプロセス）を起動し、そのスレッドのスイートを 1 つずつ最後まで動かす。差し替えはそのプロセスの中に閉じ、
並列に動く別のスイートからは見えない。sbt にはスイート単位で並列を切る設定が無いので「差し替えるスイートだけ直列」には
できないが、その必要も無い。投稿処理のテストは `Clock`・`Random` をポートにしたので、`PostingServiceSuite` と
ドメインのテストは固定のポートを渡すだけでよい。投稿処理でグローバルを差し替えるのは、HTTP の入出力を固定する
`PostingSuite`・`PostingSnapshotSuite` だけになった（数値設定の境界を見ていた `PostingNumericSettingsSuite` は `PostingServiceSuite` に移した）。

### 4.1 `DurableTestKit`

`tests/thread.test.js` の `state()` / `setup()` の Scala 移植。本番の `Thread` / `Board` のコードは変えず、
`DurableObjectState.storage` / `blockConcurrencyWhile` / `THREAD_DO` / `BOARD_DO` / `ch3www`(R2) の
最小実装だけを与えて実際の DO メソッドを動かす。

値を `structuredClone` で複製するのも JS 版と同じ理由で、呼び出し側が受け取ったオブジェクトを書き換えても
ストレージ内部の値を汚さないため（`inspect()` が返す `Map` はテストから直接読むことがある）。

### 4.2 `ThreadSuite`

`tests/thread.test.js` は差分テストの replay ハーネス経由でしか Scala.js 版を検証していない。
本スイートはネイティブ munit で次の角度から補う。

- dat / log / settings / subjectList を「含む」ではなく**完全一致**で確認する（replay ハーネスは元の JS
  アサーション、主に `assert.match` の正規表現や `before` との同値比較をそのまま使っている）。
- replay ハーネスが踏まないコーナーを追加する: 999→1000件目の境界、stop/resume の settings 文字列の
  組み立て、editRes / deleteRes のフィールド単位のエスケープ、standalone `deleteRes(Int)` の
  `resNum < lines.length` 境界。

`addRes` で追記できるかの判定（停止・移動・削除、`BBS_HEISA`、同じ key、スレ不在、1000 件）は
`common` の `ThreadWriteGuard` に移したので、規則そのものは `ThreadWriteGuardSuite` で確かめる。
`ThreadSuite` は直列化・一括保存・拒否のコード（`thread-write:*`）の返し方・拒否したときに予約も保存もしないことを見る。

### 4.3 `BoardSuite`

`tests/main.characterization.test.js` は `updateThread` を新規スレ1件の追加経路でしか使っておらず
（KB-05 / KB-06 のヘッダ検証が主目的）、次を踏んでいない。本スイートはこれらを subjectList の完全一致で固定する。

- 既存スレへの sage（その場で更新）/ age（先頭へ移動）、新規スレは常に先頭
- タイトル省略時の既存行からの抽出
- `maxThreads` による件数打ち切り、負の `maxThreads` での `Array.slice(0, negative)` の巻き戻り
- 512KB のバイト上限

### 4.4 `WebHashSuite`

golden JSON の読み込みに `common` のテスト専用ユーティリティ（`io._3ch.common.golden.{Json, GoldenFile}`）を
`"test->test"` 依存で再利用している（`build.sbt` の `bbs` プロジェクト設定）。

### 4.5 `SjisEncodingSuite`

[移植方針_step3_ScalaJS.md](移植方針_step3_ScalaJS.md) R-01 の受け入れ基準を検証する。検証は2種類。

1. `tests/golden/sjis-table.json`（v5 実表 9,027件）・`sjis-encode.json`・`sjis-decode.json` との突き合わせ。
2. golden データからゼロから再構築した参照実装（`referenceEncode` / `referenceDecode`。`SjisEncoding` 本体は
   呼ばない）との、BMP 全域の encode 往復と1/2バイト全数の decode スイープ。テーブル構築・状態遷移そのものの
   バグを独立実装との比較で検出する。

参照 encode 表（`refEncodeTable`）は golden の並び順（単バイト昇順 → 2バイトはリードバイト昇順・第2バイト昇順。
`sjis-table.json` の `note` に明記された構築順）で走査し、後から出たエントリで上書きする。
同じ文字に複数のバイト列が対応する場合、JS の `this.e[_] = w` と同じ「後勝ち」になり、CP932 重複符号の
採用側はこれで決まる。

### 4.6 投稿処理（bbs.cgi）

| スイート | 見るもの |
| :-- | :-- |
| `handler/PostingSnapshotSuite` | 固定時刻・固定乱数で、応答のバイト列・ヘッダと dat / log / スレ一覧 / R2 の書き込みを `tests/snapshots/posting/*.json` と完全一致で照合する。振る舞いを変えないリファクタリングの比較基準。移行期の特性テストで、保証を下の 2 つと焦点テストへ移しながら縮小する（`docs/posting-regression-tests.md`） |
| `handler/posting/PostingProtocolGoldenSuite` | Monazilla の通信互換（応答のバイト列・ヘッダ・dat 行・subject 行）を `tests/golden/posting/*.json` で固定する |
| `handler/posting/PostingScenarioSuite` | HTTP からの通しの投稿を、sage・headline などの明示アサーションで確かめる（`PostingScenarioKit` を使う） |
| `handler/PostingSuite` | HTTP レベルの特性テスト（旧 `PostingHandlerSuite`）。既知の不具合も含めて現在の動作を固定する |
| `handler/PostingOwnerCompatibilitySuite` | 壊れたスレ主の保存値を、キャップ・閉鎖・満杯のときに復号しないこと |
| `handler/PostingTextSuite` | 拒否理由ごとの文言とコード |
| `service/posting/PostingServiceSuite` | メモリ上のポートで、段の呼び出し順、拒否したときに後段を呼ばないこと、`PostingContext` に copy で埋まる内容、addRes に渡す付帯情報 |
| `service/posting/PostingRequestSuite`・`PostingFormDecoderSuite` | ヘッダの検査順と本文の復号 |
| `domain/posting/*`・`common` の `domain/posting/*` | 入力の整形と振り分け、文字数、返信先の検査、キャップ・名前欄・識別子、規制、スレ立て規制、sage、過去ログ目次と headline の本文、Thread DO の追記の判定 |
