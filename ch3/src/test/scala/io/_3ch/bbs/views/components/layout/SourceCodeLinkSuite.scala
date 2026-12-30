package io._3ch.bbs.views.components.layout

import io._3ch.bbs.views.components.layout.SourceCodeLink

class SourceCodeLinkSuite extends munit.FunSuite {
  private val repo = "https://example.com/fork/3ch"
  private val sha = "0123456789abcdef0123456789abcdef01234567"

  test("変更のない既知の版は、その版のツリーへのリンクにする") {
    assertEquals(SourceCodeLink.href(repo, sha, modified = false), s"$repo/tree/$sha")
    assertEquals(SourceCodeLink.href(s"$repo/", sha, modified = false), s"$repo/tree/$sha")
    assertEquals(SourceCodeLink.label(sha, modified = false), "ソースコード (0123456)")
  }

  test("版が不明、または未コミットの変更があるときはリポジトリのトップを指す") {
    assertEquals(SourceCodeLink.href(repo, "", modified = false), repo)
    assertEquals(SourceCodeLink.href(repo, sha, modified = true), repo)
    assertEquals(SourceCodeLink.label("", modified = false), "ソースコード")
    assertEquals(SourceCodeLink.label(sha, modified = true), "ソースコード (0123456+)")
  }
}
