package io._3ch.common.domain

/** スレ立てフォームのコマンドボタン。`field` は "MESSAGE" / "FROM" / "mail" */
final case class ThreadCommand(text: String, label: String, field: String, description: String)
