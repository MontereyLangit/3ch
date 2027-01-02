// BBSMENU・subject.txt・dat・bbs.cgi の応答の読み取り。通信はしない

/**
 * 数値文字参照と基本の実体参照を文字に戻す
 * @param {string} text
 */
export const unescapeHtml = text => text
  .replace(/&#(\d+);/g, (all, code) => Number(code) <= 0x10ffff ? String.fromCodePoint(Number(code)) : all)
  .replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&amp;/g, '&');

/**
 * BBSMENU の <B>カテゴリ</B> と <A HREF=板のURL>板名</A> を読む。属性の引用符と大文字・小文字は問わない
 * @param {string} html
 * @returns {{ category: string, boards: { url: string, id: string, title: string }[] }[]}
 */
export function parseMenu(html) {
  const categories = [];
  for (const [, heading, url, title] of html.matchAll(/<b>([^<]+)<\/b>|<a\s[^>]*?href=["']?([^"'\s>]+)["']?[^>]*>([^<]+)<\/a>/gi)) {
    if (heading !== undefined) categories.push({ category: unescapeHtml(heading), boards: [] });
    else {
      const id = /^https?:\/\/[^/]+\/([A-Za-z0-9_]+)\/$/.exec(url)?.[1];
      if (id && categories.length > 0) categories.at(-1).boards.push({ url, id, title: unescapeHtml(title) });
    }
  }
  return categories.filter(({ boards }) => boards.length > 0);
}

/**
 * subject.txt を読む。壊れた行は broken に入れる
 * @param {string} text
 */
export function parseSubject(text) {
  const threads = [];
  const broken = [];
  for (const line of text.split('\n').filter(Boolean)) {
    const match = /^(\d+)\.dat<>(.*?)\s*\((\d+)\)$/.exec(line);
    if (match) threads.push({ key: match[1], title: unescapeHtml(match[2]), count: Number(match[3]) });
    else broken.push(line);
  }
  return { threads, broken };
}

/**
 * dat を読む。項目が5つでない行と、改行で終わらない dat は broken に入れる
 * @param {string} text
 */
export function parseDat(text) {
  const lines = text.split('\n');
  const broken = lines.at(-1) === '' ? [] : ['末尾に改行がありません'];
  if (lines.at(-1) === '') lines.pop();
  const posts = lines.map((line, index) => {
    const fields = line.split('<>');
    if (fields.length !== 5) broken.push(`${index + 1}行目の項目数が${fields.length}です`);
    const [name = '', mail = '', date = '', message = '', title = ''] = fields;
    return { number: index + 1, name, mail, date, message, title };
  });
  return { posts, broken };
}

/**
 * レス本文を、改行と文字参照を戻した文字列にする
 * @param {string} message
 */
export const messageText = message => unescapeHtml(message.replace(/ ?<br\s*\/?> ?/gi, '\n').replace(/<[^>]*>/g, '')).trim();

/** @param {string} text */
export const parseSettings = text => Object.fromEntries(text.split(/\r?\n/).filter(line => line.includes('='))
  .map(line => [line.slice(0, line.indexOf('=')), line.slice(line.indexOf('=') + 1)]));

/**
 * bbs.cgi の応答を判定する。題名と 2ch_X のコメントを手掛かりにし、HTTP のステータスには頼らない
 * @param {string} html
 * @returns {{ kind: 'posted' | 'confirm' | 'error' | 'unknown', message: string, hidden: Record<string, string> }}
 */
export function judgePost(html) {
  const title = /<title>([^<]*)<\/title>/i.exec(html)?.[1].trim() ?? '';
  const tag = /2ch_X:([^-]*)-->/i.exec(html)?.[1].trim() ?? '';
  const hidden = {};
  for (const [input] of html.matchAll(/<input\s[^>]*>/gi)) {
    const attribute = name => unescapeHtml(new RegExp(`\\s${name}=(?:"([^"]*)"|'([^']*)'|([^\\s>]*))`, 'i').exec(input)?.slice(1).find(v => v !== undefined) ?? '');
    if (attribute('type').toLowerCase() === 'hidden' && attribute('name')) hidden[attribute('name')] = attribute('value');
  }
  const body = (/<b[^>]*>([\s\S]*?)<\/b>/i.exec(html)?.[1] ?? html).replace(/<br\s*\/?>/gi, ' ').replace(/<[^>]*>/g, '').trim();
  const kind = tag === 'error' || /ＥＲＲＯＲ|ERROR/i.test(title) ? 'error'
    : tag === 'cookie' || tag === 'check' || title.includes('書き込み確認') ? 'confirm'
      : tag === 'true' || title.includes('書きこみました') ? 'posted' : 'unknown';
  return { kind, message: unescapeHtml(body).slice(0, 300), hidden };
}

/**
 * dat の差分取得の結果を、手元の dat に反映する
 *
 * 1バイト重ねて要求し、先頭が改行なら続きとみなす。改行でなければ、削除などで手元とずれている
 * @param {Uint8Array} cached
 * @param {{ status: number, body: Uint8Array }} response
 * @returns {{ kind: 'unchanged' | 'appended' | 'replaced' | 'refetch', bytes: Uint8Array }}
 */
export function mergeDat(cached, { status, body }) {
  if (status === 304) return { kind: 'unchanged', bytes: cached };
  if (status === 200) return { kind: 'replaced', bytes: body };
  if (status !== 206 || body[0] !== 0x0a) return { kind: 'refetch', bytes: cached };
  if (body.length === 1) return { kind: 'unchanged', bytes: cached };
  const bytes = new Uint8Array(cached.length + body.length - 1);
  bytes.set(cached);
  bytes.set(body.subarray(1), cached.length);
  return { kind: 'appended', bytes };
}
