// 連合を、外部サーバだけを差し替えて実 workerd で動かすテスト専用 Worker（tests/integration/federation.test.js）。
// https://remote.example/ への GET には登録した文書を返し、POST は記録する。それ以外は本番ビルドをそのまま使う。
import app from '../../../dist/index.js';

export {
  AccountV2DurableObject, BoardV2DurableObject, ThreadV2DurableObject,
} from '../../../dist/index.js';

const documents = new Map();
const deliveries = [];
const mails = [];
const original = globalThis.fetch;

globalThis.fetch = async (input, init) => {
  const url = new URL(typeof input === 'string' ? input : input.url);
  if (url.href === 'https://challenges.cloudflare.com/turnstile/v0/siteverify') return Response.json({ success: true, hostname: '127.0.0.1' });
  if (url.hostname !== 'remote.example') return original(input, init);
  if (init.method === 'POST') {
    deliveries.push({ url: url.href, headers: init.headers, body: init.body });
    return new Response(null, { status: 202 });
  }
  const document = documents.get(url.href);
  return document === undefined ? new Response(null, { status: 404 }) : Response.json(document);
};

export default {
  async fetch(request, env, ctx) {
    const { pathname } = new URL(request.url);
    if (pathname === '/__test/documents') {
      for (const [url, document] of Object.entries(await request.json())) documents.set(url, document);
      return Response.json({});
    }
    if (pathname === '/__test/deliveries') return Response.json(deliveries);
    if (pathname === '/__test/mails') return Response.json(mails);
    const MAIL_SENDER = { send: async mail => { mails.push({ ...mail }); } };
    return app.fetch(request, { ...env, MAIL_SENDER }, ctx);
  },
  queue: (batch, env, ctx) => app.queue(batch, env, ctx),
};
