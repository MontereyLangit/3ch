import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { describe, test } from 'vitest';
import { checkRead, checkWrite, defaultProfiles, findProfile, protocol, SenbraClient, sjis } from '../../tools/senbra-sim/index.mjs';
import { useWorker } from './support/harness.js';

const localReferer = 'http://127.0.0.1:8787';

describe('Wrangler: 主要な専ブラの通信の再現', () => {
  const worker = useWorker({
    kind: 'production', vars: { ADMIN_PASSWORD: 'local-integration-password', AUTH_SECRET: 'local-integration-auth-secret-0123456789' },
  });

  // 板を分けて、スレッドキーの重複とスレ立て規制を避ける
  const board = async index => {
    const bbs = `senbra${index}`;
    const { origin } = worker();
    const response = await fetch(`${origin}/admin/board?bbs=${bbs}`, {
      method: 'POST', redirect: 'manual',
      headers: { authorization: 'Basic ' + Buffer.from('admin:local-integration-password').toString('base64'), origin },
      body: new URLSearchParams({ action: 'save', head: '', settings: 'BBS_TITLE=専ブラ検証板\nBBS_FR_LEVEL=off' }),
    });
    assert.equal(response.status, 303);
    return bbs;
  };
  const open = (profile, index, headers = {}) => new SenbraClient(profile, {
    baseUrl: worker().origin, refererOrigin: localReferer, headers: { 'CF-Connecting-IP': `192.0.2.${index + 1}`, ...headers },
  });

  test.concurrent.each(defaultProfiles.map((profile, index) => ({ profile, index })))('$profile.name', async ({ profile, index }) => {
    const bbs = await board(index);
    const written = await checkWrite(open(profile, index), { board: bbs, title: `検証 ${profile.id}` });
    assert.ok(written.key, JSON.stringify(written.checks));
    const checks = [...written.checks, ...await checkRead(open(profile, index), { board: bbs, key: written.key })];
    assert.deepEqual(checks.filter(({ status }) => status === 'fail').map(({ name }) => name), [], JSON.stringify(checks, null, 2));
  });

  test('KB-53: 本番のホストでも、専ブラは HTTP のまま警告を見て書き込め、ほかは HTTPS へ転送する', async () => {
    const bbs = await board(91);
    const host = { Host: 'www.3ch.io' };
    const written = await checkWrite(open(findProfile('chmate'), 91, host), { board: bbs, title: 'HTTP' });
    assert.deepEqual(written.checks.filter(({ status }) => status === 'fail'), []);
    const confirm = await open(findProfile('chmate'), 92, host).request('/test/bbs.cgi', {
      method: 'POST', body: `bbs=${bbs}&key=${written.key}&FROM=&mail=&MESSAGE=a&time=1&submit=%8F%91%82%AB%8D%9E%82%DE`,
      headers: { 'Content-Type': 'application/x-www-form-urlencoded', Referer: localReferer },
    });
    assert.match(sjis.decode(confirm.body), /2ch_X:cookie.*<font color="#FF0000">この接続はHTTP接続で行われており、TLS暗号化されていません。<br>/s);
    assert.match(confirm.headers['set-cookie'][0], /^WrtAgreementKey=[^;]+; Max-Age=\d+; Path=\/; HttpOnly$/);
    const web = await open(findProfile('siki-default'), 93, host).request(`/${bbs}/?sort=new`);
    // Wrangler の開発用プロキシが Location の https を http に書き換えるので、https であることは PlainHttpMiddlewareSuite で確かめる
    assert.deepEqual([web.status, web.headers.location?.replace(/^https?:/, '')], [308, `//www.3ch.io/${bbs}/?sort=new`]);
  });

  test('KB-04: IBM 拡張文字をすべて、送ったとおりに dat で返す', async () => {
    const bbs = await board(92);
    const text = Object.values(JSON.parse(readFileSync('tests/golden/sjis-ibm-extension.json', 'utf8'))).join('');
    const client = open(findProfile('jane-style'), 94);
    await client.post({ board: bbs, subject: 'IBM', message: text });
    const [{ key }] = (await client.subject(bbs)).threads;
    assert.equal(protocol.messageText((await client.dat(bbs, key)).posts[0].message), text);
  });

  test('Siki の既定の UA（Chrome）では、読めるが書けない', async () => {
    const bbs = await board(90);
    const result = await open(findProfile('siki-default'), 90).post({ board: bbs, subject: '検証', message: '本文' });
    assert.equal(result.kind, 'error');
    assert.match(result.message, /Monazilla\/1\.00/);
  });
});
