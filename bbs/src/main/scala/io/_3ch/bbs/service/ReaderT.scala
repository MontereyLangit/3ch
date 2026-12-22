package io._3ch.bbs.service

import scala.concurrent.{ExecutionContext, Future}

/** run ごとに依存を受け取り、同じ環境で非同期処理を合成する */
final case class ReaderT[Env, A](run: Env => Future[A]) {
  def map[B](f: A => B)(using ExecutionContext): ReaderT[Env, B] =
    ReaderT(env => run(env).map(f))

  def flatMap[B](f: A => ReaderT[Env, B])(using ExecutionContext): ReaderT[Env, B] =
    ReaderT(env => run(env).flatMap(a => f(a).run(env)))
}
