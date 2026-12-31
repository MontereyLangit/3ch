package io._3ch.bbs.service.posting

import io._3ch.bbs.service.posting.ports.Admission
import io._3ch.bbs.model.posting.PhoebeLevel
import io._3ch.common.model.posting.{SettingNote, ThreadCommand}
import io._3ch.bbs.model.entity.{Post, PosterLog}
import io._3ch.bbs.model.federation.{FederationPolicy, LocalPost}
import io._3ch.bbs.model.posting.{
  ArchiveIndexFile, FailureClock, FailureSite, GlobalThread, KeyIp, NusiMark, PostFormLimits, PostRateObservation,
  PostRouting, PosterName, PostingContext, PostingError, PostingIdentity, PostingStage, PostingUser, ReplyThread, ThreadOwner,
  ThreadPosting, ThreadPostingKind, ThreadSnapshot, ThreadWriteResult
}
import io._3ch.bbs.model.posting.moderation.{
  BypassPoster, ModerationDecision, ModerationInput, PostRateCheck, PostRateFinding, PostRateIdentity, PostRateSettings,
  ThreadCreationLimit, ThreadCreationSettings
}
import io._3ch.bbs.external.web.URL
import io._3ch.common.model.{BbsSettings, BoardId, ThreadKey, ThreadTitle}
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
  * @param salt 投稿者の照合値に混ぜる秘密の値（空ならIDと識別子には月ごとに生成したソルトを使う）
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
      (read, token) <- readForm(checked, request)
      capped <- processCap(read)
      _ =
        GlobalThread.postingError(capped.form.key, capped.form.kind == PostKind.NewThread, capped.cap.isDefined).foreach(reject(_, capped))
      (board, boardRead) <- readBoardSettings(capped)
      threadRead <- readThreadSettings(boardRead, board)
      prepared <- identify(threadRead)
      admission <- ports.users.admit(prepared, board.settings, token)
      (identified, user) = admission match {
        case Admission.Allowed(ctx, poster) => (ctx, poster)
        case Admission.Denied(error, ctx)   => reject(error, ctx)
        case Admission.Confirm(cookie)      => throw Confirm(cookie, prepared)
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
      bypass = BypassPoster(identified.cap.isDefined, hasRoleMark(identified, user, board))
      _ = if (identified.thread.exists(_.stopped) && !bypass.isStarred) reject(PostingError.Closed, identified)
      moderated <- moderate(identified, userInfo, bypass)
      sized = PostFormLimits.check(moderated.form, moderated.settings, moderated.number, moderated.cap.exists(_.strong))
        .fold(reject(_, moderated), form => moderated.copy(form = form))
      creationLimit = threadCreationLimit(sized, board.settings, bypass)
      named <- identifyPublicly(sized, user, board)
      marked = markNusi(named, user, board.settings)
      decided = marked.copy(sage =
        SageRule.sage(marked.number, marked.form.key, marked.unixtime, marked.settings, ports.random.next())
      )
      rateLimit <- accountInterval(decided, postRateCheck(decided, board.settings, user, bypass, request))
      (written, swallowed) <- updateThread(decided, board, creationLimit, rateLimit, request, user, bypass.isStarred)
      outcome <- if (swallowed) Future.successful(PostingOutcome.Swallowed(written, headers(written)))
      else for {
        _ <- updateSubback(written)
        _ <- updateHeadline(written)
      } yield PostingOutcome.Posted(written, headers(written))
    } yield outcome).recover {
      case Confirm(cookie, context) => PostingOutcome.Confirmation(context, Seq("Cache-Control" -> "no-store", "Set-Cookie" -> cookie))
      case Rejected(error, context) => PostingOutcome.Rejected(error, context, headers(context))
    }.flatMap { result =>
      val event = result match {
        case PostingOutcome.Confirmation(_, _)    => Some("post_confirmation")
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

  private def readForm(context: PostingContext, request: PostingRequest): Future[(PostingContext, Option[String])] =
    request.body().map { bytes =>
      PostingFormDecoder.decode(bytes, request.isMonazilla).flatMap(PostRouting.route(_, context.unixtime)) match {
        // 拒否画面にメール欄が出るので、キャップのパスワードを除く
        case Left((error, form)) =>
          reject(error, context.copy(form = form.copy(mail = CapHandle.withoutPassword(form.mail.split("!#", 2).headOption.getOrElse("")))))
        case Right(form) =>
          val marker = form.mail.indexOf("!#")
          val token = Option.when(marker >= 0)(form.mail.drop(marker + 2).trim)
          val clean = if (marker < 0) form else form.copy(mail = form.mail.take(marker))
          (context.copy(form = clean), token)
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
          // 停止中でも★は書き込める。公開名の★は認証の後に決まるので、★が付きうる投稿だけを先へ進める
          val starrable = replying.cap.isDefined || replying.form.showId
          if (replying.settings.checked("BBS_HEISA") || (thread.stopped && !starrable)) reject(PostingError.Closed, replying)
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
        Some(ThreadCreationLimit(settings, pass, context.auth.fold(0)(_.lv)))
      }
    }

  private def threadKey(context: PostingContext): ThreadKey =
    ThreadKey.parse(context.form.key).fold(_ => reject(PostingError.InvalidKey, context), identity)

  /**
    * 公開投稿のIDを返します
    *
    * 公開の指定が無いか、キャップを付けた投稿ではNone
    */
  private def publicId(context: PostingContext, user: Option[PostingUser]): Option[String] =
    PostingUser.publicId(user, context.form.showId, context.cap.isDefined)

  /**
    * 公開投稿の名前に★を付けるかを返します
    *
    * 投稿先の板で行使できる権限を持つ場合だけ付ける
    */
  private def hasRoleMark(context: PostingContext, user: Option[PostingUser], board: PostingBoard): Boolean =
    publicId(context, user).isDefined && context.auth.exists(_.rolesOn(board.id).nonEmpty)

  /** IDと識別子を作り、識別子を名前欄に付ける。公開投稿のIDはユーザー名、キャップは★だけにする */
  private def identifyPublicly(context: PostingContext, user: Option[PostingUser], board: PostingBoard): Future[PostingContext] = {
    val identity = context.identity
    val seconds = JsNumber.parseInt(context.unixtime).toLong
    def secret =
      if (salt.isEmpty) ports.generatedSalt(PosterIdentityService.month(seconds))
      else Future.successful(identity.salt)
    val derived =
      if (context.cap.isDefined) Future.successful(PosterIdentityService.PublicIdentity("", PosterName.CapShikibetsu))
      else secret.flatMap(PosterIdentityService.derive(
        ports.hasher,
        _,
        board.settings,
        context.settings,
        PosterIdentityService.Input(
          board = board.id.value,
          threadKey = context.form.key,
          epochSeconds = seconds,
          source = context.auth.filterNot(_.isAuthenticated).map(auth => PosterIdentityService.Source.Session(auth.session.id))
            .orElse(user.map(poster => PosterIdentityService.Source.Account(poster.accountKey))),
          registered = context.auth.exists(auth => auth.isRegistered),
          asn = identity.asn,
          country = identity.country,
          region = identity.region,
          userAgent = identity.userAgent,
          monazilla = context.form.isMonazilla,
          creating = context.creating
        )
      ))
    derived.map { shown =>
      val shownId = publicId(context, user)
      val mark = if (hasRoleMark(context, user, board)) PosterName.RoleMark else ""
      context.copy(
        shikibetsu = shown.slip,
        posterId = shownId.getOrElse(shown.id),
        createrId = shownId.filter(_ => context.creating).orElse(shown.creator),
        form = context.form.copy(name = NameField.withIdentity(context.form.name + mark, shown.slip))
      )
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
      val shiki = PosterName.comparable(context.form.name)
      val identity = PostRateIdentity(canonicalIp(request).getOrElse(""), shiki, user.fold("")(_.accountKey))
      PostRateCheck(settings.level, settings.pass, identity, settings.board, settings.thread, context.auth.fold(0)(_.lv))
    }
  }

  /**
    * スレに書き込みます
    *
    * コマンドは、書き込みに成功した後に適用する
    *
    * @param context 投稿処理の途中の状態
    * @param board 書き込み先の板
    * @param creationLimit スレ立て規制（判定しない投稿はNone）
    * @param rateLimit 連投規制（判定しない投稿はNone）
    * @param request 投稿リクエスト
    * @param user 認証した投稿者
    * @param starred ★の出る投稿かどうか
    * @return 書き込み後の状態と、コピペ吸い込みで捨てたかどうか
    */
  private def updateThread(
      context: PostingContext,
      board: PostingBoard,
      creationLimit: Option[ThreadCreationLimit],
      rateLimit: Option[PostRateCheck],
      request: PostingRequest,
      user: Option[PostingUser],
      starred: Boolean
  ): Future[(PostingContext, Boolean)] = {
    val spaced = context.copy(form = context.form.copy(message = DatLineFormatter.spaceFirstBreak(context.form.message)))
    guarded(spaced, PostingStage.ThreadWrite, FailureClock.Unixtime) {
      val form = spaced.form
      val key = threadKey(spaced)
      val title = ThreadTitle.create(spaced.title).fold(message => throw new IllegalStateException(message), identity)
      val now = ports.clock.nowMillis().toLong
      val original = spaced.thread.fold(PostRateSettings.copiedToThread(spaced.settings))(_.settings)
      val commands = if (acceptsCommands(spaced, board.settings, starred, now)) ThreadCommand.parse(context.form.message) else Nil
      val next = ThreadCommand.applyTo(commands, original, PhoebeLevel.minimum(board.settings))
      val posting = ThreadPosting(
        boardId = board.id,
        threadKey = key,
        title = title,
        createrId = spaced.createrId,
        sage = spaced.sage,
        kind = spaced.thread.fold(ThreadPostingKind.Create(next, creationLimit))(
          ThreadPostingKind.Reply(_)
        ),
        post = Post(
          resNo = spaced.number,
          name = form.name,
          mail = "",
          date = ports.clock.datDate(JsNumber.parseInt(spaced.unixtime)),
          id = spaced.posterId,
          message = form.message + (if (spaced.creating) SettingNote.append(original, next, 1, form.message) else ""),
          subject = Option.when(spaced.creating)(title.withCreator(spaced.createrId)),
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
        rateLimit = rateLimit,
        starred = starred
      )
      ports.writeThread(posting).flatMap {
        case ThreadWriteResult.Written(number, observed) =>
          val written = spaced.copy(number = number)
          for {
            _ <- spaced.thread.fold(Future.unit)(applyCommands(written, board.id, key, _, commands, next, now))
            saved <- activity.fold(Future.successful(written))(_.written(written, posting))
            _ <- rateLimit.filter(_ => observed.nonEmpty).fold(Future.unit)(recordRate(saved, observed, _))
            _ <- publish(spaced, posting, number)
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
    * 連合の対象の投稿を配送します
    *
    * スレ立てと同時に変えた設定は、>>1の配送から有効にする
    *
    * @param context 投稿処理の途中の状態
    * @param posting 書き込んだ内容
    * @param number 確定したレス番号
    */
  private def publish(context: PostingContext, posting: ThreadPosting, number: Int): Future[Unit] = {
    val settings = posting.kind match {
      case ThreadPostingKind.Create(created, _) => context.settings.merged(created)
      case ThreadPostingKind.Reply(_)           => context.settings
    }
    (for {
      auth <- context.auth
      kind <- FederationPolicy.authorType(settings, context.form.mail, auth.isRegistered, context.form.showId, context.cap.isDefined)
    } yield ports.publish(LocalPost(posting.boardId, posting.threadKey, posting.post.copy(resNo = number), kind, auth.accountId)))
      .getOrElse(Future.unit)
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
      val title = ThreadTitle.create(form.subject).fold(message => throw new IllegalStateException(message), identity)
      def save(file: ArchiveIndexFile, value: String, etag: Option[String], label: String): Future[Unit] =
        ports.archive.write(file, value, etag).map { written =>
          if (!written) reject(PostingError.ArchiveConflict(label, site(context, FailureClock.Unixtime, UnsetTime)), context)
        }
      for {
        current <- ports.archive.read(index)
        entry = ArchiveIndexText.threadIndex(
          context.unixtime,
          form.key,
          title.withCreator(context.createrId).value,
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
    * コマンドを使える投稿かを判定します
    *
    * スレ主と★の出る投稿だけが使える
    * BBS_DISABLE_NUSI=checked の板とスレでは、スレ主は>>1でだけ使える
    */
  private def acceptsCommands(context: PostingContext, boardSettings: BbsSettings, starred: Boolean, now: Long): Boolean = {
    val nusiEnabled = !Seq(boardSettings, context.settings).exists(_.checked("BBS_DISABLE_NUSI"))
    def byOwner = context.auth.exists { auth =>
      context.thread.forall(thread =>
        nusiEnabled && thread.creatorLog.exists(log => log.resNo == 1 && log.expiresAt > now) &&
          thread.owner.exists(_.matches(ThreadOwner("", "", auth.accountId)))
      )
    }
    boardSettings.orElse("BBS_THREAD_SETTINGS", "on") == "on" && (starred || byOwner)
  }

  /**
    * 返信に書かれたコマンドを適用します
    *
    * 設定の変更と追記の内容を>>1の末尾に足し、!stop なら最後に停止か停止の解除をする
    * 書き込みは済んでいるため、適用できなくても投稿は失敗にせず、監査記録に残す
    *
    * @param context 書き込み後の状態
    * @param board 板ID
    * @param key スレッドキー
    * @param thread 書き込む前のスレッド
    * @param commands コマンド
    * @param next 適用後のスレ設定
    * @param now 現在時刻（Unixミリ秒）
    */
  private def applyCommands(
      context: PostingContext,
      board: BoardId,
      key: ThreadKey,
      thread: ThreadSnapshot,
      commands: List[ThreadCommand],
      next: BbsSettings,
      now: Long
  ): Future[Unit] = {
    def attempt(failure: String)(applied: => Future[Boolean]): Future[Boolean] =
      Future.delegate(applied).recover { case NonFatal(_) => false }.flatMap { done =>
        if (done) Future.successful(true)
        else activity.fold(Future.unit)(_.event(context, failure, now)).map(_ => false)
      }
    val first = thread.posts.headOption.fold("")(_.message)
    for {
      changed <- if (next == thread.settings) Future.successful(false)
      else attempt("post_setting_conflict")(ports.changeSettings(board, key, thread.settings, next))
      note = if (changed) SettingNote.append(thread.settings, next, context.number, first) else ""
      added = commands.collectFirst { case ThreadCommand.Add(text) => SettingNote.add(text, context.number, first + note) }
      notes = note + added.getOrElse("")
      _ <- if (notes.isEmpty) Future.successful(true)
      else attempt("post_setting_note_failed")(ports.appendToFirstPost(board, key, notes))
      _ <- if (!commands.contains(ThreadCommand.Stop)) Future.successful(true)
      else attempt("post_stop_failed")(ports.stopThread(board, key, !thread.stopped).map(_ => true))
    } yield ()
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
    * @param cookie 発行したセッションの Set-Cookie の値
    * @param context 打ち切った時点の状態
    */
  private final case class Confirm(cookie: String, context: PostingContext) extends RuntimeException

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
    s"PON=$pon; Max-Age=63072000; path=/; ${if (!monazilla) "Secure;" else ""} HttpOnly"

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
