package io._3ch.ch3.views.components.subback

import io._3ch.ch3.generated.IslandComponents
import io._3ch.ch3.common.model.{BoardId, ThreadCommand, ThreadKey}
import io._3ch.ch3.common.islands
import japgolly.scalajs.react.ScalaFnComponent

import scala.scalajs.js.JSConverters.*

final case class PostingFormProps(
    bbs: BoardId,
    time: String,
    key: Option[ThreadKey] = None,
    imgurClientId: String = "",
    commands: Seq[ThreadCommand] = ThreadCommand.all
)

/**
 * 書き込みフォーム
 * （新規スレッド一覧と書き込み欄で共通）
 * 表示・動作はch3-clientのPostingFormJsが行う
 */
object PostingFormComponent {

  /** islandに渡すJSON互換props */
  def islandProps(props: PostingFormProps): islands.PostingFormProps = new islands.PostingFormProps {
    val bbs = props.bbs.value
    val time = props.time
    val imgurClientId = props.imgurClientId
    val commands = props.commands.map(threadCommand).toJSArray
    val threadKey = props.key.map(_.value.toString).orUndefined
  }

  private def threadCommand(c: ThreadCommand): islands.ThreadCommandProps = new islands.ThreadCommandProps {
    val text = c.text
    val label = c.label
    val field = c.field
    val description = c.description
  }

  final val Component = ScalaFnComponent[PostingFormProps] { props =>
    IslandComponents.PostingFormJs(islandProps(props))
  }
}
