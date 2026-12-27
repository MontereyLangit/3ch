import { describe, test } from 'vitest';
import assert from 'node:assert/strict';
import { useWorker } from './support/harness.js';

describe('Wrangler: SQLite DO の同期 KV と SQL が同じトランザクションで確定・取消される', () => {
  const worker = useWorker({ kind: 'standalone', configPath: 'wrangler.storage-probe.jsonc' });

  test('同じ DO を繰り返し実行しても確定・取消・直列化の結果が変わらない', async () => {
    const { origin } = worker();
    const expected = {
      available: true,
      syncReadsAsync: true,
      commit: true,
      jsRollback: true,
      sqlRollback: true,
      serializer: true,
      cachedReadCoherent: true,
    };
    // 同じ DO を再利用し、既存の表・キャッシュがあっても結果が変わらないことを確認する。
    for (let attempt = 0; attempt < 2; attempt++) {
      const response = await fetch(origin + '/__test/storage-probe');
      assert.equal(response.status, 200);
      assert.deepEqual(await response.json(), expected);
    }
    assert.equal((await fetch(origin + '/__test/storage-probe', { method: 'POST', body: 'ignored' })).status, 405);
    assert.equal((await fetch(origin + '/missing')).status, 404);
  });
});
