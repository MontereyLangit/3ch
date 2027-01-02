package io._3ch.ch3.model.posting

import io._3ch.ch3.model.posting.moderation.PostRateFinding

/** 連投規制の試行モードで拒否しなかった判定。ip と shiki はソルト付きハッシュ */
final case class PostRateObservation(bbs: String, key: String, number: Int, findings: Seq[PostRateFinding], ip: String, shiki: String)
