import { beforeAll, describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import { useWorker } from './support/harness.js';

const secret = 'local-auth-integration-secret-0123456789';
const password = 'local-integration-password';
const vars = {
  AUTH_SECRET: secret,
  AGREEMENT_VERSION: 'v1',
  TURNSTILE_SITE_KEY: 'local-turnstile-site-key',
  TURNSTILE_SECRET_KEY: 'local-turnstile-secret',
  ADMIN_PASSWORD: password,
  ENVIRONMENT: 'test',
};
const web = 'Mozilla/5.0 IntegrationBrowser';
const monazilla = 'Monazilla/1.00 IntegrationBrowser/1.0';
// submit=書き込む の Shift_JIS。この値で送ると本文も Shift_JIS として読まれる
const sjisSubmit = '%8F%91%82%AB%8D%9E%82%DE';

describe('Wrangler: 本文先頭のコマンドでスレ設定を変える', () => {
  const worker = useWorker({ kind: 'production', main: 'auth-worker.mjs', vars });
  const http = (input, init) => worker().server.fetch(input, init);
  let origin;
  let owner;
  let other;
  let staff;

  const rpc = async (binding, name, method, ...args) => {
    const response = await http(origin + '/__test/rpc', { method: 'POST', body: JSON.stringify({ binding, name, method, args }) });
    const body = await response.json();
    assert.equal(response.status, 200, `${binding}.${method}: ${body.error}`);
    return body.result;
  };

  const register = async (id, ip) => {
    const response = await http(origin + '/auth/register/', {
      method: 'POST',
      headers: { origin, 'user-agent': web, 'CF-Connecting-IP': ip },
      body: new URLSearchParams({ id, password: 'correct horse', password2: 'correct horse', agreement: 'v1', 'cf-turnstile-response': 'accepted' }),
      redirect: 'manual',
    });
    assert.equal(response.status, 200, id);
    const cookie = response.headers.get('set-cookie').split(';')[0];
    return { cookie, aid: cookie.split('.')[1], ip };
  };

  const saveBoard = async (bbs, settings) => {
    const saved = await http(origin + `/admin/board?bbs=${bbs}`, {
      method: 'POST',
      headers: { origin, authorization: 'Basic ' + Buffer.from(`admin:${password}`).toString('base64') },
      body: new URLSearchParams({ action: 'save', head: '', settings }),
      redirect: 'manual',
    });
    assert.equal(saved.status, 303);
  };

  /** 書き込む。sjis なら専ブラとして Shift_JIS で送る（文字コードの違いを見るため、値は ASCII だけにする） */
  const post = async (poster, { bbs, key = '', message, subject = '' }, sjis = false) => {
    const fields = new URLSearchParams({ bbs, key, MESSAGE: message, FROM: '', mail: '', subject, time: '1' });
    const response = await http(origin + '/test/bbs.cgi', {
      method: 'POST',
      headers: {
        'user-agent': sjis ? monazilla : web,
        'content-type': 'application/x-www-form-urlencoded',
        referer: 'http://127.0.0.1:8787/',
        'CF-Connecting-IP': poster.ip,
        cookie: poster.cookie,
      },
      body: `${fields}&submit=${sjis ? sjisSubmit : encodeURIComponent('書き込む')}`,
    });
    const bytes = await response.arrayBuffer();
    return {
      status: response.status,
      key: response.headers.get('x-threadkey'),
      html: new TextDecoder(/shift_jis/i.test(response.headers.get('content-type')) ? 'shift_jis' : 'utf-8').decode(bytes),
    };
  };

  const create = async (poster, bbs, message, sjis = false) => {
    const created = await post(poster, { bbs, message, subject: 'title' }, sjis);
    assert.match(created.html, /書きこみました/, created.html);
    return created.key;
  };
  const setting = async (bbs, key, name) =>
    (await rpc('THREAD_DO', `${bbs}/${key}`, 'getSettings')).split('<>').filter(entry => entry.startsWith(`${name}=`)).map(entry => entry.slice(name.length + 1));
  const stored = async (bbs, key) => ({
    thread: await rpc('THREAD_DO', `${bbs}/${key}`, 'inspect'),
    subject: await rpc('BOARD_DO', bbs, 'getSubject'),
  });
  const loose = 'BBS_TITLE=t\nBBS_FR_LEVEL=off\nBBS_THREAD_TATESUGI=0\nBBS_THREAD_JUNBAN=0\n';

  beforeAll(async () => {
    origin = `http://localhost:${new URL(worker().origin).port}`;
    owner = await register('owner_2026', '192.0.2.10');
    other = await register('other_2026', '192.0.2.11');
    staff = await register('staff_2026', '192.0.2.12');
    const now = Math.floor(Date.now() / 1000);
    const hash = createHmac('sha256', secret).update(`role:admin:${staff.aid}`).digest('hex');
    assert.equal(await rpc('ACCOUNT_INDEX_DO', 'role:admin', 'claimFirstAdmin', hash, staff.aid, now, false), '');
    assert.equal(await rpc('ACCOUNT_DO', staff.aid, 'grantFirstAdmin', hash, now), '');
    assert.equal(await rpc('ACCOUNT_INDEX_DO', 'role:admin', 'confirm', hash, staff.aid, now), '');
  });

  test('スレ立てと返信のコマンドを Web（UTF-8）と専ブラ（Shift_JIS）で保存する', async () => {
    for (const [bbs, sjis] of [['cmdweb', false], ['cmdsjis', true]]) {
      await saveBoard(bbs, loose);
      const key = await create(owner, bbs, '!SETTING:BBS_PHOEBE=1\n!SETTING:BBS_LIVE=checked\n\nhello', sjis);
      assert.deepEqual(await setting(bbs, key, 'BBS_PHOEBE'), ['1'], bbs);
      assert.deepEqual(await setting(bbs, key, 'BBS_LIVE'), ['checked'], bbs);
      const reply = await post(owner, { bbs, key, message: '!SETTING:BBS_FORCE_SAGE:600 reply' }, sjis);
      assert.match(reply.html, /書きこみました/, reply.html);
      assert.deepEqual(await setting(bbs, key, 'BBS_FORCE_SAGE'), ['600'], bbs);
      const { dat } = (await stored(bbs, key)).thread;
      assert.match(dat, /!SETTING:BBS_PHOEBE=1 <br> !SETTING:BBS_LIVE=checked/, 'コマンドの文字列は dat に残る');
    }
  });

  test('!newthread で立てたスレの続きの行もコマンドとして読む', async () => {
    await saveBoard('cmdnew', loose);
    const created = await post(owner, { bbs: 'cmdnew', key: '9123', message: '!newthreadtitle\n!SETTING:BBS_LIVE=checked\nhello' });
    assert.match(created.html, /書きこみました/, created.html);
    assert.deepEqual(await setting('cmdnew', created.key, 'BBS_LIVE'), ['checked']);
  });

  test('権限の無い人のコマンドは本文のまま書き込み、staff は BBS_PHOEBE だけ変えられる', async () => {
    await saveBoard('cmdrole', loose);
    const key = await create(owner, 'cmdrole', 'hello');
    for (const message of ['!SETTING:BBS_LIVE=checked', '!SETTING:BBS_SLIP=vvv', '!SETTING:']) {
      const ignored = await post(other, { bbs: 'cmdrole', key, message });
      assert.match(ignored.html, /書きこみました/, ignored.html);
    }
    assert.deepEqual(await setting('cmdrole', key, 'BBS_LIVE'), []);
    const assigned = await post(staff, { bbs: 'cmdrole', key, message: '!SETTING:BBS_PHOEBE=1' });
    assert.match(assigned.html, /書きこみました/, assigned.html);
    assert.deepEqual(await setting('cmdrole', key, 'BBS_PHOEBE'), ['1']);
    const lowered = await post(staff, { bbs: 'cmdrole', key, message: '!SETTING:BBS_PHOEBE=0' });
    assert.match(lowered.html, /書きこみました/, lowered.html);
    assert.deepEqual(await setting('cmdrole', key, 'BBS_PHOEBE'), ['0']);
    const before = await stored('cmdrole', key);
    const refused = await post(staff, { bbs: 'cmdrole', key, message: '!SETTING:BBS_LIVE=checked' });
    assert.match(refused.html, /この設定は管理者の権限では変更できません。（BBS_LIVE）/);
    assert.deepEqual(await stored('cmdrole', key), before);
  });

  test('誤りの混ざったコマンドは両方の文字コードで同じ拒否になり、レス・ログ・スレ設定・板のスレ一覧を変えない', async () => {
    await saveBoard('cmdbad', loose);
    const key = await create(owner, 'cmdbad', 'hello');
    const before = await stored('cmdbad', key);
    const cases = {
      '!SETTING:BBS_PHOEBE=1 !SETTING:BBS_FOO=1': 'このコマンドでは変更できない設定です。（BBS_FOO）',
      '!SETTING:BBS_LIVE=checked !SETTING:BBS_PHOEBE=11': '設定の値が正しくありません。（BBS_PHOEBE=11）',
      '!SETTING:BBS_SLIP=vvv': 'このコマンドでは変更できない設定です。（BBS_SLIP）',
      '!SETTING:BBS_SLIP=1': 'このコマンドでは変更できない設定です。（BBS_SLIP）',
      '!SETTING:BBS_ASN_NICKNAMES=a,b': 'このコマンドでは変更できない設定です。（BBS_ASN_NICKNAMES）',
    };
    for (const [message, expected] of Object.entries(cases)) {
      for (const sjis of [false, true]) {
        const rejected = await post(owner, { bbs: 'cmdbad', key, message }, sjis);
        assert.equal(rejected.status, 200);
        assert.ok(rejected.html.includes(expected), `${message}: ${rejected.html}`);
        assert.match(rejected.html, /<!-- 2ch_X:error -->/);
        assert.deepEqual(await stored('cmdbad', key), before, message);
      }
    }
  });

  test('コマンドの誤りで拒否したスレ立てと返信は、規制の回数に数えない', async () => {
    await saveBoard('cmdlimit', 'BBS_TITLE=t\nBBS_SAMBA24=60\nBBS_THREAD_TATESUGI=1\nBBS_THREAD_TATESUGI_RESET=3600\n');
    const rejected = await post(owner, { bbs: 'cmdlimit', message: '!SETTING:BBS_LIVE=on', subject: 'title' });
    assert.match(rejected.html, /設定の値が正しくありません。（BBS_LIVE=on）/);
    assert.equal(await rpc('BOARD_DO', 'cmdlimit', 'getSubject'), '');
    await create(owner, 'cmdlimit', '!SETTING:BBS_LIVE=checked hello');
    const second = await post(owner, { bbs: 'cmdlimit', message: 'again', subject: 'title2' });
    assert.match(second.html, /<!-- 2ch_X:error -->/, '通ったスレ立ては数える');

    // スレ立てを数えないように、規制はスレを立てた後で有効にする
    await saveBoard('cmdreply', loose);
    const key = await create(owner, 'cmdreply', 'hello');
    await saveBoard('cmdreply', 'BBS_TITLE=t\nBBS_SAMBA24=60\n');
    const reply = message => post(owner, { bbs: 'cmdreply', key, message });
    assert.match((await reply('!SETTING:BBS_LIVE=on')).html, /設定の値が正しくありません。（BBS_LIVE=on）/);
    const accepted = await reply('first');
    assert.match(accepted.html, /書きこみました/, accepted.html);
    assert.match((await reply('second')).html, /Samba24 で規制中です。/, '通った返信は数える');
  });

  test('スレ設定の BBS_LIVE では連投規制を免除しない', async () => {
    await saveBoard('cmdlive', 'BBS_TITLE=t\nBBS_SAMBA24=60\n');
    const key = await create(owner, 'cmdlive', '!SETTING:BBS_LIVE=checked hello');
    const reply = await post(owner, { bbs: 'cmdlive', key, message: 'second' });
    assert.match(reply.html, /Samba24 で規制中です。/);
  });

  test('同時のコマンドと投稿は直列に保存し、板の BBS_PHOEBE を上げると次の投稿から効く', async () => {
    await saveBoard('cmdrace', loose);
    const key = await create(owner, 'cmdrace', 'hello');
    const results = await Promise.all([
      post(owner, { bbs: 'cmdrace', key, message: '!SETTING:BBS_LIVE=checked' }),
      post(owner, { bbs: 'cmdrace', key, message: '!SETTING:BBS_FORCE_SAGE=600' }),
      post(owner, { bbs: 'cmdrace', key, message: '!SETTING:BBS_FORCE_SAGE=300' }),
      post(other, { bbs: 'cmdrace', key, message: 'plain' }),
    ]);
    results.forEach(result => assert.match(result.html, /書きこみました/, result.html));
    assert.deepEqual(await setting('cmdrace', key, 'BBS_LIVE'), ['checked']);
    assert.deepEqual(await setting('cmdrace', key, 'BBS_FORCE_SAGE'), ['300'], '順序によらず短いほうが残る');
    assert.equal((await stored('cmdrace', key)).thread.dat.trimEnd().split('\n').length, 5);

    await post(owner, { bbs: 'cmdrace', key, message: '!SETTING:BBS_PHOEBE=1' });
    await saveBoard('cmdrace', loose + 'BBS_PHOEBE=5\n');
    const refused = await post(other, { bbs: 'cmdrace', key, message: 'after' });
    assert.match(refused.html, /必要Lv:5/, 'スレの値 1 は板の要求 5 を下回らせない');
  });
});
