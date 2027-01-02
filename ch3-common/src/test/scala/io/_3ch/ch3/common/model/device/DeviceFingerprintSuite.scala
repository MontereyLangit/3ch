package io._3ch.ch3.common.model.device

import io._3ch.ch3.common.golden.{GoldenFile, Json, JsonValue}
import munit.FunSuite

class DeviceFingerprintSuite extends FunSuite {
  private def decode(value: JsonValue): Option[ClientFingerprint] = {
    if (value.isNull) None
    else {
      val fields = value.asObj
      def text(key: String): String = fields.get(key).fold("")(_.asString)
      def integer(key: String, default: Int = 0): Int = fields.get(key).fold(default)(_.asInt)
      val dpr = fields.get("dpr").fold(1d) {
        case JsonValue.Num(number) => number
        case JsonValue.Str(number) => number.toDouble
        case other                 => fail(s"invalid DPR: $other")
      }
      val touch = fields.get("touch").contains(JsonValue.Bool(true))
      Some(ClientFingerprint(
        text("os"),
        integer("cores"),
        integer("ram"),
        text("screen"),
        dpr,
        integer("colorDepth", 24),
        text("webgl"),
        text("fonts"),
        touch,
        text("arch")
      ))
    }
  }

  test("原本の9軸・UTF-16・DPR丸めを固定表と照合する") {
    Json.parse(GoldenFile.readText("device-fingerprint-reference.json")).field("cases").asArr.foreach { row =>
      assertEquals(
        DeviceFingerprintHasher.hash(decode(row.field("fingerprint")), row.field("model").asString),
        row.field("expected").asString,
        row.field("name").asString
      )
    }
  }

  test("申告8軸が全欠損なら機種名だけでハッシュを作らない") {
    assertEquals(DeviceFingerprintHasher.hash(None, "Pixel 9"), "")
    assertEquals(DeviceFingerprintHasher.hash(ClientFingerprint(ram = 8, os = "iPhone"), "Pixel 9"), "")
    val values = Vector(
      ClientFingerprint(screen = "393x852"),
      ClientFingerprint(dpr = 3),
      ClientFingerprint(cores = 6),
      ClientFingerprint(touch = true),
      ClientFingerprint(colorDepth = 30),
      ClientFingerprint(arch = "iPhone"),
      ClientFingerprint(fonts = "101"),
      ClientFingerprint(webgl = "Apple GPU")
    )
    values.foreach(fp => assertEquals(DeviceFingerprintHasher.hash(fp).length, 18))
  }

  test("Apple GPUとタッチはUAやヒントより先に粒度を決める") {
    val ios = ClientFingerprint(os = "iPhone", touch = true, webgl = "Apple GPU")
    assertEquals(DeviceGranularity.detect(Some(ios), ClientHints(platform = "Windows")), DeviceGranularity.Class)
    assertEquals(DeviceGranularity.detect(Some(ios.copy(os = "custom"))), DeviceGranularity.Class)
    assertEquals(DeviceGranularity.detect(Some(ios.copy(webgl = "Adreno"))), DeviceGranularity.Personal)
    assertEquals(DeviceGranularity.detect(Some(ios.copy(webgl = "")), ClientHints(platform = "iPadOS")), DeviceGranularity.Class)
    assertEquals(DeviceGranularity.detect(Some(ios.copy(webgl = "")), ClientHints(platform = "Android")), DeviceGranularity.Personal)
    assertEquals(DeviceGranularity.detect(Some(ClientFingerprint(webgl = "Adreno"))), DeviceGranularity.Unknown)
    assertEquals(DeviceGranularity.detect(Some(ClientFingerprint(os = "Macintosh", webgl = "Apple M2"))), DeviceGranularity.Personal)
    assertEquals(DeviceGranularity.detect(Some(ClientFingerprint(os = "Macintosh", touch = true))), DeviceGranularity.Class)
  }

  test("実在しない組み合わせと、ヘッダーとの矛盾を区別する") {
    val windows = ClientFingerprint(os = "Mozilla/5.0 (Windows NT 10.0)", arch = "Win32", webgl = "GeForce RTX 3080")
    assertEquals(DeviceFingerprintCheck.check(windows, ClientHints(platform = "Windows"), windows.os), None)
    assertEquals(
      DeviceFingerprintCheck.check(windows.copy(os = "Macintosh"), ClientHints(), "Macintosh"),
      Some(DeviceRejection.Fingerprint)
    )
    assertEquals(
      DeviceFingerprintCheck.check(windows, ClientHints(platform = "macOS"), windows.os),
      Some(DeviceRejection.DeclarationMismatch)
    )
    assertEquals(DeviceFingerprintCheck.check(windows, ClientHints(), "curl/8"), Some(DeviceRejection.DeclarationMismatch))
    assert(DeviceInfo("Android", "Android mobile", "Radeon RX 6800").isLogicalMismatched)
    assert(!DeviceInfo("Windows", "desktop", "GeForce RTX 3080").isLogicalMismatched)
  }
}
