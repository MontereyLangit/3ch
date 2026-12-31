import { JSDOM } from 'jsdom';
import { postingLogin } from './support/posting.js';
import { describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { useWorker } from './support/harness.js';

describe('Wrangler: 管理画面と公開投稿の統合検証', () => {
  const worker = useWorker({ kind: 'production', main: 'auth-worker.mjs', vars: {
    AUTH_SECRET: 'local-integration-auth-secret-0123456789', TURNSTILE_SECRET_KEY: 'test',
    ADMIN_PASSWORD: 'local-integration-password' } });

  test('板設定・投稿・スレッド操作の一連のシナリオ', async () => {
    const { origin } = worker();
    // ASSETS.fetch の応答にも変更可能なヘッダを持つコピーを返す。
    const rootResponse = await fetch(origin + '/');
    assert.equal(rootResponse.status, 200);
    assert.match(rootResponse.headers.get('accept-ch'), /Sec-CH-UA-Model/);
    assert.match(await rootResponse.text(), /<!doctype html>/i);
    const authorization = 'Basic ' + Buffer.from('admin:local-integration-password').toString('base64');
    const get = path => fetch(origin + path, {headers: {authorization}});
    const save = (path, data, extra = {}) => fetch(origin + path, {
      method: 'POST',
      headers: {authorization, origin, ...extra},
      body: new URLSearchParams(data),
      redirect: 'manual'
    });
    const { ua, cookie } = await postingLogin(origin, '192.0.2.1');
    const postResponse = (bbs, key = '', message = 'hello', subject = '') => fetch(origin + '/test/bbs.cgi', {
      method: 'POST',
      headers: {
        'user-agent': ua, origin, cookie,
        referer: 'http://127.0.0.1:8787/',
        'CF-Connecting-IP': '192.0.2.1'
      },
      body: new URLSearchParams({
        bbs,
        key,
        MESSAGE: message,
        FROM: 'tester',
        mail: '',
        subject,
        time: '1',
        submit: '書き込む'
      })
    });
    const post = (...args) => postResponse(...args).then(r => r.text());
    const publicText = async path => new TextDecoder('shift_jis').decode(await (await fetch(origin + path)).arrayBuffer());
    for (const method of ['GET', 'HEAD']) {
      const redirect = await fetch(origin + '/sandbox?view=all', {method, redirect: 'manual'});
      assert.equal(redirect.status, 301);
      assert.equal(redirect.headers.get('location'), origin + '/sandbox/?view=all');
    }
    const adminRedirect = await fetch(origin + '/admin', {redirect: 'manual'});
    assert.equal(adminRedirect.status, 301);
    assert.equal(adminRedirect.headers.get('location'), origin + '/admin/');
    for (const path of ['/auth.js', '/missing.dat', '/missing.txt', '/test/bbs.cgi']) {
      assert.notEqual((await fetch(origin + path, {redirect: 'manual'})).status, 301);
    }
    assert.equal((await fetch(origin + '/admin/')).status, 401);
    assert.equal((await get('/admin/')).status, 200);
    assert.equal((await save('/admin/access', {rules: ''}, {origin: 'https://other.example'})).status, 303);
    assert.equal((await save('/admin/menu', {html: 'ignored'})).status, 400, '手動の BBSMENU 編集は廃止した');
    assert.equal((await get('/admin/board?bbs=../private')).status, 400);
    for (const bbs of ['sandbox', 'destination']) assert.equal((await save(`/admin/board?bbs=${bbs}`, {
      action: 'save',
      head: '<b>rules</b>',
      // 同じ IP から続けて投稿するので連投規制を外す
      settings: `BBS_TITLE=${bbs}\nBBS_NONAME_NAME=名無し\nBBS_FR_LEVEL=off`
    })).status, 303);
    // 初回確認・引換・セッション再使用・失効を実際の投稿で検証
    assert.equal((await save('/admin/board?bbs=client', {
      action: 'save', head: '', settings: 'BBS_TITLE=client\nBBS_PHOEBE=3\nBBS_FR_LEVEL=off'
    })).status, 303);
    const api = async (path, data) => (await fetch(origin + '/auth/api/client-tokens/' + path, {
      method: 'POST', headers: { origin, cookie, 'user-agent': ua, 'content-type': 'application/json', 'CF-Connecting-IP': '192.0.2.1' },
      body: JSON.stringify(data)
    })).json();
    const token = await api('', { turnstileToken: 'ok' });
    assert.ok(token.token);
    const client = (mail, cookies = '', key = '', message = 'first') => fetch(origin + '/test/bbs.cgi', {
      method: 'POST', headers: { cookie: cookies, 'user-agent': 'Monazilla/1.00 (Test)', referer: 'http://127.0.0.1:8787/',
        'CF-Connecting-IP': '192.0.2.4' },
      body: new URLSearchParams({ bbs: 'client', key, subject: 'example', MESSAGE: message, mail, time: '1', submit: '書き込む' })
    });
    assert.match(await (await client('')).text(), /2ch_X:error/);
    const mail = 'sage!#' + token.token;
    const prompted = await client(mail);
    const confirmed = prompted.headers.getSetCookie().find(c => c.startsWith('WrtConfirmKey=')).split(';')[0];
    const html = await prompted.text();
    assert.match(html, /2ch_X:cookie/);
    assert.ok(!html.includes(token.token));
    assert.match(await (await client(mail, confirmed, '', 'changed')).text(), /2ch_X:cookie/);
    const first = await client(mail, confirmed);
    assert.equal(first.headers.get('x-resnum'), '1');
    const session = first.headers.getSetCookie().find(c => c.startsWith('WrtAgreementKey=')).split(';')[0];
    const thread = first.headers.get('x-threadkey');
    assert.equal((await client('', session, thread, 'second')).headers.get('x-resnum'), '2');
    assert.equal((await api('revoke/', { id: token.id })).revoked, true);
    assert.match(await (await client('', session, thread, 'third')).text(), /2ch_X:error/);
    assert.match(await (await client(mail, confirmed)).text(), /2ch_X:error/);
    assert.match(await publicText('/sandbox/head.txt'), /<b>rules<\/b>/);
    assert.match(await publicText('/sandbox/SETTING.TXT'), /BBS_TITLE=sandbox/);
    const boardResponse = await fetch(origin + '/sandbox/');
    assert.equal(boardResponse.status, 200);
    assert.match(boardResponse.headers.get('content-type'), /text\/html;?\s*charset=UTF-8/i);
    const boardHtml = await boardResponse.text();
    assert.match(boardHtml, /^<!DOCTYPE html>/);
    assert.match(boardHtml, /<title>sandbox<\/title>/);
    assert.match(boardHtml, /<h1[^>]*>sandbox<\/h1>/);
    assert.ok(boardHtml.includes('<b>rules</b>'), 'head.txt は無エスケープで埋め込まれる');
    // island の data-serialized-props（JSON）には属性としてエスケープされた文字列が入る。描画部分だけを見る。
    assert.ok(!boardHtml.replace(/data-serialized-props="[^"]*"/g, '').includes('&lt;b&gt;rules'));
    assert.match(boardHtml, /<script type="module" src="\/static\/client\.js"><\/script>/);
    const clientScriptResponse = await fetch(origin + '/static/client.js');
    assert.equal(clientScriptResponse.status, 200);
    assert.match(clientScriptResponse.headers.get('content-type'), /javascript/);
    const stylesheet = boardHtml.match(/<link[^>]+href="([^"]+\.css)"/);
    assert.ok(stylesheet, '板トップが本番ビルドの CSS を読み込む');
    const stylesheetResponse = await fetch(origin + stylesheet[1]);
    assert.equal(stylesheetResponse.status, 200);
    assert.match(stylesheetResponse.headers.get('content-type'), /text\/css/);
    assert.equal((await save('/admin/access', {rules: '[<><><>deny'})).status, 400);
    assert.equal((await save('/admin/access', {rules: '^sandbox$<><><>deny'})).status, 303);
    const rejectedPost = await postResponse('sandbox', '', 'hello', 'blocked');
    assert.equal(rejectedPost.status, 200);
    assert.equal(rejectedPost.headers.get('content-type'), 'text/html;charset=UTF-8');
    const rejectedHtml = await rejectedPost.text();
    assert.match(rejectedHtml, /アクセス規制/);
    assert.match(rejectedHtml, /<!-- 2ch_X:error -->/);
    assert.doesNotMatch(rejectedHtml, /static\/client\.js/, '専ブラ向けの画面にクライアントスクリプトは要らない');
    const monazilla = (cookie = '') => fetch(origin + '/test/bbs.cgi', {
      method: 'POST',
      headers: {
        'content-type': 'application/x-www-form-urlencoded',
        cookie,
        'user-agent': 'Monazilla/1.00 (IntegrationBrowser)',
        referer: 'http://127.0.0.1:8787/',
        'CF-Connecting-IP': '192.0.2.2',
      },
      body: 'bbs=sandbox&key=&MESSAGE=hello&FROM=&mail=&subject=blocked&time=1&submit=%8F%91%82%AB%8D%9E%82%DE',
    });
    const confirmation = await monazilla();
    assert.equal(confirmation.headers.get('x-resnum'), null);
    const prompt = new TextDecoder('shift_jis').decode(await confirmation.arrayBuffer());
    assert.match(prompt, /2ch_X:cookie/);
    const monazillaResponse = await monazilla(confirmation.headers.getSetCookie().find(c => c.startsWith('WrtConfirmKey=')).split(';')[0]);
    assert.match(monazillaResponse.headers.get('set-cookie'), /WrtAgreementKey=/);
    assert.equal(monazillaResponse.status, 200);
    assert.equal(monazillaResponse.headers.get('content-type'), 'text/html;charset=Shift_JIS');
    const monazillaHtml = new TextDecoder('shift_jis').decode(await monazillaResponse.arrayBuffer());
    assert.match(monazillaHtml, /<!-- 2ch_X:error -->/);
    assert.match(monazillaHtml, /アクセス規制/);
    assert.equal(await publicText('/sandbox/subject.txt'), '');
    await save('/admin/access', {rules: ''});
    await save('/admin/ngwords', {rules: '<><>forbidden<>deny'});
    assert.match(await post('sandbox', '', 'hello', 'forbidden title'), /NGワード/);
    await save('/admin/ngwords', {rules: ''});
    assert.match(await post('sandbox', '', 'original message', 'thread title'), /書きこみました/);
    const subject = await publicText('/sandbox/subject.txt');
    const key = subject.match(/^(\d{10})\.dat/)[1];
    const listResponse = await fetch(origin + '/sandbox/?type=subback');
    assert.equal(listResponse.status, 200, 'KB-37: スレがある板も描画できる');
    const listHtml = await listResponse.text();
    assert.match(listHtml, /thread title/);
    assert.ok(listHtml.includes(`/test/read.cgi/sandbox/${key}/`));
    assert.match(listHtml, /https:\/\/github.com\/MontereyLangit\/3ch/);
    assert.match(await (await fetch(origin + '/sandbox/')).text(), /thread title/, '既定はスレ一覧');
    const threadPath = origin + '/test/read.cgi/sandbox/' + key + '/';
    for (const selection of ['', '1', '1/', '1-1', '1-', 'l50']) {
      const page = await fetch(threadPath + selection);
      assert.equal(page.status, 200, selection);
      assert.match(page.headers.get('content-type'), /text\/html/i);
      const html = await page.text();
      assert.match(html, /thread title/);
      assert.match(html, /original message/);
      assert.match(html, /<dt id="1">/);
      assert.match(html, /id="reply"/);
      assert.match(html, /<header[^>]*class="site-header[ "]/);
      assert.doesNotMatch(html, /<dt[^>]*>.*&lt;\/?b&gt;/);
      assert.doesNotMatch(html, /<!-- 3chiko\.html -->/);
    }
    for (const selection of ['0', '2-1', '2', 'l0']) {
      assert.equal((await fetch(threadPath + selection)).status, 404, selection);
    }
    const menuResponse = await fetch(origin + '/bbsmenu.html');
    assert.equal(menuResponse.status, 200);
    assert.equal(menuResponse.headers.get('content-type'), 'text/html;charset=Shift_JIS');
    const menuHtml = new TextDecoder('shift_jis').decode(await menuResponse.arrayBuffer());
    assert.doesNotMatch(menuHtml, /href="https:\/\/www\.3ch\.io\/sandbox\/"/, 'カテゴリ未設定の板は投稿後も掲載しない');
    assert.match(menuHtml, /<script type="module" src="\/static\/client\.js"><\/script><\/head><body[^>]*><honox-island component-name="\/app\/islands\/bbs-menu\.tsx"[^>]*><\/honox-island><font/, 'BBSMENU は island の入口だけを足す');
    const feedResponse = await fetch(origin + '/sandbox/?type=feed&sort=new');
    assert.equal(feedResponse.status, 200);
    const feedHtml = await feedResponse.text();
    const feed = JSDOM.fragment(feedHtml);
    assert.match(feed.querySelector('.feed-title a').textContent, /thread title/);
    assert.equal(feed.querySelector('.feed .thread [name="key"]').value, key);
    assert.equal(feed.querySelector('.feed .thread textarea').rows, 1);
    assert.equal(feed.querySelector('.subback'), null);
    assert.doesNotMatch(feedHtml, /Coming Soon…/);
    const path = `/admin/thread?bbs=sandbox&key=${key}`;
    const creationSettings = {
      action: 'saveCreationLimit', BBS_THREAD_TATESUGI: '3', BBS_THREAD_TATESUGI_RESET: '180000',
      BBS_THREAD_JUNBAN: '1', BBS_THREAD_JUNBAN_RESET: '180000', BBS_THREAD_JUNBAN_AS_ONLY: 'AS2516, 4713',
    };
    assert.match(await (await get('/admin/board?bbs=sandbox')).text(), /saveCreationLimit/);
    assert.equal((await save('/admin/board?bbs=sandbox', creationSettings)).status, 303);
    assert.equal((await save('/admin/board?bbs=sandbox', { ...creationSettings, BBS_THREAD_JUNBAN_AS_ONLY: 'invalid' })).status, 400);
    const savedCreationSettings = await publicText('/sandbox/SETTING.TXT');
    assert.equal((await save('/admin/board?bbs=sandbox', { ...creationSettings, BBS_THREAD_JUNBAN_AS_ONLY: '2516\nBBS_TITLE=injected' })).status, 400);
    assert.equal(await publicText('/sandbox/SETTING.TXT'), savedCreationSettings);
    assert.match(await publicText('/sandbox/SETTING.TXT'), /BBS_TITLE=sandbox/);
    await new Promise(resolve => setTimeout(resolve, 1100));
    const rateLimited = await postResponse('sandbox', '', 'another message', 'another title');
    assert.equal(rateLimited.status, 200);
    assert.equal(rateLimited.headers.get('x-threadkey'), null);
    const rateLimitedHtml = await rateLimited.text();
    assert.match(rateLimitedHtml, /スレッドを立てすぎ/);
    assert.match(rateLimitedHtml, /<!-- 2ch_X:error -->/);
    assert.doesNotMatch(rateLimitedHtml, /運用情報板|ログファイルに書けませんでした/);
    assert.equal(await publicText('/sandbox/subject.txt'), subject);
    assert.match(await post('sandbox', key, 'second message'), /書きこみました/);
    const dat = await publicText(`/sandbox/dat/${key}.dat`);
    const replies = dat.trimEnd().split('\n').map((row, i) => [String(i + 1), row.split('<>')[3]]);
    assert.equal(replies.length, 2);
    for (const [selection, expected] of [['', replies], ['2-', replies.slice(1)], ['l1/', replies.slice(1)]]) {
      const document = JSDOM.fragment(await (await fetch(threadPath + selection)).text());
      const rendered = [...document.querySelectorAll('dl > dt')].map(dt => [dt.id, dt.nextElementSibling.textContent]);
      assert.deepEqual(rendered, expected, selection);
    }
    assert.equal((await save(path, {action: 'stop'})).status, 303);
    assert.match(await post('sandbox', key), /停止/);
    assert.match(await publicText('/sandbox/subject.txt'), /\(2\)/);
    await save(path, {action: 'resume'});
    assert.match(await post('sandbox', key, 'third message'), /書きこみました/);
    assert.equal((await save(path, {
      action: 'editRes',
      number: '2',
      name: '<script>',
      mail: '',
      message: 'edited message'
    })).status, 303);
    assert.match(await publicText(`/sandbox/dat/${key}.dat`), /&lt;script&gt;.*edited message/);
    assert.equal((await save(path, {action: 'deleteRes', number: '1'})).status, 303);
    assert.match(await publicText(`/sandbox/dat/${key}.dat`), /^あぼーん<>あぼーん<>あぼーん<>あぼーん<>thread title/);
    const abonedResponse = await fetch(origin + `/sandbox/dat/${key}.dat`, {
      headers: {
        range: 'bytes=10-',
        'if-modified-since': new Date(Date.now() + 86400000).toUTCString()
      }
    });
    assert.equal(abonedResponse.status, 200, 'あぼーん後は古い差分キャッシュを使わず全文を返す');
    assert.equal((await save(path, {action: 'deleteRes', number: '999'})).status, 400);
    assert.equal((await save(path, {action: 'move', targetBoard: 'destination', targetKey: '1800000001'})).status, 303);
    assert.equal((await fetch(origin + `/sandbox/dat/${key}.dat`)).status, 404);
    assert.equal(await publicText('/sandbox/subject.txt'), '');
    assert.match(await publicText('/destination/subject.txt'), /1800000001.dat<>thread title.* \(3\)/);
    const archive = await (await fetch(origin + `/sandbox/kako/${key.slice(0, 4)}/subject.txt`, {headers: {'if-modified-since': new Date(Date.now() + 86400000).toUTCString()}})).text();
    assert.doesNotMatch(archive, new RegExp(key));
    const moved = '/admin/thread?bbs=destination&key=1800000001';
    assert.match(await (await get(path)).text(), /IP:/);
    assert.equal((await save(moved, {action: 'move', targetBoard: 'sandbox', targetKey: key})).status, 400);
    assert.match(await post('destination', '1800000001', 'after move'), /書きこみました/);
    const concurrent = await Promise.all([postResponse('destination', '1800000001', 'concurrent A'), postResponse('destination', '1800000001', 'concurrent B')]);
    assert.deepEqual(concurrent.map(response => Number(response.headers.get('x-resnum'))).sort(), [5, 6]);
    assert.equal((await save(moved, {action: 'delete'})).status, 303);
    assert.equal((await fetch(origin + '/destination/dat/1800000001.dat')).status, 404);
    assert.equal(await publicText('/destination/subject.txt'), '');
    assert.match(await (await get(moved)).text(), /edited message/);
    assert.match(await (await get(moved)).text(), /IP:/);
    assert.match(await (await get('/admin/threads?bbs=destination')).text(), /1800000001/);
    assert.doesNotMatch(await post('destination', '1800000001'), /<title>書きこみました/);
    await save('/admin/board?bbs=closedboard', {action: 'save', settings: 'BBS_HEISA=checked', head: ''});
    assert.match(await post('closedboard', '', 'message', 'closed board'), /停止/);
  });
});
