import { describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { browser, device } from './support/browser.js';
import { useWorker } from './support/harness.js';

const secret = 'local-integration-auth-secret-0123456789';

describe('Wrangler: 認証の API', () => {
  const worker = useWorker({
    kind: 'production',
    main: 'auth-worker.mjs',
    vars: { AUTH_SECRET: secret, TURNSTILE_SITE_KEY: 'site-key', TURNSTILE_SECRET_KEY: 'turnstile-secret', MISSKEY_HOSTS: 'misskey.example' },
  });
  const open = address => browser(worker().origin, address);
  const waitMail = async count => {
    const deadline = Date.now() + 10_000;
    for (;;) {
      const mails = await (await fetch(`${worker().origin}/__test/mails`)).json();
      if (mails.length >= count || Date.now() > deadline) return mails;
      await new Promise(resolve => setTimeout(resolve, 20));
    }
  };

  test('Client-ID認証からメールで正式登録し、専ブラトークンを発行して、ログアウトとログインができる', async () => {
    const page = open('192.0.2.10');
    const initial = await page.json('/auth/api/session/');
    assert.equal(initial.status, 'anonymous');
    assert.deepEqual([initial.enabled, initial.account, initial.turnstileSiteKey, initial.email], [true, null, 'site-key', true]);
    assert.deepEqual(initial.providers, [{ key: 'misskey.example', name: 'misskey.example' }]);

    const verified = await page.post('/auth/api/client-id/', { turnstileToken: 'ok', device });
    assert.deepEqual(verified.account, {
      authenticated: true, registered: false, needsUsername: false, hasEmail: false, method: 'client_id', lv: 3,
    });
    assert.match(verified.response.headers.get('set-cookie'), /^WrtAgreementKey=[\w-]{59}; Max-Age=(?:2592000|25919\d\d); Path=\/; HttpOnly; SameSite=Lax$/);
    assert.equal(verified.response.headers.get('cache-control'), 'no-store');
    const previous = page.cookies.get('WrtAgreementKey');

    assert.equal((await page.post('/auth/api/icon/', { image: '' })).error, 'sign_in_required', '正式登録するまで設定できない');
    const { handle } = await page.post('/auth/api/email/register/', { username: 'Alice', email: 'alice@example.com', turnstileToken: 'ok', device });
    const [mail] = await waitMail(1);
    assert.equal(mail.to, 'alice@example.com');
    const code = /[0-9]{8}/.exec(mail.text)[0];
    const registered = await page.post('/auth/api/email/verify/', { handle, code });
    assert.deepEqual(registered.account, {
      authenticated: true, registered: true, username: 'alice', needsUsername: false, hasEmail: true, method: 'email', lv: 3,
    });
    assert.notEqual(page.cookies.get('WrtAgreementKey'), previous);
    assert.equal((await page.post('/auth/api/email/verify/', { handle, code })).error, 'code_invalid');

    // アイコンは大きさの分かるPNGだけを受け付け、公開Actorに載せる。変えるか消すと前の画像は見えなくなる
    const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==', 'base64');
    const large = Buffer.from(png);
    large.writeUInt32BE(257, 16);
    for (const image of ['', '!', Buffer.from('<svg xmlns="http://www.w3.org/2000/svg"/>').toString('base64'), large.toString('base64')])
      assert.equal((await page.post('/auth/api/icon/', { image })).error, 'icon_invalid');
    assert.equal((await page.json('/auth/api/icon/')).path, undefined);
    const { path } = await page.post('/auth/api/icon/', { image: png.toString('base64') });
    assert.equal((await page.json('/auth/api/icon/')).path, path);
    const image = await page.request(path);
    assert.deepEqual([image.headers.get('content-type'), image.headers.get('x-content-type-options')], ['image/png', 'nosniff']);
    assert.deepEqual(Buffer.from(await image.arrayBuffer()), png);
    const changed = await page.post('/auth/api/icon/', { image: png.toString('base64') });
    assert.notEqual(changed.path, path);
    assert.equal((await page.request(path)).status, 404);
    assert.equal((await page.post('/auth/api/icon/remove/')).http, 200);
    assert.equal((await page.request(changed.path)).status, 404);
    assert.equal((await page.request('/auth/icon/x/')).status, 404);

    const token = await page.post('/auth/api/client-tokens/', { turnstileToken: 'ok' });
    assert.match(token.token, /^[\w-]{59}$/);
    const { tokens } = await page.json('/auth/api/client-tokens/');
    assert.deepEqual(tokens.map(item => [item.id, 'token' in item]), [[token.id, false]]);
    assert.equal((await page.post('/auth/api/client-tokens/revoke/', { id: token.id })).revoked, true);

    const { sessions } = await page.json('/auth/api/sessions/');
    assert.deepEqual(sessions.map(item => [item.kind, item.current]), [['web', true]]);
    assert.equal((await page.post('/auth/api/logout/')).http, 200);
    assert.equal(page.cookies.has('WrtAgreementKey'), false);
    assert.equal((await page.json('/auth/api/sessions/')).error, 'sign_in_required');
  });

  test('自サイト以外からの要求、壊れた本文、Turnstileの失敗、未認証の操作を拒否する', async () => {
    const page = open('192.0.2.20');
    const post = (path, options) => page.json(path, { method: 'POST', body: {}, ...options });
    const cross = await post('/auth/api/client-id/', { headers: { Origin: 'https://evil.example' } });
    assert.deepEqual([cross.http, cross.error], [403, 'origin_mismatch']);
    assert.equal((await post('/auth/api/client-id/', { body: [] })).error, 'invalid_body');
    const turnstile = await page.post('/auth/api/client-id/', { turnstileToken: 'bad', device });
    assert.deepEqual([turnstile.http, turnstile.error], [403, 'turnstile_failed']);
    for (const path of ['client-tokens', 'client-tokens/revoke', 'sessions/revoke', 'identities/unlink', 'username', 'icon', 'icon/remove']) {
      const response = await page.post(`/auth/api/${path}/`);
      assert.deepEqual([path, response.http, response.error], [path, 401, 'sign_in_required']);
    }
    page.cookies.set('WrtAgreementKey', 'x'.repeat(59));
    assert.equal((await page.json('/auth/api/session/')).status, 'anonymous');
  });

  test('OAuthはClient-ID認証の後に連携でき、戻り先を自サイトのパスに限る', async () => {
    const page = open('192.0.2.30');
    const signIn = async returnPath => {
      const { url } = await page.post('/auth/api/oauth/start/', { provider: 'misskey.example', returnPath });
      const target = new URL(url);
      assert.equal(target.searchParams.get('redirect_uri'), `${worker().origin}/auth/oauth/misskey.example/callback/`);
      return page.request(`/auth/oauth/misskey.example/callback/?code=code&state=${target.searchParams.get('state')}`);
    };
    const client = await page.request('/auth/oauth/client/');
    assert.equal(client.headers.get('link'), `<${worker().origin}/auth/oauth/misskey.example/callback/>; rel="redirect_uri"`);
    assert.match(await client.text(), /class="u-url p-name"/);

    const refused = await signIn('/news/');
    assert.deepEqual([refused.status, refused.headers.get('location')], [302, '/news/#auth_error=device_verification_required']);

    await page.post('/auth/api/client-id/', { turnstileToken: 'ok', device });
    const linked = await signIn('//evil.example/');
    assert.equal(linked.headers.get('location'), '/#auth=ok&username=nick');
    assert.equal(page.cookies.has('ch3_oauth'), false);
    assert.equal((await page.json('/auth/api/session/')).account.needsUsername, true);
    assert.equal((await page.post('/auth/api/username/', { username: 'nick' })).username, 'nick');

    const { identities } = await page.json('/auth/api/identities/');
    assert.deepEqual(identities.map(item => [item.provider, item.username]), [['misskey.example', 'nick']]);
    const last = await page.post('/auth/api/identities/unlink/', { id: identities[0].id });
    assert.deepEqual([last.http, last.error], [409, 'not_removable']);
    const replayed = await page.request('/auth/oauth/misskey.example/callback/?code=code&state=x');
    assert.equal(replayed.headers.get('location'), '/#auth_error=oauth_failed');
  });
});

describe('Wrangler: 認証の設定が無い環境', () => {
  const worker = useWorker({ kind: 'production' });

  test('状態の取得は無効と答え、認証の操作は503になる', async () => {
    const page = browser(worker().origin, '192.0.2.40');
    assert.equal((await page.json('/auth/api/session/')).enabled, false);
    const response = await page.post('/auth/api/client-id/', { turnstileToken: 'ok', device });
    assert.deepEqual([response.http, response.error], [503, 'unavailable']);
  });
});
