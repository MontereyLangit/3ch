// 統合テストの実行前に、ビルド成果物があり、テスト用ディレクトリに .dev.vars／.env が無いことを確かめる
import { existsSync, readdirSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const supportDirectory = dirname(fileURLToPath(import.meta.url));
const repositoryRoot = resolve(supportDirectory, '../../..');

export default function setup() {
  const missing = ['dist/index.js', 'dist/static/client.js'].filter(path => !existsSync(join(repositoryRoot, path)));
  if (missing.length > 0) {
    throw new Error(`${missing.join(', ')} がありません。npm run test:integration（または npm run v6:build）を実行してください`);
  }
  const localSettings = readdirSync(supportDirectory).filter(name => name.startsWith('.dev.vars') || name.startsWith('.env'));
  if (localSettings.length > 0) {
    throw new Error(`tests/integration/support に ${localSettings.join(', ')} があります。統合テストの設定ディレクトリに置かないでください`);
  }
}
