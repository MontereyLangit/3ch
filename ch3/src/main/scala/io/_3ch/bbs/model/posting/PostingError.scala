package io._3ch.bbs.model.posting

import io._3ch.bbs.model.posting.moderation.{PostRateRejection, ThreadCreationRejection, ThreadCreationSettingError}
import io._3ch.common.model.posting.ThreadWriteRejection

/**
  * 文字数や文字参照を検査する入力欄
  *
  * @param code 欄の識別子
  */
enum PostField(val code: String) {
  case Subject extends PostField("subject")
  case Name extends PostField("name")
  case Mail extends PostField("mail")
  case Message extends PostField("message")
}

/**
  * deny.cgi・ngwords.cgi などの規制で拒否した理由
  *
  * @param code 理由の識別子
  */
enum ModerationDenial(val code: String) {
  case Tor extends ModerationDenial("tor")
  case BrokenRules extends ModerationDenial("rules")
  case NgWord extends ModerationDenial("ngword")
  case TateDame extends ModerationDenial("tatedame")
  case Host extends ModerationDenial("host")
}

/**
  * 内部エラーが起きた投稿処理の段階
  *
  * @param code 段階の識別子
  */
enum PostingStage(val code: String) {
  case BoardSettings extends PostingStage("get-board-settings")
  case ThreadDataAndSettings extends PostingStage("get-thread-data-and-thread-settings")
  case ThreadWrite extends PostingStage("update-thread-file")
  case Subback extends PostingStage("update-subback")
  case Headline extends PostingStage("update-headline")
}

/**
  * 内部エラーの文言に出す時刻の種類
  *
  * @param label 文言に出す時刻の名前
  */
enum FailureClock(val label: String) {
  case Time extends FailureClock("time")
  case Unixtime extends FailureClock("unixtime")
}

/**
  * 内部エラーが起きたときの時刻、板、スレキー、レス番号
  *
  * @param clock 時刻の種類
  * @param time 時刻（設定されていなければ undefined）
  * @param bbs 板の名前
  * @param key スレキー
  * @param number レス番号
  */
final case class FailureSite(clock: FailureClock, time: String, bbs: String, key: String, number: String)

/**
  * 投稿の拒否理由
  *
  * 文言は持たず、code で種別を英小文字の識別子にする
  */
enum PostingError {
  case Burned
  case Authentication

  /**
    * Lvが足りない
    *
    * @param required 必要なLv
    */
  case MinimumLevel(required: Int)
  case MethodNotPost

  /**
    * フォーム本文の形式が違う
    *
    * @param contentType 受信した Content-Type
    */
  case BrokenBody(contentType: String)

  /**
    * referer が許可した形でない
    *
    * @param referer 受信した referer
    */
  case InvalidReferer(referer: String)

  /**
    * User-Agent が使えない形
    *
    * @param userAgent 受信した User-Agent
    */
  case InvalidUserAgent(userAgent: String)

  /**
    * Client-IP ヘッダが付いている
    *
    * @param clientIp ヘッダの値
    */
  case ProxyHeader(clientIp: String)
  case NoSubmit
  case SjisFromWeb

  /**
    * 使えない数値文字参照を含む投稿
    *
    * @param field 参照が含まれる欄
    */
  case ForbiddenReference(field: PostField)
  case ForbiddenBoard
  case EmptyMessage

  /**
    * スレ立てにスレタイが無い
    *
    * @param key 投稿されたスレキー
    */
  case MissingSubject(key: String)

  /**
    * 投稿の時刻が不正
    *
    * @param time 投稿された時刻
    */
  case InvalidTime(time: String)
  case InvalidKey

  /**
    * 入力欄が長すぎる
    *
    * @param field 入力欄
    * @param length 入力の長さ
    * @param limit 文言に出す上限（設定値の文字列そのもので、無ければ既定値）
    */
  case FieldTooLong(field: PostField, length: Int, limit: String)

  /**
    * 本文の行数（<br> で数える）が多すぎる
    *
    * @param lines 行数
    * @param limit 文言に出す上限
    */
  case TooManyLines(lines: Int, limit: String)
  case Closed

  /**
    * 返信先のスレが無い
    *
    * @param logFile 文言に出す旧ログのパス
    */
  case ThreadMissing(logFile: String)
  case ThreadFull

  /** 同じ key のスレが同時に立った */
  case DuplicateKey
  case GlobalThreadCreateCapOnly
  case GlobalThreadCapOnly

  /**
    * deny.cgi などの規制による拒否
    *
    * @param denial 拒否した規制
    */
  case Moderated(denial: ModerationDenial)

  /**
    * スレ立て規制の設定が不正
    *
    * @param reason 不正の内容
    */
  case InvalidCreationSettings(reason: ThreadCreationSettingError)

  /**
    * スレ立て規制による拒否
    *
    * @param rejection 拒否理由
    */
  case ThreadCreation(rejection: ThreadCreationRejection)

  /**
    * 連投規制による拒否
    *
    * @param rejection 拒否理由
    */
  case PostRate(rejection: PostRateRejection)

  /**
    * 過去ログ目次の書き込みが ETag の競合で失敗した
    *
    * @param target 文言に出す対象名
    * @param site 失敗した位置
    */
  case ArchiveConflict(target: String, site: FailureSite)

  /**
    * Thread DO が書き込みを拒否した
    *
    * 文言は内部エラーと同じ形
    *
    * @param rejection 拒否理由
    * @param site 失敗した位置
    */
  case ThreadRefused(rejection: ThreadWriteRejection, site: FailureSite)

  /**
    * 処理の途中で起きた例外
    *
    * @param stage 処理の段階
    * @param site 失敗した位置
    * @param cause 例外の文字列
    */
  case Internal(stage: PostingStage, site: FailureSite, cause: String)

  /**
    * 拒否理由の識別子を返します
    *
    * @return 「種別:詳細」の形の文字列
    */
  def code: String = this match {
    case Burned                      => "access:burned"
    case Authentication              => "auth:required"
    case MinimumLevel(_)             => "auth:level"
    case MethodNotPost               => "request:method"
    case BrokenBody(_)               => "request:content-type"
    case InvalidReferer(_)           => "request:referer"
    case InvalidUserAgent(_)         => "request:user-agent"
    case ProxyHeader(_)              => "request:client-ip"
    case NoSubmit                    => "form:no-submit"
    case SjisFromWeb                 => "form:sjis-from-web"
    case ForbiddenReference(field)   => s"form:reference:${field.code}"
    case ForbiddenBoard              => "form:board"
    case EmptyMessage                => "form:empty-message"
    case MissingSubject(_)           => "form:subject"
    case InvalidTime(_)              => "form:time"
    case InvalidKey                  => "form:key"
    case FieldTooLong(field, _, _)   => s"size:${field.code}"
    case TooManyLines(_, _)          => "size:lines"
    case Closed                      => "thread:closed"
    case ThreadMissing(_)            => "thread:missing"
    case ThreadFull                  => "thread:full"
    case DuplicateKey                => "thread:duplicate-key"
    case GlobalThreadCreateCapOnly   => "global-thread:create-cap-only"
    case GlobalThreadCapOnly         => "global-thread:cap-only"
    case Moderated(denial)           => s"moderation:${denial.code}"
    case InvalidCreationSettings(_)  => "thread-creation:settings"
    case ThreadCreation(rejection)   => rejection.code
    case PostRate(rejection)         => rejection.code
    case ArchiveConflict(_, _)       => "internal:archive-conflict"
    case ThreadRefused(rejection, _) => rejection.code
    case Internal(stage, _, _)       => "internal:" + stage.code
  }
}
