import assert from 'node:assert/strict';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import test, { beforeEach } from 'node:test';
import { JSDOM, VirtualConsole } from 'jsdom';

// ヘッダーのアカウントメニューと、アカウント設定のモーダルを、リンク済みの実モジュールのまま jsdom 上で動かす
// npm pretest が bbsClient/fastLinkJS を実行する
const root = path.resolve(fileURLToPath(new URL('..', import.meta.url)));
const clientOutput = path.join(root, 'ch3-client/target/scala-3.3.8/bbsclient-fastopt');

// 外部への移動は jsdom では起きず、エラーの通知だけが出る
const navigations = [];
const virtualConsole = new VirtualConsole();
virtualConsole.on('jsdomError', error => navigations.push(error.message));
const dom = new JSDOM('<!DOCTYPE html><html><body></body></html>', { url: 'https://board.example/sample/?type=subback', virtualConsole });
const { window } = dom;
for (const [name, value] of Object.entries({
  window, document: window.document, navigator: window.navigator, localStorage: window.localStorage,
  HTMLElement: window.HTMLElement, HTMLIFrameElement: window.HTMLIFrameElement, HTMLInputElement: window.HTMLInputElement,
  Node: window.Node, Event: window.Event, MouseEvent: window.MouseEvent, FormData: window.FormData, DOMParser: window.DOMParser,
  IS_REACT_ACT_ENVIRONMENT: true,
})) Object.defineProperty(globalThis, name, { value, configurable: true, writable: true });

// 端末情報の採取は canvas を使うので、作られた回数で採取したかを確かめる
let fingerprints = 0;
window.HTMLCanvasElement.prototype.getContext = () => { fingerprints += 1; return null; };

const { act, createElement } = await import('react');
const { createRoot, hydrateRoot } = await import('react-dom/client');
const { renderToString } = await import('react-dom/server');
const load = async (name, file) => (await import(pathToFileURL(path.join(clientOutput, file)).href))[name]();
const SiteHeader = await load('SiteHeaderJs', 'island-site-header.js');
const PostingForm = await load('PostingFormJs', 'island-posting-form.js');

const client = { authenticated: true, registered: false, needsUsername: false, hasEmail: false, method: 'client_id', lv: 3 };
const member = { authenticated: true, registered: true, username: 'alice', needsUsername: false, hasEmail: true, method: 'email', lv: 4 };
const sessionOf = (account, extra = {}) => ({
  enabled: true, status: account ? 'active' : 'anonymous', account, turnstileSiteKey: 'site-key', email: true,
  providers: [{ key: 'google', name: 'Google' }, { key: 'misskey.example', name: 'misskey.example' }], ...extra,
});

/** サーバーの代わり。routes の値か関数で応答し、[status, body] で失敗も返せる */
let routes;
let requests;
const reply = (status, body) => ({ ok: status < 400, status, text: async () => JSON.stringify(body) });
const called = key => requests.filter(request => request.key === key);
const mounted = [];

beforeEach(async () => {
  await act(async () => { for (const entry of mounted.splice(0)) entry.unmount(); });
  document.body.innerHTML = '';
  window.history.replaceState(null, '', '/sample/?type=subback');
  navigations.length = 0;
  fingerprints = 0;
  requests = [];
  routes = { 'GET session/': sessionOf(null), 'GET icon/': {} };
  globalThis.fetch = async (url, init = {}) => {
    assert.match(url, /^\/auth\/api\/.+\/$/, '末尾の / まで含めて呼ぶ');
    const key = `${init.method ?? 'GET'} ${url.slice('/auth/api/'.length)}`;
    const body = init.body === undefined ? undefined : JSON.parse(init.body);
    requests.push({ key, body, init });
    const route = routes[key];
    const result = await (typeof route === 'function' ? route(body) : route);
    if (result === undefined) throw new Error(`応答が無い: ${key}`);
    return Array.isArray(result) ? reply(...result) : reply(200, result);
  };
  window.turnstile = {
    count: 0,
    render(element, options) { this.count += 1; options.callback(`ok-${this.count}`); return `widget-${this.count}`; },
    remove() {},
  };
});

const flush = () => act(async () => { await new Promise(resolve => setTimeout(resolve, 10)); });
const dialog = () => document.querySelector('dialog');
const openTab = view => click(dialog().querySelector(`[data-view=${view}]`));
const text = () => dialog()?.textContent ?? '';
const button = (label, scope = document) =>
  [...scope.querySelectorAll('button')].find(item => item.textContent.trim() === label && !item.closest('[hidden]'));

async function click(target) {
  assert.ok(target, '押す要素がある');
  await act(async () => { target.dispatchEvent(new window.MouseEvent('click', { bubbles: true, cancelable: true })); });
  await flush();
}
async function fill(label, value) {
  const field = [...dialog().querySelectorAll('label')].find(item => item.textContent === label);
  const input = document.getElementById(field.htmlFor);
  await act(async () => {
    Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set.call(input, value);
    input.dispatchEvent(new window.Event('input', { bubbles: true }));
  });
  return input;
}
async function submit(selector) {
  await act(async () => { dialog().querySelector(selector).dispatchEvent(new window.Event('submit', { bubbles: true, cancelable: true })); });
  await flush();
}
async function mount(Component, props = {}) {
  const container = document.body.appendChild(document.createElement('div'));
  const reactRoot = createRoot(container);
  mounted.push(reactRoot);
  await act(async () => { reactRoot.render(createElement(Component, props)); });
  await flush();
  return container;
}
const agree = () => click(dialog().querySelector('input[type=checkbox]'));

test('SSR と hydration ではアカウントの表示を出さず、読み込んだ後に出す。認証が無効なら何も出さない', async () => {
  const html = renderToString(createElement(SiteHeader, { boards: [] }));
  assert.doesNotMatch(html, /ログイン|アカウント/);
  const errors = [];
  for (const enabled of [true, false]) {
    routes['GET session/'] = enabled ? sessionOf(null) : { enabled: false };
    const container = document.body.appendChild(document.createElement('div'));
    container.innerHTML = html;
    const header = container.querySelector('header');
    await act(async () => { mounted.push(hydrateRoot(container, createElement(SiteHeader, { boards: [] }), { onRecoverableError: error => errors.push(error) })); });
    await flush();
    assert.equal(container.querySelector('header'), header, 'SSR の要素をそのまま使う');
    assert.equal(button('ログイン', container) !== undefined, enabled);
  }
  assert.deepEqual(errors, []);
});

test('認証のみ: 同意と確認欄が済むまで送れず、二重送信せず、完了すると管理画面に切り替わる', async () => {
  let release;
  routes['POST client-id/'] = () => new Promise(resolve => {
    release = () => { routes['GET session/'] = sessionOf(client); resolve({ account: client }); };
  });
  routes['GET sessions/'] = { sessions: [], limit: 5 };
  const header = await mount(SiteHeader, { boards: [] });
  await click(button('認証・登録', header));
  assert.equal(dialog().getAttribute('aria-labelledby'), dialog().querySelector('h2').id);
  assert.match(text(), /認証のみ/);
  assert.match(text(), /メールアドレスで登録/);
  assert.match(text(), /外部アカウントで登録/);
  assert.match(text(), /User-Agentが変わると/);
  assert.equal(button('認証する').disabled, true);
  await submit('[data-client-id]');
  assert.equal(called('POST client-id/').length, 0);
  await agree();
  assert.equal(fingerprints, 0, '送信するまで端末情報を採取しない');
  await submit('[data-client-id]');
  assert.equal(button('認証中…').disabled, true);
  await submit('[data-client-id]');
  assert.equal(called('POST client-id/').length, 1);
  assert.ok(fingerprints > 0);
  const [{ body, init }] = called('POST client-id/');
  assert.equal(body.turnstileToken, 'ok-1');
  assert.equal(body.device.os, window.navigator.userAgent);
  assert.equal(init.headers['Content-Type'], 'application/json');
  await act(async () => { release(); });
  await flush();
  assert.match(text(), /認証しました/);
  assert.match(text(), /認証のみ/);
  assert.match(text(), /忍法帖 Lv\.3/);
  assert.match(text(), /本登録/);
  assert.ok(button('アカウント設定', header));
});

test('失敗の表示: 拒否と通信の失敗を伝え、確認欄を作り直して送り直せる', async () => {
  const outcomes = [[403, { error: 'turnstile_failed' }], undefined, [429, { error: 'rate_limited' }]];
  routes['POST client-id/'] = () => outcomes.shift();
  await click(button('認証・登録', await mount(SiteHeader, { boards: [] })));
  await agree();
  for (const message of [/人間であることを確認できませんでした/, /通信できませんでした/, /試行回数が多すぎます/]) {
    await submit('[data-client-id]');
    assert.match(dialog().querySelector('[role=alert]').textContent, message);
    assert.equal(button('認証する').disabled, false);
  }
  assert.deepEqual(called('POST client-id/').map(request => request.body.turnstileToken), ['ok-1', 'ok-2', 'ok-3']);
});

test('メールでの登録とログイン: 入力を確かめ、確認コードの誤りの後も入力し直せる', async () => {
  routes['POST email/register/'] = { handle: 'handle-1' };
  routes['POST email/verify/'] = [400, { error: 'code_invalid' }];
  routes['GET sessions/'] = { sessions: [], limit: 5 };
  routes['GET identities/'] = { identities: [] };
  await click(button('認証・登録', await mount(SiteHeader, { boards: [] })));
  await agree();
  await click(dialog().querySelector('input[type=radio][value=Email]'));
  await fill('ユーザーID', 'a!');
  await fill('メールアドレス', 'alice@example.com');
  assert.equal(button('確認コードを送る').disabled, true);
  await fill('ユーザーID', 'alice');
  await submit('[data-email-request]');
  const [{ body }] = called('POST email/register/');
  assert.deepEqual([body.username, body.email, 'device' in body], ['alice', 'alice@example.com', true]);
  assert.match(text(), /正しければ、alice@example.com に確認コードが届きます/);
  await fill('確認コード', '１２３ 45678');
  await submit('[data-email-code]');
  assert.deepEqual(called('POST email/verify/')[0].body, { handle: 'handle-1', code: '12345678' });
  assert.match(text(), /確認コードが違うか、期限が切れています/);
  routes['POST email/verify/'] = () => { routes['GET session/'] = sessionOf(member); return { account: member }; };
  await submit('[data-email-code]');
  assert.match(text(), /@alice/);
  assert.match(text(), /本登録済/);
});

test('ログインでは端末情報を送らない', async () => {
  routes['POST email/login/'] = { handle: 'handle-2' };
  await click(button('ログイン', await mount(SiteHeader, { boards: [] })));
  await fill('ユーザーID', 'alice');
  await fill('メールアドレス', 'alice@example.com');
  await submit('[data-email-request=login]');
  assert.deepEqual(Object.keys(called('POST email/login/')[0].body).sort(), ['email', 'turnstileToken', 'username']);
  assert.equal(fingerprints, 0);
});

test('OAuth では端末情報の採取を始めず、今の画面を戻り先にする', async () => {
  routes['POST oauth/start/'] = { url: 'https://accounts.example/authorize' };
  await click(button('認証・登録', await mount(SiteHeader, { boards: [] })));
  await agree();
  await click(dialog().querySelector('[data-oauth=google]'));
  assert.deepEqual(called('POST oauth/start/')[0].body, { provider: 'google', returnPath: '/sample/?type=subback', link: false });
  assert.equal(fingerprints, 0);
  assert.equal(navigations.length, 1);
  assert.equal(dialog().querySelector('[data-oauth=google]').disabled, true);
});

test('OAuth から戻ると結果を表示し、URL から消す', async () => {
  window.history.replaceState(null, '', '/sample/#auth_error=device_verification_required');
  const header = await mount(SiteHeader, { boards: [] });
  assert.equal(header.contains(dialog()), false, '閉じている左メニューの中に描画しない');
  assert.match(text(), /先に「認証のみ」で認証/);
  assert.equal(window.location.href, 'https://board.example/sample/');
  await click(dialog().querySelector('button[aria-label=閉じる]'));
  assert.equal(dialog(), null);

  document.body.innerHTML = '';
  window.history.replaceState(null, '', '/sample/#auth=ok&username=nick');
  routes['GET session/'] = sessionOf({ ...member, username: undefined, needsUsername: true, hasEmail: false, method: 'oauth' });
  routes['GET sessions/'] = { sessions: [], limit: 5 };
  routes['GET identities/'] = { identities: [{ id: 'i1', provider: 'google', username: 'nick', createdAt: 1 }] };
  routes['POST username/'] = { username: 'nick' };
  await mount(SiteHeader, { boards: [] });
  assert.match(text(), /外部アカウントで認証しました/);
  await submit('[data-username-form]');
  assert.deepEqual(called('POST username/')[0].body, { username: 'nick' });
});

test('ログイン方法: 最後の1つは解除できず、2つ以上あれば確認してから解除する', async () => {
  const identity = (id, provider) => ({ id, provider, username: id, createdAt: 1 });
  routes['GET session/'] = sessionOf({ ...member, hasEmail: false, method: 'oauth' });
  routes['GET sessions/'] = { sessions: [], limit: 5 };
  let identities = [identity('i1', 'google'), identity('i2', 'misskey.example')];
  routes['GET identities/'] = () => ({ identities });
  routes['POST identities/unlink/'] = body => { identities = identities.filter(item => item.id !== body.id); return {}; };
  await click((await mount(SiteHeader, { boards: [] })).querySelector('nav[aria-label=アカウント] button'));
  await openTab('Security');
  await click(dialog().querySelector('[data-identity=i2] button'));
  assert.equal(called('POST identities/unlink/').length, 0, '確認するまで解除しない');
  await click(button('実行する'));
  assert.deepEqual(called('POST identities/unlink/')[0].body, { id: 'i2' });
  assert.equal(dialog().querySelector('[data-identity=i2]'), null);
  assert.equal(dialog().querySelector('[data-identity=i1] button').disabled, true);
  assert.match(text(), /最後のログイン方法は解除できません/);
  routes['POST oauth/start/'] = { url: 'https://accounts.example/authorize' };
  await click(dialog().querySelector('[data-oauth=google]'));
  assert.equal(called('POST oauth/start/')[0].body.link, true);
});

test('アイコン: 正式登録したアカウントだけに出し、読めない画像を断り、確認してから削除する', async () => {
  routes['GET sessions/'] = { sessions: [], limit: 5 };
  routes['GET identities/'] = { identities: [] };
  routes['GET session/'] = sessionOf(client);
  await click((await mount(SiteHeader, { boards: [] })).querySelector('nav[aria-label=アカウント] button'));
  assert.equal(dialog().querySelector('input[type=file]'), null);

  routes['GET session/'] = sessionOf(member);
  let icon = { path: '/auth/icon/a/' };
  routes['GET icon/'] = () => icon;
  routes['POST icon/remove/'] = () => { icon = {}; return {}; };
  await act(async () => { window.dispatchEvent(new window.Event('3ch:auth-changed')); });
  assert.equal(dialog().querySelector('img[alt=今のアイコン]').getAttribute('src'), '/auth/icon/a/');
  const input = dialog().querySelector('input[type=file]');
  let opened = 0;
  input.click = () => { opened += 1; };
  await click(button('画像を変更'));
  assert.equal(opened, 1, 'ボタンからファイルを選ぶ');
  Object.defineProperty(input, 'files', { value: [new window.File(['x'], 'x.txt')], configurable: true });
  window.URL.createObjectURL = () => 'blob:x';
  window.URL.revokeObjectURL = () => {};
  globalThis.URL.createObjectURL = window.URL.createObjectURL;
  const images = [];
  const createElement = document.createElement.bind(document);
  document.createElement = (name, ...rest) => { const made = createElement(name, ...rest); if (name === 'img') images.push(made); return made; };
  await act(async () => { input.dispatchEvent(new window.Event('change', { bubbles: true })); });
  document.createElement = createElement;
  await act(async () => { images[0].dispatchEvent(new window.Event('error')); });
  assert.match(text(), /この画像は使えません/);
  assert.equal(called('POST icon/').length, 0);
  await click(button('アイコンを削除') ?? dialog().querySelector('[aria-label=アイコンを削除]'));
  await click(button('実行する'));
  assert.equal(called('POST icon/remove/').length, 1);
  assert.equal(dialog().querySelector('img[alt=今のアイコン]'), null);
});

const now = Date.now();
const token = (id, state, extra = {}) => ({ id, state, createdAt: now, expiresAt: now + 86400000, userAgent: '', ...extra });

test('専ブラ連携: 平文は発行した直後だけ出し、4つの状態を区別して、トークンとセッションを一緒に読み直す', async () => {
  routes['GET session/'] = sessionOf(member);
  let tokens = [
    token('t1', 'unused'), token('t2', 'linked', { usedAt: now, userAgent: 'Monazilla/1.00 (JaneStyle/4.23)' }),
    token('t3', 'expired'), token('t4', 'revoked'),
  ];
  let sessions = [
    { id: 's1', kind: 'web', userAgent: 'Mozilla/5.0 (Windows NT 10.0) Chrome/140.0 Safari/537.36', createdAt: now, expiresAt: now, current: true },
    { id: 's2', kind: 'client', userAgent: 'Monazilla/1.00 (JaneStyle/4.23)', createdAt: now, expiresAt: now, current: false },
  ];
  routes['GET client-tokens/'] = () => ({ tokens, limit: 2, perUserAgentLimit: 2 });
  routes['GET sessions/'] = () => ({ sessions, limit: 5 });
  routes['POST client-tokens/'] = () => { tokens = [token('t5', 'unused'), ...tokens]; return { id: 't5', token: 'SECRET-TOKEN', expiresAt: now + 86400000 }; };
  routes['POST client-tokens/revoke/'] = body => {
    tokens = tokens.map(item => (item.id === body.id ? { ...item, state: 'revoked' } : item));
    sessions = sessions.filter(item => item.kind === 'web');
    return { revoked: true };
  };
  const logs = [];
  const original = console.log;
  console.log = (...args) => logs.push(args.join(' '));
  try {
    const header = await mount(SiteHeader, { boards: [] });
    await click(button('専ブラ連携管理', header));
    const labels = [...dialog().querySelectorAll('[data-token]')].map(item => [item.dataset.token, item.dataset.tokenState, item.querySelector('span').textContent]);
    assert.deepEqual(labels, [['t1', 'unused', '未使用'], ['t2', 'linked', '連携済み'], ['t3', 'expired', '期限切れ'], ['t4', 'revoked', '失効']]);
    assert.deepEqual(['t1', 't2', 't3', 't4'].map(id => dialog().querySelector(`[data-token=${id}] button`) !== null), [true, true, false, false]);
    assert.match(dialog().querySelector('[data-token-limit]').textContent, /最も古いトークンが失効/);
    assert.match(text(), /トークン（2\/2）/);
    assert.deepEqual([...dialog().querySelectorAll('[data-session]')].map(item => item.dataset.session), ['s2']);

    await click(dialog().querySelector('[data-issue-token]'));
    assert.deepEqual(called('POST client-tokens/')[0].body, { turnstileToken: 'ok-1' });
    const issued = () => dialog()?.querySelector('[data-issued-token] input');
    assert.equal(issued().value, '!#SECRET-TOKEN');
    let copied;
    Object.defineProperty(window.navigator, 'clipboard', { value: { writeText: async value => { copied = value; } }, configurable: true });
    await click(button('コピー'));
    assert.equal(copied, '!#SECRET-TOKEN');
    assert.match(text(), /コピーしました/);
    window.navigator.clipboard.writeText = async () => { throw new Error('denied'); };
    await click(button('コピー'));
    assert.match(text(), /手でコピーしてください/);

    await click(dialog().querySelector('[data-token=t2] button'));
    await click(button('実行する'));
    assert.equal(dialog().querySelector('[data-token=t2]').dataset.tokenState, 'revoked');
    assert.equal(dialog().querySelector('[data-session=s2]'), null, '連携したセッションも消える');

    await click(dialog().querySelector('button[aria-label=閉じる]'));
    await click(button('専ブラ連携管理', header));
    assert.equal(issued(), null, '開き直しても平文を出さない');
    assert.ok(!(window.location.href + JSON.stringify({ ...window.localStorage }) + logs.join()).includes('SECRET-TOKEN'));
  } finally { console.log = original; }
});

test('認証が切れた操作は、ログインの画面に戻して理由を伝える', async () => {
  routes['GET session/'] = sessionOf(member);
  routes['GET identities/'] = { identities: [] };
  routes['GET sessions/'] = { sessions: [
    { id: 's1', kind: 'web', userAgent: 'Firefox/140.0', createdAt: now, expiresAt: now, current: true },
    { id: 's2', kind: 'web', userAgent: 'Firefox/139.0', createdAt: now, expiresAt: now, current: false },
  ], limit: 5 };
  routes['POST sessions/revoke/'] = () => { routes['GET session/'] = sessionOf(null); return [401, { error: 'sign_in_required' }]; };
  routes['GET sessions/'] = Object.assign(routes['GET sessions/']);
  await click((await mount(SiteHeader, { boards: [] })).querySelector('nav[aria-label=アカウント] button'));
  await openTab('Security');
  assert.match(text(), /ログイン中の端末（2\/5）/);
  assert.equal(dialog().querySelector('[data-session=s1] button'), null, 'この端末は一覧の下のボタンでログアウトする');
  await click(dialog().querySelector('[data-session=s2] button'));
  await click(button('実行する'));
  assert.match(text(), /認証の有効期限が切れました/);
  assert.equal(dialog().querySelector('[role=tab][aria-selected=true]').textContent, 'ログイン');
});

test('ログアウト: 全端末は確認してから行い、終わるとヘッダーも未ログインになる', async () => {
  routes['GET session/'] = sessionOf(member);
  routes['GET identities/'] = { identities: [] };
  routes['GET sessions/'] = { sessions: [], limit: 5 };
  routes['POST logout/'] = () => { routes['GET session/'] = sessionOf(null); return {}; };
  const header = await mount(SiteHeader, { boards: [] });
  await click(header.querySelector('nav[aria-label=アカウント] button'));
  await openTab('Security');
  assert.match(text(), /未連携/);
  await click(button('すべての端末からログアウト'));
  assert.equal(called('POST logout/').length, 0);
  await click(button('実行する'));
  assert.deepEqual(called('POST logout/')[0].body, { all: true });
  assert.ok(button('ログイン', header));
});

test('停止中のアカウントにはログアウトだけを出す', async () => {
  routes['GET session/'] = sessionOf(member, { status: 'restricted' });
  await click((await mount(SiteHeader, { boards: [] })).querySelector('nav[aria-label=アカウント] button'));
  assert.match(text(), /焼かれています。。。/);
  assert.equal(dialog().querySelector('[data-session]'), null);
  assert.ok(button('ログアウト', dialog()));
});

test('モーダルは見出しにフォーカスを移し、閉じると開いたボタンに戻す', async () => {
  const header = await mount(SiteHeader, { boards: [] });
  const opener = button('ログイン', header);
  opener.focus();
  await click(opener);
  assert.equal(document.activeElement, dialog().querySelector('h2'));
  await act(async () => { dialog().dispatchEvent(new window.Event('cancel', { cancelable: true })); });
  assert.equal(dialog(), null);
  assert.equal(document.activeElement, opener);
});

test('書き込みフォーム: 拒否されて未認証なら認証の案内を出し、認証すると案内を消して本文を残す', async () => {
  const auth = globalThis.fetch;
  globalThis.fetch = async (url, init) => {
    if (url !== '/test/bbs.cgi') return auth(url, init);
    const html = '<html><head><title>ＥＲＲＯＲ！</title></head><body><!-- 2ch_X:error --><font size="+1" color="#FF0000"><b>ERROR：認証を確認してください。</b></font></body></html>';
    return { headers: { get: name => (name === 'content-type' ? 'text/html;charset=UTF-8' : null) }, arrayBuffer: async () => new TextEncoder().encode(html).buffer };
  };
  const container = await mount(PostingForm, { bbs: 'sample', time: '1', imgurClientId: '', commands: [], threadKey: '1800000001' });
  assert.equal(called('GET session/').length, 0, '拒否されるまで問い合わせない');
  const area = container.querySelector('textarea');
  await act(async () => {
    Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, 'value').set.call(area, '本文');
    area.dispatchEvent(new window.Event('input', { bubbles: true }));
  });
  await click(container.querySelector('button[type=submit]'));
  const lead = container.querySelector('[data-post-sign-in]');
  assert.match(lead.textContent, /入力した内容はそのまま残ります/);
  await click(button('認証・登録', lead));
  assert.equal(dialog().closest('form'), null, 'フォームを入れ子にしない');
  routes['POST client-id/'] = () => { routes['GET session/'] = sessionOf(client); return { account: client }; };
  routes['GET sessions/'] = { sessions: [], limit: 5 };
  await agree();
  await submit('[data-client-id]');
  assert.equal(container.querySelector('[data-post-sign-in]'), null);
  assert.equal(container.querySelector('textarea').value, '本文');
});

test('スレッドフィードの閲覧設定はブラウザだけに保存し、無効な更新間隔は採用しない', async () => {
  routes['GET session/'] = sessionOf(member);
  routes['GET identities/'] = { identities: [] };
  routes['GET sessions/'] = { sessions: [], limit: 5 };
  await click((await mount(SiteHeader, { boards: [] })).querySelector('nav[aria-label=アカウント] button'));
  const count = requests.length;
  const direct = [...dialog().querySelectorAll('label')].find(label => label.textContent.includes('スレッドを直接開く')).querySelector('input');
  const seconds = dialog().querySelector('#feed-seconds');
  assert.equal(direct.checked, false);
  assert.equal(seconds.value, '5');
  await click(direct);
  assert.equal(localStorage.getItem('3ch:feed:direct'), '1');
  await click(direct);
  assert.equal(localStorage.getItem('3ch:feed:direct'), '0');
  await fill('自動更新間隔（秒）', '1');
  for (const value of ['0', '1.5', '3601', '']) {
    await fill('自動更新間隔（秒）', value);
    assert.equal(seconds.getAttribute('aria-invalid'), 'true');
    assert.equal(localStorage.getItem('3ch:feed:seconds'), '1');
  }
  await fill('自動更新間隔（秒）', '3600');
  assert.equal(seconds.getAttribute('aria-invalid'), 'false');
  assert.equal(localStorage.getItem('3ch:feed:seconds'), '3600');
  assert.equal(requests.length, count);
  localStorage.removeItem('3ch:feed:direct');
  localStorage.removeItem('3ch:feed:seconds');
});
