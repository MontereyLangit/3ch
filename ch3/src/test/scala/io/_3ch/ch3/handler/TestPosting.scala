package io._3ch.ch3.handler

import io._3ch.ch3.external.cloudflare.WorkerEnv
import io._3ch.ch3.external.web.{Request, Response}
import io._3ch.ch3.model.posting.{PostingContext, PostingUser}
import io._3ch.ch3.service.posting.ports.{Admission, PostingUserSource}
import io._3ch.ch3.common.model.BbsSettings
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

object TestPosting {
  type Resolver = (Request, WorkerEnv) => Future[Option[PostingUser]]
  val unresolved: Resolver = (_, _) => Future.successful(None)

  def bbscgi(request: Request, env: WorkerEnv, resolveUser: Resolver): js.Promise[Response] =
    PostingHandler.handle(
      request,
      env,
      new PostingUserSource {
        def admit(ctx: PostingContext, board: BbsSettings, token: Option[String]): Future[Admission] =
          resolveUser(request, env).map(Admission.Allowed(ctx, _))
      },
      None,
      _ => ()
    )
}
