# Scala.js handler からの描画

ルートの TS は `bbs/.../handler/` の `@route` から codegen が生成し、`export default createRoute((c) => handler(c));`
の形になる（規則は `docs/codegen.md`）。データ取得、パラメータ解釈、描画方式の選択は Scala.js の handler が担当する。
`IslandRender` は廃止し、`app/routes/**/_middleware.ts` は手動管理する。
専ブラ向けのエンドポイント（`/bbsmenu.html`、`/headline/subject.txt`、`/{bbs}/subject.txt`、`/{bbs}/dat/{key}.dat`、`/{bbs}/kako/subject.txt`、`/{bbs}/kako/{kako}/subject.txt`、`/{bbs}/head.txt`、`/{bbs}/SETTING.TXT`）も、各 handler の `@route`（GET のみ）から生成する。
処理は `handler/monazilla/` の handler が持ち、`bbs` やファイル名などのパスパラメータは handler が検証して、形式が違えば未定義のパスと同じ404にする（HonoX のパラメータは任意の1セグメントに一致するため）。
ファイルルートに一致しないリクエスト（GET 以外の上記パス、前方一致だけで届いていた `/board1/subject.txtX` など、管理画面、3chiko.html、`/test/bbs.cgi`、`/auth.js`）は、`app/server.ts` の `app.all("*")` が既存の公開ハンドラ `publicHandler`（`PublicRoutes`）に渡す。

## 通常画面

ページ単位の描画は `views/`、複数の画面で使う UI とレイアウトは `components/` と `components/layout/` に置く。
handler は取得したデータを view に渡し、操作の進行は `service/`、業務ルールは `domain/`、ストレージとの接続は `repository/` が担当する。

データ取得を伴う SSR 画面の新設・改修では、`BoardHandler.index` に倣い、画面専用の `Env → Kleisli → Props → View` の流れで描画する。
入口のメソッドは画面やエンドポイントに合わせて命名する（板トップなら `index`）。ここで入力を検証し、リクエストごとに `Env` を組み立てて `load(...).run(env)` や `resolve(...).run(env)` を実行する。役割に合わせて命名した `load` や `resolve` は `Kleisli[Future, Env, Props]` を返し、実行時に画面の Props を直接組み立てる。
View の呼び出し、ステータスやヘッダーの設定は同じ `@route` メソッドで行う。依存の渡し方は [Reader による依存性注入](reader-di.md) を参照。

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
通常画面は既存の `_renderer.tsx` と `Layout` により UTF-8 のレイアウト付き応答になる。
Hono の API は [render / setRenderer](https://hono.dev/docs/api/context#render-setrenderer) を参照。

## Shift_JIS の応答

専ブラ向けの画面は `bbs/.../views/monazilla/`（bbs.cgi の結果）と `bbs/.../views/`（Web と共有する BBSMENU）の View（scalajs-react の VDOM DSL）を
`io._3ch.bbs.rendering.MonazillaRenderer` で応答にする。HTML4 時代のタグと属性は `LegacyHtml` を import すると `<.font` や `^.bgcolor` のように書ける。
`size` と `color` は標準の属性・スタイルと名前が重なるので、`^.sizeAttr` と `^.colorAttr` にした。
通常画面の `c.render`（`reactRenderer`）は Shift_JIS に対応しないので、専ブラ向けの画面はこれを通さない。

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
見出し（`<b>`）・板リンク（`<a>` と `<br>`）・改行は従来のまま、head に viewport の meta と `/static/client.js`、body の先頭に空の island（`<honox-island>`）だけを足している。
DOCTYPE は付けない。サーバーの HTML には Tailwind のクラスを付けず、スタイルシートも載せない。

Web ブラウザでは `bbs-menu` island（`@islands` で宣言、`bbs-client/.../client/BbsMenuClient.scala`）が次のように動く。

- サーバー描画では何も描かない（空の island）。hydration 後に `body > font` から板の一覧を読み取り、`/static/assets/client.css`（他の Web 画面と同じ Tailwind）を読み込んでから、
  `components/bbsmenu/` の関数コンポーネント（`BbsMenuApp`・`BoardSearch`・`BoardCategory`・`BoardItem`）で一覧を描き直す。元の一覧は DOM に残して `hidden` にする
- 読み取れる板が無ければ何もしない。JS が無ければスタイルシートも読み込まれず、元の一覧がブラウザの既定の見た目で使える。Tailwind の Preflight は元の一覧に当たらない
- 検索、カテゴリの開閉、すべて開く／閉じるの判定は、`BbsMenuModel` の純粋関数で決める。検索は大文字小文字・全角半角・ひらがなカタカナを区別せず、
  空白区切りの複数語を板名と板のパスに照らす。開閉の状態は `localStorage` の `3ch:bbsmenu:collapsed` に保存し、検索中は閉じたカテゴリも開く
- 専用の JS・CSS・手書きのエントリは持たない。island の配線は `app/islands/bbs-menu.tsx`（生成）で、`/static/client.js` が island を読み込む（このページでは `client.css` はリンクせず island が足す）
- HTML のキャッシュ（`max-age` / `s-maxage` 60・304）は従来どおり。React 19 の静的出力は viewport の meta を head の先頭に移す

## Islands

Island は `bbs-client/.../Main.scala` の export に `@islands[P]("x")` を付けて宣言する。hx4s の codegen がブラウザ用の
`app/islands/x.tsx` と、SSR 用の `io._3ch.bbs.generated.IslandComponents` を生成する。handler は生成 API を呼び、
戻り値の `VdomElement` をページの子要素にするか `c.renderPage(island.rawElement)` に渡す。
SSR 側は `app/islands/*.tsx` を import せず、生成 API が `hx4s.react.Island`（HonoX の `HonoXIsland`）で包むので、hydration 用の識別情報と props が付く。
宣言・props の型・検証は `docs/islands-ssr.md` を参照。

props は HonoX が JSON 化できる JS オブジェクトにする。Scala のケースクラスや関数は渡さない。
ブラウザ用のバンドルは `bbsClient` だけをリンクして作るため、`bbsClient` を `bbs` に依存させない。`bbs` は SSR 用に `bbsClient` を runtime だけでリンクし、island は `IslandComponents` から使う。
ブラウザ側は `app/client.ts` の HonoX `createClient` が React の `hydrateRoot` で hydration する。
