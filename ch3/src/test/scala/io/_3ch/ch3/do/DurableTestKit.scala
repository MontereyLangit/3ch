package io._3ch.ch3.`do`

import io._3ch.ch3.external.cloudflare.*
import io._3ch.ch3.model.entity.{Board, Post, PosterLog, Thread, ThreadStatus}
import io._3ch.ch3.repository.impl.{BoardRepository, PostRepository, ThreadRepository}
import io._3ch.ch3.service.BoardService
import io._3ch.ch3.common.model.{BbsSettings, BoardId, ThreadKey, ThreadTitle}
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.JSConverters.*
import scala.concurrent.Future
import scala.collection.mutable
import scala.scalajs.js.annotation.JSImport

/** DO / D1 / R2 / KV(CAP) / ASSETS の最小テストダブル */
object DurableTestKit {

  @js.native
  @JSImport("node:fs", JSImport.Namespace)
  private object NodeFs extends js.Object {
    def readFileSync(path: String, encoding: String): String = js.native
    def existsSync(path: String): Boolean = js.native
  }

  @js.native
  @JSImport("node:path", JSImport.Namespace)
  private object NodePath extends js.Object {
    def join(paths: String*): String = js.native
    def resolve(paths: String*): String = js.native
  }

  /** `process.cwd()` から上へ辿って `public/3chiko.html` を持つディレクトリ（リポジトリルート）を探す */
  private def publicDir(): String =
    Iterator
      .iterate(NodePath.resolve("."))(dir => NodePath.resolve(NodePath.join(dir, "..")))
      .take(8)
      .map(NodePath.join(_, "public"))
      .find(candidate => NodeFs.existsSync(NodePath.join(candidate, "3chiko.html")))
      .getOrElse(throw new IllegalStateException("public/3chiko.html が見つからない"))

  /** 1テストケース分の DO/D1/R2/KV(CAP)/ASSETS を束ねる環境。R2 は etag と `onlyIf.etagMatches` を再現する */
  final class Env {
    private val storage = new SqliteTestKit.Env()
    private var postedAt = 1600000000000L
    private val r2 = mutable.Map.empty[String, (String, String)]
    private val capStore = mutable.Map.empty[String, String]
    private var etagCounter = 0
    private var r2GetHook: String => Unit = _ => ()

    private def nextEtag(): String = { etagCounter += 1; s"etag$etagCounter" }

    private def str(v: js.Any): String = js.Dynamic.global.String(v).asInstanceOf[String]

    /** 実R2 の `put(onlyIf)` と同じく etagMatches / etagDoesNotMatch だけを評価し、未知のプロパティ（doesNotExist 等）は無視する。条件不成立は null を返す */
    private def r2Put(key: String, value: js.Any, opts: js.UndefOr[js.Dynamic]): js.Any = {
      val rec = r2.get(key)
      val onlyIf: js.Dynamic = opts.toOption.filter(o => !js.isUndefined(o.onlyIf)).map(_.onlyIf).getOrElse(js.Dynamic.literal())
      val matches: js.Any = onlyIf.etagMatches.asInstanceOf[js.Any]
      val doesNotMatch: js.Any = onlyIf.etagDoesNotMatch.asInstanceOf[js.Any]
      val failMatch = !js.isUndefined(matches) && (rec.isEmpty || rec.get._2 != str(matches))
      val failNotMatch = !js.isUndefined(doesNotMatch) && rec.exists(_._2 == str(doesNotMatch))
      if failMatch || failNotMatch then null.asInstanceOf[js.Any]
      else {
        val etag = nextEtag()
        r2.update(key, (str(value), etag))
        js.Dynamic.literal(uploaded = new js.Date(), etag = etag)
      }
    }

    val worker: WorkerEnv = {
      val e = js.Dynamic.literal(
        ch3www = js.Dynamic.literal(
          get = ((key: String) =>
            js.Promise.resolve[js.Any](r2.get(key) match {
              case Some((text, etag)) =>
                val body =
                  js.Dynamic.literal(text = (() => js.Promise.resolve[js.Any](text)): js.Function0[js.Promise[js.Any]], etag = etag)
                r2GetHook(key)
                body
              case None => null.asInstanceOf[js.Any]
            })): js.Function1[String, js.Promise[js.Any]],
          put = (
              (key: String, value: js.Any, opts: js.UndefOr[js.Dynamic]) => js.Promise.resolve[js.Any](r2Put(key, value, opts))
          ): js.Function3[String, js.Any, js.UndefOr[js.Dynamic], js.Promise[js.Any]]
        ),
        CAP = js.Dynamic.literal(
          get = ((key: String) =>
            js.Promise.resolve[js.Any](capStore.get(key) match {
              case Some(v) => v
              case None    => null.asInstanceOf[js.Any]
            })): js.Function1[String, js.Promise[js.Any]],
          put = (
              (key: String, value: String) => {
                capStore.update(key, value)
                js.Promise.resolve[Unit](())
              }
          ): js.Function2[String, String, js.Promise[Unit]]
        ),
        ASSETS = js.Dynamic.literal(
          fetch = ((req: js.Dynamic) => {
            val pathname = js.Dynamic.newInstance(js.Dynamic.global.URL)(req.url).pathname.asInstanceOf[String]
            val file = NodePath.join(publicDir(), "." + pathname)
            val response =
              if NodeFs.existsSync(file) then
                js.Dynamic.newInstance(js.Dynamic.global.Response)(
                  NodeFs.readFileSync(file, "utf8"),
                  js.Dynamic.literal(headers = js.Dynamic.literal("content-type" -> "text/html; charset=utf-8"))
                )
              else js.Dynamic.newInstance(js.Dynamic.global.Response)("Not Found", js.Dynamic.literal(status = 404))
            js.Promise.resolve[js.Any](response)
          }): js.Function1[js.Dynamic, js.Promise[js.Any]]
        ),
        salt = "test-salt-12345"
      )
      js.Dynamic.global.Object.assign(e, storage.worker.asInstanceOf[js.Any])
      e.asInstanceOf[WorkerEnv]
    }

    /** KV (`CAP`) にキャップを登録する（キー: パスワードハッシュ、値: 表示名） */
    def putCap(key: String, name: String): Unit = capStore.update(key, name)

    /** R2 の現在の本文を返す。存在しなければ None を返す */
    def r2Text(key: String): Option[String] = r2.get(key).map(_._1)

    /** R2 の etag を指定して直接書き込む（他者の書き込みや競合の再現用） */
    def putR2Raw(key: String, text: String, etag: String): Unit = r2.update(key, (text, etag))

    /** 現在の etag を別の値に差し替える（読み取り後の競合注入用） */
    def replaceR2Etag(key: String, etag: String): Unit = r2.get(key).foreach { case (text, _) => r2.update(key, (text, etag)) }

    /** R2 の `get` が結果を返した直後に呼ばれるフックを差し込む */
    def onR2Get(hook: String => Unit): Unit = r2GetHook = hook

    /** R2 (`ch3www`) に本文を置く */
    def putR2(key: String, text: String): Unit = r2.update(key, (text, nextEtag()))

    /** 板設定を保存する。板が無ければ作り、head.txt は変えない */
    def putSettings(bbs: String, text: String): Unit = {
      val settings = BbsSettings.create(text, boardId(bbs))
      putBoard(bbs, "setting_txt", settings.toString)
    }

    /** head.txt を保存する。板が無ければ作り、板設定は変えない */
    def putHead(bbs: String, text: String): Unit = putBoard(bbs, "head_txt", text)

    /** テストの途中でも順序を気にせず呼べるように、D1 を同期で書き換える */
    private def putBoard(bbs: String, column: String, value: String): Unit = {
      val board = Board.initial(boardId(bbs), 0)
      storage.bbs.prepare(
        s"""INSERT INTO boards (board_id, title, setting_txt, head_txt, sort_order, created_at, updated_at)
VALUES (?1, ?2, ?3, '', 0, 0, 0) ON CONFLICT(board_id) DO NOTHING"""
      ).all(bbs, board.title, board.settingTxt.toString)
      storage.bbs.prepare(s"UPDATE boards SET $column = ?2, updated_at = updated_at + 1 WHERE board_id = ?1").all(bbs, value)
    }

    /** 保存した板を返す */
    def board(bbs: String): Board = {
      val row = storage.bbs.prepare("SELECT setting_txt, head_txt FROM boards WHERE board_id = ?1").all(bbs)(0)
      Board.create(boardId(bbs), BbsSettings.parse(row("setting_txt").toString, "\n"), row("head_txt").toString, 0)
    }

    /** スレを置く。at を省くと、後から置いたものほど新しくする。resnum を渡すと一覧のレス数だけを変える */
    def putThread(
        bbs: String,
        key: String,
        title: String,
        dat: String = "",
        logs: Seq[PosterLog] = Nil,
        settings: String = "",
        status: ThreadStatus = ThreadStatus.Active,
        at: Option[Long] = None,
        resnum: Option[Int] = None
    ): Future[Unit] = {
      postedAt += 1000
      val (board, thread, time) = (boardId(bbs), threadKey(key), at.getOrElse(postedAt))
      val posts = DurableTestKit.posts(dat, time)
      val entry =
        Thread(board, thread, ThreadTitle.create(title).toOption.get, None, resnum.getOrElse(posts.size.max(1)), 0, 0, status, time)
      for {
        _ <- BoardRepository.insert(worker)(Board.initial(board, time))
        _ <- PostRepository.importPosts(worker)((board, thread), board, thread, posts, logs.toVector)
        _ <- PostRepository.updateStatus(worker)(board, thread, status)
        _ <- ThreadRepository.insert(worker)(entry, BbsSettings.parse(settings, "<>"))
        _ <- ThreadRepository.updateList(worker)(entry)
      } yield ()
    }

    /** 保存したレスの dat。スレが無ければ空文字列 */
    def dat(bbs: String, key: String): Future[String] =
      stored(bbs, key)(PostRepository.listPosts(worker)).map(_.map(_.datLine + "\n").mkString)

    /** 保存した投稿者情報 */
    def logs(bbs: String, key: String): Future[Vector[PosterLog]] = stored(bbs, key)(PostRepository.listAllPosterLogs(worker))

    private def stored[A](bbs: String, key: String)(find: (BoardId, ThreadKey) => Future[Vector[A]]): Future[Vector[A]] =
      BoardId.create(bbs).fold(_ => Future.successful(Vector.empty), find(_, threadKey(key)))

    /** スレ設定。スレが無ければ空文字列 */
    def threadSettings(bbs: String, key: String): Future[String] = BoardId.create(bbs).fold(
      _ => Future.successful(""),
      ThreadRepository.findSettings(worker)(_, threadKey(key)).map(_.fold("")(_.threadSettingTxt.toString))
    )

    /** スレ設定を差し替える */
    def setThreadSettings(bbs: String, key: String, text: String): Future[Unit] =
      ThreadRepository.updateSettings(worker)(boardId(bbs), threadKey(key), BbsSettings.parse(text, "<>")).map(_ => ())

    /** スレ一覧。共通スレは足さない */
    def subject(bbs: String): Future[String] = BoardId.create(bbs).fold(
      _ => Future.successful(""),
      BoardService.subjects(BoardService.Dependencies(
        BoardRepository.find(worker),
        ThreadRepository.list(worker),
        ThreadRepository.listKeys(worker),
        () => js.Date.now()
      )).run(_).map(_.subjects.value.map(line => s"$line\n").mkString)
    )

    /** beforeSql・failSql・failThread の差し替えを元に戻す */
    def restore(): Unit = js.Dynamic.global.Object.assign(worker.asInstanceOf[js.Any], storage.worker.asInstanceOf[js.Any])

    /** 以後、text を含む SQL を BBS D1 で実行する前に hook を呼ぶ */
    def beforeSql(text: String)(hook: () => Unit): Unit = {
      val original = worker.BBS_DB.asInstanceOf[js.Dynamic]
      worker.asInstanceOf[js.Dynamic].BBS_DB = js.Dynamic.literal(
        prepare = ((sql: String) => {
          if (sql.contains(text)) hook()
          original.prepare(sql)
        }): js.Function1[String, js.Any],
        batch = ((statements: js.Any) => original.batch(statements)): js.Function1[js.Any, js.Any]
      )
    }

    /** 以後、text を含む SQL を BBS D1 で実行すると失敗させる */
    def failSql(text: String, message: String): Unit = beforeSql(text)(() => throw js.JavaScriptException(new js.Error(message)))

    /** 以後、Thread DO の method の呼び出しを失敗させる */
    def failThread(method: String, message: String): Unit =
      wrapThread(method)((_, _) => js.Promise.reject(new js.Error(message)))

    /** 次の Thread DO の method の呼び出しだけ、処理が済んだ後に応答を失わせる */
    def loseThreadReply(method: String): Unit = {
      var lost = false
      wrapThread(method) { (stub, values) =>
        val result = stub.applyDynamic(method)(values.toSeq*).asInstanceOf[js.Promise[js.Any]]
        if (lost) result
        else {
          lost = true
          result.toFuture.flatMap(_ => Future.failed[js.Any](js.JavaScriptException(new js.Error("reply lost")))).toJSPromise
        }
      }
    }

    private def wrapThread(method: String)(call: (js.Dynamic, js.Array[js.Any]) => js.Promise[js.Any]): Unit = {
      val original = worker.THREAD_DO.asInstanceOf[js.Dynamic]
      worker.asInstanceOf[js.Dynamic].THREAD_DO = js.Dynamic.literal(
        idFromName = ((name: String) => original.idFromName(name)): js.Function1[String, js.Any],
        get = ((id: js.Any) => {
          val target = original.get(id)
          val stub = js.Object.create(target.asInstanceOf[js.Object]).asInstanceOf[js.Dynamic]
          stub.updateDynamic(method)(
            new js.Function("call", "return (...values) => call(values)")
              .call(null, ((values: js.Array[js.Any]) => call(target, values)): js.Function1[js.Array[js.Any], js.Any])
          )
          stub
        }): js.Function1[js.Any, js.Any]
      )
    }
  }

  def boardId(value: String): BoardId = BoardId.create(value).fold(message => throw new IllegalArgumentException(message), identity)

  def threadKey(value: String): ThreadKey = ThreadKey.parse(value).fold(message => throw new IllegalArgumentException(message), identity)

  /** dat をレスに分ける */
  def posts(dat: String, createdAt: Long): Vector[Post] = dat.split("\n").toVector.filter(_.nonEmpty).zipWithIndex.map { (line, index) =>
    val Array(name, mail, date, message, title) = line.split("<>", -1): @unchecked
    Post(
      index + 1,
      name,
      mail,
      date,
      "",
      message.stripPrefix(" ").stripSuffix(" "),
      ThreadTitle.create(title).toOption.filter(_ => index == 0),
      createdAt
    )
  }

  def newEnv(): Env = new Env()

  /** `js.JavaScriptException(new js.Error(msg))` からメッセージ文字列を取り出す（Posting.scala の errorText と同じ発想） */
  def messageOf(e: Throwable): String = e match {
    case x: js.JavaScriptException => x.exception.asInstanceOf[js.Dynamic].message.asInstanceOf[String]
    case other                     => other.getMessage
  }
}
