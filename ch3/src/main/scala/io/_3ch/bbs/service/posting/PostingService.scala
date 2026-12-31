package io._3ch.bbs.service.posting

import io._3ch.bbs.service.posting.ports.Admission
import io._3ch.bbs.model.posting.PhoebeLevel
import io._3ch.common.model.posting.{SettingNote, ThreadSettingCommand}
import io._3ch.bbs.model.entity.{Post, PosterLog}
import io._3ch.bbs.model.posting.IdentityDisclosure
import io._3ch.bbs.model.posting.{
  ArchiveIndexFile, ClientIdentity, FailureClock, FailureSite, GlobalThread, KeyIp, NusiMark, PostFormLimits, PostRateObservation,
  PostRouting, PosterName, PostingContext, PostingError, PostingIdentity, PostingStage, PostingUser, ReplyThread, ThreadOwner,
  ThreadPosting, ThreadPostingKind, ThreadWriteResult
}
import io._3ch.bbs.model.posting.moderation.{
  BypassPoster, ModerationDecision, ModerationInput, PostRateCheck, PostRateFinding, PostRateIdentity, PostRateSettings,
  ThreadCreationLimit, ThreadCreationNetwork, ThreadCreationSettings
}
import io._3ch.bbs.external.web.URL
import io._3ch.common.model.{BbsSettings, BoardId, ThreadKey, ThreadTitle}
import io._3ch.common.model.identity.{DateSalt, ShikibetsuFormat, ShikibetsuMode, ShikibetsuSeeds}
import io._3ch.common.model.posting.{ArchiveIndexText, CapHandle, DatLineFormatter, NameField, PostForm, PostKind, SageRule, UserInfo}
import io._3ch.common.util.JsNumber

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.Try
import scala.util.control.NonFatal

/**
  * bbs.cgi の書き込みサービス
  *
  * 処理の順序はこのクラスの createPost だけで決まる
  *
  * @param ports 外部の読み書き、時計、乱数、記録先
  * @param salt 投稿者の照合値に混ぜる秘密の値
  * @param activity 投稿後のAccount DOとD1への記録（無ければ記録しない）
  */
final class PostingService(ports: PostingPorts, salt: String, activity: Option[PostingActivity] = None) {
  import PostingService.*

  /**
    * bbs.cgiの投稿を処理します
    *
    * 新規スレッドの作成と既存スレッドへの返信の両方を扱う
    * 規制などによる拒否はRejectedで表現
    * 規制ルールの読み込み失敗などの想定外の障害はFutureの失敗
    *
    * @param request 投稿リクエスト
    * @return 投稿の結果
    */
  def createPost(request: PostingRequest): Future[PostingOutcome] =
    (for {
      saltHash <- ports.hasher.sha256Hex(salt)
      checked <- checkRequest(initial(request, saltHash), request)
      (read, token, proof) <- readForm(checked, request)
      capped <- processCap(read)
      _ =
        GlobalThread.postingError(capped.form.key, capped.form.kind == PostKind.NewThread, capped.cap.isDefined).foreach(reject(_, capped))
      (board, boardRead) <- readBoardSettings(capped)
      threadRead <- readThreadSettings(boardRead, board)
      prepared <- identify(threadRead)
      _ = confirmDisclosure(prepared, board, request)
      admission <- ports.users.admit(prepared, board.settings, token, proof)
      (identified, user) = admission match {
        case Admission.Allowed(ctx, poster) => (ctx, poster)
        case Admission.Denied(error, ctx)   => reject(error, ctx)
        case Admission.Confirm(signature)   => throw Confirm(signature, prepared)
      }
      userInfo = UserInfo(
        "",
        identified.identity.host,
        identified.identity.asn,
        identified.identity.country,
        identified.identity.region,
        identified.identity.city,
        identified.identity.deviceInfo,
        identified.identity.userAgent
      )
      bypass = BypassPoster(identified.cap.isDefined)
      moderated <- moderate(identified, userInfo, bypass)
      sized = PostFormLimits.check(moderated.form, moderated.settings, moderated.number, moderated.cap.exists(_.strong))
        .fold(reject(_, moderated), form => moderated.copy(form = form))
      creationLimit = threadCreationLimit(sized, request, board.settings, bypass)
      named <- makeShikibetsu(sized, user, board.id)
      marked = markNusi(named, user, board.settings)
      decided = marked.copy(sage =
        SageRule.sage(marked.number, marked.form.mail, marked.form.key, marked.unixtime, marked.settings, ports.random.next())
      )
      rateLimit <- accountInterval(decided, postRateCheck(decided, board.settings, user, bypass, request))
      (written, swallowed) <- updateThread(decided, board, creationLimit, rateLimit, request, user)
      outcome <- if (swallowed) Future.successful(PostingOutcome.Swallowed(written, headers(written)))
      else for {
        _ <- updateSubback(written)
        _ <- updateHeadline(written)
      } yield PostingOutcome.Posted(written, headers(written))
    } yield outcome).recover {
      case Confirm(signature, context)           => PostingOutcome.Confirmation(signature, context, Seq("Cache-Control" -> "no-store"))
      case Disclose(disclosure, cookie, context) =>
        val notice = s"$cookie; Max-Age=$NoticeSeconds; ${cookieAttributes(context.form.isMonazilla)}"
        PostingOutcome.Disclosure(disclosure, context, Seq("Cache-Control" -> "no-store", "Set-Cookie" -> notice))
      case Rejected(error, context) => PostingOutcome.Rejected(error, context, headers(context))
    }.flatMap { result =>
      val event = result match {
        case PostingOutcome.Confirmation(_, _, _) => Some("post_confirmation")
        case PostingOutcome.Disclosure(_, _, _)   => Some("post_disclosure")
        case PostingOutcome.Swallowed(_, _)       => Some("post_swallowed")
        case PostingOutcome.Rejected(error, _, _) => Some("post_rejected:" + error.code)
        case PostingOutcome.Posted(_, _)          => None
      }
      (for {
        name <- event
        sink <- activity
      } yield sink.event(result.context, name, ports.clock.nowMillis().toLong)).getOrElse(Future.unit).map(_ => result)
    }

  private def initial(request: PostingRequest, saltHash: String): PostingContext = {
    val now = ports.clock.nowMillis()
    val identity = PostingIdentity(
      request.connectingIp,
      request.connectingIp.getOrElse("null"),
      request.userAgent,
      "",
      request.deviceInformation,
      request.asn.getOrElse("0000"),
      request.country.getOrElse("unknown"),
      request.region.getOrElse("catv?"),
      request.city.getOrElse(""),
      saltHash
    )
    PostingContext(PostForm(), identity, time = now.toString, unixtime = math.floor(now / 1000).toString)
  }

  private def headers(context: PostingContext)
      : Seq[(String, String)] = (context.ponCookie.toList ++ context.sessionCookie.toList).map("Set-Cookie" -> _)

  private def checkRequest(context: PostingContext, request: PostingRequest): Future[PostingContext] = Future {
    request.validate.foreach(reject(_, context))
    context.copy(identity =
      context.identity.copy(userAgent = request.browserUserAgent, browserInfo = request.browserInfo, host = request.host)
    )
  }

  private def readForm(context: PostingContext, request: PostingRequest): Future[(PostingContext, Option[String], String)] =
    request.body().map { bytes =>
      PostingFormDecoder.decodeSubmission(bytes, request.isMonazilla).flatMap { (raw, proof) =>
        PostRouting.route(raw, context.unixtime).map(_ -> proof)
      } match {
        // 拒否画面にメール欄が出るので、キャップのパスワードを除く
        case Left((error, form)) =>
          reject(error, context.copy(form = form.copy(mail = CapHandle.withoutPassword(form.mail.split("!#", 2).headOption.getOrElse("")))))
        case Right((form, proof)) =>
          val marker = form.mail.indexOf("!#")
          val token = Option.when(marker >= 0)(form.mail.drop(marker + 2).trim)
          val clean = if (marker < 0) form else form.copy(mail = form.mail.take(marker))
          (context.copy(form = clean), token, proof)
      }
    }

  private def processCap(context: PostingContext): Future[PostingContext] =
    CapHandle.password(context.form.mail) match {
      case None           => Future.successful(context)
      case Some(password) =>
        CapKey.of(ports.hasher, password, context.identity.salt).flatMap(value => ports.caps.find(value).map(cap => (value, cap))).map {
          case (value, cap) =>
            context.copy(
              cap = cap,
              form = cap.fold(context.form)(handle => context.form.copy(name = handle.displayName(context.form.name)))
            )
        }
    }

  private def readBoardSettings(context: PostingContext): Future[(PostingBoard, PostingContext)] =
    guarded(context, PostingStage.BoardSettings, FailureClock.Time) {
      val board = BoardId.create(context.form.bbs).fold(_ => reject(PostingError.ForbiddenBoard, context), identity)
      ports.boardSettings(board).map(settings => (PostingBoard(board, settings), context.copy(settings = settings)))
    }

  private def readThreadSettings(context: PostingContext, board: PostingBoard): Future[PostingContext] =
    guarded(context, PostingStage.ThreadDataAndSettings, FailureClock.Unixtime) {
      if (context.settings.checked("BBS_HEISA")) reject(PostingError.Closed, context)
      // スレッドキーの形式でない key のスレは無い
      ThreadKey.parse(context.form.key).fold(_ => Future.successful(None), ports.findThread(board.id, _)).map { found =>
        if (context.form.kind == PostKind.NewThread) {
          if (found.isDefined) reject(PostingError.DuplicateKey, context)
          context.copy(number = 1, title = context.form.subject)
        } else {
          val thread = ReplyThread.open(found, context.form.bbs, context.form.key).fold(reject(_, context), identity)
          val replying = context.copy(
            number = thread.nextNumber,
            title = thread.title.value,
            settings = context.settings.merged(thread.settings),
            thread = Some(thread)
          )
          if (replying.settings.checked("BBS_HEISA")) reject(PostingError.Closed, replying)
          replying
        }
      }
    }

  private def identify(context: PostingContext): Future[PostingContext] = {
    val hasher = ports.hasher
    hasher.sha256Hex(context.identity.ip.getOrElse("null") + context.identity.salt).flatMap(hasher.sha1Base64).map { pon =>
      context.copy(settings = context.settings.updated("BBS_SHIKIBETSU", "off"), ponCookie = Some(ponCookie(pon, context.form.isMonazilla)))
    }
  }

  /**
    * 地域やAS番号が表示されるスレなら、承諾していない投稿者に確認を求めます
    *
    * 識別子を★にするキャップは対象外
    */
  private def confirmDisclosure(context: PostingContext, board: PostingBoard, request: PostingRequest): Unit =
    IdentityDisclosure.required(board.settings, context.settings).filter(_ => context.cap.isEmpty).foreach { disclosure =>
      val cookie = disclosure.cookie(board.id, threadKey(context))
      if (!request.hasCookie(cookie)) throw Disclose(disclosure, cookie, context)
    }

  private def moderate(context: PostingContext, userInfo: UserInfo, bypass: BypassPoster): Future[PostingContext] = {
    val input = ModerationInput(context.form, userInfo, bypass, context.identity.country, context.number.toDouble, context.settings)
    PostingModeration.check(input, ports.rules).map {
      case ModerationDecision.Pass(form)         => context.copy(form = form)
      case ModerationDecision.Deny(denial, form) => reject(PostingError.Moderated(denial), context.copy(form = form))
    }
  }

  /**
    * スレ立て規制の判定に渡す値を作ります
    *
    * 返信では作らない
    * BBS_THREAD_PASS で免除される投稿者は、判定も記録もせず、設定に誤りがあっても拒否しない
    */
  private def threadCreationLimit(
      context: PostingContext,
      request: PostingRequest,
      boardSettings: BbsSettings,
      bypass: BypassPoster
  ): Option[ThreadCreationLimit] =
    if (!context.creating) None
    else {
      val _ = threadKey(context)
      val pass = ThreadCreationSettings.pass(boardSettings)
      if (pass.exempts(bypass)) None
      else {
        val settings = ThreadCreationSettings.fromSettings(boardSettings).fold(
          reason => reject(PostingError.InvalidCreationSettings(reason), context),
          identity
        )
        val network = ThreadCreationNetwork.group(request.country, request.asn, request.region, settings.asOnly)
        val identified = ClientIdentity(canonicalIp(request).getOrElse(""), request.userAgent, network)
        val interval = boardSettings.get("BBS_THREAD_INTERVAL").flatMap(_.toIntOption).filter(_ > 0).getOrElse(0)
        Some(ThreadCreationLimit(settings, pass, identified, context.form.subject, context.auth.map(_.accountId), interval))
      }
    }

  private def threadKey(context: PostingContext): ThreadKey =
    ThreadKey.parse(context.form.key).fold(_ => reject(PostingError.InvalidKey, context), identity)

  private def makeShikibetsu(context: PostingContext, user: Option[PostingUser], board: BoardId): Future[PostingContext] = {
    val identity = context.identity
    val date = DateSalt.window(context.unixtime, context.settings.orElse("BBS_ID_RESET", "86400")).toString
    val seeds = ShikibetsuSeeds(
      identity.region,
      identity.city,
      identity.asn,
      identity.userAgent,
      context.settings.orElse("BBS_ID_GROUP", context.form.bbs),
      date,
      identity.salt
    )
    val hasher = ports.hasher
    def id(seed: String): Future[String] = hasher.sha256Hex(seed).flatMap(hasher.sha1Base64)
    val shikibetsu = if (context.cap.isDefined) Future.successful(PosterName.CapShikibetsu)
    else ShikibetsuMode.parse(context.settings.orElse("BBS_ID_SHIKIBETSU", "checked")) match {
      case ShikibetsuMode.Checked =>
        for {
          region <- id(seeds.regionSeed)
          city <- id(seeds.citySeed)
          asn <- id(seeds.asnSeed)
          userAgent <- hasher.sha256Hex(seeds.userAgentSeed)
        } yield ShikibetsuFormat.checked(identity.country, region, city, asn, userAgent)
      case mode => Future.successful(ShikibetsuFormat.plain(mode, identity.country, identity.region, identity.city, identity.asn))
    }
    shikibetsu.map { value =>
      val publicName = PostingUser.nameSuffix(user, context.form.showId, context.cap.isDefined)
      val suffix = if (publicName.nonEmpty && context.auth.exists(_.rolesOn(board).nonEmpty)) publicName + " ★" else publicName
      context.copy(shikibetsu = value, form = context.form.copy(name = NameField.withIdentity(context.form.name, suffix, value)))
    }
  }

  /**
    * スレ主の名前欄に (主) を付けます
    *
    * >>1にも付ける
    * キャップは対象外（docs/トリップ・ID廃止とスレ主表示.md §2.4）
    *
    * @param context 投稿処理の途中の状態
    * @param user 認証した投稿者
    * @param boardSettings 板設定
    * @return 名前欄を更新した状態
    */
  private def markNusi(
      context: PostingContext,
      user: Option[PostingUser],
      boardSettings: BbsSettings
  ): PostingContext =
    if (context.cap.isDefined) context
    else {
      val poster = ThreadOwner(context.identity.ip.fold("")(KeyIp.of), context.shikibetsu, user.fold("")(_.accountKey))
      val owner = context.thread.fold(Option(poster)) { thread =>
        thread.owner.filter(_ => thread.creatorLog.exists(log => log.resNo == 1 && log.expiresAt > ports.clock.nowMillis().toLong))
      }
      val marked = NusiMark.applies(
        cap = false,
        noNusi = context.form.noNusi,
        boardDisabled = boardSettings.checked("BBS_DISABLE_NUSI"),
        threadDisabled = context.settings.checked("BBS_DISABLE_NUSI"),
        owner = owner,
        poster = poster
      )
      if (marked) context.copy(form = context.form.copy(name = context.form.name + NusiMark.suffix)) else context
    }

  /**
    * 全板で最後に投稿した時刻を、連投規制の判定に渡す値に加えます
    *
    * BBS_SMB48 が無効、未認証、記録先が無い場合は値を変えない
    * 時刻の取得に失敗した場合、判定で拒否する段階なら認証エラーで拒否し、記録だけの段階なら値を変えない
    */
  private def accountInterval(ctx: PostingContext, limit: Option[PostRateCheck]): Future[Option[PostRateCheck]] =
    (for {
      check <- limit if check.board.smb48 > 0
      auth <- ctx.auth
      sink <- activity
    } yield sink.lastPosted(auth.accountId).map(last => Option(check.copy(board = check.board.copy(accountLastPosted = last))))
      .recover {
        case NonFatal(_) if !check.enforce => limit
        case NonFatal(_)                   => reject(PostingError.Authentication, ctx)
      }).getOrElse(Future.successful(limit))

  /**
    * 連投規制の判定に渡す値を作ります
    *
    * 判定しない投稿（off、BBS_LIVE、回避レベルで免除したもの）は None
    * aid には認証した投稿者の accountKey を入れる（未認証なら空）
    * キャップの識別子（★）は空にして照合に使わない
    */
  private def postRateCheck(
      context: PostingContext,
      boardSettings: BbsSettings,
      user: Option[PostingUser],
      bypass: BypassPoster,
      request: PostingRequest
  ): Option[PostRateCheck] = {
    val settings = PostRateSettings.from(boardSettings, context.settings)
    Option.when(settings.applies(bypass)) {
      val mode = ShikibetsuMode.parse(context.settings.orElse("BBS_ID_SHIKIBETSU", "checked"))
      val shiki = PostRateSettings.shikiSource(mode, context.cap.isDefined, context.shikibetsu)
      val identity = PostRateIdentity(canonicalIp(request).getOrElse(""), shiki, user.fold("")(_.accountKey))
      PostRateCheck(settings.level, settings.pass, identity, settings.board, settings.thread)
    }
  }

  /**
    * スレに書き込みます
    *
    * 認証したスレ主の設定コマンドは、書き込みに成功した後の投稿から有効にし、変更内容を>>1の末尾に足す
    *
    * @param context 投稿処理の途中の状態
    * @param board 書き込み先の板
    * @param creationLimit スレ立て規制（判定しない投稿はNone）
    * @param rateLimit 連投規制（判定しない投稿はNone）
    * @param request 投稿リクエスト
    * @param user 認証した投稿者
    * @return 書き込み後の状態と、コピペ吸い込みで捨てたかどうか
    */
  private def updateThread(
      context: PostingContext,
      board: PostingBoard,
      creationLimit: Option[ThreadCreationLimit],
      rateLimit: Option[PostRateCheck],
      request: PostingRequest,
      user: Option[PostingUser]
  ): Future[(PostingContext, Boolean)] = {
    val spaced = context.copy(form = context.form.copy(message = DatLineFormatter.spaceFirstBreak(context.form.message)))
    guarded(spaced, PostingStage.ThreadWrite, FailureClock.Unixtime) {
      val form = spaced.form
      val key = threadKey(spaced)
      val title = ThreadTitle.create(spaced.title).fold(message => throw new IllegalStateException(message), identity)
      val now = ports.clock.nowMillis().toLong
      val original = spaced.thread.fold(PostRateSettings.copiedToThread(spaced.settings))(_.settings)
      val changed = for {
        auth <- spaced.auth if spaced.cap.isEmpty && board.settings.orElse("BBS_THREAD_SETTINGS", "on") == "on"
        commands = ThreadSettingCommand.parse(context.form.message)
        if spaced.thread.forall(t =>
          t.creatorLog.exists(log => log.resNo == 1 && log.expiresAt > now) &&
            t.owner.exists(_.matches(ThreadOwner("", "", auth.accountId)))
        )
        next = ThreadSettingCommand.applyTo(commands, original, PhoebeLevel.minimum(board.settings))
        if next != original
      } yield next
      val posting = ThreadPosting(
        boardId = board.id,
        threadKey = key,
        title = title,
        sage = spaced.sage,
        kind = spaced.thread.fold(ThreadPostingKind.Create(changed.getOrElse(original), creationLimit))(
          ThreadPostingKind.Reply(_)
        ),
        post = Post(
          resNo = spaced.number,
          name = form.name,
          mail = "",
          date = ports.clock.datDate(JsNumber.parseInt(spaced.unixtime)),
          id = "",
          message = form.message + changed.filter(_ => spaced.creating).fold("")(SettingNote.append(original, _, 1, form.message)),
          subject = Option.when(spaced.creating)(title),
          createdAt = now
        ),
        log = PosterLog(
          resNo = spaced.number,
          accountId = user.map(_.accountKey),
          sessionsId = spaced.auth.map(_.session.id),
          actorId = None,
          ip = canonicalIp(request),
          clientPort = request.clientPort,
          serverIp = request.serverIp,
          serverPort = request.serverPort,
          asn = request.asn.flatMap(_.toLongOption).filter(_ >= 0),
          country = request.country,
          region = request.region,
          devicesId = spaced.auth.flatMap(_.profile.account.devicesId),
          userAgent = Option(request.userAgent).filter(_.nonEmpty),
          createdAt = now,
          expiresAt = now + PosterLogLifetimeMillis
        ),
        userAgent = request.userAgent,
        rateLimit = rateLimit
      )
      ports.writeThread(posting).flatMap {
        case ThreadWriteResult.Written(number, observed) =>
          val written = spaced.copy(number = number)
          val first = spaced.thread.flatMap(_.posts.headOption).fold("")(_.message)
          for {
            _ <- changed.filter(_ => spaced.thread.nonEmpty).fold(Future.unit) { next =>
              Future.delegate(ports.changeSettings(board.id, key, original, next)).recover { case NonFatal(_) => false }
                .flatMap { applied =>
                  if (applied) noteChange(written, board.id, key, SettingNote.append(original, next, number, first), now)
                  else activity.fold(Future.unit)(_.event(written, "post_setting_conflict", now))
                }
            }
            saved <- activity.fold(Future.successful(written))(_.written(written, posting))
            _ <- rateLimit.filter(_ => observed.nonEmpty).fold(Future.unit)(recordRate(saved, observed, _))
          } yield (saved, false)
        case ThreadWriteResult.Swallowed(number)  => Future.successful((spaced.copy(number = number), true))
        case ThreadWriteResult.Refused(rejection) =>
          reject(PostingError.ThreadRefused(rejection, site(spaced, FailureClock.Unixtime, spaced.time)), spaced)
        case ThreadWriteResult.Full                       => reject(PostingError.ThreadFull, spaced)
        case ThreadWriteResult.CreationLimited(rejection) => reject(PostingError.ThreadCreation(rejection), spaced)
        case ThreadWriteResult.RateLimited(rejection)     => reject(PostingError.PostRate(rejection), spaced)
      }
    }
  }

  /**
    * 試行モードの判定を記録します
    *
    * 照合値はハッシュにして渡す
    * 記録に失敗しても投稿は成功にする
    *
    * @param context 投稿処理の途中の状態
    * @param observed 記録する判定
    * @param check 連投規制の判定に使う値と設定
    */
  private def recordRate(context: PostingContext, observed: Seq[PostRateFinding], check: PostRateCheck): Future[Unit] = (for {
    ip <- digest(context, check.identity.ip)
    shiki <- digest(context, check.identity.shiki)
  } yield ports.rateLog.record(PostRateObservation(context.form.bbs, context.form.key, context.number, observed, ip, shiki)))
    .recover { case NonFatal(_) => () }

  private def updateSubback(context: PostingContext): Future[Unit] =
    if (context.number > 1) Future.unit
    else guarded(context, PostingStage.Subback, FailureClock.Unixtime) {
      val form = context.form
      val index = ArchiveIndexFile.ThreadIndex(form.bbs, form.key)
      val bands = ArchiveIndexFile.BandList(form.bbs)
      def save(file: ArchiveIndexFile, value: String, etag: Option[String], label: String): Future[Unit] =
        ports.archive.write(file, value, etag).map { written =>
          if (!written) reject(PostingError.ArchiveConflict(label, site(context, FailureClock.Unixtime, UnsetTime)), context)
        }
      for {
        current <- ports.archive.read(index)
        entry = ArchiveIndexText.threadIndex(
          context.unixtime,
          form.key,
          form.subject,
          form.name,
          context.shikibetsu,
          form.message,
          current.map(_.text)
        )
        _ <- current match {
          case None =>
            for {
              list <- ports.archive.read(bands)
              _ <- save(bands, ArchiveIndexText.bandList(context.unixtime, form.key, list.map(_.text)), list.flatMap(_.etag), "kakologList")
              _ <- save(index, entry, None, "SubbackFIle")
            } yield ()
          case Some(stored) => save(index, entry, stored.etag, "SubbackFIle")
        }
      } yield ()
    }

  /**
    * 設定の変更内容を>>1の末尾に足します
    *
    * 書き込みと設定の変更は済んでいるため、足せなくても投稿は失敗にせず、監査記録に残す
    */
  private def noteChange(context: PostingContext, board: BoardId, key: ThreadKey, note: String, now: Long): Future[Unit] =
    Future.delegate(ports.appendToFirstPost(board, key, note)).recover { case NonFatal(_) => false }.flatMap { noted =>
      if (noted) Future.unit
      else activity.fold(Future.unit)(_.event(context, "post_setting_note_failed", now))
    }

  private def updateHeadline(context: PostingContext): Future[Unit] =
    if (context.sage) Future.unit
    else guarded(context, PostingStage.Headline, FailureClock.Unixtime) {
      val form = context.form
      for {
        current <- ports.archive.readHeadline()
        text = ArchiveIndexText.headline(
          context.unixtime,
          form.bbs,
          context.settings.get("BBS_TITLE"),
          form.key,
          form.message,
          current.map(_.text)
        )
        _ <- ports.archive.writeHeadline(text, current.flatMap(_.etag))
      } yield ()
    }

  private def digest(context: PostingContext, value: String): Future[String] =
    if (value.isEmpty) Future.successful("") else ports.hasher.sha256Hex(value + ":" + context.identity.salt)

  /**
    * 処理の途中で起きた例外を内部エラーにします
    *
    * 受付時刻を出すのは板設定の読み込みとスレの読み込み・書き込みだけで、ほかの段階では出さない
    */
  private def guarded[A](context: PostingContext, stage: PostingStage, clock: FailureClock)(f: => Future[A]): Future[A] =
    Future.unit.flatMap(_ => f).recoverWith {
      case e: Rejected => Future.failed(e)
      case e           =>
        val time = if (clock == FailureClock.Time || stage == PostingStage.ThreadDataAndSettings || stage == PostingStage.ThreadWrite)
          context.time
        else UnsetTime
        reject(PostingError.Internal(stage, site(context, clock, time), causeText(e)), context)
    }
}

/**
  * 投稿処理の内部で使う型と補助関数
  */
object PostingService {

  /**
    * 投稿の確認が必要になったときに処理を打ち切る例外
    *
    * createPost の中だけで使う
    *
    * @param signature 確認署名
    * @param context 打ち切った時点の状態
    */
  private final case class Confirm(signature: String, context: PostingContext) extends RuntimeException

  /**
    * 地域やAS番号の表示の承諾が必要になったときに処理を打ち切る例外
    *
    * createPost の中だけで使う
    *
    * @param disclosure 告知の内容
    * @param cookie 告知済みを示すCookieの名前と値の組
    * @param context 打ち切った時点の状態
    */
  private final case class Disclose(disclosure: IdentityDisclosure, cookie: String, context: PostingContext) extends RuntimeException

  /** 地域やAS番号の表示を承諾した記録の有効期間（秒）。PON Cookieと同じ2年 */
  private val NoticeSeconds = 63072000

  /**
    * 投稿を拒否して処理を打ち切る例外
    *
    * createPost の中だけで使う
    *
    * @param error 拒否理由
    * @param context 拒否した時点の状態
    */
  private final case class Rejected(error: PostingError, context: PostingContext) extends RuntimeException

  /**
    * 書き込み先の板と、スレ設定で上書きする前の板設定
    *
    * @param id 板の名前
    * @param settings 板設定
    */
  private final case class PostingBoard(id: BoardId, settings: BbsSettings)

  /** 投稿者情報を保存する期間（90日） */
  private val PosterLogLifetimeMillis = 90L * 24 * 60 * 60 * 1000

  /** 内部エラーの文言で、受付時刻を持たない段が出す時刻 */
  private val UnsetTime = "undefined"

  private def reject(error: PostingError, context: PostingContext): Nothing = throw Rejected(error, context)

  private def site(context: PostingContext, clock: FailureClock, time: String): FailureSite =
    FailureSite(clock, time, context.form.bbs, context.form.key, context.number.toString)

  private def causeText(e: Throwable): String = e match {
    case x: js.JavaScriptException => String.valueOf(x.exception)
    case other                     => other.toString
  }

  private def ponCookie(pon: String, monazilla: Boolean): String =
    s"PON=$pon; Max-Age=63072000; ${cookieAttributes(monazilla)}"

  private def cookieAttributes(monazilla: Boolean): String = s"path=/; ${if (!monazilla) "Secure;" else ""} HttpOnly"

  /**
    * 保存と照合に使う接続元IPを返します
    *
    * IPv6はURLのhostnameで正規化する
    *
    * @param request 投稿リクエスト
    * @return 接続元IP
    */
  private def canonicalIp(request: PostingRequest): Option[String] = request.connectingIp.filter(_.nonEmpty).map { ip =>
    if (ip.contains(":")) Try(new URL(s"http://[$ip]/").hostname.stripPrefix("[").stripSuffix("]")).getOrElse(ip.toLowerCase) else ip
  }
}
