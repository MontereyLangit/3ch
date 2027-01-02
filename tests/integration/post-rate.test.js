import { postingLogin } from './support/posting.js';
import { describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { useWorker } from './support/harness.js';

describe('Wrangler: BBS_FR_LEVEL の無い板は規制モードで、Samba24 が返信を拒否する', () => {
  const worker = useWorker({ kind: 'production', main: 'auth-worker.mjs', vars: {
    AUTH_SECRET: 'local-integration-auth-secret-0123456789', TURNSTILE_SECRET_KEY: 'test',
    ADMIN_PASSWORD: 'local-integration-password' } });

  test('連続した返信を拒否し、dat に残さない', async () => {
    const { origin } = worker();
    const authorization = 'Basic ' + Buffer.from('admin:local-integration-password').toString('base64');
    const { ua, cookie } = await postingLogin(origin, '192.0.2.10');
    const post = (key, message, subject = '') => fetch(origin + '/test/bbs.cgi', {
      method: 'POST',
      headers: {'user-agent': ua, origin, cookie, referer: 'http://127.0.0.1:8787/', 'CF-Connecting-IP': '192.0.2.10'},
      body: new URLSearchParams({bbs: 'rentou', key, MESSAGE: message, FROM: '', mail: '', subject, time: '1', submit: '書き込む'})
    });
    const saved = await fetch(origin + '/admin/board?bbs=rentou', {
      method: 'POST',
      headers: {authorization, origin},
      body: new URLSearchParams({action: 'save', head: '', settings: 'BBS_TITLE=rentou\nBBS_SAMBA24=60'}),
      redirect: 'manual'
    });
    assert.equal(saved.status, 303);

    const guest = await fetch(origin + '/test/bbs.cgi', {
      method: 'POST',
      headers: { 'user-agent': ua, origin, referer: 'http://127.0.0.1:8787/', 'CF-Connecting-IP': '192.0.2.10' },
      body: new URLSearchParams({ bbs: 'rentou', MESSAGE: 'guest', subject: 'guest', time: '1', submit: '書き込む' })
    });
    assert.match(await guest.text(), /認証を確認してください/);
    assert.equal(guest.headers.get('x-threadkey'), null);
    const created = await post('', 'first message', 'rate title');
    assert.match(await created.text(), /書きこみました/);
    const key = created.headers.get('x-threadkey');
    assert.match(key, /^\d{10}$/);

    const rejected = await post(key, 'second message');
    assert.equal(rejected.status, 200);
    assert.equal(rejected.headers.get('x-resnum'), null);
    const html = await rejected.text();
    assert.match(html, /<!-- 2ch_X:error -->/);
    assert.match(html, /Samba24 で規制中です。\(あと \d+ 秒\)/);
    const enabled = await fetch(origin + '/admin/board?bbs=rentou', {
      method: 'POST', headers: { authorization, origin }, redirect: 'manual',
      body: new URLSearchParams({ action: 'save', head: '', settings: 'BBS_TITLE=rentou\nBBS_SAMBA24=60\nBBS_SMB48=60' })
    });
    assert.equal(enabled.status, 303);
    const limited = await post(key, 'third message');
    assert.match(await limited.text(), /もうちょっと落ち着いて書きこみしてください。\d+秒ぐらい。/);
    assert.equal(limited.headers.get('x-resnum'), null);
    const dat = new TextDecoder('shift_jis').decode(await (await fetch(origin + `/rentou/dat/${key}.dat`)).arrayBuffer());
    assert.equal(dat.split('\n').filter(Boolean).length, 1, '拒否した返信は dat に残らない');
  });
});
