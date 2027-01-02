#!/usr/bin/env node
import { parseArgs } from 'node:util';
import { checkRead, checkWrite, defaultProfiles, findProfile, profiles, SenbraClient, summarize } from './index.mjs';

const usage = `使い方: node cli.mjs --url <掲示板のオリジン> --board <板ID> [オプション]

  --profile <id>         専ブラ（複数指定可。省略すると既定のすべて）
  --key <key>            読み取りで使うスレ（省略すると一覧の先頭）
  --write                スレ立てと返信も試す。実際に書き込む
  --allow-remote-write   このコンピュータ以外の掲示板への書き込みを許す
  --mail <text>          メール欄。認証用のトークンなど
  --interval <ms>        書き込みの間隔（既定 1100）
  --header <名前: 値>    全要求に足すヘッダ（複数指定可）。{n} は専ブラの番号になる
  --referer-origin <url> Referer のオリジン（省略すると接続先）
  --json                 結果を JSON で出す
  --list                 専ブラの一覧を出す
`;

const local = new Set(['localhost', '127.0.0.1', '[::1]']);
const marks = { pass: '○', warn: '△', fail: '×', skip: '－' };

async function main() {
  const { values } = parseArgs({
    options: {
      url: { type: 'string' }, board: { type: 'string' }, profile: { type: 'string', multiple: true }, key: { type: 'string' },
      write: { type: 'boolean', default: false }, 'allow-remote-write': { type: 'boolean', default: false },
      mail: { type: 'string', default: '' }, interval: { type: 'string', default: '1100' },
      header: { type: 'string', multiple: true, default: [] }, 'referer-origin': { type: 'string' },
      json: { type: 'boolean', default: false }, list: { type: 'boolean', default: false }, help: { type: 'boolean', default: false },
    },
  });
  if (values.list) {
    for (const { id, name, confidence, userAgent } of profiles) console.log([id, name, confidence, userAgent].join('\t'));
    return 0;
  }
  if (values.help || !values.url || !values.board) {
    console.log(usage);
    return values.help ? 0 : 2;
  }
  if (values.write && !values['allow-remote-write'] && !local.has(new URL(values.url).hostname)) {
    throw new Error('ローカル以外に書き込むには --allow-remote-write を付けてください');
  }
  const selected = values.profile?.map(findProfile) ?? defaultProfiles;
  const run = new Date().toISOString().replace(/\D/g, '').slice(4, 14);
  const results = [];
  for (const profile of selected) {
    const headers = Object.fromEntries(values.header.map(line => {
      const at = line.indexOf(':');
      if (at < 1) throw new Error(`--header の形式が不正です: ${line}`);
      return [line.slice(0, at).trim(), line.slice(at + 1).trim().replaceAll('{n}', String(profiles.indexOf(profile) + 1))];
    }));
    const client = new SenbraClient(profile, { baseUrl: values.url, headers, refererOrigin: values['referer-origin'] });
    const written = values.write
      ? await checkWrite(client, {
        board: values.board, title: `senbra-sim ${profile.id} ${run}`, mail: values.mail, interval: Number(values.interval),
      })
      : { checks: [] };
    // 書き込みで得たキャッシュを持ち越さないように、読み取りは新しいクライアントで行う
    const reader = new SenbraClient(profile, { baseUrl: values.url, headers, refererOrigin: values['referer-origin'] });
    const checks = [...written.checks, ...await checkRead(reader, { board: values.board, key: values.key ?? written.key })];
    results.push({ profile: profile.id, name: profile.name, confidence: profile.confidence, checks });
    if (!values.json) {
      console.log(`\n${profile.name} [${profile.confidence}]`);
      for (const { name, status, detail } of checks) console.log(`  ${marks[status]} ${name}${detail ? `: ${detail}` : ''}`);
    }
  }
  const total = summarize(results.flatMap(({ checks }) => checks));
  if (values.json) console.log(JSON.stringify({ url: values.url, board: values.board, total, results }, null, 2));
  else console.log(`\n○${total.pass} △${total.warn} ×${total.fail} －${total.skip}`);
  return total.fail > 0 ? 1 : 0;
}

main().then(code => { process.exitCode = code; }, error => {
  console.error(error instanceof Error ? error.message : error);
  process.exitCode = 2;
});
