package io._3ch.bbsclient.model.auth

/**
  * APIエラー
  *
  * @param code サーバーが返したコードか、通信や応答の読み取りの失敗を表す値
  */
private[bbsclient] final case class AuthError(code: String) {

  /**
    * 認証期限切れかどうか判定します
    *
    * @return codeが sign_in_required ならtrue
    */
  def isSignInRequired: Boolean = code == "sign_in_required"
}

/**
  * クライアント側で決める[[AuthError]]
  */
private[bbsclient] object AuthError {

  /** 通信の失敗 */
  val Network: AuthError = AuthError("network")

  /** 応答の形が想定と違う失敗 */
  val InvalidResponse: AuthError = AuthError("invalid_response")
}

/**
  * OAuthから戻ったときの結果
  */
private[bbsclient] enum OAuthReturn {

  /**
    * 成功
    *
    * @param suggestedUsername ユーザーIDの候補
    */
  case Completed(suggestedUsername: Option[String])

  /**
    * 失敗
    *
    * @param error 理由
    */
  case Failed(error: AuthError)
}

/**
  * [[OAuthReturn]]の読み取り
  */
private[bbsclient] object OAuthReturn {

  /**
    * hashの # の後ろをパースした結果を返します
    *
    * @param hash URLの # を含む文字列
    * @param decode パーセントエンコーディングの復号
    * @return OAuthから戻ったときの結果
    */
  def parse(hash: String, decode: String => Option[String]): Option[OAuthReturn] = {
    val values = hash.stripPrefix("#").split("&").toList.flatMap { pair =>
      pair.split("=", 2) match {
        case Array(name, value) => decode(value).map(name -> _).toList
        case _                  => Nil
      }
    }.toMap
    values.get("auth_error").filter(_.nonEmpty).map(code => Failed(AuthError(code)))
      .orElse(values.get("auth").filter(_ == "ok").map(_ => Completed(values.get("username").filter(_.nonEmpty))))
  }
}
