詳細設計書：Worker のサーバーと island の統合リンク

- 設計者：Claude
- 関連Issue：#149、#59（調査元）、#146（react-dom/server の重複解消。別対応）
- 関連する機能要件・外部設計：
  - #149 本文の「目的」「方針案」「受け入れ条件」
  - AGENTS.md 2 章「The server and browser Scala.js projects link separately. Do not introduce dependencies from bbsClient to bbs or vice versa, or ship server logic and secrets to browsers.」
  - `docs/既知不具合台帳.md` KB-27（クライアントバンドルへのサーバ処理混入）
  - hx4s の `docs/build-configuration.md`、`docs/hx4s/module-boundaries.md`

# 1. 仕様・既存実装

1.1 仕様

- 機能概要：Worker 用の本番リンクで、`bbs` と `bbsClient` を 1 回でリンクし、Scala のランタイムを 1 組にする。
- 入出力：入力は `bbs`・`bbsClient`・`commonJS` の Scala ソース。出力は `dist/index.js`。HTTP の応答、SSR の HTML、ブラウザ向けの `dist/static/` は変えない。
- 業務ルール：該当なし（ビルド構成の変更）。
- 制約事項：
  - `bbs` の main から island の実装を import できないこと。
  - `bbsClient` から `bbs` へは、これまでどおり依存できないこと。
  - hx4s の既存の利用者は、設定を変えない限り今と同じ結果になること。
- 対象範囲：hx4s の sbt-hx4s と hx4s-vite、3ch の `build.sbt`・`vite.config.ts`・`hx4s.lock`・テスト・文書。
- 対象外：ブラウザ向け JS の削減、react-dom の legacy 版だけへの統一、CI のサイズ上限。
- 想定利用者：3ch と hx4s の開発者。閲覧者・投稿者の操作は変わらない。

1.2 既存実装

- sbt-hx4s `Hx4sPlugin`：`hx4sCheckDependencies` が、client → server と server → client の両方の依存を拒否する。`hx4sGenerate` と `hx4sIslandComponents` が先にこれを呼ぶ。
- sbt-hx4s `DependencyCheck.compileScoped`：`compile`・`runtime`・空のスコープを区別せずに検査対象とする。
- `IslandComponents`（生成物）：island を `@JSImport("scalajs:island-*.js")` で参照する。Scala の型としては `bbsClient` を参照しない。
- hx4s-vite `hx4s()`：Worker のビルドで server と client の sbt リンクを順に実行する。`scalajs:<module>.js` は server の出力を先に探し、無ければ client の出力から読む。
- 3ch `build.sbt`：`bbsClient` は `SmallModulesFor`、`bbs` は既定の分割でリンクする。`bbs` の `Test / jsEnv` は `HX4S_CLIENT_JS_DIR` に `bbsClient` の `fastLinkJS` の出力を渡す。
- 再利用する処理：server の出力を先に探す解決順、`IslandComponents` の参照方法、`node-loader`。
- 変更する処理：依存検査、本番リンクの classpath、Worker のビルドでの client リンク。
- 既存機能への影響：ブラウザ用のビルド（`--mode client`）とテスト用リンクの読み込み先は変えない。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

該当なし（ビルド構成の変更で、ストレージを読み書きしない）。

2.2 データ型

該当なし（同上）。

2.3 インターフェース

該当なし（同上）。

2.4 データ整合性

該当なし（同上）。

# 3. 内部関数インターフェース

3.1 責務分割

| 対象 | 責務 | 依存先 |
| --- | --- | --- |
| `Hx4sPlugin` | 統合リンクの設定、本番リンクの classpath の切り替え | sbt、`DependencyCheck` |
| `DependencyCheck` | 許可しない依存経路の検出 | sbt の依存グラフ |
| hx4s-vite | client リンクの省略、island の出力の必須化、循環の検出 | Vite、`@scala-js/vite-plugin-scalajs` |
| 3ch `build.sbt`・`vite.config.ts` | 統合リンクを選ぶ | hx4s |

3.2 データ型

sbt-hx4s の設定（`autoImport`）：

```scala
/** Links the client into the server's Compile output through a runtime-only dependency. Defaults to false (separate links). */
val hx4sLinkClientInServer = settingKey[Boolean]("Links client islands into the server output. Requires a runtime-only dependency on hx4sClientProject")
```

hx4s-vite の設定（`Hx4sClientOptions`）：

```ts
/** Which link output SSR reads islands from. "client" links the client project separately; "server" requires them in the server output. Defaults to "client" */
ssrLink?: "client" | "server";
```

3.3 インターフェース

```scala
private[sbt] object DependencyCheck {

  /**
    * Reports forbidden dependency paths between the client and the servers.
    *
    * @param linkClientInServer when true, requires a runtime path from the server to the client and rejects only compile-visible paths
    */
  def problems(
      server: ProjectRef,
      client: Option[ProjectRef],
      servers: Set[ProjectRef],
      graph: Map[ProjectRef, Seq[ClasspathDep[ProjectRef]]],
      linkClientInServer: Boolean
  ): List[String]
}
```

```ts
/** Returns the cycles among the modules under the Scala.js output directory. An empty array means there are none. */
function scalaModuleCycles(outputDir: string, imports: ReadonlyMap<string, readonly string[]>): string[][];
```

3.4 関数の組み合わせ

sbt-hx4s（本番リンクの classpath。実際のコードは実装時に scripted テストで確かめる）：

```scala
Compile / fullClasspath := Def.taskDyn {
  if (hx4sLinkClientInServer.value) Def.task((Runtime / fullClasspath).value)
  else Def.task(separateLinkClasspath.value) // 上書き前の Compile / fullClasspath
}.value
```

`Compile / compile` は `dependencyClasspath` を見るので、この変更でコンパイル時に island が見えるようにはならない。

3ch `build.sbt`：

```scala
lazy val bbs = project
  .in(file("ch3"))
  .enablePlugins(ScalaJSPlugin, Hx4sPlugin)
  .dependsOn(commonJS % "compile->compile;test->test", bbsClient % "runtime->compile")
  .settings(
    hx4sClientProject := bbsClient,
    hx4sLinkClientInServer := true
    // 以降は現行と同じ。Test / jsEnv も bbsClient の出力を渡したままにする
  )
```

3ch `vite.config.ts`：

```ts
client: { projectID: "bbsClient", ssrLink: "server" },
```

Worker のビルドの流れ：

1. hx4s-vite が `bbs/fullLinkJSOutput` を実行する。`bbsClient` のリンクは実行しない。
2. `scalajs:server.js` と `scalajs:island-*.js` を、どちらも `bbs` の出力から読む。
3. モジュールを読み終えたら循環を調べ、あれば失敗させる。
4. 今と同じく `dist/index.js` に 1 つにまとめる。

3.5 業務ロジック

依存検査の判定：

| 経路 | 設定なし（既定） | `hx4sLinkClientInServer := true` |
| --- | --- | --- |
| client → server（compile・runtime） | 拒否 | 拒否 |
| server → client（compile で見える） | 拒否 | 拒否 |
| server → client（runtime だけ） | 拒否 | 許可 |
| server → client の経路が無い | 許可 | 拒否（island がリンクされないため） |
| server → client（test だけ） | 許可 | 経路が無いものとして扱う |

「compile で見える」は、経路のすべての辺が `compile` または空のスコープであることを指す。

# 4. UI・画面項目

4.1 UI

該当なし（画面を変更しない）。

4.2 画面項目

該当なし（同上）。

4.3 イベント・操作

該当なし（同上）。

4.4 画面状態

該当なし（同上）。

# 5. 異常系

［許可しない依存］

- 発生箇所：`hx4sCheckDependencies`
- 発生条件：3.5 の表で「拒否」となる構成
- エラー型・例外：`MessageOnlyException`（経路を含む）
- 処理継続・中断：生成とビルドを中断する
- 利用者への通知：sbt のエラー
- データ・システム状態への影響：なし。`app/` には何も書かない
- 復旧方法：依存のスコープを直す

［island の出力が無い］

- 発生箇所：hx4s-vite の `resolveId`
- 発生条件：`ssrLink: "server"` で、`bbs` の出力に `island-*.js` が無い
- エラー型・例外：モジュール名と探した場所を含む `Error`
- 処理継続・中断：ビルドを中断する。client の出力へはフォールバックしない（二重同梱に気づけなくなるため）
- 利用者への通知：Vite のエラー
- データ・システム状態への影響：なし
- 復旧方法：`hx4sLinkClientInServer` と依存の設定を直す

［Scala.js 出力の循環］

- 発生箇所：hx4s-vite
- 発生条件：Scala.js の出力どうしの import が循環する
- エラー型・例外：循環するモジュール名を含む `Error`
- 処理継続・中断：ビルドを中断する（放置すると、起動時に未初期化の値を参照して `TypeError` になる）
- 利用者への通知：Vite のエラー
- データ・システム状態への影響：なし
- 復旧方法：`ssrLink: "client"` と別リンクに戻し、分割の設定を見直す

# 6. 非機能要件

性能・スケーラビリティ：試作では `dist/index.js` が 1,768 kB（gzip 468 kB）。#146 だけの場合より 397 kB（gzip 107 kB）小さい。Worker の起動時間への効果は未計測。

可用性・信頼性：循環と island の欠落は、デプロイ前にビルドで止める。

セキュリティ：ブラウザ用のリンクは `bbsClient` だけを入力にするので、サーバーコードが混ざる経路は増えない。`tests/client-bundle.test.js` で引き続き確かめる。

保守性・拡張性：island の変更では `bbs` のコンパイルは起きないが、本番リンクはやり直しになる。

互換性：hx4s の既定値は現行と同じ動作にする。公開 URL、HTML、Monazilla の応答は変えない。

アクセシビリティ：該当なし（画面を変更しない）。

運用・監視：該当なし（デプロイ手順と監視は変わらない）。

リソース・コスト：Worker のビルドで sbt の起動が 1 回減る。

# 7. その他

7.1 テスト観点

- hx4s（scripted）：3.5 の表の全行。`:= true` のとき、本番リンクに island のモジュールが出ること。server の main から client を参照するとコンパイルに失敗すること。
- hx4s（Node）：`ssrLink` の既定値で今と同じ解決をすること。`"server"` で client の sbt を起動しないこと、island の欠落と循環で失敗すること、循環が無ければ成功すること。
- hx4s（`examples/minimal`）：既定の構成のまま、ビルドと E2E が通ること。
- 3ch（`tests/worker-bundle.test.js`）：Scala のランタイムが 1 組だけであること。統合前の成果物で失敗することも確かめる。
- 3ch（既存）：`sbt test`、`npm test`、`npm run v6:typecheck`、開発サーバーの起動確認。

7.2 設計上の判断

［island をリンクに渡す方法］

- 採用案：runtime スコープの依存と、本番リンクの classpath の切り替え
- 代替案：(1) compile スコープで依存する (2) `bbsClient` の IR を直接 `scalaJSIR` に足す
- 採用理由：(1) は `bbs` から island の実装を import できてしまう。(2) は共通ライブラリの IR が重複し、除去の処理が要る。採用案は sbt の依存解決に任せられ、試作で動作も確かめた。

［テスト用リンクを統合しない］

- 採用案：`bbs` のテストは `bbsClient` の出力を読み続ける
- 代替案：テスト用リンクに入った island を読む
- 採用理由：試作では、テスト用リンクの共有モジュールが island を import し、island がその共有モジュールを import する循環ができ、起動時に落ちた。`bbs/test` は採用案で 1,018 件成功した。本番の成果物は workerd 統合テスト（23 件成功）で確かめる。

［設定を明示させる］

- 採用案：sbt と Vite の両方で明示的に選ぶ
- 代替案：依存の有無から自動で切り替える
- 採用理由：誤って足した依存で構成が変わるのを防ぐ。片方だけ設定した場合は、5 章のエラーか、従来どおりの解決になる。

7.3 未決事項・確認事項

- Q1：AGENTS.md の規則を変えてよいか
  - 選択肢：(a) runtime スコープの `bbs` → `bbsClient` だけを許す (b) 相互依存の禁止を保ち、#149 を見送る
  - 推奨：(a)。ブラウザへの混入を防ぐ `bbsClient` → `bbs` の禁止と、実装を import できない境界はどちらも残る。
- Q2：hx4s の設定名は `hx4sLinkClientInServer`・`ssrLink` でよいか
  - 選択肢：(a) この名前 (b) 別の名前
  - 推奨：(a)。何をどこにリンクするかが名前から分かる。
- Q3：hx4s の `examples/minimal` も統合リンクに切り替えるか
  - 選択肢：(a) 既定のまま残し、統合リンクは scripted と Node のテストで確かめる (b) 切り替える
  - 推奨：(a)。既定の構成の E2E を残せる。

7.4 特記事項

- 試作は 3ch の 2c33c0f と hx4s の 61dfd73 で行い、`hx4sCheckDependencies` を無効にした。3.5 の検査と hx4s-vite の変更は、まだ実装も検証もしていない。
- Test は Runtime を継承するため、`bbs` のテストコードからは `bbsClient` の実装が見える。main の境界には影響しない。
- テスト用リンクで循環ができる理由（Scala.js のモジュール分割の詳細）は特定していない。本番リンクの循環は 0 件だったが、将来も起きない保証は無いため、3.4 の検査を入れる。
- 実装の順序は、hx4s のマージ、3ch の `hx4s.lock` 更新、3ch の切り替えとする。

# 8. 詳細設計レビュー

- [ ] 機能要件・外部設計と整合している。
- [ ] 既存実装・影響範囲を把握している。
- [ ] データの取得元・更新先が明確である。
- [ ] 関数の責務・型・インターフェースが適切である。
- [ ] 関数の組み合わせによって仕様を実現できる。
- [ ] UI・画面項目・操作が明確である。
- [ ] 業務ルール・異常系に漏れがない。
- [ ] データ整合性・非機能要件を考慮している。
- [ ] 必要なテスト観点が定義されている。
- [ ] AIによる意図しない仕様追加・変更がない。
- [ ] 設計者が設計判断とその理由を説明できる。

レビュー指摘・対応記録

（未レビュー）
