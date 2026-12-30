詳細設計書：Worker のサーバーと island の統合リンク

- 設計者：Claude
- 関連Issue：#149、#59（調査元）、#146（react-dom/server の重複解消。別対応）、MontereyLangit/hx4s#28（hx4s 側の実装）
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
  - 通常の Scala のコード（`@JSExportTopLevel val` など）を書いても壊れない構造であること。サイズの削減より優先し、満たせなければ別リンクを維持する。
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
- 再利用する処理：island の定義（`bbsClient` の `Main.scala`）、HonoX の境界を作る `hx4s.react.Island`、ブラウザ用のビルド。
- 変更する処理：`IslandComponents` の参照方法、依存検査、本番リンクの classpath、Worker のビルドでの client リンク。
- 既存機能への影響：ブラウザ用のビルド（`--mode client`）は変えない。`bbs` のテストは、別にリンクした client を読まなくなる。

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
| `Hx4sPlugin` | 統合リンクの設定、`IslandComponents` を専用の configuration でコンパイルして server に渡すこと、本番リンクの classpath の切り替え | sbt、`DependencyCheck`、hx4s-codegen |
| hx4s-codegen | island の定義を直接参照する `IslandComponents` の生成 | scalameta |
| `DependencyCheck` | 許可しない依存の検出 | sbt の依存グラフ |
| hx4s-vite | client リンクの省略 | Vite、`@scala-js/vite-plugin-scalajs` |
| 3ch `build.sbt`・`vite.config.ts` | 統合リンクを選ぶ | hx4s |

3.2 データ型

sbt-hx4s の設定（`autoImport`）：

```scala
/** Links the client into the server's Compile output, defaulting to `false`. `IslandComponents` then refers to the islands from Scala instead of importing a separately linked client. */
val hx4sLinkClientInServer = settingKey[Boolean]("Links hx4sClientProject into this project's Compile link output. Needs dependsOn(client % \"runtime->compile\"). Defaults to false")
```

hx4s-vite の設定（`Hx4sClientOptions`）：

```ts
/** Link output from which SSR reads the islands. "server" needs hx4sLinkClientInServer := true in sbt. Defaults to "client" */
ssrLink?: "client" | "server";
```

3.3 インターフェース

```scala
private[sbt] object DependencyCheck {

  /**
    * Reports forbidden dependencies between the client and the servers.
    *
    * @param linkClientInServer when true, requires a direct dependency from the server to the client and rejects only compile-visible paths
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

hx4s-codegen が生成する `IslandComponents`（統合リンクのとき）：

```scala
private object IslandComponentsCache {
  lazy val component0 = (_root_.io._3ch.bbsclient.SiteHeaderEntry.siteHeader(): _root_.hx4s.react.IslandExport[SiteHeaderProps])
    .asInstanceOf[React.ComponentType[SiteHeaderProps]]
}

object IslandComponents {
  def `SiteHeaderJs`(props: SiteHeaderProps): VdomElement =
    _root_.hx4s.react.Island(IslandComponentsCache.component0, props, "/app/islands/site-header.tsx")
}
```

3.4 関数の組み合わせ

依存の形：

```mermaid
flowchart LR
    H["Handler（bbs）"] --> A["IslandComponents の型付きメソッド"]
    subgraph W["configuration hx4s-islands（生成コード）"]
      A --> G["island の定義への参照"]
    end
    G -->|"Scala から直接参照"| C["bbsClient の island"]
    B["ブラウザ用リンク（bbsClient だけ）"] -->|"@JSExportTopLevel"| C
```

- `IslandComponents` は configuration `hx4s-islands` でコンパイルする。client が見えるのはこのコンパイルだけで、`bbs` のコンパイル時の classpath にはできたクラスだけを加える。
- 本番リンクは `Compile / fullClasspath` を `Runtime / fullClasspath` に差し替え、`bbsClient` を含める。`Compile / compile` は `dependencyClasspath` を見るので、island の実装は `bbs` から見えないままになる。
- HonoX の境界（`component-name` と props の埋め込み）は `hx4s.react.Island` の引数だけで決まるので、JavaScript のモジュールを経由しなくても変わらない。

3ch `build.sbt`：

```scala
lazy val bbs = project
  .in(file("ch3"))
  .enablePlugins(ScalaJSPlugin, Hx4sPlugin)
  .dependsOn(commonJS % "compile->compile;test->test", bbsClient % "runtime->compile")
  .settings(
    hx4sClientProject := bbsClient,
    hx4sLinkClientInServer := true
    // Test / jsEnv から bbsClient のリンクと HX4S_CLIENT_JS_DIR を外す。ほかは現行と同じ
  )
```

3ch `vite.config.ts`：

```ts
client: { projectID: "bbsClient", ssrLink: "server" },
```

Worker のビルドの流れ：

1. hx4s-vite が `bbs/fullLinkJSOutput` を実行する。`bbsClient` のリンクは実行しない。
2. `scalajs:server.js` を `bbs` の出力から読む。`IslandComponents` は `scalajs:island-*.js` を import しない。
3. 今と同じく `dist/index.js` に 1 つにまとめる。

3.5 業務ロジック

依存検査の判定：

| 経路 | 設定なし（既定） | `hx4sLinkClientInServer := true` |
| --- | --- | --- |
| client → server（compile・runtime） | 拒否 | 拒否 |
| server → client（compile で見える） | 拒否 | 拒否 |
| server → client（runtime だけの直接の依存） | 拒否 | 許可 |
| server → client の直接の依存が無い、または test だけ | 許可 | 拒否（island がリンクされないため） |

「compile で見える」は、経路のすべての辺が `compile` または空のスコープであることを指す。
直接の依存を求めるのは、`dependsOn(other)` が `other` の compile だけを取り込み、runtime だけの依存は推移しないためである（scripted テストで確認）。

統合リンクでは、island はパッケージか object の中の `val`、または `IslandExport` を返す引数なしの `def` に限る。3ch の 13 個の island はすべて後者である。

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

［直接参照できない island の宣言］

- 発生箇所：hx4s-codegen
- 発生条件：統合リンクで、props を引数に取る描画関数などに `@islands` を付けた
- エラー型・例外：ファイルと行番号を含む codegen のエラー
- 処理継続・中断：生成とビルドを中断する
- 利用者への通知：sbt のエラー
- データ・システム状態への影響：なし
- 復旧方法：`val` か、`IslandExport` を返す引数なしの `def` にする

［Vite だけ統合リンクにした］

- 発生箇所：hx4s-vite の `resolveId`
- 発生条件：`ssrLink: "server"` なのに `hx4sLinkClientInServer` が `false`
- エラー型・例外：モジュール名と探した場所を含む `Error`
- 処理継続・中断：ビルドを中断する
- 利用者への通知：Vite のエラー
- データ・システム状態への影響：なし
- 復旧方法：`hx4sLinkClientInServer` と依存の設定を直す

# 6. 非機能要件

性能・スケーラビリティ：試作では `dist/index.js` が 1,768 kB（gzip 469 kB）。#146 だけの場合より 397 kB（gzip 107 kB）小さい。Worker の起動時間への効果は未計測。

可用性・信頼性：Scala.js のリンカーが依存の全体を把握するので、island を経由した import の循環ができない。設定の誤りはビルドで止める。

セキュリティ：ブラウザ用のリンクは `bbsClient` だけを入力にするので、サーバーコードが混ざる経路は増えない。`tests/client-bundle.test.js` で引き続き確かめる。

保守性・拡張性：island の変更では `bbs` のコンパイルは起きないが、本番リンクはやり直しになる。

互換性：hx4s の既定値は現行と同じ動作にする。公開 URL、HTML、Monazilla の応答は変えない。

アクセシビリティ：該当なし（画面を変更しない）。

運用・監視：該当なし（デプロイ手順と監視は変わらない）。

リソース・コスト：Worker のビルドで sbt の起動が 1 回減る。

# 7. その他

7.1 テスト観点

- hx4s（scripted）：3.5 の表の全行。`:= true` のとき、`IslandComponents` を通じて client の island が動くこと、server の main から client を参照するとコンパイルに失敗すること。
- hx4s（codegen）：直接参照の生成、参照できない宣言の拒否。
- hx4s（Node）：`ssrLink: "server"` で client の sbt を起動しないこと、既定の解決が変わらないこと。
- hx4s（`examples/minimal`）：統合リンクで、SSR・hydration・ブラウザの E2E が通ること、Scala のランタイムが 1 組だけであること。
- 3ch（`tests/worker-bundle.test.js`）：Scala のランタイムが 1 組だけであること。統合前の成果物で失敗することも確かめる。
- 3ch（既存）：`sbt test`、`npm test`、`npm run v6:typecheck`、開発サーバーの起動確認。

7.2 設計上の判断

［island をリンクに渡す方法］

- 採用案：runtime スコープの依存と、本番リンクの classpath の切り替え
- 代替案：(1) compile スコープで依存する (2) `bbsClient` の IR を直接 `scalaJSIR` に足す
- 採用理由：(1) は `bbs` から island の実装を import できてしまう。(2) は共通ライブラリの IR が重複し、除去の処理が要る。採用案は sbt の依存解決に任せられ、試作で動作も確かめた。

［SSR で island を JavaScript のモジュール経由で呼ばない］

- 検討事項：リンクだけを統合し、`IslandComponents` の `@JSImport("scalajs:island-*.js")` を残した最初の試作は、テスト用リンクで起動時に `TypeError: (intermediate value).initClass is not a function` で落ちた。
- 原因：Scala.js のリンカー（1.22.0 の `ModuleSplitter.publicModuleDependencies`）は、静的初期化子を持つすべてのクラスを、すべての公開モジュールから読み込ませる。munit のスイート（`@EnableReflectiveInstantiation`）と `@JSExportTopLevel val` が静的初期化子を持つ。そこから `IslandComponents` に届くと、island のモジュールも `IslandComponents` を含む共有モジュールを読み込み、共有モジュールは仮想モジュール経由で island を import するので循環する。リンカーは仮想モジュールの指す先を知らないので避けられない。
- 本番での再現：本番コードに `@JSExportTopLevel val` を 1 つ足すと、本番リンクも同じように起動時に落ちた。`def` では落ちなかった。
- 採用案：`IslandComponents` が island の定義を Scala から直接参照する
- 代替案：(1) 仮想モジュールを残し、循環をビルドで検出する (2) 別リンクを維持する (3) client が起動時に実装を登録する (4) `IslandComponents` 用の sbt プロジェクトを利用側に置く
- 採用理由：(1) は普通の Scala のコードでビルドが壊れるままになる。(2) は採用案で条件を満たせたので不要になった。(3) は初期化のあとでしか使えない。(4) は仕組みは同じだが、利用側の宣言が増える。
- 確認：採用案では、上の 2 通りとも循環が 0 件になった。`val` の初期化中に island を描画するコードを足した本番リンクも、workerd の結合テスト 23 件と `bbs/test` 1,018 件に通った。

［設定を明示させる］

- 採用案：sbt と Vite の両方で明示的に選ぶ
- 代替案：依存の有無から自動で切り替える
- 採用理由：誤って足した依存で構成が変わるのを防ぐ。Vite だけの設定は 5 章のエラーになり、sbt だけの設定は client を余分にリンクするだけで動く。

［推奨と既定］

- 採用案：hx4s では統合リンクを推奨構成とし、`examples/minimal` も切り替える。既定は別リンクのままにする
- 代替案：既定も統合リンクにする
- 採用理由：既存の利用者には runtime の依存が無く、既定を変えるとビルドが失敗する。
- ブラウザ用のリンクは、どの構成でも `bbsClient` だけを入力にする。

7.3 未決事項・確認事項

- Q1（決定）：AGENTS.md の規則は、runtime スコープの `bbs` → `bbsClient` だけを許す形に変える。`bbsClient` → `bbs` の禁止と、実装を import できない境界は残す。
- Q2（決定）：hx4s の設定名は `hx4sLinkClientInServer`・`ssrLink` とする。
- Q3（決定）：`examples/minimal` は統合リンクに切り替える。既定の構成は、`tests/islands-bridge.test.js` と scripted テストで確かめる。

7.4 特記事項

- 3ch は、MontereyLangit/hx4s#28 のマージ後の commit（1abd29d）で切り替えた。#146 を含まない `dist/index.js` は 2,263 kB から 1,866 kB になった。
- Test は Runtime を継承するため、`bbs` のテストコードからは `bbsClient` の実装が見える。main の境界には影響しない。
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

- 指摘（リポジトリの所有者）：統合リンクなら、同じリンク内の Scala を JavaScript のモジュール境界経由で呼ぶ必要は無い。接続コードから直接参照すべき。
  - 対応：3.4 と 7.2 を直接参照に変え、循環が消えることを確かめた。
- 指摘（リポジトリの所有者）：サイズの削減より、通常の Scala のコードを書いても壊れない構造を優先する。解決できなければ別リンクを維持する。
  - 対応：1.1 の制約に加えた。循環をビルドで検出するだけの案は採らない。
