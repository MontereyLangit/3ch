package io._3ch.bbs.model.auth

import io._3ch.bbs.model.federation.LocalActorName

/**
  * 登録するユーザー名（ログインに使うID）
  *
  * 登録した後は変更できない
  *
  * @param value 3文字以上16文字以下の小文字の英数字とアンダースコア
  */
final case class Username private (value: String)

/**
  * ユーザー名の検査
  */
object Username {

  /** 登録に使えない名前 */
  private val Reserved = Set("admin", "root", "test", "3ch", "saku", "auth", "mod", "noname")

  /**
    * 入力をユーザー名にします
    *
    * 英大文字は小文字にし、前後の空白は除かない
    *
    * @param raw 入力
    * @return ユーザー名
    */
  def parse(raw: String): Option[Username] = {
    val value = raw.map(c => if (c >= 'A' && c <= 'Z') c.toLower else c)
    Option.when(value.matches("[a-z0-9_]{3,16}"))(Username(value))
  }

  /**
    * 予約した名前かを判定します
    *
    * 板のActorの名前と紛らわしい名前も予約する
    *
    * @param username ユーザー名
    * @return 予約した名前か
    */
  def isReserved(username: Username): Boolean = Reserved.contains(username.value) || LocalActorName.isBoard(username.value)
}
