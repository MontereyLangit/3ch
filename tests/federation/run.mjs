// 手元の Mastodon・Misskey・Lemmy と 3ch の間で、フォローから削除までを通しで確かめる（手順は docs/development.md）
// 使い方: NODE_EXTRA_CA_CERTS=tests/federation/.certs/ca.pem node tests/federation/run.mjs [mastodon] [misskey] [lemmy]
import { execFileSync } from 'node:child_process';
import { dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { browser, device } from '../integration/support/browser.js';

const directory = dirname(fileURLToPath(import.meta.url));
const site = 'https://3ch.localhost';
const local = 'http://127.0.0.1:8787';
const run = Date.now().toString(36);
const board = `fedi${run}`;
const handle = `bbs_${board}`;
const password = 'local-only-password';
const selected = process.argv.slice(2);
const results = [];

const call = async (url, { method = 'GET', token, body } = {}) => {
  const response = await fetch(url, {
    method,
    headers: { ...(token && { authorization: `Bearer ${token}` }), ...(body && { 'content-type': 'application/json' }) },
    body: body && JSON.stringify(body),
  });
  const text = await response.text();
  if (!response.ok) throw new Error(`${method} ${url} -> ${response.status} ${text.slice(0, 200)}`);
  return text === '' ? undefined : JSON.parse(text);
};

/** 値が得られるまで待つ */
const until = async (label, find, seconds = 25) => {
  const deadline = Date.now() + seconds * 1000;
  let last;
  while (Date.now() < deadline) {
    try {
      const found = await find();
      if (found) return found;
    } catch (error) {
      last = error;
    }
    await new Promise(resolve => setTimeout(resolve, 500));
  }
  throw new Error(`タイムアウト: ${label}${last ? `（${last.message}）` : ''}`);
};

const check = async (label, work) => {
  try {
    const value = await work();
    results.push([true, label]);
    console.log(`ok   ${label}`);
    return value;
  } catch (error) {
    results.push([false, label]);
    console.log(`FAIL ${label}: ${error.message}`);
    return undefined;
  }
};

/** Mastodon の Web API */
const mastodon = async () => {
  const origin = 'https://mastodon.localhost';
  const script = `account = Account.create!(username: "u${run}")
user = User.new(account: account, email: "u${run}@example.com", password: "${password}", agreement: true, confirmed_at: Time.now.utc, approved: true)
user.save!(validate: false)
user.update_columns(approved: true)
app = Doorkeeper::Application.create!(name: "e2e", redirect_uri: "urn:ietf:wg:oauth:2.0:oob", scopes: "read write follow")
puts Doorkeeper::AccessToken.create!(application_id: app.id, resource_owner_id: user.id, scopes: "read write follow").token`;
  const token = execFileSync('docker', ['compose', 'exec', '-T', 'mastodon-web', 'bin/rails', 'runner', script], { cwd: directory })
    .toString().trim().split('\n').at(-1);
  const api = (path, method, body) => call(`${origin}/api/${path}`, { token, method, body });
  const find = async (type, q) => (await api(`v2/search?resolve=true&type=${type}&q=${encodeURIComponent(q)}`))[type][0];
  const home = async () => (await api('v1/timelines/home')).map(status => status.reblog ?? status);
  return {
    actor: `${origin}/users/u${run}`,
    follow: async () => {
      const account = await until('検索', () => find('accounts', `@${handle}@3ch.localhost`));
      await api(`v1/accounts/${account.id}/follow`, 'POST');
      await until('承認', async () => (await api(`v1/accounts/relationships?id[]=${account.id}`))[0].following);
      return account.id;
    },
    unfollow: id => api(`v1/accounts/${id}/unfollow`, 'POST'),
    findPost: async uri => (await home()).find(status => status.uri === uri),
    findReply: async (uri, post) => (await api(`v1/statuses/${post.id}/context`)).descendants.find(status => status.uri === uri),
    exists: async post => (await fetch(`${origin}/api/v1/statuses/${post.id}`, { headers: { authorization: `Bearer ${token}` } })).status === 200,
    reply: async (post, text) => api('v1/statuses', 'POST', { status: text, in_reply_to_id: post.id }),
    edit: (reply, text) => api(`v1/statuses/${reply.id}`, 'PUT', { status: text }),
    remove: reply => api(`v1/statuses/${reply.id}`, 'DELETE'),
    like: post => api(`v1/statuses/${post.id}/favourite`, 'POST'),
    unlike: post => api(`v1/statuses/${post.id}/unfavourite`, 'POST'),
    open: title => api('v1/statuses', 'POST', { status: `@${handle}@3ch.localhost ${title}\n本文です` }),
    publish: title => api('v1/statuses', 'POST', { status: title }),
  };
};

/** Misskey の API */
const misskey = async () => {
  const origin = 'https://misskey.localhost';
  const raw = (path, body) => call(`${origin}/api/${path}`, { method: 'POST', body });
  let admin;
  try {
    admin = (await raw('admin/accounts/create', { username: 'admin', password, setupPassword: 'local-only' })).token;
  } catch {
    admin = (await raw('signin-flow', { username: 'admin', password })).i;
  }
  await raw('admin/update-meta', { i: admin, federation: 'all' });
  const { token } = await raw('admin/accounts/create', { i: admin, username: `u${run}`, password });
  const api = (path, body) => raw(path, { i: token, ...body });
  const { id } = await api('i');
  const timeline = async () => (await api('notes/timeline', { limit: 50 })).map(note => note.renote && !note.text ? note.renote : note);
  return {
    actor: `${origin}/users/${id}`,
    follow: async () => {
      const user = await until('検索', () => api('users/show', { username: handle, host: '3ch.localhost' }));
      await api('following/create', { userId: user.id });
      await until('承認', async () => (await api('users/show', { userId: user.id })).isFollowing);
      return user.id;
    },
    unfollow: userId => api('following/delete', { userId }),
    findPost: async uri => (await timeline()).find(note => note.uri === uri),
    findReply: async (uri, _post, reply) => (await api('notes/children', { noteId: reply.id, limit: 30 })).find(note => note.uri === uri),
    exists: async post => (await fetch(`${origin}/api/notes/show`, {
      method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ i: token, noteId: post.id }),
    })).status === 200,
    reply: async (post, text) => (await api('notes/create', { text, replyId: post.id })).createdNote,
    remove: note => api('notes/delete', { noteId: note.id }),
    like: post => api('notes/reactions/create', { noteId: post.id, reaction: '👍' }),
    unlike: post => api('notes/reactions/delete', { noteId: post.id }),
    open: async title => (await api('notes/create', { text: `@${handle}@3ch.localhost ${title}\n本文です` })).createdNote,
    publish: async title => (await api('notes/create', { text: title })).createdNote,
  };
};

/** Lemmy の API */
const lemmy = async () => {
  const origin = 'https://lemmy.localhost';
  const { jwt } = await call(`${origin}/api/v3/user/login`, { method: 'POST', body: { username_or_email: 'lemmy_admin', password } });
  await call(`${origin}/api/v3/site`, {
    method: 'PUT', token: jwt, body: { registration_mode: 'Open', captcha_enabled: false, community_creation_admin_only: false },
  });
  const { jwt: token } = await call(`${origin}/api/v3/user/register`, {
    method: 'POST', body: { username: `u${run}`, password, password_verify: password, show_nsfw: false },
  });
  const api = (path, method, body) => call(`${origin}/api/v3/${path}`, { token, method, body });
  const { community_view: own } = await api('community', 'POST', { name: `c${run}`, title: `c${run}` });
  const posts = async community => (await api(`post/list?community_id=${community}&sort=New&limit=20`)).posts.map(view => view.post);
  const comments = async post => (await api(`comment/list?type_=All&post_id=${post}&sort=New&limit=50&max_depth=8`)).comments.map(view => view.comment);
  let remote;
  const write = async (community, title) => {
    const { post_view: { post } } = await api('post', 'POST', { community_id: community, name: title, body: '本文です' });
    return { ...post, uri: post.ap_id };
  };
  return {
    actor: own.community.actor_id,
    titleOf: async uri => (await api(`resolve_object?q=${encodeURIComponent(uri)}`)).post.post.name,
    follow: async () => {
      const { community } = await until('検索', () => api(`resolve_object?q=${encodeURIComponent(`!${handle}@3ch.localhost`)}`));
      remote = community.community.id;
      await api('community/follow', 'POST', { community_id: remote, follow: true });
      await until('承認', async () => (await api(`community?id=${remote}`)).community_view.subscribed === 'Subscribed');
      return remote;
    },
    unfollow: id => api('community/follow', 'POST', { community_id: id, follow: false }),
    findPost: async uri => (await posts(remote)).find(post => post.ap_id === uri),
    findReply: async (uri, post) => (await comments(post.id)).find(comment => comment.ap_id === uri),
    exists: async post => (await fetch(`${origin}/api/v3/post?id=${post.id}`, { headers: { authorization: `Bearer ${token}` } })).status === 200,
    reply: async (post, text) => {
      const { comment_view: { comment } } = await api('comment', 'POST', { content: text, post_id: post.id });
      return comment;
    },
    edit: (reply, text) => api('comment', 'PUT', { comment_id: reply.id, content: text }),
    remove: reply => api('comment/delete', 'POST', { comment_id: reply.id, deleted: true }),
    like: post => api('post/like', 'POST', { post_id: post.id, score: 1 }),
    unlike: post => api('post/like', 'POST', { post_id: post.id, score: 0 }),
    open: title => write(remote, title),
    publish: title => write(own.community.id, title),
  };
};

const text = async path => new TextDecoder('shift_jis').decode(await (await fetch(local + path)).arrayBuffer());
const dat = async key => (await text(`/${board}/dat/${key}.dat`)).split('\n').slice(0, -1);
const authorization = 'Basic ' + Buffer.from('admin:local-federation-password').toString('base64');
const admin = async (path, data) => {
  const response = await fetch(local + path, {
    method: 'POST', redirect: 'manual', headers: { authorization, origin: local }, body: new URLSearchParams(data),
  });
  if (response.status !== 303) throw new Error(`${path} -> ${response.status} ${(await response.text()).slice(-300)}`);
};
const page = browser(local, `198.51.100.${1 + Math.floor(Math.random() * 250)}`);
const write = async fields => {
  const response = await page.request('/test/bbs.cgi', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded', Referer: `${local}/` },
    body: new URLSearchParams({ bbs: board, key: '', FROM: '', mail: '', subject: '', time: '1', submit: '書き込む', ...fields }),
  });
  const body = await response.text();
  if (!body.includes('書きこみました')) throw new Error(body.replace(/<[^>]*>/g, ' ').slice(0, 300));
};
const threads = async () => (await text(`/${board}/subject.txt`)).split('\n').filter(Boolean).map(line => line.split(/\.dat<>/));
const open = async (title, message) => {
  await write({ subject: title, MESSAGE: message });
  const [key] = (await threads()).find(([, name]) => name.startsWith(title));
  return { key, uri: `${site}/ap/objects/${board}/${key}/1/` };
};

await admin(`/admin/board/?bbs=${board}`, {
  action: 'save', head: '', settings: `BBS_TITLE=連合の検証 ${run}\nTHREADIVERSE_774_POST=allowed\nBBS_FR_LEVEL=off\nBBS_THREAD_TATESUGI=0\nBBS_THREAD_JUNBAN=0\n`,
});
await page.post('/auth/api/client-id/', { turnstileToken: 'ok', device });
const mails = async () => (await fetch(`${local}/__test/mails`)).json();
const registration = await page.post('/auth/api/email/register/', { username: `n${run}`, email: `n${run}@example.com`, turnstileToken: 'ok', device });
const mail = await until('確認メール', async () => (await mails()).find(({ to }) => to === `n${run}@example.com`));
await page.post('/auth/api/email/verify/', { handle: registration.handle, code: /[0-9]{8}/.exec(mail.text)[0] });

for (const [name, connect] of Object.entries({ mastodon, misskey, lemmy })) {
  if (selected.length > 0 && !selected.includes(name)) continue;
  const server = await check(`${name}: 接続`, connect);
  if (server === undefined) continue;
  const scenario = async (label, work) => check(`${name}: ${label}`, work);
  const earlier = server.titleOf && await open(`${name}の前`, 'フォローする前のスレッド');
  const followed = await scenario('板をフォローして承認される', server.follow);
  if (followed === undefined) continue;
  if (server.titleOf) await scenario('フォロー前のスレッドを題名付きで取得できる', () =>
    until('題名', async () => (await server.titleOf(earlier.uri)) === `${name}の前`));
  const thread = await open(`${name}へ`, `こんにちは <b> & https://example.com/?a=1&b=2`);
  const post = await scenario('スレ立てが届く', () => until('投稿', () => server.findPost(thread.uri)));
  if (post === undefined) continue;
  await scenario('お気に入りと取り消しを受け流す', async () => { await server.like(post); await server.unlike(post); });
  const reply = await server.reply(post, `返信です ${name}`);
  await scenario('返信がレスになる', () => until('レス', async () => /返信です.*<>$/.test((await dat(thread.key))[1])));
  await write({ key: thread.key, FROM: '!id', MESSAGE: '>>2 どうも' });
  const answerUri = `${site}/ap/objects/${board}/${thread.key}/3/`;
  await scenario('アンカーの返信が届く', () => until('返信', () => server.findReply(answerUri, post, reply)));
  // 外部の投稿者に宛てていない返信も、板のフォロワーに届く
  for (const [number, fields] of [[4, { FROM: '!id' }], [5, {}]]) {
    await write({ key: thread.key, MESSAGE: '>>1 スレ主へ', ...fields });
    await scenario(`>>1への返信が届く（${fields.FROM ?? '名無し'}）`, () =>
      until('返信', () => server.findReply(`${site}/ap/objects/${board}/${thread.key}/${number}/`, post, post)));
  }
  if (server.edit) {
    await server.edit(reply, '編集しました');
    await scenario('編集が反映される', () => until('編集', async () => (await dat(thread.key))[1].includes('編集しました')));
  }
  await server.remove(reply);
  await scenario('削除があぼーんになる', () => until('削除', async () => (await dat(thread.key))[1].includes('あぼーん')));
  await server.open(`${name}からのスレ ${run}`);
  await scenario('外部からスレッドを立てられる', () => until('スレッド', async () => (await threads()).some(([, title]) => title.startsWith(`${name}からのスレ`))));
  await admin(`/admin/thread/?bbs=${board}&key=${thread.key}`, { action: 'delete' });
  await scenario('スレッドの削除が届く', () => until('削除', async () => !(await server.exists(post))));

  await scenario('板から外部をフォローし、その投稿がスレッドになる', async () => {
    await admin(`/admin/board/?bbs=${board}`, { action: 'followActor', actor: server.actor });
    await until('承認', async () => (await (await fetch(`${local}/admin/board/?bbs=${board}`, { headers: { authorization } })).text())
      .includes(`${server.actor}（承認済み）`));
    const published = await server.publish(`${name}の新着 ${run}`);
    const [key] = await until('スレッド', async () => (await threads()).find(([, title]) => title.startsWith(`${name}の新着`)));
    await scenario('外部のスレッドへの返信が届く', async () => {
      await write({ key, FROM: '!id', MESSAGE: 'スレッドへの返信' });
      await until('返信', () => server.findReply(`${site}/ap/objects/${board}/${key}/2/`, published, published));
    });
  });
  await admin(`/admin/board/?bbs=${board}`, { action: 'unfollowActor', actor: server.actor });
  const followers = async () => (await call(`${local}/ap/actors/${handle}/followers/`)).totalItems;
  const before = await followers();
  await server.unfollow(followed);
  await scenario('フォローを解除できる', () => until('解除', async () => (await followers()) < before));
}

const failed = results.filter(([passed]) => !passed).length;
console.log(`${results.length - failed}/${results.length} 件成功`);
process.exitCode = failed === 0 ? 0 : 1;
