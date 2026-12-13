import { defineConfig } from 'vitest/config';

// workerd 統合テスト（tests/integration/）だけを対象にする。Node/jsdom のテストは node --test のまま
export default defineConfig({
  test: {
    include: ['tests/integration/**/*.test.js'],
    globalSetup: ['tests/integration/support/global-setup.js'],
    setupFiles: ['tests/integration/support/deny-outbound.js'],
    env: { CLOUDFLARE_LOAD_DEV_VARS_FROM_DOT_ENV: 'false' },
    environment: 'node',
    testTimeout: 120_000,
    hookTimeout: 180_000,
  },
});
