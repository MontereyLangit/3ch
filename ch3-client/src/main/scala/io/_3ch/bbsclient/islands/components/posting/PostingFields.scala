package io._3ch.bbsclient.islands.components.posting

import io._3ch.bbsclient.storage.BrowserStorage
import japgolly.scalajs.react.*
import org.scalajs.dom

import scala.scalajs.js
import scala.util.Try

/**
  * 書き込みフォームの入力値と操作
  *
  * @param from 名前
  * @param mail メール欄の値
  * @param subject スレタイ
  * @param message 本文
  * @param detailsOpen 名前・メール欄の展開状態
  * @param setField 指定した入力欄の更新処理
  * @param modMessage 本文の変換処理
  * @param clearPosted 送信後に変更がない場合に下書きとスレタイ・本文を消す処理
  */
final case class PostingFields(
    from: String,
    mail: String,
    subject: String,
    message: String,
    detailsOpen: Boolean,
    setField: (String, String) => Callback,
    modMessage: (String => String) => Callback,
    clearPosted: Callback
) {

  /**
    * 指定した入力欄の値を返します
    *
    * 未対応の欄名の場合はNone
    *
    * @param name 入力欄のname属性
    * @return 入力値
    */
  def get(name: String): Option[String] = name match {
    case "FROM"    => Option(from)
    case "mail"    => Option(mail)
    case "subject" => Option(subject)
    case "MESSAGE" => Option(message)
    case _         => None
  }
}

/**
  * 書き込みフォームの入力値の保存と復元
  */
object PostingFields {

  /**
    * 入力欄の状態
    *
    * @param from 名前
    * @param mail メール欄の値
    * @param subject スレタイ
    * @param message 本文
    * @param detailsOpen 名前・メール欄の展開状態
    */
  private final case class Values(from: String, mail: String, subject: String, message: String, detailsOpen: Boolean)

  /**
    * 保存済みの下書き
    *
    * @param subject スレタイ
    * @param message 本文
    * @param sent 送信時刻
    */
  private final case class Draft(subject: String, message: String, sent: Option[Double])

  /** 入力欄の初期値 */
  private val initialValues = Values(from = "", mail = "", subject = "", message = "", detailsOpen = false)

  /** 名前の保存キー */
  private val NameKey = "3ch:postName"

  /** メール欄の保存キー */
  private val MailKey = "3ch:postMail"

  /** 下書きの保存キーの接頭辞 */
  private val DraftPrefix = "3ch:draft:"

  private def withField(values: Values, name: String, value: String): Values = name match {
    case "FROM"    => values.copy(from = value)
    case "mail"    => values.copy(mail = value)
    case "subject" => values.copy(subject = value)
    case "MESSAGE" => values.copy(message = value)
    case _         => values
  }

  private def parseDraft(raw: String): Option[Draft] = {
    Try(js.JSON.parse(raw)).toOption.filter(v => v != null && js.typeOf(v) == "object").map { value =>
      val record = value

      def str(name: String): String = {
        val v = record.selectDynamic(name)
        if js.typeOf(v) == "string" then v.asInstanceOf[String] else ""
      }
      val sent = record.selectDynamic("sent")
      Draft(str("subject"), str("MESSAGE"), if js.typeOf(sent) == "number" then Option(sent.asInstanceOf[Double]) else None)
    }
  }

  private def navigationType: Option[String] = {
    Try {
      val entries = dom.window.performance.asInstanceOf[js.Dynamic].getEntriesByType("navigation").asInstanceOf[js.Array[js.Dynamic]]
      entries.headOption.flatMap(entry => entry.selectDynamic("type").asInstanceOf[js.UndefOr[String]].toOption)
    }.toOption.flatten
  }

  private def draftStorageKey(props: PostingForm.Props): String = s"$DraftPrefix${props.draftKey}"

  /**
    * 下書きを保存します
    *
    * スレタイと本文がともに空なら削除する
    */
  private def saveDraft(props: PostingForm.Props, values: Values): Unit = {
    val key = draftStorageKey(props)
    if values.subject == "" && values.message == "" then BrowserStorage.remove(key)
    else {
      val draft = js.Dynamic.literal(subject = values.subject, MESSAGE = values.message)
      BrowserStorage.write(key, js.JSON.stringify(draft))
    }
  }

  /**
    * 空欄の名前・メールを保存値で補った入力値を返します
    */
  private def withIdentity(values: Values, name: Option[String], mail: Option[String]): Values = {
    val restoredName = name.filter(_ => values.from.isEmpty)
    val restoredMail = mail.filter(_ => values.mail.isEmpty)
    values.copy(
      from = restoredName.getOrElse(values.from),
      mail = restoredMail.getOrElse(values.mail),
      detailsOpen = values.detailsOpen || restoredName.isDefined || restoredMail.isDefined
    )
  }

  /**
    * 空欄の本文とスレ立て時のスレタイを下書きで補った入力値を返します
    */
  private def withDraft(props: PostingForm.Props, values: Values, draft: Draft): Values = {
    values.copy(
      subject = if props.threadKey.isEmpty && values.subject.isEmpty then draft.subject else values.subject,
      message = if values.message.isEmpty then draft.message else values.message
    )
  }

  /**
    * 送信済みの下書きを破棄するか判定します
    *
    * 履歴移動時は破棄しない
    */
  private def discardsDraft(draft: Draft, backForward: Boolean): Boolean = draft.sent.isDefined && !backForward

  /**
    * 変更した入力欄に応じて名前・メールまたは下書きを保存します
    */
  private def persist(props: PostingForm.Props, values: Values, field: String): Unit = {
    field match {
      case "FROM"                => BrowserStorage.write(NameKey, values.from)
      case "mail"                => BrowserStorage.write(MailKey, values.mail)
      case "subject" | "MESSAGE" => saveDraft(props, values)
      case _                     => ()
    }
  }

  /**
    * 入力値を復元し、変更をlocalStorageに保存します
    *
    * @param props 書き込みフォームのProps
    * @return 入力値と操作のHookResult
    */
  def usePostingFields(props: PostingForm.Props): HookResult[PostingFields] = {
    for {
      state <- useState(initialValues)
      pending <- useRef(Set.empty[String])
      latest <- useRef((props, initialValues))
      _ <- useLayoutEffect(Callback {
        latest.value = (props, state.value)
        pending.value.foreach(field => persist(props, state.value, field))
        pending.value = Set.empty
      })
      _ <- useEffectOnMount(CallbackTo {
        val onPageShow: js.Function1[dom.Event, Unit] = event => {
          if event.asInstanceOf[js.Dynamic].selectDynamic("persisted").asInstanceOf[js.UndefOr[Boolean]].contains(true) then {
            val (p, v) = latest.value
            if v.message != "" || v.subject != "" then saveDraft(p, v)
          }
        }
        dom.window.addEventListener("pageshow", onPageShow)
        val name = BrowserStorage.read(NameKey).filter(_.nonEmpty)
        val mail = BrowserStorage.read(MailKey).filter(_.nonEmpty)
        val draft = BrowserStorage.read(draftStorageKey(props)).flatMap(parseDraft)
        val backForward = navigationType.contains("back_forward")
        val restored = withIdentity(state.value, name, mail)
        draft match {
          case Some(d) if discardsDraft(d, backForward) =>
            state.setState(restored).runNow()
            BrowserStorage.remove(draftStorageKey(props))
          case Some(d) =>
            val next = withDraft(props, restored, d)
            state.setState(next).runNow()
            if d.sent.isDefined then saveDraft(props, next)
          case None => state.setState(restored).runNow()
        }
        Callback(dom.window.removeEventListener("pageshow", onPageShow))
      })
    } yield {

      /**
        * 入力値を更新し、反映後の保存を予約します
        */
      def modAndPersist(field: String)(f: Values => Values): Callback = Callback { pending.value += field } >> state.modState(f)

      val values = state.value
      PostingFields(
        from = values.from,
        mail = values.mail,
        subject = values.subject,
        message = values.message,
        detailsOpen = values.detailsOpen,
        setField = (field, value) => modAndPersist(field)(withField(_, field, value)),
        modMessage = f => modAndPersist("MESSAGE")(v => v.copy(message = f(v.message))),
        clearPosted = Callback {
          val current = latest.value._2
          if current.subject == values.subject && current.message == values.message then BrowserStorage.remove(draftStorageKey(props))
        } >> state.modState { current =>
          if current.subject == values.subject && current.message == values.message then current.copy(subject = "", message = "")
          else current
        }
      )
    }
  }
}
