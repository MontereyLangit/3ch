package io._3ch.bbs.durable.codec

import io._3ch.bbs.domain.posting.ThreadPosting
import io._3ch.bbs.domain.posting.moderation.PostRateFinding
import io._3ch.bbs.external.cloudflare.ThreadAddResult
import io._3ch.common.domain.account.Phoebe
import io._3ch.common.domain.posting.{PhoebeAdmission, SageInput}
import io._3ch.common.domain.posting.command.{ChangeRule, CommandBlock, ThreadSettingChange, ThreadSettingRegistry}
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/** Thread.addRes の引数 posting の変換。RPC ではプレーンオブジェクトのまま渡し、真偽は JavaScript の真偽判定で読む */
object PostingCodec {

  /** 投稿の付帯情報を RPC 引数にする */
  def encode(posting: ThreadPosting): js.Dynamic = js.Dynamic.literal(
    bbs = posting.bbs.orUndefined,
    key = posting.key.orUndefined,
    title = posting.title.orUndefined,
    sageInput = posting.sage.map(s =>
      js.Dynamic.literal(
        mail = s.mailSage,
        unixtime = s.unixtime,
        roll = s.roll,
        boardForceSage = s.boardForceSage.orUndefined,
        boardLive = s.boardLive.orUndefined
      )
    ).orUndefined,
    maxThreads = posting.maxThreads.orUndefined,
    create = posting.create,
    initialSettings = posting.initialSettings.orUndefined,
    creationLimit = posting.creationLimit.map(ThreadCreationCodec.encodeRequest).orUndefined,
    owner = posting.owner.map(ThreadOwnerCodec.encode).orUndefined,
    rateLimit = posting.rateLimit.map(PostRateCodec.encodeCheck).orUndefined,
    commands = Option.when(posting.settingChanges.nonEmpty)(js.Dynamic.literal(settings =
      posting.settingChanges.map(change =>
        js.Dynamic.literal(
          key = change.key.name,
          value = change.value.encoded,
          rule = change.rule.code,
          board = change.board.orUndefined
        )
      ).toJSArray
    )).orUndefined,
    phoebeAdmission = posting.admission.map(a => js.Dynamic.literal(lv = a.lv, exempt = a.exempt, board = a.boardLevel)).orUndefined
  )

  /** null と undefined は投稿情報なし。初期スレ設定・スレ立て規制・スレ主は、create が真で値も真のときだけ読む。連投規制・sageInput・コマンドは、値が真のときだけ読む。コマンドか sageInput の形が不正なら例外にする */
  def decode(value: js.UndefOr[js.Dynamic]): Option[ThreadPosting] = {
    val raw = value.asInstanceOf[js.Any]
    if (isNullish(raw)) None
    else {
      val p = raw.asInstanceOf[js.Dynamic]
      val create = truth(p.create)
      def created(field: js.Dynamic): Option[js.Dynamic] = if (create && truth(field)) Some(field) else None
      Some(ThreadPosting(
        bbs = if (js.isUndefined(p.bbs)) None else Some(str(p.bbs)),
        key = if (js.isUndefined(p.key)) None else Some(str(p.key)),
        title = if (isNullish(p.title)) None else Some(str(p.title)),
        sage = Option.when(truth(p.sageInput))(decodeSage(p.sageInput)),
        maxThreads = if (isNullish(p.maxThreads)) None else Some(js.Dynamic.global.Number(p.maxThreads).asInstanceOf[Double]),
        create = create,
        initialSettings = created(p.initialSettings).map(str),
        creationLimit = created(p.creationLimit).map(ThreadCreationCodec.decodeRequest),
        owner = created(p.owner).map(ThreadOwnerCodec.decode),
        rateLimit = if (truth(p.rateLimit)) Some(PostRateCodec.decodeCheck(p.rateLimit)) else None,
        settingChanges = if (truth(p.commands)) decodeSettings(p.commands.settings).fold(invalid, identity) else Nil,
        admission = if (truth(p.phoebeAdmission)) decodeAdmission(p.phoebeAdmission) else None
      ))
    }
  }

  private def level(value: js.Dynamic): Option[Int] =
    if (js.typeOf(value) == "number" && value.asInstanceOf[Double].isValidInt)
      Some(value.asInstanceOf[Double].toInt).filter(n => n >= 0 && n <= Phoebe.MaxLevel)
    else None

  /** Lv と板の値が 0〜10 の整数でなければ判定し直さない */
  private def decodeAdmission(v: js.Dynamic): Option[PhoebeAdmission] = for {
    lv <- level(v.lv)
    board <- level(v.board)
  } yield PhoebeAdmission(lv, truth(v.exempt), board)

  private def decodeSage(v: js.Dynamic): SageInput = (for {
    mail <- Option.when(js.typeOf(v.mail) == "boolean")(v.mail.asInstanceOf[Boolean])
    unixtime <- string(v.unixtime)
    roll <- Option.when(js.typeOf(v.roll) == "number")(v.roll.asInstanceOf[Double]).filter(n => n >= 0 && n < 1)
    boardForceSage <- optionalString(v.boardForceSage)
    boardLive <- optionalString(v.boardLive)
  } yield SageInput(mail, unixtime, roll, boardForceSage, boardLive)).getOrElse(invalid("sageInput"))

  /** 1 項目でも不正なら全体を Left にする。値と変更の向きは、投稿処理と同じくレジストリで確かめる */
  private def decodeSettings(value: js.Dynamic): Either[String, List[ThreadSettingChange]] = {
    val items = if (js.Array.isArray(value)) value.asInstanceOf[js.Array[js.Dynamic]].toList else Nil
    val changes = items.flatMap(decodeChange(_).toList)
    val valid = items.nonEmpty && items.lengthIs <= CommandBlock.MaxDirectives && changes.lengthCompare(items) == 0 &&
      changes.distinctBy(_.key).lengthCompare(changes) == 0
    Either.cond(valid, changes, "commands")
  }

  private def decodeChange(v: js.Dynamic): Option[ThreadSettingChange] = for {
    _ <- Option.when(!isNullish(v))(())
    key <- string(v.key).flatMap(ThreadSettingRegistry.key)
    definition = ThreadSettingRegistry.definition(key)
    rule <- string(v.rule).flatMap(code => ChangeRule.values.find(_.code == code))
    if rule == definition.owner || definition.staff.contains(rule)
    value <- string(v.value).flatMap(ThreadSettingRegistry.parseValue(key, _))
    board <- optionalString(v.board)
  } yield ThreadSettingChange(key, value, rule, board)

  private def string(value: js.Dynamic): Option[String] =
    Option.when(js.typeOf(value) == "string")(value.asInstanceOf[String])

  /** undefined なら Some(None)、文字列なら Some(Some(値))、それ以外は None */
  private def optionalString(value: js.Dynamic): Option[Option[String]] =
    if (js.isUndefined(value)) Some(None) else string(value).map(Some(_))

  private def invalid(field: String): Nothing = throw js.JavaScriptException(new js.Error(s"Invalid posting argument: $field"))

  /** addRes の戻り値 */
  def encodeResult(count: Int, swallowed: Boolean, observed: Seq[PostRateFinding], sage: Boolean): ThreadAddResult =
    js.Dynamic.literal(count = count, swallowed = swallowed, observed = observed.map(_.code).toJSArray, sage = sage)
      .asInstanceOf[ThreadAddResult]

  private def isNullish(value: js.Any): Boolean = value == null || js.isUndefined(value)
  private def truth(value: js.Any): Boolean = js.Dynamic.global.Boolean(value).asInstanceOf[Boolean]
  private def str(value: js.Any): String = js.Dynamic.global.String(value).asInstanceOf[String]
}
