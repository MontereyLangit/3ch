# bbs.cgi 連投規制

2026-11-06。[認証・PHOEBE・連投規制 設計](auth-phoebe-rate-limit-design.md) §8 の段 A-1 を実装した。
構成は [スレ立て規制](thread-creation-regulation.md) と同じで、判定はドメインの純粋関数、履歴の読み取りと書き込みは `ThreadWriteService` が Repository を通して行う。

## 判定

| 規制 | 単位 | 内容 | 拒否コード |
| --- | --- | --- | --- |
| ごんたくれ | 板 | 板の履歴を新しい順に `timecount` 件取り、24 時間以内の同一投稿者が `timeclose` 件以上 | `post-rate:board:gontakure` |
| Samba24 | 板 | 板の履歴に `BBS_SAMBA24` 秒以内の IP か `aid` が一致する投稿がある。残り秒数を文言に出す | `post-rate:board:samba24:<秒>` |
| 広域連投規制（FlyRibbon, FR） | 板 | 板の履歴に `BBS_FR_SECOND` 秒以内の識別子が一致する投稿がある。`BBS_FR_LEVEL` が 1 以上（キー無しを含む）か `log` のときだけ見る。残り秒数を文言に出す | `post-rate:board:fr:<秒>` |
| スレ連投 | スレ | `BBS_THREAD_RENTOU_RESET` 秒以内の同一投稿者が `BBS_THREAD_RENTOU` 件以上。>>1 は見ない | `post-rate:thread:rentou` |
| コピペ | スレ | dat の末尾 2 行（あぼーん行は除く）の本文フィールドと完全一致。投稿者は問わない。>>1 は見ない | 成功画面のまま dat に残さない |

- ごんたくれの同一投稿者は `BBS_RENTOU_KEYS` のキー（`ip`・`shiki`・`aid`）のどれかが一致すること。
  スレ連投は識別子を使わず、Thread DO の投稿者ログ（`logs`）の `ip`・`aid` を見る。`BBS_RENTOU_KEYS` に `ip` か `aid` があればそれだけを使い、どちらも無ければ両方を使う。
  Samba24 は `BBS_RENTOU_KEYS` によらず `ip`・`aid` のどちらかの一致、広域連投規制は `shiki` の一致だけを見る。
  識別子は同じ地域・キャリア・機種の別人でも一致するので、10 秒の Samba24 から外し、短い秒数の広域連投規制に分けた（2026-11-06 利用者決定）。
  `ip` はスレ立て規制と同じ正規化、`shiki` は名前欄の識別子のうち `BBS_SLIP=vvv` の16桁の部分（キャップ、登録ユーザー、他の表示方式では空。ニックネーム・AS 番号・地域・KOROKORO は別人でも一致しやすいため使わない）、`aid` は認証主体の `accountKey`（認証を有効にした環境のログイン済の投稿だけ。未ログインと認証を有効にしていない環境では空）。
  空の値は照合しない。
- 履歴は dat に残った投稿だけを数える。拒否した投稿と吸い込んだ投稿は数えない。
- 判定順は スレ連投 → ごんたくれ → Samba24 → 広域連投規制 → コピペ。
- 判定しない投稿: `BBS_FR_LEVEL=off`、`BBS_LIVE` が `checked` か `1`、`BBS_RENTOU_PASS` で免除される投稿者。
  免除は回避レベル（[設計書](auth-phoebe-rate-limit-design.md) §7）で決める。段 D から役割と実効 Lv を見る。`staff` は名無しの投稿でも免除され、`cap` 権限はキャップを付けた投稿（★）でだけ免除される。
  認証を有効にしていない環境では役割も Lv も無いので、免除されるのは従来どおり `privileged`・`l10` ではキャップ、`login` ではキャップと認証済だけ。
  免除される投稿者の投稿は履歴からも除く（名前欄のキャップで判断する）。saku 板にも適用する。

## 段階（`BBS_FR_LEVEL`）

| 値 | 動き |
| --- | --- |
| `off` | 判定しない（投稿は直近書き込みに残るので、後で規制に戻すと数える） |
| `log` | 判定だけ行い、拒否も吸い込みもしない（試行モード）。広域連投規制も判定して記録する |
| キーが無い | 既定の `1` と同じ。規制モードで、広域連投規制も判定する |
| 1 以上の整数 | 規制モードで、広域連投規制も判定する。数値は旧 3ch の広域連投規制の強さで、意味は未実装（型に保持する） |
| `0`・空（`BBS_FR_LEVEL=`） | 規制モードだが広域連投規制だけを判定しない（ごんたくれ・Samba24・スレ連投・コピペは行う） |
| それ以外（負数・`on`・`OFF`・`1.5` などの不正な値） | キー無しと同じ（設定ミスで規制が外れないようにする） |

前後の空白は除いて比べる（空白だけの値は空）。`off` / `log` は小文字だけに一致する（`BBS_LIVE` の `checked` と同じく値をそのまま比べる）。
**コード既定は規制モードで広域連投規制も有効**で、SETTING.TXT にキーを書かない板はすべて拒否する。
型は `PostRateLevel`（`Off` / `Log` / `Enforce(flyRibbon: Option[Int])`）で、`Enforce(None)` が広域連投規制を判定しない規制モード。
`BBS_FR_SECOND=0` でも広域連投規制は判定しない（どちらか一方で外れる）。

`log` で拒否するはずだった判定は Workers Logs に 1 行の JSON で出す（`{"event":"post-rate","mode":"log","bbs","key","number","codes":[...],"ip","shiki"}`。
`ip`・`shiki` はソルト付きハッシュ）。拒否は HTTP 200 と `<!-- 2ch_X:error -->`。
吸い込み（コピペ）は投稿者を問わないので、規制モードでは別人の投稿の写しも成功画面のまま dat に残さない。

当初は `BBS_RENTOU_MODE`（`off` / `log` / `on`、既定 `log`）で試行してから既定を `on` にする予定だったが、2026-11-06 の利用者決定で
`BBS_FR_LEVEL` に置き換え、既定を最初から規制にした。`BBS_RENTOU_MODE` は読まない。

## 設定

| SETTING.TXT | 既定 | 範囲 | 読む場所 |
| --- | --- | --- | --- |
| `timecount` / `timeclose` | `18` / `10` | 0〜1000 | 板設定だけ |
| `BBS_SAMBA24` | `10` | 0〜86400 | 板設定だけ |
| `BBS_FR_SECOND` | `1` | 0〜86400。`BBS_FR_LEVEL` が広域連投規制を外していれば見ない | 板設定だけ |
| `BBS_THREAD_RENTOU` / `BBS_THREAD_RENTOU_RESET` | `40` / `3600` | 0〜1000 / 0〜315360000 | スレ設定 → 板設定 |
| `BBS_FR_LEVEL` | `1`（キー無し） | `off` / `log` / `0`・空 / 1 以上の整数 | スレ設定 → 板設定 |
| `BBS_RENTOU_PASS` | `privileged` | `admin` / `staff` / `privileged` / `l10` / `login` | スレ設定 → 板設定 |
| `BBS_RENTOU_KEYS` | `ip,shiki,aid` | カンマ区切り。`id` などは無視 | スレ設定 → 板設定 |

不正な値は拒否せず既定値で動く（`BBS_FR_LEVEL` の不正な値は規制モードで広域連投規制も有効）。スレ立て時の設定の書き写しから `BBS_SAMBA24`・`BBS_FR_SECOND`・`BBS_THREAD_RENTOU(_RESET)`・`BBS_RENTOU_PASS`・`BBS_RENTOU_KEYS`・`BBS_FR_LEVEL` を除く。
`timecount` / `timeclose` は従来どおり書き写すが、板単位の規制は板設定だけを読むので効かない（書き写しをやめるかは未決）。

## 履歴と同時実行

専用の履歴は持たず、保存済みの書き込みから組み立てる。

| 履歴 | 読む場所 | 範囲 |
| --- | --- | --- |
| 板 | LOGGING D1 の `recent_posts`（IP・アカウント）と、その名前欄の識別子 | 24 時間以内・1,000 件まで。表に残るのは直近 3,600 秒か全板の最新 500 件 |
| スレ | Thread DO の `posts`（名前欄の識別子・本文）と `logs`（IP・アカウント） | スレの全レス。`logs` は 90 日で消えるので、それより前は識別子だけで照合する |

- `ThreadWriteService` は スレ立て規制 → スレ連投 → 板単位 → コピペ の順に判定し、通ればレスを追記する。
- 板単位の規制では、履歴を読む前に Board DO に投稿枠を確保し、先に確保された投稿枠の投稿者も履歴に数える。投稿枠は `recent_posts` への記録か拒否の後に解放する。
  先の投稿が後で拒否されても、その間に判定した投稿は規制されることがある。
- スレ単位の規制とコピペは、判定に使った最後のレス番号を条件に追記する。その間に他のレスが付いていれば追記せず、レスを読み直して判定からやり直す。
- 投稿枠は Board DO のメモリにだけ置き、解放されなければ 60 秒で捨てる。DO が再起動すると失われ、その時に処理中だった投稿どうしは互いを数えないことがある。
- 規制モードで履歴を読めなければ投稿の失敗、`log` なら履歴が無いものとして続ける。
- `recent_posts` への記録に失敗しても、確定した投稿は成功にする。投稿枠は解放せず、捨てられるまで履歴に数える。
- スレの移動ではレスと投稿者情報を移すので、スレの履歴も引き継がれる。

## 実装の置き場所

- ドメイン: `model/posting/moderation/` の `PostRateLimit`（履歴の組み立てと判定）・`PostRateFlow`（扱いの決定）・`PostRateSettings`・`BypassLevel`
- 履歴の読み取りと書き込み: `service/posting/ThreadWriteService`
- 配線: `PostingService.postRateCheck`、試行モードの出力は `ports/PostRateLog`、文言は `PostingText`
