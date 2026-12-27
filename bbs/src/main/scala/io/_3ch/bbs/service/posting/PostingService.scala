package io._3ch.bbs.service.posting

import io._3ch.bbs.domain.posting.{ArchiveIndexFile, PostRateObservation}
import io._3ch.bbs.service.posting.ports.PostingAccount
import io._3ch.bbs.domain.account.{AuthenticationFailure, EdgeDefense, EdgeSignal}
import io._3ch.bbs.domain.posting.{
  ClientIdentity, FailureClock, FailureSite, GlobalThread, KeyIp, NusiMark, PostFormLimits, PostRouting, PostingContext, PostingError,
  PostingIdentity, PostingStage, PostingUser, ReplyThread, ThreadOwner, ThreadPosting, ThreadWriteResult
}
import io._3ch.bbs.domain.posting.moderation.{
  BypassPoster, ModerationDecision, ModerationInput, PostRateCheck, PostRateIdentity, PostRateSettings, ThreadCreationLimit,
  ThreadCreationNetwork, ThreadCreationRequest, ThreadCreationSettings
}
import io._3ch.bbs.external.web.URL
import io._3ch.bbs.util.SjisEncoding
import io._3ch.common.domain.{BbsSettings, BoardId, ThreadKey}
import io._3ch.common.domain.account.Phoebe
import io._3ch.common.domain.identity.{
  DateSalt, IdentifierAxes, IdentifierAxis, IdentifierPolicy, PosterIdentity, PublicIdentifier, ShikibetsuFormat, ShikibetsuMode,
  ShikibetsuSeeds, SlipMode
}
import io._3ch.common.domain.posting.{
  ArchiveIndexText, CapHandle, MailCommands, DatLineFormatter, NameField, PhoebeAdmission, PhoebeCommand, PostForm, PostKind, SageRule,
  ThreadPhoebeRequest, UserInfo
}
import io._3ch.common.text.JsNumber

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.Try
import scala.util.control.NonFatal

/** bbs.cgi の書き込み。段の並びはこのクラスの post だけで決まる。salt は投稿者の照合値に混ぜる秘密の値で、saltConfigured が false なら公開識別子の鍵を作らない */
final class PostingService(ports: PostingPorts, salt: String, saltConfigured: Boolean) {
  import PostingService.*

  /** 書き込む。拒否は Rejected で返し、規制ルールの読込失敗などの想定外の障害は Future の失敗になる */
  def post(request: PostingRequest): Future[PostingOutcome] =
    (for {
      saltHash <- ports.hasher.sha256Hex(salt)
      checked <- checkRequest(initial(request, saltHash), request)
      read <- readForm(checked, request)
      capped <- processCap(read)
      _ =
        GlobalThread.postingError(capped.form.key, capped.form.kind == PostKind.NewThread, capped.cap.isDefined).foreach(reject(_, capped))
      (board, boardRead) <- boardSettings(capped)
      threadRead <- threadSettings(boardRead, board)
      identifiedRaw <- identify(threadRead)
      authenticated <- authenticate(identifiedRaw, request)
      identified = identifiedRaw.copy(sessionCookie = authenticated.sessionCookie)
      user = authenticated.user
      userInfo = UserInfo(
        if (authEnabled) user.fold("")(_.displayId) else "",
        identified.identity.host,
        identified.identity.asn,
        identified.identity.country,
        identified.identity.region,
        identified.identity.city,
        if (authEnabled && authenticated.device.nonEmpty) authenticated.device else identified.identity.deviceInfo,
        identified.identity.userAgent
      )
      account <- capLevel(authenticated, userInfo)
      bypass = BypassPoster(account.roles, identified.cap.isDefined, user.isDefined, account.lv)
      _ = admit(identified, account, request)
      _ <- edge(identified, account, authenticated.lv, request)
      moderated <- moderate(identified, userInfo, bypass)
      sized = PostFormLimits.check(moderated.form, moderated.settings, moderated.number, moderated.cap.exists(_.strong))
        .fold(reject(_, moderated), form => moderated.copy(form = form))
      creationLimit <- threadCreationLimit(sized, request, board.settings, bypass)
      named <- makeShikibetsu(sized, board, account, request)
      (marked, owner) <- markNusi(named, user, board.settings)
      decided = marked.copy(sage =
        SageRule.sage(marked.number, marked.form.mail, marked.form.key, marked.unixtime, marked.settings, ports.random.next())
      )
      rateLimit <- postRateCheck(decided, board.settings, user, bypass, request)
      phoebe <- phoebeCommand(decided, account, board.settings)
      (written, swallowed) <-
        updateThread(decided, board, creationLimit, owner, rateLimit, phoebe, admissionOf(account, board.settings), account, userInfo)
      recorded <- if (swallowed) Future.successful(written) else record(written, request, account)
      outcome <- if (swallowed) Future.successful(PostingOutcome.Swallowed(written, headers(written)))
      else for {
        _ <- updateSubback(recorded)
        _ <- updateHeadline(recorded)
      } yield PostingOutcome.Posted(recorded, headers(recorded))
    } yield outcome).recover {
      case Rejected(error, context) => PostingOutcome.Rejected(error, context, headers(context))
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
      : Seq[(String, String)] = (context.ponCookie.toList ++ context.sessionCookie).map("Set-Cookie" -> _)

  private def authEnabled: Boolean = ports.accounts.isDefined

  /** 認証を有効にした環境だけアカウントで投稿者を決める。無効なら従来どおり users から引く */
  private def authenticate(context: PostingContext, request: PostingRequest): Future[PostingAccount] = ports.accounts match {
    case None           => ports.users.current().map(user => PostingAccount(user))
    case Some(accounts) => accounts.authenticate(context.mailCommands, context.capKey, request, context.unixtime.toDouble)
        .map(_.fold(reason => reject(PostingError.Authentication(reason), context), identity))
  }

  /** 認証を有効にした環境で、書き込みの条件を確かめる。Web 版と !auth ではログインが必須で、BBS_PHOEBE（スレ設定を優先）では Lv を求める。旧キャップは対象外 */
  private def admit(context: PostingContext, account: PostingAccount, request: PostingRequest): Unit =
    if (authEnabled && !account.legacyCap) {
      if (account.user.isEmpty && (!request.isMonazilla || context.mailCommands.auth))
        reject(PostingError.Authentication(AuthenticationFailure.LoginRequired), context)
      val required = Phoebe.required(context.settings.get("BBS_PHOEBE"))
      if (!Phoebe.admits(account.lv, required, account.staff)) reject(levelError(account, required), context)
    }

  /** Lv 不足の拒否。未ログインならログインを求め、認証済みなら必要 Lv を示す */
  private def levelError(account: PostingAccount, required: Int): PostingError =
    if (account.user.isEmpty) PostingError.Authentication(AuthenticationFailure.LoginRequired)
    else PostingError.AuthenticationLevel(required)

  /** 認証を有効にした環境で、phoebe.cgi の上限ルールに当てはまる投稿の実効 Lv を抑える。アカウントの Lv は変えず、旧キャップは対象外 */
  private def capLevel(account: PostingAccount, userInfo: UserInfo): Future[PostingAccount] =
    if (!authEnabled || account.user.isEmpty || account.legacyCap) Future.successful(account)
    else ports.phoebe.load().map(rules => account.copy(lv = rules.cap(account.lv, userInfo.text)))

  /**
    * 認証を有効にした環境のエッジ防御として、データセンターの AS からの投稿を判定する。
    * 免除するのは、役割（admin・delete・regulate）の保持者とキャップ付きの投稿、および、認証済みでアカウント作成から7日以上たち、phoebe.cgi の上限をかける前の Lv が3以上の投稿者。旧キャップは対象外
    */
  private def edge(context: PostingContext, account: PostingAccount, accountLv: Int, request: PostingRequest): Future[Unit] =
    if (!authEnabled || account.legacyCap) Future.unit
    else ports.edge.load().map { rules =>
      val signal = EdgeSignal(request.asn.getOrElse(""), request.country.getOrElse(""), None, None, request.userAgent)
      val exempted = account.staff || context.cap.isDefined ||
        (account.user.isDefined && EdgeDefense.exempt(accountLv, account.createdAt, context.unixtime.toDouble))
      val decision = EdgeDefense.check(rules, signal, browser = false, exempted)
      Try(ports.edge.report("bbs.cgi", signal, decision))
      if (decision.reject) reject(PostingError.Authentication(AuthenticationFailure.Datacenter), context)
    }

  /** 成功した投稿をアカウントに記録する。記録の失敗は投稿の成否に含めず、発行し直した Cookie だけを差し替える */
  private def record(context: PostingContext, request: PostingRequest, account: PostingAccount): Future[PostingContext] =
    ports.accounts match {
      case None           => Future.successful(context)
      case Some(accounts) =>
        Future.unit.flatMap(_ => accounts.posted(context, request, account))
          .recover { case NonFatal(error) => Try(accounts.recordFailed(error)); None }
          .map(_.fold(context)(cookie => context.copy(sessionCookie = Some(cookie))))
    }

  private def checkRequest(context: PostingContext, request: PostingRequest): Future[PostingContext] = Future {
    request.validate.foreach(reject(_, context))
    context.copy(identity =
      context.identity.copy(userAgent = request.browserUserAgent, browserInfo = request.browserInfo, host = request.host)
    )
  }

  private def readForm(context: PostingContext, request: PostingRequest): Future[PostingContext] = request.body().map { bytes =>
    PostingFormDecoder.decode(bytes, request.isMonazilla).flatMap(PostRouting.route(_, context.unixtime)) match {
      case Left((error, form)) =>
        // 拒否画面にメール欄が出るので、認証の設定によらずパスワードと認証キーを除く
        reject(error, context.copy(form = form.copy(mail = MailCommands.parse(form.mail).plain)))
      case Right(form) =>
        if (!authEnabled) context.copy(form = form)
        else {
          val commands = MailCommands.parse(form.mail)
          context.copy(form = form.copy(mail = commands.plain), mailCommands = commands)
        }
    }
  }

  private def processCap(context: PostingContext): Future[PostingContext] =
    (if (authEnabled) context.mailCommands.capPassword else CapHandle.password(context.form.mail)) match {
      case None           => Future.successful(context)
      case Some(password) =>
        CapKey.of(ports.hasher, password, context.identity.salt).flatMap(value => ports.caps.find(value).map(cap => (value, cap))).map {
          case (value, cap) =>
            context.copy(
              cap = cap,
              capKey = Option.when(cap.isDefined)(value),
              form = cap.fold(context.form)(handle => context.form.copy(name = handle.displayName(context.form.name)))
            )
        }
    }

  private def boardSettings(context: PostingContext): Future[(PostingBoard, PostingContext)] =
    guarded(context, PostingStage.BoardSettings, FailureClock.Time) {
      val board = BoardId.create(context.form.bbs).fold(_ => reject(PostingError.ForbiddenBoard, context), identity)
      ports.settings.boardSettings(board).map(settings => (PostingBoard(board, settings), context.copy(settings = settings)))
    }

  private def threadSettings(context: PostingContext, board: PostingBoard): Future[PostingContext] =
    guarded(context, PostingStage.ThreadDataAndSettings, FailureClock.Unixtime) {
      if (context.settings.checked("BBS_HEISA")) reject(PostingError.Closed, context)
      if (context.form.kind == PostKind.NewThread) ports.threads.datBeforeCreation(board.id, context.form.key).map { dat =>
        if (dat.nonEmpty) reject(PostingError.DuplicateKey, context)
        context.copy(number = 1, title = context.form.subject)
      }
      else ports.threads.readForReply(board.id, context.form.key).map { snapshot =>
        val thread = ReplyThread.open(snapshot.dat, context.form.bbs, context.form.key).fold(reject(_, context), identity)
        val replying = context.copy(
          number = thread.number,
          title = thread.title,
          settings = context.settings.merged(snapshot.settings),
          threadOwner = snapshot.owner
        )
        if (replying.settings.checked("BBS_HEISA")) reject(PostingError.Closed, replying)
        replying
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

  /** スレ立て規制の判定に渡す値を作る。BBS_THREAD_PASS で免除される投稿者は、判定も記録もせず、設定に誤りがあっても拒否しない */
  private def threadCreationLimit(
      context: PostingContext,
      request: PostingRequest,
      boardSettings: BbsSettings,
      bypass: BypassPoster
  ): Future[Option[ThreadCreationLimit]] =
    if (!context.creating) Future.successful(None)
    else {
      if (BoardId.create(context.form.bbs).isLeft) reject(PostingError.ForbiddenBoard, context)
      if (context.form.key.toLongOption.toRight("").flatMap(ThreadKey.create).isLeft) reject(PostingError.InvalidKey, context)
      if (ThreadCreationSettings.pass(boardSettings).exempts(bypass)) Future.successful(None)
      else {
        val settings = ThreadCreationSettings.fromSettings(boardSettings).fold(
          reason => reject(PostingError.InvalidCreationSettings(reason), context),
          identity
        )
        val network = ThreadCreationNetwork.group(request.country, request.asn, request.region, settings.asOnly)
        for {
          ipHash <- digest(context, canonicalIp(request.connectingIp.getOrElse("")))
          uaHash <- digest(context, request.userAgent)
          networkHash <- digest(context, network)
          titleHash <- digest(context, context.form.subject)
        } yield Some(ThreadCreationLimit(settings.limits, ThreadCreationRequest(ClientIdentity(ipHash, uaHash, networkHash), titleHash)))
      }
    }

  /** 名前欄の識別子と ID 欄を付ける。BBS_SLIP を指定した板は公開識別子、ほかは BBS_ID_SHIKIBETSU の従来の方式 */
  private def makeShikibetsu(
      context: PostingContext,
      board: PostingBoard,
      account: PostingAccount,
      request: PostingRequest
  ): Future[PostingContext] = {
    val suffix = PostingUser.nameSuffix(account.user, context.form.showId, context.cap.isDefined)
    def named(shikibetsu: String, name: String): PostingContext =
      context.copy(shikibetsu = shikibetsu, moderationShikibetsu = shikibetsu, form = context.form.copy(name = name))
    IdentifierPolicy.resolve(board.settings, SjisEncoding.isJisX0208).filter(_ => context.cap.isEmpty) match {
      case None =>
        val shikibetsu = if (context.cap.isDefined) Future.successful("★")
        else legacyShikibetsu(ShikibetsuMode.parse(context.settings.orElse("BBS_ID_SHIKIBETSU", "checked")), context, account, request)
        shikibetsu.map(value => named(value, NameField.withIdentity(context.form.name, suffix, value)))
      case Some(policy) =>
        for {
          identifier <- publicIdentifier(policy, board.id, context, account, request)
          moderation <- moderationShikibetsu(context, account, request)
        } yield {
          val name = if (identifier.slip.isEmpty) context.form.name + suffix
          else NameField.withIdentity(context.form.name, suffix, identifier.slip)
          named(identifier.slip, name).copy(dateId = identifier.id, moderationShikibetsu = moderation)
        }
    }
  }

  /** BBS_SLIP の板の公開識別子。派生値が要るのに秘密値が無ければ Future の失敗にし、書き込みに進まない */
  private def publicIdentifier(
      policy: IdentifierPolicy,
      board: BoardId,
      context: PostingContext,
      account: PostingAccount,
      request: PostingRequest
  ): Future[PublicIdentifier] = {
    val poster = account.user.fold[PosterIdentity](PosterIdentity.Anonymous)(user => PosterIdentity.Account(user.accountKey))
    PublicIdentifier.keyless(policy, poster) match {
      case Some(fixed) => Future.successful(fixed)
      case None        =>
        val needsAxes = policy.mode == SlipMode.Vvv || policy.mode == SlipMode.Vvvvv
        for {
          key <- if (!saltConfigured) Future.failed(new IllegalStateException("salt is not configured"))
          else ports.hasher.hmacSha256Hex(context.identity.salt, "3ch-slip-key/2")
          axes <- if (needsAxes) identifierAxes(account, request) else Future.successful(IdentifierAxes(Map.empty))
          identifier <- new PublicIdentifierRenderer(ports.hasher, key).render(
            policy,
            board,
            context.unixtime.toLong,
            IdentifierSubject(context.identity.asn, context.identity.region, axes, account.lv, poster, context.form.isMonazilla)
          )
        } yield identifier
    }
  }

  /** 公開識別子の板の連投規制には、表示しない従来の checked の識別子を使う。BBS_ID_SHIKIBETSU が checked 以外なら照合しないので空 */
  private def moderationShikibetsu(context: PostingContext, account: PostingAccount, request: PostingRequest): Future[String] =
    ShikibetsuMode.parse(context.settings.orElse("BBS_ID_SHIKIBETSU", "checked")) match {
      case ShikibetsuMode.Checked => legacyShikibetsu(ShikibetsuMode.Checked, context, account, request)
      case _                      => Future.successful("")
    }

  private def legacyShikibetsu(
      mode: ShikibetsuMode,
      context: PostingContext,
      account: PostingAccount,
      request: PostingRequest
  ): Future[String] = {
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
    mode match {
      case ShikibetsuMode.Checked =>
        for {
          region <- id(seeds.regionSeed)
          city <- id(seeds.citySeed)
          asn <- id(seeds.asnSeed)
          userAgent <- hasher.sha256Hex(seeds.userAgentSeed)
        } yield ShikibetsuFormat.checked(identity.country, region, city, asn, userAgent)
      case ShikibetsuMode.Phoebe =>
        for {
          axes <- identifierAxes(account, request)
          region <- id(seeds.regionSeed)
          asn <- id(seeds.asnSeed)
          parts <- Future.traverse(IdentifierAxis.values.toSeq) { axis =>
            val value = axes.value(axis)
            if (value.isEmpty) Future.successful(IdentifierAxes.Missing) else id(seeds.axisSeed(axis, value)).map(_.take(3))
          }
        } yield ShikibetsuFormat.phoebe(identity.country, region, asn, parts, account.lv)
      case mode => Future.successful(ShikibetsuFormat.plain(mode, identity.country, identity.region, identity.city, identity.asn))
    }
  }

  /** phoebe 書式の5軸を決める。認証済みで端末ハッシュがあればそれを使い、無ければ UA 解析表で解析した値を使う */
  private def identifierAxes(account: PostingAccount, request: PostingRequest): Future[IdentifierAxes] =
    IdentifierAxes.fromDevice(account.device).filter(_ => authEnabled) match {
      case Some(axes) => Future.successful(axes)
      case None       => ports.agents.load().map { table =>
          IdentifierAxes.fromAgent(
            table.profile(request.userAgent),
            request.userAgent,
            request.secChUaFullVersionList.getOrElse(request.secChUa),
            request.acceptLanguage
          )
        }
    }

  /** スレ立てなら保存するスレ主を返し、>>1 とスレ主のアカウントの返信は名前欄に (主) を付ける。キャップは対象外（docs/トリップ・ID廃止とスレ主表示.md §2.4） */
  private def markNusi(
      context: PostingContext,
      user: Option[PostingUser],
      boardSettings: BbsSettings
  ): Future[(PostingContext, Option[ThreadOwner])] =
    if (context.cap.isDefined) Future.successful((context, None))
    else for {
      ipHash <- digest(context, context.identity.ip.fold("")(KeyIp.of))
      accountHash <- digest(context, user.fold("")(_.accountKey))
    } yield {
      val poster = ThreadOwner(ipHash, context.shikibetsu, accountHash)
      val marked = NusiMark.applies(
        cap = false,
        noNusi = context.form.noNusi,
        boardDisabled = boardSettings.checked("BBS_DISABLE_NUSI"),
        threadDisabled = context.settings.checked("BBS_DISABLE_NUSI"),
        creating = context.creating,
        owner = if (context.creating) Some(poster) else context.threadOwner(),
        accountHash = accountHash
      )
      val named = if (marked) context.copy(form = context.form.copy(name = context.form.name + NusiMark.suffix)) else context
      (named, Option.when(context.creating)(poster))
    }

  /** 連投規制の判定に渡す値を作る。判定しない投稿（off、BBS_LIVE、回避レベルで免除したもの）は None を返す。aid には認証した投稿者の accountKey を入れ（未認証なら空）、キャップの識別子（★）は空にして照合に使わない */
  private def postRateCheck(
      context: PostingContext,
      boardSettings: BbsSettings,
      user: Option[PostingUser],
      bypass: BypassPoster,
      request: PostingRequest
  ): Future[Option[PostRateCheck]] = {
    val settings = PostRateSettings.from(boardSettings, context.settings)
    if (!settings.applies(bypass)) Future.successful(None)
    else for {
      ip <- digest(context, canonicalIp(request.connectingIp.getOrElse("")))
      mode = ShikibetsuMode.parse(context.settings.orElse("BBS_ID_SHIKIBETSU", "checked"))
      shiki <- digest(context, PostRateSettings.shikiSource(mode, context.cap.isDefined, context.moderationShikibetsu))
      aid <- digest(context, user.fold("")(_.accountKey))
    } yield Some(PostRateCheck(settings.level, PostRateIdentity(ip, shiki, aid), settings.board, settings.thread))
  }

  /** 書き込む直前に Thread DO で判定し直す BBS_PHOEBE の条件を作る。認証を有効にしていない環境と旧キャップでは None を返す */
  private def admissionOf(account: PostingAccount, boardSettings: BbsSettings): Option[PhoebeAdmission] =
    Option.when(authEnabled && !account.legacyCap)(PhoebeAdmission(
      account.lv,
      account.staff,
      Phoebe.required(boardSettings.get("BBS_PHOEBE"))
    ))

  /** 本文先頭の !バルサン と !SETTING:BBS_PHOEBE:n をスレ設定の変更として扱う。スレ立て人と staff 以外が書いたコマンドは無視して、通常の投稿にする */
  private def phoebeCommand(
      context: PostingContext,
      account: PostingAccount,
      boardSettings: BbsSettings
  ): Future[Option[ThreadPhoebeRequest]] =
    PhoebeCommand.parse(context.form.message).filter(_ => authEnabled) match {
      case None          => Future.successful(None)
      case Some(command) =>
        val nusiDisabled = boardSettings.checked("BBS_DISABLE_NUSI") || context.settings.checked("BBS_DISABLE_NUSI")
        val owner = account.user.filter(_ => !nusiDisabled) match {
          case None                        => Future.successful(false)
          case Some(_) if context.creating => Future.successful(true)
          case Some(user)                  => digest(context, user.accountKey).map(hash => context.threadOwner().exists(_.ownedBy(hash)))
        }
        owner.map(command.request(_, account.staff, Phoebe.required(boardSettings.get("BBS_PHOEBE")), account.lv))
    }

  /** dat に追記する。連投規制のコピペ吸い込みで捨てた場合は真を返す */
  private def updateThread(
      context: PostingContext,
      board: PostingBoard,
      creationLimit: Option[ThreadCreationLimit],
      owner: Option[ThreadOwner],
      rateLimit: Option[PostRateCheck],
      phoebe: Option[ThreadPhoebeRequest],
      admission: Option[PhoebeAdmission],
      account: PostingAccount,
      userInfo: UserInfo
  ): Future[(PostingContext, Boolean)] = {
    val spaced = context.copy(form = context.form.copy(message = DatLineFormatter.spaceFirstBreak(context.form.message)))
    guarded(spaced, PostingStage.ThreadWrite, FailureClock.Unixtime) {
      val form = spaced.form
      val create = spaced.creating
      val dat = DatLineFormatter.datLine(
        form.name,
        ports.clock.datDate(JsNumber.parseInt(spaced.unixtime)) + spaced.dateId.fold("")(" " + _),
        form.message,
        if (create) spaced.title else ""
      )
      val posting = ThreadPosting(
        bbs = Some(form.bbs),
        key = Some(form.key),
        title = Some(spaced.title),
        sage = spaced.sage,
        maxThreads = Some(spaced.settings.int("BBS_MAX_MENU_THREAD", "700")),
        create = create,
        initialSettings = Option.when(create)(PostRateSettings.copiedToThread(spaced.settings).toThreadSettings),
        creationLimit = creationLimit,
        owner = owner,
        rateLimit = rateLimit,
        phoebe = phoebe,
        admission = admission
      )
      ports.threads.addRes(board.id, form.key, dat, DatLineFormatter.logLine(spaced.number.toString, userInfo.text), posting).map {
        case ThreadWriteResult.Written(number, observed) =>
          rateLimit.filter(_ => observed.nonEmpty).foreach { check =>
            Try(ports.rateLog.record(PostRateObservation(
              form.bbs,
              form.key,
              number,
              observed,
              check.identity.ip,
              check.identity.shiki
            ))).getOrElse(())
          }
          (spaced.copy(number = number), false)
        case ThreadWriteResult.Swallowed(number)  => (spaced.copy(number = number), true)
        case ThreadWriteResult.Refused(rejection) =>
          reject(PostingError.ThreadRefused(rejection, site(spaced, FailureClock.Unixtime, spaced.time)), spaced)
        case ThreadWriteResult.LevelRequired(required)    => reject(levelError(account, required), spaced)
        case ThreadWriteResult.CreationLimited(rejection) => reject(PostingError.ThreadCreation(rejection), spaced)
        case ThreadWriteResult.RateLimited(rejection)     => reject(PostingError.PostRate(rejection), spaced)
      }
    }
  }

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

  /** 段の途中で起きた例外を内部エラーにする。受付時刻を出すのは BoardSettings とスレの読み込み・書き込みの段だけで、ほかの段では出さない */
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

object PostingService {

  /** 段の途中で拒否したときの理由とその時点の状態。post の中だけで使う */
  private final case class Rejected(error: PostingError, context: PostingContext) extends RuntimeException

  /** 書き込み先の板と、スレ設定で上書きする前の板設定 */
  private final case class PostingBoard(id: BoardId, settings: BbsSettings)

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

  /** スレ立て規制と連投規制に使う IP。IPv6 は URL の hostname で正規化する */
  private def canonicalIp(ip: String): String =
    if (ip.contains(":")) Try(new URL(s"http://[$ip]/").hostname).getOrElse(ip.toLowerCase) else ip
}
