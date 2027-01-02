import { createApp } from "honox/server";
import { appendTrailingSlash } from "hono/trailing-slash";
// Scala.js が公開する DurableObject を Workers のエントリポイントとして再 export する。
import {
  AccountV2DurableObject,
  BoardV2DurableObject,
  ThreadV2DurableObject,
  acceptClientHints,
  deliverActivities,
  notFoundHandler,
  redirectToHttps,
} from "scalajs:server.js";

const app = createApp({
  trailingSlash: true,
  // 既定の指定では、ビルドの際に .well-known/ のルートが対象から外れる
  ROUTES: import.meta.glob(["/app/routes/**/*.ts", "!/app/routes/**/_*"], { eager: true, exhaustive: true }),
  init: (app) => {
    app.use("*", async (c, next) => {
      const redirect = redirectToHttps(c.req.raw);
      if (redirect) return redirect;
      await next();
      c.res = acceptClientHints(c.res);
    });
    app.use(appendTrailingSlash({
      alwaysRedirect: true,
      skip: (path) => path.startsWith('/.well-known/') || path.substring(path.lastIndexOf('/') + 1).includes('.'),
    }));
  },
});
// どのルートにも一致しないリクエスト
app.notFound((c) => notFoundHandler(c));

// Queues の配送も同じ Worker で処理する。
export default Object.assign(app, { queue: deliverActivities });

// Workers に Durable Object を公開する。
export { AccountV2DurableObject, BoardV2DurableObject, ThreadV2DurableObject };
