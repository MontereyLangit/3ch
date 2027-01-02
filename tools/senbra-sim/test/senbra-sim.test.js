// 掲示板の代わりに最小のサーバーを立て、専ブラ側の振る舞いだけを確かめる
import assert from 'node:assert/strict';
import http from 'node:http';
import test from 'node:test';
import { defaultProfiles, findProfile, protocol, SenbraClient, sjis } from '../index.mjs';

const text = value => sjis.encode(value);

async function serve(t, handler) {
  const requests = [];
  const server = http.createServer(async (request, response) => {
    const chunks = [];
    for await (const chunk of request) chunks.push(chunk);
    requests.push({ url: request.url, headers: request.headers, body: Buffer.concat(chunks).toString('latin1') });
    const { status = 200, headers = {}, body = new Uint8Array() } = handler(requests.at(-1), requests.length);
    response.writeHead(status, headers).end(body);
  });
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  t.after(() => server.close());
  return { requests, url: `http://127.0.0.1:${server.address().port}` };
}

test('Shift_JIS に無い文字は参照にし、ChMate は異体字セレクタを生のバイトで送る', () => {
  assert.equal(sjis.percentEncode(text('表ソ髙 a')), '%95%5C%83%5C%FB%FC+a');
  assert.equal(sjis.decode(text('①～😅')), '①～&#128517;');
  assert.equal(sjis.percentEncode(sjis.encode('\uFE0F', findProfile('chmate'))), '%EF%B8%8F');
});

test('BBSMENU・subject.txt・dat を読み、壊れた行を見分ける', () => {
  const menu = protocol.parseMenu('<A HREF=https://a.example/top/>外</A><B>雑談</B><BR><A HREF=https://a.example/chat/>雑談板</A><b>他</b>');
  assert.deepEqual(menu, [{ category: '雑談', boards: [{ url: 'https://a.example/chat/', id: 'chat', title: '雑談板' }] }]);
  const { threads, broken } = protocol.parseSubject('1800000000.dat<>題名 (1) &lt;b&gt; (12)\nbroken\n');
  assert.deepEqual(threads, [{ key: '1800000000', title: '題名 (1) <b>', count: 12 }]);
  assert.deepEqual(broken, ['broken']);
  assert.deepEqual(protocol.parseDat('名<>sage<>日<> 本 <br> 文 <>題\n').broken, []);
  assert.equal(protocol.parseDat('名<>sage<>日<> 本文 \n').broken.length, 1);
  assert.equal(protocol.messageText(' &gt;&gt;1 <br> 文&#128517; '), '>>1\n文😅');
});

test('bbs.cgi の応答を題名と 2ch_X から判定する', () => {
  const kind = html => protocol.judgePost(html).kind;
  assert.equal(kind('<title>書きこみました。</title>'), 'posted');
  assert.equal(kind('<html><!-- 2ch_X:cookie --><title>■ 書き込み確認 ■</title>'), 'confirm');
  assert.equal(kind('<title>ＥＲＲＯＲ！</title><!-- 2ch_X:error -->'), 'error');
  assert.equal(kind('<title>502</title>'), 'unknown');
  assert.deepEqual(protocol.judgePost('<input type=hidden name="a" value="1&amp;2"><input type=submit name=b value=x>').hidden, { a: '1&2' });
});

test('dat は1バイト重ねて差分を取り、改行で始まらなければ全文を取り直す', async t => {
  let dat = text('a<><>b<>1<>t\n');
  const { url, requests } = await serve(t, ({ headers }) => {
    const from = /^bytes=(\d+)-$/.exec(headers.range ?? '')?.[1];
    return from ? { status: 206, body: dat.subarray(Number(from)) } : { headers: { 'Last-Modified': 'Fri, 01 Jan 2027 00:00:00 GMT' }, body: dat };
  });
  const client = new SenbraClient(findProfile('jane-xeno'), { baseUrl: url });
  assert.equal((await client.dat('b', '1800000000')).kind, 'full');
  dat = text('a<><>b<>1<>t\nc<><>d<>2<>\n');
  const added = await client.dat('b', '1800000000');
  assert.equal(added.kind, 'appended');
  assert.equal(added.posts.length, 2);
  assert.equal(requests[1].headers.range, 'bytes=12-');
  assert.equal(requests[1].headers['if-modified-since'], 'Fri, 01 Jan 2027 00:00:00 GMT');
  assert.equal(requests[1].headers['accept-encoding'], undefined);
  dat = text('あぼーん<><>あぼーん<>あぼーん<>t\nc<><>d<>2<>\n');
  assert.equal((await client.dat('b', '1800000000')).kind, 'refetched');
});

test('確認画面では Cookie と hidden の項目を付けて1回だけ再送する', async t => {
  const { url, requests } = await serve(t, (_, count) => count === 1
    ? { headers: { 'Set-Cookie': 'k=v; Path=/' }, body: text('<!-- 2ch_X:cookie --><title>■ 書き込み確認 ■</title><input type=hidden name=feature value=confirmed><input type=hidden name=key value=9>') }
    : { body: text('<title>書きこみました。</title>') });
  const client = new SenbraClient(findProfile('chmate'), { baseUrl: url.replace('http:', 'https:') });
  const result = await client.post({ board: 'b', key: '1800000000', message: '表' });
  assert.deepEqual([result.kind, result.confirmed, requests.length], ['posted', true, 2]);
  assert.equal(requests[0].url, '/test/bbs.cgi?guid=ON');
  assert.equal(requests[1].headers.cookie, 'k=v');
  assert.equal(requests[1].body, requests[0].body + '&feature=confirmed');
  assert.match(requests[0].body, /MESSAGE=%95%5C$/);
});

test('Secure 付きの Cookie を HTTP では保存しない', async t => {
  const { url } = await serve(t, () => ({ headers: { 'Set-Cookie': 'k=v; Secure' }, body: text('<!-- 2ch_X:cookie --><title></title>') }));
  const client = new SenbraClient(findProfile('chmate'), { baseUrl: url });
  assert.equal((await client.post({ board: 'b', key: '1', message: 'x' })).kind, 'confirm');
  assert.deepEqual([...client.cookies.rejected], ['k']);
});

test('既定のプロファイルは、専ブラとして認識される UA を使う', () => {
  for (const { id, userAgent } of defaultProfiles) assert.match(userAgent, /^Monazilla\/1\.00 [!-~ ]+$/, id);
  assert.throws(() => findProfile('none'), /不明なプロファイル/);
});
