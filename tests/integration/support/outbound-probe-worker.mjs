// 外向き通信の遮断を確かめるテスト専用 Worker（tests/integration/outbound.test.js）。バインディングは持たない
export default {
  async fetch() {
    const response = await fetch('https://example.com/');
    return Response.json({ status: response.status, body: await response.text() });
  },
};
