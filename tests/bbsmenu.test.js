import assert from 'node:assert/strict';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import test, { beforeEach } from 'node:test';
import { JSDOM } from 'jsdom';

// /bbsmenu.html の island（BbsMenuJs）を、リンク済みの実モジュールのままjsdom上で hydrate して動かす
// npm pretest が bbsClient/fastLinkJS を実行する
const root = path.resolve(fileURLToPath(new URL('..', import.meta.url)));
const clientOutput = path.join(root, 'bbs-client/target/scala-3.3.8/bbsclient-fastopt');

// サーバーが返す BBSMENU の body（BbsMenuView の出力。専ブラが読むのと同じ並び）
const island = '<honox-island component-name="/app/islands/bbs-menu.tsx" data-serialized-props="{}"></honox-island>';
const legacyBody = island +
  '<font size="2"><a href="https://www.3ch.io/" target="_blank">3chの入口</a><br/>' +
  '<a href="https://wiki.3chbbs.com/" target="_blank">3ch Wiki</a><br/><br/><br/><b>３ちゃんねる</b><br/>\n' +
  '<a href="https://www.3ch.io/sample/">サンプル板</a><br/>\n<a href="https://www.3ch.io/news/">ニュース速報</a><br/>\n' +
  '<br/><br/><b>他のサイト</b><br/><br/>更新日 2026/10/5</font>';

const dom = new JSDOM(`<html><head></head><body>${legacyBody}</body></html>`, { url: 'https://www.3ch.io/bbsmenu.html' });
const { window } = dom;
const shared = {
  window, document: window.document, navigator: window.navigator, localStorage: window.localStorage,
  HTMLElement: window.HTMLElement, HTMLInputElement: window.HTMLInputElement, Node: window.Node, Event: window.Event,
  MouseEvent: window.MouseEvent, IS_REACT_ACT_ENVIRONMENT: true,
};
for (const [key, value] of Object.entries(shared)) {
  Object.defineProperty(globalThis, key, { value, configurable: true, writable: true });
}

const { act, createElement } = await import('react');
const { hydrateRoot } = await import('react-dom/client');
const { renderToString } = await import('react-dom/server');
const { BbsMenuJs } = await import(pathToFileURL(path.join(clientOutput, 'island-bbs-menu.js')).href);
const Component = BbsMenuJs();
const roots = [];

// SSR と同じ空の island に hydrate し、スタイルシートの読み込み完了（jsdom は読み込まないので load を送る）まで進める
async function start({ loaded = true } = {}) {
  const container = document.querySelector('honox-island');
  assert.equal(renderToString(createElement(Component, {})), '', 'サーバー描画は何も描かない');
  const errors = [];
  await act(async () => { roots.push(hydrateRoot(container, createElement(Component, {}), { onRecoverableError: e => errors.push(e.message) })); });
  assert.deepEqual(errors, [], 'hydration は一致する');
  const link = document.querySelector('head link[rel=stylesheet]');
  if (loaded && link) await act(async () => { link.dispatchEvent(new window.Event('load')); });
  return link;
}

const query = (selector) => document.querySelector(selector);
const titles = () => [...document.querySelectorAll('section h2')].map(h => h.textContent);
const visibleBoards = () => [...document.querySelectorAll('section ul:not([hidden]) a')].map(a => a.textContent);
const click = (element) => act(async () => { element.dispatchEvent(new window.MouseEvent('click', { bubbles: true, cancelable: true })); });
async function type(value) {
  const input = query('input[type=search]');
  await act(async () => {
    Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set.call(input, value);
    input.dispatchEvent(new window.Event('input', { bubbles: true }));
  });
}

beforeEach(async () => {
  await act(async () => { for (const root of roots.splice(0)) root.unmount(); });
  window.localStorage.clear();
  document.head.innerHTML = '';
  document.body.innerHTML = legacyBody;
});

test('island は hydrate 後に Tailwind を読み込み、完了したら元の一覧を隠して検索つきの一覧に置き換える', async () => {
  const link = await start({ loaded: false });
  assert.equal(link.getAttribute('href'), '/static/assets/client.css');
  assert.equal(query('body > font').hasAttribute('hidden'), false, 'スタイルシートが届くまでは元の一覧のまま');
  assert.equal(query('input[type=search]'), null);
  await act(async () => { link.dispatchEvent(new window.Event('load')); });
  assert.equal(query('body > font').hasAttribute('hidden'), true, '元の一覧は残して隠す');
  assert.equal(query('body > font a').getAttribute('href'), 'https://www.3ch.io/', '元の一覧のリンクは変えない');
  assert.deepEqual(titles(), ['▾３ちゃんねる2'], '板の無い「他のサイト」は出さない');
  assert.deepEqual(visibleBoards(), ['サンプル板', 'ニュース速報']);
  assert.equal(query('ul a[target=_blank]').textContent, '3chの入口');
  assert.match(query('p.mt-4').textContent, /更新日 2026\/10\/5/);
});

test('island は板を読み取れなければ何もせず、元の一覧もスタイルシートもそのまま', async () => {
  document.body.innerHTML = island + '<font size="2">何もありません</font>';
  const link = await start();
  assert.equal(link, null);
  assert.equal(query('body > font').hasAttribute('hidden'), false);
});

test('検索: 全角半角・カナの違いを無視して絞り込み、件数と該当なしを知らせる', async () => {
  await start();
  await type('ＮＥＷＳ');
  assert.deepEqual(visibleBoards(), ['ニュース速報']);
  assert.equal(query('[role=status]').textContent, '1 件');
  await type('ありません');
  assert.equal(query('[role=status]').textContent, '該当する板がありません');
  assert.deepEqual(titles(), []);
  await type('');
  assert.deepEqual(visibleBoards(), ['サンプル板', 'ニュース速報']);
});

test('カテゴリの開閉: 見出しで閉じ、状態を保存して次回も復元する。検索中は閉じていても一致を見せる', async () => {
  await start();
  const heading = query('section h2 button');
  assert.equal(heading.getAttribute('aria-expanded'), 'true');
  await click(heading);
  assert.equal(heading.getAttribute('aria-expanded'), 'false');
  assert.deepEqual(visibleBoards(), []);
  assert.equal(window.localStorage.getItem('3ch:bbsmenu:collapsed'), '３ちゃんねる');
  await type('サンプル');
  assert.deepEqual(visibleBoards(), ['サンプル板'], '検索中は開く');
  await type('');
  assert.equal(query('input[type=search]').nextElementSibling.textContent, 'すべて開く');
  await click(query('input[type=search]').nextElementSibling);
  assert.equal(heading.getAttribute('aria-expanded'), 'true');
  assert.equal(window.localStorage.getItem('3ch:bbsmenu:collapsed'), '');
  await click(query('input[type=search]').nextElementSibling);
  assert.equal(heading.getAttribute('aria-expanded'), 'false');
  assert.equal(window.localStorage.getItem('3ch:bbsmenu:collapsed'), '３ちゃんねる');
});
