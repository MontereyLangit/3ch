import { createApp } from "honox/server";
import { appendTrailingSlash } from "hono/trailing-slash";
// Scala.js が公開する DurableObject を Workers のエントリポイントとして再 export する。
import {
  AccountV2DurableObject,
  BoardV2DurableObject,
  ThreadV2DurableObject,
  acceptClientHints,
  deliverActivities,
  redirectToHttps,
  // @ts-expect-error scalajs:server.js is resolved by the Scala.js Vite plugin.
  publicHandler,
} from "scalajs:server.js";

const app = createApp({
  trailingSlash: true,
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
// ファイルルートに一致しないリクエストは既存の公開ハンドラで処理する(LegacyDispatch)
app.all("*", (c) => publicHandler(c));

// Queues の配送も同じ Worker で処理する。
export default Object.assign(app, { queue: deliverActivities });

// Workers に Durable Object を公開する。
export { AccountV2DurableObject, BoardV2DurableObject, ThreadV2DurableObject };
