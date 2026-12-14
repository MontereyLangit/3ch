// 外向き通信の遮断を確かめるテスト専用 Worker（tests/integration/outbound.test.js）。バインディングは持たない。
// クエリの target があればその URL を、無ければ https://example.com/ を fetch する
export default {
  async fetch(request) {
    const target = new URL(request.url).searchParams.get('target') ?? 'https://example.com/';
    const response = await fetch(target);
    return Response.json({ status: response.status, body: await response.text() });
  },
};
