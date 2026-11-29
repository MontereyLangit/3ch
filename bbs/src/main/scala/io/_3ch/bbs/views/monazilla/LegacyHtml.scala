package io._3ch.bbs.views.monazilla

import japgolly.scalajs.react.vdom.html_<^.*

/** 専ブラ向け画面が使う HTML4 時代のタグと属性。標準の DSL に無いものだけを置く */
private[monazilla] object LegacyHtml {
  val font: VdomTag = new VdomTag("font")
  val center: VdomTag = new VdomTag("center")

  val bgcolor: VdomAttr[String] = VdomAttr[String]("bgcolor")
  val text: VdomAttr[String] = VdomAttr[String]("text")
  val link: VdomAttr[String] = VdomAttr[String]("link")
  val alink: VdomAttr[String] = VdomAttr[String]("alink")
  val vlink: VdomAttr[String] = VdomAttr[String]("vlink")
  val size: VdomAttr[String] = VdomAttr[String]("size")
  val color: VdomAttr[String] = VdomAttr[String]("color")

  /** 整形済みの HTML 断片を子として差し込む。エスケープ済みの投稿フォームの値と 2ch のプロトコルコメントだけに使う */
  def raw(tag: VdomTag, html: String): VdomElement = tag(^.dangerouslySetInnerHtml := html)
}
