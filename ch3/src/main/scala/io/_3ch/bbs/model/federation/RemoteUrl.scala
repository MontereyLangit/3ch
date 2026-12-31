package io._3ch.bbs.model.federation

/**
  * 外部サーバのURLの検査
  */
object RemoteUrl {

  /** 受け付ける最大の文字数 */
  private val MaxLength = 2048

  private val Https = "https://([A-Za-z0-9.-]+(?::[0-9]{1,5})?)(?:[/?#][^\\s\"<>\\\\]*)?".r

  /**
    * URLのホスト名（標準でないポートを含む）を取り出します
    *
    * 利用者情報を含むURLなど、通信先を紛らわしくできる形は受け付けない
    *
    * @param url URL
    * @return 小文字のホスト名
    */
  def host(url: String): Option[String] = url match {
    case Https(host) if url.length <= MaxLength => Some(host.toLowerCase.stripSuffix(":443"))
    case _                                      => None
  }

  /**
    * 通信してよい外部サーバのURLかを判定します
    *
    * IPアドレス、ドットの無いホスト名、このサイト自身は拒否する
    *
    * @param url URL
    * @param site このサイト
    * @return 通信してよいか
    */
  def isFetchable(url: String, site: FederationSite): Boolean = host(url).exists { found =>
    val name = found.takeWhile(_ != ':')
    val labels = name.split("\\.", -1)
    found != site.host && labels.length >= 2 && labels.forall(_.nonEmpty) && !labels.lastOption.exists(_.forall(_.isDigit))
  }

  /**
    * 同じサーバのURLかを判定します
    *
    * @param left URL
    * @param right URL
    * @return 同じサーバか
    */
  def sameHost(left: String, right: String): Boolean = host(left).exists(host(right).contains)
}
