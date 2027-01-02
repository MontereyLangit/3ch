import { describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { useWorker } from './support/harness.js';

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
    const post = { res_no: 0, name: '774', mail: '', date: '', id: 'ID:a', message: '本文', subject: null, created_at: now, object_id: null, is_revised: 0 };
    const state = lastResNo => ({ status: 'active', last_res_no: lastResNo });
    assert.deepEqual(await thread('append', post, posterLog({ created_at: now, expires_at: now + 1e9 }), state(1)), { stored: false, state: state(0) });
    const first = await thread(
      'append', { ...post, subject: '題名' }, posterLog({ account_id: 'a', created_at: 1, expires_at: 2 }), state(0));
    assert.deepEqual(first, { resNo: 1, stored: false, state: state(0) });
    assert.deepEqual(await thread('append', post, posterLog({ account_id: 'a', created_at: now, expires_at: now + 1e9 }), state(1)), { resNo: 2, stored: false, state: state(1) });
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

    // 取り込みは同じ移動元の再実行だけを見分ける
    const target = (method, ...args) => ok('THREAD_DO', 'news/1800000002', method, ...args);
    const moved = [{ ...post, res_no: 1, subject: '題名' }];
    assert.equal(await target('importPosts', 'news/1800000001', moved, []), true);
    assert.equal(await target('importPosts', 'news/1800000001', moved, []), true);
    assert.equal(await target('importPosts', 'news/1800000003', moved, []), false);
    assert.deepEqual(await target('getPosts'), moved);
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
    assert.deepEqual(await board('listThreadTatesugi', 8), [{ asn: 64500, region: '13', device: null, created_at: 1 }]);
    await board('addPostRateRecord', { asn: 64500, region: '13', device: 'dev', created_at: 1 }, 0);
    await board('addPostRateRecord', { asn: null, region: null, device: null, created_at: 3 }, 1);
    assert.deepEqual(await board('listPostRateRecords', 0), [{ asn: null, region: null, device: null, created_at: 3 }]);

    // 投稿枠は、先に確保されて解放されていないものだけを返す
    const poster = name => ({ name, created_at: 1 });
    const first = await board('reservePost', poster('a'));
    const second = await board('reservePost', poster('b'));
    assert.deepEqual([first.earlier, second.earlier], [[], [poster('a')]]);
    await board('releasePost', first.id);
    assert.deepEqual((await board('reservePost', poster('c'))).earlier, [poster('b')]);

    // スレッド一覧は受け取るまで threads が無く、版が変わった後の読み込み結果は受け取らない
    const thread = {
      board_id: 'news', thread_key: 1800000001, subject: '題名', creater_id: null, resnum: 1, pv: 0, ccu: 0, status: 'active', last_posted_at: 1800000000000,
    };
    const cached = async () => {
      const { changedAt, ...rest } = await board('getThreads');
      assert.ok(changedAt > 0 && changedAt <= Date.now());
      return rest;
    };
    assert.deepEqual(await cached(), { revision: 0 });
    await board('putThread', thread);
    await board('cacheThreads', [], 0);
    assert.deepEqual(await cached(), { revision: 1 });
    await board('cacheThreads', [thread], 1);
    assert.deepEqual(await cached(), { threads: [thread], revision: 1 });
    await board('putThread', { ...thread, thread_key: 1800000002 });
    assert.deepEqual(await cached(), { revision: 2 });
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
    assert.deepEqual(await account('bindClientToken', session, 'session-hash', 5, 2), []);
    assert.equal(await account('bindClientToken', { ...session, id: 's2' }, 'session-hash-2', 5, 2), null);
    assert.deepEqual(await account('findSession', 'session-hash'), [session]);
    assert.equal(await account('revokeSession', 's1', now + 2), true);
    assert.equal((await account('findClientToken', 'token-hash'))[0].revoked_at, now + 2);

    // 上限を超えて失効したセッションのIDを返し、延長と一括の失効は有効なセッションだけに及ぶ
    const web = id => ({ ...session, id, client_tokens_id: null, type: 'web', user_agent: 'UA', created_at: now + 3 });
    assert.deepEqual(await account('issueSession', web('w1'), 'web-hash-1', 5, 1), []);
    assert.deepEqual(await account('issueSession', web('w2'), 'web-hash-2', 5, 1), ['w1']);
    // 置き換え元は上限に数えず、上限を超えたものとしても返さない
    assert.deepEqual(await account('issueSession', web('w3'), 'web-hash-3', 5, 1, 'w2'), []);
    assert.equal(await account('renewSession', 'w1', now + 4, now + 2e9), false);
    assert.equal(await account('renewSession', 'w3', now + 4, now + 2e9), true);
    assert.deepEqual(await account('revokeSessions', now + 5), ['w3']);
  });
});
