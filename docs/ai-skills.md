# AI エージェント用のスキル

このリポジトリでは、AI エージェント（Claude Code / Codex CLI / Gemini CLI）が読むスキルを `.agents/skills/` に置いています。

| スキル                | 用途                                                                        |
| :-------------------- | :-------------------------------------------------------------------------- |
| `detailed-design-doc` | Issue の詳細設計書を日本語で作成・修正する（AI 設計レビュー用のテンプレート） |

## 置き場所

- Codex CLI と Gemini CLI は `.agents/skills/` を直接読みます。
- Claude Code は `.claude/skills/` しか読まないため、`npm ci` の postinstall で `scripts/sync-skills.mjs` が `.agents/skills/` の中身を `.claude/skills/` に写します。写しは Git に入れません。
- `npm ci` をせずに写すときや、`.agents/skills/` を書き換えたあとは `npm run skills:sync` を実行します。
- スキルを `.agents/skills/` から削除しても、`.claude/skills/` の写しは残ります。`.claude/skills/<スキル名>/` を手で消してください。
