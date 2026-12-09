// Vitest の setupFiles。Worker の外向き fetch は Node の globalThis.fetch に渡るため、
// ここで包んでループバック以外への通信を全 Worker 共通で拒否する
const loopback = new Set(['127.0.0.1', 'localhost', '[::1]']);

/** 拒否した URL（検証用） */
export const deniedRequests = [];

const original = globalThis.fetch;
globalThis.fetch = (input, init) => {
  const url = new URL(input instanceof Request ? input.url : String(input));
  if (!loopback.has(url.hostname)) {
    deniedRequests.push(url.href);
    return Promise.reject(new Error(`外部への通信は禁止されています: ${url.origin}`));
  }
  return original(input, init);
};
