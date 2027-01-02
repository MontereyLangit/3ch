package io._3ch.ch3.service.posting

import munit.FunSuite
import io._3ch.ch3.external.web.TextEncoder
import io._3ch.ch3.util.SjisEncoding
import io._3ch.ch3.model.posting.{PostField, PostingError}
import io._3ch.ch3.common.model.posting.PostForm

import scala.scalajs.js
import scala.scalajs.js.typedarray.Uint8Array

/** bbs.cgi の文字コードの判定と、フォームの復号を確かめる */
class PostingFormDecoderSuite extends FunSuite {
  private def sjis(fields: (String, String)*): Uint8Array = {
    def encode(v: String): String = {
      val bytes = SjisEncoding.encode(v)
      (0 until bytes.length).map(i => f"%%${bytes(i).toInt & 0xff}%02X").mkString
    }
    new TextEncoder().encode((fields :+ ("submit" -> "書き込む")).map((k, v) => s"$k=${encode(v)}").mkString("&"))
  }

  private def decoded(body: Uint8Array, isMonazilla: Boolean = false): PostForm =
    PostingFormDecoder.decode(body, isMonazilla).fold(left => fail(s"rejected: $left"), identity)

  test("同じ名前の項目は後勝ち、値の 2 個目以降の = は捨てる") {
    val body = new TextEncoder().encode("MESSAGE=first&MESSAGE=a=b&submit=%E6%9B%B8")
    assertEquals(decoded(body).message, "a")
  }

  test("submit が無ければ NoSubmit、Web からの Shift_JIS は SjisFromWeb") {
    assertEquals(
      PostingFormDecoder.decode(new TextEncoder().encode("MESSAGE=x"), isMonazilla = false),
      Left(PostingError.NoSubmit -> PostForm())
    )
    assertEquals(
      PostingFormDecoder.decode(sjis("MESSAGE" -> "x"), isMonazilla = false),
      Left(PostingError.SjisFromWeb -> PostForm(isSJIS = true))
    )
  }

  test("Monazilla の Shift_JIS は復号する") {
    val form = decoded(sjis("MESSAGE" -> "日本語", "FROM" -> "名前"), isMonazilla = true)
    assertEquals(form.message, "日本語")
    assertEquals(form.name, "名前")
    assert(form.isSJIS)
  }

  test("UTF-8の復号後にHTML整形を行い、+は空白、%2Bは+にする") {
    val body = new TextEncoder().encode("MESSAGE=%E6%97%A5%E6%9C%AC%E8%AA%9E%3C%26+%2B&FROM=%E5%90%8D%E5%89%8D!id&submit=%e6%9b%b8")
    val form = decoded(body)
    assertEquals(form.message, "日本語&lt;&amp; +")
    assertEquals((form.name, form.showId, form.isSJIS), ("名前", true, false))
  }

  test("UTF-8の不正percentは後の重複値で隠れず、submitの検査が復号に先行する") {
    val malformed = new TextEncoder().encode("MESSAGE=%GG&MESSAGE=ok&submit=%E6%9B%B8")
    intercept[js.JavaScriptException](PostingFormDecoder.decode(malformed, isMonazilla = false))
    val missingSubmit = new TextEncoder().encode("MESSAGE=%GG")
    assertEquals(PostingFormDecoder.decode(missingSubmit, isMonazilla = false), Left(PostingError.NoSubmit -> PostForm()))
    assertEquals(
      PostingFormDecoder.decode(new TextEncoder().encode("MESSAGE=%GG&submit=x"), isMonazilla = false),
      Left(PostingError.SjisFromWeb -> PostForm(isSJIS = true))
    )
  }

  test("Shift_JISの不正percentは文字として残す") {
    val body = new TextEncoder().encode("MESSAGE=%GG%2%41&submit=x")
    assertEquals(decoded(body, isMonazilla = true).message, "%GG%2A")
  }

  /** Web の UTF-8 と Monazilla の Shift_JIS の両方で復号する */
  private def both(fields: (String, String)*): Seq[Either[(PostingError, PostForm), PostForm]] = {
    val utf8 = (fields :+ ("submit" -> "書き込む")).map((k, v) => s"$k=${js.URIUtils.encodeURIComponent(v)}").mkString("&")
    Seq(
      PostingFormDecoder.decode(new TextEncoder().encode(utf8), isMonazilla = false),
      PostingFormDecoder.decode(sjis(fields*), isMonazilla = true)
    )
  }

  test("使えない数値文字参照は、整形したフォームを添えて拒否する。改行は、実際の改行も参照も <br> にする") {
    both("subject" -> "題名&#11;", "MESSAGE" -> "a<b").foreach { result =>
      assertEquals(
        result.left.map((error, form) => (error, form.message)),
        Left((PostingError.ForbiddenReference(PostField.Subject), "a&lt;b"))
      )
    }
    both("key" -> "1700000000", "subject" -> "題名&#11;", "MESSAGE" -> "a\r\nb").foreach { result =>
      assertEquals(result.map(_.message), Right("a<br>b"))
    }
    both("subject" -> "題名", "MESSAGE" -> "a\r\nb").foreach { result =>
      assertEquals(result.map(form => (form.subject, form.message)), Right(("題名", "a<br>b")))
    }
    both("subject" -> "題&#10;名", "FROM" -> "名&#13;&#10;前", "MESSAGE" -> "a&#13;&#10;b").foreach { result =>
      assertEquals(result.map(form => (form.subject, form.name, form.message)), Right(("題<br>名", "名<br>前", "a<br>b")))
    }
    both("key" -> "1700000000", "MESSAGE" -> "a&#8232;b").foreach { result =>
      assertEquals(result.left.map(_._1), Left(PostingError.ForbiddenReference(PostField.Message)))
    }
  }

  test("submit の検査は、使えない数値文字参照より先に出る") {
    assertEquals(
      PostingFormDecoder.decode(new TextEncoder().encode("MESSAGE=%26%2311%3B"), isMonazilla = false),
      Left(PostingError.NoSubmit -> PostForm())
    )
    assertEquals(
      PostingFormDecoder.decode(sjis("MESSAGE" -> "&#11;"), isMonazilla = false),
      Left(PostingError.SjisFromWeb -> PostForm(isSJIS = true))
    )
  }

  test("絵文字の数値文字参照は題名と本文でそのまま通す") {
    both("subject" -> "&#128512;", "MESSAGE" -> "&#x1F600;&#160;").foreach { result =>
      assertEquals(result.map(form => (form.subject, form.message)), Right(("&#128512;", "&#x1F600;&#160;")))
    }
  }
}
