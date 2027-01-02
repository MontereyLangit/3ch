// 専ブラに近い HTTP クライアント。fetch は Sec-Fetch-* などブラウザのヘッダを足すので使わない
import { Buffer } from 'node:buffer';
import http from 'node:http';
import https from 'node:https';
import { gunzipSync } from 'node:zlib';

/**
 * リダイレクトを追わずに1回だけ要求する
 * @param {URL} url
 * @param {{ method?: string, headers: Record<string, string>, body?: string, timeout?: number }} options
 * @returns {Promise<{ status: number, headers: import('node:http').IncomingHttpHeaders, body: Uint8Array }>}
 */
export function send(url, { method = 'GET', headers, body, timeout = 15_000 }) {
  return new Promise((resolve, reject) => {
    const request = (url.protocol === 'https:' ? https : http).request(url, {
      method, agent: false, timeout,
      headers: { ...headers, ...(body === undefined ? {} : { 'Content-Length': String(Buffer.byteLength(body)) }) },
    }, response => {
      const chunks = [];
      response.on('data', chunk => chunks.push(chunk));
      response.on('error', reject);
      response.on('end', () => {
        try {
          const raw = Buffer.concat(chunks);
          const gzip = response.headers['content-encoding'] === 'gzip' && raw.length > 0;
          resolve({ status: response.statusCode, headers: response.headers, body: new Uint8Array(gzip ? gunzipSync(raw) : raw) });
        } catch (error) {
          reject(error);
        }
      });
    });
    request.on('timeout', () => request.destroy(new Error(`${timeout}ms 以内に応答がありません: ${method} ${url}`)));
    request.on('error', reject);
    request.end(body);
  });
}

/** 接続先1つ分の Cookie */
export class CookieJar {
  #values = new Map();
  /** 保存しなかった Cookie の名前 @type {Set<string>} */
  rejected = new Set();

  /** @param {{ dropsSecure?: boolean }} [options] */
  constructor({ dropsSecure = false } = {}) {
    this.dropsSecure = dropsSecure;
  }

  /**
   * Set-Cookie を保存する。HTTP で受け取った Secure 付きの Cookie は、どの専ブラでも保存しない
   * @param {string[]} lines
   * @param {URL} url
   */
  store(lines, url) {
    for (const line of lines) {
      const [pair, ...attributes] = line.split(';').map(part => part.trim());
      const at = pair.indexOf('=');
      const name = pair.slice(0, at);
      const value = pair.slice(at + 1);
      const maxAge = /^max-age=(-?\d+)$/i.exec(attributes.find(item => /^max-age=/i.test(item)) ?? '')?.[1];
      const secure = attributes.some(item => /^secure$/i.test(item));
      if (secure && (this.dropsSecure || url.protocol !== 'https:')) this.rejected.add(name);
      else if (value === '' || (maxAge !== undefined && Number(maxAge) <= 0)) this.#values.delete(name);
      else this.#values.set(name, value);
    }
  }

  get size() {
    return this.#values.size;
  }

  /** Cookie ヘッダの値 */
  toString() {
    return [...this.#values].map(([name, value]) => `${name}=${value}`).join('; ');
  }
}
