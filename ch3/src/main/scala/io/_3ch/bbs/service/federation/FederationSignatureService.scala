package io._3ch.bbs.service.federation

import cats.data.{EitherT, Kleisli}
import cats.instances.future.*
import io._3ch.bbs.model.entity.{Actor, ActorKey}
import io._3ch.bbs.model.federation.{HttpSignature, SignatureRejection, SignedRequest}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 外部サーバからの要求の署名の検証サービス
  */
object FederationSignatureService {

  /**
    * 依存関係
    *
    * @param actors 外部Actorの取得の依存関係
    * @param findKey 保存した公開鍵の取得（鍵URI）
    * @param digest SHA-256のbase64
    * @param verify 署名の検証（公開鍵のPEM、署名、署名の対象）
    */
  final case class Dependencies(
      actors: RemoteActorService.Dependencies,
      findKey: String => Future[Option[ActorKey]],
      digest: String => Future[String],
      verify: (String, String, String) => Future[Boolean]
  )

  /**
    * 署名を検証し、署名したActorを特定します
    *
    * 保存した鍵で検証できなければ、鍵が交換されたとみなして1度だけ取得し直す
    *
    * @param deps 依存関係
    * @return 要求から、署名したActorか拒否理由へのKleisli射
    */
  def authenticate(deps: Dependencies): Kleisli[Future, SignedRequest, Either[SignatureRejection, Actor]] = Kleisli { request =>
    type Step[A] = EitherT[Future, SignatureRejection, A]
    def require(passed: Boolean, rejection: SignatureRejection): Step[Unit] = EitherT.cond[Future](passed, (), rejection)
    (for {
      signature <- EitherT.fromOption[Future](request.header("signature").flatMap(HttpSignature.parse), SignatureRejection.Malformed)
      text <- EitherT.fromOption[Future](signature.signedText(request, deps.actors.site.host), SignatureRejection.Malformed)
      _ <- require(
        request.header("date").exists(HttpSignature.isFresh(_, deps.actors.nowMillis())),
        SignatureRejection.Expired
      )
      digest <- EitherT.liftF[Future, SignatureRejection, String](deps.digest(request.body))
      _ <- require(request.header("digest").exists(matchesDigest(_, digest)), SignatureRejection.DigestMismatch)
      // このサイトの鍵では外部からの要求に署名できない
      _ <- require(!deps.actors.site.owns(signature.keyId), SignatureRejection.KeyUnavailable)
      signer <- EitherT(resolveSigner(deps, signature, text))
    } yield signer).value
  }

  private def matchesDigest(header: String, expected: String): Boolean =
    header.split(",").map(_.trim).exists(value => value.take(8).equalsIgnoreCase("SHA-256=") && value.drop(8) == expected)

  private def resolveSigner(
      deps: Dependencies,
      signature: HttpSignature,
      text: String
  ): Future[Either[SignatureRejection, Actor]] = {
    def check(): Future[Option[Actor]] = deps.findKey(signature.keyId).flatMap {
      case Some(key) if key.revokedAt.isEmpty =>
        deps.verify(key.publicKey, signature.signature, text).flatMap { valid =>
          if (valid) RemoteActorService.resolve(deps.actors).run(key.actorsId) else Future.successful(None)
        }
      case _ => Future.successful(None)
    }
    check().flatMap {
      case Some(signer) => Future.successful(Right(signer))
      case None         =>
        RemoteActorService.refresh(deps.actors).run(signature.keyId).flatMap {
          case None    => Future.successful(Left(SignatureRejection.KeyUnavailable))
          case Some(_) => check().map(_.toRight(SignatureRejection.Invalid))
        }
    }
  }
}
