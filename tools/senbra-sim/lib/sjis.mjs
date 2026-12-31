// Shift_JIS（CP932）の変換。Node.js 標準の TextDecoder から逆引き表を作り、依存を増やさない

const decoder = new TextDecoder('shift_jis');

/** @type {Map<string, number[]> | undefined} */
let table;

function encodeTable() {
  if (table) return table;
  table = new Map();
  const add = bytes => {
    const text = decoder.decode(Uint8Array.from(bytes));
    if ([...text].length === 1 && text !== '\uFFFD' && !table.has(text)) table.set(text, bytes);
  };
  for (let byte = 0; byte < 0x100; byte++) add([byte]);
  for (let lead = 0x81; lead <= 0xfc; lead++) {
    // A0〜DF は半角カナ、ED・EE は NEC 選定 IBM 拡張文字（FA〜FC の重複）なので使わない
    if ((lead >= 0xa0 && lead <= 0xdf) || lead === 0xed || lead === 0xee) continue;
    for (let trail = 0x40; trail <= 0xfc; trail++) if (trail !== 0x7f) add([lead, trail]);
  }
  return table;
}

/** @param {Uint8Array} bytes */
export const decode = bytes => decoder.decode(bytes);

/**
 * Shift_JIS のバイト列にする。表せない文字は、多くの専ブラと同じく10進の数値文字参照にする
 * @param {string} text
 * @param {{ rawVariationSelector?: boolean }} [options] 異体字セレクタを UTF-8 の生バイトのまま送るか（ChMate の実測）
 * @returns {Uint8Array}
 */
export function encode(text, { rawVariationSelector = false } = {}) {
  const map = encodeTable();
  const ascii = value => [...value].map(char => char.charCodeAt(0));
  return Uint8Array.from([...text].flatMap(char => {
    if (rawVariationSelector && (char === '\uFE0F' || char === '\uFE0E')) return [...new TextEncoder().encode(char)];
    return map.get(char) ?? ascii(`&#${char.codePointAt(0)};`);
  }));
}

/**
 * application/x-www-form-urlencoded の値にする
 * @param {Uint8Array} bytes
 */
export const percentEncode = bytes => [...bytes].map(byte =>
  /[A-Za-z0-9*\-._]/.test(String.fromCharCode(byte)) ? String.fromCharCode(byte)
    : byte === 0x20 ? '+' : '%' + byte.toString(16).toUpperCase().padStart(2, '0')).join('');
