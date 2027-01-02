package io._3ch.ch3.`do`

import io._3ch.ch3.external.cloudflare.*
import scala.scalajs.js
import scala.scalajs.js.annotation.JSImport
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.JSConverters.*
import scala.concurrent.Future

/**
  * node:sqlite による D1 / DO の SQLite ストレージのテストダブルと、リポジトリ内のファイルの読み込み
  */
object SqliteTestKit {

  @js.native
  trait DatabaseSync extends js.Object {
    def exec(sql: String): Unit = js.native
    def prepare(sql: String): StatementSync = js.native
  }

  @js.native
  trait StatementSync extends js.Object {
    def all(values: js.Any*): js.Array[js.Dictionary[js.Any]] = js.native
  }

  @js.native
  @JSImport("node:fs", JSImport.Namespace)
  private object NodeFs extends js.Object {
    def readFileSync(path: String, encoding: String): String = js.native
    def existsSync(path: String): Boolean = js.native
    def readdirSync(path: String): js.Array[String] = js.native
  }

  /**
    * リポジトリのルート
    *
    * `docs/bd/DDL.sql` を持つディレクトリを上へ辿って探す
    */
  private val root: String = Iterator.iterate(".")(dir => s"$dir/..").take(8).find(dir => NodeFs.existsSync(s"$dir/docs/bd/DDL.sql"))
    .getOrElse(throw new IllegalStateException("docs/bd/DDL.sql が見つからない"))

  /**
    * docs/bd/DDL.sql の節
    *
    * 見出しから本文を引く
    */
  lazy val ddlSections: Map[String, String] =
    NodeFs.readFileSync(s"$root/docs/bd/DDL.sql", "utf8").split("""/\* =+\n \* """).toVector.drop(1).map { section =>
      val Array(title, rest) = section.split("\n", 2): @unchecked
      title -> rest.drop(rest.indexOf("*/") + 2)
    }.toMap

  /**
    * migrations/<name>/ の SQL を適用順に読みます
    *
    * @param name データベース名
    * @return ファイルごとの SQL
    */
  def migrations(name: String): Vector[String] =
    NodeFs.readdirSync(s"$root/migrations/$name").toVector.sorted.map(file => NodeFs.readFileSync(s"$root/migrations/$name/$file", "utf8"))

  def open(statements: Seq[String] = Nil): DatabaseSync = {
    // node:sqlite は読み込むと警告を出す。テスト用のバンドルを読むだけの Node 側のテストに影響しないように、使うときに読む
    val sqlite = js.Dynamic.global.process.getBuiltinModule("node:sqlite")
    val db = js.Dynamic.newInstance(sqlite.DatabaseSync)(":memory:").asInstanceOf[DatabaseSync]
    statements.foreach(db.exec)
    db
  }

  /**
    * 作成された表とインデックスの定義を返します
    *
    * 空白の違いを無視できるように、連続する空白は1つにまとめ、閉じ括弧とカンマの前の空白は除く
    *
    * @param db データベース
    * @return 名前と定義の組
    */
  def schemaOf(db: DatabaseSync): Vector[(String, String)] =
    db.prepare(
      "SELECT name, sql FROM sqlite_schema WHERE sql IS NOT NULL AND name NOT LIKE '\\_%' ESCAPE '\\' AND name NOT LIKE 'sqlite_%' ORDER BY name"
    )
      .all().toVector.map(row => (row("name").toString, row("sql").toString.replaceAll("\\s+", " ").replaceAll(" ([),])", "$1")))

  private def failing[A](body: => A): js.Promise[A] = Future(body).toJSPromise

  /**
    * 可変長の引数を受け取る JavaScript の関数にします
    *
    * @param body 引数の並びを受け取る処理
    * @return JavaScript の関数
    */
  private def variadic(body: Seq[js.Any] => js.Any): js.Any =
    new js.Function("body", "return (...values) => body(values)").call(
      null,
      ((values: js.Array[js.Any]) => body(values.toSeq)): js.Function1[js.Array[js.Any], js.Any]
    )

  /**
    * D1 のテストダブルを作ります
    *
    * @param db 読み書きするデータベース
    * @return D1 のテストダブル
    */
  def d1(db: DatabaseSync): D1Database = {
    def result(sql: String, values: Seq[js.Any]): js.Any = {
      val before = db.prepare("SELECT total_changes() AS n").all()(0)("n").asInstanceOf[Int]
      // D1 は BLOB を数値の配列で返す
      val rows = db.prepare(sql).all(values*).map(_.map { case (name, value) =>
        name ->
          ((value: Any) match {
            case bytes: js.typedarray.Uint8Array => bytes.map(_.toInt).toJSArray
            case _                               => value
          })
      }.toJSDictionary)
      val after = db.prepare("SELECT total_changes() AS n").all()(0)("n").asInstanceOf[Int]
      js.Dynamic.literal(results = rows, meta = js.Dynamic.literal(changes = after - before))
    }
    def statement(sql: String, values: Seq[js.Any]): js.Dynamic = js.Dynamic.literal(
      run = (() => result(sql, values)): js.Function0[js.Any],
      all = (() => failing(result(sql, values))): js.Function0[js.Promise[js.Any]]
    )
    js.Dynamic.literal(
      prepare = ((sql: String) => {
        val prepared = statement(sql, Nil)
        prepared.updateDynamic("bind")(variadic(values => statement(sql, values)))
        prepared
      }): js.Function1[String, js.Any],
      batch = ((statements: js.Array[js.Dynamic]) =>
        failing {
          db.exec("BEGIN")
          try {
            val results = statements.map(_.run())
            db.exec("COMMIT")
            results
          } catch { case error: Throwable => db.exec("ROLLBACK"); throw error }
        }): js.Function1[js.Array[js.Dynamic], js.Promise[js.Array[js.Dynamic]]]
    ).asInstanceOf[D1Database]
  }

  /**
    * migrations/<name>/ を適用した D1 だけを持つ実行環境を作ります
    *
    * @param name データベース名
    * @return 実行環境
    */
  def databaseEnv(name: String): WorkerEnv = {
    val env = js.Dynamic.literal()
    env.updateDynamic(s"${name.toUpperCase}_DB")(d1(open(migrations(name))))
    env.asInstanceOf[WorkerEnv]
  }

  /**
    * SQLite 形式の DO の状態
    *
    * alarm には設定されたアラームの時刻が入る
    *
    * @param db DO の SQLite ストレージ
    */
  final class SqliteState(val db: DatabaseSync = open()) {
    var alarm: Option[Double] = None

    private val exec = variadic { arguments =>
      val query = arguments.head.toString
      val values = arguments.tail
      // 値が無く SELECT で始まらない SQL は複数の文を含み得るので exec、それ以外は 1 文として実行する
      val rows =
        if (values.isEmpty && !query.trim.startsWith("SELECT")) { db.exec(query); js.Array[js.Dictionary[js.Any]]() }
        else db.prepare(query).all(values*)
      js.Dynamic.literal(toArray = (() => rows): js.Function0[js.Any])
    }

    val state: DurableObjectState = js.Dynamic.literal(
      storage = js.Dynamic.literal(
        sql = js.Dynamic.literal(exec = exec),
        transactionSync = ((body: js.Function0[js.Any]) => {
          db.exec("BEGIN")
          try {
            val result = body()
            db.exec("COMMIT")
            result
          } catch { case error: Throwable => db.exec("ROLLBACK"); throw error }
        }): js.Function1[js.Function0[js.Any], js.Any],
        getAlarm = (() => js.Promise.resolve[js.Any](alarm.fold[js.Any](null)(identity[Double]))): js.Function0[js.Promise[js.Any]],
        setAlarm = ((time: Double) => { alarm = Some(time); js.Promise.resolve[Unit](()) }): js.Function1[Double, js.Promise[Unit]]
      )
    ).asInstanceOf[DurableObjectState]
  }

  /**
    * RPC のスタブを作ります
    *
    * 引数と戻り値を複製し、同期で投げられた例外も Promise の失敗にする
    *
    * @param target 呼び出し先のオブジェクト
    * @return スタブ
    */
  private def rpcStub(target: js.Object): js.Any = new js.Function(
    "target",
    """return new Proxy(target, {
      get: (object, name) => typeof object[name] === 'function'
        ? async (...values) => structuredClone(await object[name](...structuredClone(values)))
        : undefined
    })"""
  ).call(null, target)

  /**
    * DO と、BBS・PHOEBE・LOGGING の D1 を持つ環境
    */
  final class Env {
    val bbs: DatabaseSync = open(migrations("bbs"))
    val phoebe: DatabaseSync = open(migrations("phoebe"))
    val logging: DatabaseSync = open(migrations("logging"))
    private val states = scala.collection.mutable.Map.empty[String, SqliteState]
    private val objects = scala.collection.mutable.Map.empty[String, js.Object]

    /**
      * 名前に対応する DO の状態を返します
      *
      * @param name DO の名前
      * @return DO の状態
      */
    def state(name: String): SqliteState = states.getOrElseUpdate(name, new SqliteState())

    /**
      * DO のインスタンスを捨てます
      *
      * 保存した内容は残る
      *
      * @param name DO の名前
      */
    def evict(name: String): Unit = objects.remove(name)

    private def namespace(create: DurableObjectState => js.Object): js.Any = js.Dynamic.literal(
      idFromName = ((name: String) => name): js.Function1[String, js.Any],
      get = ((name: String) => rpcStub(objects.getOrElseUpdate(name, create(state(name).state)))): js.Function1[String, js.Any]
    )

    val worker: WorkerEnv = {
      val env = js.Dynamic.literal(BBS_DB = d1(bbs), PHOEBE_DB = d1(phoebe), LOGGING_DB = d1(logging))
      env.updateDynamic("THREAD_DO")(namespace(new ThreadV2DurableObject(_, env)))
      env.updateDynamic("BOARD_DO")(namespace(new BoardV2DurableObject(_, env)))
      env.updateDynamic("ACCOUNT_DO")(namespace(new AccountV2DurableObject(_, env)))
      env.asInstanceOf[WorkerEnv]
    }
  }
}
