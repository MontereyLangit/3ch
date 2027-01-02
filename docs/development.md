# 開発環境について

## hx4s（Scala.js × HonoX の基盤）

開発とテストには Node.js 22.12 以上を使う。HonoX 0.1.64 の開発サーバーが要求する `@hono/node-server` 1.x は Hono 4 専用のため、hx4s に合わせて `@hono/vite-dev-server` 配下だけ 2.2.0 に固定している。開発サーバーが 2.x に対応したら、この override を外して `npm ls hono` と起動テストで確認する。

`@route` / `@islands` の配線生成、island の境界と props の検証、Vite の設定は別リポジトリの hx4s が持つ（`docs/codegen.md`、`docs/islands-ssr.md`）。
hx4s はまだ Maven Central / npm に公開していないので、hx4s の checkout からローカルに公開したものを使う。

| ファイル | 内容 |
| --- | --- |
| `hx4s.lock` | 使う hx4s の commit（完全な SHA）と版（`<版>-local.g<commit 10 桁>`）を `key=value` で書く。`project/plugins.sbt` が版を読む |
| `scripts/setup-hx4s.mjs`（`npm run hx4s:setup`） | hx4s の checkout を確かめ、公開記録を照合して必要なら公開し直し、3ch の npm 依存を入れる |

lock ファイルと読み方は hx4s の推奨形（hx4s の `docs/hx4s/local-dependency.md` 3 章）に合わせている。以前は `hx4s.lock.json` と `0.1.0-local.N` の版を使っていたが、
版を手で上げる運用では commit と版の食い違いを機械的に見つけられない。hx4s の既定の版は commit から作られるので、セットアップスクリプトは
lock の版が commit の先頭 10 桁で終わることを確かめ、食い違う lock を公開の前に止める。

### 手順

```bash
git clone <hx4s のリポジトリ> ../hx4s          # 3ch の親をたどった兄弟の hx4s を探す。別の場所なら HX4S_DIR で指定する
git -C ../hx4s checkout <hx4s.lock の commit>
npm run hx4s:setup                              # = node scripts/setup-hx4s.mjs
npm run v6:build                                # 生成（app/ の route・island・DO の TS 型）と Vite のビルド
```

`scripts/setup-hx4s.mjs` は次を順に行う。どれかが失敗したら止まる。

1. lock の版が commit と対応していること、hx4s の checkout の HEAD が lock の commit と一致し、作業ツリーに未コミットの変更・未追跡のファイルが無いことを確かめる
2. hx4s の `node scripts/publish-local.mjs --verify --version <版> --commit <commit>` で公開記録を照合する。記録の項目、HEAD と hx4s の公開対象のソース（hx4s の `package-lock.json` を含む）、
   `~/.ivy2/local` の全成果物（`ivy.xml`・jar・sources・javadoc・pom）と tgz の SHA-256 が一致すれば公開を省く。合わなければ `publish-local.mjs --version <版> --reuse-node-modules` で公開し直し、もう一度照合する。
   hx4s 側の `npm ci` は publish-local が行い、前回の `npm ci` から hx4s の `package-lock.json` が変わっていないときだけ省く（SHA-256 で比べる）。
   sbt の成果物（`sbt-hx4s`・`hx4s-core`・`hx4s-react`・`hx4s-codegen`）は `~/.ivy2/local/io.github.montereylangit/` に、
   `hx4s-vite` は hx4s の `target/local/hx4s-vite.tgz` に置かれる
3. 3ch で `npm ci` し、`hx4s-vite` の tgz を `npm install --no-save` で入れる

npm・publish-local はシェルを介さずに起動する（npm は実行中の Node で `npm-cli.js` を直接起動する）。Windows でもパスに空白や `&` があってよい。

`hx4s-vite` は `package.json` にも `package-lock.json` にも書かない。tgz の整合性ハッシュは公開のたびに変わるので、lockfile に載せると
同じ commit から作り直しただけで lockfile が変わる（hx4s の examples と同じ方式）。そのため **`npm ci` を単体で実行すると hx4s-vite が消える**。
依存を入れ直すときは `npm run hx4s:setup` を使う。公開済みなら照合が通るので、2 回目以降は公開を省いて 3 だけを行う。

hx4s を更新するときは、hx4s 側で commit してから `hx4s.lock` の `commit` と `version`（`<版>-local.g<新しい commit の先頭 10 桁>`）を書き換える。
照合が通らなくなるので公開し直される。その後 `npm run v6:build` → `sbt test` → `npm test`。

### 生成物（Git 管理外）

`app/` の route・island（`app/routes/[bbs]/` など生成マーカーのあるもの、`app/islands/`）と `app/scalajs-durable-objects.generated.d.ts` は Git 管理しない。
clone 直後には無いので、先に `npm run v6:generate`（`sbt ch3/hx4sGenerate codegen/run`）で作る。`v6:build`・`v6:typecheck`・`dev`・`deploy`・`npm test`（pretest）は、生成を含む。
生成を含まない個別の script は `v6:build:client`・`v6:build:server`・`v6:tsc`・`test:prepare`（CI が使う）。

- 生成物は直接編集しない。`ch3/.../handler/**/*.scala` の `@route`、`ch3-client/.../islands/**/*Island.scala` の `@islands`、DO の宣言を直して生成し直す。
- `app/` の手書きファイル（`client.ts`・`renderer.d.ts`・`scalajs-server.d.ts`・`server.ts`・`style.css`・`routes/_renderer.tsx`）だけを追跡する。
  `.gitignore` は `app/*` を除外し、これらを例外にしている。手書きファイルを足すときは `.gitignore` に `!` の例外を足し、`tests/generated-app.test.js` の手書き一覧にも足す（足さないと無視されて追跡されない）。
- 古い生成物（宣言を消した route・island）が `app/` に残ると失敗する。`git clean -xdf app` で生成物を消してから `npm run v6:generate` で作り直す。

### 生成物の照合

`npm test` の pretest は、生成の後、最後に sbt のコマンド `generatedAppCheck`（`build.sbt`）で 3ch の設定のまま route / island を `target/generated-app-check/` に生成し直す。
`tests/generated-app.test.js` はそれと `app/routes`・`app/islands` の生成物を比べ、生成マーカーのあるファイルが過不足なく同じ内容であること（再現性・古い生成物が余らないこと）、
手書きの route 4 件が生成対象にならず生成マーカーを持たないこと、手書きのファイルが `.gitignore` で除外されず生成物が除外されていることを確かめる。
`app/` は書き換えない。`generatedAppCheck` は `set` でその sbt の実行の出力先を変えるので、同じ実行の中では最後に置く。
CI は clean checkout で 1 度だけ生成し、最後に `git status --porcelain` が空であること（追跡対象の差分も意図しない未追跡ファイルも無いこと）を確かめる。

### D1 と Durable Object のスキーマ

設計は [bd/BBS.md](bd/BBS.md) と [bd/PHOEBE.md](bd/PHOEBE.md)、DDL は [bd/DDL.sql](bd/DDL.sql)。実際に適用するのは次の 2 つで、DDL.sql と一致することを `SchemaSuite` で確かめる。

| 対象 | ファイル | 適用 |
| --- | --- | --- |
| D1（`BBS_DB`・`PHOEBE_DB`・`ACTIVITYPUB_DB`・`LOGGING_DB`） | `migrations/<DB>/` | `wrangler d1 migrations apply` |
| SQLite 形式の DO（`BoardV2`・`ThreadV2`・`AccountV2`） | `ch3/.../do/schema/` | DO の起動時に未適用のものだけを適用する（`DurableSchema.migrate`） |

適用済みのファイルや要素は書き換えず、変更は末尾に足して DDL.sql も合わせる。

ローカルの D1（`.wrangler/`）は、`npm run dev` が起動前にマイグレーションを適用する（`npm run dev:migrate`）。

本番の D1 はまだ作成していない。最初のデプロイの前に `wrangler d1 create` で 4 つを作り、`wrangler.jsonc` に `database_id` を書いてから `--remote` で適用する。
ActivityPub の配送に使う Queue も、最初のデプロイの前に `wrangler queues create ch3-delivery` で作る（無いとデプロイに失敗する）。

旧 KV 形式の DO（`ThreadDurableObject`・`BoardDurableObject`）と R2 の `SETTING.TXT`・`head.txt` は読まない。最初のデプロイの前に、次の 2 つを決める必要がある。

- 既存のスレッド・板設定・head.txt の移行（[#27](https://github.com/MontereyLangit/3ch/issues/27)）。移行するまで、既存のスレッドは表示されない。
- `wrangler.jsonc` の `migrations` に、旧 DO クラスの `deleted_classes` はまだ書いていない。書いてデプロイすると旧 DO のデータが消えるため、移行の後に追加する。クラスが無いまま `deleted_classes` も無いデプロイは、Cloudflare に拒否されることがある。

設計書の想定 SQL の実行計画と結果は、一時的なローカル環境で確かめられる。

```bash
node scripts/bbs-sql-check.mjs docs/bd/BBS.md
```

```bash
node scripts/phoebe-sql-check.mjs docs/bd/PHOEBE.md
```

### workerd 統合テスト（Vitest）

`tests/integration/` は、本番ビルドの `dist/`（`dist/index.js` と Static Assets）をローカルの workerd で動かす統合テスト。
テストランナーは Vitest（`vitest.config.ts`）、Worker の起動は Wrangler の `createTestHarness()`（`tests/integration/support/harness.js` の `useWorker`）。
Node.js 22.12 以上が要る（Vitest 5 の要件）。それ以外の `tests/*.test.js`（SSR・hydration・生成物・バンドル）は `node --test` のまま。

| script | 内容 |
| --- | --- |
| `npm test` | pretest の後、`test:node` と `test:integration` を順に実行する |
| `npm run test:node` | `tests/*.test.js` と `tools/senbra-sim/test/*.test.js` を `node --test` で実行する（統合テストは含まない） |
| `npm run test:integration` | `v6:build` で生成・ビルドしてから統合テストを実行する。手元ではこれを使う |
| `npm run test:integration:run` | ビルドせずに統合テストを実行する（CI はビルド済みの成果物でこれを使う）。`dist/` が無ければ失敗する。古い `dist/` が残っていればそれを対象にするので、ソースを変えた後は `test:integration` を使う |

1 ファイルや 1 件だけ動かすときは、ビルドの後に `npx vitest run tests/integration/rpc.test.js -t '<テスト名>'`。

- `describe` ごとに `useWorker` で自分の Worker を起動し、メモリ上のストレージを使う。ファイル間・`describe` 間で状態を共有しない。ファイルは並列、ファイル内のテストは宣言順に実行する。
  前のテストが作ったデータを使う手順は 1 つの `test` にまとめ、どの `test` も単独で（`-t` で絞っても）成り立つようにする。独立したテストを足すときは新しいファイルか `describe` にする。
- 本番の `dist/index.js` を使う Worker は `wrangler.jsonc` から作る（DO のクラス・migration・binding・`compatibility_date` が本番と同じになる）。
  `main` をテスト専用 Worker（`support/*-worker.mjs`）に差し替えたり、`vars` にテスト値を重ねたりできる。`salt`・`IMGUR_CLIENT_ID` は固定のテスト値に置き換える。
- 開発者の `.dev.vars`・`.env` は読まない（設定の基準ディレクトリを `tests/integration/support` にしている）。そこに `.dev.vars*`・`.env*` を置くと実行前に失敗する。
- Worker からループバック以外への fetch は拒否する（`support/deny-outbound.js`）。外部サービスはテスト専用 Worker で差し替える。
  ループバックはポートを問わず通すので、手元で `npm run dev` を動かしていると Worker から届きうる。テストからそこへ通信しないこと。
  `vars`・KV・R2・D1・Durable Objects・Queues・Static Assets 以外のバインディングや `remote` 指定がある設定では起動しない。
- テストが失敗すると `server.debug()` が workerd のログとイベントの時系列を出す。

### 専用ブラウザの通信の再現（senbra-sim）

`tools/senbra-sim/` は、ChMate・Siki・Jane Xeno などの専用ブラウザの通信を再現して、読み取りと書き込みを確かめるツール。使い方と、専ブラごとの根拠の強さは [README](../tools/senbra-sim/README.md) にある。

- 統合テスト（`tests/integration/senbra.test.js`）が、既定の8種類をビルド済みの Worker に対して実行する。IBM 拡張文字の全数と、本番のホストでの HTTP の書き込み（KB-53）もここで確かめる。
- 起動中の掲示板には `npm run senbra -- --url http://127.0.0.1:8787 --board <板ID> --write` で実行する。実際に書き込む。
- アプリそのものではないので、専ブラに関わる変更を公開する前には実機でも確かめる。

### 連合の相互接続の確認（Mastodon・Misskey・Lemmy）

`tests/federation/` は、Docker Compose で動かした本物の Mastodon・Misskey・Lemmy と手元の 3ch の間で、フォロー、スレ立て、返信、お気に入り、編集、削除、フォロー解除を確かめる。
CI では動かさない。nginx が独自の認証局の証明書で HTTPS を終端し、3ch だけはホストの `wrangler dev` に中継する。サーバのバージョンと設定は `compose.yml` にある。

1. `*.localhost` を解決しない環境（Linux など）では、hosts に `127.0.0.1 3ch.localhost mastodon.localhost misskey.localhost lemmy.localhost` を足す。
2. 証明書を作り、サーバを起動する。初回は Mastodon の準備に数分かかる。

   ```bash
   sh tests/federation/certs.sh
   docker compose -f tests/federation/compose.yml up -d
   ```

3. 3ch をビルドし、メールと外部認証を差し替えたテスト用 Worker で起動する。値はどれも手元だけのもの。
   `--ip 0.0.0.0` はコンテナから接続するためで、同じネットワークの他の端末からも見えるので、確認の間だけ動かす。

   ```bash
   npm run v6:build
   npm run dev:migrate
   NODE_EXTRA_CA_CERTS=tests/federation/.certs/ca.pem npx wrangler dev tests/integration/support/auth-worker.mjs \
     --config wrangler.jsonc --port 8787 --ip 0.0.0.0 --var ACTIVITYPUB_ORIGIN:https://3ch.localhost \
     AUTH_SECRET:local-federation-auth-secret-0123456789 TURNSTILE_SITE_KEY:s TURNSTILE_SECRET_KEY:s ADMIN_PASSWORD:local-federation-password
   ```

4. 別の端末で確認を実行する。サーバ名を付けると、そのサーバだけを確かめる。毎回新しい板と利用者を作るので、繰り返し実行できる。

   ```bash
   NODE_EXTRA_CA_CERTS=tests/federation/.certs/ca.pem node tests/federation/run.mjs mastodon misskey lemmy
   ```

終わったら `docker compose -f tests/federation/compose.yml down -v` で消す。

- Lemmy はプライベート IP のサーバと通信しないので、Compose のネットワークに文書用のアドレス（203.0.113.0/24）を割り当てている。
- Lemmy 0.19.15 は独自の認証局を信頼できなかったので、0.19.8 を使う。

本番デプロイ（`npm run deploy`）も、ローカル依存の間は hx4s を公開した手元の環境からだけ行える。

CI の手順は `.github/workflows/ci.yml` を参照する。

## Scalafmt

Scala と sbt のファイルは Scalafmt で整形する（設定は `.scalafmt.conf`）。コミットの前に `sbt scalafmtAll scalafmtSbt` を流す。
CI は `sbt scalafmtCheckAll scalafmtSbtCheck` で整形漏れを落とす。

- 1行は 140 桁まで。既存のコードに長い行が多いので、100 や 120 にすると差分が大きくなりすぎる
- `newlines.source = keep` で、書き手が入れた改行はなるべく残す。Scaladoc も `docstrings.style = keep` で触らない
- 波括弧を消す書き換え（`rewrite.scala3`）は入れない。インデント構文を使わない方針（AGENTS.md 3.3）のため
- `stripMargin` の中身は整形しない（`assumeStandardLibraryStripMargin` は既定の false のまま）。Tailwind のクラスを `| ` の後ろに書く都合

整形だけのコミットは `.git-blame-ignore-revs` に載せる。`git config blame.ignoreRevsFile .git-blame-ignore-revs` を設定すると `git blame` がそれを飛ばす（GitHub の blame は設定なしで読む）。

## Scaladoc

公開 API の Scaladoc の対象、書式、例、レビューの観点は [scaladoc.md](scaladoc.md) にまとめている。

## WartRemover

`sbt-wartremover` で、部分関数や型推論の落とし穴をコンパイルエラーにする。規則の一覧は `build.sbt` の `wartsForMain`（本番コード）と `wartsForTest`（テスト）。
`sbt compile` / `sbt test` がそのまま検査するので、別のコマンドはない。sbt の `sourceManaged` に出る生成コード（DO の RPC スタブ・IslandComponents・BuildInfo）は対象外。

本番コードで入れた規則は、`head` や `Option.get` などの部分関数（IterableOps・OptionPartial・GetGetOrElse・TryPartial・EitherProjectionPartial）、
`return`、`final` のない case class、`sizeIs` で書ける長さの比較、`Option` から `Iterable` への暗黙変換、文字列と任意の値の `+`、型推論で `Product` / `Serializable` に落ちる式など。
テストは、`head` や `get` で失敗させる書き方が普通なので、`return`・`???`・`Thread.sleep`・文字列の `+` など、テストでも避けたいものに絞った。

入れていない規則と理由:

- JS 連携まわり（Any・Null・Var・AsInstanceOf）: `js.Dynamic` や facade の `var`、`js.|[A, Null]` を扱う境界で避けられない
- Throw: DO と外部 API の境界はまだ例外で失敗を伝えている。業務上の拒否を値で返す方針（AGENTS.md 3.3）は FP 化の計画（docs/bbs-cgi-fp-refactoring-plan.md）で進める
- DefaultArguments・Overloading: scalajs-react の props や case class の既定値で使っている
- Equals・Nothing・ToString: `==` と `Future.failed` などの推論で数百件出て、直しても読みやすくならない
- MutableDataStructures・While: Shift_JIS 変換などの性能が要る箇所と、DO のキャッシュで使っている
- PlatformDefault: Scala.js の `java.util.Locale` は別ライブラリが要る

`@SuppressWarnings` で個別に黙らせることはしない。規則に合わない箇所が出たら、書き方を直すか、規則そのものを見直す。

## IntelliJ IDEA
### Scala プラグインの注意点

Scala 3 の `object` は最初から final なので、`object` の中の `case object` に `final` は付けないのが正しい。
IntelliJ はこの書き方に「内側のケースオブジェクトを final にする」という警告を出す。
付けると今度は「オブジェクトの 'final' 修飾子は冗長です」が出て、どちらの書き方でも警告が残る。
前者は Scala 2 向けの検査なので、無効にしてください。

- 警告の箇所で Alt+Enter →「内側のケースオブジェクトを final にする」の右の ▸ →「検査の編集」/「無効にする」
- または Settings → Editor → Inspections → Scala で、該当の検査のチェックを外す

## 公開画面の表示確認

同じ板で `/<bbs>/`（フィード）と `/<bbs>/subback/`（スレ一覧）を確認する。以前の `/<bbs>/?type=feed` もフィードを開く。
共通の配色・左メニュー・レス表示は `docs/ui/feed.html`、各画面の構成は同じディレクトリの `board-top.html`、`bbsmenu.html`、`readcgi_v6.html` が基準。
画面幅 1280px 以上では左メニューを初期表示し、デスクトップでの開閉の選択はブラウザに保存する。768px 未満では右の補足情報が本文の下に移る。

フィードは、共通ヘッダーとフッターを除く画面全体を FeedJs で描画し、検索・並べ替え後の先頭10スレを描画する。本文はブラウザが各スレの公開 dat を読み、先頭レスと最新 `BBS_CONTENTS_NUMBER` 件（1〜100、未指定時は3件）を表示する。
「▲ 前10レス分表示」は取得済みの本文を展開する。タイトルと範囲リンクは、スレッド本体をカードの上のウィンドウに開く（[thread-view.md](thread-view.md)）。アカウント設定の「プロフィール」タブにある「スレッドフィード」で「スレッドを直接開く」「未読分をすべて表示」と自動更新間隔をブラウザごとに設定できる。
表示中は既定で5秒ごとに subject.txt を確認し、レス数が変わったカードの dat を再取得する。通信中は次の更新を見送る。
末尾が見えると次の10件を表示する。IntersectionObserver が使えない場合もボタンで追加できる。
「最新スレッド」は掲載順、「おすすめ」は既読後に新着があるスレ、未読、既読の順、「トレンド」は勢い順。検索欄で勢い順・レス数順を明示するとその順を優先する。
返信・引用は返信欄に追記する。リアクションは未提供のため非表示。「連合なし」は mail の sage で指定する。
投稿に成功すると返信では対象スレの dat、スレ立てでは板の subject.txt を再取得する。
JavaScript 無効時はタイトルと範囲リンクからスレッドを読める。BBSMENU の専ブラ向け HTML は維持し、ブラウザ用のメニューと検索欄はマウント後に描画する。
