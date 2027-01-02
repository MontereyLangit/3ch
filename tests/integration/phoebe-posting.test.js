import assert from 'node:assert/strict';
import { setTimeout as delay } from 'node:timers/promises';
import { describe, test } from 'vitest';
import { browser, device } from './support/browser.js';
import { useWorker } from './support/harness.js';

describe('Wrangler: PHOEBE と bbs.cgi の統合', () => {
  const worker = useWorker({
    kind: 'production', main: 'phoebe-posting-worker.mjs',
    vars: {
      ADMIN_PASSWORD: 'local-integration-password', AUTH_SECRET: 'local-integration-auth-secret-0123456789',
      TURNSTILE_SECRET_KEY: 'test', TURNSTILE_SITE_KEY: 'site-key', MISSKEY_HOSTS: 'misskey.example', salt: '',
    },
  });
  const open = (address, agent) => browser(worker().origin, address, agent);
  const login = async page => {
    const response = await page.post('/auth/api/client-id/', { turnstileToken: 'ok', device });
    assert.equal(response.account?.lv, 3);
  };
  const save = async (bbs, settings = 'BBS_FR_LEVEL=off') => {
    const { origin } = worker();
    const authorization = 'Basic ' + Buffer.from('admin:local-integration-password').toString('base64');
    const response = await fetch(origin + '/admin/board?bbs=' + bbs, {
      method: 'POST', headers: { authorization, origin }, redirect: 'manual',
      body: new URLSearchParams({ action: 'save', head: '', settings: 'BBS_TITLE=' + bbs + '\n' + settings }),
    });
    assert.equal(response.status, 303);
  };
  const inspect = async (bbs, key, method = 'GET') => {
    const res = await fetch(worker().origin + '/__test/posting/' + bbs + '/' + key, { method });
    assert.equal(res.status, 200);
    return res.json();
  };
  const post = async (page, bbs, key, message) => {
    const response = await page.request('/test/bbs.cgi', {
      method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded', referer: 'http://127.0.0.1:8787/' },
      body: new URLSearchParams({ bbs, key, MESSAGE: message, subject: key ? '' : 'test thread', FROM: '', mail: '',
        submit: '書き込む', time: '1' }),
    });
    assert.equal(response.status, 200);
    const html = new TextDecoder(response.headers.get('content-type').includes('Shift_JIS') ? 'shift_jis' : 'utf-8')
      .decode(await response.arrayBuffer());
    return {
      number: response.headers.get('x-resnum'), key: response.headers.get('x-threadkey'),
      error: response.headers.get('x-chx-error'), html,
    };
  };
  const accepted = async (page, bbs, key, message, number) => {
    const result = await post(page, bbs, key, message);
    assert.equal(result.number, String(number), result.html);
    if (!key) assert.match(result.key, /^\d{10}$/);
    return result.key;
  };

  test('salt が未設定でも、同じ月の同じ人には同じ ID と識別子を付ける', async () => {
    await save('daily');
    const page = open('192.0.2.80');
    await login(page);
    const key = await accepted(page, 'daily', '', 'first', 1);
    await accepted(page, 'daily', key, 'second', 2);
    const dat = await fetch(worker().origin + '/daily/dat/' + key + '.dat');
    const lines = new TextDecoder('shift_jis').decode(await dat.arrayBuffer()).trimEnd().split('\n');
    const [first, second] = lines.map(line => [
      / (ID:[A-Za-z0-9+/]{10})<>/.exec(line)?.[1], /\((ﾜｯﾁｮｲ [A-Za-z0-9+/]{2}-[0-9a-f]{16})\)/.exec(line)?.[1],
    ]);
    assert.ok(first[0] && first[1], lines[0]);
    assert.deepEqual(second, first);
  });

  test('別人の操作は通常の返信になり、作成者は別 Session でもスレの最低 Lv を変更できる', async () => {
    await save('owners');
    const owner = open('192.0.2.81');
    const other = open('192.0.2.82');
    const second = open('192.0.2.83', 'Mozilla/5.0 Other');
    await login(owner);
    const email = 'owner@example.com';
    const { handle } = await owner.post('/auth/api/email/register/', { username: 'owner', email, turnstileToken: 'ok', device });
    let mail;
    for (let i = 0; !mail && i < 100; i++) {
      mail = (await (await fetch(worker().origin + '/__test/mails')).json()).find(m => m.to === email);
      if (!mail) await delay(50);
    }
    assert.ok(mail);
    const code = /[0-9]{8}/.exec(mail.text)[0];
    assert.equal((await owner.post('/auth/api/email/verify/', { handle, code })).account.registered, true);
    const key = await accepted(owner, 'owners', '', 'first', 1);
    await login(other);
    await accepted(other, 'owners', key, '!SETTING:BBS_PHOEBE=2', 2);
    assert.equal((await inspect('owners', key)).minimum, null);
    for (const [page, link] of [[owner, true], [second, false]]) {
      const { url } = await page.post('/auth/api/oauth/start/', { provider: 'misskey.example', returnPath: '/', link });
      const state = new URL(url).searchParams.get('state');
      const callback = await page.request('/auth/oauth/misskey.example/callback/?code=code&state=' + state);
      assert.equal(callback.headers.get('location'), '/#auth=ok');
    }
    await accepted(second, 'owners', key, '!バルサン', 3);
    const result = await inspect('owners', key);
    assert.equal(result.minimum, '3');
    assert.deepEqual(result.authors, [true, false, true]);
    assert.deepEqual(result.sessions, [true, false, false]);
    assert.equal(result.consistent, true);
    await accepted(second, 'owners', key, '!SETTING:BBS_PHOEBE=0\n!SETTING:BBS_NONAME_NAME=スレの名無し★\n本文', 4);
    assert.equal((await inspect('owners', key)).minimum, '0');
    await accepted(second, 'owners', key, 'next', 5);
    const dat = new TextDecoder('shift_jis')
      .decode(await (await fetch(worker().origin + '/owners/dat/' + key + '.dat')).arrayBuffer()).split('\n');
    assert.doesNotMatch(dat[3], /^スレの名無し/);
    assert.match(dat[4], /^スレの名無し☆/);
    assert.match(dat[0], / first<hr><font color="red">※設定変更 &gt;&gt;3 BBS_PHOEBE=3<\/font> <br> <font color="red">※設定変更 &gt;&gt;4 BBS_PHOEBE=0 <br> ※設定変更 &gt;&gt;4 BBS_NONAME_NAME=スレの名無し☆<\/font> <>test thread \[ID:[A-Za-z0-9+/]{10} ★\]$/);
    const readPage = async () => (await fetch(worker().origin + '/test/read.cgi/owners/' + key + '/')).text();
    const page = await readPage();
    assert.match(page, /first<hr><font color="red">※設定変更 <a [^>]*>&gt;&gt;3<\/a> BBS_PHOEBE=3/);
    // island の props にはエスケープした dat が入るので、表示するHTMLだけを見る
    assert.doesNotMatch(page.replace(/data-serialized-props="[^"]*"/g, ''), /&lt;font/);
    const { origin } = worker();
    const authorization = 'Basic ' + Buffer.from('admin:local-integration-password').toString('base64');
    const edited = await fetch(`${origin}/admin/thread?bbs=owners&key=${key}`, {
      method: 'POST', headers: { authorization, origin }, redirect: 'manual',
      body: new URLSearchParams({ action: 'editRes', number: '1', name: 'admin', mail: '', message: 'edited' }),
    });
    assert.equal(edited.status, 303);
    const revised = new TextDecoder('shift_jis').decode(await (await fetch(`${origin}/owners/dat/${key}.dat`)).arrayBuffer());
    await accepted(second, 'owners', key, '!add 追記の1行目\n2行目', 6);
    assert.match(await readPage(), /※追記 <a [^>]*>&gt;&gt;6<\/a>\s*<br\/?>\s*追記の1行目<br\/?>2行目/);
    await accepted(second, 'owners', key, '!stop', 7);
    assert.match((await post(second, 'owners', key, 'stopped')).html, /停止/);
    assert.equal(await (await fetch(`${origin}/owners/subject.txt`)).text(), '');
    assert.match(await readPage(), /!stop/);
    assert.match(revised, /^admin<>.*<> edited<hr><font color="red">※設定変更 &gt;&gt;3 BBS_PHOEBE=3<\/font>/);
  });

  test('スレ立ては板の最低 Lv で判定し、投稿成功後はスレの設定を優先する', async () => {
    const owner = open('192.0.2.84');
    await login(owner);
    await save('levels', 'BBS_PHOEBE=4\nBBS_FR_LEVEL=off');
    const command = '!SETTING:BBS_PHOEBE=1';
    const denied = await post(owner, 'levels', '', command);
    assert.match(denied.html, /Lv4/);
    await save('levels');
    const key = await accepted(owner, 'levels', '', command, 1);
    await save('levels', 'BBS_PHOEBE=4\nBBS_FR_LEVEL=off');
    await accepted(owner, 'levels', key, 'reply', 2);
  });

  test('未認証専ブラは許可板で確認後に投稿できるが、同じ Cookie でも必須板では拒否される', async () => {
    await save('guests', 'BBS_PHOEBE=0\nBBS_FR_LEVEL=off');
    await save('members', 'BBS_PHOEBE=3\nBBS_FR_LEVEL=off');
    const guest = open('192.0.2.84', 'Monazilla/1.00 (Test)');
    const prompt = await post(guest, 'guests', '', 'first');
    assert.equal(prompt.number, null);
    assert.match(prompt.html, /2ch_X:cookie/);
    assert.match(prompt.html, /<title>■ 書き込み確認 ■<\/title>/);
    assert.equal(prompt.error, '0001 Confirmation phase;');
    assert.doesNotMatch(prompt.html, /<input/);
    const session = guest.cookies.get('WrtAgreementKey');
    assert.ok(session);
    const key = await accepted(guest, 'guests', '', 'first', 1);
    assert.equal(guest.cookies.get('WrtAgreementKey'), session);
    await accepted(guest, 'guests', key, 'next', 2);
    const dat = await (await fetch(worker().origin + '/guests/dat/' + key + '.dat')).text();
    const ids = [...dat.matchAll(/ (ID:[A-Za-z0-9+/]{10})<>/g)].map(match => match[1]);
    assert.deepEqual(ids, [ids[0], ids[0]]);
    const title = /<>(test thread \[[0-9]{9}\])\n/.exec(dat)?.[1];
    assert.ok(title, dat);
    const subjects = await (await fetch(worker().origin + '/guests/subject.txt')).text();
    assert.ok(subjects.includes(key + '.dat<>' + title + ' (2)'), subjects);
    const denied = await post(guest, 'members', '', 'forbidden');
    assert.equal(denied.number, null);
    assert.match(denied.html, /2ch_X:error/);
    const state = await inspect('guests', key);
    assert.equal(state.experience, 2);
    assert.deepEqual(state.sessions, [true, true]);
    assert.equal(state.consistent, true);
  });

  test('SMB48 拒否では投稿・経験値が増えず、解除後の成功で一度だけ昇格する', async () => {
    await save('steps');
    const page = open('192.0.2.85');
    await login(page);
    const key = await accepted(page, 'steps', '', 'initial', 1);
    await inspect('steps', key, 'POST');
    for (let i = 2; i <= 23; i++) await accepted(page, 'steps', key, 'message ' + i, i);
    await save('steps', 'BBS_SMB48=5\nBBS_FR_SECOND=0\nBBS_SAMBA24=0\ntimecount=0\nBBS_THREAD_RENTOU=0');
    const rejected = await post(page, 'steps', key, 'last');
    assert.equal(rejected.number, null);
    assert.match(rejected.html, /もうちょっと落ち着いて書きこみしてください。\d+秒ぐらい。/);
    const before = await inspect('steps', key);
    assert.equal(before.consistent, true);
    assert.deepEqual(before.counts, Array(5).fill(23));
    assert.deepEqual([before.lv, before.experience], [3, 22]);
    assert.equal(before.events.length, 1);
    assert.match(before.events[0][0], /^post_rejected:post-rate:smb48:/);
    await delay(5100);
    await accepted(page, 'steps', key, 'last', 24);
    const after = await inspect('steps', key);
    assert.equal(after.consistent, true);
    assert.deepEqual(after.counts, Array(5).fill(24));
    assert.deepEqual([after.lv, after.experience], [4, 0]);
    assert.equal(after.events.length, 2);
    assert.deepEqual(after.events[1], ['lv_changed', 3, 4, true]);
  }, 120_000);
});
