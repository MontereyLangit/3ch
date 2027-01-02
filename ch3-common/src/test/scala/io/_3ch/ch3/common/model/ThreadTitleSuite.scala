package io._3ch.ch3.common.model

class ThreadTitleSuite extends munit.FunSuite {
  private def title(value: String): ThreadTitle = ThreadTitle.create(value).toOption.get

  test("登録ユーザーの作成者IDだけを除く") {
    assertEquals(title("題名 [転載禁止]").withCreator(Some("ID:abc+/12AR")).withoutCreator, title("題名 [転載禁止]"))
    assertEquals(title("題名 [転載禁止]").withoutCreator, title("題名 [転載禁止]"))
  }
}
