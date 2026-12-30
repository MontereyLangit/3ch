import { defaultClientConditions, defineConfig } from "vite";
import buildCloudflareWorkers, {
  defaultOptions as cloudflareWorkersDefaultOptions,
} from "@hono/vite-build/cloudflare-workers";
import tailwindcss from "@tailwindcss/vite";
import hx4s from "hx4s-vite";

// client: dist/static/client.js・dist/static/assets/*（Workers Static Assets で配信）、workers: dist/index.js
export default defineConfig(({ mode }) => {
  const plugins = hx4s({
    mode,
    sbt: { cwd: import.meta.dirname },
    server: { projectID: "bbs" },
    client: { projectID: "bbsClient", ssrLink: "server" },
  });
  if (mode === "client") {
    return { plugins: [tailwindcss(), ...plugins] };
  }

  // 既定のフック配列にDurable Objectの再exportをappend
  // （cloudflare:workersはexternalに指定しRollupにバンドルさせない）
  const entryContentAfterHooks = [
    ...(cloudflareWorkersDefaultOptions.entryContentAfterHooks ?? []),
    () =>
      `export { BoardDurableObject, ThreadDurableObject, AccountDurableObject, AccountIndexDurableObject, AuthRateDurableObject } from '/app/server.ts'`,
  ];

  return {
    // react-dom/server を workerd 用の edge 版に解決し、@hono/react-renderer が読む edge 版と揃える（browser 版の重複同梱を防ぐ）
    ssr: { resolve: { conditions: ["workerd", ...defaultClientConditions] } },
    plugins: [
      ...plugins,
      buildCloudflareWorkers({
        external: ["cloudflare:workers"],
        entryContentAfterHooks,
      }),
    ],
  };
});
