package io._3ch.bbsclient.islands.components.thread

import io._3ch.bbsclient.islands.components.layouts.LinkStyles
import io._3ch.bbsclient.model.thread.ThreadRows
import io._3ch.bbsclient.model.thread.PostFilter
import io._3ch.common.model.posting.DatHtml
import japgolly.scalajs.react.*
import japgolly.scalajs.react.component.ScalaFn
import japgolly.scalajs.react.vdom.html_<^.*
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/**
  * スレッド画面とフィードで共通のレス1件
  */
private[islands] object PostItem {

  /**
    * スレッドごとに共通の情報と操作
    *
    * @param title スレッドタイトル
    * @param url 全レス表示のURL（末尾は /）
    * @param rows 取得済みで、隠していないレス
    * @param filter 表示しないレスの条件
    * @param setFilter 条件の変更
    * @param compose 書き込み欄への追記
    * @param openSettings 閲覧設定を開く処理
    * @param link レスのURLを開くリンク（パス、文言、クラス）
    * @param loadMissing 取得していないレスを指すリンクを押したときの読み込み（全レスを取得済みならNone）
    * @param children ツリー表示で下に並べるレス（ツリー表示でなければ空）
    * @param nests ツリーに並べたレスを元の位置に出さないかどうか
    * @param anchored レス番号を要素のIDにするかどうか（1画面に複数のスレがあるときは false）
    */
  final case class Context(
      title: String,
      url: String,
      rows: ThreadRows,
      filter: PostFilter,
      setFilter: PostFilter => Callback,
      compose: String => Callback,
      openSettings: Callback,
      link: (String, String, String) => VdomElement,
      loadMissing: Option[Callback] = None,
      children: Map[Int, Vector[ThreadRows.Row]] = Map.empty,
      nests: Boolean = false,
      anchored: Boolean = false
  )

  /**
    * レス1件のProps
    *
    * @param context スレッドごとに共通の情報と操作
    * @param row レス
    * @param quoted 他のレスの下に引いて見せるだけで、操作を付けないかどうか
    * @param place 置く場所
    */
  final case class Props(context: Context, row: ThreadRows.Row, quoted: Boolean = false, place: Place = Place.Thread)

  /**
    * レスを置く場所
    *
    * @param css 枠と余白のクラス
    */
  enum Place(val css: String) {
    case Thread extends Place("mt-2.5 border-b border-dotted border-[#dcdcdc] p-2")
    case Tree extends Place("border-l border-[#aaa] pt-2 pl-[5px]")
    case Popup extends Place("")
  }

  /**
    * 他のレスの下に並べる欄のクラス
    *
    * 深い返信は、スマートフォンで本文が細くならないように字下げを止める
    */
  private val treeClass =
    "treeView mt-2.5 ml-2.5 border-t border-dotted border-[#dcdcdc] [.treeView_.treeView_.treeView_.treeView_&]:ml-0"

  /** レス番号のクラス */
  private val numberClass = "number text-[#333] hover:text-[red] hover:underline"

  /** レスの下の操作のボタンのクラス */
  private val actionClass =
    "min-h-7 min-w-7 text-[#4b4b4b] hover:bg-[#dce4f0] focus-visible:bg-[#dce4f0] aria-expanded:bg-[#dce4f0]"

  /**
    * レスの下に開いている欄
    */
  private enum Panel {
    case Menu, Author, Replies
    case Reference(number: Int)
  }

  /**
    * マウスを載せたリンクの参照先と表示位置
    *
    * @param number レス番号
    * @param left 左端からの距離（px）
    * @param top 上端からの距離（px）
    */
  private final case class Popup(number: Int, left: Double, top: Double)

  private def icon(name: String, label: String, action: Callback): VdomElement =
    <.button(
      ^.`type` := "button",
      ^.className := s"post-icon inline-flex items-center justify-center $actionClass",
      ^.aria.label := label,
      ^.title := label,
      ^.onClick --> action,
      <.img(^.className := "size-4", ^.src := s"/static/$name.svg", ^.alt := "", ^.width := "16", ^.height := "16")
    )

  private def button(label: String, action: Callback, css: String = LinkStyles.LinkClass): VdomElement =
    <.button(^.`type` := "button", ^.className := css, ^.onClick --> action, label)

  private def isModified(event: ReactMouseEvent): Boolean = event.ctrlKey || event.metaKey || event.shiftKey || event.altKey

  /**
    * 返信数に応じたレス番号の色を返します
    *
    * @param replies 返信数
    * @return 文字色の指定
    */
  private def numberColor(replies: Int): TagMod =
    if replies == 0 then TagMod.empty
    else
      ^.color := (if replies < 3 then "#518dc9" else if replies < 5 then "#a551c9" else if replies < 10 then "darkred" else "darkgoldenrod")

  /**
    * 同じスレ内のリンクの参照先を返します
    *
    * @param url スレッドのURL
    * @param target イベントの対象
    * @return レス番号とリンク要素
    */
  private def referenceOf(url: String, target: dom.EventTarget): Option[(Int, dom.html.Element)] =
    Option(target).collect { case element: dom.html.Element => element }.flatMap(element =>
      Option(element.getAttribute("href")).filter(_.startsWith(url + "#")).flatMap(_.drop(url.length + 1).toIntOption).map(_ -> element)
    )

  private def copyText(text: String, notify: String => Callback): Callback = Callback {
    Future.delegate(dom.window.navigator.clipboard.writeText(text).toFuture)
      .onComplete(result => notify(if result.isSuccess then "コピーしました。" else "コピーできませんでした。").runNow())
  }

  /**
    * dat内のHTMLのprops
    *
    * @param css クラス
    * @param value datの欄
    * @param url スレッドのURL
    * @param isInline 行の中に置くかどうか
    */
  private final case class HtmlProps(css: String, value: String, url: String, isInline: Boolean = false)

  private given Reusability[HtmlProps] = Reusability.by_==

  /**
    * datの欄のHTMLの描画
    *
    * 再描画のたびに中身を作り直すと、マウスを載せたリンクと選択中の文字列が失われるので、同じ内容なら描画し直さない
    */
  private final val Html = ScalaFnComponent.withReuse[HtmlProps] { props =>
    val content = ^.dangerouslySetInnerHtml := DatHtml.render(props.value, props.url)
    if props.isInline then <.span(^.className := props.css, content) else <.div(^.className := props.css, content)
  }

  /**
    * レス1件
    */
  final val Component: ScalaFn.Component[Props, CtorType.Props] = ScalaFnComponent[Props] { props =>
    val context = props.context
    val row = props.row
    val number = row.number
    val path = s"${context.url}$number"
    for {
      panel <- useState(Option.empty[Panel])
      popup <- useState(Option.empty[Popup])
      notice <- useState("")
    } yield {
      val replies = context.rows.replies.getOrElse(number, Vector.empty).filter(_.number != number)
      val author = context.rows.byId.getOrElse(row.id, Vector.empty)
      def toggle(target: Panel): Callback =
        popup.setState(None) >> notice.setState("") >> panel.modState(current => Option.unless(current.contains(target))(target))
      def compose(text: String): Callback = context.compose(s">>$number\n$text") >> panel.setState(None)
      def quotes(rows: Vector[ThreadRows.Row]): VdomElement =
        <.div(
          ^.className := treeClass,
          rows.toVdomArray(quoted => Component.withKey(quoted.number.toString)(Props(context, quoted, quoted = true, Place.Tree)))
        )

      def menu: VdomElement = {
        def absolute(target: String): String = s"${dom.window.location.origin}$target"
        def copy(label: String, text: => String): VdomElement = button(label, Callback.lazily(copyText(text, notice.setState(_))))
        <.div(
          ^.className := "menu ml-5 w-fit max-w-full border border-[#888] bg-[#fefefe] p-[5px]",
          <.div(
            button(s">>$number へ返信", compose("")),
            context.link(path, "このレスを開く", LinkStyles.LinkClass),
            <.a(^.className := LinkStyles.LinkClass, ^.href := path, ^.target := "_blank", ^.rel := "noopener", "別タブで開く")
          ),
          <.div(
            <.b("コピー"),
            copy("レス", row.text),
            copy("URL+レス", s"${absolute(path)}\n${row.text}"),
            copy("タイトル+URL+レス", s"${context.title}\n${absolute(path)}\n${row.text}"),
            copy("URL", absolute(path)),
            copy("タイトルとスレッドURL", s"${context.title}\n${absolute(context.url)}")
          ),
          <.div(
            <.b("表示"),
            if row.id.isEmpty then EmptyVdom
            else button("このIDをミュート", context.setFilter(context.filter.copy(muted = (context.filter.muted :+ row.id).distinct))),
            button("NGワード・閲覧設定", context.openSettings)
          ),
          <.div(^.role := "status", notice.value)
        )
      }

      /**
        * レス番号のクリックで参照先の表示を切り替えます
        *
        * @param event 本文上のイベント
        * @return 参照先の取得と表示のコールバック
        */
      def onMessageClick(event: ReactMouseEvent): Callback =
        referenceOf(context.url, event.target).filter(_ => !props.quoted && !isModified(event)).fold(Callback.empty) { case (n, _) =>
          if context.rows.byNumber.contains(n) then event.preventDefaultCB >> toggle(Panel.Reference(n))
          else context.loadMissing.fold(Callback.empty)(load => event.preventDefaultCB >> toggle(Panel.Reference(n)) >> load)
        }

      // 指で触ったときは、リンクを押すと下に開くので出さない
      /**
        * マウスを載せたレス番号の参照先を表示します
        *
        * @param event 本文上のイベント
        * @return ポップアップを更新するコールバック
        */
      def onMessageHover(event: ReactPointerEvent): Callback =
        if props.quoted || event.pointerType != "mouse" then Callback.empty
        else {
          val next = referenceOf(context.url, event.target).filter((n, _) => context.rows.byNumber.contains(n)).map { (n, element) =>
            val link = element.getBoundingClientRect()
            val post = element.closest(".post").getBoundingClientRect()
            Popup(n, link.left - post.left, link.bottom - post.top)
          }
          popup.setState(next)
        }

      val nested = if props.quoted then Vector.empty else context.children.getOrElse(number, Vector.empty)
      <.div(
        ^.className := s"post relative scroll-mt-2.5 in-[.feed]:scroll-mt-12 ${props.place.css}",
        VdomAttr("data-id") := number.toString,
        (^.id := number.toString).when(context.anchored && !props.quoted),
        ^.onPointerLeave --> (if popup.value.isEmpty then Callback.empty else popup.setState(None)),
        if props.quoted then context.link(path, s"$number :", numberClass)
        else
          <.a(
            ^.className := numberClass,
            ^.href := path,
            numberColor(replies.size),
            ^.aria.expanded := panel.value.contains(Panel.Menu),
            ^.onClick ==>
              ((event: ReactMouseEvent) =>
                if isModified(event) then Callback.empty else event.preventDefaultCB >> toggle(Panel.Menu)
              ),
            s"$number :"
          )
        ,
        Html(HtmlProps("name ml-1.5 inline-block max-w-full text-[15px] text-[#080]", s"<b>${row.name}</b>", context.url)),
        if row.mail.isEmpty then EmptyVdom else <.div(^.className := "mail ml-[5px] inline-block max-w-full", s"[${row.mail}]"),
        <.div(
          ^.className := "date ml-[5px] inline-block max-w-full",
          Html(HtmlProps("time", row.date, context.url, isInline = true)),
          if row.id.isEmpty then EmptyVdom
          else if props.quoted then <.span(" ", row.id)
          else
            <.span(
              ^.className := "ids",
              " ",
              button(s"${row.id}(${author.size})", toggle(Panel.Author), "id ml-1 text-[#333] hover:underline max-md:in-[.feed]:py-1")
            )
        ),
        if panel.value.contains(Panel.Menu) then menu else EmptyVdom,
        <.div(
          ^.onClick ==> onMessageClick,
          ^.onPointerOver ==> onMessageHover,
          Html(HtmlProps("message py-2.5 text-[17px] whitespace-pre-wrap text-black max-md:text-[16px]", row.message, context.url))
        ),
        popup.value.flatMap(shown => context.rows.byNumber.get(shown.number).map(shown -> _)).fold[VdomNode](EmptyVdom) { (shown, target) =>
          <.div(
            ^.className :=
              "post-popup absolute z-10 max-h-[50dvh] max-w-[min(40em,90%)] overflow-auto border border-[#888] bg-[#fefefe] px-2 py-1",
            ^.left := s"${shown.left}px",
            ^.top := s"${shown.top}px",
            Component(Props(context, target, quoted = true, Place.Popup))
          )
        },
        if props.quoted then EmptyVdom
        else
          <.div(
            ^.className := "post-actions flex max-w-[20em] items-center justify-between text-[14px] noscript:hidden",
            <.span(
              ^.className := "inline-flex items-center",
              icon("ares", "返信", compose("")),
              if replies.isEmpty then <.span(^.className := "reply-count px-1.5 text-[#4b4b4b]", "0")
              else
                <.button(
                  ^.`type` := "button",
                  ^.className := s"reply-count px-1.5 text-left $actionClass",
                  ^.aria.label := s"返信${replies.size}件を表示",
                  ^.aria.expanded := panel.value.contains(Panel.Replies),
                  ^.onClick --> toggle(Panel.Replies),
                  replies.size
                )
            ),
            icon("quote", "引用", compose(row.quote)),
            icon("more", "レス操作", toggle(Panel.Menu))
          )
        ,
        panel.value.fold[VdomNode](EmptyVdom) {
          case Panel.Menu         => EmptyVdom
          case Panel.Author       => quotes(author)
          case Panel.Replies      => quotes(replies)
          case Panel.Reference(n) => quotes(context.rows.byNumber.get(n).toList.toVector)
        },
        if nested.isEmpty then EmptyVdom
        else if context.nests then
          <.div(
            ^.className := treeClass,
            nested.toVdomArray(child => Component.withKey(child.number.toString)(Props(context, child, place = Place.Tree)))
          )
        else quotes(nested)
      )
    }
  }
}
