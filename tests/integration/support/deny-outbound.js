// Vitest の setupFiles。Worker の外向き fetch は Node の globalThis.fetch に渡るため、
// ここで包んでループバック以外への通信を全 Worker 共通で拒否する。
// リダイレクトの追従は Node に任せず、ここで 1 件ずつ宛先を確かめてから追う
const loopback = new Set(['127.0.0.1', 'localhost', '[::1]']);
const redirectStatuses = new Set([301, 302, 303, 307, 308]);
/** fetch 仕様のリダイレクト回数の上限 */
const maxRedirects = 20;
/** リクエストの本文を表すヘッダー（本文を落とすリダイレクトで一緒に落とす。fetch 仕様） */
const requestBodyHeaders = ['content-encoding', 'content-language', 'content-location', 'content-type', 'content-length'];
/** 別オリジンへのリダイレクトで落とすヘッダー（Node の fetch と同じ） */
const crossOriginHeaders = ['authorization', 'proxy-authorization', 'cookie', 'host'];

/** 拒否した URL（検証用） */
export const deniedRequests = [];

const original = globalThis.fetch;

/** ループバック以外なら記録して拒否の例外を投げる */
const assertLoopback = (url) => {
  if (!loopback.has(url.hostname)) {
    deniedRequests.push(url.href);
    throw new Error(`外部への通信は禁止されています: ${url.origin}`);
  }
};

/** 追従するリダイレクトを手で追い、宛先ごとに assertLoopback を通す */
const followRedirects = async (request) => {
  let url = new URL(request.url);
  let method = request.method;
  // 本文の種類から決まる Content-Type も含めて Request が正規化したヘッダーを使う
  const headers = new Headers(request.headers);
  // 307・308 で送り直すため、本文は先に読み切っておく（fetch 仕様ではストリームの本文は送り直さない）
  let body = request.body === null ? null : await request.arrayBuffer();
  for (let count = 0; ; count++) {
    const response = await original(url, { method, headers, body, redirect: 'manual', signal: request.signal });
    const location = response.headers.get('location');
    if (!redirectStatuses.has(response.status) || location === null) {
      return response;
    }
    await response.body?.cancel();
    if (count >= maxRedirects) {
      throw new TypeError(`リダイレクトが多すぎます: ${url.href}`);
    }
    const next = new URL(location, url);
    assertLoopback(next);
    if (response.status === 303 ? method !== 'HEAD' : (response.status === 301 || response.status === 302) && method === 'POST') {
      method = 'GET';
      body = null;
      for (const name of requestBodyHeaders) headers.delete(name);
    }
    // 別オリジンへは Node（undici）と同じく資格情報のヘッダーを落とす
    if (next.origin !== url.origin) {
      for (const name of crossOriginHeaders) headers.delete(name);
    }
    url = next;
  }
};

globalThis.fetch = async (input, init) => {
  const isRequest = input instanceof Request;
  const url = new URL(isRequest ? input.url : String(input));
  assertLoopback(url);
  // manual・error では Node はリダイレクトを追わないので、そのまま渡す
  if ((init?.redirect ?? (isRequest ? input.redirect : 'follow')) !== 'follow') {
    return original(input, init);
  }
  return followRedirects(new Request(input, init));
};
