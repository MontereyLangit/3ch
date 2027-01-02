// 認証の API を、外部サービスだけを差し替えて実 workerd で動かすテスト専用 Worker（tests/integration/auth.test.js・tests/federation/）。
// メールの Service binding と、Turnstile・Misskey への通信を差し替える。それ以外は本番ビルドをそのまま使う。
import app from '../../../dist/index.js';

export {
  AccountV2DurableObject, BoardV2DurableObject, ThreadV2DurableObject,
} from '../../../dist/index.js';

const mails = [];
const original = globalThis.fetch;

globalThis.fetch = async (input, init) => {
  const url = new URL(typeof input === 'string' ? input : input.url);
  if (url.href === 'https://challenges.cloudflare.com/turnstile/v0/siteverify') {
    const success = new URLSearchParams(init.body).get('response') === 'ok';
    return Response.json({ success, hostname: '127.0.0.1' });
  }
  if (url.href === 'https://misskey.example/oauth/token') return Response.json({ access_token: 'unused' });
  if (url.href === 'https://misskey.example/api/i') return Response.json({ id: 'user1', username: 'nick' });
  return original(input, init);
};

export default {
  async fetch(request, env, ctx) {
    const { pathname, searchParams } = new URL(request.url);
    if (pathname === '/__test/mails') return Response.json(mails);
    // 権限を付与する画面はまだ無いので、ユーザーIDを指定して D1 に直接書く
    if (pathname === '/__test/grant') {
      const { meta } = await env.PHOEBE_DB.prepare(
        "INSERT INTO account_roles(id, accounts_id, roles_id, target_boards, created_at) SELECT ?1, id, ?2, ?3, 1 FROM accounts WHERE username = ?4",
      ).bind(crypto.randomUUID(), searchParams.get('role'), searchParams.get('boards'), searchParams.get('username')).run();
      return Response.json({ granted: meta.changes });
    }
    if (pathname === '/__test/audits') {
      return Response.json((await env.LOGGING_DB.prepare('SELECT operation, target_id, roles FROM admin_audits ORDER BY rowid').all()).results);
    }
    const MAIL_SENDER = { send: async mail => { mails.push({ ...mail }); } };
    return app.fetch(request, { ...env, MAIL_SENDER }, ctx);
  },
  queue: (batch, env, ctx) => app.queue(batch, env, ctx),
};
