package io._3ch.bbs

import io._3ch.bbs.external.cloudflare.WorkerEnv
import io._3ch.bbs.repository.impl.{BoardRepository, PostRepository, RecentPostRepository, ThreadRepository}
import io._3ch.bbs.service.{BoardAdminService, BoardService, DatService, ThreadAdminService}
import io._3ch.bbs.service.posting.{ReplyThreadService, ThreadWriteService}

import scala.scalajs.js

/**
  * Application Serviceの依存の組み立て
  *
  * 複数のハンドラで使うものをまとめる
  */
private[bbs] object ServiceDependencies {

  /**
    * [[BoardService]]の依存関係を組み立てます
    *
    * @param env Workersの実行環境
    * @return 依存関係
    */
  def board(env: WorkerEnv): BoardService.Dependencies = BoardService.Dependencies(
    findBoard = BoardRepository.find(env),
    findThreads = ThreadRepository.findList(env),
    findRemovedKeys = ThreadRepository.findRemovedKeys(env),
    nowMillis = () => js.Date.now()
  )

  /**
    * [[BoardAdminService]]の依存関係を組み立てます
    *
    * @param env Workersの実行環境
    * @return 依存関係
    */
  def boardAdmin(env: WorkerEnv): BoardAdminService.Dependencies = BoardAdminService.Dependencies(
    findBoard = BoardRepository.find(env),
    insertBoard = BoardRepository.insert(env),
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
    DatService.Dependencies(findThread = ThreadRepository.find(env), findPosts = PostRepository.findPosts(env))

  /**
    * [[ThreadAdminService]]の依存関係を組み立てます
    *
    * @param env Workersの実行環境
    * @return 依存関係
    */
  def threadAdmin(env: WorkerEnv): ThreadAdminService.Dependencies = ThreadAdminService.Dependencies(
    findThread = ThreadRepository.find(env),
    findSettings = ThreadRepository.findSettings(env),
    findPosts = PostRepository.findPosts(env),
    findPosterLogs = PostRepository.findAllPosterLogs(env),
    replacePost = PostRepository.replacePost(env),
    updateListedStatus = ThreadRepository.updateStatus(env),
    updateWriteStatus = PostRepository.updateStatus(env),
    insertBoard = BoardRepository.insert(env),
    insertThread = ThreadRepository.insert(env),
    importPosts = PostRepository.importPosts(env),
    updateList = ThreadRepository.updateList(env),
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
    findPosts = PostRepository.findPosts(env),
    findPosterLog = PostRepository.findPosterLog(env)
  )

  /**
    * [[ThreadWriteService]]の依存関係を組み立てます
    *
    * @param env Workersの実行環境
    * @return 依存関係
    */
  def threadWrite(env: WorkerEnv): ThreadWriteService.Dependencies = ThreadWriteService.Dependencies(
    reservePost = RecentPostRepository.reserve(env),
    releasePost = RecentPostRepository.release(env),
    findPosters = RecentPostRepository.findPosters(env),
    findThreadCreators = RecentPostRepository.findThreadCreators(env),
    findPosterLogs = PostRepository.findPosterLogs(env),
    findPosts = PostRepository.findPosts(env),
    insertBoard = BoardRepository.insert(env),
    appendPost = PostRepository.append(env),
    insertThread = ThreadRepository.insert(env),
    updatePosted = ThreadRepository.updatePosted(env),
    findThread = ThreadRepository.find(env),
    updateList = ThreadRepository.updateList(env),
    insertRecentPost = RecentPostRepository.insert(env),
    deleteOldRecentPosts = RecentPostRepository.deleteOld(env)
  )
}
