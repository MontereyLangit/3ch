import { test } from 'node:test';
import assert from 'node:assert/strict';
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const staticDir = fileURLToPath(new URL('../dist/static/', import.meta.url));
const built = existsSync(path.join(staticDir, 'client.js'));

test('KB-27: ブラウザ向け JS にサーバ処理を含めない', {
  skip: built ? false : 'dist/static/client.js がありません（npm run v6:build を先に実行）',
}, () => {
  let islandsBundled = false;
  for (const file of readdirSync(staticDir, { recursive: true })) {
    if (!file.endsWith('.js')) continue;
    const source = readFileSync(path.join(staticDir, file), 'utf8');
    // island（Scala.js）は client.js から遅延読込される別チャンクに入る。
    if (source.includes('3ch:draft:')) islandsBundled = true;
    assert.doesNotMatch(source,
      /io\._3ch\.bbs\.|cloudflare:workers|ADMIN_PASSWORD|deny\.cgi|ngwords\.cgi/,
      `${file} にサーバ専用の処理が含まれています`);
  }
  assert.ok(islandsBundled, 'ブラウザ向け JS に bbs-client の island が含まれていません');
});

test('BBSMENU の island は client.js から読み込まれ、Tailwind が Scala のクラスを検出している', {
  skip: built ? false : 'dist/static/client.js がありません（npm run v6:build を先に実行）',
}, () => {
  const files = readdirSync(path.join(staticDir, 'assets'));
  assert.ok(files.some(file => /^bbs-menu-.*\.js$/.test(file)), 'bbs-menu の island チャンクが出力されていません');
  assert.equal(existsSync(path.join(staticDir, 'bbsmenu.js')), false, '専用の JS エントリは作らない');
  const css = readFileSync(path.join(staticDir, 'assets', 'client.css'), 'utf8');
  const classes = ['min-[900px]:max-w-[960px]', 'max-[480px]:grid-cols-1', 'text-[#cc3300]', 'border-[#dcdcdc]'];
  for (const name of classes) {
    // Tailwind は [ ] : # をバックスラッシュでエスケープしたセレクターを出力する
    const selector = '.' + name.replace(/[[\]:#]/g, ch => `\\${ch}`);
    assert.ok(css.includes(selector), `client.css に ${name} がありません`);
  }
});
