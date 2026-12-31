package io._3ch.bbs.views.components.subback

import io._3ch.bbs.BuildInfo
import io._3ch.bbs.model.entity.{Thread, ThreadStatus}
import io._3ch.bbs.views.{BoardIndexProps, BoardIndexView}
import io._3ch.common.model.{BbsSubjects, BoardId, ThreadCommand, ThreadKey, ThreadTitle}
import japgolly.scalajs.react.facade.React

import scala.scalajs.js
import scala.scalajs.js.annotation.JSImport

@js.native
@JSImport("react-dom/server", "renderToStaticMarkup")
private object BoardMarkup extends js.Function1[React.Element, String] {
  def apply(element: React.Element): String = js.native
}

class BoardIndexSuite extends munit.FunSuite {
  private val subjects =
    BbsSubjects.create("1800000001.dat<>実スレ &amp; &lt;script&gt; (3)\n1800000002.dat<>次の話題 (7)\n9240000001.dat<>共通のお知らせ (12)\n")
  private val sample = BoardId.create("sample").toOption.get

  private def threadKey(value: Long) = Option(ThreadKey.create(value).toOption.get)

  private val props = BoardIndexProps("テスト板", "<b>ローカルルール</b>", sample, subjects = subjects, time = "1800000100")

  /** island の data-serialized-props は見える描画ではないので除く */
  private def visible(html: String): String = html.replaceAll("data-serialized-props=\"[^\"]*\"", "")

  private def renderForm(props: PostingFormProps): String = visible(BoardMarkup(PostingFormComponent.Component(props).rawElement))

  private def render(props: BoardIndexProps): String = visible(BoardMarkup(BoardIndexView.Component(props).rawElement))

  test("BoardDetailsJs の data-serialized-props は書き込みフォームの props を postingForm に入れ子で持つ") {
    val html = BoardMarkup(BoardIndexView.Component(props).rawElement)
    val attribute = "component-name=\"/app/islands/board-details.tsx\"[^>]*data-serialized-props=\"([^\"]*)\"".r
      .findFirstMatchIn(html).map(_.group(1)).getOrElse(fail(html))
    val json = js.JSON.parse(attribute.replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&"))
      .asInstanceOf[js.Dictionary[js.Any]]
    assertEquals(json.keys.toList, List("bbs", "headText", "settingsText", "postingForm"))
    assertEquals(json("headText").asInstanceOf[String], "<b>ローカルルール</b>")
    val form = json("postingForm").asInstanceOf[js.Dictionary[js.Any]]
    assertEquals(form.keys.toList, List("bbs", "time", "imgurClientId", "commands"))
    assertEquals(form("time").asInstanceOf[String], "1800000100")
  }

  test("実際の subject を描画し、未実装の表示は出さない") {
    val subback = render(props)
    for (unimplemented <- List("Coming Soon…", "新着レス一覧", "board-headline", "おすすめ3ちゃんねる", "最終更新", "ダミーデータ")) {
      assert(!subback.contains(unimplemented), unimplemented)
    }
    assert(subback.contains("実スレ &amp; &lt;script&gt;"))
    assert(!subback.contains("実スレ &amp;amp;"))
    assert(subback.contains("href=\"/test/read.cgi/sample/1800000001/\""))
    assert(subback.contains("href=\"/test/read.cgi/924/9240000001/\""))
  }

  test("フィードは一覧の代わりにスレごとの範囲リンクと返信フォームを描画する") {
    val feed = render(props.copy(feed = true))
    assert(feed.contains("class=\"feed-header\""))
    assert(feed.contains("class=\"thread feed-content\""))
    assert(feed.contains("data-draft-key=\"sample/1800000001\""))
    assert(feed.contains("href=\"/test/read.cgi/sample/1800000001/l50\""))
    assert(!feed.contains("class=\"subback"))
  }

  test("看板画像は指定した板のフィードにだけ出す") {
    val picture = props.copy(titlePicture = Some("/static/a.png"))
    assert(render(picture.copy(feed =
      true
    )).contains("<div class=\"bbs-img\"><img src=\"/static/a.png\" alt=\"\" referrerPolicy=\"no-referrer\"/></div>"))
    assert(!render(picture).contains("bbs-img"))
    assert(!render(props.copy(feed = true)).contains("bbs-img"))
  }

  test("フィードのタブと検索フォームは検索語・並び順・選択中のタブを引き継ぐ") {
    val html = render(props.copy(feed = true, tab = "trend", query = "A&B", sort = "res"))
    for ((tab, title) <- List("latest" -> "最新スレッド", "recommended" -> "おすすめ", "trend" -> "トレンド")) {
      assert(html.contains(s"/sample/?type=feed&amp;tab=$tab&amp;q=A%26B&amp;sort=res"))
      assert(html.contains(title))
    }
    assert(html.contains("""aria-current="page">トレンド</a>"""))
    assert(html.contains("""name="tab" value="trend""""))
    assert(html.contains("スレッドタイトル："))
    assert(html.contains("""rows="3""""))
    assert(!html.contains("""class="side-panel"""))
  }

  test("検索とレス数順を適用する") {
    val sorted = render(props.copy(sort = "res"))
    assert(sorted.indexOf("次の話題") < sorted.indexOf("実スレ"))
    val filtered = render(props.copy(query = "実スレ &", sort = "res"))
    assert(filtered.contains("実スレ &amp; &lt;script&gt;"))
    assert(!filtered.contains("次の話題"))
    assert(filtered.contains("href=\"/sample/?type=feed\""))
  }

  test("共通レイアウトと指定フッターを表示する") {
    val html = render(props)
    assert("<header[^>]*class=\"site-header[ \"]".r.findFirstIn(html).isDefined)
    assert("<aside[^>]*class=\"side-panel[ \"]".r.findFirstIn(html).isDefined)
    assert(html.contains("<b>ローカルルール</b>"))
    assert(html.contains("https://github.com/MontereyLangit/3ch"))
    assert(html.contains(s">ver ${BuildInfo.version} ${BuildInfo.updatedDate.replace('-', '/')}</a>"))
    assert(html.contains("Monterey Langit ★"))
    assert(html.contains("class=\"version\""))
    assert(html.contains(BuildInfo.sourceRepositoryUrl))
    assert(html.contains("aria-controls=\"board-new-thread\""))
  }

  test("投稿フィールドを form 内にまとめ、スレ立て用 submit 値を保持する") {
    val html = renderForm(PostingFormProps(sample, "1800000100"))
    assert(html.startsWith("<honox-island"))
    assert(html.contains("<form"))
    assert(html.endsWith("</form></honox-island>"))
    for (name <- List("FROM", "mail", "subject", "MESSAGE", "bbs", "time", "submit")) {
      assert(html.contains(s"name=\"$name\""))
    }
    assert(html.contains("value=\"書き込む\""))
    assert(html.contains("action=\"/test/bbs.cgi\""))
    assert(!html.contains("disabled=\"\""))
    assert(!html.contains("name=\"key\""))
  }

  test("一覧を #thread-list で包み、リロードボタンを出す") {
    val html = render(props)
    assert(html.contains("id=\"thread-list\""))
    assert(html.contains("data-board-reload"))
    assert(html.contains("data-board-reload-status"))
  }

  test("フォームに下書きキーを付け、imgur 欄は Client-ID があるときだけ name なしで出す") {
    val none = render(props)
    assert(none.contains("data-draft-key=\"sample/new\""))
    assert(!none.contains("data-imgur-upload"))
    assert(!none.contains("data-imgur-client-id"))
    val html = render(props.copy(imgurClientId = "cid123"))
    assert(html.contains("data-imgur-client-id=\"cid123\""))
    assert("<input[^>]*data-imgur-upload[^>]*>".r.findFirstIn(html).exists(tag => !tag.contains("name=") && tag.contains("type=\"file\"")))
    assert(html.contains("data-imgur-status"))
    val thread = renderForm(PostingFormProps(sample, "1", threadKey(1800000001L), "cid123"))
    assert(thread.contains("data-draft-key=\"sample/1800000001\""))
  }

  test("コマンド補助は候補があるスレ立てフォームだけに出す") {
    assert(!render(props).contains("data-command-helper"))
    val command = ThreadCommand("!force:ID", "ID強制", "MESSAGE", "IDを表示する")
    val html = renderForm(PostingFormProps(sample, "1", commands = Seq(command)))
    assert(html.contains("data-command-helper"))
    assert(html.contains("data-command=\"!force:ID\""))
    assert(html.contains("data-command-field=\"MESSAGE\""))
    assert(html.contains("aria-pressed=\"false\""))
    assert(html.contains("title=\"IDを表示する\""))
    val reply = renderForm(PostingFormProps(sample, "1", threadKey(1800000001L), commands = Seq(command)))
    assert(!reply.contains("data-command-helper"))
  }

  test("板名（BoardId は英数字のみ）は URL のパス要素とクエリ値にそのまま出る") {
    for (bbs <- List("news4test", "A1b2C3d4E5f6G7h8")) {
      val html = render(props.copy(bbs = BoardId.create(bbs).toOption.get))
      val encoded = js.URIUtils.encodeURIComponent(bbs)
      assert(html.contains(s"href=\"/$encoded/SETTING.TXT\""))
      assert(html.contains(s"href=\"/$encoded/kako/\""))
      assert(html.contains(s"href=\"/test/read.cgi/$encoded/1800000001/\""))
      assert(html.contains(s"href=\"/admin/board?bbs=$encoded\""))
      assert(!html.contains("href=\"//evil.example"))
      assert(!html.contains("bbs=a&amp;b/"))
    }
  }

  test("勢い順でも全板共通スレの順序はレス数に影響されない") {
    val data =
      BbsSubjects.create("9000000001.dat<>共通少レス (1)\n1800000001.dat<>通常少レス (3)\n9240000001.dat<>共通多レス (999)\n1800000002.dat<>通常多レス (30)\n")
    val html = render(props.copy(subjects = data, sort = "speed"))
    assert(html.indexOf("共通少レス") < html.indexOf("共通多レス"))
    assert(html.indexOf("通常多レス") < html.indexOf("通常少レス"))
  }

  test("右サイドバーに最新スレッドと経過時間を出し、無ければ欄を出さない") {
    val thread = Thread(
      BoardId.create("news").toOption.get,
      ThreadKey.parse("1800000001").toOption.get,
      ThreadTitle.create("題名").toOption.get,
      None,
      12,
      0,
      0,
      ThreadStatus.Active,
      props.now.toLong - 120000
    )
    val html = render(props.copy(recent = Vector(thread)))
    assert(html.contains("<a href=\"/test/read.cgi/news/1800000001/\">題名 (12)</a><small> 2分</small>"), html)
    assert(html.contains("■ 最新スレッドたれ流し中。。。"))
    assert(!render(props).contains("たれ流し"))
  }

  test("全板共通スレの欄は、共通スレがあるときだけ出す") {
    assert(render(props).contains("全板共通スレ"))
    assert(!render(props.copy(subjects = BbsSubjects.create("1800000001.dat<>題名 (1)\n"))).contains("全板共通スレ"))
  }
}
