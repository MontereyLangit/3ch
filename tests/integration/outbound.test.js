import { describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { deniedRequests } from './support/deny-outbound.js';
import { assertLocalOnly, toWorkerInput, useWorker } from './support/harness.js';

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
