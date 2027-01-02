// 閲覧試験専用。使い捨ての D1 に掲載順と登録順が異なる板を用意する。
import app from '../../../dist/index.js';

export {
  AccountV2DurableObject, BoardV2DurableObject, ThreadV2DurableObject,
} from '../../../dist/index.js';

export default {
  async fetch(request, env, ctx) {
    if (new URL(request.url).pathname === '/__test/menu' && request.method === 'POST') {
      await env.BBS_DB.batch([
        env.BBS_DB.prepare("INSERT INTO categories (id, name, sort_order) VALUES (1, '雑談', 2), (2, '案内', 1)"),
        env.BBS_DB.prepare(`INSERT INTO boards (board_id, title, categories_id, sort_order, created_at, updated_at)
          VALUES ('hidden', '非掲載', NULL, 0, 1, 1), ('chat', '雑談板', 1, 1, 1, 1),
                 ('faq', '質問板', 2, 2, 1, 1), ('info', 'お知らせ', 2, 1, 1, 1)`),
      ]);
      return new Response(null, {status: 204});
    }
    return app.fetch(request, env, ctx);
  },
};
