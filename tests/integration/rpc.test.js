import { describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { useWorker } from './support/harness.js';

// 生成される RPC スタブ（docs/durable-object-stubs.md）が省略可能として宣言する引数を実際に省略し、
// DO 本体の既定値が実 workerd 上の RPC でも適用されることを確かめる。
describe('Wrangler: DO RPC の省略引数に本体の既定値が適用される', () => {
  const worker = useWorker({ kind: 'production', main: 'rpc-worker.mjs' });

  test('Thread・Board の省略引数', async () => {
    const { origin } = worker();
    const rpc = async (binding, name, method, ...args) => {
      const response = await fetch(origin, { method: 'POST', body: JSON.stringify({ binding, name, method, args }) });
      const body = await response.json();
      assert.equal(response.status, 200, `${binding}.${method}: ${body.error}`);
      return body.result;
    };
    const thread = (method, ...args) => rpc('THREAD_LEGACY_DO', 'rpc-board/1800000001', method, ...args);
    const board = (method, ...args) => rpc('BOARD_LEGACY_DO', 'rpc-board', method, ...args);

    // getDat(bbs = "", key = "0"): 省略時は旧ログ取り込み（bbs 指定時のみ）に入らず、空の dat を返す。
    assert.equal(await thread('getDat'), '');
    assert.equal(await thread('getDat', 'rbbs'), '');
    await thread('setDat', '1<>name<><>message<>title\n');
    assert.equal(await thread('getDat'), '1<>name<><>message<>title\n');
    assert.equal(await thread('getDat', 'rbbs', '1800000001'), '1<>name<><>message<>title\n');

    // addRes(datLine, logLine, posting = undefined): posting 省略は板更新なしのレス追加になる。連投規制も判定しない。
    assert.deepEqual(await thread('addRes', '2<>name<><>second<>', '0<>log'), { count: 2, swallowed: false, observed: [] });
    assert.match(await thread('getDat'), /\n2<>name<><>second<>\n$/);
    assert.equal(await thread('getLog'), '2<>log\n');

    // inspect(bbs = undefined, key = undefined): 省略時は R2 の旧ログを見に行かずに現在の状態を返す。
    const inspected = await thread('inspect');
    assert.equal(inspected.dat, await thread('getDat'));
    assert.equal(inspected.legacyLog, undefined);

    // updateThread(data, sage = undefined, maxThreads = undefined): sage 省略は age 扱いで先頭へ移動し、
    // maxThreads 省略は既定の上限（切り捨てなし）、-1 指定は末尾 1 件を落とす。
    await board('updateThread', { key: '1800000001', title: 'first', resNum: 1 });
    await board('updateThread', { key: '1800000002', title: 'second', resNum: 1 });
    assert.equal(await board('getSubject'), '1800000002.dat<>second (1)\n1800000001.dat<>first (1)\n');
    await board('updateThread', { key: '1800000001', resNum: 2 }, true);
    assert.equal(await board('getSubject'), '1800000002.dat<>second (1)\n1800000001.dat<>first (2)\n');
    await board('updateThread', { key: '1800000001', resNum: 3 });
    assert.equal(await board('getSubject'), '1800000001.dat<>first (3)\n1800000002.dat<>second (1)\n');
    await board('updateThread', { key: '1800000003', title: 'third', resNum: 1 }, false, -1);
    assert.equal(await board('getSubject'), '1800000003.dat<>third (1)\n1800000001.dat<>first (3)\n');
    assert.deepEqual(await board('getRemoved'), []);
  });
});

/** 投稿者情報の行。値を渡さない列は null にする */
const posterLog = values => ({
  res_no: 0, account_id: null, sessions_id: null, actor_id: null, ip: null, client_port: null, server_ip: null, server_port: null, asn: null,
  country: null, region: null, devices_id: null, user_agent: null, ...values,
});

// SQLite 形式の DO は、単体テスト（node:sqlite）では確かめられない実 workerd の制約（使える SQL・アラーム・RPC）をここで通す
describe('Wrangler: SQLite 形式の DO', () => {
  const worker = useWorker({ kind: 'production', main: 'rpc-worker.mjs' });
  const rpc = async (binding, name, method, ...args) => {
    const response = await fetch(worker().origin, { method: 'POST', body: JSON.stringify({ binding, name, method, args }) });
    return { status: response.status, ...(await response.json()) };
  };
  const ok = async (...args) => {
    const response = await rpc(...args);
    assert.equal(response.status, 200, `${args[0]}.${args[2]}: ${response.error}`);
    return response.result;
  };

  test('Thread DO は採番してレスと投稿者情報を保存し、期限切れの投稿者情報をアラームで消す', async () => {
    const thread = (method, ...args) => ok('THREAD_DO', 'news/1800000001', method, ...args);
    const now = Date.now();
    const post = { res_no: 0, name: '774', mail: '', date: '', id: 'ID:a', message: '本文', subject: null, created_at: now };
    const empty = { status: 'active', exists: 0 };
    const existing = { status: 'active', exists: 1 };
    assert.deepEqual(await thread('append', post, posterLog({ created_at: now, expires_at: now + 1e9 }), existing), { state: empty });
    const first = await thread(
      'append', { ...post, subject: '題名' }, posterLog({ account_id: 'a', created_at: 1, expires_at: 2 }), empty);
    assert.deepEqual(first, { resNo: 1, state: empty });
    assert.deepEqual(await thread('append', post, posterLog({ account_id: 'a', created_at: now, expires_at: now + 1e9 }), existing), { resNo: 2, state: existing });
    assert.deepEqual(await thread('getPosts'), [{ ...post, res_no: 1, subject: '題名' }, { ...post, res_no: 2 }]);

    // 過去の期限はすぐにアラームになる
    const deadline = Date.now() + 10_000;
    while ((await thread('getPosterLog', 1)).length > 0 && Date.now() < deadline) await new Promise(resolve => setTimeout(resolve, 50));
    assert.deepEqual(await thread('getPosterLog', 1), []);
    assert.equal((await thread('getPosterLogs', 'a')).length, 1);

    assert.equal(await thread('addPageViews', 3), 3);
    await thread('setStatus', 'stopped');
    assert.deepEqual(await thread('getMeta'), { pv_count: 3, status: 'stopped' });
    assert.equal((await rpc('THREAD_DO', 'news/1800000001', 'setStatus', 'unknown')).status, 500);
  });

  test('Board DO はフィードとスレ立て履歴を保存する', async () => {
    const board = (method, ...args) => ok('BOARD_DO', '__top_feed__', method, ...args);
    const post = resNo => ({
      board_id: 'news', thread_key: 1800000001, res_no: resNo, name: '774', mail: '', date: '', id: '', message: '本文',
      subject: resNo === 1 ? '題名' : null, pv: resNo === 1 ? 0 : null, ccu: resNo === 1 ? 0 : null, created_at: 1800000000000 + resNo,
    });
    await board('putFeedPosts', [1, 2, 3, 4, 5].map(post));
    assert.deepEqual(await board('getFeed', 10, 0), [1, 3, 4, 5].map(post));
    assert.deepEqual((await board('getNewPosts', 1)).map(row => [row.res_no, row.thread_subject]), [[5, '題名']]);
    await board('addThreadTatesugi', { asn: 64500, region: '13', device: null, created_at: 1 });
    assert.deepEqual(await board('findThreadTatesugi', 8, 64500, '27'), { by_isp_range: 0, by_asn: 1, by_region: 0, by_device: 0 });

    // スレッド一覧は受け取るまで threads が無く、版が変わった後の読み込み結果は受け取らない
    const thread = {
      board_id: 'news', thread_key: 1800000001, subject: '題名', creater_id: null, resnum: 1, pv: 0, ccu: 0, status: 'active', last_posted_at: 1800000000000,
    };
    assert.deepEqual(await board('getThreads'), { revision: 0 });
    await board('putThread', thread);
    await board('cacheThreads', [], 0);
    assert.deepEqual(await board('getThreads'), { revision: 1 });
    await board('cacheThreads', [thread], 1);
    assert.deepEqual(await board('getThreads'), { threads: [thread], revision: 1 });
    await board('putThread', { ...thread, thread_key: 1800000002 });
    assert.deepEqual(await board('getThreads'), { revision: 2 });
  });

  test('Account DO は専ブラトークンを一度だけ紐づけ、セッションと一緒に失効させる', async () => {
    const account = (method, ...args) => ok('ACCOUNT_DO', 'account-1', method, ...args);
    const now = Date.now();
    const token = { id: 't1', accounts_id: 'a', user_agent: null, scope: 'post', created_at: now, expires_at: now + 1e9, bound_at: null, revoked_at: null };
    const session = {
      id: 's1', accounts_id: 'a', client_tokens_id: 't1', type: 'client', user_agent: 'Jane', is_disabled: 0, last_posted: null,
      created_at: now + 1, expires_at: now + 1e9, revoked_at: null,
    };
    await account('issueClientToken', token, 'token-hash', 5);
    assert.equal(await account('bindClientToken', session, 'session-hash', 5, 2), true);
    assert.equal(await account('bindClientToken', { ...session, id: 's2' }, 'session-hash-2', 5, 2), false);
    assert.deepEqual(await account('findSession', 'session-hash'), [session]);
    assert.equal(await account('revokeSession', 's1', now + 2), true);
    assert.equal((await account('findClientToken', 'token-hash'))[0].revoked_at, now + 2);
  });
});
