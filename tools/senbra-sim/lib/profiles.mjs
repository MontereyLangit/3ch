// 専ブラごとの通信の特徴。根拠と確度は README.md の表に書き、推測を実測のように扱わない

/**
 * @typedef {object} Profile
 * @property {string} id
 * @property {string} name
 * @property {'measured' | 'reported' | 'assumed'} confidence
 *   measured: 通信の記録がある / reported: 利用者の報告か再現コードがある / assumed: アプリ固有の値が不明で、一般的な専ブラとして振る舞う
 * @property {string} userAgent
 * @property {boolean} [variant] 既定の実行に含めないか
 * @property {boolean} [forceHttp] https:// の URL も http:// で開くか
 * @property {boolean} [dropsSecureCookie] Secure 付きの Cookie を保存しないか
 * @property {boolean} [rawVariationSelector] 異体字セレクタを UTF-8 の生バイトで送るか
 * @property {string} [postPath] 投稿先のパス
 * @property {'board' | 'thread'} referer 返信のときの Referer
 * @property {Record<string, string>} [postHeaders] 投稿のときに足すヘッダ
 * @property {string[]} replyFields 返信の項目の順序
 * @property {string[]} threadFields スレ立ての項目の順序
 */

const janeReply = ['submit', 'FROM', 'mail', 'MESSAGE', 'bbs', 'key', 'time'];
const janeThread = ['subject', 'submit', 'FROM', 'mail', 'MESSAGE', 'bbs', 'time'];
const commonReply = ['bbs', 'key', 'time', 'submit', 'FROM', 'mail', 'MESSAGE'];
const commonThread = ['bbs', 'subject', 'time', 'submit', 'FROM', 'mail', 'MESSAGE'];
const janeAccept = { Accept: 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8' };

/** アプリ固有の値が不明なものは、5ch wiki が推奨する形式の UA で一般的な専ブラとして振る舞う */
const assumed = (id, name, token) => ({
  id, name, confidence: 'assumed', userAgent: `Monazilla/1.00 (${token})`, referer: 'thread',
  replyFields: commonReply, threadFields: commonThread,
});

/** @type {readonly Profile[]} */
export const profiles = Object.freeze([
  {
    id: 'chmate', name: 'ChMate', confidence: 'measured',
    userAgent: 'Monazilla/1.00 2chMate/0.8.10.241 Dalvik/2.1.0 (Linux; U; Android 14; Pixel 8 Build/UD1A.230803.041)',
    forceHttp: true, dropsSecureCookie: true, rawVariationSelector: true, postPath: '/test/bbs.cgi?guid=ON', referer: 'thread',
    replyFields: commonReply, threadFields: commonThread,
  },
  assumed('shitaraba-storm', 'したらばStorm', 'ShitarabaStorm/0.7'),
  assumed('twinkle', 'Twinkle', 'twinkle/13.1'),
  assumed('thread-master', 'ThreadMaster', 'ThreadMaster/1.0'),
  assumed('geschar', 'Geschar', 'Geschar/3.89.0'),
  {
    id: 'siki', name: 'Siki（書き込み用 UA を設定）', confidence: 'reported',
    userAgent: 'Monazilla/1.00 Siki/0.40.0', referer: 'thread', replyFields: commonReply, threadFields: commonThread,
  },
  {
    id: 'siki-default', name: 'Siki（既定の UA）', confidence: 'measured', variant: true,
    userAgent: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36',
    referer: 'thread', replyFields: commonReply, threadFields: commonThread,
  },
  {
    id: 'jane-xeno', name: 'Jane Xeno', confidence: 'reported', userAgent: 'Monazilla/1.00 (JaneXeno/260313)',
    referer: 'board', postHeaders: janeAccept, replyFields: janeReply, threadFields: janeThread,
  },
  {
    id: 'jane-style', name: 'Jane Style', confidence: 'measured', userAgent: 'Monazilla/1.00 JaneStyle/4.23 Windows/10.0.22621',
    referer: 'board', postHeaders: { ...janeAccept, 'Accept-Encoding': 'gzip, identity' }, replyFields: janeReply, threadFields: janeThread,
  },
]);

/** 既定で実行するもの */
export const defaultProfiles = profiles.filter(profile => !profile.variant);

/** @param {string} id */
export function findProfile(id) {
  const found = profiles.find(profile => profile.id === id);
  if (!found) throw new Error(`不明なプロファイルです: ${id}（${profiles.map(profile => profile.id).join(', ')}）`);
  return found;
}
