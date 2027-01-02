import assert from 'node:assert/strict';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import test, { beforeEach, after } from 'node:test';
import { IDBFactory } from 'fake-indexeddb';
import { JSDOM } from 'jsdom';

// 板topのIslandを、リンク済みの実モジュールのままjsdom上で動かす
// npm pretest が bbsClient/fastLinkJS を実行する
const root = path.resolve(fileURLToPath(new URL('..', import.meta.url)));
const clientOutput = path.join(root, 'ch3-client/target/scala-3.3.8/bbsclient-fastopt');

// react-dom は読み込み時に window の有無を見るため、import より前にグローバルを用意する
const dom = new JSDOM('<!DOCTYPE html><html><body></body></html>', { url: 'https://board.example/sample/' });
const { window } = dom;
const shared = {
  window, document: window.document, navigator: window.navigator, localStorage: window.localStorage,
  HTMLElement: window.HTMLElement, HTMLIFrameElement: window.HTMLIFrameElement, HTMLDivElement: window.HTMLDivElement, HTMLDialogElement: window.HTMLDialogElement, HTMLButtonElement: window.HTMLButtonElement, HTMLInputElement: window.HTMLInputElement, HTMLTextAreaElement: window.HTMLTextAreaElement,
  Node: window.Node, Event: window.Event, CustomEvent: window.CustomEvent, MouseEvent: window.MouseEvent, FormData: window.FormData, File: window.File, DOMParser: window.DOMParser,
  IS_REACT_ACT_ENVIRONMENT: true,
};
for (const [key, value] of Object.entries(shared)) {
  Object.defineProperty(globalThis, key, { value, configurable: true, writable: true });
}
window.performance.getEntriesByType = () => [];
window.indexedDB = new IDBFactory();

const { act, createElement } = await import('react');
const { createRoot, hydrateRoot } = await import('react-dom/client');
const { renderToString } = await import('react-dom/server');
const islandModules = {
  SiteHeaderJs: 'island-site-header.js',
  BoardDetailsJs: 'island-board-details.js',
  PostingFormJs: 'island-posting-form.js',
  ThreadListJs: 'island-thread-list.js',
  FeedJs: 'island-feed.js',
  ThreadViewJs: 'island-thread-view.js',
};
const client = Object.fromEntries(await Promise.all(Object.entries(islandModules).map(async ([name, file]) => {
  const exports = await import(pathToFileURL(path.join(clientOutput, file)).href);
  return [name, exports[name]()];
})));

const scrollIntoViewCalls = [];
window.HTMLElement.prototype.scrollIntoView = function (options) { scrollIntoViewCalls.push({ element: this, options }); };
Object.defineProperty(window.HTMLElement.prototype, 'offsetHeight', {
  get() { return this.tagName === 'HEADER' ? 64 : 0; }, configurable: true,
});

const mounted = [];
after(async () => { await act(async () => { for (const entry of mounted.splice(0)) entry.unmount(); }); });
beforeEach(async () => {
  await act(async () => { for (const entry of mounted.splice(0)) entry.unmount(); });
  document.body.innerHTML = '';
  window.localStorage.clear();
  await seenStore('clear');
  window.performance.getEntriesByType = () => [];
  scrollIntoViewCalls.length = 0;
  Object.defineProperty(window, 'scrollY', { value: 0, configurable: true });
});

// ここまで読んだ（IndexedDB）
const seenDatabase = new Promise((resolve, reject) => {
  const request = window.indexedDB.open('3ch', 1);
  request.onupgradeneeded = () => request.result.createObjectStore('seenThreads');
  request.onsuccess = () => resolve(request.result);
  request.onerror = () => reject(request.error);
});
const seenStore = async (method, ...args) => {
  const store = (await seenDatabase).transaction('seenThreads', 'readwrite').objectStore('seenThreads');
  return new Promise((resolve, reject) => {
    const request = store[method](...args);
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
};
const putSeen = (id, count) => seenStore('put', count, `sample/${id}`);
const getSeen = async id => { await flush(); return seenStore('get', `sample/${id}`); };

async function mount(Component, props, parent = document.body) {
  const container = parent.appendChild(document.createElement('div'));
  const reactRoot = createRoot(container);
  mounted.push(reactRoot);
  await act(async () => { reactRoot.render(createElement(Component, props)); });
  return container;
}

const flush = () => act(async () => { await new Promise(resolve => setTimeout(resolve, 20)); });
const query = (selector, scope = document) => scope.querySelector(selector);

function setValue(element, value) {
  const proto = element instanceof window.HTMLTextAreaElement ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
  Object.getOwnPropertyDescriptor(proto, 'value').set.call(element, value);
}

async function type(selector, value) {
  const element = query(selector);
  await act(async () => {
    setValue(element, value);
    element.dispatchEvent(new window.Event('input', { bubbles: true }));
  });
}

const click = (element, init = {}) => act(async () => {
  element.dispatchEvent(new window.MouseEvent('click', { bubbles: true, cancelable: true, ...init }));
});

// ---------------------------------------------------------------- スレ一覧（ThreadListJs）

const subjectText = '1800000001.dat<>実スレ &amp; <b> (3)\n1800000002.dat<>次の話題 (7)\n9240000001.dat<>共通のお知らせ (12)\n';
const listProps = { bbs: 'sample', subjectText, query: '', sort: 'new', now: 1800000100000 };

const feedProps = { ...listProps, title: 'テスト板', headText: '', tab: 'latest', postCount: 3,
  postingForm: { bbs: 'sample', time: '1800000100', imgurClientId: '', commands: [] } };

function sjis(...parts) {
  return Buffer.concat(parts.map(part => (typeof part === 'string' ? Buffer.from(part, 'latin1') : Buffer.from(part))));
}
// 「日本語」の Shift_JIS（「新」は 0x90 0x56）
const NIHONGO = [0x93, 0xfa, 0x96, 0x7b, 0x8c, 0xea];

function subjectResponse(buffer) {
  return { ok: true, status: 200, arrayBuffer: async () => buffer.buffer.slice(buffer.byteOffset, buffer.byteOffset + buffer.byteLength) };
}

test('フィードは先頭と最新レスを表示し、途中のレスを展開できる', async () => {
  const dat = Array.from({ length: 14 }, (_, i) => `name<><>date<>msg${i + 1}&lt;b&gt;<>topic\n`).join('');
  globalThis.fetch = async url => {
    assert.equal(url, '/sample/dat/1800000001.dat');
    return subjectResponse(sjis(dat));
  };
  await mount(client.FeedJs, { ...feedProps, subjectText: '1800000001.dat<>topic (14)\n' });
  await flush();
  const messages = () => [...document.querySelectorAll('.thread .message')].map(m => m.textContent);
  assert.deepEqual(messages(), ['msg1<b>', 'msg12<b>', 'msg13<b>', 'msg14<b>']);
  assert.equal(query('.thread .message b'), null);
  await click(query('.skip button'));
  assert.equal(messages().length, 14);
  assert.equal(query('.skip'), null);
  assert.equal(query('.thread textarea').rows, 1);
  await click(query('.feed-title button'));
  assert.equal(query('.thread'), null);
  await click(query('.feed-action'));
  await flush();
  assert.equal(messages().length, 4);
});

// 画面に入ったスレが既読になるまで待つ
const dwell = () => act(async () => { await new Promise(resolve => setTimeout(resolve, 600)); });
// 画面の出入りをテストから起こす IntersectionObserver
function observeCards() {
  const cards = new Map();
  globalThis.IntersectionObserver = class {
    constructor(callback) { this.callback = callback; }
    observe(target) { this.target = target; cards.set(target, this); }
    disconnect() { cards.delete(this.target); }
  };
  return (target, isIntersecting) => act(async () => { cards.get(target).callback([{ isIntersecting }], cards.get(target)); });
}

const datOf = count => sjis(Array.from({ length: count }, (_, i) => `name<><>date<>msg${i + 1}<>topic\n`).join(''));
const numbersIn = selector => [...document.querySelectorAll(`${selector} .message`)].map(m => Number(m.textContent.slice(3)));

test('フィードは未読のレスの最初と最後を出し、間をボタンで開く。設定で止められる', async () => {
  globalThis.fetch = async () => subjectResponse(datOf(180));
  const props = { ...feedProps, subjectText: '1800000001.dat<>topic (180)\n' };
  await putSeen('1800000001', 160);
  await mount(client.FeedJs, props);
  await flush();
  assert.deepEqual(numbersIn('.thread'), [1, 160, 161, 162, 163, 178, 179, 180]);
  assert.match(query('.skip').textContent, /158レス省略/);
  assert.equal(query('.readline').textContent, 'ここまで読んだ');
  assert.match(query('.readline').previousElementSibling.textContent, /msg160/);
  assert.match(query('.readline').nextElementSibling.textContent, /msg161/);
  await dwell();
  assert.equal(await getSeen('1800000001'), 180);
  await click([...document.querySelectorAll('.thread button')].find(b => b.textContent === '▼ 省略された14レスを表示'));
  assert.deepEqual(numbersIn('.thread'), [1, ...Array.from({ length: 21 }, (_, i) => 160 + i)]);
  await putSeen('1800000001', 160);
  window.localStorage.setItem('3ch:feed:unread', '0');
  document.body.innerHTML = '';
  await mount(client.FeedJs, props);
  await flush();
  assert.deepEqual(numbersIn('.thread'), [1, 178, 179, 180]);
  assert.equal(query('.readline'), null);
});

test('フィードは画面に入ったスレだけを既読にし、すぐに画面から出たスレは既読にしない', async () => {
  globalThis.fetch = async () => subjectResponse(datOf(20));
  const scroll = observeCards();
  try {
    await mount(client.FeedJs, { ...feedProps, subjectText: '1800000001.dat<>a (20)\n1800000002.dat<>b (20)\n1800000003.dat<>c (20)\n' });
    await flush();
    const cards = [...document.querySelectorAll('.thread')];
    await scroll(cards[0], true);
    await scroll(cards[1], true);
    await scroll(cards[1], false);
    await dwell();
    assert.equal(await getSeen('1800000001'), 20);
    assert.equal(await getSeen('1800000002'), undefined);
    assert.equal(await getSeen('1800000003'), undefined);
    await scroll(cards[2], true);
    await dwell();
    assert.equal(await getSeen('1800000003'), 20);
  } finally {
    delete globalThis.IntersectionObserver;
  }
});

test('フィードは初めて出したスレも既読にし、表示中に付いたレスの前に「ここまで読んだ」を出す', async () => {
  let count = 20;
  globalThis.fetch = async url => subjectResponse(url.endsWith('subject.txt') ? sjis(`1800000001.dat<>topic (${count})\n`) : datOf(count));
  const tick = window.setInterval;
  let refresh;
  window.setInterval = action => { refresh = action; return 0; };
  Object.defineProperty(document, 'hidden', { value: false, configurable: true });
  try {
    await mount(client.FeedJs, { ...feedProps, subjectText: '1800000001.dat<>topic (20)\n' });
    await flush();
    await dwell();
    assert.equal(await getSeen('1800000001'), 20);
    assert.equal(query('.readline'), null);
    count = 21;
    await act(async () => { refresh(); });
    await flush();
    await flush();
    assert.deepEqual(numbersIn('.thread'), [1, 19, 20, 21]);
    assert.match(query('.readline').nextElementSibling.textContent, /msg21/);
    await dwell();
    assert.equal(await getSeen('1800000001'), 21);
  } finally {
    window.setInterval = tick;
    delete document.hidden;
  }
});

test('フィードのスレはウィンドウでスレッド本体だけを開き、同じスレの範囲のリンクもその中で開く', async () => {
  globalThis.fetch = async () => subjectResponse(datOf(120));
  await mount(client.FeedJs, { ...feedProps, subjectText: '1800000001.dat<>topic (120)\n1800000002.dat<>other (120)\n' });
  await flush();
  const links = [...document.querySelectorAll('a.thread-link')];
  links[0].focus();
  await click(links[0]);
  await flush();
  const dialog = () => query('.window[role=dialog]');
  assert.equal(document.getElementById(dialog().getAttribute('aria-labelledby')).textContent, 'topic');
  assert.equal(query('iframe, .left-menu, .side-panel'), null);
  assert.equal(numbersIn('.window').length, 120);
  assert.equal(document.activeElement.getAttribute('aria-label'), '閉じる');
  assert.equal(await getSeen('1800000001'), 120);
  await click(query('.window a[href$="/1-100"]'));
  assert.deepEqual([numbersIn('.window').length, numbersIn('.window').at(-1)], [100, 100]);
  await click(links[1]);
  await flush();
  assert.equal(document.querySelectorAll('.window').length, 1, '開くウィンドウは1つだけ');
  await act(async () => { document.dispatchEvent(new window.KeyboardEvent('keydown', { key: 'Escape' })); });
  assert.equal(dialog(), null);
});

test('スレ一覧: subject を描画し、全板共通スレとエスケープ・リンクを保つ', async () => {
  await mount(client.ThreadListJs, listProps);
  const rows = [...document.querySelectorAll('[data-thread-key]')];
  assert.deepEqual(rows.map(row => row.dataset.threadKey), ['924/9240000001', 'sample/1800000001', 'sample/1800000002']);
  assert.equal(query('[data-thread-key="sample/1800000001"] a').textContent, '実スレ & <b>');
  assert.equal(query('[data-thread-key="sample/1800000001"] a').getAttribute('href'), '/test/read.cgi/sample/1800000001/');
  assert.equal(query('[data-thread-key="924/9240000001"]').dataset.common, 'true');
  assert.match(query('[data-thread-key="sample/1800000001"] .created').textContent, /^2027\/01\/15 \d\d:\d\d$/);
  assert.equal(query('[data-board-reload]').textContent, 'リロード');
  const icon = query('[data-board-reload] img');
  assert.equal(icon.getAttribute('src'), '/static/reload.svg');
  assert.equal(icon.getAttribute('alt'), '');
});

test('スレ一覧: 未実装の表示を出さず、検索とレス数順を適用する', async () => {
  await mount(client.ThreadListJs, listProps);
  assert.doesNotMatch(query('#thread-list').textContent, /Coming Soon…|最終更新/);
  document.body.innerHTML = '';
  await mount(client.ThreadListJs, { ...listProps, sort: 'res' });
  const keys = [...document.querySelectorAll('.thread-list [data-thread-key]')].map(row => row.dataset.threadKey);
  assert.deepEqual(keys, ['sample/1800000002', 'sample/1800000001']);
  document.body.innerHTML = '';
  await mount(client.ThreadListJs, { ...listProps, query: '実スレ &' });
  assert.deepEqual([...document.querySelectorAll('.thread-list [data-thread-key]')].map(row => row.dataset.threadKey), ['sample/1800000001']);
});

test('スレ閲覧履歴は左クリックと中クリックで記録し、右クリックでは記録しない', async () => {
  await putSeen('1800000001', 1);
  await mount(client.ThreadListJs, listProps);
  await flush();
  const row = query('[data-thread-key="sample/1800000001"]');
  assert.equal(query('.new', row).textContent, '+2');
  assert.equal(query('[data-thread-key="sample/1800000002"] .new').textContent, '', '保存が無い行はバッジなし');
  const link = query('a.thread-link', row);
  await act(async () => { link.dispatchEvent(new window.MouseEvent('auxclick', { bubbles: true, button: 2 })); });
  assert.equal(await getSeen('1800000001'), 1);
  await act(async () => { link.dispatchEvent(new window.MouseEvent('auxclick', { bubbles: true, button: 1 })); });
  assert.equal(await getSeen('1800000001'), 3);
  await putSeen('1800000001', 1);
  await click(link);
  assert.equal(await getSeen('1800000001'), 3);
});

test('リロードは subject.txt（Shift_JIS）で一覧だけ差し替え、開閉・既読バッジを維持する', async () => {
  await putSeen('1800000001', 3);
  await mount(client.ThreadListJs, listProps);
  await flush();
  query('.common-threads').open = true;
  const requests = [];
  let release;
  globalThis.fetch = (url, init) => new Promise(resolve => {
    requests.push({ url, init });
    release = () => resolve(subjectResponse(sjis('1800000001.dat<>', NIHONGO, ' (8)\n\n  \n1800000003.dat<>', [0x90, 0x56], '&#128512; (1)\n9240000001.dat<>notice (13)\n')));
  });
  const button = query('[data-board-reload]');
  await click(button);
  assert.equal(button.disabled, true);
  assert.equal(query('[data-board-reload-status]').textContent, '更新中…');
  await act(async () => { release(); await new Promise(resolve => setTimeout(resolve, 20)); });
  assert.equal(requests[0].url, '/sample/subject.txt');
  assert.equal(requests[0].init.cache, 'no-store');
  assert.equal(query('[data-thread-key="sample/1800000001"] a').textContent, '日本語');
  assert.equal(query('[data-thread-key="sample/1800000003"] a').textContent, '新😀', '非 Shift_JIS 文字は数値参照から戻る');
  assert.equal(query('[data-thread-key="sample/1800000002"]'), null);
  assert.equal(query('.common-threads').open, true, '開いた共通スレは維持');
  assert.equal(query('[data-thread-key="sample/1800000001"] .new').textContent, '+5');
  assert.equal(button.disabled, false);
  assert.equal(query('[data-board-reload-status]').textContent, '');
  await click(query('[data-thread-key="sample/1800000001"] a.thread-link'));
  assert.equal(await getSeen('1800000001'), 8);
});

test('リロード失敗時は一覧を変えずエラーを表示する', async () => {
  await mount(client.ThreadListJs, listProps);
  const before = query('#thread-list .subback').innerHTML;
  const failures = [async () => ({ ok: false, status: 500, arrayBuffer: async () => new ArrayBuffer(0) }), async () => { throw new Error('offline'); }];
  for (const fetcher of failures) {
    globalThis.fetch = fetcher;
    await click(query('[data-board-reload]'));
    await flush();
    assert.equal(query('[data-board-reload-status]').textContent, '更新できませんでした');
    assert.equal(query('#thread-list .subback').innerHTML, before);
    assert.equal(query('[data-board-reload]').disabled, false);
  }
});

// ---------------------------------------------------------------- ヘッダー（SiteHeaderJs）

const headerProps = { boards: [{ url: '/news/', title: 'ニュース速報' }] };

async function mountHeader() {
  const board = document.body.appendChild(document.createElement('div'));
  board.className = 'board-ui';
  const search = board.appendChild(document.createElement('input'));
  search.id = 'board-search';
  await mount(client.SiteHeaderJs, headerProps, board);
  return { board, search, header: query('header', board) };
}

test('左メニューは狭い画面で外側のクリックと Escape で閉じる', async () => {
  const { board, header } = await mountHeader();
  const tab = query('.left-menu-tab', header);
  await click(tab);
  assert.ok(header.classList.contains('menu-open'));
  await click(board);
  assert.ok(!header.classList.contains('menu-open'));
  await click(tab);
  await act(async () => { document.dispatchEvent(new window.KeyboardEvent('keydown', { key: 'Escape' })); });
  assert.ok(!header.classList.contains('menu-open'));
});

test('左メニューの板一覧はサーバーが描画し、検索は検索欄のある画面だけに出す', async () => {
  const html = renderToString(createElement(client.SiteHeaderJs, headerProps));
  assert.match(html, /<a href="\/news\/"[^>]*>ニュース速報<\/a>/);
  assert.doesNotMatch(html, /#board-search/);
  assert.match(html, /href="\/bbsmenu\.html"[^>]*>BBSMENU<\/a>/);
  assert.match(html, /href="\/guide\/"[^>]*>使 い 方 ＆ 注 意<\/a>/);
  assert.match(html, /<details open=""><summary[^>]*>板一覧<\/summary>/);
  const requests = [];
  globalThis.fetch = async url => { requests.push(url); return { ok: false }; };
  const page = document.body.appendChild(document.createElement('div'));
  page.className = 'public-ui';
  await mount(client.SiteHeaderJs, headerProps, page);
  assert.equal(query('a[href="#board-search"]', page), null);
  assert.ok(!requests.some(url => /bbsmenu|\/api\/boards/.test(url)), '板一覧は取得しない');
});

test('ヘッダーの検索リンクは入力欄へフォーカスを移してスクロールする', async () => {
  const { search, header } = await mountHeader();
  const details = document.createElement('details');
  search.replaceWith(details);
  details.appendChild(search);
  const event = new window.MouseEvent('click', { bubbles: true, cancelable: true });
  await act(async () => { query('a[href="#board-search"]', header).dispatchEvent(event); });
  assert.equal(event.defaultPrevented, true);
  assert.equal(details.open, true);
  assert.equal(document.activeElement, search);
  assert.equal(scrollIntoViewCalls.length, 1);
  assert.equal(scrollIntoViewCalls[0].element, search);
  assert.equal(scrollIntoViewCalls[0].options.block, 'start');
});

// ---------------------------------------------------------------- 板の開閉パネル（BoardDetailsJs）

const detailsProps = { bbs: 'sample', headText: '<b>ルール</b>', settingsText: 'BBS_TITLE=テスト\nBBS_NONAME_NAME=名無し',
  postingForm: { bbs: 'sample', time: '1', imgurClientId: '', commands: [] } };

test('板情報のボタンは、選んだ内容だけを共通モーダルで開く', async () => {
  await mount(client.BoardDetailsJs, detailsProps);
  const open = label => click([...document.querySelectorAll('.board-details button')].find(button => button.textContent === `▸ ${label}`));
  const close = () => click(query('dialog [aria-label="閉じる"]'));
  assert.equal(query('dialog'), null);
  await open('板概要・ローカルルール');
  assert.equal(query('dialog h2').textContent, '板概要・ローカルルール');
  assert.equal(query('dialog b').textContent, 'ルール');
  await close();
  assert.equal(query('dialog'), null);
  await open('板設定');
  assert.equal(query('dialog pre').textContent, 'BBS_TITLE=テスト\nBBS_NONAME_NAME=名無し');
  assert.equal(query('dialog a').getAttribute('href'), '/sample/SETTING.TXT');
  await close();
  await open('新規スレッド作成');
  assert.equal(query('dialog form.posting-form').dataset.draftKey, 'sample/new');
});

// ---------------------------------------------------------------- 書き込みフォーム（PostingFormJs）

const formProps = { bbs: 'sample', time: '1800000100', imgurClientId: 'cid', commands: [
  { text: '!cmd', label: 'cmd', field: 'MESSAGE', description: 'コマンド' },
  { text: 'sage', label: 'sage', field: 'mail', description: 'sage' },
] };
const field = name => query(`[name="${name}"]`);
const DRAFT = '3ch:draft:sample/new';

const mountForm = async (props = formProps) => mount(client.PostingFormJs, props);

const POSTED_HTML = '<html><head><title>書きこみました。</title><meta content="5;URL=/test/read.cgi/sample/1800000999/" http-equiv="refresh"></head><body>書きこみが終わりました。</body></html>';
const ERROR_HTML = '<html><head><title>ＥＲＲＯＲ！</title></head><body><span><!-- 2ch_X:error --></span><font size="+1" color="#FF0000"><b>ERROR: 本文が長すぎます。<br>too long</b></font><ul>x</ul></body></html>';
const COOKIE_HTML = '<html><head><title>■ 書き込み確認 ■</title></head><body><font><b>書きこみ＆クッキー確認</b></font><ul><br>題 <br>名前： <b>名無し</b><br>内容：<br><span>a<br>&lt;script&gt;</span><br></ul><b>投稿確認<br>・承諾します。</b></body></html>';

function postResponse(html, charset = 'UTF-8') {
  const bytes = Buffer.from(html, 'utf8');
  return { ok: true, headers: { get: name => name.toLowerCase() === 'content-type' ? `text/html; charset=${charset}` : null }, arrayBuffer: async () => bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength) };
}

const submitForm = async (selector = 'button[type="submit"]') => {
  await click(query(selector));
  await flush();
};

function mockPost(...htmls) {
  const requests = [];
  globalThis.fetch = async (url, init) => {
    requests.push({ url, init });
    const html = htmls[Math.min(requests.length - 1, htmls.length - 1)];
    if (html instanceof Error) throw html;
    return postResponse(html);
  };
  return requests;
}

test('フォーム: 空欄だけ名前・メールを復元して details を開き、入力で保存する', async () => {
  window.localStorage.setItem('3ch:postName', '名無し');
  window.localStorage.setItem('3ch:postMail', 'sage');
  await mountForm();
  assert.equal(field('FROM').value, '名無し');
  assert.equal(field('mail').value, 'sage');
  assert.equal(query('details').open, true);
  await type('[name="FROM"]', 'ほげ');
  assert.equal(window.localStorage.getItem('3ch:postName'), 'ほげ');
  await type('[name="mail"]', '');
  assert.equal(window.localStorage.getItem('3ch:postMail'), '');
});

test('フォーム: 保存値が無ければ details は閉じたまま', async () => {
  await mountForm();
  assert.equal(query('details').open, false);
  assert.equal(field('FROM').value, '');
});

test('フォーム: SSR 相当の初期描画は通常 POST 用の name・hidden を持つ', async () => {
  const ssr = renderToString(createElement(client.PostingFormJs, { ...formProps, imgurClientId: '' }));
  assert.match(ssr, /<form[^>]* action="\/test\/bbs\.cgi"[^>]* method="post"/);
  await mountForm({ ...formProps, imgurClientId: '' });
  const form = query('form.posting-form');
  assert.equal(field('bbs').value, 'sample');
  assert.equal(field('time').value, '1800000100');
  assert.equal(field('key'), null);
  assert.equal(query('[data-imgur-upload]'), null);
  assert.equal(form.dataset.imgurClientId, undefined);
  document.body.innerHTML = '';
  await mount(client.PostingFormJs, { ...formProps, threadKey: '1800000001', imgurClientId: '' });
  assert.equal(field('key').value, '1800000001');
  assert.equal(field('subject'), null);
  assert.equal(query('[data-command-helper]'), null, '返信フォームにコマンド補助は出さない');
  assert.equal(query('form').dataset.draftKey, 'sample/1800000001');
});

test('フォーム: 下書きを保存・復元し、両方空なら削除する', async () => {
  await mountForm();
  await type('[name="subject"]', 'タイトル');
  await type('[name="MESSAGE"]', '本文');
  assert.deepEqual(JSON.parse(window.localStorage.getItem(DRAFT)), { subject: 'タイトル', MESSAGE: '本文' });
  await type('[name="subject"]', '');
  await type('[name="MESSAGE"]', '');
  assert.equal(window.localStorage.getItem(DRAFT), null);
  document.body.innerHTML = '';
  window.localStorage.setItem(DRAFT, JSON.stringify({ subject: 'S', MESSAGE: 'M' }));
  await mountForm();
  assert.equal(field('subject').value, 'S');
  assert.equal(field('MESSAGE').value, 'M');
});

test('フォーム: 送信済み下書きは通常遷移では破棄し、back_forward では復元して sent を外す', async () => {
  const seed = () => window.localStorage.setItem(DRAFT, JSON.stringify({ subject: 'S', MESSAGE: 'M', sent: 1 }));
  seed();
  await mountForm();
  assert.equal(field('MESSAGE').value, '');
  assert.equal(window.localStorage.getItem(DRAFT), null);
  document.body.innerHTML = '';
  seed();
  window.performance.getEntriesByType = () => [{ type: 'back_forward' }];
  await mountForm();
  assert.equal(field('MESSAGE').value, 'M');
  assert.deepEqual(JSON.parse(window.localStorage.getItem(DRAFT)), { subject: 'S', MESSAGE: 'M' });
});

test('フォーム: bfcache 復帰（pageshow persisted）では下書きを sent なしで再保存する', async () => {
  await mountForm();
  await type('[name="MESSAGE"]', '本文');
  const pageshow = new window.Event('pageshow');
  Object.defineProperty(pageshow, 'persisted', { value: true });
  await act(async () => { window.dispatchEvent(pageshow); });
  assert.deepEqual(JSON.parse(window.localStorage.getItem(DRAFT)), { subject: '', MESSAGE: '本文' });
});

async function upload(file) {
  const input = query('[data-imgur-upload]');
  Object.defineProperty(input, 'files', { value: [file], configurable: true });
  await act(async () => { input.dispatchEvent(new window.Event('change', { bubbles: true })); });
  await flush();
}

const png = () => new window.File(['x'], 'a.png', { type: 'image/png' });
const imgurOk = () => ({ ok: true, json: async () => ({ data: { link: 'https://i.imgur.com/a.png' } }) });

test('フォーム: imgur アップロード成功でリンクを本文へ追記し、下書きも保存する', async () => {
  const calls = [];
  globalThis.fetch = async (url, init) => { calls.push({ url, init }); return imgurOk(); };
  await mountForm();
  await type('[name="MESSAGE"]', '本文');
  await upload(png());
  assert.equal(field('MESSAGE').value, '本文\nhttps://i.imgur.com/a.png');
  assert.equal(query('[data-imgur-status]').textContent, '画像をアップロードしました');
  assert.equal(JSON.parse(window.localStorage.getItem(DRAFT)).MESSAGE, '本文\nhttps://i.imgur.com/a.png');
  assert.equal(calls[0].url, 'https://api.imgur.com/3/image');
  assert.equal(calls[0].init.method, 'POST');
  assert.equal(calls[0].init.headers.Authorization, 'Client-ID cid');
  assert.equal(calls[0].init.body.get('image').name, 'a.png');
  assert.equal(query('[data-imgur-upload]').hasAttribute('name'), false);
});

test('フォーム: 本文が空なら改行なしで、改行終わりならそのまま追記する', async () => {
  globalThis.fetch = async () => imgurOk();
  await mountForm();
  await upload(png());
  assert.equal(field('MESSAGE').value, 'https://i.imgur.com/a.png');
  await type('[name="MESSAGE"]', '行\n');
  await upload(png());
  assert.equal(field('MESSAGE').value, '行\nhttps://i.imgur.com/a.png');
});

test('フォーム: imgur アップロード中は bbs.cgi へ送らず、完了後は送信できる', async () => {
  let finish;
  const posts = [];
  globalThis.fetch = (url, init) => {
    if (url === '/test/bbs.cgi') { posts.push({ url, init }); return Promise.resolve(postResponse(POSTED_HTML)); }
    return new Promise(resolve => { finish = () => resolve(imgurOk()); });
  };
  await mountForm();
  await type('[name="subject"]', 'タイトル');
  await type('[name="MESSAGE"]', '本文');
  await upload(png());
  assert.equal(query('[data-imgur-status]').textContent, 'アップロード中…');
  await submitForm();
  assert.equal(posts.length, 0);
  assert.equal(query('[data-imgur-status]').textContent, 'アップロード中です。完了してから送信してください');
  await act(async () => { finish(); await new Promise(resolve => setTimeout(resolve, 20)); });
  await submitForm();
  assert.equal(posts.length, 1);
});

test('フォーム: imgur アップロード失敗と非画像ファイルはエラー表示にする', async () => {
  let called = 0;
  globalThis.fetch = async () => { called++; return { ok: false, json: async () => ({}) }; };
  await mountForm();
  await upload(png());
  assert.equal(query('[data-imgur-status]').textContent, 'アップロードできません');
  assert.equal(field('MESSAGE').value, '');
  await upload(new window.File(['x'], 'a.txt', { type: 'text/plain' }));
  assert.equal(query('[data-imgur-status]').textContent, '画像ファイルを選んでください');
  assert.equal(called, 1);
  globalThis.fetch = async () => { throw new Error('offline'); };
  await upload(png());
  assert.equal(query('[data-imgur-status]').textContent, 'アップロードできません');
});

test('フォーム: コマンドボタンは本文先頭への挿入・削除と aria-pressed を切り替える', async () => {
  await mountForm();
  const [message, mail] = document.querySelectorAll('[data-command]');
  await type('[name="MESSAGE"]', '本文');
  await click(message);
  assert.equal(field('MESSAGE').value, '!cmd\n本文');
  assert.equal(message.getAttribute('aria-pressed'), 'true');
  assert.deepEqual(JSON.parse(window.localStorage.getItem(DRAFT)), { subject: '', MESSAGE: '!cmd\n本文' });
  await click(message);
  assert.equal(field('MESSAGE').value, '本文');
  assert.equal(message.getAttribute('aria-pressed'), 'false');
  await type('[name="MESSAGE"]', '!cmd\nx');
  assert.equal(message.getAttribute('aria-pressed'), 'true');
  await type('[name="mail"]', 'abc');
  await click(mail);
  assert.equal(field('mail').value, 'abc sage');
  assert.equal(mail.getAttribute('aria-pressed'), 'true');
  assert.equal(window.localStorage.getItem('3ch:postMail'), 'abc sage');
  await click(mail);
  assert.equal(field('mail').value, 'abc');
});

test('フォーム: localStorage が使えなくても入力できる', async () => {
  const original = Object.getOwnPropertyDescriptor(window, 'localStorage');
  Object.defineProperty(window, 'localStorage', { get() { throw new Error('denied'); }, configurable: true });
  try {
    await mountForm();
    await type('[name="MESSAGE"]', '本文');
    assert.equal(field('MESSAGE').value, '本文');
    await mount(client.ThreadListJs, listProps);
    assert.equal(query('[data-thread-key="sample/1800000001"] .new').textContent, '');
  } finally {
    Object.defineProperty(window, 'localStorage', original);
  }
});

// ---------------------------------------------------------------- 書き込みフォームの送信（form action）

const fillForm = async () => {
  await type('[name="FROM"]', '名前');
  await type('[name="mail"]', 'sage');
  await type('[name="subject"]', 'タイトル');
  await type('[name="MESSAGE"]', '本文\n二行目');
};
const values = () => ['FROM', 'mail', 'subject', 'MESSAGE'].map(name => field(name).value);
const FILLED = ['名前', 'sage', 'タイトル', '本文\n二行目'];

test('フォーム送信: SSR は JS 無しで投稿できる action/method を出力し、マウント後に関数 action へ切り替わる', async () => {
  const html = renderToString(createElement(client.PostingFormJs, formProps));
  assert.match(html, /<form[^>]* action="\/test\/bbs\.cgi"/);
  assert.match(html, /<form[^>]* method="post"/);
  assert.match(html, /<button[^>]*value="書き込む"[^>]*name="submit"/);
  await mountForm();
  assert.notEqual(query('form').getAttribute('action'), '/test/bbs.cgi');
});

test('フォーム送信: urlencoded（UTF-8）で POST し、成功したら下書きを消して応答の URL へ移動する', async () => {
  const requests = mockPost(POSTED_HTML);
  await mountForm();
  await fillForm();
  assert.notEqual(window.localStorage.getItem(DRAFT), null);
  await submitForm();
  assert.equal(requests.length, 1);
  assert.equal(requests[0].url, '/test/bbs.cgi');
  assert.equal(requests[0].init.method, 'POST');
  assert.equal(requests[0].init.credentials, 'same-origin');
  const raw = requests[0].init.body.toString();
  const body = new URLSearchParams(raw);
  assert.equal(body.get('FROM'), '名前');
  assert.equal(body.get('subject'), 'タイトル');
  assert.equal(body.get('MESSAGE').replace(/\r\n/g, '\n'), '本文\n二行目');
  assert.equal(body.get('bbs'), 'sample');
  assert.equal(body.get('time'), '1800000100');
  assert.match(raw, /submit=%E6%9B%B8/);
  assert.equal(window.localStorage.getItem(DRAFT), null);
  assert.equal(field('subject').value, '');
  assert.equal(field('MESSAGE').value, '');
  assert.equal(query('[data-post-result]'), null);
});

test('フォーム送信: エラー応答は文言を表示し、フォームの自動 reset 後も入力を残す', async () => {
  mockPost(ERROR_HTML);
  await mountForm();
  await fillForm();
  await submitForm();
  assert.equal(query('[data-post-result="error"]').textContent, 'ERROR: 本文が長すぎます。\ntoo long');
  assert.deepEqual(values(), FILLED);
  assert.notEqual(window.localStorage.getItem(DRAFT), null);
  assert.equal(query('button[type="submit"]').disabled, false);
});

test('フォーム送信: Cookie 確認は textContent で表示し、再送ボタンで同じ入力を送る', async () => {
  const requests = mockPost(COOKIE_HTML, POSTED_HTML);
  await mountForm();
  await fillForm();
  await submitForm();
  const result = query('[data-post-result="cookie"]');
  assert.match(result.textContent, /内容：\na\n<script>/);
  assert.match(result.textContent, /投稿確認\n・承諾します。/);
  assert.equal(result.querySelector('script'), null);
  assert.deepEqual(values(), FILLED);
  await submitForm('[data-cookie-resend]');
  assert.equal(requests.length, 2);
  assert.equal(new URLSearchParams(requests[1].init.body.toString()).get('subject'), 'タイトル');
  assert.equal(query('[data-post-result]'), null);
});

test('フォーム送信: 不明な応答・通信失敗は汎用文言を出し、入力を残す', async () => {
  mockPost('<html><head><title>502</title></head><body></body></html>');
  await mountForm();
  await fillForm();
  await submitForm();
  assert.match(query('[data-post-result="unknown"]').textContent, /書き込みに失敗しました/);
  assert.deepEqual(values(), FILLED);
  mockPost(new Error('offline'));
  await submitForm();
  assert.match(query('[data-post-result="unknown"]').textContent, /書き込みに失敗しました/);
  assert.deepEqual(values(), FILLED);
});

const submitButton = () => query('form.posting-form button[type="submit"]:not([data-cookie-resend])');
const statusText = () => [...document.querySelectorAll('form.posting-form [role="status"]')].map(node => node.textContent);
const buttonState = button => ({ text: button.textContent, disabled: button.disabled, busy: button.getAttribute('aria-busy') });
const IDLE = { text: '新規スレッド作成', disabled: false, busy: 'false' };
const BUSY = { text: '書き込み中…', disabled: true, busy: 'true' };
const POSTED_NO_REDIRECT_HTML = '<html><head><title>書きこみました。</title></head><body>書きこみが終わりました。</body></html>';
const LEAVE_TIMEOUT_MS = 10000;

/** 応答を手で返す fetch。release(html) で直近の要求に応答する */
function holdPost() {
  const pending = [];
  // 拒否された後の認証の状態の問い合わせは、投稿に数えない
  globalThis.fetch = async (url, init) => (url === '/test/bbs.cgi'
    ? new Promise(resolve => { pending.push({ url, init, resolve }); })
    : { ok: true, status: 200, text: async () => '{"enabled":false}' });
  return {
    requests: pending,
    release: html => act(async () => { pending.at(-1).resolve(postResponse(html)); await new Promise(resolve => setTimeout(resolve, 20)); }),
  };
}

/**
 * island が使う window.setTimeout/clearTimeout を差し替え、移動待ちのタイマーを手で進める
 * PostingSubmit の LeaveTimeout（10 秒）と同じ時間のタイマーだけを捕まえる
 */
function holdLeaveTimers() {
  const original = { set: window.setTimeout, clear: window.clearTimeout };
  const timers = new Map();
  const cleared = [];
  let next = 1;
  window.setTimeout = (fn, ms, ...args) => {
    if (ms !== LEAVE_TIMEOUT_MS) return original.set.call(window, fn, ms, ...args);
    const id = 1_000_000 + next++;
    timers.set(id, fn);
    return id;
  };
  window.clearTimeout = id => {
    if (timers.delete(id)) cleared.push(id);
    else original.clear.call(window, id);
  };
  return {
    timers, cleared,
    fire: () => act(async () => { for (const [id, fn] of [...timers]) { timers.delete(id); fn(); } }),
    restore: () => { window.setTimeout = original.set; window.clearTimeout = original.clear; },
  };
}

/**
 * ボタンの disabled と文言の変化を、変更前の値も含めてすべて記録する
 * 同じ act の中で元に戻ってまた変わった場合も、記録の oldValue・追加された文言で分かる
 */
function recordButton(button) {
  const enabled = [];
  const labels = [];
  const observer = new window.MutationObserver(records => {
    for (const record of records) {
      if (record.type === 'attributes' && record.attributeName === 'disabled' && record.oldValue !== null) enabled.push(record);
      if (record.type === 'characterData') labels.push(record.oldValue, record.target.data);
      if (record.type === 'childList') for (const node of [...record.removedNodes, ...record.addedNodes]) labels.push(node.textContent);
    }
  });
  observer.observe(button, {
    attributes: true, attributeOldValue: true, attributeFilter: ['disabled'],
    childList: true, characterData: true, characterDataOldValue: true, subtree: true,
  });
  return { enabled, labels, stop: () => observer.disconnect() };
}

test('フォーム送信: SSR は送信ボタンに autocomplete="off"・aria-busy="false" と空の読み上げ要素を出す', () => {
  const html = renderToString(createElement(client.PostingFormJs, formProps));
  const button = html.match(/<button type="submit"[^>]*>新規スレッド作成<\/button>/)?.[0] ?? '';
  assert.match(button, / autocomplete="off"/i);
  assert.match(button, / aria-busy="false"/);
  assert.match(html, /<\/button><span (?=[^>]*role="status")(?=[^>]*class="sr-only")[^>]*><\/span>/);
  assert.doesNotMatch(button, / disabled=""/);
});

test('フォーム送信: 送信中は「書き込み中…」で無効にし、読み上げる。エラー後は元に戻る', async () => {
  const post = holdPost();
  await mountForm();
  await fillForm();
  assert.deepEqual(buttonState(submitButton()), IDLE);
  assert.deepEqual(statusText(), ['']);
  await click(submitButton());
  assert.deepEqual(buttonState(submitButton()), BUSY);
  assert.deepEqual(statusText(), ['書き込み中…']);
  await post.release(ERROR_HTML);
  assert.deepEqual(buttonState(submitButton()), IDLE);
  assert.deepEqual(statusText(), ['']);
});

test('フォーム送信: 成功後は移動するまで「書き込み中…」を保ち、途中で元に戻らない', async () => {
  const leave = holdLeaveTimers();
  try {
    const post = holdPost();
    await mountForm();
    await fillForm();
    await click(submitButton());
    const record = recordButton(submitButton());
    await post.release(POSTED_HTML);
    record.stop();
    assert.deepEqual(buttonState(submitButton()), BUSY);
    assert.deepEqual(statusText(), ['書き込み中…']);
    assert.deepEqual(record.enabled, [], '送信後に一度も押せる状態へ戻らない');
    assert.deepEqual(record.labels.filter(label => label !== BUSY.text), [], '送信後に一度も元の文言へ戻らない');
    assert.equal(leave.timers.size, 1);
  } finally {
    leave.restore();
  }
});

test('フォーム送信: 移動しないまま時間がたつと元に戻り、もう一度送信できる', async () => {
  const leave = holdLeaveTimers();
  try {
    const post = holdPost();
    await mountForm();
    await fillForm();
    await click(submitButton());
    await post.release(POSTED_HTML);
    assert.deepEqual(buttonState(submitButton()), BUSY);
    await leave.fire();
    assert.deepEqual(buttonState(submitButton()), IDLE);
    assert.deepEqual(statusText(), ['']);
    await fillForm();
    await click(submitButton());
    assert.equal(post.requests.length, 2);
    assert.deepEqual(buttonState(submitButton()), BUSY);
    await post.release(ERROR_HTML);
    assert.deepEqual(buttonState(submitButton()), IDLE);
  } finally {
    leave.restore();
  }
});

test('フォーム送信: 送信中に編集した内容は、移動待ちが時間切れで戻った後も残り、別の投稿として送れる', async () => {
  const leave = holdLeaveTimers();
  try {
    const post = holdPost();
    await mountForm();
    await fillForm();
    await click(submitButton());
    await type('[name="MESSAGE"]', '次の書き込み');
    await post.release(POSTED_HTML);
    assert.deepEqual(buttonState(submitButton()), BUSY, '移動待ちの間は押せない');
    await leave.fire();
    assert.deepEqual(buttonState(submitButton()), IDLE);
    assert.equal(field('subject').value, 'タイトル');
    assert.equal(field('MESSAGE').value, '次の書き込み');
    await click(submitButton());
    assert.equal(post.requests.length, 2);
    assert.equal(new URLSearchParams(post.requests[1].init.body.toString()).get('MESSAGE'), '次の書き込み');
    await post.release(ERROR_HTML); // 未完了の action は後続のテストの transition を巻き込むので片付ける
  } finally {
    leave.restore();
  }
});

test('フォーム送信: 移動待ちは bfcache 復帰（pageshow persisted）で元に戻り、persisted でなければ変わらない', async () => {
  const leave = holdLeaveTimers();
  try {
    const post = holdPost();
    await mountForm();
    await fillForm();
    await click(submitButton());
    await post.release(POSTED_HTML);
    await act(async () => { window.dispatchEvent(new window.PageTransitionEvent('pageshow', { persisted: false })); });
    assert.deepEqual(buttonState(submitButton()), BUSY);
    await act(async () => { window.dispatchEvent(new window.PageTransitionEvent('pageshow', { persisted: true })); });
    assert.deepEqual(buttonState(submitButton()), IDLE);
    assert.equal(leave.timers.size, 0);
    assert.equal(leave.cleared.length, 1, '元に戻ったらタイマーを解除する');
  } finally {
    leave.restore();
  }
});

test('フォーム送信: 移動待ちのままアンマウントしたらタイマーを解除する', async () => {
  const leave = holdLeaveTimers();
  try {
    const post = holdPost();
    await mountForm();
    await fillForm();
    await click(submitButton());
    await post.release(POSTED_HTML);
    assert.equal(leave.timers.size, 1);
    await act(async () => { for (const entry of mounted.splice(0)) entry.unmount(); });
    assert.equal(leave.timers.size, 0);
    assert.equal(leave.cleared.length, 1);
  } finally {
    leave.restore();
  }
});

test('フォーム送信: 成功しても移動先が無いときは元に戻る', async () => {
  const leave = holdLeaveTimers();
  try {
    const post = holdPost();
    await mountForm();
    await fillForm();
    await click(submitButton());
    await post.release(POSTED_NO_REDIRECT_HTML);
    assert.match(query('[data-post-result="unknown"]').textContent, /移動先を取得できませんでした/);
    assert.deepEqual(buttonState(submitButton()), IDLE);
    assert.equal(leave.timers.size, 0);
  } finally {
    leave.restore();
  }
});

test('フォーム送信: スレッドを指定したフォームでも成功後は「書き込み中…」を保つ', async () => {
  const leave = holdLeaveTimers();
  try {
    const post = holdPost();
    await mount(client.PostingFormJs, { ...formProps, threadKey: '1800000001', commands: [] });
    await type('[name="MESSAGE"]', '本文');
    const button = query('form.posting-form button[type="submit"]');
    assert.equal(button.textContent, '書き込む');
    await click(button);
    await post.release(POSTED_HTML);
    assert.deepEqual(buttonState(button), BUSY);
    assert.deepEqual(statusText(), ['書き込み中…']);
    assert.equal(leave.timers.size, 1);
  } finally {
    leave.restore();
  }
});

test('フォーム送信: Cookie 確認の再送中は両方のボタンを「書き込み中…」にし、成功後は再送ボタンが消える', async () => {
  const leave = holdLeaveTimers();
  try {
    const post = holdPost();
    await mountForm();
    await fillForm();
    await click(submitButton());
    await post.release(COOKIE_HTML);
    const resend = query('[data-cookie-resend]');
    assert.equal(resend.textContent, '上記を承諾して書き込む');
    assert.equal(resend.getAttribute('autocomplete'), 'off');
    assert.equal(statusText().length, 1, '読み上げ要素は送信ボタンの 1 つだけ');
    await click(resend);
    assert.deepEqual(buttonState(resend), BUSY);
    assert.deepEqual(buttonState(submitButton()), BUSY);
    assert.deepEqual(statusText(), ['書き込み中…'], '再送中も読み上げ要素は 1 つ');
    await post.release(POSTED_HTML);
    assert.equal(query('[data-cookie-resend]'), null);
    assert.deepEqual(buttonState(submitButton()), BUSY);
  } finally {
    leave.restore();
  }
});

test('フォーム送信: Cookie 確認の再送がエラーになったら、再送ボタンは消え、送信ボタンは元に戻る', async () => {
  const post = holdPost();
  await mountForm();
  await fillForm();
  await click(submitButton());
  await post.release(COOKIE_HTML);
  await click(query('[data-cookie-resend]'));
  await post.release(ERROR_HTML);
  assert.equal(query('[data-cookie-resend]'), null);
  assert.deepEqual(buttonState(submitButton()), IDLE);
  assert.deepEqual(statusText(), ['']);
});

test('フォーム送信: 通信失敗・不明な応答の後もボタンと読み上げを元に戻す', async () => {
  for (const reply of [new Error('offline'), '<html><head><title>502</title></head><body></body></html>']) {
    mockPost(reply);
    if (!submitButton()) { await mountForm(); await fillForm(); }
    await click(submitButton());
    await flush();
    assert.match(query('[data-post-result="unknown"]').textContent, /書き込みに失敗しました/);
    assert.deepEqual(buttonState(submitButton()), IDLE);
    assert.deepEqual(statusText(), ['']);
  }
});

test('フォーム送信: Cookie 確認の再送がまた Cookie 確認になったら両方のボタンを元に戻す', async () => {
  const post = holdPost();
  await mountForm();
  await fillForm();
  await click(submitButton());
  await post.release(COOKIE_HTML);
  await click(query('[data-cookie-resend]'));
  await post.release(COOKIE_HTML);
  assert.deepEqual(buttonState(query('[data-cookie-resend]')), { ...IDLE, text: '上記を承諾して書き込む' });
  assert.deepEqual(buttonState(submitButton()), IDLE);
});

test('フォーム送信: 送信中は送信ボタンが無効で、もう一度押しても送信しない', async () => {
  const post = holdPost();
  await mountForm();
  await fillForm();
  await click(submitButton());
  await click(submitButton());
  await flush();
  assert.equal(post.requests.length, 1);
  await post.release(ERROR_HTML);
  assert.equal(post.requests.length, 1, '無効なボタンの押下は送信として残らない');
});

test('フォーム送信: 画像アップロード中に送信したら、最終的に元の文言に戻る', async () => {
  let finish;
  const posts = [];
  globalThis.fetch = (url, init) => {
    if (url === '/test/bbs.cgi') { posts.push({ url, init }); return Promise.resolve(postResponse(ERROR_HTML)); }
    return new Promise(resolve => { finish = () => resolve(imgurOk()); });
  };
  await mountForm();
  await type('[name="subject"]', 'タイトル');
  await type('[name="MESSAGE"]', '本文');
  await upload(png());
  await submitForm();
  assert.equal(posts.length, 0);
  assert.deepEqual(buttonState(submitButton()), IDLE);
  await act(async () => { finish(); await new Promise(resolve => setTimeout(resolve, 20)); });
});

test('フォーム: 同一コミットでの別欄の変更でも名前・下書きの両方を保存する', async () => {
  await mountForm();
  await act(async () => {
    setValue(field('FROM'), 'a');
    field('FROM').dispatchEvent(new window.Event('input', { bubbles: true }));
    setValue(field('subject'), 't');
    field('subject').dispatchEvent(new window.Event('input', { bubbles: true }));
  });
  assert.equal(window.localStorage.getItem('3ch:postName'), 'a');
  assert.equal(JSON.parse(window.localStorage.getItem(DRAFT)).subject, 't');
});

test('不正な板名・スレキーの props では何も描画しない（例外にしない）', async () => {
  const cases = [
    [client.PostingFormJs, { ...formProps, bbs: 'bad-name' }],
    [client.PostingFormJs, { ...formProps, threadKey: 'abc' }],
    [client.BoardDetailsJs, { ...detailsProps, bbs: '' }],
    [client.BoardDetailsJs, { ...detailsProps, postingForm: { ...detailsProps.postingForm, bbs: 'bad-name' } }],
    [client.ThreadListJs, { ...listProps, bbs: 'a'.repeat(17) }],
    [client.FeedJs, { ...feedProps, bbs: 'other' }],
  ];
  for (const [Component, props] of cases) {
    const container = await mount(Component, props);
    assert.equal(container.innerHTML, '');
  }
});

test('必須キーが欠けた・型が違う props では console.error に出して何も描画しない（例外にしない）', async () => {
  const { commands, ...withoutCommands } = formProps;
  const { now, ...withoutNow } = listProps;
  const cases = [
    [client.PostingFormJs, withoutCommands, /PostingFormJs.*props\.commands: missing/],
    [client.BoardDetailsJs, { ...detailsProps, postingForm: { ...detailsProps.postingForm, time: 1 } },
      /BoardDetailsJs.*props\.postingForm\.time: expected string, got number/],
    [client.BoardDetailsJs, { bbs: 'sample', headText: '', settingsText: '', time: '1', imgurClientId: '', commands: [] },
      /props\.postingForm: missing/],
    [client.ThreadListJs, withoutNow, /ThreadListJs.*props\.now: missing/],
    [client.ThreadListJs, { ...listProps, subjectText: null }, /props\.subjectText: expected string, got null/],
  ];
  const originalError = console.error;
  try {
    for (const [Component, props, pattern] of cases) {
      const errors = [];
      console.error = (...args) => { errors.push(args.map(String).join(' ')); };
      const container = await mount(Component, props);
      assert.equal(container.innerHTML, '');
      assert.ok(errors.some(message => pattern.test(message)), `${pattern}: ${errors.join('\n')}`);
    }
  } finally {
    console.error = originalError;
  }
});

// ---------------------------------------------------------------- 既読バッジの即時反映と他タブ同期

const badgeOf = id => query(`[data-thread-key="sample/${id}"] .new`).textContent;
// 他のタブからの通知
const notifySeen = async (id, count) => {
  const channel = new BroadcastChannel('3ch:seenThreads');
  channel.postMessage({ key: `sample/${id}`, count });
  await flush();
  channel.close();
};

test('既読バッジ: 左クリックと中クリックで即座に消え、右クリックでは変わらない', async () => {
  await putSeen('1800000001', 1);
  await mount(client.ThreadListJs, listProps);
  await flush();
  const link = query('[data-thread-key="sample/1800000001"] a.thread-link');
  assert.equal(badgeOf('1800000001'), '+2');
  await act(async () => { link.dispatchEvent(new window.MouseEvent('auxclick', { bubbles: true, button: 2 })); });
  assert.equal(badgeOf('1800000001'), '+2');
  assert.equal(await getSeen('1800000001'), 1);
  await act(async () => { link.dispatchEvent(new window.MouseEvent('auxclick', { bubbles: true, button: 1 })); });
  assert.equal(badgeOf('1800000001'), '', '中クリックで表示も消える');
  assert.equal(await getSeen('1800000001'), 3);
  await putSeen('1800000001', 1);
  await notifySeen('1800000001', 1);
  assert.equal(badgeOf('1800000001'), '+2');
  await click(link);
  assert.equal(badgeOf('1800000001'), '', '左クリックで表示も消える');
  assert.equal(await getSeen('1800000001'), 3);
});

test('既読バッジ: 他のタブの既読の変更を反映する', async () => {
  await putSeen('1800000001', 1);
  await mount(client.ThreadListJs, listProps);
  await flush();
  assert.equal(badgeOf('1800000001'), '+2');
  await notifySeen('1800000001', 3);
  assert.equal(badgeOf('1800000001'), '', '他のタブで既読になればバッジが消える');
  await notifySeen('1800000001', 2);
  assert.equal(badgeOf('1800000001'), '+1', '既読数が減れば新しい +N');
  assert.equal(badgeOf('1800000002'), '');
  await notifySeen('1800000002', 2);
  assert.equal(badgeOf('1800000002'), '+5');
});

// ---------------------------------------------------------------- アンマウント・中断・並行アップロード

async function captureConsoleErrors(body) {
  const errors = [];
  const original = console.error;
  console.error = (...args) => { errors.push(args.map(String).join(' ')); };
  try {
    await body();
  } finally {
    console.error = original;
  }
  return errors;
}

const unmountLast = () => act(async () => { mounted.pop().unmount(); });
const settle = () => act(async () => { await new Promise(resolve => setTimeout(resolve, 20)); });

test('アンマウント: 保留中の imgur アップロードは中断され、完了しても何も起きない', async () => {
  const calls = [];
  let finish;
  globalThis.fetch = (url, init) => new Promise(resolve => {
    calls.push(init);
    finish = () => resolve(imgurOk());
  });
  const errors = await captureConsoleErrors(async () => {
    await mountForm();
    await upload(png());
    assert.equal(calls[0].signal.aborted, false);
    await unmountLast();
    assert.equal(calls[0].signal.aborted, true, 'アンマウントで中断される');
    finish();
    await settle();
  });
  assert.deepEqual(errors, []);
  assert.equal(window.localStorage.getItem(DRAFT), null, '完了は反映されず下書きも書かれない');
});

test('アンマウント: 保留中の subject.txt リロードは中断され、完了しても何も起きない', async () => {
  const calls = [];
  let finish;
  globalThis.fetch = (url, init) => new Promise(resolve => {
    calls.push(init);
    finish = () => resolve(subjectResponse(sjis('1800000009.dat<>x (1)\n')));
  });
  const errors = await captureConsoleErrors(async () => {
    const container = await mount(client.ThreadListJs, listProps);
    await click(query('[data-board-reload]'));
    assert.equal(calls[0].signal.aborted, false);
    await unmountLast();
    assert.equal(calls[0].signal.aborted, true);
    finish();
    await settle();
    assert.equal(container.innerHTML, '');
  });
  assert.deepEqual(errors, []);
});

test('リロード中はボタンが無効で、再度押しても二重に取得しない', async () => {
  const calls = [];
  let finish;
  globalThis.fetch = (url, init) => new Promise(resolve => {
    calls.push(init);
    finish = () => resolve(subjectResponse(sjis('1800000009.dat<>', NIHONGO, ' (1)\n')));
  });
  await mount(client.ThreadListJs, listProps);
  const button = query('[data-board-reload]');
  await click(button);
  await click(button);
  assert.equal(calls.length, 1);
  assert.equal(calls[0].signal.aborted, false);
  assert.match(query('[data-board-reload] img').getAttribute('class'), /animate-spin/);
  await act(async () => { finish(); await new Promise(resolve => setTimeout(resolve, 20)); });
  assert.deepEqual([...document.querySelectorAll('.thread-list [data-thread-key]')].map(row => row.dataset.threadKey), ['sample/1800000009']);
  assert.doesNotMatch(query('[data-board-reload] img').getAttribute('class'), /animate-spin/);
  await click(button);
  assert.equal(calls.length, 2, '完了後は再度リロードできる');
  assert.equal(calls[0].signal.aborted, false, '完了済みの要求は中断されない');
});

test('フォーム: 並行する 2 件のアップロードは両方終わるまで送信を止める', async () => {
  const finishers = [];
  const posts = [];
  globalThis.fetch = (url) => {
    if (url === '/test/bbs.cgi') { posts.push(url); return Promise.resolve(postResponse(ERROR_HTML)); }
    return new Promise(resolve => {
      const n = finishers.length;
      finishers.push(() => resolve({ ok: true, json: async () => ({ data: { link: `https://i.imgur.com/${n}.png` } }) }));
    });
  };
  await mountForm();
  await type('[name="subject"]', 'タイトル');
  await upload(png());
  await upload(png());
  assert.equal(finishers.length, 2);
  await submitForm();
  assert.equal(posts.length, 0);
  await act(async () => { finishers[0](); await new Promise(resolve => setTimeout(resolve, 20)); });
  await submitForm();
  assert.equal(posts.length, 0, '1 件残っている間は止める');
  assert.equal(query('[data-imgur-status]').textContent, 'アップロード中です。完了してから送信してください');
  await act(async () => { finishers[1](); await new Promise(resolve => setTimeout(resolve, 20)); });
  assert.equal(field('MESSAGE').value, 'https://i.imgur.com/0.png\nhttps://i.imgur.com/1.png');
  await submitForm();
  assert.equal(posts.length, 1, '全件終われば送信できる');
});

// ---------------------------------------------------------------- SSR との一致（hydration）

test('SSR の描画と最初のクライアント描画が一致する（保存値があっても hydration エラーにならない）', async () => {
  window.localStorage.setItem('3ch:postName', '名無し');
  await putSeen('1800000001', 1);
  const cases = [
    [client.SiteHeaderJs, headerProps],
    [client.BoardDetailsJs, detailsProps],
    [client.PostingFormJs, formProps],
    [client.PostingFormJs, { ...formProps, threadKey: '1800000001' }],
    [client.ThreadListJs, listProps],
    [client.FeedJs, feedProps],
    [client.ThreadViewJs, threadProps()],
  ];
  for (const [Component, props] of cases) {
    const container = document.body.appendChild(document.createElement('div'));
    const html = renderToString(createElement(Component, props));
    container.innerHTML = html;
    const errors = [];
    let reactRoot;
    await act(async () => {
      reactRoot = hydrateRoot(container, createElement(Component, props), { onRecoverableError: error => errors.push(error.message) });
    });
    mounted.push(reactRoot);
    assert.deepEqual(errors, [], `${Component.name || 'island'} が SSR と一致しません`);
  }
});


test('フォーム送信: 送信後に編集した下書きは成功しても消さない', async () => {
  let release;
  globalThis.fetch = () => new Promise(resolve => { release = () => resolve(postResponse(POSTED_HTML)); });
  await mountForm();
  await fillForm();
  await click(query('form.posting-form button[type="submit"]'));
  await type('[name="MESSAGE"]', '次の書き込みの下書き');
  await act(async () => { release(); await new Promise(resolve => setTimeout(resolve, 20)); });
  assert.equal(field('MESSAGE').value, '次の書き込みの下書き');
  assert.deepEqual(JSON.parse(window.localStorage.getItem(DRAFT)), { subject: FILLED[2], MESSAGE: '次の書き込みの下書き' });
});

test('island は hydrate 前の検証関数を持つ', () => {
  const typed = ['SiteHeaderJs', 'BoardDetailsJs', 'PostingFormJs', 'ThreadListJs', 'FeedJs', 'ThreadViewJs'];
  for (const name of typed) assert.equal(typeof client[name].hx4sValidate, 'function', name);
  assert.equal(client.ThreadListJs.hx4sValidate(listProps), undefined);
  assert.equal(client.ThreadListJs.hx4sValidate({ ...listProps, now: '1' }), 'props.now: expected number, got string');
});
test('フィードは末尾の表示で10件ずつ追加し、設定ボタンを表示しない', async () => {
  const subjectText = Array.from({ length: 21 }, (_, i) => `${1800000000 + i}.dat<>topic${i} (1)\n`).join('');
  globalThis.fetch = async () => subjectResponse(sjis('name<><>date<>message<>topic\n'));
  let observer;
  globalThis.IntersectionObserver = class {
    constructor(callback) { this.callback = callback; }
    observe(target) { this.target = target; if (target.id === 'feed-more') observer = this; }
    disconnect() { this.target = null; }
  };
  try {
    await mount(client.FeedJs, { ...feedProps, subjectText });
    assert.equal(document.querySelectorAll('.thread').length, 10);
    assert.equal(observer.target, query('#feed-more'));
    await act(async () => observer.callback([{ isIntersecting: true }], observer));
    assert.equal(document.querySelectorAll('.thread').length, 20);
    await click(query('#feed-more'));
    assert.equal(document.querySelectorAll('.thread').length, 21);
    assert.equal(query('#feed-more'), null);
    assert.equal(observer.target, null);
    assert.equal(query('.feed-preference'), null);
    assert.equal(query('[data-board-reload]'), null);
    assert.deepEqual([...query('.post-actions').querySelectorAll('img')].map(img => img.getAttribute('src')),
      ['/static/ares.svg', '/static/quote.svg', '/static/more.svg']);
    assert.equal(query('[aria-label="リアクション"]'), null);
  } finally {
    delete globalThis.IntersectionObserver;
  }
});

test('フィードのおすすめは続きのあるスレ、トレンドは勢いが高いスレを優先する', async () => {
  globalThis.fetch = async () => subjectResponse(sjis('name<><>date<>message<>topic\n'));
  await putSeen('1800000001', 1);
  const first = async tab => {
    const container = await mount(client.FeedJs, { ...feedProps, tab });
    await flush();
    return query('.feed-title', container).textContent;
  };
  assert.match(await first('recommended'), /実スレ/);
  assert.match(await first('trend'), /次の話題/);
});

test('フィードで同一ID・参照元を確認して引用し、連合なしを切り替えられる', async () => {
  const dat = 'a<><>date ID:abcdefghAR<>hello&lt;b&gt;<>topic\nb<><>date ID:abcdefghAS<>&gt;&gt;1 reply<>\n';
  globalThis.fetch = async () => subjectResponse(sjis(dat));
  await mount(client.FeedJs, { ...feedProps, subjectText: '1800000001.dat<>topic (2)\n' });
  await flush();
  assert.deepEqual([...document.querySelectorAll('.post .id')].map(el => el.textContent), ['ID:abcdefghAR[1/2]', 'ID:abcdefghAS[2/2]']);
  await click(query('.post .id'));
  assert.equal(document.querySelectorAll('.treeView .post').length, 2);
  await click(query('.post .id'));
  await click(query('.message a'));
  assert.equal(query('.treeView .message').textContent, 'hello<b>');
  await click(query('.post-actions [aria-label="引用"]'));
  const input = query('.thread textarea');
  assert.equal(input.value, '>>1\n> hello<b>\n');
  assert.equal(document.activeElement, input);
  const federation = [...document.querySelectorAll('.thread label')].find(label => label.textContent.includes('連合なし'));
  await click(query('input', federation));
  assert.equal(query('.thread [name=mail]').value, 'sage');
  await click(query('input', federation));
  assert.equal(query('.thread [name=mail]').value, '');
  // 配送と同じく、空白で区切った単語だけを見る
  for (const [mail, checked, toggled] of [['SAGE', true, ''], ['foo sage', true, 'foo'], ['nosage', false, 'nosage sage']]) {
    await type('.thread [name=mail]', mail);
    assert.equal(query('input', federation).checked, checked, mail);
    await click(query('input', federation));
    assert.equal(query('.thread [name=mail]').value, toggled);
  }
});

test('フィードの返信成功時にそのスレだけを再取得する', async () => {
  let posted = false;
  const paths = [];
  globalThis.fetch = async url => {
    if (url === '/test/bbs.cgi') {
      posted = true;
      return postResponse(POSTED_HTML);
    }
    if (url.endsWith('.dat')) {
      paths.push(url);
      return subjectResponse(sjis('a<><>date<>one<>topic\n' + (posted ? 'b<><>date<>two<>\n' : '')));
    }
    return { ok: true, status: 200, text: async () => '{"enabled":false}' };
  };
  await mount(client.FeedJs, feedProps);
  await flush();
  paths.length = 0;
  await type('.thread textarea', 'two');
  await click(query('.thread button[type=submit]'));
  await flush();
  assert.deepEqual(paths, ['/sample/dat/1800000001.dat']);
  assert.equal(query('.thread textarea').value, '');
  assert.deepEqual([...query('.thread').querySelectorAll('.message')].map(el => el.textContent), ['one', 'two']);
});

test('フィードのヘッダーは、スクロールに追尾している間だけ半透明にする', async () => {
  await mount(client.FeedJs, feedProps);
  const isTranslucent = () => query('.feed-header').className.includes('bg-white/70');
  const scrollTo = async top => {
    Object.defineProperty(window, 'pageYOffset', { configurable: true, value: top });
    await act(async () => window.dispatchEvent(new window.Event('scroll')));
  };
  try {
    assert.equal(isTranslucent(), false);
    await scrollTo(1);
    assert.equal(isTranslucent(), true);
    await scrollTo(0);
    assert.equal(isTranslucent(), false);
  } finally {
    Object.defineProperty(window, 'pageYOffset', { configurable: true, value: 0 });
  }
});

test('フィードは5秒ごとに一覧を確認し、変更のあったカードだけを下書きを保って更新する', async () => {
  const intervals = new Map();
  const { setInterval, clearInterval } = window;
  window.setInterval = (fn, ms) => { intervals.set(ms, fn); return ms; };
  window.clearInterval = id => intervals.delete(id);
  Object.defineProperty(document, 'hidden', { configurable: true, value: false });
  let count = 1;
  const paths = [];
  const subjects = () => `1800000001.dat<>topic (${count})\n1800000002.dat<>other (1)\n`;
  globalThis.fetch = async url => {
    paths.push(url);
    return subjectResponse(sjis(url.endsWith('subject.txt') ? subjects() : 'a<><>date<>one<>topic\n'.repeat(count)));
  };
  try {
    await mount(client.FeedJs, { ...feedProps, subjectText: subjects() });
    await flush();
    await type('.thread textarea', '下書き');
    paths.length = 0;
    const fetchedAt = () => query('.head time').textContent;
    assert.equal(fetchedAt(), 'Fri Jan 15 17:01:40 2027');
    await act(async () => intervals.get(5000)());
    assert.deepEqual(paths, ['/sample/subject.txt']);
    assert.match(fetchedAt(), /^[A-Z][a-z]{2} [A-Z][a-z]{2} \d{1,2} \d\d:\d\d:\d\d \d{4}$/);
    assert.notEqual(fetchedAt(), 'Fri Jan 15 17:01:40 2027', '取得するたびに時刻を更新する');
    localStorage.setItem('3ch:feed:seconds', '12');
    await act(async () => window.dispatchEvent(new Event('3ch:feed:seconds')));
    assert.equal(intervals.has(5000), false);
    count++;
    paths.length = 0;
    await act(async () => intervals.get(12000)());
    await flush();
    assert.deepEqual(paths, ['/sample/subject.txt', '/sample/dat/1800000001.dat']);
    assert.equal(query('.thread textarea').value, '下書き');
    await act(async () => mounted.pop().unmount());
    assert.equal(intervals.size, 0);
  } finally {
    Object.assign(window, { setInterval, clearInterval });
    delete document.hidden;
  }
});

// ---------------------------------------------------------------- スレッド画面（ThreadViewJs）

const threadUrl = '/test/read.cgi/sample/1800000001/';
const line = (message, id = 'abc', title = '') => `name<><>2027/01/01 00:00:00.00 ID:${id}<>${message}<>${title}\n`;
const threadDat = [line('first', 'abc', 'topic'), line('second', 'def'), line('&gt;&gt;2 reply', 'abc'), line('&gt;&gt;1 reply', 'ghi')];
const threadProps = (overrides = {}) => ({
  title: 'topic', url: threadUrl, dat: threadDat.join(''), first: 1, follows: true,
  links: [{ href: '/sample/', label: '掲示板に戻る' }], postingForm: { ...formProps, threadKey: '1800000001' }, ...overrides,
});
const topNumbers = () => [...document.querySelectorAll('.thread > .post')].map(post => post.dataset.id);
const postOf = number => query(`.post[id="${number}"]`);

/** dat を Range の指定どおりに返し、要求を記録する */
function serveDat(read) {
  const ranges = [];
  globalThis.fetch = async (url, init) => {
    if (!url.endsWith('.dat')) return { ok: true, status: 200, text: async () => '{"enabled":false}' };
    const range = init.headers?.Range;
    ranges.push(range);
    const bytes = sjis(read());
    const start = range ? Number(range.match(/^bytes=(\d+)-$/)[1]) : 0;
    return { ...subjectResponse(bytes.subarray(start)), status: range ? 206 : 200 };
  };
  return ranges;
}

test('スレッド画面は返信を返信先の下に並べ、設定で元の順に戻せる', async () => {
  serveDat(() => threadDat.join(''));
  await mount(client.ThreadViewJs, threadProps());
  assert.deepEqual(topNumbers(), ['1', '2', '4'], '>>1 への返信はツリーに入れない');
  assert.equal(query('.treeView > .post', postOf(2)).id, '3');
  assert.deepEqual([...document.querySelectorAll('.thread > .post > .post-actions .reply-count')].map(el => el.textContent), ['1', '1', '0']);

  await click([...document.querySelectorAll('.newposts button')].find(button => button.textContent === '閲覧設定'));
  const label = [...document.querySelectorAll('dialog label')].find(el => el.textContent.trim() === 'ツリー表示');
  await click(query('input', label));
  await click([...document.querySelectorAll('dialog button')].find(button => button.textContent === '変更を保存'));
  assert.deepEqual(topNumbers(), ['1', '2', '3', '4']);
  assert.equal(window.localStorage.getItem('3ch:view:tree'), '0');
  assert.equal(query('dialog'), null);
});

test('スレッド画面は10秒ごとに増えた分だけを読み、画面を隠している間は読まない', async () => {
  const timers = new Map();
  const { setInterval, clearInterval } = window;
  window.setInterval = (fn, ms) => { timers.set(ms, fn); return ms; };
  window.clearInterval = id => timers.delete(id);
  Object.defineProperty(document, 'hidden', { configurable: true, value: true, writable: true });
  let dat = threadDat.join('');
  const ranges = serveDat(() => dat);
  const tick = async () => { await act(async () => timers.get(10000)()); await flush(); };
  try {
    window.localStorage.setItem('3ch:view:autoScroll', '1');
    await mount(client.ThreadViewJs, threadProps());
    await tick();
    assert.deepEqual(ranges, []);
    document.hidden = false;
    await tick();
    await tick();
    assert.deepEqual(ranges, [undefined, `bytes=${sjis(dat).length - 1}-`]);
    assert.deepEqual(topNumbers(), ['1', '2', '4']);
    dat += line('new post', 'jkl');
    await tick();
    assert.deepEqual(topNumbers(), ['1', '2', '4', '5']);
    assert.match(query('.newposts [role=status]').textContent, /新着1件/);
    assert.equal(scrollIntoViewCalls.at(-1).element.id, '5');
    await act(async () => mounted.pop().unmount());
    assert.equal(timers.has(10000), false);
  } finally {
    Object.assign(window, { setInterval, clearInterval });
    delete document.hidden;
  }
});

test('スレッド画面は途中から表示したとき、前のレスと範囲の外のレスを読み込む', async () => {
  const ranges = serveDat(() => threadDat.join(''));
  await mount(client.ThreadViewJs, threadProps({ first: 3, dat: threadDat.slice(2, 3).join(''), follows: false }));
  assert.deepEqual(topNumbers(), ['3']);
  await click(query('.message a', postOf(3)));
  await flush();
  assert.equal(query('.treeView .message', postOf(3)).textContent, 'second');
  assert.deepEqual(topNumbers(), ['3'], '範囲を指定した画面に、後のレスは出さない');
  assert.equal(query('.newposts a').getAttribute('href'), `${threadUrl}1-2`);
  await click(query('.newposts a'));
  await flush();
  assert.deepEqual(topNumbers(), ['1', '2']);
  assert.equal(ranges.length, 1);
});

test('スレッド画面の返信は書き込み欄を固定して本文へ足し、IDのミュートでレスを隠す', async () => {
  serveDat(() => threadDat.join(''));
  await mount(client.ThreadViewJs, threadProps());
  await click(query('.post-actions [aria-label="返信"]', postOf(4)));
  assert.equal(field('MESSAGE').value, '>>4\n');
  assert.equal(document.activeElement, field('MESSAGE'));
  assert.ok(query('#reply').classList.contains('form-fixed'));
  await click(query('.number', postOf(1)));
  await click([...document.querySelectorAll('.menu button')].find(button => button.textContent === 'このIDをミュート'));
  assert.deepEqual(topNumbers(), ['2', '4']);
  assert.equal(postOf(3), null);
  assert.equal(window.localStorage.getItem('3ch:mute'), 'ID:abc');
});

test('レス操作メニューはウィンドウで開き、外側のクリックか操作の選択で閉じる', async () => {
  serveDat(() => threadDat.join(''));
  await mount(client.ThreadViewJs, threadProps());
  const more = () => query('[aria-label="レス操作"]', postOf(2));
  const item = label => [...document.querySelectorAll('.menu button')].find(button => button.textContent === label);
  assert.equal(query('.menu'), null);
  await click(more());
  assert.equal(more().getAttribute('aria-expanded'), 'true');
  assert.equal(query('.menu').tagName, 'DIALOG');
  assert.equal(query('.menu a').getAttribute('href'), `${threadUrl}2`);
  await click(query('.menu > div'));
  assert.ok(query('.menu'), '内側の余白では閉じない');
  await click(query('.menu'));
  assert.equal(query('.menu'), null);
  await click(query('.number', postOf(2)));
  await click(item('>>2 へ返信'));
  assert.equal(query('.menu'), null);
  assert.equal(query('textarea[name="MESSAGE"]').value, '>>2\n');
  assert.equal(document.activeElement, query('textarea[name="MESSAGE"]'));
  await click(more());
  await click(item('NGワード・閲覧設定'));
  assert.equal(query('.menu'), null);
  assert.equal(query('dialog h2').textContent, '閲覧設定');
});

test('レス番号にマウスを載せるとレスを重ねて出し、メニューからコピーできる', async () => {
  serveDat(() => threadDat.join(''));
  await mount(client.ThreadViewJs, threadProps());
  const hover = (target, pointerType) => act(async () => {
    target.dispatchEvent(Object.assign(new window.MouseEvent('pointerover', { bubbles: true }), { pointerType }));
  });
  const anchor = query('.message a', postOf(4));
  await hover(anchor, 'touch');
  assert.equal(query('.post-popup'), null);
  await hover(query('.message a', postOf(4)), 'mouse');
  assert.equal(query('.post-popup .message').textContent, 'first');
  assert.equal(query('.message a', postOf(4)), anchor, 'マウスを載せたリンクを作り直さない');
  await hover(query('.message', postOf(4)), 'mouse');
  assert.equal(query('.post-popup'), null);

  const copied = [];
  Object.defineProperty(window.navigator, 'clipboard', { configurable: true, value: { writeText: async text => { copied.push(text); } } });
  try {
    await click(query('.number', postOf(2)));
    const copy = async label => { await click([...document.querySelectorAll('.menu button')].find(button => button.textContent === label)); await flush(); };
    await copy('タイトル+URL+レス');
    assert.equal(copied[0], `topic\n${window.location.origin}${threadUrl}2\n2 ：name：2027/01/01 00:00:00.00 ID:def\nsecond`);
    assert.equal(query('.menu [role=status]').textContent, 'コピーしました。');
  } finally {
    delete window.navigator.clipboard;
  }
});
