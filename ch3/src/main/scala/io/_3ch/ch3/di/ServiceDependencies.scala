package io._3ch.ch3.di

import io._3ch.ch3.external.cloudflare.WorkerEnv
import io._3ch.ch3.service.auth.{AdminAccess, AdminAuditService}
import io._3ch.ch3.util.AuthCrypto
import io._3ch.ch3.repository.impl.{
  ArchiveIndexRepository, AuditLogRepository, BoardRepository, PostRepository, RecentPostRepository, ThreadRepository
}
import io._3ch.ch3.service.{ArchiveListService, BoardAdminService, BoardService, DatService, MenuService, ThreadAdminService}
import io._3ch.ch3.model.posting.{ArchiveIndexFile, StoredIndex}
import io._3ch.ch3.service.posting.{ArchiveIndexService, ReplyThreadService, ThreadWriteService}
import io._3ch.ch3.service.posting.ports.ArchiveIndexStore

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * Application Serviceの依存の組み立て
  *
  * 複数のハンドラで使うものをまとめる
  */
private[ch3] object ServiceDependencies {

  /**
    * [[BoardService]]の依存関係を組み立てます
    *
    * @param env Workersの実行環境
    * @return 依存関係
    */
  def board(env: WorkerEnv): BoardService.Dependencies = BoardService.Dependencies(
    findBoard = BoardRepository.find(env),
    listThreads = ThreadRepository.list(env),
    listKeys = ThreadRepository.listKeys(env),
    nowMillis = () => js.Date.now()
  )

  /**
    * [[MenuService]]の依存関係を組み立てます
    *
    * @param env Workersの実行環境
    * @return 依存関係
    */
  def menu(env: WorkerEnv): MenuService.Dependencies = MenuService.Dependencies(
    listMenu = BoardRepository.listMenu(env),
    listTrending = ThreadRepository.listTrending(env),
    listRecent = ThreadRepository.listRecent(env),
    nowMillis = () => js.Date.now()
  )

  /**
    * [[AdminAccess]]の依存関係を組み立てます
    *
    * @param env Workersの実行環境
    * @return 依存関係
    */
  def adminAccess(env: WorkerEnv): AdminAccess.Dependencies = AdminAccess.Dependencies(
    sessions = AuthDependencies.from(env).map(_.sessions),
    audit = AdminAuditService.Dependencies(AuditLogRepository.add(env)(_), () => AuthCrypto.randomId(), () => js.Date.now().toLong)
  )

  /**
    * [[BoardAdminService]]の依存関係を組み立てます
    *
    * @param env Workersの実行環境
    * @return 依存関係
    */
  def boardAdmin(env: WorkerEnv): BoardAdminService.Dependencies = BoardAdminService.Dependencies(
    findBoard = BoardRepository.find(env),
    insertBoard = FederationDependencies.insertBoard(env),
    updateSettings = BoardRepository.updateSettings(env),
    replaceSettings = BoardRepository.replaceSettings(env),
    nowMillis = () => js.Date.now()
  )

  /**
    * [[DatService]]の依存関係を組み立てます
    *
    * @param env Workersの実行環境
    * @return 依存関係
    */
  def dat(env: WorkerEnv): DatService.Dependencies =
    DatService.Dependencies(findThread = ThreadRepository.find(env), listPosts = PostRepository.listPosts(env))

  /**
    * [[ThreadAdminService]]の依存関係を組み立てます
    *
    * @param env Workersの実行環境
    * @return 依存関係
    */
  def threadAdmin(env: WorkerEnv): ThreadAdminService.Dependencies = ThreadAdminService.Dependencies(
    findThread = ThreadRepository.find(env),
    findSettings = ThreadRepository.findSettings(env),
    listPosts = PostRepository.listPosts(env),
    listPosterLogs = PostRepository.listAllPosterLogs(env),
    replacePost = PostRepository.replacePost(env),
    updateListedStatus = ThreadRepository.updateStatus(env),
    updateWriteStatus = PostRepository.updateStatus(env),
    insertBoard = FederationDependencies.insertBoard(env),
    insertThread = ThreadRepository.insert(env),
    importPosts = PostRepository.importPosts(env),
    updateList = ThreadRepository.updateList(env),
    nowMillis = () => js.Date.now()
  )

  /**
    * 過去ログ目次とheadline.txtのストアを組み立てます
    *
    * @param env Workersの実行環境
    * @return ストア
    */
  def archiveStore(env: WorkerEnv): ArchiveIndexStore = new ArchiveIndexStore {
    def read(file: ArchiveIndexFile): Future[Option[StoredIndex]] = ArchiveIndexRepository.find(env)(file)
    def write(file: ArchiveIndexFile, value: String, etag: Option[String]): Future[Boolean] =
      ArchiveIndexRepository.save(env)(file, value, etag)
    def readHeadline(): Future[Option[StoredIndex]] = ArchiveIndexRepository.findHeadline(env)()
    def writeHeadline(value: String, etag: Option[String]): Future[Unit] = ArchiveIndexRepository.saveHeadline(env)(value, etag)
  }

  /**
    * [[ArchiveListService]]の依存関係を組み立てます
    *
    * @param env Workersの実行環境
    * @return 依存関係
    */
  def archiveList(env: WorkerEnv): ArchiveListService.Dependencies = ArchiveListService.Dependencies(
    findIndex = ArchiveIndexRepository.find(env),
    findHeadline = ArchiveIndexRepository.findHeadline(env),
    listKeys = ThreadRepository.listKeys(env)
  )

  /**
    * [[ArchiveIndexService]]の依存関係を組み立てます
    *
    * @param env Workersの実行環境
    * @return 依存関係
    */
  def archiveIndex(env: WorkerEnv): ArchiveIndexService.Dependencies = ArchiveIndexService.Dependencies(
    store = archiveStore(env),
    findThread = ThreadRepository.find(env),
    listPosts = PostRepository.listPosts(env),
    nowMillis = () => js.Date.now()
  )

  /**
    * [[ReplyThreadService]]の依存関係を組み立てます
    *
    * @param env Workersの実行環境
    * @return 依存関係
    */
  def replyThread(env: WorkerEnv): ReplyThreadService.Dependencies = ReplyThreadService.Dependencies(
    findSettings = ThreadRepository.findSettings(env),
    listPosts = PostRepository.listPosts(env),
    findPosterLog = PostRepository.findPosterLog(env)
  )

  /**
    * [[ThreadWriteService]]の依存関係を組み立てます
    *
    * @param env Workersの実行環境
    * @param runInBackground 応答を返した後も続く処理にする関数
    * @return 依存関係
    */
  def threadWrite(env: WorkerEnv, runInBackground: Future[Unit] => Unit): ThreadWriteService.Dependencies = ThreadWriteService.Dependencies(
    reservePost = RecentPostRepository.reserve(env),
    releasePost = RecentPostRepository.release(env),
    listPosters = RecentPostRepository.listPosters(env),
    findLastCopy = RecentPostRepository.findLastCopy(env),
    listThreadCreators = RecentPostRepository.listThreadCreators(env),
    existsSubject = ThreadRepository.existsSubject(env),
    findLatestKey = ThreadRepository.findLatestKey(env),
    listTatesugi = ThreadRepository.listTatesugi(env),
    addTatesugi = ThreadRepository.addTatesugi(env),
    listRateRecords = RecentPostRepository.listRateRecords(env),
    addRateRecord = RecentPostRepository.addRateRecord(env),
    listPosterLogs = PostRepository.listPosterLogs(env),
    listPosts = PostRepository.listPosts(env),
    insertBoard = FederationDependencies.insertBoard(env),
    appendPost = PostRepository.append(env),
    insertThread = ThreadRepository.insert(env),
    updatePosted = ThreadRepository.updatePosted(env),
    findThread = ThreadRepository.find(env),
    updateList = ThreadRepository.updateList(env),
    advanceBoard = (board, postedAt) => runInBackground(Future.delegate(BoardRepository.updateLastPosted(env)(board, postedAt))),
    insertRecentPost = RecentPostRepository.insert(env),
    deleteOldRecentPosts = RecentPostRepository.deleteOld(env)
  )
}
