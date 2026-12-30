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
