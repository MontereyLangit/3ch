# Scala.js handler からの描画

ルートの TS は `bbs/.../Main.scala` の `@route` から codegen が生成し、`export default createRoute((c) => handler(c));`
の形になる（規則は `docs/codegen.md`）。データ取得、パラメータ解釈、描画方式の選択は Scala.js の handler が担当する。
`IslandRender` は廃止し、`app/routes/**/_middleware.ts` は手動管理する。
ファイルルートに一致しないリクエストは、`app/server.ts` の `app.all("*")` が既存の公開ハンドラ `publicHandler` に渡す。

## 通常画面

`VdomElement.rawElement` は scalajs-react の `React.Element`（実体は React の要素）を返す。
文字列化や JSON 変換は不要。`HonoContextFacade`（`hx4s.hono.Context[WorkerEnv, RenderProps]` の別名）の `render` にそのまま渡せる。
Hono の戻り値は `Response | Promise<Response>` なので、Promise を返す handler では
`c.renderPage(...)`（`HonoContextFacade.*` の拡張）を使う。hx4s の Context の `Request` / `Response` は scalajs-dom の型なので、3ch の Fetch facade（`external.web`）として扱う変換は `HonoContextFacade` の `request`・`renderPage` だけで行う。

```scala
import io._3ch.bbs.external.hono.{HonoContextFacade, RenderProps}
import io._3ch.bbs.external.hono.HonoContextFacade.*
import io._3ch.bbs.external.web.Response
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
通常画面は既存の `_renderer.tsx` と `RendererShell` により UTF-8 のレイアウト付き応答になる。
Hono の API は [render / setRenderer](https://hono.dev/docs/api/context#render-setrenderer) を参照。

## Shift_JIS の応答

専ブラ向けの画面は、`bbs/.../views/monazilla/`（bbs.cgi の結果）と `bbs/.../views/`（Web と共有する BBSMENU）の View（scalajs-react の VDOM DSL）を
`io._3ch.bbs.rendering.MonazillaRenderer` で応答にする。HTML4 時代のタグと属性は `LegacyHtml` を import すると `<.font` や `^.bgcolor` のように書ける。通常画面の `c.render`（`reactRenderer`）は Shift_JIS に対応しないので通さない。

```scala
import io._3ch.bbs.rendering.MonazillaRenderer
import io._3ch.bbs.views.BbsMenuView

MonazillaRenderer.respond(BbsMenuView(boards, updated), modified = modified, since = ifModifiedSince)
MonazillaRenderer.respondHtml("<html><!-- 2ch_X:error -->本文</html>", encoding = "UTF-8")
```

`respond` は View を `renderToStaticMarkup` で HTML 化し、`respondHtml` は完成済みの文字列をそのまま使う。
どちらも `Responses.plain` で文字コード（既定は Shift_JIS。Web 投稿は UTF-8）・Content-Length・追加ヘッダー・条件付き 304 を処理する。
通常画面のレイアウト・doctype・クライアントスクリプトは付けない。
投稿フォームの値とエラー文はエスケープ済みの HTML 断片なので、View は `dangerouslySetInnerHTML` で差し込む。それ以外（ホストなど）は VDOM のエスケープに任せる。

## BBSMENU（Web と専ブラの共用）

`/bbsmenu.html` は User-Agent で分けず、専ブラ互換の HTML 1 つを Web ブラウザにも返す。専ブラは CSS と JS を使わないので、
見出し（`<b>`）・板リンク（`<a>` と `<br>`）・改行は従来のまま、head に viewport の meta、`/static/assets/bbsmenu.css`、`/static/bbsmenu.js` だけを足している。
DOCTYPE は付けないので、CSS は quirks mode で動くように書く（`app/bbsmenu.css`）。

- `bbsmenu.js` は `app/bbsmenu.ts` を入口に Vite が出力する専用バンドルで、`client.js` を読み込まない。ロジックは `bbs-client/.../bbsmenu/`（Scala.js）にあり、
  サーバーの `body > font` を読み取って検索ボックスとカテゴリの開閉つきの一覧に置き換え、元の一覧は `hidden` にして残す。JS が無ければ元の一覧がそのまま使える。
- 絞り込みと開閉の規則は `BbsMenuModel` の純粋関数。開閉の状態は localStorage（`3ch:bbsmenu:collapsed`）に保存する。
- JS と CSS は URL 固定で、Workers Static Assets が ETag で再検証する。HTML のキャッシュ（`max-age` / `s-maxage` 60・304）は従来どおり。
- React 19 の静的出力は viewport の meta を head の先頭に移す。

## Islands

Island は `bbs-client/.../Main.scala` の export に `@islands[P]("x")` を付けて宣言する。hx4s の codegen がブラウザ用の
`app/islands/x.tsx` と、SSR 用の `io._3ch.bbs.generated.IslandComponents` を生成する。handler は生成 API を呼び、
戻り値の `VdomElement` をページの子要素にするか `c.renderPage(island.rawElement)` に渡す。
SSR 側は `app/islands/*.tsx` を import せず、生成 API が `hx4s.react.Island`（HonoX の `HonoXIsland`）で包むので、hydration 用の識別情報と props が付く。
宣言・props の型・検証は `docs/islands-ssr.md` を参照。

props は HonoX が JSON 化できる JS オブジェクトにする。Scala のケースクラスや関数は渡さない。
サーバーとクライアントは別々にリンクするため、`bbs` のコードを `bbs-client` に依存させない。
ブラウザ側は `app/client.ts` の HonoX `createClient` が React の `hydrateRoot` で hydration する。
