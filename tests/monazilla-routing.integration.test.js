import {test} from 'node:test';
import assert from 'node:assert/strict';
import {existsSync} from 'node:fs';
import {unstable_dev} from 'wrangler';

// 前提: `npm run v6:build` で dist/index.js が生成済みであること（無ければスキップ）。
const built = existsSync(new URL('../dist/index.js', import.meta.url));

test('Wrangler: 専ブラ向けエンドポイントが生成された route に届き、残りはフォールバックに落ちる', {
  timeout: 120000,
  skip: built ? false : 'dist/index.js がありません（npm run v6:build を先に実行）'
}, async t => {
  const worker = await unstable_dev('dist/index.js', {
    config: 'wrangler.jsonc',
    local: true,
    persist: false,
    port: 0,
    logLevel: 'error',
    experimental: {disableExperimentalWarning: true, disableDevRegistry: true, watch: false}
  });
  t.after(() => worker.stop());
  const origin = `http://${worker.address}:${worker.port}`;
  const get = (path, init = {}) => fetch(origin + path, {redirect: 'manual', ...init});
  const sjis = async response => new TextDecoder('shift_jis').decode(await response.arrayBuffer());
  const legacy = '<!-- 3chiko.html -->';

  await t.test('データが無いとき、8 本の URL がそれぞれの handler に届く', async () => {
    // 404 の本文は handler が渡したパスを含む。3chiko.html（フォールバック）や別の route なら含まない
    const missing = {
      '/bbsmenu.html': '/bbsmenu.html',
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

  await t.test('/headline/subject.txt は [bbs]/subject.txt（板 ID が headline）に取られない', async () => {
    // 板の subject.txt なら空の 200 になる。404 になるのは headline の handler に届いたとき
    assert.equal((await get('/headline/subject.txt')).status, 404);
    assert.equal((await get('/headlines/subject.txt')).status, 200);
  });

  await t.test('パラメータの形式が違うときは、どの route にも一致しないときと同じ 404', async () => {
    for (const path of ['/bad.board/subject.txt', '/bad.board/head.txt', '/bad.board/SETTING.TXT', '/bad.board/dat/1234567890.dat',
      '/bad.board/kako/subject.txt', '/bad.board/kako/2020/subject.txt', '/board1/dat/123.dat', '/board1/dat/1234567890.txt', '/board1/kako/20x0/subject.txt']) {
      const response = await get(path);
      const body = await response.text();
      assert.equal(response.status, 404, path);
      assert.ok(body.includes(`&quot;${path}&quot;`), `${path}: ${body}`);
    }
  });

  await t.test('板 top と過去ログ倉庫は従来どおり', async () => {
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

  await t.test('前方一致は廃止し、GET 以外は route に一致せず 404', async () => {
    for (const path of ['/board1/subject.txtX', '/board1/dat/1234567890.datX', '/board1/head.txtX', '/board1/SETTING.TXTX', '/bbsmenu.htmlX']) {
      assert.equal((await get(path)).status, 404, path);
    }
    for (const path of ['/board1/subject.txt', '/bbsmenu.html', '/headline/subject.txt', '/board1/dat/1234567890.dat', '/board1/kako/subject.txt']) {
      assert.equal((await get(path, {method: 'POST'})).status, 404, `POST ${path}`);
    }
  });

  await t.test('HEAD は GET の handler が答える', async () => {
    const response = await get('/board1/head.txt', {method: 'HEAD'});
    assert.equal(response.status, 200);
    assert.equal(response.headers.get('content-type'), 'text/plain;charset=Shift_JIS');
  });

  await t.test('/test/bbs.cgi の POST は従来どおり投稿に届く', async () => {
    const response = await get('/test/bbs.cgi', {
      method: 'POST',
      headers: {'user-agent': 'IntegrationBrowser/1.0', referer: 'http://127.0.0.1:8787/', 'CF-Connecting-IP': '192.0.2.1'},
      body: new URLSearchParams({bbs: 'board1', key: '', MESSAGE: 'hi', FROM: 'a', mail: '', subject: 't', time: '1', submit: '書き込む'})
    });
    assert.equal(response.status, 200);
    assert.ok(!(await response.text()).includes('<title>Error 404</title>'));
  });
});
