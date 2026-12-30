import { test } from 'node:test';
import assert from 'node:assert/strict';
import { existsSync, readFileSync } from 'node:fs';

const bundle = new URL('../dist/index.js', import.meta.url);

test('Worker ビルドが全 Durable Object クラスを公開する', {
  skip: existsSync(bundle) ? false : 'dist/index.js がありません（npm run v6:build を先に実行）',
}, () => {
  const source = readFileSync(bundle, 'utf8');
  const declaration = [...source.matchAll(/\bexport\s*\{([^}]*)\}/g)].at(-1);
  assert.ok(declaration, 'Worker の名前付き export が必要');
  const names = declaration[1].split(',').map(entry => entry.trim().split(/\s+as\s+/).at(-1));
  for (const name of ['BoardDurableObject', 'ThreadDurableObject', 'AccountDurableObject', 'AccountIndexDurableObject', 'AuthRateDurableObject', 'default']) {
    assert.ok(names.includes(name), `Worker ビルドに ${name} の export がない`);
  }
});

test('react-dom/server の browser 版を重複して同梱しない', {
  skip: existsSync(bundle) ? false : 'dist/index.js がありません（npm run v6:build を先に実行）',
}, () => {
  // 本番エラーの URL は react-dom/server の実装ごとに 1 つある。edge 版と、renderToString を持つ legacy 版の 2 つだけになる
  const implementations = readFileSync(bundle, 'utf8').split('https://react.dev/errors/').length - 1;
  assert.equal(implementations, 2);
});

test('Scala のランタイムを 1 組だけ同梱する', {
  skip: existsSync(bundle) ? false : 'dist/index.js がありません（npm run v6:build を先に実行）',
}, () => {
  // Scala.js のランタイムの文字列。リンク成果物ごとに 1 回現れる
  const count = readFileSync(bundle, 'utf8').split('java.vm.specification.name').length - 1;
  assert.equal(count, 1, 'サーバーと island が別々にリンクされている（build.sbt の hx4sLinkClientInServer と vite.config.ts の ssrLink）');
});
