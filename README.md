Cloudflare Workers上の2ch型スレッドフロート式掲示板「３ちゃんねる」（3ch.io）。



## 開発の始め方

`app/` の route・island と DO の TS 型は自動生成物で、Git 管理しない。clone 直後は次の順に実行する（詳細は `docs/development.md`）。

```bash
npm run hx4s:setup   # hx4s のローカル公開と npm 依存
npm run v6:build     # 生成物（app/）の作成と Vite のビルド
```

生成物は直接編集しない。`app/` に手書きファイルを足すときは `.gitignore` の例外（`!`）も足す。
