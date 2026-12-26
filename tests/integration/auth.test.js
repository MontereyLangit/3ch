import { beforeAll, describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { createHmac, pbkdf2Sync } from 'node:crypto';
import { useWorker } from './support/harness.js';

const secret = 'local-auth-integration-secret-0123456789';
const cookieName = '__Host-ch3s_sid';
const sign = payload => `${payload}.${createHmac('sha256', secret).update(payload).digest().subarray(0, 16).toString('base64url')}`;
const signedCookie = fields => `${cookieName}=${sign(fields.join('.'))}`;

// 廃止した tests/support/wrangler.auth.jsonc の固定の公開テスト値
const authVars = {
  AUTH_SECRET: secret,
  AGREEMENT_VERSION: 'v1',
  TURNSTILE_SITE_KEY: 'local-turnstile-site-key',
  TURNSTILE_SECRET_KEY: 'local-turnstile-secret',
  salt: 'local-auth-integration-salt',
  ENVIRONMENT: 'test',
};

describe('Wrangler: 認証の HTTP と Account・AccountIndex・AuthRate の永続化', () => {
  const worker = useWorker({ kind: 'production', main: 'auth-worker.mjs', vars: authVars });
  // Worker が見るホストは現行どおり localhost:{port}。接続はハーネスの内部経路に任せ、名前解決に依存しない
  const http = (input, init) => worker().server.fetch(input, init);
  let origin;
  let now;
  beforeAll(() => {
    origin = `http://localhost:${new URL(worker().origin).port}`;
    now = Math.floor(Date.now() / 1000);
  });
  const rpc = async (binding, name, method, ...args) => {
    const response = await http(origin + '/__test/rpc', { method: 'POST', body: JSON.stringify({ binding, name, method, args }) });
    const body = await response.json();
    assert.equal(response.status, 200, `${binding}.${method}: ${body.error}`);
    return body.result;
  };
  const account = (aid, method, ...args) => rpc('ACCOUNT_DO', aid, method, ...args);
  const index = (kind, method, ...args) => rpc('ACCOUNT_INDEX_DO', kind, method, ...args);
  const rate = (key, kind, now) => rpc('AUTH_RATE_DO', key, 'hit', kind, now);
  const post = (path, data = {}, headers = {}) => http(origin + path, {
    method: 'POST', headers: { origin, ...headers }, body: new URLSearchParams(data), redirect: 'manual',
  });
  const session = cookie => http(origin + '/auth/session/', { headers: cookie ? { cookie } : {} }).then(response => response.json());
  const profile = (aid, uid, extra = {}) => ({ aid, uid, kind: 'client', createdAt: now, agreedAt: now, agreementVersion: 'v1', status: 'active', generation: 0, ...extra });

  test('workerd の PBKDF2 は100000回と100001回で独立した派生値に一致する', async () => {
    const response = await http(origin + '/__test/pbkdf2');
    assert.equal(response.status, 200);
    const result = await response.json();
    const expected = pbkdf2Sync(Buffer.from('Café🔒password', 'utf8'), Buffer.from('000102030405060708090a0b0c0d0e0f', 'hex'), 100000, 32, 'sha256').toString('hex');
    assert.equal(result.iterations, 100000);
    assert.equal(result.bits, 256);
    assert.equal(result.saltBytes, 16);
    assert.equal(result.hex, expected);
    const expected100001 = pbkdf2Sync(Buffer.from('Café🔒password', 'utf8'), Buffer.from('000102030405060708090a0b0c0d0e0f', 'hex'), 100001, 32, 'sha256').toString('hex');
    assert.equal(result.hex100001, expected100001);
    assert.equal((await http(origin + '/__test/pbkdf2', { method: 'POST' })).status, 405);
  });

  test('アカウントの作成と専ブラキーのシナリオ', async () => {
    // 新しい DO クラスを実際の migration と RPC で作成し世代・期限を照合する
    {
      const aid = 'aaaaaaaaaaaaaaaa';
      assert.deepEqual(await account(aid, 'describeForPosting', aid, 0, now), { code: 'auth:account:missing' });
      const created = await account(aid, 'create', profile(aid, 'client01', { expiresAt: now + 1 }), now);
      assert.equal(created.code, '');
      assert.equal(created.expiresAt, now + 365 * 86400);
      assert.equal(created.lv, 1);
      assert.equal((await account(aid, 'create', profile(aid, 'client02'), now)).code, 'auth:account:exists');
      assert.equal((await account(aid, 'describeForPosting', aid, 1, now)).code, 'auth:session:invalid');
      assert.equal((await account(aid, 'describeForPosting', aid, 0, now + 365 * 86400)).code, 'auth:session:expired');
      assert.equal(await account(aid, 'bumpGeneration', now), 1);
      assert.equal((await account(aid, 'describeForPosting', aid, 0, now)).code, 'auth:session:invalid');
      assert.equal((await account(aid, 'describeForPosting', aid, 1, now)).code, '');
      const invalidAid = 'bbbbbbbbbbbbbbbb';
      assert.equal((await account(invalidAid, 'create', profile(invalidAid, 'client02', { status: 'frozen' }), now)).code, 'auth:invalid');
      assert.equal((await account(invalidAid, 'create', profile(aid, 'client02'), now)).code, 'auth:invalid');
      const competing = await Promise.all(Array.from({ length: 4 }, () => account(invalidAid, 'create', profile(invalidAid, 'client02'), now)));
      assert.equal(competing.filter(result => result.code === '').length, 1);
      assert.equal(competing.filter(result => result.code === 'auth:account:exists').length, 3);
    }
    // 専ブラキーの初回 UA 紐付けと失効が保存されハッシュは本人画面へ返らない
    {
      const aid = 'aaaaaaaaaaaaaaaa';
      const hash = 'a'.repeat(64);
      const uaHash = 'b'.repeat(64);
      assert.equal((await account(aid, 'issueToken', 'token01', hash, now)).code, '');
      assert.equal((await account(aid, 'useToken', 'token01', uaHash, 'LocalBrowser/1.0', now)).code, '');
      assert.equal((await account(aid, 'describeForPosting', aid, 1, now, 'token01', uaHash)).code, '');
      assert.equal((await account(aid, 'describeForPosting', aid, 1, now, 'token01', 'c'.repeat(64))).code, 'auth:token:ua-mismatch');
      const panel = await account(aid, 'inspect');
      assert.equal(panel.tokens[0].uaLabel, 'LocalBrowser/1.0');
      assert.equal(Object.hasOwn(panel.tokens[0], 'hash'), false);
      assert.equal(Object.hasOwn(panel.tokens[0], 'uaHash'), false);
      assert.equal(await account(aid, 'revokeToken', 'token01', now), '');
      assert.equal((await account(aid, 'describeForPosting', aid, 1, now, 'token01', uaHash)).code, 'auth:token:revoked');
    }
  });

  test('索引の並行予約・未確定非公開・所有権・uid 再利用禁止を保存する', async () => {
    const hash = '1'.repeat(64);
    const aids = Array.from({ length: 8 }, (_, number) => `owner${number}`.padEnd(16, '0'));
    const results = await Promise.all(aids.map(aid => index('uid', 'register', hash, aid, now)));
    assert.equal(results.filter(result => result === '').length, 1);
    assert.equal(results.filter(result => result === 'auth:index:conflict').length, 7);
    const owner = aids[results.indexOf('')];
    const other = aids.find(aid => aid !== owner);
    assert.deepEqual(await index('uid', 'lookup', hash), { code: 'auth:index:missing' });
    assert.equal(await index('uid', 'confirm', hash, other, now), 'auth:index:ownership');
    assert.equal(await index('uid', 'remove', hash, other), 'auth:index:ownership');
    assert.equal(await index('uid', 'confirm', hash, owner, now), '');
    assert.deepEqual(await index('uid', 'lookup', hash), { code: '', aid: owner });
    assert.equal(await index('uid', 'remove', hash, owner), 'auth:index:permanent');
    assert.equal(await index('uid', 'register', hash, other, now + 86400), 'auth:index:conflict');

    const pending = '2'.repeat(64);
    assert.equal(await index('login', 'register', pending, owner, now), '');
    assert.equal(await index('login', 'register', pending, other, now + 600), '');
    assert.equal(await index('login', 'confirm', pending, owner, now + 600), 'auth:index:ownership');
    assert.equal(await index('login', 'confirm', pending, other, now + 600), '');
    assert.equal(await index('login', 'remove', pending, other), '');
    assert.deepEqual(await index('login', 'lookup', pending), { code: 'auth:index:missing' });

    const stalled = '3'.repeat(64);
    assert.equal(await index('login', 'register', stalled, owner, now), '');
    assert.equal(await index('login', 'confirm', stalled, owner, now + 600), '');

    const token = '3'.repeat(64);
    assert.equal(await index('token', 'register', token, owner, now), 'auth:invalid');
    assert.equal(await index('token', 'register', token, owner, now, 'token02'), '');
    assert.equal(await index('token', 'confirm', token, owner, now), '');
    assert.deepEqual(await index('token', 'lookup', token), { code: '', aid: owner, tokenId: 'token02' });
  });

  test('AuthRate は並行計数を失わず時間窓と相異なる端末を数える', async () => {
    const counts = await Promise.all(Array.from({ length: 12 }, () => rate('parallel-counts', 'verify', now)));
    assert.deepEqual(counts.map(result => result.hour).sort((a, b) => a - b), Array.from({ length: 12 }, (_, number) => number + 1));
    assert.deepEqual(await rate('parallel-counts', 'verify', now + 3600), { code: '', hour: 1, day: 13, distinctDevices24h: 0 });
    assert.deepEqual(await rate('parallel-counts', 'verify', now + 86400), { code: '', hour: 1, day: 2, distinctDevices24h: 0 });
    const first = 'deviceHash:p0123456789abcdef01';
    const second = 'deviceHash:g0123456789abcdef02';
    assert.equal((await rate('device-counts', first, now)).distinctDevices24h, 1);
    assert.equal((await rate('device-counts', first, now + 1)).distinctDevices24h, 1);
    assert.equal((await rate('device-counts', second, now + 2)).distinctDevices24h, 2);
    assert.deepEqual(await rate('device-counts', 'verify', now + 3), { code: '', hour: 1, day: 1, distinctDevices24h: 2 });
    assert.equal((await rate('device-counts', 'deviceHash:invalid', now + 4)).code, 'auth:invalid');
  });

  test('HTTP の認証フローのシナリオ（外部呼び出しの記録を引き継ぐ）', async () => {
    // HTTP の Origin・設定不足・外部検証失敗を拒否し Accept-CH を全応答へ付ける
    {
      const anonymous = await http(origin + '/auth/session/');
      assert.equal(anonymous.status, 200);
      assert.equal(await anonymous.json(), null);
      assert.match(anonymous.headers.get('accept-ch'), /Sec-CH-UA-Model/);
      assert.equal(anonymous.headers.get('critical-ch'), null);
      assert.equal(anonymous.headers.get('cache-control'), 'private, no-store');
      assert.equal(anonymous.headers.get('vary'), 'Cookie');
      for (const suppliedOrigin of ['', 'https://other.invalid']) {
        const response = await post('/auth/verify/', { agreement: 'v1' }, { origin: suppliedOrigin });
        assert.equal(response.status, 403);
        assert.equal((await response.json()).code, 'auth:origin');
        assert.ok(response.headers.get('accept-ch'));
      }
      const wrongType = await http(origin + '/auth/verify/', { method: 'POST', headers: { origin, 'content-type': 'application/json' }, body: '{}' });
      assert.equal(wrongType.status, 400);
      for (const path of ['/__test/no-secret/auth/session/', '/__test/no-turnstile/auth/verify/', '/__test/no-secret/auth/', '/__test/no-secret/auth/account/']) {
        const response = path.includes('verify') ? await post(path, { agreement: 'v1' }) : await http(origin + path);
        assert.equal(response.status, 404, path);
        assert.match(response.headers.get('content-type'), /^text\/html/);
      }
      const signedOut = await http(origin + '/auth/account/', { redirect: 'manual' });
      assert.equal(signedOut.status, 302);
      assert.equal(signedOut.headers.get('location'), '/auth/?return=/auth/account/');
      const staleLogout = await post('/auth/logout/', {}, { cookie: `${cookieName}=1.stale` });
      assert.equal(staleLogout.status, 200);
      assert.match(staleLogout.headers.get('set-cookie'), /^__Host-ch3s_sid=; Max-Age=0;/);
      for (const token of ['rejected', 'wrong-host', 'unavailable', 'malformed']) {
        const response = await post('/auth/verify/', { agreement: 'v1', 'cf-turnstile-response': token });
        assert.equal(response.status, 400, token);
        assert.equal((await response.json()).code, 'auth:turnstile');
        assert.equal(response.headers.get('set-cookie'), null);
      }
      const noRate = await post('/__test/no-rate/auth/verify/', { agreement: 'v1', 'cf-turnstile-response': 'accepted' }, { 'CF-Connecting-IP': '192.0.2.34' });
      assert.equal(noRate.status, 503);
      assert.equal((await noRate.json()).code, 'auth:unavailable');
      assert.equal(noRate.headers.get('set-cookie'), null);
      const redirect = await http(origin + '/auth', { redirect: 'manual' });
      assert.equal(redirect.status, 301);
      assert.ok(redirect.headers.get('accept-ch'));
      const unchanged = await http(origin + '/authtest/subject.txt', { headers: { 'if-modified-since': new Date(Date.now() + 86400000).toUTCString() } });
      assert.equal(unchanged.status, 304);
      assert.ok(unchanged.headers.get('accept-ch'));
    }
    // verify が実アカウントと署名 Cookie を作り再認証・キー発行・logout を通す
    {
      const ua = 'Mozilla/5.0 Linux Android Mobile';
      const fingerprint = { os: ua, cores: 8, ram: 8, screen: '393x852', dpr: 3, colorDepth: 24, webgl: 'Adreno', fonts: '001000000000000', touch: true, arch: 'Linux armv8l' };
      const headers = { 'user-agent': ua, 'CF-Connecting-IP': '192.0.2.35', 'sec-ch-ua-platform': '"Android"', 'sec-ch-ua-mobile': '?1', 'sec-ch-ua-model': '"Pixel 9"' };
      const form = { agreement: 'v1', 'cf-turnstile-response': 'accepted', device: JSON.stringify(fingerprint), return: '//other.invalid' };
      const response = await post('/auth/verify/', form, headers);
      const body = await response.json();
      assert.equal(response.status, 200, JSON.stringify(body));
      assert.match(body.uid, /^[a-z0-9]{8}$/);
      assert.equal(body.lv, 1);
      assert.equal(body.returnPath, '/');
      assert.deepEqual(Object.keys(body).sort(), ['lv', 'returnPath', 'uid']);
      const setCookie = response.headers.get('set-cookie');
      assert.ok(setCookie);
      assert.match(setCookie, /^__Host-ch3s_sid=1\./);
      for (const attribute of ['Path=/', 'Secure', 'HttpOnly', 'SameSite=Lax']) assert.ok(setCookie.includes(attribute));
      const cookie = setCookie.split(';')[0];
      const fields = cookie.slice(cookie.indexOf('=') + 1).split('.');
      assert.equal(fields.length, 9);
      assert.match(fields[1], /^[a-z0-9]{16}$/);
      assert.match(fields[6], /^p[0-9a-f]{18}$/);
      assert.equal(fields[8], sign(fields.slice(0, 8).join('.')).split('.').at(-1));
      assert.deepEqual(await session(cookie), { uid: body.uid, lv: 1 });
      const repeated = await post('/auth/verify/', { ...form, return: '/auth/account/' }, { ...headers, cookie });
      assert.equal(repeated.status, 200);
      assert.equal((await repeated.json()).uid, body.uid);
      assert.equal(repeated.headers.get('set-cookie').split(';')[0].split('.')[1], fields[1]);
      const panel = await account(fields[1], 'inspect');
      assert.equal(panel.account.uid, body.uid);
      assert.equal(panel.account.generation, 0);
      const accountPage = await http(origin + '/auth/account/', { headers: { cookie }, redirect: 'manual' });
      assert.equal(accountPage.status, 200);
      const accountHtml = await accountPage.text();
      for (const text of [`@${body.uid}`, 'かんたん登録（クライアントID）', '準個体（p）', '登録した端末1台', 'ログアウトするとこの端末から戻せません']) assert.ok(accountHtml.includes(text), text);
      assert.equal(accountPage.headers.get('cache-control'), 'private, no-store');

      for (const invalid of [
        `${cookieName}=${fields.map((value, index) => index === 2 ? 'forged01' : value).join('.')}`,
        signedCookie(fields.slice(0, 8).map((value, index) => index === 3 ? '1' : value)),
        signedCookie(fields.slice(0, 8).map((value, index) => index === 4 ? String(now - 1) : value)),
        `${cookie}; ${cookie}`,
        cookie.replace(/.$/, fields[8].endsWith('A') ? 'B' : 'A'),
      ]) assert.equal(await session(invalid), null);

      const issued = await post('/auth/token/issue/', {}, { cookie });
      assert.equal(issued.status, 200);
      const token = await issued.json();
      assert.match(token.token, /^!#[a-z2-7]{20}$/);
      const tokenHash = createHmac('sha256', secret).update('token:' + token.token.slice(2)).digest('hex');
      const entry = await index('token', 'lookup', tokenHash);
      assert.equal(entry.aid, fields[1]);
      assert.match(entry.tokenId, /^[a-z2-7]{16}$/);
      assert.equal((await post('/auth/token/revoke/', { id: entry.tokenId }, { cookie })).status, 200);
      assert.equal((await account(fields[1], 'useToken', entry.tokenId, 'a'.repeat(64), 'Local', now)).code, 'auth:token:revoked');
      assert.equal((await index('token', 'lookup', tokenHash)).code, 'auth:index:missing');

      const logout = await post('/auth/logout/', {}, { cookie });
      assert.equal(logout.status, 200);
      assert.match(logout.headers.get('set-cookie'), /Max-Age=0; Path=\/; Secure; HttpOnly; SameSite=Lax/);
      assert.equal((await account(fields[1], 'inspect')).account.generation, 1);
      assert.equal(await session(cookie), null);
      assert.equal((await account(fields[1], 'describeForPosting', fields[1], 0, now)).code, 'auth:session:invalid');
      const calls = await (await http(origin + '/__test/external-calls')).json();
      assert.equal(calls.filter(call => call.token === 'accepted').length, 3);
      assert.ok(calls.every(call => call.method === 'POST'));
    }
    // ID・パスワードで登録し、ログアウト・ログインして書き込み、十回の失敗で接続元をロックする
    {
      const page = await (await http(origin + '/auth/')).text();
      for (const text of ['新しく登録する', 'ID・パスワード', 'Googleで続ける（準備中）']) assert.ok(page.includes(text), text);
      assert.ok((await (await http(origin + '/auth/?mode=login')).text()).includes('current-password'));
      const headers = { 'user-agent': 'Mozilla/5.0 IntegrationBrowser', 'CF-Connecting-IP': '192.0.2.50' };
      const registration = { id: 'Taro_2026', password: 'correct horse', password2: 'correct horse', agreement: 'v1', 'cf-turnstile-response': 'accepted' };
      const registered = await post('/auth/register/', registration, headers);
      const body = await registered.json();
      assert.equal(registered.status, 200, JSON.stringify(body));
      assert.deepEqual(body, { uid: 'taro_2026', lv: 1, returnPath: '/' });
      const cookie = registered.headers.get('set-cookie').split(';')[0];
      const aid = cookie.split('.')[1];
      assert.equal((await account(aid, 'inspect')).account.kind, 'password');
      const hash = (kind, value) => createHmac('sha256', secret).update(`${kind}:${value}`).digest('hex');
      assert.equal((await index('login', 'lookup', hash('login', 'taro_2026'))).aid, aid);
      assert.equal((await index('uid', 'lookup', hash('uid', 'taro_2026'))).aid, aid);
      const duplicate = await post('/auth/register/', registration, { ...headers, 'CF-Connecting-IP': '192.0.2.51' });
      assert.equal(duplicate.status, 409);

      assert.equal((await post('/auth/logout/', {}, { ...headers, cookie })).status, 200);
      assert.equal(await session(cookie), null);
      const attempt = (id, password, ip = '192.0.2.50') =>
        post('/auth/login/', { id, password, 'cf-turnstile-response': 'accepted' }, { ...headers, 'CF-Connecting-IP': ip });
      const unknown = await attempt('nobody_here', 'correct horse');
      const wrong = await attempt('taro_2026', 'wrong password');
      assert.equal(unknown.status, 401);
      assert.equal(wrong.status, 401);
      assert.deepEqual(await unknown.json(), await wrong.json());
      assert.equal(wrong.headers.get('set-cookie'), null);
      const signedIn = await attempt('TARO_2026', 'correct horse');
      assert.equal(signedIn.status, 200);
      const loginCookie = signedIn.headers.get('set-cookie').split(';')[0];
      assert.equal(loginCookie.split('.')[1], aid);
      assert.equal(loginCookie.split('.')[3], '1');
      assert.deepEqual(await session(loginCookie), { uid: 'taro_2026', lv: 1 });

      const posted = await http(origin + '/test/bbs.cgi', {
        method: 'POST',
        headers: { ...headers, cookie: loginCookie, referer: 'http://127.0.0.1:8787/' },
        body: new URLSearchParams({ bbs: 'authtest', key: '', MESSAGE: 'password account post', FROM: '', mail: '', subject: 'auth title', time: '1', submit: '書き込む' }),
      });
      const html = await posted.text();
      assert.match(html, /書きこみました/, html);
      assert.match(posted.headers.get('x-threadkey'), /^\d{10}$/);
      const log = (await account(aid, 'inspect')).log;
      assert.equal(log.length, 1);
      assert.equal(log[0].bbs, 'authtest');

      const refused = await http(origin + '/test/bbs.cgi', {
        method: 'POST',
        headers: { ...headers, cookie: loginCookie, referer: 'http://127.0.0.1:8787/' },
        body: new URLSearchParams({ bbs: 'authtest', key: posted.headers.get('x-threadkey'), MESSAGE: 'x', FROM: '&#9733;', mail: '', time: '1', submit: '書き込む' }),
      });
      assert.equal(refused.status, 200);
      assert.equal(refused.headers.get('x-post-error'), 'form:reference:name');
      assert.match(await refused.text(), /<!-- 2ch_X:error -->/);
      assert.equal((await account(aid, 'inspect')).log.length, 1);

      const lockedIp = createHmac('sha256', secret).update('key-ip:192.0.2.60').digest('hex');
      for (let i = 0; i < 10; i++) {
        assert.equal((await account(aid, 'verifyPassword', 'wrong password', lockedIp, now)).code, 'auth:login:failed');
      }
      for (let i = 0; i < 8; i++) assert.equal((await rate(lockedIp, 'loginFail', Math.floor(Date.now() / 1000))).code, '');
      const started = Date.now();
      const locked = await attempt('taro_2026', 'correct horse', '192.0.2.60');
      assert.equal(locked.status, 401);
      assert.deepEqual(await locked.json(), { error: 'ユーザーIDまたはパスワードが違います。', code: 'auth:login:failed' });
      assert.ok(Date.now() - started >= 5000, '失敗の多いアカウントは応答を遅らせる');
      assert.equal((await attempt('taro_2026', 'correct horse', '192.0.2.61')).status, 200);
    }
    // 役割を付けたアカウントがキャップを発行し、そのパスワードで ★ 付きの書き込みができる
    {
      const headers = { 'user-agent': 'Mozilla/5.0 IntegrationBrowser', 'CF-Connecting-IP': '192.0.2.70' };
      const registered = await post('/auth/register/', { id: 'jiro_2026', password: 'correct horse', password2: 'correct horse', agreement: 'v1', 'cf-turnstile-response': 'accepted' }, headers);
      assert.equal(registered.status, 200);
      const cookie = registered.headers.get('set-cookie').split(';')[0];
      const aid = cookie.split('.')[1];
      const hash = (kind, value) => createHmac('sha256', secret).update(`${kind}:${value}`).digest('hex');
      assert.equal(await index('role:admin', 'claimFirstAdmin', hash('role:admin', aid), aid, now, false), '');
      assert.equal(await account(aid, 'grantFirstAdmin', hash('role:admin', aid), now), '');
      assert.equal(await index('role:admin', 'confirm', hash('role:admin', aid), aid, now), '');
      assert.equal(await index('role:admin', 'claimFirstAdmin', hash('role:admin', 'cccccccccccccccc'), 'cccccccccccccccc', now, false), 'auth:forbidden');
      assert.equal(await account(aid, 'setRoles', ['admin', 'delete'], 'cccccccccccccccc', now), 'auth:forbidden');

      const refused = await post('/auth/cap/issue/', { name: '<b>' }, { ...headers, cookie });
      assert.equal(refused.status, 400);
      const issued = await post('/auth/cap/issue/', { name: '運営' }, { ...headers, cookie });
      const cap = await issued.json();
      assert.equal(issued.status, 200, JSON.stringify(cap));
      assert.match(cap.password, /^#[a-z2-7]{20}$/);
      const page = await (await http(origin + '/auth/account/', { headers: { ...headers, cookie } })).text();
      assert.ok(page.includes('運営 ★'), 'アカウント設定にキャップが出る');
      assert.ok(!page.includes(cap.password), 'パスワードは発行した応答にだけ出す');

      const posted = await http(origin + '/test/bbs.cgi', {
        method: 'POST',
        headers: { 'user-agent': 'Monazilla/1.00 IntegrationBrowser/1.0', 'CF-Connecting-IP': '192.0.2.71', referer: 'http://127.0.0.1:8787/' },
        body: new URLSearchParams({ bbs: 'authcap', key: '', MESSAGE: 'cap post', FROM: '', mail: cap.password, subject: 'cap title', time: '1', submit: '書き込む' }),
      });
      const html = await posted.text();
      assert.match(html, /書きこみました/, html);
      const key = posted.headers.get('x-threadkey');
      const dat = new TextDecoder('shift_jis').decode(await (await http(origin + `/authcap/dat/${key}.dat`)).arrayBuffer());
      assert.match(dat, /^運営 ★ <\/b>\(★\)<b><>/, dat);
      const log = (await account(aid, 'inspect')).log;
      assert.equal(log.at(-1).via, 'cap');
      assert.equal(log.at(-1).capId, cap.id);

      assert.equal((await post('/auth/cap/revoke/', { id: cap.id }, { ...headers, cookie })).status, 200);
      const after = await http(origin + '/test/bbs.cgi', {
        method: 'POST',
        headers: { 'user-agent': 'Monazilla/1.00 IntegrationBrowser/1.0', 'CF-Connecting-IP': '192.0.2.72', referer: 'http://127.0.0.1:8787/' },
        body: new URLSearchParams({ bbs: 'authcap', key, MESSAGE: 'after revoke', FROM: '', mail: cap.password, time: '1', submit: '書き込む' }),
      });
      assert.match(await after.text(), /書きこみました/);
      const lines = new TextDecoder('shift_jis').decode(await (await http(origin + `/authcap/dat/${key}.dat`)).arrayBuffer()).split('\n');
      assert.doesNotMatch(lines[1], /★/, '失効したパスワードは KV から消え、キャップにならない');
    }
    // メールを差し替えた送信先で、登録→メール認証で Lv3、再設定、かんたん登録からの移行、退会を通す
    {
      const mailPost = (path, data, headers) => post('/__test/mail' + path, data, headers);
      const outbox = async () => (await http(origin + '/__test/outbox')).json();
      const tokenOf = mail => mail.text.match(/token=([a-z0-9]{16}\.[A-Za-z0-9_-]{43})/)[1];
      const hash = (kind, value) => createHmac('sha256', secret).update(`${kind}:${value}`).digest('hex');
      const headers = { 'user-agent': 'Mozilla/5.0 IntegrationBrowser', 'CF-Connecting-IP': '192.0.2.110' };
      const disabled = await (await http(origin + '/auth/reset/?token=x')).text();
      assert.ok(disabled.includes('準備中'), 'メールの送信先が無ければ準備中');

      const registered = await mailPost('/auth/register/', { id: 'mail_user', password: 'correct horse', password2: 'correct horse', email: 'Mail.User@Example.com',
        agreement: 'v1', 'cf-turnstile-response': 'accepted' }, headers);
      const body = await registered.json();
      assert.equal(registered.status, 200, JSON.stringify(body));
      assert.deepEqual(body, { uid: 'mail_user', lv: 1, returnPath: '/', mail: 'sent' });
      const cookie = registered.headers.get('set-cookie').split(';')[0];
      const aid = cookie.split('.')[1];
      const [verification] = await outbox();
      assert.equal(verification.to, 'mail.user@example.com');
      assert.ok(verification.text.includes(`${origin}/auth/email/verify/?token=`));
      assert.ok((await (await http(origin + '/__test/mail/auth/email/verify/?token=' + tokenOf(verification))).text()).includes('確認する'));
      const verified = await mailPost('/auth/email/verify/', { token: tokenOf(verification) }, { ...headers, cookie });
      assert.deepEqual(await verified.json(), { uid: 'mail_user', lv: 3 });
      assert.equal((await index('email', 'lookup', hash('email', 'mail.user@example.com'))).aid, aid);

      assert.equal((await mailPost('/auth/reset/request/', { id: 'mail_user', 'cf-turnstile-response': 'accepted' }, headers)).status, 200);
      const reset = (await outbox()).at(-1);
      assert.equal(reset.to, 'mail.user@example.com');
      assert.equal((await mailPost('/auth/reset/', { token: tokenOf(reset), password: 'brand new pass', password2: 'brand new pass' }, headers)).status, 200);
      assert.equal(await session(cookie), null, '再設定で全端末がログアウトする');
      const login = await post('/auth/login/', { id: 'mail_user', password: 'brand new pass', 'cf-turnstile-response': 'accepted' }, { ...headers, 'CF-Connecting-IP': '192.0.2.111' });
      assert.equal(login.status, 200);

      const loginCookie = login.headers.get('set-cookie').split(';')[0];
      const deleted = await post('/auth/account/', { action: 'delete', password: 'brand new pass' }, { ...headers, cookie: loginCookie });
      assert.equal(deleted.status, 200);
      assert.equal((await account(aid, 'describeForPosting', aid, 2, Math.floor(Date.now() / 1000))).code, 'auth:deleted');
      assert.equal((await index('login', 'lookup', hash('login', 'mail_user'))).code, 'auth:index:missing');
      assert.equal((await index('email', 'lookup', hash('email', 'mail.user@example.com'))).code, 'auth:index:missing');
      assert.equal((await index('uid', 'lookup', hash('uid', 'mail_user'))).aid, aid, 'uid の索引は残す');

      const client = await post('/auth/verify/', { agreement: 'v1', 'cf-turnstile-response': 'accepted' }, { ...headers, 'CF-Connecting-IP': '192.0.2.112' });
      const clientCookie = client.headers.get('set-cookie').split(';')[0];
      const clientAid = clientCookie.split('.')[1];
      const oldUid = clientCookie.split('.')[2];
      const upgraded = await post('/auth/register/', { id: 'moved_user', password: 'correct horse', password2: 'correct horse', agreement: 'v1',
        'cf-turnstile-response': 'accepted', upgrade: '1' }, { ...headers, 'CF-Connecting-IP': '192.0.2.112', cookie: clientCookie });
      assert.equal(upgraded.status, 200);
      assert.equal(upgraded.headers.get('set-cookie').split('.')[1], clientAid, '同じ aid のまま移る');
      assert.equal((await account(clientAid, 'inspect')).account.kind, 'password');
      assert.equal((await index('uid', 'lookup', hash('uid', oldUid))).aid, clientAid, '旧 uid の索引は残す');
      assert.equal(await session(clientCookie), null);
    }
  });
});
