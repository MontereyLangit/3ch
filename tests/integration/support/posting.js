import assert from 'node:assert/strict';

/** テスト専用WorkerでTurnstileを差し替え、実際のClient-ID認証を通す */
export async function postingLogin(origin, address) {
  const ua = 'IntegrationBrowser/1.0';
  const login = await fetch(origin + '/auth/api/client-id/', {
    method: 'POST', headers: { origin, 'user-agent': ua, 'CF-Connecting-IP': address, 'content-type': 'application/json' },
    body: JSON.stringify({ turnstileToken: 'ok', device: { os: ua, cores: 8, screen: '1920x1080', arch: 'Win32', webgl: 'Intel' } })
  });
  assert.equal(login.status, 200);
  const cookie = login.headers.get('set-cookie').split(';')[0];
  return { ua, cookie };
}
