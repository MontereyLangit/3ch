package io._3ch.common.domain.identity

/** 識別子から見た投稿者の分類 */
enum PosterIdentity {

  /** ログイン済み。core はコアの生成元で、公開しない */
  case Account(core: String)

  /** 未ログイン */
  case Anonymous
}

/**
  * 描画した公開識別子
  *
  * @param slip 名前欄の括弧の中身。空なら括弧を付けない
  * @param id 日付欄に付ける ID 欄
  */
final case class PublicIdentifier(slip: String, id: Option[String])

object PublicIdentifier {

  /**
    * 派生値を使わずに決まる識別子を返します
    *
    * 名前欄のスリップも末尾も無く、コアも出さない場合が該当する
    * ハッシュが必要な場合は None
    *
    * @param policy 識別子の実効設定
    * @param poster 投稿者の分類
    * @return 識別子
    */
  def keyless(policy: IdentifierPolicy, poster: PosterIdentity): Option[PublicIdentifier] = {
    val needsCore = policy.idVisible && poster != PosterIdentity.Anonymous
    Option.when(policy.mode == SlipMode.Off && !needsCore) {
      PublicIdentifier("", Option.when(policy.idVisible)(PublicIdentifierFormat.id(None, "")))
    }
  }
}
