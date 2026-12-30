# 掲示板本体の基本設計
- board_top
  - Thread Feed
    - Quote Posts
  - Subback
  - タグによる仮想板
  - 全板共通スレ
- read.cgi
- bbs.cgi
  - FlyRibbon
  - THREAD_TATESUGI
  - 書き杉浦
  - BBS_SLIP
    - vvv識別子
    - 新識別子(=1)
    - その他識別子系(checked ~ vvvvvv)
  - Setting Commands
  - Markdown
- Kakolog
- Top
  - Toppage
  - Home Timeline
- Rich Web Page(PWA)
  - Offline View
  - Notification
  - WebSocket Auto Load
- Monazilla
  - dat
  - subject.txt
  - bbsmenu.html
  - head.txt
  - SETTING.TXT
- 書き込みレス一覧
- Thread Search
- Res Search


- 以下は別で扱う
  - PHOEBE周り -> PHOEBE.md
  - 管理画面 -> admin.md
  - ActivityPub -> ActivityPub_Threadiverse_Textboard.md
  


# 仕様
メモ：仮想板・タグ・リアクションは次の機能とする
## ActicityPub
```


ID（末尾含む）は本文末尾に付けて配送する。
    普通にID:xxxxxxxxARの形式
    外部からの投稿はID:xxxxxxxxAR@domain
    公開投稿は@username@domain
    
THREADIVERSE=(off)/federated（非スレ投稿も含め完全に連合）/thread_only（スレッドのみ）/inbox_only（向こうからのみ書ける）/outbox_only（こちらからのみ書ける）
    デフォルト=federated
    勿論スレ毎で上書きもできる。またsage投稿はこの設定に関わらず連合なし
    
THREADIVERSE_774_POST=(off)/allowed　名無し投稿（板匿名actor代理投稿）の連合投稿を許可するか
    デフォルト=off　当面これの予定（一部実験板で様子みる）
    
sageは連合なしという扱いにする
    - 代わりに、sage=上がらない措置は廃止
```
    
## 全板共通スレについて
- スレッドフィードとの相性が悪い
- 924 -> 基本的にフィードにあるお知らせ部分+お知らせ画面(モーダル)に統合したい
    - 専ブラ用にだけ残す？
- 900 -> ノートに統合(内部的にはノートは全板共通スレへの統合)。"ノート"フィードでノートのみのフィードを出すようにする(実質900スレの後継)
    - こちらも専ブラ用にsubject.txtには残す
    - 5000レス毎に内部的にDO/datを切り替える
    - 全板共通スレもthreadsに入れる。書き込むあると他スレ同様にageる

## BBSMENU
- DB周りの変更と合わせて、モック(develop のbbsmenu.html)にある通りUIを変更（他画面と揃えたUIにする）
  - .bbsmenu部分のみ専ブラ向け形式とし、外側は自由に組んでよい（他掲示板はこの形式）。.bbsmenuのMonazilla互換HTMLをTailwindで装飾するのが難しければ、この部分のみ素のCSSでも良い
  - 今のように無理やりclient側で読み直すのは避けたい
  - 専ブラに余計なコンテンツを読ませないよう、.bbsmenu部分の外の要素の中身（右サイドバーのコンテンツなど）はclient側で取得してもよい（できれば）

## ID・識別子
```
BBS_ID（ID8桁）、BBS_SLIP（識別子とID末尾9・10桁目）で設定
BBS_ID = none/0で非表示、BBS_ID = 1以上の数値で、その日数ごとにIDを生成
　default -> 7　※連合の都合
BBS_SLIP = noneで非表示、checkedでID末尾9桁目、verboseで10桁目まで表示
　vvv -> ID末尾10桁目まで+識別子（PHOEBE未認証・認証のみの場合ニックネーム+16桁、それ以外はニックネーム）
　vvvv -> ID末尾10桁目まで+ニックネーム+ASN+県名そのまま表示
  vvvvv -> ID末尾10桁目まで+ニックネーム+KOROKORO
  vvvvvv は実装しない
  ID末尾9桁目はasnから、10桁目はregionから生成する。1か月周期で変化
  defalut はvvv
  
```
## スレッドフィード
基本的にはモック(develop のfeed.html)の通り

- フィードヘッダー
```
総合/トップ	3ch内の全板　勢い・PV順
新	更新順 
ホーム	購読している板・カテゴリ等
グローバル	連合先の非スレ書き込みなど含む全投稿
板	特定の板（連合外部板も可）
カテゴリ	カテゴリ配下の板
仮想板	複数の板・条件をまとめた仮想的な板 今回は実装しない
タグ	特定のタグが付いた投稿・スレッド 今回は仮実装（本文・タイトルにタグ含むかで絞る）
アンテナ	ユーザーが指定した条件に一致する投稿

```
## read.cgi
- 基本的にモック(developのreadcgi_v6.html)の通り
- コンポーネントはほぼフィードと共有

## 過去ログフィード　今回は実装しない
過去のスレッドフィードを1日ごとに復元できる機能。URL: /${bbs}/kako/ (過去ログ一覧), /${bbs}/kako/${YYYYMMDD} (YYYYやYYYYMMも対応。その場合はその範囲で最も古い記録へリダイレクト)
- 翌日の初投稿時に前日分のフィードを確定させ記録。
- 一日一回書き込み時にフィードを記録するので、丸1日書き込みがない日はスキップされる
- Board DO."__kako/YYYYMM__BOARDID__"のrecent_feed_postsにその日のフィードを書き込む
- Viewはスレッドフィードを流用
## 過去ログsubback　今回は実装しない
過去のsubbackを表示する機能。URL: /${bbs}/subback/${YYYYMM} など(YYYYやYYYYMMDDも) ※通常のsubbackのURLもフィード実装後 /${bbs}/subback にする予定。subbackから過去ログsubbackへの動線を設ける
- Board DO."__kako/YYYYMM__BOARDID__"のrecent_feed_postsから>>1のみ取り出して組み立てる実装
- 1日単位～月・年単位の結合までできるように
- 専ブラ向けも提供。URL: /${YYYYMM}KAKOLOG${bbs}/subject.txt など(YYYYやYYYYMMDDも) ※衝突しないよう、板IDのルールに"\d{4,8}KAKOLOG.+"に合致しないことを追加する
  - 過去ログ一覧bbsmenu: /${bbs}/kako/bbsmenu.html
  - YYYYMM（月単位）で分割
- Viewはsubback/subject.txtを流用する

## 引用レス　
今回は外部スレのURLを張ったらread.cgi/フィードで中身を表示するようにする程度で

## 設定コマンドについて
- !SETTING:xxx=yyy / 旧 !SETTING:xxx:yyy
- 基本的にこれ以外は追加しない予定（設定コマンドで出来ないものは除く）
- コマンドが適用されるのは書き込み完了後から（重要）。規制を緩める設定を入れようとしてもその書き込み自体の規制は回避できない
    - ID消し等コマンドで立てても>>1は表示される  
- 基本的に旧3chは設定コマンドの制限は特に掛けていなくほぼなんでもありだった。今回も特に発動コマンドに制限は設けない（その書き込み時点の規制回避に使えないので問題は少ない）

## PHOEBE

メール登録については、gmail等主要フリーメール+国内プロバイダのみ受付
他の仕様は別で記載の通り
- 未認証
- 認証のみ（端末登録 -> Client-ID）
- ID登録（メール認証）
- ID登録（OAuth）
の4種。将来的には後者2つを標準としたい（連合の都合・広域規制を削減できるので）

## アカウント管理画面
- アカウント設定画面
- 専ブラ連携管理画面
このあたり必要になってくる

## 規制
BBS_REGULATION_LOG_ONLY=on/onon/onononにすると規制ログのみ吐き、規制はされない（暴発監視用）  
    ただし、onは広域規制が全解除、ononは容量制限などを除いてほぼ全ての規制がスルー、onononは殆どあらゆる規制が効かなくなる
### PHOEBEでの制限

```
PHOEBEと連携した連投・マルチポスト・スレ立て制限
色々規制用のデータを取っているのでそれを使う（Account DOだったはず）
    もうちょっと落ち着いて書きこみしてください。*秒ぐらい。 
    マルチポストですか？
    書き杉浦
```

### We hate Continuous
```
スレッド内およびLOGGING D1.recent_postsを使った直近書き込みでの短時間投稿規制・広域連投規制・マルチポスト規制
　新規ほど強く高Lvは緩く（L10は補助規制スルー（カウントはする）というか基本規制自体PASSしてもよいかも）
※未認証・認証のみユーザーがいる都合で、まだアカウント量産リスクが残っている。広域規制はそのリスクへの対処。（信頼ユーザーに影響しないよう、L10はスルーしている）
旧3chではそのまま件数で広域規制しており暴発も多かったため、旧2chの補助規制方式に変更
設定値はtimecount / timecloseを流用。また、遡る計測対象の期限は timecount_limit (s)で指定可能。デフォルトは<del>timecount=16, timeclose=8</del>timecount=200, timeclose=40, timecount_limit = 86400
    timecountに1未満を入れた場合は無効。
137 異邦ジン ★ 2012/08/29(水) 22:57:14.28 ID:???0
今回の規制は、連続規制に引っかかった人を別リストに記録して、
連続書き込みに＋αして制限します。
別リストは規制リストと違って、数ではなく一定の期間で消えます。
期間は「timecount ｘ 時間」、つまり、timecount が16なら16時間です。

人が少ない板で timecount：timeclose の比率が激しいと、
書けない人が続出する可能性があるので、報告をいただくか、
こちらでみつけたら、調整をする場合がありますー。 

>>559さん
30:10で通常の規制が発生した時に、別リストに1個記録されます。
30時間以内は、その人は30中9回＋別リスト1回で規制になります。
別リストを含めた規制、つまり「通常規制＋α」で何度引っかかっても、
どちらのリストにも新しく記録はされません。 

通常規制で引っかかった場合(6+0回) -> "ERROR: We hate Continuous: Caution 連続投稿は禁止されています。"
補助規制で掛かった場合(5+1回や0+6回など) -> "ERROR: We hate Continuous: 最長N時間ほど書けません。(wait *** sec.) c/timeclose"
    Nはtimecount ｘ 時間、***は<del> N ｘ 3600</del> 対象スレの集計対象レスの投稿割合等から分析した規制解除見込み秒（1～N ｘ 3600）　※timecount_limitも考慮いれる
    c = 本来の(通常規制相当の)カウント数 = timeclose - 別リストカウント数

通常規制はPHOEBE単位、IP単位、コピペ検知（自他問わず）の３種類
補助規制の範囲はBBS_THREAD_TATESUGIと同じく、asn+regionの他、asnごと・regionごと・端末情報ごとの３種とする
    高Lvはasn×regionのみ（積むのはすべて）

※短時間投稿感覚やマルチポスト規制に掛かった場合でも、連投規制用の補助規制を積む。
```
### CoPiPe
```
LOGGING D1.recent_postsを使う（管理画面最新書込一覧画面用のテーブル）
    設定値はBBS_COPIPE。畳み込みレベルを指定する（5chのwiki参照　https://info.5ch.io/index.php?title=Zumba_%E3%81%A8_CoPiPe　）
    L10はスルー（PHOEBE側のマルチポスト規制で対処）
    本文頭150byteとは別で、畳み込みmd5ハッシュ値も記録しておく
    直近3600秒or最新500件（最小記録数）いずれかに該当する書き込みが対象（全板）　※1日経過した投稿は直近５００件内であってもスルー
    ERROR: CoPiPe: おいこら！ (wait *** sec.) 
    ***はあと何秒で書けるようになるか、3600秒と記録された投稿の時間を比較して算出（過疎だと最新500件の方に当たるので、3600ではなく86400の方を使う）
```
### 焼規制
```
PHOEBE単位の自動ピンポイント規制(基本日を跨ぐとリセットだが、頻発して食らうと伸びていく）。また、PHOEBEと共にIPも焼く（L10はIP焼は回避）。
    権限持ちの!BAN: レスURLでの手動焼も可能（こちらも期限は自動と同じ）
    各種連投を何度も吐いている、マルチポストなどが該当。なおPHOEBEでの規制は巻き込みようがないので短時間のうちに2,3回出した時点で焼いても良い
    We hate...の方は数十回出さなければ焼かない
    他に焼かれる条件は旧3chを参照　https://github.com/MontereyLangit/delightly/
    ※今回の範囲ではないが直近焼リストを管理画面>アクセス規制設定で見れるようにする（参考情報）　
    BBS_NO_IDBAN=checkedの板・スレは名前の監獄印（IP -> [Φ|(|´|Д|`|)|Φ], AID -> [Φ|(|´|Д|`|)|🌀]）のみで書けるようになる
```
### アクセス規制
```
    手動で管理画面からリストを更新し設定する。
    そう量もないので、IPの焼規制共々KVに書く形で
    ip, asn, region, country, device, user_agent, account_id, username, @actor@domainなど様々な形式での部分一致（正規表現可）・複合条件に対応。
    また、対象の書き込み規制だけでなく、印付与・強制設定上書き（timecloseなど）
    BBS_NO_MADAKANA=checkedの板・スレは名前の印（[´･ω･｀]）のみで書けるようになる
    
```
### スレ立て規制
```
BBS_THREAD_TATESUGI -> 広域 = count/reset　（L10はスルー）
    直近BBS_THREAD_TATESUGI件記録されているうち、1件でも対象（同じグループの記録）があれば書き込みを拒否。すなわち、1度同じグループからスレ立った後は、BBS_THREAD_TATESUGI件他のグループからスレが立たないとスレ立てできない。
    ERROR: 新このホストでは、しばらくスレッドが立てられません。<br>またの機会にどうぞ。。。
    端末系のみ、ERROR: この端末では、しばらくスレッドが立てられません。またの機会にどうぞ。
BBS_THREAD_JUNBAN （ PHOEBE・IP単位のピンポイント）　は廃止。代わりにFlyRibbonでのスレ立て制限を設ける -> スレタイの [ID:xxxxxxxxAR ★]の8桁部分を使った規制+全体制限3件/h？（BBS_FR_LEVELにより調整）
    ERROR: スレッド立てすぎです。。。
ERROR: のんびり行きましょ。この板スレッド立ち杉。（通称のんびり規制。自他問わずBBS_THREAD_INTERVAL秒間はスレ立て禁止 普通に直近立ったスレのKEY使って比較するだけなので楽）　デフォルトは0秒（無効）
ERROR: すでに同じタイトルのスレッドが投稿されています。-> 重複スレ立て禁止。直近BBS_THREAD_COPIPE_INTERVAL 秒間は同じタイトル（完全一致）のスレを立てられない。デフォルト1日
ERROR: 別の人が同時刻にスレッドを立てようとしています。ごめんなさい。
    -> keyの制約で同じ秒では1個しかスレ立てできないという制約によるもの。正確には規制ではない

```
# DB


## BBS D1
- boards
    - board_id PRIMARY KEY
    - title NOT NULL
    - setting_txt
    - head_txt
    - categories_id FKEY
- categories
    - id PRIMARY KEY
    - name NOT NULL
- threads
    - thread_key
    - subject
    - creater_id: スレタイ後ろに付く作成者ID（"ID:xxxxxxxxAR"または"123456789"）
    - resnum
    - pv: 書き込み時点でのPV数記録
    - ccu: 書き込み時点での同時接続数記録
    - setting_txt

## LOGGING D1
- recent_posts: 直近書込一覧（直近3600秒or最新500件)　トップフィード構築・新着ヘッドライン（全板）/管理画面最新書込一覧・CoPiPeに利用
    - thread_key PRIMARY KEY
    - res_no PRIMARY KEY
    - name
    - mail
    - date
    - id
    - message
    - subject (>>1のみ)
    - account_id: 内部アカウントID
    - actor_id TEXT, -- logical reference to ACTIVITYPUB D1 actors.id
    - ip
    - client_port
    - server_ip
    - server_port
    - asn
    - country
    - region
    - devices_id
    - user_agent
    - monazilla_hash: Monazilla専ブラハッシュ（偽造検知用）　今回は実装しない
    - created_at INTEGER NOT NULL
    - expires_at INTEGER NOT NULL CHECK (expires_at > created_at)

他はPHOEBE.mdに記載の通り
## Board DO
- recent_feed_posts
    - スレッドフィード表示用の最新Nスレ分の>>1+最新M件(3件？)を持っておく
    - 定期的にBBS D1.threadsの該当板最新N件分を元に生成される
    - 総合/トップのフィードはBoard DO("__top_feed__")で使う
    - 各板の新着レス一覧（最新スレッド垂れ流し中。。。）にも使う。最新レス部分のみ取り出して組み立てる実装
    - thread_key PRIMARY KEY
    - res_no PRIMARY KEY
    - name
    - mail
    - date
    - id
    - message
    - subject (>>1のみ)
    - pv: 書き込み時点でのPV数記録 (>>1のみ)
    - ccu: 書き込み時点での同時接続数記録 (>>1のみ)
- thread_tatesugi_count
    - isp_range: asn×region
    - asn
    - region
    - device
以下オンメモリ変数
- BBS D1.threadsの該当板最新N件分のsubject_listのキャッシュ
    - ストレージに書き込むことも検討したが、コピーの手間と、フィード実装後subbackの参照頻度は多少減りそうなので

## Thread DO
- posts
    - res_no PRIMARY KEY
    - name
    - mail
    - date
    - id
    - message
    - subject (>>1のみ)
- logs
    - res_no PRIMARY KEY FOREIGIN_KEY
    - account_id: 内部アカウントID
    - actor_id TEXT, -- logical reference to ACTIVITYPUB D1 actors.id
    - ip
    - client_port
    - server_ip
    - server_port
    - asn
    - country
    - region
    - devices_id
    - user_agent
    - monazilla_hash: Monazilla専ブラハッシュ（偽造検知用）　今回は実装しない
    - created_at INTEGER NOT NULL
    - expires_at INTEGER NOT NULL CHECK (expires_at > created_at)
- meta
    - pv_count
- インメモリ変数: ccu_count, ccu_list[]
