import { afterAll, beforeAll, describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { deniedRequests } from './support/deny-outbound.js';
import { assertLocalOnly, toWorkerInput, useWorker } from './support/harness.js';

/** ループバックで待ち受け、/redirect?to=URL&status=N なら URL へリダイレクトし、それ以外は受けたリクエストを JSON で返すサーバー */
const redirector = { origin: '' };
const server = createServer((request, response) => {
  const url = new URL(request.url, 'http://127.0.0.1');
  if (url.pathname === '/redirect') {
    response.writeHead(Number(url.searchParams.get('status') ?? '302'), { location: url.searchParams.get('to') });
    response.end();
    return;
  }
  const chunks = [];
  request.on('data', chunk => chunks.push(chunk));
  request.on('end', () => {
    response.writeHead(200, { 'content-type': 'application/json' });
    response.end(JSON.stringify({
      method: request.method,
      path: url.pathname,
      body: Buffer.concat(chunks).toString(),
      contentType: request.headers['content-type'] ?? null,
    }));
  });
});

beforeAll(async () => {
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  redirector.origin = `http://127.0.0.1:${server.address().port}`;
});

afterAll(async () => {
  await new Promise(resolve => server.close(resolve));
});

describe('統合テストのハーネス: Worker から外部へ通信しない', () => {
  const worker = useWorker({ kind: 'standalone', configPath: 'wrangler.outbound-probe.jsonc' });

  test('Worker からループバック以外への fetch は外へ出ずに失敗し、拒否した URL が残る', async () => {
    const response = await fetch(worker().origin + '/');
    assert.equal(response.status, 200);
    const result = await response.json();
    // 拒否は Worker に 500 の応答として届く（Miniflare が外向き fetch の例外を応答に変える）
    assert.equal(result.status, 500, JSON.stringify(result));
    assert.match(result.body, /外部への通信は禁止されています: https:\/\/example\.com/);
    assert.ok(deniedRequests.includes('https://example.com/'), JSON.stringify(deniedRequests));
  });

  test('ループバックからループバック以外へのリダイレクトは追わずに失敗し、リダイレクト先が残る', async () => {
    const target = `${redirector.origin}/redirect?to=${encodeURIComponent('https://example.com/from-worker')}`;
    const response = await fetch(`${worker().origin}/?target=${encodeURIComponent(target)}`);
    assert.equal(response.status, 200);
    const result = await response.json();
    assert.equal(result.status, 500, JSON.stringify(result));
    assert.match(result.body, /外部への通信は禁止されています: https:\/\/example\.com/);
    assert.ok(deniedRequests.includes('https://example.com/from-worker'), JSON.stringify(deniedRequests));
  });
});

describe('統合テストのハーネス: Node の fetch のリダイレクト追従', () => {
  const redirect = (to, status = 302) => `${redirector.origin}/redirect?status=${status}&to=${encodeURIComponent(to)}`;

  test('ループバック以外へのリダイレクトは、追従・相対の連鎖のどちらでも宛先ごとに拒否する', async () => {
    await assert.rejects(fetch(redirect('https://example.com/direct')), /外部への通信は禁止されています: https:\/\/example\.com/);
    assert.ok(deniedRequests.includes('https://example.com/direct'), JSON.stringify(deniedRequests));
    const chained = `/redirect?to=${encodeURIComponent('https://example.org/chained')}`;
    await assert.rejects(fetch(redirect(chained, 307), { method: 'POST', body: 'x' }), /外部への通信は禁止されています: https:\/\/example\.org/);
    assert.ok(deniedRequests.includes('https://example.org/chained'), JSON.stringify(deniedRequests));
  });

  test('ループバック内のリダイレクトは fetch 仕様どおりに追う（302 の POST は GET に、307 は本文と Content-Type を保つ）', async () => {
    const init = { method: 'POST', body: 'payload', headers: { 'content-type': 'text/plain' } };
    const viaFound = await (await fetch(redirect('/echo', 302), init)).json();
    assert.deepEqual(viaFound, { method: 'GET', path: '/echo', body: '', contentType: null });
    const viaTemporary = await (await fetch(redirect('/echo', 307), init)).json();
    assert.deepEqual(viaTemporary, { method: 'POST', path: '/echo', body: 'payload', contentType: 'text/plain' });
    const form = await (await fetch(redirect('/echo', 307), { method: 'POST', body: new URLSearchParams({ a: '1' }) })).json();
    assert.deepEqual(form, { method: 'POST', path: '/echo', body: 'a=1', contentType: 'application/x-www-form-urlencoded;charset=UTF-8' });
  });

  test('redirect: manual はリダイレクトを追わずにそのまま返す', async () => {
    const response = await fetch(redirect('https://example.com/manual'), { redirect: 'manual' });
    assert.equal(response.status, 302);
    assert.equal(response.headers.get('location'), 'https://example.com/manual');
    assert.equal(deniedRequests.includes('https://example.com/manual'), false);
  });
});

describe('統合テストのハーネス: 本番の設定からテスト用の設定を作る', () => {
  test('本番の salt・IMGUR_CLIENT_ID はテスト値に置き換え、指定した vars を重ねる', () => {
    const { config } = toWorkerInput({ kind: 'production', vars: { ADMIN_PASSWORD: 'local-integration-password' } });
    assert.equal(config.vars.salt, 'local-integration-salt');
    assert.equal(config.vars.IMGUR_CLIENT_ID, 'local-integration-imgur-client-id');
    assert.equal(config.vars.ADMIN_PASSWORD, 'local-integration-password');
    assert.equal(Object.hasOwn(config, 'env'), false);
  });

  test('許可していないバインディングの種類や remote 指定があれば起動前に拒否する', () => {
    const base = { name: 'probe', main: '/probe.mjs', compatibility_date: '2026-10-02' };
    assert.doesNotThrow(() => assertLocalOnly(base, 'probe'));
    assert.throws(() => assertLocalOnly({ ...base, ai: { binding: 'AI' } }, 'probe'), /許可していない設定があります: ai/);
    assert.throws(() => assertLocalOnly({ ...base, services: [{ binding: 'API', service: 'api' }] }, 'probe'), /許可していない設定があります: services/);
    assert.throws(() => assertLocalOnly({ ...base, kv_namespaces: [{ binding: 'CAP', id: 'x', remote: true }] }, 'probe'),
      /remote 指定.*config\.kv_namespaces\[0\]\.remote/);
    assert.throws(() => assertLocalOnly({ ...base, r2_buckets: [{ binding: 'ch3www', bucket_name: 'x', remote: true }] }, 'probe'), /remote 指定/);
    assert.throws(() => assertLocalOnly({ ...base, r2_buckets: [{ binding: 'ch3www', bucket_name: 'x', experimental_remote: true }] }, 'probe'), /remote 指定/);
  });
});
