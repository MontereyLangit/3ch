package io._3ch.bbs.views.monazilla

import japgolly.scalajs.react.vdom.{HtmlAttrAndStyles, HtmlTags}
import japgolly.scalajs.react.vdom.html_<^.*

/** 専ブラ向け画面と BBSMENU が使う HTML4 時代のタグと属性。`import LegacyHtml.*` すると `<.font` や `^.bgcolor` と書ける。size と color は標準の属性・スタイルと名前が重なるので sizeAttr と colorAttr にした */
private[views] object LegacyHtml {
  extension (tags: HtmlTags.type) {
    def font: VdomTag = new VdomTag("font")
    def center: VdomTag = new VdomTag("center")
  }

  extension (attrs: HtmlAttrAndStyles.type) {
    def bgcolor: VdomAttr[String] = VdomAttr[String]("bgcolor")
    def text: VdomAttr[String] = VdomAttr[String]("text")
    def link: VdomAttr[String] = VdomAttr[String]("link")
    def alink: VdomAttr[String] = VdomAttr[String]("alink")
    def vlink: VdomAttr[String] = VdomAttr[String]("vlink")
    def sizeAttr: VdomAttr[String] = VdomAttr[String]("size")
    def colorAttr: VdomAttr[String] = VdomAttr[String]("color")
  }

  /** 整形済みの HTML 断片を子として差し込む。エスケープ済みの投稿フォームの値と 2ch のプロトコルコメントだけに使う */
  def raw(tag: VdomTag, html: String): VdomElement = tag(^.dangerouslySetInnerHtml := html)
}
