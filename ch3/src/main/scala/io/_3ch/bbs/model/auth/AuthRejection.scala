package io._3ch.bbs.model.auth

/**
  * 認証、登録、認証手段の変更を受け付けない理由
  *
  * @param code ログに保存し、APIの応答に使う値
  */
enum AuthRejection(val code: String) {

  /** 試行が多すぎる */
  case RateLimited extends AuthRejection("rate_limited")

  /** User-Agentが無い */
  case UserAgentMissing extends AuthRejection("user_agent_missing")
}
