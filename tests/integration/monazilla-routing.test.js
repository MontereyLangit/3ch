import { JSDOM } from 'jsdom';
import { describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { useWorker } from './support/harness.js';

const legacy = '<!-- 3chiko.html -->';
const sjis = async response => new TextDecoder('shift_jis').decode(await response.arrayBuffer());

/** 起動後の Worker へ GET（既定）する。呼ばれた時点の接続先を使う */
const requester = worker => (path, init = {}) => fetch(worker().origin + path, {redirect: 'manual', ...init});

describe('Wrangler: 専ブラ向けエンドポイントが生成された route に届き、残りはフォールバックに落ちる', () => {
  // 以下のテストはどれも書き込まず、データが無い状態を前提にする（単独でも順不同でも成り立つ）
  const get = requester(useWorker({ kind: 'production' }));

  test('データが無いとき、8 本の URL がそれぞれの handler に届く', async () => {
    // 404 の本文は handler が渡したパスを含む。3chiko.html（フォールバック）や別の route なら含まない
    const missing = {
      '/headline/subject.txt': 'headline.txt',
      '/board1/dat/1234567890.dat': '/board1/dat/1234567890.dat',
      '/board1/kako/subject.txt': '/board1/kako/subject.txt',
      '/board1/kako/2020/subject.txt': '/board1/kako/2020/subject.txt'
    };
    for (const [path, shown] of Object.entries(missing)) {
      const response = await get(path);
      const body = await response.text();
      assert.equal(response.status, 404, path);
      assert.match(body, /<title>Error 404<\/title>/, path);
      assert.ok(body.includes(`&quot;${shown}&quot;`), `${path}: ${body}`);
      assert.ok(!body.includes(legacy), path);
    }
    const menu = await get('/bbsmenu.html');
    assert.equal(menu.status, 200);
    assert.match(await sjis(menu), /<title>BBS MENU for 3ch<\/title>/);
    const subject = await get('/board1/subject.txt');
    assert.equal(subject.status, 200);
    assert.equal(subject.headers.get('content-type'), 'text/plain;charset=Shift_JIS');
    assert.equal(await sjis(subject), '');
    const head = await get('/board1/head.txt');
    assert.equal(head.status, 200);
    assert.equal(head.headers.get('content-type'), 'text/plain;charset=Shift_JIS');
    assert.equal(await sjis(head), '');
    const settings = await get('/board1/SETTING.TXT');
    assert.equal(settings.status, 200);
    assert.equal(settings.headers.get('content-type'), 'text/plain;charset=Shift_JIS');
    assert.match(await sjis(settings), /BBS_TITLE=/);
  });

  test('/headline/subject.txt は [bbs]/subject.txt（板 ID が headline）に取られない', async () => {
    // 板の subject.txt なら空の 200 になる。404 になるのは headline の handler に届いたとき
    assert.equal((await get('/headline/subject.txt')).status, 404);
    assert.equal((await get('/headlines/subject.txt')).status, 200);
  });

  test('パラメータの形式が違うときは、どの route にも一致しないときと同じ 404', async () => {
    for (const path of ['/bad.board/subject.txt', '/bad.board/head.txt', '/bad.board/SETTING.TXT', '/bad.board/dat/1234567890.dat',
      '/bad.board/kako/subject.txt', '/bad.board/kako/2020/subject.txt', '/board1/dat/123.dat', '/board1/dat/1234567890.txt', '/board1/kako/20x0/subject.txt']) {
      const response = await get(path);
      const body = await response.text();
      assert.equal(response.status, 404, path);
      assert.ok(body.includes(`&quot;${path}&quot;`), `${path}: ${body}`);
    }
  });

  test('板 top と過去ログ倉庫は従来どおり', async () => {
    const top = await get('/board1/');
    assert.equal(top.status, 200);
    assert.match(top.headers.get('content-type'), /text\/html/);
    assert.ok(!(await top.text()).includes(legacy));
    for (const path of ['/board1/kako/', '/board1/kako/2020/']) {
      const response = await get(path);
      assert.equal(response.status, 200, path);
      assert.ok((await response.text()).includes(legacy), path);
    }
  });

  test('前方一致は廃止し、GET 以外は route に一致せず 404', async () => {
    for (const path of ['/board1/subject.txtX', '/board1/dat/1234567890.datX', '/board1/head.txtX', '/board1/SETTING.TXTX', '/bbsmenu.htmlX']) {
      assert.equal((await get(path)).status, 404, path);
    }
    for (const path of ['/board1/subject.txt', '/bbsmenu.html', '/headline/subject.txt', '/board1/dat/1234567890.dat', '/board1/kako/subject.txt']) {
      assert.equal((await get(path, {method: 'POST'})).status, 404, `POST ${path}`);
    }
  });

  test('HEAD は GET の handler が答える', async () => {
    const response = await get('/board1/head.txt', {method: 'HEAD'});
    assert.equal(response.status, 200);
    assert.equal(response.headers.get('content-type'), 'text/plain;charset=Shift_JIS');
  });
});

describe('Wrangler: /test/bbs.cgi の POST', () => {
  // 投稿でデータを作るため、読み取りのテストとは別の Worker にする
  const get = requester(useWorker({ kind: 'production' }));

  test('/test/bbs.cgi の POST は従来どおり投稿に届く', async () => {
    const response = await get('/test/bbs.cgi', {
      method: 'POST',
      headers: {'user-agent': 'IntegrationBrowser/1.0', referer: 'http://127.0.0.1:8787/', 'CF-Connecting-IP': '192.0.2.1'},
      body: new URLSearchParams({bbs: 'board1', key: '', MESSAGE: 'hi', FROM: 'a', mail: '', subject: 't', time: '1', submit: '書き込む'})
    });
    assert.equal(response.status, 200);
    assert.ok(!(await response.text()).includes('<title>Error 404</title>'));
  });
});

describe('Wrangler: BBSMENU の掲載対象と順序', () => {
  const request = requester(useWorker({ kind: 'production', main: 'menu-worker.mjs' }));

  test('Web と専ブラに同じ板を同じ順で返し、一覧の外にはリンクを出さない', async () => {
    assert.equal((await request('/__test/menu', {method: 'POST'})).status, 204);
    const menu = async userAgent => {
      const response = await request('/bbsmenu.html', {headers: {'user-agent': userAgent}});
      assert.equal(response.status, 200);
      assert.equal(response.headers.get('content-type'), 'text/html;charset=Shift_JIS');
      const html = await sjis(response);
      assert.doesNotMatch(html, /非掲載|\/hidden\//);
      return html;
    };
    const legacy = await menu('Monazilla/1.00');
    const rows = [...legacy.matchAll(/<b>([^<]+)<\/b>|<a href="https:\/\/www\.3ch\.io\/([a-z]+)\/">([^<]+)<\/a>/g)]
      .map(([, heading, id, title]) => heading ?? [id, title]);
    assert.deepEqual(rows, ['案内', ['info', 'お知らせ'], ['faq', '質問板'], '雑談', ['chat', '雑談板'], '他のサイト']);
    const dom = new JSDOM(await menu('Mozilla/5.0'));
    const doc = dom.window.document;
    assert.ok(doc.querySelector('honox-island[component-name="/app/islands/bbs-menu.tsx"]'));
    const nodes = doc.querySelectorAll('.bbsmenu > font > b, .bbsmenu > font > a:not([target])');
    assert.deepEqual([...nodes].map(node => node.tagName === 'B'
      ? node.textContent : [node.pathname.slice(1, -1), node.textContent]), rows);
    assert.equal(doc.querySelectorAll('a').length, doc.querySelectorAll('.bbsmenu a').length);
    dom.window.close();
    const board = new JSDOM(await (await request('/info/')).text());
    assert.deepEqual([...board.window.document.querySelectorAll('.left-menu details a')].map(a => [a.getAttribute('href'), a.textContent]),
      [['/info/', 'お知らせ'], ['/faq/', '質問板'], ['/chat/', '雑談板']], '左メニューの板一覧はサーバーが描画する');
    board.window.close();
    const guide = new JSDOM(await (await request('/guide/')).text());
    assert.equal(guide.window.document.title, '使い方＆注意');
    assert.match(guide.window.document.querySelector('main').textContent, /準備中/);
    assert.equal(guide.window.document.querySelectorAll('.left-menu details a').length, 3);
    guide.window.close();
    const threads = await request('/api/threads/');
    assert.equal(threads.headers.get('content-type'), 'application/json; charset=UTF-8');
    assert.deepEqual(await threads.json(), {trending: [], recent: []});
  });
});
