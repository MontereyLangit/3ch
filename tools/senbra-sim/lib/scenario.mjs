import { Buffer } from 'node:buffer';
import { setTimeout as delay } from 'node:timers/promises';
import { messageText } from './protocol.mjs';

/** @typedef {{ name: string, status: 'pass' | 'fail' | 'warn' | 'skip', detail: string }} Check */

/** 検査を順に実行する。前提の検査が失敗したら、残りは実行しない */
class Report {
  /** @type {Check[]} */
  checks = [];

  /**
   * @template T
   * @param {string} name
   * @param {() => Promise<{ detail?: string, warn?: boolean, value?: T }>} run 失敗は例外で表す
   * @returns {Promise<T | undefined>}
   */
  async check(name, run) {
    try {
      const { detail = '', warn = false, value } = await run();
      this.checks.push({ name, status: warn ? 'warn' : 'pass', detail });
      return value;
    } catch (error) {
      this.checks.push({ name, status: 'fail', detail: error instanceof Error ? error.message : String(error) });
      return undefined;
    }
  }

  skip(name, detail) {
    this.checks.push({ name, status: 'skip', detail });
  }
}

function expect(condition, message) {
  if (!condition) throw new Error(message);
}

const clean = text => expect(!text.includes('\uFFFD'), 'Shift_JIS として読めない文字があります');

/**
 * 読み取りの互換性を確かめる。掲示板には書き込まない
 * @param {import('./client.mjs').SenbraClient} client
 * @param {{ board: string, key?: string }} target key を省くと、一覧の先頭のスレを読む
 */
export async function checkRead(client, { board, key }) {
  const report = new Report();
  await report.check('BBSMENU', async () => {
    const menu = await client.menu();
    const boards = menu.flatMap(category => category.boards);
    const listed = boards.some(({ id }) => id === board);
    return { detail: `${menu.length}カテゴリ ${boards.length}板${listed ? '' : `。/${board}/ は載っていません`}`, warn: !listed };
  });
  await report.check('SETTING.TXT', async () => {
    const settings = await client.settings(board);
    expect(settings.BBS_TITLE !== undefined, 'BBS_TITLE がありません');
    clean(settings.BBS_TITLE);
    return { detail: settings.BBS_TITLE };
  });
  const threads = await report.check('subject.txt', async () => {
    const { threads: found, broken, text } = await client.subject(board);
    expect(broken.length === 0, `読めない行があります: ${broken[0]}`);
    clean(text);
    return { detail: `${found.length}スレ`, value: found };
  });
  const thread = key ? { key, count: threads?.find(item => item.key === key)?.count ?? 0 } : threads?.[0];
  if (!thread) {
    report.skip('dat', '読めるスレがありません');
    return report.checks;
  }
  const dat = await report.check('dat の全文', async () => {
    const found = await client.dat(board, thread.key);
    expect(found.broken.length === 0, found.broken.join('、'));
    clean(found.text);
    expect(found.posts[0]?.title, '1行目にスレタイトルがありません');
    expect(found.posts.length >= thread.count, `subject.txt は${thread.count}レス、dat は${found.posts.length}レスです`);
    return { detail: `${found.posts.length}レス ${found.bytes.length}バイト`, value: found };
  });
  if (!dat) return report.checks;
  await report.check('dat の更新確認', async () => {
    const again = await client.dat(board, thread.key);
    expect(['unchanged', 'appended'].includes(again.kind), `差分で取得できず ${again.kind} になりました（HTTP ${again.status}）`);
    return { detail: `HTTP ${again.status}`, warn: again.kind === 'unchanged' && again.status !== 304 };
  });
  await report.check('dat の Range', async () => {
    const part = await client.datRange(board, thread.key, `bytes=${dat.bytes.length - 1}-`);
    expect(part.status === 206 && part.body[0] === 0x0a, `末尾の改行から 206 で返りません（HTTP ${part.status}）`);
    const beyond = await client.datRange(board, thread.key, `bytes=${dat.bytes.length + 1_000_000}-`);
    expect(beyond.status === 416, `範囲外が 416 になりません（HTTP ${beyond.status}）`);
    return { detail: '206 / 416' };
  });
  return report.checks;
}

/**
 * スレを立てて返信し、書き込んだ内容を読み戻す。掲示板に実際に書き込む
 * @param {import('./client.mjs').SenbraClient} client
 * @param {{ board: string, title: string, mail?: string, interval?: number }} target interval は書き込みの間隔（ミリ秒）。
 *   Last-Modified は秒単位なので、1秒未満にすると直前の書き込みと区別できないことがある
 */
export async function checkWrite(client, { board, title, mail = '', interval = 1100 }) {
  const report = new Report();
  const post = async fields => {
    const result = await client.post({ board, mail, ...fields });
    const lost = [...client.cookies.rejected];
    const hint = lost.length > 0 ? `（保存できなかった Cookie: ${lost.join(', ')}）` : '';
    expect(result.kind === 'posted', `${result.kind}: ${result.message}${hint}`);
    await delay(interval);
    return result;
  };
  const key = await report.check('スレ立て', async () => {
    const { confirmed } = await post({ subject: title, message: 'senbra-sim: スレ立て' });
    const { threads } = await client.subject(board);
    const found = threads.find(thread => thread.title.startsWith(title));
    expect(found, '立てたスレが subject.txt にありません');
    return { detail: `key=${found.key}${confirmed ? '（確認画面を経由）' : ''}`, value: found.key };
  });
  if (!key) {
    report.skip('返信', 'スレを立てられませんでした');
    return { checks: report.checks, key };
  }
  const before = await report.check('立てたスレの dat', async () => {
    const dat = await client.dat(board, key);
    expect(dat.posts.length === 1 && dat.broken.length === 0, `${dat.posts.length}レス ${dat.broken.join('、')}`);
    return { value: dat };
  });
  if (!before) return { checks: report.checks, key };

  // 2バイト目が 5C・7C の文字、IBM 拡張文字（FA〜FC）、Shift_JIS に無い文字、異体字セレクタ、アンカーを書く
  const samples = [
    ['返信と Shift_JIS', '>>1\n表示能力ソ十 ―ポ①～\n<b>&</b>'],
    ['IBM 拡張文字', '髙橋と山﨑'],
    ['絵文字', '😅です 👨‍👩‍👧です'],
    ['異体字セレクタ', '🕳️です。続き'],
  ];
  for (const [name, message] of samples) {
    await report.check(name, async () => {
      const count = (await client.dat(board, key)).posts.length;
      const { confirmed } = await post({ key, message });
      expect(!confirmed, 'Cookie を保存した後も確認画面が出ます');
      const dat = await client.dat(board, key);
      expect(dat.kind === 'appended', `差分で取得できず ${dat.kind} になりました（HTTP ${dat.status}）`);
      expect(dat.broken.length === 0, dat.broken.join('、'));
      expect(dat.posts.length === count + 1, `${count}レスから${dat.posts.length}レスになりました`);
      const strip = text => text.replace(/[\uFE0E\uFE0F]/g, '');
      const actual = messageText(dat.posts.at(-1).message);
      expect(strip(actual) === strip(message), `本文が変わりました: ${JSON.stringify(actual)}`);
      return { detail: `${dat.posts.length}レス目` };
    });
  }
  await report.check('差分と全文の一致', async () => {
    const mine = await client.dat(board, key);
    const full = await client.datRange(board, key, 'bytes=0-');
    expect(Buffer.compare(Buffer.from(mine.bytes), Buffer.from(full.body)) === 0, '差分をつないだ dat が全文と違います');
    const { threads } = await client.subject(board);
    const listed = threads.find(thread => thread.key === key)?.count;
    expect(listed === mine.posts.length, `subject.txt は${listed}レス、dat は${mine.posts.length}レスです`);
    return { detail: `${mine.bytes.length}バイト` };
  });
  await report.check('エラーの判定', async () => {
    const result = await client.post({ board, key, mail, message: '' });
    expect(result.kind === 'error', `本文なしの書き込みが ${result.kind} になりました`);
    return { detail: result.message };
  });
  return { checks: report.checks, key };
}

/** @param {Check[]} checks */
export const summarize = checks => Object.fromEntries(['pass', 'warn', 'fail', 'skip']
  .map(status => [status, checks.filter(check => check.status === status).length]));
