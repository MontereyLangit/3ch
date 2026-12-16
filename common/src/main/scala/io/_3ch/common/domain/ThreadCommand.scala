package io._3ch.common.domain

/** スレ立て時コマンド。`field` は "MESSAGE" / "FROM" / "mail" */
final case class ThreadCommand(text: String, label: String, field: String, description: String)

object ThreadCommand {

  /** サーバーがコマンドを解釈するようになるまでは空にしておく */
  val all: Seq[ThreadCommand] = Nil
}
