package io._3ch.ch3.common.model.federation

class FederationOptOutSuite extends munit.FunSuite {
  test("空白で区切った単語がsageなら連合なしで、大文字と小文字は区別しない") {
    Seq("sage", "SAGE", "foo sage", "sage foo", " Sage ", "foo\u3000sage").foreach(mail => assert(FederationOptOut.isRequested(mail), mail))
    Seq("", "nosage", "sage@example.com", "foo", "s age").foreach(mail => assert(!FederationOptOut.isRequested(mail), mail))
  }

  test("切り替えは、ほかの単語を残してsageだけを足し引きする") {
    assertEquals(
      Seq("", "nosage", "foo", "SAGE", "foo sage", "sage  foo Sage").map(FederationOptOut.toggle),
      Seq("sage", "nosage sage", "foo sage", "", "foo", "foo")
    )
  }
}
