package io._3ch.bbsclient.islands.components.account

import org.scalajs.dom
import scala.scalajs.js
import scala.util.Try

/**
  * 端末情報コレクタ
  *
  * 認証時にフィンガープリントから端末情報を取得する
  * 取得できない項目は既定値にする
  * Client-ID認証とメールでの登録を送信するときだけ呼び、OAuthを選んだ利用者には使わないこと
  */
private[bbsclient] object DeviceFingerprintCollector {

  /** 有無を調べるフォントの候補 */
  private final val FontCandidates = Vector(
    "MS Gothic",
    "MS Mincho",
    "Meiryo",
    "Yu Gothic",
    "Hiragino Kaku Gothic ProN",
    "Hiragino Mincho ProN",
    "Noto Sans CJK JP",
    "Osaka",
    "Segoe UI",
    "Roboto",
    "Arial",
    "Courier New",
    "Georgia",
    "Tahoma",
    "Verdana"
  )

  /** 候補の有無を判定する基準の総称フォント */
  private final val FontBaseFamilies = Vector("monospace", "sans-serif", "serif")

  /** 幅を計測する文字列 */
  private final val FontProbeText = "mmmmmmmmmmlliWWMMWW漢字ぁアg"

  /** 幅を計測するときの文字の大きさ */
  private final val FontProbeSize = "72px"

  private def navigatorNumber(name: String, default: Double): Double = Try {
    val raw = dom.window.navigator.asInstanceOf[js.Dynamic].selectDynamic(name)
    number(raw, default)
  }.getOrElse(default)

  private def number(raw: js.Any, default: Double): Double =
    if (js.typeOf(raw) == "number" && raw.asInstanceOf[Double].isFinite) raw.asInstanceOf[Double] else default

  private def renderer(): String = Try {
    val canvas = dom.document.createElement("canvas").asInstanceOf[dom.HTMLCanvasElement]
    val gl = Option(canvas.getContext("webgl")).orElse(Option(canvas.getContext("experimental-webgl")))
    gl.fold("") { dynamic =>
      val extension = dynamic.getExtension("WEBGL_debug_renderer_info")
      if (extension == null || js.isUndefined(extension)) ""
      else dynamic.getParameter(extension.UNMASKED_RENDERER_WEBGL).asInstanceOf[String]
    }
  }.getOrElse("")

  /**
    * 候補のフォントを保持しているか返します
    *
    * 候補の順序、計測する文字列、サイズは、端末ハッシュの材料として仕様で決まっている
    * canvasを使えなければ空文字列
    *
    * @return 候補順の有無を示す文字列（1はあり、0はなし）
    */
  private def fonts(): String = Try {
    val canvas = dom.document.createElement("canvas").asInstanceOf[dom.HTMLCanvasElement]
    Option(canvas.getContext("2d")).fold("") { raw =>
      val context = raw.asInstanceOf[dom.CanvasRenderingContext2D]
      def measure(font: String): Double = {
        context.font = font
        context.measureText(FontProbeText).width
      }
      val baseWidths = FontBaseFamilies.map(family => measure(s"$FontProbeSize $family"))
      FontCandidates.map { candidate =>
        val available = FontBaseFamilies.zipWithIndex.exists { (family, index) =>
          measure(s"$FontProbeSize '$candidate',$family") != baseWidths(index)
        }
        if (available) '1' else '0'
      }.mkString
    }
  }.getOrElse("")

  /**
    * 認証用の端末情報を採取します
    *
    * osはnavigator.userAgent、archはnavigator.platformをそのまま送る
    *
    * @return 認証APIに送る端末情報
    */
  def collect(): js.Object = js.Dynamic.literal(
    os = Try(dom.window.navigator.userAgent).getOrElse(""),
    cores = navigatorNumber("hardwareConcurrency", 0).toInt,
    ram = navigatorNumber("deviceMemory", 0).toInt,
    screen = Try(s"${dom.window.screen.width}x${dom.window.screen.height}").getOrElse(""),
    dpr = Try(number(dom.window.asInstanceOf[js.Dynamic].devicePixelRatio, 1d)).getOrElse(1d),
    colorDepth = Try(number(dom.window.screen.asInstanceOf[js.Dynamic].colorDepth, 24).toInt).getOrElse(24),
    webgl = renderer(),
    fonts = fonts(),
    touch = navigatorNumber("maxTouchPoints", 0) > 0,
    arch = Try(Option(dom.window.navigator.platform).getOrElse("")).getOrElse("")
  )
}
