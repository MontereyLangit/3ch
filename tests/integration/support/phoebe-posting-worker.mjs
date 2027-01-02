// ローカルの統合試験専用。投稿者情報は Worker 内だけで突き合わせ、ID や接続元は返さない。
import app from './auth-worker.mjs';
export { AccountV2DurableObject, BoardV2DurableObject, ThreadV2DurableObject } from './auth-worker.mjs';

export default {
  async fetch(request, env, ctx) {
    const { pathname } = new URL(request.url);
    const match = /^\/__test\/posting\/(owners|steps|guests)\/(\d{10})$/.exec(pathname);
    if (!match) return app.fetch(request, env, ctx);

    const [, board, key] = match;
    const thread = env.THREAD_DO.get(env.THREAD_DO.idFromName(board + '/' + key));
    const logs = await thread.getAllPosterLogs();
    const first = logs[0];
    const account = env.ACCOUNT_DO.get(env.ACCOUNT_DO.idFromName(first.account_id));
    // 経過時間のみ短縮する。成功回数は必ず実際の投稿で増やす。
    if (request.method === 'POST' && board === 'steps' && logs.length === 1) {
      await account.resetExp(Date.now() - 23 * 3600_000);
    }
    const { setting_txt, resnum } = await env.BBS_DB.prepare(
      'SELECT setting_txt, resnum FROM threads WHERE board_id = ? AND thread_key = ?',
    ).bind(board, Number(key)).first();
    const { lv } = await env.PHOEBE_DB.prepare('SELECT lv FROM accounts WHERE id = ?').bind(first.account_id).first();
    const { results: recent } = await env.LOGGING_DB.prepare(
      'SELECT res_no, account_id, created_at FROM recent_posts WHERE board_id = ? AND thread_key = ? ORDER BY res_no',
    ).bind(board, Number(key)).all();
    const { results: events } = await env.LOGGING_DB.prepare(
      "SELECT event, old_lv, new_lv, created_at FROM account_logs WHERE accounts_id = ? AND (event LIKE 'post_%' OR old_lv = 3) ORDER BY rowid",
    ).bind(first.account_id).all();
    const posts = await thread.getPosts();
    const latest = (await account.getLatestPosts(100)).filter(p => p.board_id === board && p.thread_key === Number(key));
    return Response.json({
      minimum: /^BBS_PHOEBE=(\d+)/m.exec(setting_txt)?.[1] ?? null,
      authors: logs.map(row => row.account_id === first.account_id),
      sessions: logs.map(row => Boolean(row.sessions_id) && row.sessions_id === first.sessions_id),
      counts: [resnum, posts.length, logs.length, recent.length, latest.length],
      consistent: logs.every((log, index) => {
        const row = recent[index];
        const own = latest.find(p => p.res_no === log.res_no);
        return log.res_no === index + 1 && posts[index]?.res_no === log.res_no && row?.res_no === log.res_no &&
          row.created_at === log.created_at && row.account_id === log.account_id &&
          (log.account_id !== first.account_id || (own?.sessions_id === log.sessions_id && own.created_at === log.created_at));
      }),
      lv, experience: (await account.getExp(Date.now())).post_count,
      events: events.map(row => [row.event, row.old_lv, row.new_lv, row.created_at === logs.at(-1).created_at]),
    });
  },
};
