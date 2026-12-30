// v6s: Scala 3 / Scala.js x HonoX バックエンド（docs/移植方針_step3_ScalaJS.md）。
// 参照実装 C:/project/3ch/ch3s-migration の build.sbt をそのまま踏襲する
// （ch3-common: crossProject 純粋 / ch3: JS-only Workers本体 / ch3-client: JS-only islands /
//   codegen: JVM-only ファイルI/O）。BBSロジックはbbs、純粋な暗号・文字コード処理はcommon。
// bg（バックグラウンドサービス、http4s/tapir）は step 5 のスコープなのでこの骨格には含めない。

import org.scalajs.jsenv.nodejs.NodeJSEnv

val scala3Version = "3.3.8" // Scala 3 LTS
val munitVersion = "1.0.0"

ThisBuild / scalaVersion := scala3Version
ThisBuild / organization := "io._3ch"
ThisBuild / version := "1.2.1"
ThisBuild / licenses := Seq("AGPL-3.0-only" -> url("https://www.gnu.org/licenses/agpl-3.0.txt"))

// AGPL-3.0 第13条: 稼働インスタンスの利用者へ、そのインスタンスに対応するソースの場所を示すための情報。
// SOURCE_REPOSITORY_URL（既定は本家）と SOURCE_VERSION（コミット SHA。省略時は git の HEAD）をビルド時の環境変数で指定する。
// 戻り値は (リポジトリ URL, コミット SHA または空文字列, 未コミットの変更の有無)
def sourceCodeInfo(baseDir: File): (String, String, Boolean) = {
  def git(args: String*): Option[String] =
    scala.util.Try(scala.sys.process.Process("git" +: args, baseDir).!!(scala.sys.process.ProcessLogger(_ => ())).trim).toOption
  val repositoryUrl = sys.env.getOrElse("SOURCE_REPOSITORY_URL", "https://github.com/MontereyLangit/3ch").trim
  require(
    """https?://[^\s"\\$]+""".r.pattern.matcher(repositoryUrl).matches(),
    s"SOURCE_REPOSITORY_URL must be an http(s) URL: $repositoryUrl"
  )
  sys.env.get("SOURCE_VERSION").map(_.trim).filter(_.nonEmpty) match {
    case Some(version) =>
      require("[0-9a-f]{7,40}".r.pattern.matcher(version).matches(), s"SOURCE_VERSION must be a lowercase hex commit SHA: $version")
      (repositoryUrl, version, false)
    case None =>
      val head = git("rev-parse", "HEAD").filter("[0-9a-f]{40}".r.pattern.matcher(_).matches()).getOrElse("")
      val modified = head.nonEmpty && git("status", "--porcelain").exists(_.nonEmpty)
      (repositoryUrl, head, modified)
  }
}

val wartsForTest: Seq[wartremover.Wart] = Seq(
  Wart.ArrayEquals,
  Wart.EitherProjectionPartial,
  Wart.RedundantAsInstanceOf,
  Wart.RedundantConversions,
  Wart.Return,
  Wart.ScalaApp,
  Wart.StringPlusAny,
  Wart.ThreadSleep,
  Wart.TripleQuestionMark,
  Wart.TryPartial
)

val wartsForMain: Seq[wartremover.Wart] = wartsForTest ++ Seq(
  Wart.AnyVal,
  Wart.CaseClassPrivateApply,
  Wart.Enumeration,
  Wart.ExplicitImplicitTypes,
  Wart.FinalCaseClass,
  Wart.GetGetOrElse,
  Wart.ImplicitConversion,
  Wart.IsInstanceOf,
  Wart.IterableOps,
  Wart.JavaConversions,
  Wart.JavaSerializable,
  Wart.LeakingSealed,
  Wart.ListAppend,
  Wart.ListUnapply,
  Wart.Option2Iterable,
  Wart.OptionPartial,
  Wart.Product,
  Wart.ReverseFind,
  Wart.ReverseIterator,
  Wart.ReverseTakeReverse,
  Wart.SeqUpdated,
  Wart.Serializable,
  Wart.SizeIs,
  Wart.SizeToLength,
  Wart.SortFilter,
  Wart.SortedMaxMin
)

lazy val commonSettings = Seq(
  scalacOptions ++= Seq("-deprecation", "-feature", "-unchecked"),
  // 規則の選び方は docs/development.md。JS 連携で避けられない AsInstanceOf・Null・Var・Any などは入れていない
  Compile / compile / wartremoverErrors := wartsForMain,
  Test / compile / wartremoverErrors := wartsForTest,
  wartremoverExcluded += (Compile / sourceManaged).value,
  libraryDependencies += "org.scalameta" %%% "munit" % munitVersion % Test,
  testFrameworks += new TestFramework("munit.Framework")
)

// --- common: cross project (JVM + Scala.js) ---
// 純粋関数のみ（I/O禁止）。公開パスの互換パターンと、island の props の形（JS 側。hx4s-core の JsShape で検証）をここに置く。
lazy val common = crossProject(JSPlatform, JVMPlatform)
  .crossType(CrossType.Pure)
  .in(file("ch3-common"))
  .settings(commonSettings)
  .jvmSettings(
    Compile / unmanagedSourceDirectories += baseDirectory.value / ".." / "src" / "main" / "scala-jvm",
    // golden入出力表 (tests/golden/*.json) を読むテスト専用のJVM実装 (java.io を使う。
    // 本番コードはch3-common/src/main配下だけなので「pure/no I/O」方針には反しない)。
    // CrossType.Pure は src/{main,test}/scala を共有するため、プラットフォーム別の
    // 追加ソースディレクトリはここで明示的に足す。
    Test / unmanagedSourceDirectories += baseDirectory.value / ".." / "src" / "test" / "scala-jvm"
  )
  .jsSettings(
    Compile / unmanagedSourceDirectories += baseDirectory.value / ".." / "src" / "main" / "scala-js",
    libraryDependencies += "io.github.montereylangit" %%% "hx4s-core" % hx4sVersion,
    scalaJSUseMainModuleInitializer := false,
    scalaJSLinkerConfig ~= { _.withModuleKind(ModuleKind.ESModule) },
    // golden入出力表を読むテスト専用のJS実装 (Node の fs を使う。sbt-scalajsのテストは
    // 既定でNodeJSEnv上で実行されるため利用できる)。
    Test / unmanagedSourceDirectories += baseDirectory.value / ".." / "src" / "test" / "scala-js"
  )

lazy val commonJVM = common.jvm
lazy val commonJS = common.js

// DO の公開メソッドから RPC スタブを生成する（docs/durable-object-stubs.md）。bbs の sourceGenerators から呼ぶ。
// 生成器は JVM の codegen にあり、bbs のソースだけを入力に取るのでタスクグラフは循環しない。
val durableObjectStubsFile = settingKey[File]("生成する RPC スタブ（src_managed 配下）")
val generateDurableObjectStubs = taskKey[Seq[File]]("DO の公開メソッドから RPC スタブを生成する")

lazy val generateDurableObjectStubsTask: Def.Initialize[Task[Seq[File]]] = Def.taskDyn {
  val durableDir = (Compile / scalaSource).value / "io" / "_3ch" / "bbs" / "do"
  val output = (Compile / durableObjectStubsFile).value
  // spaceDelimitedが解釈する引用符とWindowsパスのバックスラッシュをエスケープする
  def quotedPath(path: File): String = "\"" + path.getAbsolutePath.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
  val arguments = s" io._3ch.codegen.GenerateDurableObjectStubsMain ${quotedPath(durableDir)} ${quotedPath(output)}"
  Def.task {
    (codegen / Compile / runMain).toTask(arguments).value
    Seq((Compile / durableObjectStubsFile).value)
  }
}

// --- bbs: Scala.js — Durable Object と、HonoXから呼ばれるサーバ側ロジック（Workersバンドル専用） ---
lazy val bbs = project
  .in(file("ch3"))
  .enablePlugins(ScalaJSPlugin, Hx4sPlugin)
  // "test->test" も繋いでおく: bbs の golden テスト（WebHashSuite 等）が、common 側で
  // 自己完結して用意した golden JSON パーサ/ローダ (io._3ch.common.golden.{Json, GoldenFile})
  // をテストだけ再利用できるようにするため
  .dependsOn(commonJS % "compile->compile;test->test")
  .settings(commonSettings)
  .settings(
    Compile / sourceGenerators += Def.task {
      val output = (Compile / sourceManaged).value / "io" / "_3ch" / "bbs" / "BuildInfo.scala"
      val updatedDate = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Tokyo")).toString
      val (sourceUrl, sourceVersion, sourceModified) = sourceCodeInfo((ThisBuild / baseDirectory).value)
      IO.write(
        output,
        s"""package io._3ch.bbs
                         |object BuildInfo {
                         |  val version = "${version.value}"
                         |  val updatedDate = "$updatedDate"
                         |  val sourceRepositoryUrl = "$sourceUrl"
                         |  val sourceVersion = "$sourceVersion"
                         |  val sourceModified = $sourceModified
                         |}
                         |""".stripMargin
      )
      Seq(output)
    }.taskValue,
    scalaJSUseMainModuleInitializer := false,
    libraryDependencies ++= Seq(
      "org.typelevel" %%% "cats-core" % "2.13.0",
      "com.github.japgolly.scalajs-react" %%% "core" % "4.0.0",
      "io.github.montereylangit" %%% "hx4s-react" % hx4sVersion
    ),
    // ブラウザへサーバ処理を混入させないため、bbsClient とは別にリンクする
    scalaJSLinkerConfig ~= { _.withModuleKind(ModuleKind.ESModule) },
    // DO の公開メソッドから RPC スタブ（BoardDoStub 等）を生成する（上記 generateDurableObjectStubsTask）
    Compile / durableObjectStubsFile :=
      (Compile / sourceManaged).value / "io" / "_3ch" / "bbs" / "external" / "cloudflare" / "DurableObjectStubs.scala",
    Compile / generateDurableObjectStubs := generateDurableObjectStubsTask.value,
    Compile / sourceGenerators += (Compile / generateDurableObjectStubs).taskValue,
    // @route / @islands から app/routes・app/islands（hx4sGenerate）と SSR 用の IslandComponents（sourceGenerators）を生成する（docs/codegen.md）
    hx4sClientProject := bbsClient,
    hx4sServerSources := {
      val handlers = (Compile / scalaSource).value / "io" / "_3ch" / "bbs" / "handler"
      (handlers ** "*.scala").get
    },
    hx4sClientSources := Seq((bbsClient / Compile / scalaSource).value / "io" / "_3ch" / "bbsclient" / "Main.scala"),
    hx4sIslandComponentsPackage := "io._3ch.bbs.generated",
    hx4sGeneratedMarker := Some("// This file is generated by codegen"),
    hx4sBanner := Seq(
      "// This file is generated by codegen (hx4s, sbt bbs/hx4sGenerate) from @route / @islands.",
      "// Do not edit this file manually. (It will be overwritten every time you run `npm run v6:generate` or `npm run v6:build`.)",
      "// Sources: ch3/src/main/scala/io/_3ch/bbs/handler/**/*.scala and ch3-client/src/main/scala/io/_3ch/bbsclient/Main.scala"
    ),
    // テストは Date / Math.random / caches 等のグローバルを差し替えるが、Scala.js はスレッドごとに別の JS 実行環境で
    // スイートを 1 つずつ動かすので、並列に実行しても差し替えは他のスイートに漏れない（docs/v6s実装メモ.md 4 章）
    Test / parallelExecution := true,
    // 参照実装からの既知の地雷: `@JSImport("cloudflare:workers", "DurableObject")` を extends した
    // クラスが常にexportされるため、Testのリンク成果物にも巻き込まれる。素の NodeJSEnv では
    // cloudflare: スキームを解決できず Test 全体が起動できないため、Node の Module customization
    // hooks（--import で module.register）で cloudflare:workers の解決だけをスタブへ差し替える。
    // island が import する scalajs:island-*.js と HonoX 内の hono/jsx は hx4s-vite/node-loader が解決する
    // （HX4S_CLIENT_JS_DIR に bbsClient のリンク成果物を渡す）。リンクはテスト実行・Test/fastLinkJS の前に行う
    Test / jsEnv := {
      val clientDir = (bbsClient / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      (bbsClient / Compile / fastLinkJS).value
      new NodeJSEnv(
        NodeJSEnv.Config()
          .withArgs(
            List(
              "--import",
              (baseDirectory.value / "test-stubs" / "register.mjs").toURI.toString
            )
          )
          .withEnv(Map("HX4S_CLIENT_JS_DIR" -> clientDir.getAbsolutePath))
      )
    },
    Test / fastLinkJS := (Test / fastLinkJS).dependsOn(bbsClient / Compile / fastLinkJS).value
  )

// --- ch3-client: Scala.js — ブラウザへ配る island コンポーネント（ブラウザ側ロジックは TS でなくここに置くこと） ---
lazy val bbsClient = project
  .in(file("ch3-client"))
  .enablePlugins(ScalaJSPlugin)
  .dependsOn(commonJS)
  .settings(commonSettings)
  .settings(
    scalaJSUseMainModuleInitializer := false,
    libraryDependencies ++= Seq(
      "com.github.japgolly.scalajs-react" %%% "core" % "4.0.0",
      "io.github.montereylangit" %%% "hx4s-react" % hx4sVersion
    ),
    scalaJSLinkerConfig ~= {
      _.withModuleKind(ModuleKind.ESModule)
        .withModuleSplitStyle(org.scalajs.linker.interface.ModuleSplitStyle.SmallModulesFor(List("io._3ch.bbsclient")))
    }
  )

// --- codegen: JVM — DO の Scala 宣言から TS 型と Scala RPC スタブを生成（@route / @islands の配線は hx4s） ---
lazy val codegen = project
  .in(file("codegen"))
  .settings(commonSettings)
  .settings(
    libraryDependencies += ("org.scalameta" %% "scalameta" % "4.17.4").cross(CrossVersion.for3Use2_13),
    // `sbt codegen/run`（npm run v6:generate）は DO の TS 型の生成。DO スタブは bbs の sourceGenerators から runMain で呼ぶ
    Compile / mainClass := Some("io._3ch.codegen.GenerateDurableObjectTypesMain")
  )

// 3ch の設定で route / island を target/generated-app-check にもう一度生成する。tests/generated-app.test.js が app/ の生成物（Git 管理外）と比べ、再現性を確かめる。
// set でこのセッションの出力先を変えるので、同じ sbt の実行ではこの後にコマンドを続けない（npm の pretest の最後で呼ぶ）
addCommandAlias(
  "generatedAppCheck",
  "; set bbs / hx4sRouteDir := (ThisBuild / baseDirectory).value / \"target\" / \"generated-app-check\" / \"routes\"" +
    "; set bbs / hx4sIslandDir := (ThisBuild / baseDirectory).value / \"target\" / \"generated-app-check\" / \"islands\"" +
    "; bbs / hx4sGenerate"
)

lazy val root = project
  .in(file("."))
  .aggregate(commonJVM, commonJS, bbs, bbsClient, codegen)
  .settings(
    name := "3ch",
    publish / skip := true
  )
