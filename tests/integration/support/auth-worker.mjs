// 認証の API を、外部サービスだけを差し替えて実 workerd で動かすテスト専用 Worker（tests/integration/auth.test.js）。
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
    if (new URL(request.url).pathname === '/__test/mails') return Response.json(mails);
    const MAIL_SENDER = { send: async mail => { mails.push({ ...mail }); } };
    return app.fetch(request, { ...env, MAIL_SENDER }, ctx);
  },
};
