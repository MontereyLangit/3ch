package io._3ch.bbs.handler

import io._3ch.bbs.model.posting.{FailureSite, FormSanitizer, ModerationDenial, PostField, PostingError, PostingStage}
import io._3ch.bbs.model.posting.moderation.{PostRateRejection, ThreadCreationRejection, ThreadCreationSettingError}
import io._3ch.common.model.posting.ThreadWriteRejection

/**
  * 投稿の拒否理由の文言
  */
object PostingText {

  /** スレ立てを通常規制かアカウント単位の規制で拒否する文言 */
  val threadCreationNarrow: String = "スレッドを立てすぎです。しばらく待ってから投稿してください。"

  /** キャップ以外が全板共通スレッドを立てようとしたときの文言 */
  val globalThreadCreateCapOnly: String = "全板共通スレッド(!924 / !900)は★(キャップ)のみ立てられます。"

  /** キャップ以外がキャップ専用の全板共通スレッドに書き込もうとしたときの文言 */
  val globalThreadCapOnly: String = "このスレッドは★(キャップ)のみ書き込めます。"

  /** 板の指定が不正なときの文言 */
  private val boardIncorrect = "板の指定が不正です。<br>\nThe board directory is incorrect..."

  private def fieldLabel(field: PostField): String = field match {
    case PostField.Subject => "サブジェクト"
    case PostField.Name    => "名前"
    case PostField.Mail    => "メールアドレス"
    case PostField.Message => "本文"
  }

  /**
    * スレ立て設定の誤りを管理画面と投稿エラーの文言にします
    *
    * @param reason 設定の誤り
    * @return 文言
    */
  def creationSettingsMessage(reason: ThreadCreationSettingError): String = reason match {
    case ThreadCreationSettingError.NonNegativeIntegerRequired(setting) => s"$setting は0以上の整数で指定してください。"
    case ThreadCreationSettingError.AboveMaximum(setting, maximum)      => s"$setting は $maximum 以下で指定してください。"
    case ThreadCreationSettingError.InvalidFormat(setting)              => s"$setting の形式が不正です。"
    case ThreadCreationSettingError.PositiveAsnRequired                 => "BBS_THREAD_JUNBAN_AS_ONLY のASNは1以上で指定してください。"
  }

  private def stageLabel(stage: PostingStage): String = stage match {
    case PostingStage.BoardSettings         => "getBoardSettings"
    case PostingStage.ThreadDataAndSettings => "getThreadDataAndThreadSettings"
    case PostingStage.ThreadWrite           => "updateThreadFile"
    case PostingStage.Subback               => "updateSubback"
    case PostingStage.Headline              => "updateHeadline"
  }

  /**
    * Thread DO が書き込みを拒否した理由の文言を返します
    *
    * 内部エラーの原因の欄に Error: を付けて出す
    *
    * @param rejection 拒否の理由
    * @return 文言
    */
  private def threadWriteMessage(rejection: ThreadWriteRejection): String = rejection match {
    case ThreadWriteRejection.Unavailable  => "このスレッドは停止・移動または削除されています。"
    case ThreadWriteRejection.DuplicateKey => "同じkeyのスレッドが存在します。"
    case ThreadWriteRejection.Missing      => "スレッドがありません。"
  }

  private def internal(stage: PostingStage, site: FailureSite, cause: String): String = {
    val label = stageLabel(stage)
    val description = if stage == PostingStage.ThreadWrite then "ログファイルに書けませんでした。" else "不明なエラーが発生しました。"
    s"$label error. $description(${site.clock.label}:${site.time} bbs:${site.bbs} key:${site.key} number:${site.number} errmsg:$label->$cause)<br>このメッセージをコピペして、運用情報板で報告していただけるとありがたいです。"
  }

  /**
    * 拒否理由をエラー画面の文言にします
    *
    * @param error 拒否理由
    * @return 文言
    */
  def message(error: PostingError): String = error match {
    case PostingError.Burned                  => "アクセス規制中です。"
    case PostingError.Authentication          => "認証を確認してください。"
    case PostingError.MinimumLevel(n)         => s"書き込みにはLv$n 以上が必要です。"
    case PostingError.MethodNotPost           => "POST メソッドを使ってください。<br>\nRecieve GET METHOD"
    case PostingError.BrokenBody(contentType) => "送信された内容が破損しています。->" + FormSanitizer.sanitize(contentType) + "<br>\nBroken request body. "
    case PostingError.InvalidReferer(referer) => "ERROR: あなた騙されてますよ？->" + FormSanitizer.sanitize(referer) + "<br>\nReferer is invalid."
    case PostingError.InvalidUserAgent(ua)    => "ERROR: ブラウザ変ですよん。(ua)<br>UserAgent: " + FormSanitizer.sanitize(ua) +
        "<br>\nUserAgent is invalid."
    case PostingError.ProxyHeader(clientIp) => "変な情報が送られて来ました。<br>Client_IP: " + FormSanitizer.sanitize(clientIp)
    case PostingError.NoSubmit              => "書き込みボタンを押忍べし<br>\nNo submit"
    case PostingError.SjisFromWeb           =>
      "書き込みボタンを押忍べし<br>2ch専用ブラウザからの書き込みでこのエラーが出た場合、お使いの専用ブラウザはMonazilla/1.00で始まるUserAgentを使用していません。<br>認証時の問題などもありますので、2ch専用ブラウザではMonazilla/1.00で始まるUserAgentを使用してください。<br>(Monazilla/1.00以外のUserAgentでsubmit=%E6%9B%B8…でない場合にこのエラーが出ます。)<br>\n&apos;Submit&apos; must require &apos;書&apos; with Web browser&apos;s post."
    case PostingError.ForbiddenReference(field) => fieldLabel(field) + "に使えない文字参照（&amp;#…;）が含まれています。取り除いてから書き込んでください。"
    case PostingError.ForbiddenBoard            => boardIncorrect
    case PostingError.EmptyMessage              => "本文がありません！"
    case PostingError.MissingSubject(key)       => "subjectが存在しないかキー情報が不正です。key=" + key + "<br>\nThe subject is empty and key is wrong."
    case PostingError.InvalidTime(time)         => "ブラウザ変ですよん。(time)<br>\ntime is empty. time=" + time
    case PostingError.InvalidKey                => "キー情報が不正です。"
    case PostingError.FieldTooLong(field, length, limit)               => s"${fieldLabel(field)}が長すぎます！($length/$limit)"
    case PostingError.TooManyLines(lines, limit)                       => s"改行が多すぎます！($lines/$limit)"
    case PostingError.Closed                                           => "この板・スレッドは停止されています。"
    case PostingError.ThreadMissing(logFile)                           => "該当するスレッドがありません。" + logFile
    case PostingError.ThreadFull                                       => "このスレッドは1000を超えたのでもう書けません。"
    case PostingError.DuplicateKey                                     => "別の人が同時刻にスレッドを立てようとしています。ごめんなさい。"
    case PostingError.Moderated(ModerationDenial.Tor)                  => "変なホスト規制中！！ Tor is not allowed."
    case PostingError.Moderated(ModerationDenial.BrokenRules)          => "規制設定に問題があります。管理者にお問い合わせください。"
    case PostingError.Moderated(ModerationDenial.NgWord)               => "NGワード禁止！"
    case PostingError.Moderated(ModerationDenial.TateDame)             => "このホストではスレッドを立てられません。"
    case PostingError.Moderated(ModerationDenial.Host)                 => "アクセス規制中です！！"
    case PostingError.GlobalThreadCreateCapOnly                        => globalThreadCreateCapOnly
    case PostingError.GlobalThreadCapOnly                              => globalThreadCapOnly
    case PostingError.InvalidCreationSettings(reason)                  => creationSettingsMessage(reason)
    case PostingError.ThreadCreation(ThreadCreationRejection.Interval) => "のんびり行きましょ。この板スレッド立ち杉。"
    case PostingError.ThreadCreation(ThreadCreationRejection.Title)    => "すでに同じタイトルのスレッドが投稿されています。"
    case PostingError.ThreadCreation(ThreadCreationRejection.Network)  => "このホストでは、しばらくスレッドが立てられません。<br>またの機会にどうぞ。。。"
    case PostingError.ThreadCreation(ThreadCreationRejection.Device)   => "この端末では、しばらくスレッドが立てられません。またの機会にどうぞ。"
    case PostingError.ThreadCreation(ThreadCreationRejection.Account | ThreadCreationRejection.Ip)    => threadCreationNarrow
    case PostingError.PostRate(PostRateRejection.Caution(count))                                      => s"SMB48:Caution 連投禁止！(${count}回)"
    case PostingError.PostRate(PostRateRejection.Violation(count, listed, timeclose, hours, seconds)) =>
      s"SMB48:Violation 最長${hours}時間ほど書けません。(wait $seconds sec.) $count+$listed/$timeclose"
    case PostingError.PostRate(PostRateRejection.SmbWait(seconds)) => s"SMB48: もう少し待ってから書き込んでください。(あと $seconds 秒)"
    case PostingError.PostRate(PostRateRejection.Samba24(seconds)) => s"Samba24 で規制中です。(あと $seconds 秒) しばらく待ってから投稿してください。"
    case PostingError.PostRate(PostRateRejection.Fr(seconds))      => s"広域連投規制中です。(あと $seconds 秒) しばらく待ってから投稿してください。"
    case PostingError.PostRate(PostRateRejection.ThreadRentou)     => "このスレッドへの連続投稿が多すぎます。しばらく待ってから投稿してください。"
    case PostingError.ArchiveConflict(target, site)                =>
      s"updateSubback error. 板飛びそうなので、またの機会にどうぞ。。。(${site.clock.label}:${site.time} bbs:${site.bbs} key:${site.key} number:${site.number} errmsg:updateSubback->${target}_update_conflicted!)"
    case PostingError.ThreadRefused(rejection, site) => internal(PostingStage.ThreadWrite, site, "Error: " + threadWriteMessage(rejection))
    case PostingError.Internal(stage, site, cause)   => internal(stage, site, cause)
  }
}
