package io._3ch.ch3.views

import io._3ch.ch3.generated.IslandComponents
import io._3ch.ch3.model.entity.BoardMenuEntry
import io._3ch.ch3.views.components.layout.{FooterComponent, HeaderComponent, Layout}
import io._3ch.ch3.views.components.subback.{PostingFormComponent, PostingFormProps}
import io._3ch.ch3.common.islands
import io._3ch.ch3.common.model.{BbsSubjects, BoardId, FeedTab}
import japgolly.scalajs.react.ScalaFnComponent
import japgolly.scalajs.react.vdom.html_<^.*

import scala.scalajs.js.JSConverters.*

/**
  * 板トップ画面のprops
  *
  * @param title 板の表示名
  * @param headText head.txt
  * @param bbs 板ID
  * @param subjects スレッド一覧
  * @param query スレッドの検索語
  * @param sort 並び順（new、speed、res）
  * @param tab 表示するタブ
  * @param time 投稿フォームに埋め込む現在時刻（秒）
  * @param imgurClientId ImgurのクライアントID（設定時のみ）
  * @param now フィードの表示に使う現在時刻（ミリ秒）
  * @param postCount 1スレッドに表示する最新レスの件数
  * @param menu 左メニューに出す板
  * @param titlePicture 看板画像のURL
  */
final case class BoardIndexProps(
    title: String,
    headText: String,
    bbs: BoardId,
    subjects: BbsSubjects,
    query: String,
    sort: String,
    tab: FeedTab,
    time: String,
    imgurClientId: String,
    now: Double,
    postCount: Int,
    menu: Vector[BoardMenuEntry],
    titlePicture: Option[String]
)

/**
  * 板トップ画面
  */
object BoardIndexView {

  /**
    * 板トップ画面の描画コンポーネント
    *
    * 共通ヘッダーとフッターの間に、板のフィードを表示
    */
  final val Component = ScalaFnComponent[BoardIndexProps] { props =>
    val feed = new islands.FeedProps {
      val bbs = props.bbs.value
      val title = props.title
      val headText = props.headText
      val titlePicture = props.titlePicture.orUndefined
      val subjectText = props.subjects.toString
      val query = props.query
      val sort = props.sort
      val tab = props.tab.value
      val now = props.now
      val postCount = props.postCount.toDouble
      val postingForm = PostingFormComponent.islandProps(PostingFormProps(props.bbs, props.time, imgurClientId = props.imgurClientId))
    }
    <.div(
      ^.className := s"${Layout.PageClass} ${Layout.TextClass}",
      HeaderComponent.Component(props.menu),
      IslandComponents.FeedJs(feed),
      FooterComponent.Component()
    )
  }
}
