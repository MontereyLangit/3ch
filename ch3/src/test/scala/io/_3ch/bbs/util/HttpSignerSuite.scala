package io._3ch.bbs.util

import io._3ch.bbs.model.federation.{HttpSignature, SignedRequest}

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class HttpSignerSuite extends munit.FunSuite {

  test("署名したヘッダーを読み取って検証でき、本文か署名の対象が変わると失敗する") {
    val body = """{"type":"Follow"}"""
    for {
      key <- HttpSigner.generateKey()
      headers <- HttpSigner.signedHeaders("https://a.example/u#key", key.privateKey, "POST", "b.example", "/inbox?x=1", Some(body))
      values = headers.map((name, value) => name.toLowerCase -> value).toMap
      request = SignedRequest("POST", "/inbox?x=1", values.get, body)
      signature = HttpSignature.parse(values("signature")).get
      valid <- HttpSigner.verify(key.publicKey, signature.signature, signature.signedText(request, "b.example").get)
      otherHost <- HttpSigner.verify(key.publicKey, signature.signature, signature.signedText(request, "c.example").get)
      otherPath <- HttpSigner.verify(
        key.publicKey,
        signature.signature,
        signature.signedText(request.copy(path = "/inbox"), "b.example").get
      )
      digest <- HttpSigner.digest(body)
      broken <- HttpSigner.verify("broken", signature.signature, "x")
    } yield {
      assertEquals((valid, otherHost, otherPath, broken), (true, false, false, false))
      assertEquals(values("digest"), s"SHA-256=$digest")
      assertEquals(signature.keyId, "https://a.example/u#key")
      assert(!key.toString.contains(key.privateKey))
    }
  }

  test("必要なヘッダーに署名していなければ読まない") {
    def header(headers: String) = s"""keyId="https://a.example/k",algorithm="rsa-sha256",headers="$headers",signature="AAAA""""
    assert(HttpSignature.parse(header("(request-target) host date digest")).isDefined)
    assert(HttpSignature.parse(header("(request-target) host date")).isEmpty)
    assert(HttpSignature.parse(header("host date digest")).isEmpty)
    assert(HttpSignature.parse("""keyId="https://a.example/k",signature="AAAA"""").isEmpty)
  }

  test("日時は前後1時間まで許す") {
    val now = 1797724800000L
    assert(HttpSignature.isFresh("Sun, 20 Dec 2026 00:59:00 GMT", now))
    assert(!HttpSignature.isFresh("Sun, 20 Dec 2026 01:01:00 GMT", now))
    assert(!HttpSignature.isFresh("x", now))
  }
}
