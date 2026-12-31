import assert from 'node:assert/strict';
import { describe, test } from 'vitest';
import { checkRead, checkWrite, defaultProfiles, findProfile, SenbraClient } from '../../tools/senbra-sim/index.mjs';
import { useWorker } from './support/harness.js';

const localReferer = 'http://127.0.0.1:8787';

/** 台帳に記録済みの不具合で失敗する検査。直したらここから消す */
const known = id => [
  'IBM 拡張文字', // KB-04
  ...(id === 'chmate' ? ['異体字セレクタ', 'dat の全文'] : []), // KB-51
];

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
  const open = (profile, index) => new SenbraClient(profile, {
    baseUrl: worker().origin, refererOrigin: localReferer, headers: { 'CF-Connecting-IP': `192.0.2.${index + 1}` },
  });

  test.concurrent.each(defaultProfiles.map((profile, index) => ({ profile, index })))('$profile.name', async ({ profile, index }) => {
    const bbs = await board(index);
    const written = await checkWrite(open(profile, index), { board: bbs, title: `検証 ${profile.id}` });
    assert.ok(written.key, JSON.stringify(written.checks));
    const checks = [...written.checks, ...await checkRead(open(profile, index), { board: bbs, key: written.key })];
    assert.deepEqual(checks.filter(({ status }) => status === 'fail').map(({ name }) => name), known(profile.id), JSON.stringify(checks, null, 2));
  });

  test('Siki の既定の UA（Chrome）では、読めるが書けない', async () => {
    const bbs = await board(90);
    const result = await open(findProfile('siki-default'), 90).post({ board: bbs, subject: '検証', message: '本文' });
    assert.equal(result.kind, 'error');
    assert.match(result.message, /Monazilla\/1\.00/);
  });
});
