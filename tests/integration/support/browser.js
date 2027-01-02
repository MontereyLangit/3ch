/** 認証のテストで使う User-Agent */
export const userAgent = 'Mozilla/5.0 Test';

/** userAgent と矛盾しない端末情報 */
export const device = { os: userAgent, cores: 8, screen: '1920x1080', arch: 'Win32', webgl: 'Intel' };

/**
 * Cookie を持ち回るブラウザ
 * @param {string} origin
 * @param {string} address 接続元の IP アドレス
 * @param {string} [agent]
 */
export const browser = (origin, address, agent = userAgent) => {
  const cookies = new Map();
  const request = async (path, { method = 'GET', body, headers = {} } = {}) => {
    const response = await fetch(origin + path, {
      method,
      redirect: 'manual',
      headers: {
        'User-Agent': agent, 'CF-Connecting-IP': address, Cookie: [...cookies].map(([name, value]) => `${name}=${value}`).join('; '),
        ...(method === 'POST' ? { Origin: origin, 'Content-Type': 'application/json' } : {}), ...headers,
      },
      body: body === undefined || body instanceof URLSearchParams ? body : JSON.stringify(body),
    });
    for (const line of response.headers.getSetCookie()) {
      const [, name, value] = /^([^=]+)=([^;]*)/.exec(line);
      if (value === '') cookies.delete(name); else cookies.set(name, value);
    }
    return response;
  };
  const json = async (path, options) => {
    const response = await request(path, options);
    return { response, http: response.status, ...(await response.json()) };
  };
  const submit = async (path, fields) => {
    const response = await request(path, {
      method: 'POST', body: new URLSearchParams(fields), headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    });
    return response.status;
  };
  return { cookies, request, json, submit, post: (path, body = {}) => json(path, { method: 'POST', body }) };
};
