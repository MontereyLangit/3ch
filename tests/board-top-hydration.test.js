import assert from 'node:assert/strict';
import { mkdtemp, mkdir, writeFile, rm, access, cp } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import test from 'node:test';
import { build } from 'vite';
import { islandComponents } from 'honox/vite';
import { JSDOM } from 'jsdom';
import { act } from 'react';

// スレッド一覧と板トップの実 SSR HTML（bbs のテスト用 export）を、HonoX の createClient で hydrate する。
// 3 つの island がすべて hydrate され、サーバーの DOM を再利用し、操作が効くことを確かめる。
const root = fileURLToPath(new URL('../', import.meta.url));
const bridge = path.join(root, 'ch3/target/scala-3.3.8/bbs-test-fastopt/island-test.js');
const clientOutput = path.join(root, 'ch3-client/target/scala-3.3.8/bbsclient-fastopt');

const subjectText = '1800000001.dat<>実スレ &amp; <b> (3)\n1800000002.dat<>次の話題 (7)\n9240000001.dat<>共通のお知らせ (12)\n';
const sample = {
  title: 'テスト板', headText: '<b>ローカルルール</b>', bbs: 'sample', subjectText,
  time: '1800000100', imgurClientId: 'cid', now: 1800000100000, settings: { BBS_TITLE: 'テスト' },
};

// スクリプトの有効なブラウザーは noscript の中を要素にしないが、jsdom は要素にするので除く
const withoutNoscript = html => html.replace(/<noscript>.*?<\/noscript>/gs, '');

test('スレッド一覧と板トップの実 SSR HTML を HonoX の createClient で hydrate できる', async () => {
  await access(bridge);
  await access(clientOutput);
  const previousNodeEnv = process.env.NODE_ENV;
  const previousFetch = globalThis.fetch;
  process.env.NODE_ENV = 'development';
  const fixture = await mkdtemp(path.join(root, 'tests/.board-top-hydration-'));
  let dom;
  const previous = new Map();
  let hydrator;
  try {
    // HonoX は Vite root 基準の import.meta.glob('/app/islands/**/*.tsx') で island を探す。生成済みの island を複製する。
    await mkdir(path.join(fixture, 'app'), { recursive: true });
    await cp(path.join(root, 'app/islands'), path.join(fixture, 'app/islands'), { recursive: true });
    await writeFile(path.join(fixture, 'server.js'), `
export { renderSubbackTest as renderSubback, renderBoardIndexTest as renderIndex } from 'scala-island-test';
`);
    await writeFile(path.join(fixture, 'client.js'), `
import { createClient } from 'honox/client';
import { islandPropsProblem } from 'hx4s-vite/client';
import { createElement } from 'react';
import { hydrateRoot } from 'react-dom/client';
export const roots = [];
export const errors = [];
export const skipped = [];
// app/client.ts と同じく、props が合わない island は hydrate せず SSR の markup を残す
export function hydrate() {
  return createClient({
    createElement,
    hydrate: (element, root) => {
      const problem = islandPropsProblem(element);
      if (problem !== undefined) {
        skipped.push(root.getAttribute('component-name') + ': ' + problem);
        return;
      }
      roots.push(hydrateRoot(root, element, {
        onRecoverableError: error => errors.push(error.message)
      }));
    }
  });
}
`);
    const config = {
      configFile: false,
      root: fixture,
      logLevel: 'silent',
      resolve: { alias: [
        { find: 'scala-island-test', replacement: bridge },
        { find: /^scalajs:/, replacement: clientOutput.replaceAll('\\', '/') + '/' },
        { find: 'cloudflare:workers', replacement: path.join(root, 'ch3/test-stubs/cloudflare-workers-stub.mjs') },
      ] },
      ssr: { noExternal: ['honox'] },
    };
    await build({ ...config,
      plugins: [islandComponents({ reactApiImportSource: 'react' })],
      build: { ssr: path.join(fixture, 'server.js'), outDir: path.join(fixture, 'server-out'),
        rollupOptions: { output: { entryFileNames: 'entry.mjs' } } },
    });
    await build({ ...config,
      build: { ssr: path.join(fixture, 'client.js'), outDir: path.join(fixture, 'client-out'),
        rollupOptions: { output: { entryFileNames: 'entry.mjs', chunkFileNames: '[name]-[hash].mjs' } } },
    });
    // react-dom は読み込み時に window の有無を見る（input イベント対応の判定など）ため、import より前にグローバルを用意する。
    dom = new JSDOM('<!DOCTYPE html><html><body></body></html>', { url: 'https://board.example/sample/' });
    const { window } = dom;
    window.performance.getEntriesByType = () => [];
    const globals = {
      window, document: window.document, navigator: window.navigator, localStorage: window.localStorage,
      HTMLElement: window.HTMLElement, HTMLInputElement: window.HTMLInputElement, HTMLTextAreaElement: window.HTMLTextAreaElement,
      Node: window.Node, Event: window.Event, MouseEvent: window.MouseEvent, FormData: window.FormData, File: window.File,
      IS_REACT_ACT_ENVIRONMENT: true,
    };
    for (const key of Object.keys(globals)) previous.set(key, Object.getOwnPropertyDescriptor(globalThis, key));
    for (const [key, value] of Object.entries(globals)) {
      Object.defineProperty(globalThis, key, { value, configurable: true, writable: true });
    }
    const server = await import(pathToFileURL(path.join(fixture, 'server-out/entry.mjs')).href);
    hydrator = await import(pathToFileURL(path.join(fixture, 'client-out/entry.mjs')).href);
    window.document.body.innerHTML = withoutNoscript(server.renderSubback(sample));

    const { document } = window;
    assert.equal(document.querySelectorAll('honox-island').length, 3, 'island 境界は 3 つ（新規スレッド作成欄は、board-details がモーダルを開いたときに描画する）');
    const names = [...document.querySelectorAll('honox-island')].map(el => el.getAttribute('component-name')).sort();
    assert.deepEqual(names, ['/app/islands/board-details.tsx', '/app/islands/site-header.tsx', '/app/islands/thread-list.tsx']);

    const before = {
      list: document.querySelector('#thread-list'),
      header: document.querySelector('header.site-header'),
      button: document.querySelector('.board-details button'),
      reload: document.querySelector('[data-board-reload]'),
    };
    for (const [name, element] of Object.entries(before)) assert.ok(element, `${name} が SSR に存在する`);
    assert.equal(document.querySelector('dialog'), null);

    const consoleErrors = [];
    const originalError = console.error;
    console.error = (...args) => { consoleErrors.push(args.map(String).join(' ')); };
    try {
      await act(async () => { await hydrator.hydrate(); });
      await act(async () => { await new Promise(resolve => setTimeout(resolve, 20)); });

      assert.deepEqual(hydrator.errors, [], 'hydration は SSR の HTML と一致する');
      assert.equal(hydrator.roots.length, 3, '3 つの island が hydrate された');
      assert.equal(document.querySelector('#thread-list'), before.list);
      assert.equal(document.querySelector('header.site-header'), before.header);
      assert.equal(document.querySelector('.board-details button'), before.button);
      assert.equal(document.querySelector('[data-board-reload]'), before.reload);

      assert.equal(before.reload.querySelector('img').getAttribute('src'), '/static/reload.svg');
      assert.ok(document.querySelector('[data-thread-key="924/9240000001"]'));

      const create = [...document.querySelectorAll('.board-details button')].find(button => button.textContent.includes('新規スレッド作成'));
      await act(async () => { create.dispatchEvent(new window.MouseEvent('click', { bubbles: true, cancelable: true })); });
      const form = document.querySelector('dialog form.posting-form');
      assert.ok(form, 'hydration 後はボタンでモーダルが開く');

      const textarea = form.querySelector('textarea[name="MESSAGE"]');
      await act(async () => {
        Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, 'value').set.call(textarea, '本文');
        textarea.dispatchEvent(new window.Event('input', { bubbles: true }));
      });
      assert.deepEqual(JSON.parse(window.localStorage.getItem('3ch:draft:sample/new')), { subject: '', MESSAGE: '本文' });
      assert.equal(document.querySelector('dialog form.posting-form'), form);
    } finally {
      console.error = originalError;
    }
    assert.deepEqual(consoleErrors, [], 'console.error が出ていない');
    assert.deepEqual(hydrator.skipped, []);

    // 古い HTML（props の形が今の client と合わない）では、その island だけ hydrate せず SSR の markup を残す
    await act(async () => { for (const reactRoot of hydrator.roots.splice(0)) reactRoot.unmount(); });
    window.document.body.innerHTML = withoutNoscript(server.renderSubback(sample));
    const stale = document.querySelector('honox-island[component-name="/app/islands/thread-list.tsx"]');
    const { now: _now, ...withoutNow } = JSON.parse(stale.getAttribute('data-serialized-props'));
    stale.setAttribute('data-serialized-props', JSON.stringify(withoutNow));
    const staleList = document.querySelector('#thread-list');
    await act(async () => { await hydrator.hydrate(); });
    assert.deepEqual(hydrator.skipped, ['/app/islands/thread-list.tsx: props.now: missing']);
    assert.equal(hydrator.roots.length, 2, '残りの 2 つは hydrate される');
    assert.equal(document.querySelector('#thread-list'), staleList, 'スレ一覧は SSR の DOM のまま残る');
    assert.ok(staleList.querySelector('[data-thread-key="924/9240000001"]'));

    // 板トップは、ヘッダーとフィードの 2 つの island
    await act(async () => { for (const reactRoot of hydrator.roots.splice(0)) reactRoot.unmount(); });
    hydrator.skipped.length = 0;
    globalThis.fetch = async () => ({ ok: false, status: 404 });
    window.document.body.innerHTML = server.renderIndex(sample);
    const feed = document.querySelector('main.feed');
    await act(async () => { await hydrator.hydrate(); });
    await act(async () => { await new Promise(resolve => setTimeout(resolve, 20)); });
    assert.deepEqual(hydrator.errors, []);
    assert.deepEqual(hydrator.skipped, []);
    assert.equal(hydrator.roots.length, 2);
    assert.equal(document.querySelector('main.feed'), feed);
  } finally {
    await act(async () => { for (const reactRoot of (hydrator?.roots ?? []).splice(0)) reactRoot.unmount(); });
    dom?.window.close();
    globalThis.fetch = previousFetch;
    for (const [key, descriptor] of previous) {
      if (descriptor) Object.defineProperty(globalThis, key, descriptor);
      else delete globalThis[key];
    }
    await rm(fixture, { recursive: true, force: true });
    if (previousNodeEnv === undefined) delete process.env.NODE_ENV;
    else process.env.NODE_ENV = previousNodeEnv;
  }
});
