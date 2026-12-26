package io._3ch.common.domain.posting.command

import io._3ch.common.domain.BbsSettings

/** コマンドを書いた投稿者の立場。owner はスレ立て人（ログイン中のスレ立てを含む）、lv は実効 Lv */
final case class CommandActor(owner: Boolean, staff: Boolean, lv: Int)

/** コマンドを書いた投稿を拒否する理由。code は投稿の拒否理由の識別子に使う */
enum CommandRejection(val code: String) {
  case Malformed extends CommandRejection("command:malformed")
  case UnknownSetting(key: String) extends CommandRejection("command:unknown-setting")
  case InvalidValue(key: ThreadSettingKey, value: String) extends CommandRejection("command:invalid-value")

  /** 同じキーに異なる値がある */
  case Conflict(key: ThreadSettingKey) extends CommandRejection("command:conflict")
  case TooMany extends CommandRejection("command:too-many")

  /** スレ立て人ではない staff が、staff としては変えられないキーを書いた */
  case StaffUnavailable(key: ThreadSettingKey) extends CommandRejection("command:staff-unavailable")
}

/** コマンドの列を判定した結果 */
enum CommandOutcome {

  /** コマンドが無いか、投稿者に権限が無い。普通の本文として扱う */
  case Ignored

  /** レスを保存するときに当てる変更。キーごとに 1 つで、書かれた順 */
  case Changes(changes: List[ThreadSettingChange])

  /** 投稿ごと拒否する */
  case Rejected(rejection: CommandRejection)
}

/** コマンドを使えるのはスレ立て人と staff だけで、誤りが 1 つでもあれば何も当てない */
object ThreadCommandPolicy {

  /**
    * コマンドの列と投稿者の立場から、当てる変更を決める。
    * 数の上限を最初に見て、続けて書かれた順に語を検証し、すべて正しければ最後に同じキーの食い違いを見る
    * @param board スレ設定を重ねる前の板設定
    */
  def decide(directives: List[CommandDirective], actor: CommandActor, board: BbsSettings): CommandOutcome =
    if (directives.isEmpty || !(actor.owner || actor.staff)) CommandOutcome.Ignored
    else if (directives.lengthIs > CommandBlock.MaxDirectives) CommandOutcome.Rejected(CommandRejection.TooMany)
    else {
      val (rejections, changes) = directives.partitionMap(change(_, actor, board))
      val distinct = changes.distinct
      rejections.headOption
        .orElse(distinct.diff(distinct.distinctBy(_.key)).headOption.map(change => CommandRejection.Conflict(change.key)))
        .fold(CommandOutcome.Changes(distinct))(CommandOutcome.Rejected(_))
    }

  private def change(directive: CommandDirective, actor: CommandActor, board: BbsSettings): Either[CommandRejection, ThreadSettingChange] =
    directive match {
      case CommandDirective.Malformed          => Left(CommandRejection.Malformed)
      case CommandDirective.Setting(name, raw) => for {
          key <- ThreadSettingRegistry.key(name).toRight(CommandRejection.UnknownSetting(name))
          definition = ThreadSettingRegistry.definition(key)
          staffRule = definition.staff.filter(_ => actor.staff)
          rule <- staffRule.orElse(Option.when(actor.owner)(definition.owner)).toRight(CommandRejection.StaffUnavailable(key))
          value <- ThreadSettingRegistry.parseValue(key, raw).toRight(CommandRejection.InvalidValue(key, raw))
        } yield ThreadSettingChange(key, if (staffRule.isDefined) value else limited(value, actor.lv), rule, board.get(key.name))
    }

  /** スレ立て人が求められる Lv は自分の Lv まで */
  private def limited(value: ThreadSettingValue, lv: Int): ThreadSettingValue = value match {
    case ThreadSettingValue.Level(level) => ThreadSettingValue.Level(math.min(level, lv))
    case other                           => other
  }
}
