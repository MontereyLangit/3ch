import { describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { browser, device } from './support/browser.js';
import { useWorker } from './support/harness.js';

// アカウント管理・専ブラ連携のモーダルと、管理画面が使う API を、実際のセッションと D1・DO で確かめる
describe('Wrangler: アカウント管理と権限', () => {
  const worker = useWorker({
    kind: 'production',
    main: 'auth-worker.mjs',
    vars: {
      AUTH_SECRET: 'local-integration-auth-secret-0123456789', TURNSTILE_SITE_KEY: 'site-key', TURNSTILE_SECRET_KEY: 'turnstile-secret',
      MISSKEY_HOSTS: 'misskey.example',
    },
  });
  const open = (address, agent) => browser(worker().origin, address, agent);
  const waitMail = async to => {
    const deadline = Date.now() + 10_000;
    for (;;) {
      const mails = (await (await fetch(`${worker().origin}/__test/mails`)).json()).filter(mail => mail.to === to);
      if (mails.length > 0 || Date.now() > deadline) return /[0-9]{8}/.exec(mails.at(-1).text)[0];
      await new Promise(resolve => setTimeout(resolve, 20));
    }
  };
  /** Client-ID認証からメールで正式登録する */
  const register = async (page, username) => {
    await page.post('/auth/api/client-id/', { turnstileToken: 'ok', device });
    const email = `${username}@example.com`;
    const { handle } = await page.post('/auth/api/email/register/', { username, email, turnstileToken: 'ok', device });
    const { account } = await page.post('/auth/api/email/verify/', { handle, code: await waitMail(email) });
    assert.equal(account.registered, true);
  };
  const issue = page => page.post('/auth/api/client-tokens/', { turnstileToken: 'ok' });
  const tokenStates = async page => new Map((await page.json('/auth/api/client-tokens/')).tokens.map(token => [token.id, token.state]));

  test('専ブラトークンの一覧は失効したトークンも状態を付けて返し、上限を超えると古いものを失効させる', async () => {
    const page = open('192.0.2.50');
    await page.post('/auth/api/client-id/', { turnstileToken: 'ok', device });
    const first = await issue(page);
    const list = await page.json('/auth/api/client-tokens/');
    assert.deepEqual([list.limit, list.perUserAgentLimit, list.tokens[0].state], [5, 2, 'unused']);
    assert.ok(!JSON.stringify(list.tokens).includes(first.token));
    assert.equal((await page.json('/auth/api/sessions/')).limit, 5);

    const rest = [];
    for (let index = 0; index < 5; index += 1) rest.push(await issue(page));
    const states = await tokenStates(page);
    assert.equal(states.get(first.id), 'revoked');
    assert.deepEqual(rest.map(token => states.get(token.id)), Array(5).fill('unused'));
    assert.equal((await page.post('/auth/api/client-tokens/revoke/', { id: rest[0].id })).revoked, true);
    assert.equal((await page.post('/auth/api/client-tokens/revoke/', { id: rest[0].id })).revoked, false, '二重に失効させても成功にしない');
    assert.equal((await tokenStates(page)).get(rest[0].id), 'revoked');
  });

  test('失効させたセッションでは操作できず、ほかの端末のセッションは残る', async () => {
    const [first, second] = [open('192.0.2.51'), open('192.0.2.52', 'Mozilla/5.0 Other')];
    await register(first, 'twodevices');
    // 確認メールは同じ宛先に1分に1通なので、2台目は連携した外部アカウントでログインする
    const oauth = async (page, link) => {
      const { url } = await page.post('/auth/api/oauth/start/', { provider: 'misskey.example', returnPath: '/', link });
      return page.request(`/auth/oauth/misskey.example/callback/?code=code&state=${new URL(url).searchParams.get('state')}`);
    };
    for (const [page, link] of [[first, true], [second, false]]) assert.equal((await oauth(page, link)).headers.get('location'), '/#auth=ok');
    assert.equal((await second.json('/auth/api/session/')).account.username, 'twodevices');
    const { sessions } = await first.json('/auth/api/sessions/');
    assert.equal(sessions.length, 2);
    assert.equal((await first.post('/auth/api/sessions/revoke/', { id: sessions.find(session => !session.current).id })).revoked, true);
    assert.equal((await issue(second)).error, 'sign_in_required');
    assert.equal((await first.json('/auth/api/session/')).status, 'active');
    assert.equal((await first.post('/auth/api/logout/', { all: true })).http, 200);
    assert.equal((await first.json('/auth/api/session/')).status, 'anonymous');
  });

  test('管理画面: 権限の無いアカウントを拒否し、付与した権限の板だけを操作できて監査ログに残る', async () => {
    const page = open('192.0.2.53');
    await register(page, 'moderator');
    assert.equal('staff' in (await page.json('/auth/api/session/')).account, false);
    const save = bbs => page.submit(`/admin/board?bbs=${bbs}`, { action: 'save', head: '', settings: `BBS_TITLE=${bbs}` });
    assert.equal((await page.request('/admin/')).status, 401);
    assert.equal(await save('news'), 401);

    const granted = await (await fetch(`${worker().origin}/__test/grant?username=moderator&role=REGULATER&boards=news`)).json();
    assert.equal(granted.granted, 1);
    assert.equal((await page.json('/auth/api/session/')).account.staff, true);
    const top = await page.request('/admin/');
    assert.equal(top.status, 200);
    assert.equal(top.headers.get('referrer-policy'), 'same-origin');
    assert.match(await top.text(), /@moderator/);
    assert.deepEqual([await save('news'), await save('other'), await page.submit('/admin/access', { rules: '' })], [303, 403, 403]);
    assert.equal((await page.request('/admin/board/?bbs=other')).status, 403);
    assert.match(await (await fetch(`${worker().origin}/news/SETTING.TXT`)).text(), /BBS_TITLE=news/);
    const audits = await (await fetch(`${worker().origin}/__test/audits`)).json();
    assert.deepEqual(audits, [{ operation: 'board.save', target_id: 'news', roles: '[{"role":"REGULATER","boards":"news"}]' }]);

    await page.post('/auth/api/logout/');
    assert.equal(await save('news'), 401);
  });
});
