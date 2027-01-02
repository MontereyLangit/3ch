package io._3ch.bbsclient.islands

import hx4s.annotation.islands
import hx4s.react.IslandExport
import io._3ch.bbsclient.islands.components.posting.PostingForm
import io._3ch.ch3.common.islands.PostingFormProps

import scala.scalajs.js.annotation.JSExportTopLevel

/**
  * 書き込みフォームのIsland
  */
object PostingFormIsland {

  /**
    * 書き込みフォームのIslandを返します
    *
    * @return 描画関数とpropsの検証情報
    */
  @islands[io._3ch.ch3.common.islands.PostingFormProps]("posting-form")
  @JSExportTopLevel("PostingFormJs", "island-posting-form")
  def postingForm(): IslandExport[PostingFormProps] = IslandExport("PostingFormJs", PostingFormProps.fields)(PostingForm.render)
}
