import assert from 'node:assert/strict';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import test, { beforeEach } from 'node:test';
import { JSDOM } from 'jsdom';

// /bbsmenu.html の専用エントリ（bbsmenu.js）を、リンク済みの実モジュールのままjsdom上で動かす
// npm pretest が bbsClient/fastLinkJS を実行する
const root = path.resolve(fileURLToPath(new URL('..', import.meta.url)));
const clientOutput = path.join(root, 'bbs-client/target/scala-3.3.8/bbsclient-fastopt');

// サーバーが返す BBSMENU の body（BbsMenuView の出力。専ブラが読むのと同じ並び）
const legacyBody =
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

const { act } = await import('react');
const { startBbsMenu } = await import(pathToFileURL(path.join(clientOutput, 'bbsmenu.js')).href);

const query = (selector) => document.querySelector(selector);
const titles = () => [...document.querySelectorAll('.bbsmenu-category h2')].map(h => h.textContent);
const visibleBoards = () => [...document.querySelectorAll('.bbsmenu-category .bbsmenu-boards:not([hidden]) a')].map(a => a.textContent);
const click = (element) => act(async () => { element.dispatchEvent(new window.MouseEvent('click', { bubbles: true, cancelable: true })); });
async function type(value) {
  const input = query('.bbsmenu-search');
  await act(async () => {
    Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set.call(input, value);
    input.dispatchEvent(new window.Event('input', { bubbles: true }));
  });
}

beforeEach(() => {
  window.localStorage.clear();
  document.body.innerHTML = legacyBody;
});

test('専用エントリはサーバーの一覧を読み取り、元の一覧を隠して検索つきの一覧に置き換える', async () => {
  await act(async () => { startBbsMenu(); });
  assert.ok(query('#bbsmenu-root'), '検索つきの一覧を置く');
  assert.equal(query('body > font').hasAttribute('hidden'), true, '元の一覧は残して隠す');
  assert.equal(query('body > font a').getAttribute('href'), 'https://www.3ch.io/', '元の一覧のリンクは変えない');
  assert.deepEqual(titles(), ['▾３ちゃんねる2'], '板の無い「他のサイト」は出さない');
  assert.deepEqual(visibleBoards(), ['サンプル板', 'ニュース速報']);
  assert.equal(query('.bbsmenu-lead a').getAttribute('target'), '_blank');
  assert.match(query('.bbsmenu-notice').textContent, /更新日 2026\/10\/5/);
  const before = document.body.innerHTML;
  await act(async () => { startBbsMenu(); });
  assert.equal(document.body.innerHTML, before, '二度呼んでも二重に置かない');
});

test('検索: 全角半角・カナの違いを無視して絞り込み、件数と該当なしを知らせる', async () => {
  await act(async () => { startBbsMenu(); });
  await type('ＮＥＷＳ');
  assert.deepEqual(visibleBoards(), ['ニュース速報']);
  assert.equal(query('.bbsmenu-status').textContent, '1 件');
  await type('ありません');
  assert.equal(query('.bbsmenu-status').textContent, '該当する板がありません');
  assert.deepEqual(titles(), []);
  await type('');
  assert.deepEqual(visibleBoards(), ['サンプル板', 'ニュース速報']);
});

test('カテゴリの開閉: 見出しで閉じ、状態を保存して次回も復元する。検索中は閉じていても一致を見せる', async () => {
  await act(async () => { startBbsMenu(); });
  const heading = query('.bbsmenu-heading');
  assert.equal(heading.getAttribute('aria-expanded'), 'true');
  await click(heading);
  assert.equal(heading.getAttribute('aria-expanded'), 'false');
  assert.deepEqual(visibleBoards(), []);
  assert.equal(window.localStorage.getItem('3ch:bbsmenu:collapsed'), '３ちゃんねる');
  await type('サンプル');
  assert.deepEqual(visibleBoards(), ['サンプル板'], '検索中は開く');
  await type('');
  assert.equal(query('.bbsmenu-all').textContent, 'すべて開く');
  await click(query('.bbsmenu-all'));
  assert.equal(heading.getAttribute('aria-expanded'), 'true');
  assert.equal(window.localStorage.getItem('3ch:bbsmenu:collapsed'), '');
  await click(query('.bbsmenu-all'));
  assert.equal(heading.getAttribute('aria-expanded'), 'false');
  assert.equal(window.localStorage.getItem('3ch:bbsmenu:collapsed'), '３ちゃんねる');
});
