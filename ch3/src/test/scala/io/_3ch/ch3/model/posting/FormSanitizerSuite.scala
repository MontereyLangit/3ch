package io._3ch.ch3.model.posting

import io._3ch.ch3.common.model.posting.CharReferences
import munit.FunSuite

/** フォーム値の整形と、名前欄のコマンドを確かめる */
class FormSanitizerSuite extends FunSuite {
  test("HTML 特殊文字をエスケープし、数値文字参照の & は残す（名前付き参照の & はエスケープする）") {
    val form = FormSanitizer.fromFields(Map("FROM" -> "a&b\"c<d>e'f", "MESSAGE" -> "&#65;&amp;x"))
    assertEquals(form.name, "a&amp;b&quot;c&lt;d&gt;e&apos;f")
    assertEquals(form.message, "&#65;&amp;amp;x")
  }

  test("タブは空白、改行は <br>、その他の制御文字と U+2028・U+2029 は除く") {
    val form = FormSanitizer.fromFields(Map("MESSAGE" -> "a\tb\u0001c\r\nd\re\nf\u007fg\u0085h\u009fi\u2028j\u2029k\u00a0l"))
    assertEquals(form.message, "a bc<br>d<br>e<br>fghijk\u00a0l")
  }

  test("改行の数値文字参照も <br> にし、CR と LF の組は実際の改行と混ざっていても 1 つにする") {
    Seq("&#10;", "&#13;", "&#x0A;", "&#X0d;", "&#0000000010;", "&#13;&#10;", "&#x0D;&#x0A;", "&#13;\n", "\r&#10;").foreach { text =>
      assertEquals(FormSanitizer.sanitize(s"a${text}b"), "a<br>b", text)
    }
    assertEquals(FormSanitizer.sanitize("a&#10;&#10;b&#10;&#13;c"), "a<br><br>b<br><br>c")
  }

  test("正しい形でない数値文字参照は & をエスケープする") {
    Seq("&#9733z;", "&#x2605g;", "&#10a;", "&#65z;", "&#x;", "&#zz;", "&#9733").foreach { text =>
      assertEquals(FormSanitizer.sanitize(text), "&amp;" + text.drop(1))
    }
  }

  test("& の後の文字を除いたり置き換えたりしても、新しい参照はできない") {
    val parts = Seq("&", "#", "x", "10", "11", "2605", ";", "\u0001", "\u2028", "\n", "\t", "z")
    val reference = ("&" + CharReferences.Syntax).r
    val texts = (1 to 5).foldLeft(Seq(""))((acc, _) => acc.flatMap(head => parts.map(head + _)))
    texts.filterNot(CharReferences.hasForbidden).foreach { text =>
      val sanitized = FormSanitizer.sanitize(text)
      assert(!CharReferences.hasForbidden(sanitized), text)
      assert(!reference.replaceAllIn(sanitized, "").contains("&#"), text)
    }
  }

  test("使えない参照がある欄を題名、名前、本文の順で返す。★ と ◆ は名前欄だけで調べる") {
    val bad = "&#11;"
    assertEquals(
      FormSanitizer.forbiddenField(Map("subject" -> bad, "FROM" -> bad, "MESSAGE" -> bad)),
      Some(PostField.Subject)
    )
    assertEquals(FormSanitizer.forbiddenField(Map("FROM" -> bad, "MESSAGE" -> bad)), Some(PostField.Name))
    assertEquals(FormSanitizer.forbiddenField(Map("MESSAGE" -> bad)), Some(PostField.Message))
    Seq("&#9733;", "&#x2605;", "&#009670;", "&#x25c6;").foreach { mark =>
      assertEquals(FormSanitizer.forbiddenField(Map("FROM" -> mark)), Some(PostField.Name), mark)
      assertEquals(FormSanitizer.forbiddenField(Map("subject" -> mark, "MESSAGE" -> mark, "mail" -> mark)), None, mark)
    }
    assertEquals(FormSanitizer.forbiddenField(Map("mail" -> bad, "submit" -> bad)), None)
    assertEquals(FormSanitizer.forbiddenField(Map("subject" -> "&#128512;", "FROM" -> "&#128512;", "MESSAGE" -> "&#128512;")), None)
  }

  test("題名を調べるのは、PostRouting が題名を残す key のときだけ") {
    Seq("", "abc", "-", "１", "1700000000", "a1b", "9241234567").foreach { key =>
      val fields = Map("bbs" -> "sample", "time" -> "1", "MESSAGE" -> "本文", "key" -> key)
      val checked = FormSanitizer.forbiddenField(fields + ("subject" -> "&#11;")).isDefined
      val routed = PostRouting.route(FormSanitizer.fromFields(fields + ("subject" -> "題名")), "1700000000")
      assertEquals(Right(checked), routed.map(_.subject.nonEmpty).left.map(_._1), key)
    }
  }

  test("改行はすべて空白なしの <br> になる") {
    assertEquals(FormSanitizer.fromFields(Map("MESSAGE" -> "1\n2\n3")).message, "1<br>2<br>3")
  }

  test("名前欄の ★◆＃ は ☆◇# に、メール欄の ＃ は # にする。名前の # 以降（旧トリップ）は捨てる") {
    val form = FormSanitizer.fromFields(Map("FROM" -> "★名◆前＃key＃2", "mail" -> "sage＃pass"))
    assertEquals(form.name, "☆名◇前")
    assertEquals(form.mail, "sage#pass")
    assertEquals(FormSanitizer.fromFields(Map("FROM" -> ("n#" + "k" * 2000))).name, "n")
  }

  test("名前は最初の # で切る（数値文字参照の # でも切れる）") {
    // KB-47: 正しい参照の # でも切れ、名前の絵文字が & になる
    assertEquals(FormSanitizer.fromFields(Map("FROM" -> "&#65;#key")).name, "&")
    assertEquals(FormSanitizer.fromFields(Map("FROM" -> "a&#x41#key")).name, "a&amp")
  }

  test("名前の # 以降は、行区切り文字を含んでいても捨てる") {
    Seq("\u2028", "\u2029", "\u0085").foreach { separator =>
      assertEquals(FormSanitizer.fromFields(Map("FROM" -> s"名前#key$separator")).name, "名前")
      assertEquals(FormSanitizer.fromFields(Map("FROM" -> s"名前#k${separator}ey")).name, "名前")
      assertEquals(FormSanitizer.forbiddenField(Map("FROM" -> s"&#9733;$separator")), Some(PostField.Name))
    }
    assertEquals(FormSanitizer.fromFields(Map("FROM" -> "&#9733z;")).name, "&amp")
  }

  test("名前欄の !id / !no と showid 欄を読み取る") {
    val form = FormSanitizer.fromFields(Map("FROM" -> " 名前!id !no "))
    assertEquals((form.name, form.showId, form.noNusi), ("名前", true, true))
    assertEquals(FormSanitizer.fromFields(Map("FROM" -> "名前", "showid" -> "1")).showId, true)
    assertEquals(FormSanitizer.fromFields(Map("FROM" -> "!idx")).showId, false)
  }
}
