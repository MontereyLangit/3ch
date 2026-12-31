package io._3ch.bbs.views.components.layout

class FooterComponentSuite extends munit.FunSuite {
  private val repo = "https://example.com/fork/3ch"
  private val sha = "0123456789abcdef0123456789abcdef01234567"

  test("コミットが分かり、コミットしていない変更が無ければ、そのコミットのツリーへのリンクにする") {
    assertEquals(FooterComponent.sourceUrl(repo, sha, modified = false), s"$repo/tree/$sha")
    assertEquals(FooterComponent.sourceUrl(s"$repo/", sha, modified = false), s"$repo/tree/$sha")
  }

  test("版が不明、または未コミットの変更があるときはリポジトリのトップを指す") {
    assertEquals(FooterComponent.sourceUrl(repo, "", modified = false), repo)
    assertEquals(FooterComponent.sourceUrl(repo, sha, modified = true), repo)
  }
}
