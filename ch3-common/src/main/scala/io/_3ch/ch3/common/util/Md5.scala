package io._3ch.ch3.common.util

import java.nio.charset.StandardCharsets

/**
  * MD5
  *
  * 本文の照合だけに使う
  * 衝突を作れるので、認証や署名には使わないこと
  */
object Md5 {
  private val Shifts = Vector(Vector(7, 12, 17, 22), Vector(5, 9, 14, 20), Vector(4, 11, 16, 23), Vector(6, 10, 15, 21))

  private val Sines: Array[Int] = Array.tabulate(64)(i => math.floor(math.abs(math.sin(i + 1.0)) * 4294967296.0).toLong.toInt)

  /**
    * UTF-8 の文字列の MD5 を返します
    *
    * @param text 文字列
    * @return 小文字の16進32文字
    */
  def hex(text: String): String = {
    val bytes = text.getBytes(StandardCharsets.UTF_8)
    val blocks = (bytes.length + 8) / 64 + 1
    val padded = Array.fill[Byte](blocks * 64)(0)
    bytes.copyToArray(padded)
    padded(bytes.length) = 0x80.toByte
    (0 until 8).foreach(i => padded(padded.length - 8 + i) = (bytes.length * 8L >>> (8 * i)).toByte)
    val words = Array.tabulate(blocks * 16)(w => (0 until 4).foldLeft(0)((word, i) => word | (padded(w * 4 + i) & 0xff) << (8 * i)))
    val (a, b, c, d) = (0 until blocks).foldLeft((0x67452301, 0xefcdab89, 0x98badcfe, 0x10325476)) { (state, block) =>
      val mixed = (0 until 64).foldLeft(state)((current, i) => step(current, i, words, block * 16))
      (state._1 + mixed._1, state._2 + mixed._2, state._3 + mixed._3, state._4 + mixed._4)
    }
    Vector(a, b, c, d).map(word => f"${Integer.reverseBytes(word)}%08x").mkString
  }

  private def step(state: (Int, Int, Int, Int), i: Int, words: Array[Int], offset: Int): (Int, Int, Int, Int) = {
    val (a, b, c, d) = state
    val (mixed, index) = i / 16 match {
      case 0 => (b & c | ~b & d, i)
      case 1 => (d & b | ~d & c, (5 * i + 1) % 16)
      case 2 => (b ^ c ^ d, (3 * i + 5) % 16)
      case _ => (c ^ (b | ~d), 7 * i % 16)
    }
    (d, b + Integer.rotateLeft(a + mixed + Sines(i) + words(offset + index), Shifts(i / 16)(i % 4)), b, c)
  }
}
