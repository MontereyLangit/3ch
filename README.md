Cloudflare Workers上の2ch型スレッドフロート式掲示板「３ちゃんねる」（3ch.io）。



## 開発の始め方

`app/` の route・island と DO の TS 型は自動生成物で、Git 管理しない。clone 直後は次の順に実行する（詳細は `docs/development.md`）。

```bash
npm run hx4s:setup   # hx4s のローカル公開と npm 依存
npm run v6:build     # 生成物（app/）の作成と Vite のビルド
```

生成物は直接編集しない。`app/` に手書きファイルを足すときは `.gitignore` の例外（`!`）も足す。

## ライセンス

3ch のソフトウェア（サーバー、Web UI、管理画面、掲示板機能）は [GNU Affero General Public License v3.0 のみ](LICENSE)（AGPL-3.0-only）で提供します。依存ライブラリは、それぞれのライセンスに従います。

- 「3ch」「３ちゃんねる」の名称とロゴ、利用者の投稿、運用データは、ソフトウェアのライセンスの対象外です。
- [hx4s](https://github.com/MontereyLangit/hx4s) は別リポジトリで、Apache-2.0 で提供します。
- 改変版をネットワーク越しに公開する運営者は、AGPL-3.0 第13条に従い、利用者がその版に対応するソースを入手できるようにしてください。Web UI のフッターの「ソースコード」は、ビルド時の環境変数で次のように設定します。

| 環境変数 | 内容 | 既定 |
| :-- | :-- | :-- |
| `SOURCE_REPOSITORY_URL` | 公開しているソースのリポジトリ URL（http または https） | 本家のリポジトリ |
| `SOURCE_VERSION` | デプロイする版のコミット SHA（小文字の 16 進数、7〜40 桁） | ビルド時の `git rev-parse HEAD`。未コミットの変更があるとリポジトリのトップを指す |
