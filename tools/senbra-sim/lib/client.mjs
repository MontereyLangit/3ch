import { CookieJar, send } from './http.mjs';
import { judgePost, mergeDat, parseDat, parseMenu, parseSettings, parseSubject } from './protocol.mjs';
import { decode, encode, percentEncode } from './sjis.mjs';

/** 1つの専ブラとして掲示板と通信する */
export class SenbraClient {
  #dats = new Map();
  #subjects = new Map();

  /**
   * @param {import('./profiles.mjs').Profile} profile
   * @param {{ baseUrl: string, headers?: Record<string, string>, refererOrigin?: string }} options
   *   headers は全要求に足すヘッダ、refererOrigin は接続先と違う Referer を送るときのオリジン
   */
  constructor(profile, { baseUrl, headers = {}, refererOrigin }) {
    const base = new URL(baseUrl);
    if (profile.forceHttp) base.protocol = 'http:';
    this.profile = profile;
    this.origin = base.origin;
    this.refererOrigin = refererOrigin ?? this.origin;
    this.headers = headers;
    this.cookies = new CookieJar({ dropsSecure: profile.dropsSecureCookie });
  }

  /**
   * UA と Cookie を付けて要求し、応答をそのまま返す
   * @param {string} path
   * @param {{ method?: string, headers?: Record<string, string>, body?: string }} [options]
   */
  async request(path, { headers = {}, ...options } = {}) {
    const url = new URL(path, this.origin);
    const cookie = String(this.cookies);
    const response = await send(url, {
      ...options,
      headers: {
        Host: url.host, 'User-Agent': this.profile.userAgent, Connection: 'close',
        ...(cookie ? { Cookie: cookie } : {}), ...headers, ...this.headers,
      },
    });
    this.cookies.store(response.headers['set-cookie'] ?? [], url);
    return response;
  }

  /** 全文を取得する。成功しなければ例外にする */
  async #text(path) {
    const response = await this.request(path, { headers: { 'Accept-Encoding': 'gzip' } });
    if (response.status !== 200) {
      const location = response.headers.location ? `（転送先 ${response.headers.location}）` : '';
      throw new Error(`GET ${path} が ${response.status} を返しました${location}`);
    }
    return { ...response, text: decode(response.body) };
  }

  async menu() {
    return parseMenu((await this.#text('/bbsmenu.html')).text);
  }

  /** @param {string} board */
  async settings(board) {
    return parseSettings((await this.#text(`/${board}/SETTING.TXT`)).text);
  }

  /**
   * スレ一覧を読む。2回目以降は前回の Last-Modified を付け、304 なら前回の一覧を使う
   * @param {string} board
   */
  async subject(board) {
    const cached = this.#subjects.get(board);
    const path = `/${board}/subject.txt`;
    const response = await this.request(path, {
      headers: { 'Accept-Encoding': 'gzip', ...(cached?.modified ? { 'If-Modified-Since': cached.modified } : {}) },
    });
    if (response.status === 304 && cached) return { ...cached.result, status: 304 };
    if (response.status !== 200) throw new Error(`GET ${path} が ${response.status} を返しました`);
    const text = decode(response.body);
    const result = { ...parseSubject(text), text };
    this.#subjects.set(board, { result, modified: response.headers['last-modified'] });
    return { ...result, status: 200 };
  }

  /**
   * dat を読む。手元にあれば差分だけを取得し、ずれていれば全文を取り直す
   * @param {string} board
   * @param {string} key
   */
  async dat(board, key) {
    const path = `/${board}/dat/${key}.dat`;
    const cached = this.#dats.get(path);
    if (cached) {
      const headers = {
        Range: `bytes=${cached.bytes.length - 1}-`, ...(cached.modified ? { 'If-Modified-Since': cached.modified } : {}),
      };
      const response = await this.request(path, { headers });
      const merged = mergeDat(cached.bytes, response);
      if (merged.kind !== 'refetch') {
        return this.#keep(path, merged.bytes, response.headers['last-modified'] ?? cached.modified, merged.kind, response.status);
      }
    }
    const response = await this.#text(path);
    return this.#keep(path, response.body, response.headers['last-modified'], cached ? 'refetched' : 'full', response.status);
  }

  #keep(path, bytes, modified, kind, status) {
    this.#dats.set(path, { bytes, modified });
    const text = decode(bytes);
    return { kind, status, bytes, text, ...parseDat(text) };
  }

  /**
   * 指定した位置から dat を要求し、応答をそのまま返す
   * @param {string} board
   * @param {string} key
   * @param {string} range
   */
  datRange(board, key, range) {
    return this.request(`/${board}/dat/${key}.dat`, { headers: { Range: range } });
  }

  /**
   * 書き込む。確認画面が出たら、受け取った Cookie と hidden の項目を付けて1回だけ再送する
   * @param {{ board: string, key?: string, subject?: string, name?: string, mail?: string, message: string }} post
   */
  async post({ board, key, subject = '', name = '', mail = '', message }) {
    const { profile } = this;
    const fields = {
      bbs: board, key: key ?? '', subject, FROM: name, mail, MESSAGE: message.replace(/\r?\n/g, '\r\n'),
      submit: key ? '書き込む' : '新規スレッド作成', time: String(Math.floor(Date.now() / 1000)),
    };
    const value = text => percentEncode(encode(text, profile));
    const pairs = (key ? profile.replyFields : profile.threadFields).map(field => `${field}=${value(fields[field])}`);
    const referer = this.refererOrigin + (key && profile.referer === 'thread' ? `/test/read.cgi/${board}/${key}/` : `/${board}/`);
    const submit = async extra => {
      const response = await this.request(profile.postPath ?? '/test/bbs.cgi', {
        method: 'POST', body: [...pairs, ...extra].join('&'),
        headers: { 'Content-Type': 'application/x-www-form-urlencoded', Referer: referer, ...profile.postHeaders },
      });
      return { ...judgePost(decode(response.body)), status: response.status };
    };
    const first = await submit([]);
    if (first.kind !== 'confirm') return { ...first, confirmed: false };
    const known = new Set(Object.keys(fields).map(field => field.toLowerCase()));
    const extra = Object.entries(first.hidden).filter(([field]) => !known.has(field.toLowerCase()))
      .map(([field, text]) => `${value(field)}=${value(text)}`);
    return { ...await submit(extra), confirmed: true };
  }
}
