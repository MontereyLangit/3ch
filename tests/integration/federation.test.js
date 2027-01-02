import { describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { createHash, createSign, createVerify, generateKeyPairSync } from 'node:crypto';
import { browser, device } from './support/browser.js';
import { useWorker } from './support/harness.js';

const site = 'https://3ch.example';
const group = `${site}/ap/actors/bbs_sandbox/`;
const alice = 'https://remote.example/users/alice';
const everyone = 'https://www.w3.org/ns/activitystreams#Public';
const { publicKey, privateKey } = generateKeyPairSync('rsa', {
  modulusLength: 2048, publicKeyEncoding: { type: 'spki', format: 'pem' }, privateKeyEncoding: { type: 'pkcs8', format: 'pem' },
});

describe('Wrangler: ActivityPubの連合', () => {
  const worker = useWorker({
    kind: 'production',
    main: 'federation-worker.mjs',
    vars: {
      AUTH_SECRET: 'local-integration-auth-secret-0123456789', TURNSTILE_SITE_KEY: 'site-key', TURNSTILE_SECRET_KEY: 'test',
      ADMIN_PASSWORD: 'local-integration-password', ACTIVITYPUB_ORIGIN: site,
    },
  });
  const get = (path, headers = {}) => fetch(worker().origin + path, { redirect: 'manual', headers });
  const json = async path => (await get(path)).json();
  const authorization = 'Basic ' + Buffer.from('admin:local-integration-password').toString('base64');
  const admin = (path, data) => fetch(worker().origin + path, {
    method: 'POST', redirect: 'manual', headers: { authorization, origin: worker().origin }, body: new URLSearchParams(data),
  });
  const dat = async key => new TextDecoder('shift_jis').decode(await (await get(`/sandbox/dat/${key}.dat`)).arrayBuffer()).split('\n').slice(0, -1);

  /** 条件を満たす配送が届くまで待つ */
  const delivered = async matches => {
    const deadline = Date.now() + 15_000;
    for (;;) {
      const all = await json('/__test/deliveries');
      const found = all.find(delivery => matches(JSON.parse(delivery.body)));
      if (found !== undefined) return found;
      if (Date.now() > deadline) assert.fail(`届かなかった: ${all.map(delivery => JSON.parse(delivery.body).type)}`);
      await new Promise(resolve => setTimeout(resolve, 100));
    }
  };

  /** alice の鍵で署名して共通の inbox に送る */
  const send = async (activity, { body = JSON.stringify(activity), host = '3ch.example', key = privateKey, tamper = '' } = {}) => {
    const date = new Date().toUTCString();
    const digest = `SHA-256=${createHash('sha256').update(body).digest('base64')}`;
    const text = `(request-target): post /ap/inbox/\nhost: ${host}\ndate: ${date}\ndigest: ${digest}`;
    const signature = createSign('sha256').update(text).sign(key, 'base64');
    return (await fetch(`${worker().origin}/ap/inbox/`, {
      method: 'POST',
      headers: {
        date, digest, 'content-type': 'application/activity+json',
        signature: `keyId="${alice}#main-key",algorithm="rsa-sha256",headers="(request-target) host date digest",signature="${signature}"`,
      },
      body: body + tamper,
    })).status;
  };
  const note = (number, fields) => ({
    id: `https://remote.example/notes/${number}`, type: 'Note', attributedTo: alice, to: [everyone], cc: [group], content: '<p>本文</p>', ...fields,
  });
  const create = object => ({ id: `${object.id}#create`, type: 'Create', actor: alice, object });

  test('板のActor・WebFinger・NodeInfoを公開し、フォロー、双方向の投稿、編集、削除を配送する', async () => {
    const { origin } = worker();
    await fetch(`${origin}/__test/documents`, { method: 'POST', body: JSON.stringify({
      [alice]: {
        id: alice, type: 'Person', preferredUsername: 'alice', name: 'Alice ★', inbox: `${alice}/inbox`,
        endpoints: { sharedInbox: 'https://remote.example/inbox' },
        publicKey: { id: `${alice}#main-key`, owner: alice, publicKeyPem: publicKey },
      },
    }) });
    assert.equal((await admin('/admin/board/?bbs=sandbox', {
      action: 'save', head: '<i>仲良く</i> &lt;b&gt;', settings: 'BBS_TITLE=砂場\nTHREADIVERSE_774_POST=allowed\nBBS_FR_LEVEL=off\n',
    })).status, 303);

    const finger = await json(`/.well-known/webfinger?resource=${encodeURIComponent('acct:bbs_sandbox@3ch.example')}`);
    assert.equal(finger.links.find(link => link.rel === 'self').href, group);
    assert.equal((await get('/.well-known/webfinger?resource=acct:bbs_sandbox@evil.example')).status, 404);
    const [link] = (await json('/.well-known/nodeinfo')).links;
    assert.equal((await json(new URL(link.href).pathname)).software.name, '3ch');
    const actor = await json('/ap/actors/bbs_sandbox/');
    assert.deepEqual([actor.id, actor.type, actor.name], [group, 'Group', '砂場']);
    assert.match(actor.summary, /^<p>2ch型掲示板『３ちゃんねる』（3ch\.example）の砂場板<br>.*<p>板概要・ローカルルール：<br>仲良く &lt;b&gt;<\/p>$/);
    assert.deepEqual(actor.icon, { type: 'Image', url: `${site}/static/board_icon.png` });
    for (const path of ['/static/board_icon.png', '/favicon.ico']) assert.match((await get(path)).headers.get('content-type'), /^image\//);
    const anonymous = await json('/ap/actors/774_sandbox/');
    assert.deepEqual(anonymous.icon, { type: 'Image', url: `${site}/774.png` });
    assert.equal((await get('/774.png')).headers.get('content-type'), 'image/png');
    assert.match(anonymous.summary, /砂場板（@bbs_sandbox@3ch\.example）の名無し<br>/);

    const follow = { id: 'https://remote.example/follows/1', type: 'Follow', actor: alice, object: group };
    assert.equal(await send(follow, { tamper: ' ' }), 401);
    assert.equal(await send(follow, { host: 'evil.example' }), 401);
    assert.equal(await send(follow), 202);
    const accept = await delivered(activity => activity.type === 'Accept');
    assert.equal(JSON.parse(accept.body).object.id, follow.id);
    const { headers } = accept;
    const signed = `(request-target): post /users/alice/inbox\nhost: remote.example\ndate: ${headers.Date}\ndigest: ${headers.Digest}`;
    const signature = /signature="([^"]+)"/.exec(headers.Signature)[1];
    assert.ok(createVerify('sha256').update(signed).verify(actor.publicKey.publicKeyPem, signature, 'base64'));
    assert.equal((await json('/ap/actors/bbs_sandbox/followers/')).totalItems, 1);

    // 登録済みの名無しの投稿は、板の匿名Actorの投稿として届く
    const page = browser(origin, '192.0.2.50');
    await page.post('/auth/api/client-id/', { turnstileToken: 'ok', device });
    const { handle } = await page.post('/auth/api/email/register/', { username: 'nick', email: 'nick@example.com', turnstileToken: 'ok', device });
    let mails = [];
    while (mails.length === 0) mails = await json('/__test/mails');
    const code = /[0-9]{8}/.exec(mails[0].text)[0];
    assert.equal((await page.post('/auth/api/email/verify/', { handle, code })).account.registered, true);
    const image = 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==';
    const icon = await page.post('/auth/api/icon/', { image });
    const nick = await json('/ap/actors/nick/');
    assert.deepEqual([nick.type, nick.icon.url], ['Person', `${site}${icon.path}`]);
    const post = async fields => {
      const response = await page.request('/test/bbs.cgi', {
        method: 'POST',
        body: new URLSearchParams({ bbs: 'sandbox', key: '', FROM: '', mail: '', subject: '', time: '1', submit: '書き込む', ...fields }),
        headers: { 'Content-Type': 'application/x-www-form-urlencoded', Referer: 'http://127.0.0.1:8787/' },
      });
      assert.match(await response.text(), /書きこみました/);
    };
    await post({ subject: '連合スレ', MESSAGE: 'こんにちは' });
    const thread = JSON.parse((await delivered(activity => activity.object?.type === 'Create')).body).object.object;
    assert.deepEqual([thread.type, thread.name, thread.attributedTo], ['Page', '連合スレ', `${site}/ap/actors/774_sandbox/`]);
    assert.match(thread.content, /こんにちは<br>\[ID:[\w+/]{8,10} \([^()]+\) \(主\)\]<\/p>$/);
    assert.match(thread._misskey_content, /^こんにちは\n\[ID:[^()]+ \([^()]+\) \(主\)\]$/);
    const key = thread.id.split('/').at(-3);
    const fetched = await json(new URL(thread.id).pathname);
    assert.deepEqual([fetched.id, fetched.type, fetched.name], [thread.id, 'Note', undefined]);
    assert.match(fetched.content, /^<p>スレタイ: 連合スレ<br>こんにちは/);
    const titled = await (await fetch(`${origin}${new URL(thread.id).pathname}`, { headers: { 'User-Agent': 'Lemmy/0.19.8; +https://lemmy.example' } })).json();
    assert.deepEqual([titled.id, titled.type, titled.name], [thread.id, 'Page', '連合スレ']);
    assert.equal((await json('/ap/actors/bbs_sandbox/outbox/')).orderedItems[0].object.object.id, thread.id);

    // 外部からの返信がレスになり、sageの返信は配送しない
    const reply = note(1, { inReplyTo: thread.id, content: '<p>こんばんは<br>&lt;b&gt;</p>' });
    assert.equal(await send(create(reply)), 202);
    assert.equal(await send(create(reply)), 202);
    let lines = await dat(key);
    assert.equal(lines.length, 2);
    assert.match(lines[1], /^Alice ☆<><>.* ID:@alice@remote\.example<> こんばんは <br> &lt;b&gt; <>$/);
    await post({ key, mail: 'sage', MESSAGE: '>>2 内緒' });
    await post({ key, FROM: '!id', MESSAGE: '>>2 どうも' });
    const answer = JSON.parse((await delivered(activity => activity.type === 'Create')).body).object;
    assert.deepEqual([answer.attributedTo, answer.inReplyTo], [`${site}/ap/actors/nick/`, reply.id]);
    assert.ok(answer.cc.includes(alice));
    assert.equal(answer._misskey_content, 'どうも');
    assert.match((await dat(key))[3], /^名無しさん[^@]*<><>.* ID:@nick<> /);
    assert.equal(answer.content, '<p>どうも</p>');
    // 外部の投稿者に宛てていない返信は、中継のほかに、フォロワー個人のinboxにも投稿者から届く
    await post({ key, MESSAGE: '>>1 スレ主へ' });
    const direct = await delivered(activity => activity.type === 'Create' && activity.object.content.includes('スレ主へ'));
    assert.equal(direct.url, `${alice}/inbox`);
    assert.equal(JSON.parse(direct.body).object.inReplyTo, thread.id);
    const bodies = (await json('/__test/deliveries')).map(delivery => delivery.body).join('');
    assert.doesNotMatch(bodies, /内緒|192\.0\.2\.50|nick@example\.com/);

    // 外部のスレ立て、編集、削除
    assert.equal(await send(create(note(2, { type: 'Page', name: '外部スレ' }))), 202);
    assert.match(new TextDecoder('shift_jis').decode(await (await get('/sandbox/subject.txt')).arrayBuffer()), /外部スレ \[ID:@alice@remote\.example ★\] \(1\)/);
    assert.equal(await send({ id: 'u', type: 'Update', actor: alice, object: { ...reply, content: '編集後' } }), 202);
    assert.match((await dat(key))[1], /<> 編集後 <>$/);
    assert.equal(await send({ id: 'd', type: 'Delete', actor: alice, object: { id: reply.id, type: 'Tombstone' } }), 202);
    lines = await dat(key);
    assert.match(lines[1], /あぼーん/);

    // 管理画面での削除を配送し、Objectは410になる
    assert.equal((await admin(`/admin/thread/?bbs=sandbox&key=${key}`, { action: 'deleteRes', number: '4' })).status, 303);
    assert.equal(JSON.parse((await delivered(activity => activity.type === 'Delete')).body).object.id, answer.id);
    assert.equal((await get(new URL(answer.id).pathname)).status, 410);

    // 板から外部のActorをフォローする
    assert.equal((await admin('/admin/board/?bbs=sandbox', { action: 'followActor', actor: alice })).status, 303);
    const following = JSON.parse((await delivered(activity => activity.type === 'Follow')).body);
    assert.equal(await send({ id: 'a', type: 'Accept', actor: alice, object: following }), 202);
    assert.match(await (await get('/admin/board/?bbs=sandbox', { authorization })).text(), /users\/alice（承認済み）/);

    // フォロー解除の後は届かない
    assert.equal(await send({ id: 'x', type: 'Undo', actor: alice, object: follow }), 202);
    assert.equal((await json('/ap/actors/bbs_sandbox/followers/')).totalItems, 0);
  });

  test('受信箱は Content-Length が無くても、本文の大きさを UTF-8 のバイト数で判定する', async () => {
    // ストリームで送ると Content-Length が付かない
    const post = body => fetch(`${worker().origin}/ap/inbox/`, { method: 'POST', body: new Blob([body]).stream(), duplex: 'half' });
    const limit = 1048576;
    assert.equal((await post('あ'.repeat(Math.ceil((limit + 1) / 3)))).status, 413);
    assert.equal((await post('あ'.repeat(Math.floor(limit / 3)))).status, 400, '上限以下なら本文の形式を調べる');
  });
});

describe('Wrangler: 連合の設定が無い環境', () => {
  const worker = useWorker({ kind: 'production' });

  test('ActivityPubのパスは404を返す', async () => {
    for (const path of ['/ap/actors/bbs_sandbox/', '/.well-known/webfinger?resource=acct:a@b', '/.well-known/nodeinfo', '/nodeinfo/2.1']) {
      assert.equal((await fetch(worker().origin + path)).status, 404, path);
    }
    assert.equal((await fetch(`${worker().origin}/ap/inbox/`, { method: 'POST', body: '{}' })).status, 404);
  });
});
