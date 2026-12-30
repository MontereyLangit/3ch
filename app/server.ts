import { createApp } from "honox/server";
import { appendTrailingSlash } from "hono/trailing-slash";
// Scala.js が公開する DurableObject を Workers のエントリポイントとして再 export する。
import {
  AccountV2DurableObject,
  BoardDurableObject,
  BoardV2DurableObject,
  ThreadDurableObject,
  ThreadV2DurableObject,
  acceptClientHints,
  // @ts-expect-error scalajs:server.js is resolved by the Scala.js Vite plugin.
  publicHandler,
} from "scalajs:server.js";

const app = createApp({
  trailingSlash: true,
  init: (app) => {
    app.use("*", async (c, next) => {
      await next();
      c.res = acceptClientHints(c.res);
    });
    app.use(appendTrailingSlash({
      alwaysRedirect: true,
      skip: (path) => path.substring(path.lastIndexOf('/') + 1).includes('.'),
    }));
  },
});
// ファイルルートに一致しないリクエストは既存の公開ハンドラで処理する(LegacyDispatch)
app.all("*", (c) => publicHandler(c));

export default app;

// 旧 PHOEBE の Durable Object。実装は削除済みだが、wrangler.jsonc の v2・v3 で作成したクラスは export が無いと起動もデプロイもできない。
// 廃止には deleted_classes のマイグレーションが必要で、保存済みのデータも消える（docs/development.md）
export class AccountDurableObject {}
export class AccountIndexDurableObject {}
export class AuthRateDurableObject {}

// Workers に Durable Object を公開する。
export { AccountV2DurableObject, BoardDurableObject, BoardV2DurableObject, ThreadDurableObject, ThreadV2DurableObject };
