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
    - その他識別子系(checked ~ vvv)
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
    [ID:xxxxxxxxAR (ﾜｯﾁｮｲW) (主)]の形式。[]で囲み、名前欄の識別子類も後ろに付ける
    外部からの投稿はID:xxxxxxxxAR@domain
    公開投稿は@username@domain（ローカルではID:@username。名前欄にはユーザー名を付けない）
    返信先のレスアンカーとスレタイの作成者IDは配送せず、受信側で復元する
    
THREADIVERSE=(off)/federated（非スレ投稿も含め完全に連合）/thread_only（スレッドのみ）/inbox_only（向こうからのみ書ける）/outbox_only（こちらからのみ書ける）
    デフォルト=federated
    勿論スレ毎で上書きもできる。またsage投稿はこの設定に関わらず連合なし（メール欄を空白で区切った単語が `sage` と一致する投稿。大文字と小文字は区別しない）
    
THREADIVERSE_774_POST=(off)/allowed　名無し投稿（板匿名actor代理投稿）の連合投稿を許可するか
    デフォルト=off　当面これの予定（一部実験板で様子みる）
    
sageは連合なしという扱いにする
    - 代わりに、sage=上がらない措置は廃止
```
実装した動作は [ActivityPub_Threadiverse_Textboard.md](ActivityPub_Threadiverse_Textboard.md) を参照。
    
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
  16桁識別子もBBS_IDの日数ごとに変化する（BBS_IDが非表示の板は1日ごと）
  環境変数saltが未設定なら、月ごと（日本時間）に乱数のsaltを1つ生成してKVに記録し、それを使う
  ID末尾9桁目はasnから、10桁目はregionから生成する。1か月周期で変化
  defalut はvvv
  
```
## スレッドフィード
基本的にはモック(develop のfeed.html)の通り

- フィードヘッダー
  並び: 総合/トップ | 新 | ホーム | グローバル | (ヘッダーに登録していない板を開いたときは、その板) | 登録した板（登録順） ...
  現在は総合/トップ（トップページへのリンク）と、開いている板だけを出す。ほかは未実装なので、まだ出さない
  板の登録は、板タイトルと取得時刻の間に置く☆/★のボタンで行う予定（未実装）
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
- !SETTING で表せないもの（PR #152 の追加仕様）
    - !add 文: >>1の末尾に追記する（2レス目以降）。続く行も含め、本文の残りすべてを足す
    - !idchange: 同じ人のIDをスレッドごとに変える（スレ設定 BBS_IDCHANGE=checked）
    - !stop: スレッドを停止し、一覧から除く（2レス目以降）。停止中は★だけが書き込め、★がもう一度 !stop すると解除される
    - !バルサン: 最低Lvを3に上げる
- 使えるのはスレ主（スレ立て時と2レス目以降）と★（キャップか、投稿先の板の権限があり公開名に★が出る投稿）。★は各種の規制も受けない
- BBS_DISABLE_NUSI=checked ではスレ主の機能を無効にする。2レス目以降はスレ主もコマンドを使えず、(主)も付かない
- BBS_FORCE_SAGE: スレ立てから指定した秒数を過ぎたスレは上がらない。0は無効（デフォルト）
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

### SMB48 (旧称We hate Continuous)
旧3chでのSamba24とごんたくれ、CoPiPe、Zumbaの後継・強化版。
```
スレッド内およびLOGGING D1.recent_postsを使った直近書き込みでの短時間投稿規制・広域連投規制・コピペ・投稿量規制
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

通常規制で引っかかった場合(6+0回) -> "ERROR: SMB48:Caution 連投禁止！(c回)"
補助規制で掛かった場合(5+1回や0+6回など) -> "ERROR: SMB48:Violation 最長N時間ほど書けません。(wait *** sec.) c+n/timeclose"
    Nはtimecount ｘ 時間、***は<del> N ｘ 3600</del> 対象スレの集計対象レスの投稿割合等から分析した規制解除見込み秒（1～N ｘ 3600）　※timecount_limitも考慮いれる
    c = 本来の(通常規制相当の)カウント数  n=別リストカウント数

通常規制はPHOEBE単位、IP単位、コピペ検知（自他問わず）の３種類
補助規制の範囲は、Lvによらずasn×regionの組のみとする（積むのはすべて）
    BBS_THREAD_TATESUGIは、Lv2以下ではasn×regionの他、asnごと・regionごと・端末情報ごとでも見る。高Lvはasn×regionのみ

※短時間投稿感覚やコピペ規制、SMBでのスレ立て制限に掛かった場合でも、連投規制用の補助規制を積む。

コピペについて：
LOGGING D1.recent_postsを使う（管理画面最新書込一覧画面用のテーブル）
    設定値はBBS_COPIPE。畳み込みレベルを指定する（5chのwiki参照　https://info.5ch.io/index.php?title=Zumba_%E3%81%A8_CoPiPe　）
    L10はスルー（PHOEBE側のマルチポスト規制で対処）
    本文頭150byteとは別で、畳み込みmd5ハッシュ値も記録しておく
    直近3600秒or最新500件（最小記録数）いずれかに該当する書き込みが対象（全板）　※1日経過した投稿は直近５００件内であってもスルー
    ERROR: SMB48:Caution おいこら！ (wait *** sec.) c+n/timeclose
    c = 本来の(通常規制相当の)カウント数 n=別リストカウント数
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
BBS_THREAD_JUNBAN （ PHOEBE・IP単位のピンポイント）　は廃止。代わりにSMB48 （recent_postsから抽出　※recent_postsへの問い合わせは何度かするので、1書き込み時1回で済むようまとめてやりたい）とPHOEBEでのスレ立て制限を設ける -> 連続スレ立て制限+全体制限3件/h？（thread_timecount / thread_timeclose / thread_timecount_limitにより調整 こちらにも補助リストがある+通常の連投規制用にも同時に加算）
    ERROR: SMB48:Caution スレ乱立しないでください。。。 (wait *** sec.) c/timeclose t:thread_c/thread_timeclose
補助規制で掛かった場合(5+1回や0+6回など) -> "ERROR: SMB48:Violation 最長N時間ほどスレ立てできません。(wait *** sec.) c+n/timeclose"
    PHOEBE（全板共通の立てすぎ制限） -> ERROR: スレッド立てすぎです。。。
        
    c = 本来の(通常規制相当の)カウント数 n=別リストカウント数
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
    - creater_id: スレタイ後ろに付く作成者ID（メール認証・OAuthの登録ユーザーは"ID:xxxxxxxxAR"、アカウント公開投稿は"ID:@username"、連合で受信したスレは"ID:@username@domain"、それ以外は16桁の識別子から作る9桁の"123456789"。表示は"[ID:xxxxxxxxAR ★]"・"[123456789]"）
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
    - asn（asn×region の判定は asn と region の組で行う）
    - region
    - device
- post_rate_records（SMB48 の補助規制の別リスト。timecount × 1時間で消す）
    - asn
    - region
    - device
以下オンメモリ変数
- 投稿枠: 規制の判定から LOGGING D1 への記録までの間にある投稿の投稿者。同時の投稿を規制で見落とさないために使い、解放されなければ60秒で捨てる
- BBS D1.threadsの該当板最新N件分のsubject_listのキャッシュ
    - DO は D1 を読まない。キャッシュが無ければ Repository が D1 から読んで DO に渡す（読み込み中に変更があれば、版の違いで破棄する）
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
    - object_id: 連合から届いた投稿のObject ID（このサイトの投稿はNULL）
    - is_revised: レスの編集・追記・削除で内容が変わったか（datの差分取得に全文を返すため）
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
- import_source
    - thread: 移動で取り込んだときの移動元（板ID/スレッドキー）。同じ移動の再実行を見分ける
- インメモリ変数: ccu_count, ccu_list[]

## DDL

[DDL.sql](DDL.sql) が正本。PHOEBE・ACTIVITYPUB の分もまとめた1ファイルで、保存先（D1・Durable Object）ごとの節に分けてある。単一のデータベースへ流すものではない。
D1 には `migrations/<DB>/`、DO には `do/schema/` の同じ内容を適用する。両者が DDL.sql と一致することは `SchemaSuite` で確かめる。

### 上の項目一覧からの補足・変更

| 対象 | 内容 | 理由 |
| --- | --- | --- |
| categories・boards | `sort_order` を追加。`boards.categories_id` は NULL 可（NULL = BBSMENU に載せない） | BBSMENU の掲載順。900・924 などの全板共通スレの板は載せない |
| boards | `created_at`・`updated_at` を追加 | 設定変更の確認用 |
| boards | `last_posted_at` を追加（`migrations/bbs/0002_board_last_posted.sql`） | BBSMENU のカテゴリ内の並び順（最終投稿の新しい順。sage も数える。同じ時刻なら `sort_order` 順）。投稿の応答を待たせずに更新し、Board DO がメモリに持つ Unix 秒より新しいときだけ書くので、更新は板ごとに1秒1回まで |
| threads | 主キーは `(board_id, thread_key)`。`status`・`last_posted_at` を追加 | キーは板ごとに一意。停止・削除の状態と、更新順の並び替えに使う |
| recent_posts・recent_feed_posts | 主キーに `board_id` を追加 | 全板（総合フィード）の書き込みを1つの表に持つため、`thread_key` だけでは衝突する |
| recent_posts | `copipe_level`・`copipe_hash` を追加 | CoPiPe の「畳み込みmd5ハッシュ値も記録しておく」。畳み込みレベルが違う値同士は比べない |
| recent_feed_posts・posts | `created_at` を追加 | `date` は表示用の文字列で、並び替え・期間の判定に使えない |
| thread_tatesugi_count | `isp_range` を持たず `asn` と `region` の組で判定する。`id`・`created_at` を追加 | 同じ値の重複保存をやめる。`id` は「直近N件」の順序 |
| logs（Thread DO） | PHOEBE 側の `poster_logs` を置き換える。PHOEBE 側にあった `sessions_id` は残す | 板・スレ系は BBS の設計を優先 |
| posts（Thread DO） | `object_id` を追加（一意） | 連合の配送は再送される。ACTIVITYPUB D1 への記録に失敗した投稿が届き直しても、レスと同じトランザクションで保存済みか調べ、二重に書き込まない |
| posts（Thread DO） | `is_revised` を追加 | 既存の行の長さが変わると専ブラの差分取得がずれる。変更のあったスレでは Range と If-Modified-Since を無視して dat の全文を返す |
| meta（Thread DO） | `id = 1` の1行だけの表。`status` を追加 | 停止・削除の判定を DO 内で完結させる |
| monazilla_hash | 作らない | 「今回は実装しない」のため |

時刻は Unix ミリ秒（UTC）。`thread_key` だけは Unix 秒の整数で持つ。文字列にすると、9桁の旧スレ（2001年以前）のキーが10桁のキーより大きいと判定され、スレ立て規制（B-14～B-16）が誤る。

焼規制・アクセス規制のリストは仕様どおり KV に置くため、DDL には無い。規制に掛かった記録のうち、SMB48 の別リストは追記と期限の判定を確実に行うため Board DO の `post_rate_records` に置く。規制ログと焼規制の回数を残す表は持たない。

## 想定SQL一覧と実行計画

### 検証方法

`node scripts/bbs-sql-check.mjs docs/bd/BBS.md` で下の BEGIN/END マーカーの間を再生成する（`npm run hx4s:setup` 済みであること）。ローカルの D1・SQLite-backed Durable Object に DDL.sql を適用し、想定クエリの結果・実行計画と、ダミーデータでのインデックス有無の差を記録する。期待と異なる結果が1件でもあれば終了コード1。本番の設定・データには触れない。PHOEBE 側は [PHOEBE.md](PHOEBE.md)。

### インデックスの判断

D1・DO とも読み書きした行数で課金され、インデックス1つにつき書き込みが1行増える。読む行数が表の大きさに比例し、かつ書き込み・表示のたびに実行する問い合わせだけに張った。

| インデックス | 対象 | 判断 |
| --- | --- | --- |
| `threads(board_id, last_posted_at)` | B-08、B-11 | subject.txt・subback・フィードの基本。無いと板の全スレを毎回読む（約14,000行 → 300行） |
| `threads(last_posted_at)` | B-09、B-10 | 全板のフィード。無いと全板の全スレを読む（600,000行 → 約600行）。ページの境目で漏れないように、同じ時刻の中は板ID・スレッドキーの順に並べるため、同時刻のスレはまとめて読む。約600行になるのは、ダミーデータで約300スレが同じ時刻になるため |
| `recent_posts(created_at)` | R-02～R-05、R-07、R-08 | 書き込みごとの連投・CoPiPe 判定と古い行の削除。無いと書き込みのたびに表全体を読む |
| `recent_feed_posts(created_at)` | F-05 | 新着レス。更新のたびに全件を並べ替えない（6,039行 → 63行） |
| `posts(object_id)`（Thread DO） | T-03、T-19 | 連合から届いた投稿の重複を防ぐ一意制約を兼ねる。`object_id` の無い行は含めないので、このサイトの書き込みでは増えない |

`threads` の2つは、書き込みの反映（B-07）を1行から3行に増やす。読む側の削減が大きいため許容する。

張らないと判断したもの

- スレ立て関係（B-14～B-16）: 主キー `(board_id, thread_key)` の範囲で足りる。
- 板の削除済みスレッド（B-21）: 過去ログ一覧と管理画面だけで使う。板の全スレを読む（約7,000行）。
- `recent_posts(board_id, created_at)`（R-07、R-08）: 直近の書き込みだけが残る表なので、`created_at` で絞れば足りる。
- `recent_posts(copipe_hash)`: 対象は直近3600秒か最新500件なので `created_at` で絞れる。1時間の書き込みが2,000件を超える状態が続くまでは、書き込みの増分の方が大きい。
- `expires_at`（R-06、T-12、T-13）: 期限切れの削除は定期実行・アラームでしか使わない。Thread DO の次回期限（T-13）は書き込みのたびに `logs` を全件読むが、1スレッド分に収まる。投稿が作成順と違う順で届くことがあるため、先頭の行の期限では代用しない。
- `boards(categories_id)`: 板数は数百で、BBSMENU は全件を読む。
- Thread DO の `logs(account_id)`・`logs(ip)`（T-10、T-11）: 連投判定は新しい順に LIMIT で止まり、全件を読むのは管理・調査だけ。
- フィードの取得（F-04、F-06）: 表が N スレ×M 件に収まるため、全件を読んでも小さい。

削除したスレッドをフィードに戻さないための順序

- 削除: BBS D1 の `status` を `deleted` にしてから（B-18）、フィードから消す（F-07）。
- 書き込み: フィードに追加してから（F-01）、BBS D1 の状態を主キーで調べ（B-19）、削除済みなら消す（F-07）。追加の前に調べると、その間の削除を見落とす。

残る課題

- 総合フィードの勢い（B-10）は `thread_key` を立った時刻とみなす。全板共通スレ（924・900 で始まるキー）は時刻を表さないため、総合フィードに載せるなら別に扱う。
- スレタイ検索・タグの仮実装（B-17）は部分一致のため全スレを読む（30万スレで約20ms・30万行）。`last_posted_at` のインデックス順に読むと表との往復で遅くなる（約300ms）ため、単項 `+` で使わせていない。検索の利用が増えたら FTS5（trigram）を検討する。

### SQL一覧

<!-- BEGIN bbs-sql-check: node scripts/bbs-sql-check.mjs の出力。手で編集しない -->

検証環境: Wrangler createTestHarness（workerd）上のローカルD1 ×2（BBS / LOGGING）、SQLite-backed Durable Object ×2（Board / Thread）。wrangler 4.170.0、workerd 1.20261129.1。DDLは docs/bd/DDL.sql をセクションごとに各ストレージへ適用した。ANALYZE は実行していない。

結果: 想定クエリ 61 件、補助ステップ（テストデータ投入・制約違反・冪等性の確認）を含め 102 ステップ中 102 件が期待どおり。

#### ダミーデータでの比較（インデックスなし → DDL のインデックスあり）

BBS は300板・30万スレ（板ごとに偏りあり）、LOGGING は直近1時間1万件の書き込み、Board DO は500スレ×4件、Thread DO は約5,000レス。各クエリを15回実行した中央値で、時間は HTTP の往復（約1〜2ms）を含むローカルの参考値。行数は D1 の meta と DO の cursor の値（課金の単位）。B-08 は1件目がスレ数の多い板、2件目が少なめの板。

| ID | 用途 | 読んだ行数 | 書いた行数 | 時間(ms) |
| --- | --- | --- | --- | --- |
| B-03 | BBSMENU（カテゴリ・板の掲載順） | 900 | 0 | 7.3 → 6.9 |
| B-07 | 書き込みの反映（遅れて届いた古い更新は無視） | 1 | 1 → 3 | 5.1 → 5.4 |
| B-08 | 板の最新N件（subject.txt・subback・Board DO のキャッシュ） | 14203 → 300 | 0 | 17.8 → 8.9 |
| B-08 | 板の最新N件（subject.txt・subback・Board DO のキャッシュ） | 1347 → 300 | 0 | 9.1 → 8.6 |
| B-09 | 全板の更新順（新フィード） | 600000 → 585 | 0 | 43.3 → 5.6 |
| B-10 | 総合フィード・トレンド（直近に書き込みのあったスレを勢い順） | 303467 → 6862 | 0 | 30.6 → 10.1 |
| B-11 | カテゴリ配下の板のフィード | 612670 → 1156 | 0 | 350.3 → 6.0 |
| B-14 | 重複スレ立ての判定（BBS_THREAD_COPIPE_INTERVAL 秒以内の同名スレ） | 10 → 13 | 0 | 4.7 → 4.8 |
| B-15 | 直近に立ったスレのキー（のんびり規制） | 1 | 0 | 4.1 → 4.4 |
| B-16 | FlyRibbon のスレ立て制限（同じ作成者IDと板全体の直近スレ数） | 2 → 1 | 0 | 4.6 → 4.5 |
| B-21 | 板の停止中・削除済みスレッドのキー（過去ログ一覧・headline.txt・管理画面） | 7102 → 6972 | 0 | 11.7 → 13.3 |
| B-17 | スレタイ検索・タグの仮実装（部分一致、更新順） | 300033 | 0 | 29.5 → 29.9 |
| R-01 | 直近書き込みの記録（再送は無視） | 0 | 2 → 3 | 4.5 → 5.2 |
| R-02 | 最新N件（トップの新着ヘッドライン・管理画面の最新書込一覧） | 20030 → 30 | 0 | 8.0 → 5.9 |
| R-03 | CoPiPe（直近3600秒または最新500件、かつ1日以内の同じ畳み込みハッシュ） | 10015 → 2162 | 0 | 6.4 → 5.4 |
| R-04 | 広域の連投判定（直近 timecount 件に占める自分・同IP・同文の件数） | 20030 → 200 | 0 | 6.9 → 4.8 |
| R-07 | 全板の直近の投稿者（SMB48 と板単位の連投規制） | 20027 → 1000 | 0 | 13.1 → 14.8 |
| R-08 | 板の直近のスレ立ての投稿者（スレ立て規制） | 217 | 0 | 4.8 → 4.8 |
| R-05 | 保持対象から外れた書き込みの削除（直近3600秒と最新N件の外） | 10012 → 1 | 0 | 6.8 → 4.3 |
| R-06 | 保存期限切れの書き込みの削除（定期実行） | 10012 | 0 | 6.4 → 6.7 |
| F-01 | フィードへレスを追加（再送は上書き） | 0 | 2 → 3 | 5.5 → 5.3 |
| F-04 | スレッドフィードの取得（更新順にNスレ分） | 2724 | 0 | 8.1 → 7.1 |
| F-05 | 新着レス（最新スレッドたれ流し中。。。） | 6039 → 63 | 0 | 6.8 → 5.1 |
| F-06 | 最新Nスレから外れたスレを削る | 2515 | 0 | 6.1 → 5.5 |
| T-04 | 投稿者情報の保存（レスと同じトランザクション） | 2 | 1 | 6.0 → 4.6 |
| T-07 | 最新N件（l50・フィード） | 50 | 0 | 6.2 → 5.3 |
| T-10 | スレ内の連投判定（直近 timecount 件に占める自分・同IPの件数） | 200 | 0 | 5.5 → 4.0 |
| T-11 | スレ内の同一Account・同一IPの投稿（管理・調査） | 5015 | 0 | 5.3 → 4.5 |
| T-12 | 保存期限切れの投稿者情報の削除（アラーム） | 5015 | 0 | 5.6 → 4.9 |
| T-13 | 次回期限（アラーム再設定） | 5015 | 0 | 6.3 → 5.5 |

#### BBS D1

| ID | 用途 | 結果 | 実行計画の要約 |
| --- | --- | --- | --- |
| B-01 | カテゴリ登録 | OK | SCAN boards |
| B-02 | 板登録（登録済みの板は変えない） | OK | — |
| B-03 | BBSMENU（カテゴリ・板の掲載順） | OK | SCAN b / TEMP B-TREE |
| B-04 | 板の取得（SETTING.TXT・head.txt・板タイトル） | OK | INDEX/PK |
| B-05 | 板設定の更新 | OK | INDEX/PK |
| B-06 | スレッド登録（スレ立て。同じ秒のキーは拒否） | OK | — |
| B-07 | 書き込みの反映（遅れて届いた古い更新は無視） | OK | INDEX/PK |
| B-08 | 板の最新N件（subject.txt・subback・Board DO のキャッシュ） | OK | INDEX/PK |
| B-09 | 全板の更新順（新フィード） | OK | INDEX/PK / TEMP B-TREE |
| B-10 | 総合フィード・トレンド（直近に書き込みのあったスレを勢い順） | OK | INDEX/PK / TEMP B-TREE |
| B-11 | カテゴリ配下の板のフィード | OK | INDEX/PK / TEMP B-TREE |
| B-12 | 書き込み・表示時の設定取得（板設定とスレ設定） | OK | INDEX/PK |
| B-13 | 設定コマンドによるスレ設定の更新 | OK | INDEX/PK |
| B-14 | 重複スレ立ての判定（BBS_THREAD_COPIPE_INTERVAL 秒以内の同名スレ） | OK | INDEX/PK |
| B-15 | 直近に立ったスレのキー（のんびり規制） | OK | INDEX/PK |
| B-16 | FlyRibbon のスレ立て制限（同じ作成者IDと板全体の直近スレ数） | OK | INDEX/PK |
| B-17 | スレタイ検索・タグの仮実装（部分一致、更新順） | OK | SCAN threads / TEMP B-TREE |
| B-18 | スレッドの停止・削除 | OK | INDEX/PK |
| B-19 | スレッドの取得 | OK | INDEX/PK |
| B-20 | 読み込んだ後に更新されていない場合だけの板設定の更新（スレ立て規制の設定） | OK | INDEX/PK |
| B-21 | 板の停止中・削除済みスレッドのキー（過去ログ一覧・headline.txt・管理画面） | OK | INDEX/PK |

##### B-01 カテゴリ登録

```sql
INSERT INTO categories(name, sort_order) VALUES (?1, ?2) RETURNING id;
```

```text
SCAN boards
```

##### B-02 板登録（登録済みの板は変えない）

```sql
INSERT INTO boards(board_id, title, setting_txt, head_txt, categories_id, sort_order, created_at, updated_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?7) ON CONFLICT(board_id) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### B-03 BBSMENU（カテゴリ・板の掲載順）

```sql
SELECT c.id AS category_id, c.name AS category_name, b.board_id, b.title
FROM categories c JOIN boards b ON b.categories_id = c.id
ORDER BY c.sort_order, c.id, b.sort_order, b.board_id;
```

```text
SCAN b
SEARCH c USING INTEGER PRIMARY KEY (rowid=?)
USE TEMP B-TREE FOR ORDER BY
```

##### B-04 板の取得（SETTING.TXT・head.txt・板タイトル）

```sql
SELECT board_id, title, setting_txt, head_txt, categories_id, sort_order, created_at, updated_at FROM boards WHERE board_id = ?1;
```

```text
SEARCH boards USING INDEX sqlite_autoindex_boards_1 (board_id=?)
```

##### B-05 板設定の更新

```sql
UPDATE boards SET title = ?2, setting_txt = ?3, head_txt = ?4, updated_at = max(?5, updated_at + 1) WHERE board_id = ?1;
```

```text
SEARCH boards USING INDEX sqlite_autoindex_boards_1 (board_id=?)
```

##### B-06 スレッド登録（スレ立て。同じ秒のキーは拒否）

```sql
INSERT INTO threads(board_id, thread_key, subject, creater_id, setting_txt, last_posted_at) VALUES (?1, ?2, ?3, ?4, ?5, ?6)
ON CONFLICT(board_id, thread_key) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### B-07 書き込みの反映（遅れて届いた古い更新は無視）

```sql
UPDATE threads SET resnum = ?3, pv = ?4, ccu = ?5, last_posted_at = max(last_posted_at, ?6) WHERE board_id = ?1 AND thread_key = ?2 AND resnum < ?3;
```

```text
SEARCH threads USING INDEX sqlite_autoindex_threads_1 (board_id=? AND thread_key=?)
```

##### B-08 板の最新N件（subject.txt・subback・Board DO のキャッシュ）

```sql
SELECT board_id, thread_key, subject, creater_id, resnum, pv, ccu, status, last_posted_at FROM threads
WHERE board_id = ?1 AND status = 'active' ORDER BY last_posted_at DESC LIMIT ?2;
```

```text
SEARCH threads USING INDEX idx_threads_board_last_posted (board_id=?)
```

##### B-09 全板の更新順（新フィード）

```sql
SELECT board_id, thread_key, subject, creater_id, resnum, pv, ccu, status, last_posted_at FROM threads
WHERE status = 'active' AND (last_posted_at, board_id, thread_key) < (?1, ?2, ?3)
ORDER BY last_posted_at DESC, board_id DESC, thread_key DESC LIMIT ?4;
```

```text
SEARCH threads USING INDEX idx_threads_last_posted (last_posted_at<?)
USE TEMP B-TREE FOR LAST 2 TERMS OF ORDER BY
```

##### B-10 総合フィード・トレンド（直近に書き込みのあったスレを勢い順）

```sql
SELECT board_id, thread_key, subject, creater_id, resnum, pv, ccu, status, last_posted_at FROM threads
WHERE status = 'active' AND last_posted_at > ?1
ORDER BY resnum * 86400.0 / max(?2 / 1000 - thread_key, 1) DESC, pv DESC LIMIT ?3;
```

```text
SEARCH threads USING INDEX idx_threads_last_posted (last_posted_at>?)
USE TEMP B-TREE FOR ORDER BY
```

##### B-11 カテゴリ配下の板のフィード

```sql
SELECT t.board_id, t.thread_key, t.subject, t.creater_id, t.resnum, t.pv, t.ccu, t.status, t.last_posted_at
FROM threads t JOIN boards b ON b.board_id = t.board_id
WHERE b.categories_id = ?1 AND t.status = 'active' AND (t.last_posted_at, t.board_id, t.thread_key) < (?2, ?3, ?4)
ORDER BY t.last_posted_at DESC, t.board_id DESC, t.thread_key DESC LIMIT ?5;
```

```text
SEARCH t USING INDEX idx_threads_last_posted (last_posted_at<?)
SEARCH b USING INDEX sqlite_autoindex_boards_1 (board_id=?)
USE TEMP B-TREE FOR LAST 2 TERMS OF ORDER BY
```

##### B-12 書き込み・表示時の設定取得（板設定とスレ設定）

```sql
SELECT b.setting_txt AS board_setting_txt, t.setting_txt AS thread_setting_txt, t.subject, t.status
FROM threads t JOIN boards b ON b.board_id = t.board_id WHERE t.board_id = ?1 AND t.thread_key = ?2;
```

```text
SEARCH t USING INDEX sqlite_autoindex_threads_1 (board_id=? AND thread_key=?)
SEARCH b USING INDEX sqlite_autoindex_boards_1 (board_id=?)
```

##### B-13 設定コマンドによるスレ設定の更新

```sql
UPDATE threads SET setting_txt = ?3 WHERE board_id = ?1 AND thread_key = ?2;
```

```text
SEARCH threads USING INDEX sqlite_autoindex_threads_1 (board_id=? AND thread_key=?)
```

##### B-14 重複スレ立ての判定（BBS_THREAD_COPIPE_INTERVAL 秒以内の同名スレ）

```sql
SELECT thread_key FROM threads WHERE board_id = ?1 AND thread_key > ?2 AND subject = ?3 LIMIT 1;
```

```text
SEARCH threads USING INDEX sqlite_autoindex_threads_1 (board_id=? AND thread_key>?)
```

##### B-15 直近に立ったスレのキー（のんびり規制）

```sql
SELECT max(thread_key) AS thread_key FROM threads WHERE board_id = ?1 AND thread_key <= ?2;
```

```text
SEARCH threads USING COVERING INDEX sqlite_autoindex_threads_1 (board_id=? AND thread_key<?)
```

##### B-16 FlyRibbon のスレ立て制限（同じ作成者IDと板全体の直近スレ数）

```sql
SELECT count(*) AS total, coalesce(sum(creater_id = ?3), 0) AS own FROM threads WHERE board_id = ?1 AND thread_key > ?2;
```

```text
SEARCH threads USING INDEX sqlite_autoindex_threads_1 (board_id=? AND thread_key>?)
```

##### B-17 スレタイ検索・タグの仮実装（部分一致、更新順）

```sql
SELECT board_id, thread_key, subject, creater_id, resnum, pv, ccu, status, last_posted_at FROM threads
WHERE instr(subject, ?1) > 0 AND status = 'active' AND (+last_posted_at, board_id, thread_key) < (?2, ?3, ?4)
ORDER BY +last_posted_at DESC, board_id DESC, thread_key DESC LIMIT ?5;
```

```text
SCAN threads
USE TEMP B-TREE FOR ORDER BY
```

##### B-18 スレッドの停止・削除

```sql
UPDATE threads SET status = ?3 WHERE board_id = ?1 AND thread_key = ?2;
```

```text
SEARCH threads USING INDEX sqlite_autoindex_threads_1 (board_id=? AND thread_key=?)
```

##### B-19 スレッドの取得

```sql
SELECT board_id, thread_key, subject, creater_id, resnum, pv, ccu, status, last_posted_at FROM threads WHERE board_id = ?1 AND thread_key = ?2;
```

```text
SEARCH threads USING INDEX sqlite_autoindex_threads_1 (board_id=? AND thread_key=?)
```

##### B-20 読み込んだ後に更新されていない場合だけの板設定の更新（スレ立て規制の設定）

```sql
UPDATE boards SET title = ?2, setting_txt = ?3, updated_at = max(?4, updated_at + 1) WHERE board_id = ?1 AND updated_at = ?5;
```

```text
SEARCH boards USING INDEX sqlite_autoindex_boards_1 (board_id=?)
```

##### B-21 板の停止中・削除済みスレッドのキー（過去ログ一覧・headline.txt・管理画面）

```sql
SELECT thread_key FROM threads WHERE board_id = ?1 AND status = ?2 ORDER BY thread_key;
```

```text
SEARCH threads USING INDEX sqlite_autoindex_threads_1 (board_id=?)
```

#### LOGGING D1

| ID | 用途 | 結果 | 実行計画の要約 |
| --- | --- | --- | --- |
| R-01 | 直近書き込みの記録（再送は無視） | OK | — |
| R-02 | 最新N件（トップの新着ヘッドライン・管理画面の最新書込一覧） | OK | SCAN recent_posts USING INDEX idx_recent_posts_created |
| R-03 | CoPiPe（直近3600秒または最新500件、かつ1日以内の同じ畳み込みハッシュ） | OK | SCAN recent_posts USING COVERING INDEX idx_recent_posts_created |
| R-04 | 広域の連投判定（直近 timecount 件に占める自分・同IP・同文の件数） | OK | SCAN (subquery-1) |
| R-07 | 全板の直近の投稿者（SMB48 と板単位の連投規制） | OK | INDEX/PK |
| R-08 | 板の直近のスレ立ての投稿者（スレ立て規制） | OK | INDEX/PK / TEMP B-TREE |
| R-05 | 保持対象から外れた書き込みの削除（直近3600秒と最新N件の外） | OK | SCAN recent_posts USING COVERING INDEX idx_recent_posts_created |
| R-06 | 保存期限切れの書き込みの削除（定期実行） | OK | SCAN recent_posts |

##### R-01 直近書き込みの記録（再送は無視）

```sql
INSERT INTO recent_posts(board_id, thread_key, res_no, name, mail, date, id, message, subject, copipe_level, copipe_hash, account_id, actor_id,
  ip, client_port, server_ip, server_port, asn, country, region, devices_id, user_agent, created_at, expires_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16, ?17, ?18, ?19, ?20, ?21, ?22, ?23, ?24)
ON CONFLICT(board_id, thread_key, res_no) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### R-02 最新N件（トップの新着ヘッドライン・管理画面の最新書込一覧）

```sql
SELECT * FROM recent_posts ORDER BY created_at DESC LIMIT ?1;
```

```text
SCAN recent_posts USING INDEX idx_recent_posts_created
```

##### R-03 CoPiPe（直近3600秒または最新500件、かつ1日以内の同じ畳み込みハッシュ）

```sql
SELECT max(created_at) AS created_at FROM recent_posts
WHERE copipe_hash = ?1 AND copipe_level = ?2 AND created_at > ?3 - 86400000
  AND (created_at > ?3 - 3600000 OR created_at >= coalesce((SELECT created_at FROM recent_posts ORDER BY created_at DESC LIMIT 1 OFFSET 499), 0));
```

```text
SEARCH recent_posts USING INDEX idx_recent_posts_created (created_at>?)
SCALAR SUBQUERY 1
  `-- SCAN recent_posts USING COVERING INDEX idx_recent_posts_created
```

##### R-04 広域の連投判定（直近 timecount 件に占める自分・同IP・同文の件数）

```sql
SELECT count(*) AS total, coalesce(sum(account_id = ?3), 0) AS by_account, coalesce(sum(ip = ?4), 0) AS by_ip,
       coalesce(sum(copipe_hash = ?5), 0) AS by_message
FROM (SELECT account_id, ip, copipe_hash FROM recent_posts WHERE created_at > ?1 ORDER BY created_at DESC LIMIT ?2);
```

```text
CO-ROUTINE (subquery-1)
  `-- SEARCH recent_posts USING INDEX idx_recent_posts_created (created_at>?)
SCAN (subquery-1)
```

##### R-07 全板の直近の投稿者（SMB48 と板単位の連投規制）

```sql
SELECT board_id, name, subject, account_id, ip, asn, country, region, devices_id, created_at FROM recent_posts
WHERE created_at >= ?1 ORDER BY created_at DESC LIMIT ?2;
```

```text
SEARCH recent_posts USING INDEX idx_recent_posts_created (created_at>?)
```

##### R-08 板の直近のスレ立ての投稿者（スレ立て規制）

```sql
SELECT board_id, name, subject, account_id, ip, asn, country, region, devices_id, created_at FROM recent_posts
WHERE board_id = ?1 AND created_at >= ?2 AND res_no = 1 ORDER BY created_at DESC LIMIT ?3;
```

```text
SEARCH recent_posts USING INDEX sqlite_autoindex_recent_posts_1 (board_id=?)
USE TEMP B-TREE FOR ORDER BY
```

##### R-05 保持対象から外れた書き込みの削除（直近3600秒と最新N件の外）

```sql
DELETE FROM recent_posts WHERE created_at <= ?1 - 3600000
  AND created_at < (SELECT created_at FROM recent_posts ORDER BY created_at DESC LIMIT 1 OFFSET ?2 - 1);
```

```text
SEARCH recent_posts USING COVERING INDEX idx_recent_posts_created (created_at<?)
SCALAR SUBQUERY 1
  `-- SCAN recent_posts USING COVERING INDEX idx_recent_posts_created
```

##### R-06 保存期限切れの書き込みの削除（定期実行）

```sql
DELETE FROM recent_posts WHERE expires_at <= ?1;
```

```text
SCAN recent_posts
```

#### Board DO（SQLite）

| ID | 用途 | 結果 | 実行計画の要約 |
| --- | --- | --- | --- |
| F-01 | フィードへレスを追加（再送は上書き） | OK | — |
| F-02 | スレ内の古いレスを削る（>>1 と最新M件を残す） | OK | INDEX/PK |
| F-03 | >>1 の PV・同時接続数の更新 | OK | INDEX/PK |
| F-04 | スレッドフィードの取得（更新順にNスレ分） | OK | SCAN recent_feed_posts USING INDEX sqlite_autoindex_recent_feed_posts_1, t / TEMP B-TREE |
| F-05 | 新着レス（最新スレッドたれ流し中。。。） | OK | SCAN p USING INDEX idx_recent_feed_posts_created |
| F-06 | 最新Nスレから外れたスレを削る | OK | SCAN recent_feed_posts USING INDEX sqlite_autoindex_recent_feed_posts_1 / TEMP B-TREE |
| F-07 | 作り直し・スレ削除時の消去 | OK | INDEX/PK |
| F-08 | スレ立て履歴の記録 | OK | — |
| F-09 | BBS_THREAD_TATESUGI の判定に使う直近N件 | OK | SCAN thread_tatesugi_count |
| F-10 | 古いスレ立て履歴の削除 | OK | SCAN thread_tatesugi_count |
| F-11 | SMB48 の別リストへの記録 | OK | — |
| F-12 | SMB48 の別リストの取得（timecount 時間以内） | OK | SCAN post_rate_records |
| F-13 | SMB48 の別リストの期限切れと上限を超えた記録の削除 | OK | SCAN post_rate_records, post_rate_records |

##### F-01 フィードへレスを追加（再送は上書き）

```sql
INSERT INTO recent_feed_posts(board_id, thread_key, res_no, name, mail, date, id, message, subject, pv, ccu, created_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12)
ON CONFLICT(board_id, thread_key, res_no) DO UPDATE SET name = excluded.name, mail = excluded.mail, date = excluded.date, id = excluded.id,
  message = excluded.message, subject = excluded.subject, pv = excluded.pv, ccu = excluded.ccu, created_at = excluded.created_at;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### F-02 スレ内の古いレスを削る（>>1 と最新M件を残す）

```sql
DELETE FROM recent_feed_posts WHERE board_id = ?1 AND thread_key = ?2 AND res_no > 1
  AND res_no <= (SELECT max(res_no) FROM recent_feed_posts WHERE board_id = ?1 AND thread_key = ?2) - ?3;
```

```text
SEARCH recent_feed_posts USING COVERING INDEX sqlite_autoindex_recent_feed_posts_1 (board_id=? AND thread_key=? AND res_no>? AND res_no<?)
SCALAR SUBQUERY 1
  `-- SEARCH recent_feed_posts USING COVERING INDEX sqlite_autoindex_recent_feed_posts_1 (board_id=? AND thread_key=?)
```

##### F-03 >>1 の PV・同時接続数の更新

```sql
UPDATE recent_feed_posts SET pv = ?3, ccu = ?4 WHERE board_id = ?1 AND thread_key = ?2 AND res_no = 1;
```

```text
SEARCH recent_feed_posts USING INDEX sqlite_autoindex_recent_feed_posts_1 (board_id=? AND thread_key=? AND res_no=?)
```

##### F-04 スレッドフィードの取得（更新順にNスレ分）

```sql
SELECT p.* FROM (
  SELECT board_id, thread_key, max(created_at) AS last_posted_at FROM recent_feed_posts
  GROUP BY board_id, thread_key ORDER BY last_posted_at DESC LIMIT ?1 OFFSET ?2
) t JOIN recent_feed_posts p ON p.board_id = t.board_id AND p.thread_key = t.thread_key
ORDER BY t.last_posted_at DESC, p.board_id, p.thread_key, p.res_no;
```

```text
CO-ROUTINE t
  `-- SCAN recent_feed_posts USING INDEX sqlite_autoindex_recent_feed_posts_1
  `-- USE TEMP B-TREE FOR ORDER BY
SCAN t
SEARCH p USING INDEX sqlite_autoindex_recent_feed_posts_1 (board_id=? AND thread_key=?)
USE TEMP B-TREE FOR LAST 3 TERMS OF ORDER BY
```

##### F-05 新着レス（最新スレッドたれ流し中。。。）

```sql
SELECT p.*, h.subject AS thread_subject FROM recent_feed_posts p
JOIN recent_feed_posts h ON h.board_id = p.board_id AND h.thread_key = p.thread_key AND h.res_no = 1
ORDER BY p.created_at DESC LIMIT ?1;
```

```text
SCAN p USING INDEX idx_recent_feed_posts_created
SEARCH h USING INDEX sqlite_autoindex_recent_feed_posts_1 (board_id=? AND thread_key=? AND res_no=?)
```

##### F-06 最新Nスレから外れたスレを削る

```sql
DELETE FROM recent_feed_posts WHERE (board_id, thread_key) IN (
  SELECT board_id, thread_key FROM recent_feed_posts GROUP BY board_id, thread_key ORDER BY max(created_at) DESC LIMIT -1 OFFSET ?1
);
```

```text
SEARCH recent_feed_posts USING COVERING INDEX sqlite_autoindex_recent_feed_posts_1 (board_id=? AND thread_key=?)
LIST SUBQUERY 2
  `-- SCAN recent_feed_posts USING INDEX sqlite_autoindex_recent_feed_posts_1
  `-- USE TEMP B-TREE FOR ORDER BY
```

##### F-07 作り直し・スレ削除時の消去

```sql
DELETE FROM recent_feed_posts WHERE board_id = ?1 AND thread_key = ?2;
```

```text
SEARCH recent_feed_posts USING INDEX sqlite_autoindex_recent_feed_posts_1 (board_id=? AND thread_key=?)
```

##### F-08 スレ立て履歴の記録

```sql
INSERT INTO thread_tatesugi_count(asn, region, device, created_at) VALUES (?1, ?2, ?3, ?4);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### F-09 BBS_THREAD_TATESUGI の判定に使う直近N件

```sql
SELECT asn, region, device, created_at FROM thread_tatesugi_count ORDER BY id DESC LIMIT ?1;
```

```text
SCAN thread_tatesugi_count
```

##### F-10 古いスレ立て履歴の削除

```sql
DELETE FROM thread_tatesugi_count WHERE id <= (SELECT id FROM thread_tatesugi_count ORDER BY id DESC LIMIT 1 OFFSET ?1);
```

```text
SEARCH thread_tatesugi_count USING INTEGER PRIMARY KEY (rowid<?)
SCALAR SUBQUERY 1
  `-- SCAN thread_tatesugi_count
```

##### F-11 SMB48 の別リストへの記録

```sql
INSERT INTO post_rate_records(asn, region, device, created_at) VALUES (?1, ?2, ?3, ?4);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### F-12 SMB48 の別リストの取得（timecount 時間以内）

```sql
SELECT asn, region, device, created_at FROM post_rate_records WHERE created_at > ?1 ORDER BY id DESC;
```

```text
SCAN post_rate_records
```

##### F-13 SMB48 の別リストの期限切れと上限を超えた記録の削除

```sql
DELETE FROM post_rate_records WHERE created_at <= ?1
  OR id <= (SELECT id FROM post_rate_records ORDER BY id DESC LIMIT 1 OFFSET ?2);
```

```text
SCAN post_rate_records
SCALAR SUBQUERY 1
  `-- SCAN post_rate_records
```

#### Thread DO（SQLite）

| ID | 用途 | 結果 | 実行計画の要約 |
| --- | --- | --- | --- |
| T-01 | スレッドの初期化 | OK | — |
| T-02 | 次のレス番号 | OK | SCAN posts |
| T-03 | レスの保存 | OK | — |
| T-04 | 投稿者情報の保存（レスと同じトランザクション） | OK | — |
| T-05 | 全レス（dat・read.cgi 全件） | OK | SCAN posts |
| T-06 | 範囲のレス（>>a-b、前10件・前100件） | OK | INDEX/PK |
| T-07 | 最新N件（l50・フィード） | OK | SCAN posts |
| T-08 | レスの差し替え（あぼーん） | OK | INDEX/PK |
| T-09 | レス番号から投稿者情報 | OK | INDEX/PK |
| T-10 | スレ内の連投判定（直近 timecount 件に占める自分・同IPの件数） | OK | SCAN logs, (subquery-1) |
| T-11 | スレ内の同一Account・同一IPの投稿（管理・調査） | OK | SCAN logs |
| T-12 | 保存期限切れの投稿者情報の削除（アラーム） | OK | SCAN logs |
| T-13 | 次回期限（アラーム再設定） | OK | SCAN logs |
| T-14 | PV の加算 | OK | INDEX/PK |
| T-15 | PV・状態の取得 | OK | INDEX/PK |
| T-16 | 停止・削除の設定 | OK | INDEX/PK |
| T-17 | スレの全投稿者情報（規制の判定・管理画面・移動） | OK | SCAN logs |
| T-18 | 移動の取り込み先が空か | OK | SCAN posts |
| T-19 | 連合から届いた同じ投稿の保存済みのレス | OK | INDEX/PK |

##### T-01 スレッドの初期化

```sql
INSERT INTO meta(id) VALUES (1) ON CONFLICT(id) DO NOTHING;
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### T-02 次のレス番号

```sql
SELECT coalesce(max(res_no), 0) + 1 AS next_res_no FROM posts;
```

```text
SEARCH posts
```

##### T-03 レスの保存

```sql
INSERT INTO posts(res_no, name, mail, date, id, message, subject, created_at, object_id, is_revised) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, 0);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### T-04 投稿者情報の保存（レスと同じトランザクション）

```sql
INSERT INTO logs(res_no, account_id, sessions_id, actor_id, ip, client_port, server_ip, server_port, asn, country, region, devices_id, user_agent, created_at, expires_at)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15);
```

```text
(実行計画なし: テーブル走査を伴わないINSERT/式のみ)
```

##### T-05 全レス（dat・read.cgi 全件）

```sql
SELECT res_no, name, mail, date, id, message, subject, created_at, object_id, is_revised FROM posts ORDER BY res_no;
```

```text
SCAN posts
```

##### T-06 範囲のレス（>>a-b、前10件・前100件）

```sql
SELECT res_no, name, mail, date, id, message, subject, created_at, object_id, is_revised FROM posts WHERE res_no BETWEEN ?1 AND ?2 ORDER BY res_no;
```

```text
SEARCH posts USING INTEGER PRIMARY KEY (rowid>? AND rowid<?)
```

##### T-07 最新N件（l50・フィード）

```sql
SELECT res_no, name, mail, date, id, message, subject, created_at, object_id, is_revised FROM posts ORDER BY res_no DESC LIMIT ?1;
```

```text
SCAN posts
```

##### T-08 レスの差し替え（あぼーん）

```sql
UPDATE posts SET name = ?2, mail = ?3, date = ?4, id = ?5, message = ?6, is_revised = 1 WHERE res_no = ?1;
```

```text
SEARCH posts USING INTEGER PRIMARY KEY (rowid=?)
```

##### T-09 レス番号から投稿者情報

```sql
SELECT * FROM logs WHERE res_no = ?1;
```

```text
SEARCH logs USING INTEGER PRIMARY KEY (rowid=?)
```

##### T-10 スレ内の連投判定（直近 timecount 件に占める自分・同IPの件数）

```sql
SELECT count(*) AS total, coalesce(sum(account_id = ?3), 0) AS by_account, coalesce(sum(ip = ?4), 0) AS by_ip
FROM (SELECT account_id, ip FROM logs WHERE created_at > ?1 ORDER BY res_no DESC LIMIT ?2);
```

```text
CO-ROUTINE (subquery-1)
  `-- SCAN logs
SCAN (subquery-1)
```

##### T-11 スレ内の同一Account・同一IPの投稿（管理・調査）

```sql
SELECT res_no, account_id, ip, created_at FROM logs WHERE account_id = ?1 OR ip = ?2 ORDER BY res_no;
```

```text
SCAN logs
```

##### T-12 保存期限切れの投稿者情報の削除（アラーム）

```sql
DELETE FROM logs WHERE expires_at <= ?1;
```

```text
SCAN logs
```

##### T-13 次回期限（アラーム再設定）

```sql
SELECT min(expires_at) AS expires_at FROM logs;
```

```text
SEARCH logs
```

##### T-14 PV の加算

```sql
UPDATE meta SET pv_count = pv_count + ?1 WHERE id = 1 RETURNING pv_count;
```

```text
SEARCH meta USING INTEGER PRIMARY KEY (rowid=?)
```

##### T-15 PV・状態の取得

```sql
SELECT pv_count, status FROM meta WHERE id = 1;
```

```text
SEARCH meta USING INTEGER PRIMARY KEY (rowid=?)
```

##### T-16 停止・削除の設定

```sql
UPDATE meta SET status = ?1 WHERE id = 1;
```

```text
SEARCH meta USING INTEGER PRIMARY KEY (rowid=?)
```

##### T-17 スレの全投稿者情報（規制の判定・管理画面・移動）

```sql
SELECT res_no, account_id, sessions_id, actor_id, ip, client_port, server_ip, server_port, asn, country, region, devices_id, user_agent, created_at, expires_at
FROM logs ORDER BY res_no;
```

```text
SCAN logs
```

##### T-18 移動の取り込み先が空か

```sql
SELECT count(*) AS posts FROM posts;
```

```text
SCAN posts
```

##### T-19 連合から届いた同じ投稿の保存済みのレス

```sql
SELECT res_no FROM posts WHERE object_id = ?1;
```

```text
SEARCH posts USING COVERING INDEX posts_object_id (object_id=?)
```

<!-- END bbs-sql-check -->
