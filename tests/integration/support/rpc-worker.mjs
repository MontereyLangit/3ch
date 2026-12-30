// 実 workerd で DO の RPC を直接呼ぶテスト専用 Worker（tests/integration/rpc.test.js）。
// 本番ビルド dist/index.js の DO クラスをそのまま使い、本番 Worker の公開ルートは持たない。
// 設定は wrangler.jsonc から作るため、そこにある DO クラスはすべて再 export する。
export {
  AccountV2DurableObject, BoardDurableObject, BoardV2DurableObject, ThreadDurableObject, ThreadV2DurableObject,
  AccountDurableObject, AccountIndexDurableObject, AuthRateDurableObject,
} from '../../../dist/index.js';

const bindings = new Set(['THREAD_DO', 'BOARD_DO', 'ACCOUNT_DO', 'THREAD_LEGACY_DO', 'BOARD_LEGACY_DO']);

export default {
  async fetch(request, env) {
    const { binding, name, method, args } = await request.json();
    const namespace = bindings.has(binding) ? env[binding] : undefined;
    if (!namespace) return Response.json({ error: `unknown binding ${binding}` }, { status: 400 });
    const stub = namespace.get(namespace.idFromName(name));
    try {
      const result = await stub[method](...args);
      return Response.json({ result: result === undefined ? null : result });
    } catch (error) {
      return Response.json({ error: String(error?.message ?? error) }, { status: 500 });
    }
  },
};
