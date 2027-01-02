# Scala.js handler からの描画

ルートの TS は `ch3/.../handler/` の `@route` から codegen が生成し、`export default createRoute((c) => handler(c));`
の形になる（規則は `docs/codegen.md`）。データ取得、パラメータ解釈、描画方式の選択は Scala.js の handler が担当する。
`IslandRender` は廃止し、`app/routes/**/_middleware.ts` は手動管理する。
専ブラ向けのエンドポイント（`/bbsmenu.html`、`/headline/subject.txt`、`/{bbs}/subject.txt`、`/{bbs}/dat/{key}.dat`、`/{bbs}/kako/subject.txt`、`/{bbs}/kako/{kako}/subject.txt`、`/{bbs}/head.txt`、`/{bbs}/SETTING.TXT`）も、各 handler の `@route`（GET のみ）から生成する。
処理は `handler/monazilla/` の handler が持ち、`bbs` やファイル名などのパスパラメータは handler が検証して、形式が違えば未定義のパスと同じ404にする（HonoX のパラメータは任意の1セグメントに一致するため）。
管理画面、3chiko.html（トップと過去ログ倉庫）、`/test/bbs.cgi`、WebFinger と NodeInfo も、それぞれの handler の `@route` から生成する。
どのルートにも一致しないリクエスト（GET 以外の専ブラ向けのパス、`/board1/subject.txtX` など）は、`app/server.ts` の `app.notFound` が `NotFoundHandler` に渡し、404 にする。

## 通常画面

ページ単位の描画と画面の文言は `views/`、複数の画面で使う UI とレイアウトは `views/components/` と `views/components/layout/` に置く。
handler は取得したデータを view に渡し、操作の進行は `service/`、業務ルールは `model/`、ストレージとの接続は `repository/` が担当する。
`handler/` には `XxxHandler` と、1つの handler だけが使う補助（`handler/auth/AuthRequest`）を置く。依存の組み立ては `di/` に置く。
複数の handler に関わる HTTP の処理は、次のように分ける。

- `middleware/`（`XxxMiddleware`）: `app/server.ts` の `app.use` で使う Hono の Middleware。HTTPS への転送と Client Hints
- `interceptor/`（`XxxInterceptor`）: handler の処理を包むもの。例外の 500 への変換とエッジキャッシュ
- `util/`: handler の処理を包まない補助。Cookie、同一オリジンの判定、404 の応答など

データ取得を伴う SSR 画面の新設・改修では、`BoardHandler.index` に倣い、画面専用の `Env → Kleisli → Props → View` の流れで描画する。
入口のメソッドは画面やエンドポイントに合わせて命名する（板トップなら `index`）。ここで入力を検証し、リクエストごとに `Env` を組み立てて `load(...).run(env)` や `resolve(...).run(env)` を実行する。役割に合わせて命名した `load` や `resolve` は `Kleisli[Future, Env, Props]` を返し、実行時に画面の Props を直接組み立てる。
View の呼び出し、ステータスやヘッダーの設定は同じ `@route` メソッドで行う。依存の渡し方は [Reader による依存性注入](reader-di.md) を参照。

`VdomElement.rawElement` は scalajs-react の `React.Element`（実体は React の要素）を返す。
文字列化や JSON 変換は不要。`HonoContextFacade`（`hx4s.hono.Context[WorkerEnv, RenderProps]` の別名）の `render` にそのまま渡せる。
Hono の戻り値は `Response | Promise<Response>` なので、Promise を返す handler では
`c.renderPage(...)`（`HonoContextFacade.*` の拡張）を使う。hx4s の Context の `Request` / `Response` は scalajs-dom の型なので、3ch の Fetch facade（`external.web`）として扱う変換は `HonoContextFacade` の `request`・`renderPage` だけで行う。

```scala
import io._3ch.ch3.external.hono.{HonoContextFacade, RenderProps}
import io._3ch.ch3.external.hono.HonoContextFacade.*
import io._3ch.ch3.external.web.Response
import japgolly.scalajs.react.vdom.html_<^.*
import scala.scalajs.js
import scala.scalajs.js.annotation.JSExportTopLevel

@route("boards")
@JSExportTopLevel("pageHandler", "server")
def pageHandler(c: HonoContextFacade): js.Promise[Response] = {
  val props = new RenderProps {}
  props.title = "板一覧"
  val page = <.main(<.h1("板一覧"))
  c.renderPage(page.rawElement, props)
}
```

`@route` は `hx4s.annotation.route`。`props` は省略可能。`RenderProps` は `app/renderer.d.ts` の Props と対応させる。
通常画面は既存の `_renderer.tsx` と `Layout` により UTF-8 のレイアウト付き応答になる。
Hono の API は [render / setRenderer](https://hono.dev/docs/api/context#render-setrenderer) を参照。

## Shift_JIS の応答

専ブラ向けの画面は `bbs/.../views/monazilla/`（bbs.cgi の結果）と `bbs/.../views/`（Web と共有する BBSMENU）の View（scalajs-react の VDOM DSL）を
`io._3ch.ch3.MonazillaRenderer` で応答にする。HTML4 時代のタグと属性は `LegacyHtml` を import すると `<.font` や `^.bgcolor` のように書ける。
`size` と `color` は標準の属性・スタイルと名前が重なるので、`^.sizeAttr` と `^.colorAttr` にした。
通常画面の `c.render`（`reactRenderer`）は Shift_JIS に対応しないので、専ブラ向けの画面はこれを通さない。

```scala
import io._3ch.ch3.MonazillaRenderer
import io._3ch.ch3.views.BbsMenuView

MonazillaRenderer.respond(BbsMenuView(rows, updated), modified = modified, since = ifModifiedSince)
MonazillaRenderer.respondHtml("<html><!-- 2ch_X:error -->本文</html>", encoding = "UTF-8")
```

`respond` は View を `renderToStaticMarkup` で HTML 化し、`respondHtml` は完成済みの文字列をそのまま使う。
どちらも `Responses.plain` で文字コード（既定は Shift_JIS。Web 投稿は UTF-8）・Content-Length・追加ヘッダー・条件付き 304 を処理する。
通常画面のレイアウト・doctype・クライアントスクリプトは付けない。
投稿フォームの値とエラー文はエスケープ済みの HTML 断片なので、View は `dangerouslySetInnerHTML` で差し込む。それ以外（ホストなど）は VDOM のエスケープに任せる。

## BBSMENU（Web と専ブラの共用）

`/bbsmenu.html` は User-Agent で分けず、Shift_JIS の HTML 1 つを Web ブラウザと専ブラに返す。DOCTYPE は付けず、`cache-control: no-store` にする。

- 専ブラが読む見出し（`<b>`）・板リンク（`<a>` と `<br>`）・改行は `.bbsmenu` の中にそのまま出す。Web の見た目は `app/style.css` の `.bbsmenu` だけで付け、ブラウザで読み直さない
- `.bbsmenu` の外側は `docs/ui/bbsmenu.html` の配置。専ブラがリンクを板と取り違えないように、サーバーは空の枠（`BbsMenuFrame` の id）だけを出す
- `bbs-menu` island はサーバーでは何も描画せず、マウント後に左メニュー、パンくず、右サイドバー、フッターを描画する。左メニューの板とフッターは props のデータで渡す
- 右サイドバーのスレッドは `GET /api/threads/` から取得する。`trending`（1日以内に更新されたスレの勢い順）と `recent`（更新の新しい順）を10件まで返し、BBSMENU に載せていない板は除く
- モックの「話題のスレ（PV上位）」は、PV を数える処理が無いので出していない

他の公開画面の左メニューの板一覧は、`HeaderComponent` がサーバーで描画する。

## 画面の見た目

見た目は Tailwind のクラスで、部品の Scala コードに書く。

- 全画面で共通の枠・書体・見出しは `Layout` の定数に置く
- サーバーの画面と island の両方で使うものは `ch3-common` の `components/` に、island だけで使うものは `ch3-client` の `LinkStyles` などの定数に置く
- `app/style.css` には、Tailwind の読み込みと、専ブラが読むためクラスを付けられない `.bbsmenu` の中の指定だけを置く
- `post`・`thread-link` のような役割を表すクラスは、スクリプトとテストが要素を探すために使う。見た目は持たせない

## スレッド一覧

`docs/ui/board-top.html` に合わせ、書体はモックと同じくブラウザの既定にする。

- 右サイドバーの「最新スレッドたれ流し中。。。」は、BBSMENU に載せた板のスレを更新の新しい順に10件、サーバーで描画する。本文は出さない（`recent_posts` には削除したレスも残るため）
- 全板共通スレの欄は、共通スレがあるときだけ出す
- フッターのバージョンは稼働中のコミットのソースへのリンクにする（AGPL-3.0 第13条）

## Islands

Island は `ch3-client/.../islands/*Island.scala` の export に `@islands[P]("x")` を付けて宣言する。hx4s の codegen がブラウザ用の
`app/islands/x.tsx` と、SSR 用の `io._3ch.ch3.generated.IslandComponents` を生成する。handler は生成 API を呼び、
戻り値の `VdomElement` をページの子要素にするか `c.renderPage(island.rawElement)` に渡す。
SSR 側は `app/islands/*.tsx` を import せず、生成 API が `hx4s.react.Island`（HonoX の `HonoXIsland`）で包むので、hydration 用の識別情報と props が付く。
宣言・props の型・検証は `docs/islands-ssr.md` を参照。

props は HonoX が JSON 化できる JS オブジェクトにする。Scala のケースクラスや関数は渡さない。
ブラウザ用のバンドルは `bbsClient` だけをリンクして作るため、`bbsClient` を `ch3` に依存させない。`ch3` は SSR 用に `bbsClient` を runtime だけでリンクし、island は `IslandComponents` から使う。
ブラウザ側は `app/client.ts` の HonoX `createClient` が React の `hydrateRoot` で hydration する。
