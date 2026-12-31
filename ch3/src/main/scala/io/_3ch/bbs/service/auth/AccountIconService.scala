package io._3ch.bbs.service.auth

import cats.data.Kleisli
import io._3ch.bbs.model.auth.{AccountIcon, AuthContext, AuthRejection}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/**
  * 本人によるアカウントのアイコンの設定サービス
  */
object AccountIconService {

  /**
    * 依存関係
    *
    * @param findName アカウントのアイコンの名前の取得
    * @param saveName アイコンの名前の保存（内部アカウントID、名前、現在時刻）
    * @param deleteName アイコンの名前の削除
    * @param saveImage 画像の保存
    * @param deleteImage 画像の削除
    * @param newId 推測できないIDの生成
    * @param nowMillis 現在時刻（Unixミリ秒）の取得
    */
  final case class Dependencies(
      findName: String => Future[Option[String]],
      saveName: (String, String, Long) => Future[Unit],
      deleteName: String => Future[Unit],
      saveImage: (String, AccountIcon) => Future[Unit],
      deleteImage: String => Future[Unit],
      newId: () => String,
      nowMillis: () => Long
  )

  /**
    * アイコンの変更の入力
    *
    * @param context 今のセッション
    * @param image 画像（base64のPNG）
    */
  final case class ChangeInput(context: AuthContext, image: String)

  /**
    * アイコンを変更します
    *
    * 前の画像は消す
    *
    * @param deps 依存関係
    * @return 入力から、公開するパスか拒否の理由へのKleisli射
    */
  def change(deps: Dependencies): Kleisli[Future, ChangeInput, Either[AuthRejection, String]] = Kleisli { input =>
    if (!input.context.isRegistered) Future.successful(Left(AuthRejection.SignInRequired))
    else AccountIcon.parse(input.image).fold(Future.successful(Left(AuthRejection.IconInvalid))) { icon =>
      val name = deps.newId()
      for {
        _ <- deps.saveImage(name, icon)
        previous <- deps.findName(input.context.accountId)
        _ <- deps.saveName(input.context.accountId, name, deps.nowMillis())
        _ <- previous.fold(Future.unit)(deps.deleteImage)
      } yield Right(AccountIcon.path(name))
    }
  }

  /**
    * アイコンを削除します
    *
    * @param deps 依存関係
    * @return 内部アカウントIDから完了へのKleisli射
    */
  def remove(deps: Dependencies): Kleisli[Future, String, Unit] = Kleisli { accountId =>
    for {
      previous <- deps.findName(accountId)
      _ <- deps.deleteName(accountId)
      _ <- previous.fold(Future.unit)(deps.deleteImage)
    } yield ()
  }

  /**
    * 公開する画像を取得します
    *
    * @param findImage 画像の取得
    * @return 名前から画像へのKleisli射（名前の形でないか、無ければNone）
    */
  def findImage[A](findImage: String => Future[Option[A]]): Kleisli[Future, String, Option[A]] = Kleisli { name =>
    if (AccountIcon.isName(name)) findImage(name) else Future.successful(None)
  }

  /**
    * アイコンの公開するパスを取得します
    *
    * @param deps 依存関係
    * @return 内部アカウントIDから、パスへのKleisli射（設定していなければNone）
    */
  def findPath(deps: Dependencies): Kleisli[Future, String, Option[String]] =
    Kleisli(accountId => deps.findName(accountId).map(_.map(AccountIcon.path)))
}
