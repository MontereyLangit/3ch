import assert from 'node:assert/strict';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import test, { beforeEach } from 'node:test';
import { JSDOM } from 'jsdom';

// /bbsmenu.html の island（BbsMenuJs）を、リンク済みの実モジュールのままjsdom上で hydrate して動かす
// npm pretest が bbsClient/fastLinkJS を実行する
const root = path.resolve(fileURLToPath(new URL('..', import.meta.url)));
const clientOutput = path.join(root, 'ch3-client/target/scala-3.3.8/bbsclient-fastopt');

// サーバーが返す枠（BbsMenuView の出力と同じ id）
const list = '<div class="bbsmenu"><font size="2"><b>案内</b><br/>\n<a href="https://www.3ch.io/info/">お知らせ</a><br/>\n</font></div>';
const page = '<div class="board-ui public-ui"><honox-island></honox-island><div id="bbsmenu-path"></div>' + list +
  '<div id="bbsmenu-footer"></div><aside><div id="bbsmenu-side"></div></aside></div>';
const props = {
  footerHtml: '<footer>3ch ver 6</footer>',
  header: { boards: [{ url: '/info/', title: 'お知らせ' }] },
};

const { window } = new JSDOM(`<html><body>${page}</body></html>`, { url: 'https://www.3ch.io/bbsmenu.html' });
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
let requests;
let threads;

async function start() {
  assert.equal(renderToString(createElement(Component, props)), '', 'サーバー描画は何も描かない');
  const errors = [];
  await act(async () => {
    roots.push(hydrateRoot(document.querySelector('honox-island'), createElement(Component, props), { onRecoverableError: e => errors.push(e.message) }));
  });
  await act(async () => { await new Promise(resolve => setTimeout(resolve, 20)); });
  assert.deepEqual(errors, [], 'hydration は一致する');
}

const side = () => [...document.querySelectorAll('#bbsmenu-side section')].map(section =>
  [section.querySelector('h2').textContent, ...[...section.querySelectorAll('a')].map(a => [a.getAttribute('href'), a.textContent])]);

beforeEach(async () => {
  await act(async () => { for (const entry of roots.splice(0)) entry.unmount(); });
  document.body.innerHTML = page;
  requests = [];
  const thread = { url: '/test/read.cgi/info/1800000000/', title: '<題名>', count: 12 };
  threads = { trending: [{ ...thread, postedAt: 0 }], recent: [{ ...thread, postedAt: Date.now() - 2 * 3600 * 1000 }] };
  globalThis.fetch = async url => {
    requests.push(url);
    if (url !== '/api/threads/') return { ok: false, status: 404, text: async () => '' };
    return threads ? { ok: true, status: 200, text: async () => JSON.stringify(threads) } : { ok: false, status: 500, text: async () => '' };
  };
});

test('枠の中身と左メニューだけを描画し、専ブラ向けの一覧は読み直しも置き換えもしない', async () => {
  await start();
  assert.equal(document.querySelector('.bbsmenu').outerHTML, document.createRange().createContextualFragment(list).firstChild.outerHTML);
  assert.equal(document.querySelector('#bbsmenu-path').textContent, '３ちゃんねる＞BBS');
  assert.equal(document.querySelector('#bbsmenu-footer').textContent, '3ch ver 6');
  assert.equal(document.querySelector('.left-menu details a[href="/info/"]').textContent, 'お知らせ');
  assert.ok(!requests.some(url => url.includes('bbsmenu')));
});

test('右サイドバーに勢いの強いスレッドと更新の新しいスレッドを出す', async () => {
  await start();
  assert.deepEqual(side(), [
    ['■ トレンド（勢い）', ['/test/read.cgi/info/1800000000/', '<題名> (12)']],
    ['■ 最新スレッドたれ流し中。。。', ['/test/read.cgi/info/1800000000/', '<題名> (12) 2時間']],
  ]);
});

test('スレッドが無いか取得できないときは、右サイドバーに見出しも出さない', async () => {
  threads = { trending: [], recent: [] };
  await start();
  assert.deepEqual(side(), []);
  threads = null;
  await act(async () => { for (const entry of roots.splice(0)) entry.unmount(); });
  await start();
  assert.deepEqual(side(), []);
});
