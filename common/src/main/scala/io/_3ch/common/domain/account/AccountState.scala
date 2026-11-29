package io._3ch.common.domain.account

/** 認証後に HTTP 層へ返す情報。資格情報とキーのハッシュは含めない。createdAt はエッジ防御の免除に使うアカウントの作成時刻 */
final case class AccountDescription(
    aid: String,
    uid: String,
    kind: AccountKind,
    generation: Int,
    expiresAt: Option[Double],
    lv: Int,
    roles: Roles,
    agreedAt: Double,
    agreementVersion: String,
    createdAt: Double = 0
)

/** アカウントに結び付いた端末について、初めて観測した時と最後に観測した時の記録 */
final case class AccountDevice(hash: String, firstSeen: Double, lastSeen: Double, keyIpHash: String) {
  def valid: Boolean = hash.matches("[pgu](?:[0-9a-f]{18}|[0-9a-f]{16})") && DedicatedBrowserTokens.validHash(keyIpHash) &&
    AccountProfile.validTime(firstSeen) && AccountProfile.validTime(lastSeen) && lastSeen >= firstSeen
}

/** 書き込みと認証キーの照合の経路 */
enum AccountVia(val code: String) {
  case Web extends AccountVia("web")
  case Token extends AccountVia("token")
  case Cap extends AccountVia("cap")
}
object AccountVia {
  def parse(code: String): Option[AccountVia] = AccountVia.values.find(_.code == code)
}

/** アカウントに結び付いた書き込みの結果。本文の抜粋は、保存する前に長さを制限する */
final case class AccountPost(
    t: Double,
    via: AccountVia = AccountVia.Web,
    tokenId: Option[String] = None,
    capId: Option[String] = None,
    result: String = "posted",
    bbs: String = "",
    key: String = "",
    title: String = "",
    resNum: Int = 0,
    excerpt: String = "",
    asn: String = "",
    asName: String = "",
    country: String = "",
    region: String = "",
    uaLabel: String = "",
    deviceHash: Option[String] = None,
    id: String = "",
    shikibetsu: String = "",
    network: String = ""
) {
  def shortened: AccountPost = copy(excerpt = AccountPost.excerptOf(excerpt))
  def tokenPost: TokenPost = TokenPost(t, bbs, key, title, resNum, AccountPost.excerptOf(excerpt), network)
}
object AccountPost {
  val excerptLength: Int = 40

  /** 本文の改行タグを空白にして四十文字以内に切る。HTML の文字参照の途中では切らない */
  def excerptOf(message: String): String = {
    val text = message.replace("<br>", " ")
    if (text.length <= excerptLength) text
    else {
      val cut = text.take(excerptLength)
      val amp = cut.lastIndexOf('&')
      if (amp >= 0 && cut.indexOf(';', amp) < 0 && text.indexOf(';', amp) > 0 && text.indexOf(';', amp) - amp <= 10) cut.take(amp) else cut
    }
  }
}

/** 専ブラキーの照合で拒否した記録。ログ本体とは別に、新しい順に上限の件数まで残す。漏れたキーで試行されても、書き込み記録は押し出されない */
object AccountRejectionLog {
  val limit: Int = 20

  def append(entries: Vector[AccountPost], entry: AccountPost): Vector[AccountPost] = (entry.shortened +: entries).take(limit)
}

/** 書き込み時に得た端末の情報。ハッシュは service 層で生成する */
final case class AccountObservation(deviceHash: String = "", keyIpHash: String = "")

/** クライアント ID からの移行先。パスワード方式は新しい資格情報を、Google は sub の HMAC と参考のアドレスを持つ */
enum AccountConversion {
  case ToPassword(credential: PasswordCredential)
  case ToGoogle(subHash: String, email: Option[String])
}

/** 退会時に外す索引と KV の値。loginId と email は索引の HMAC を計算する前の値、googleSubHash は google 索引のキー、caps は失効させたキャップを表す */
final case class Withdrawal(loginId: Option[String], email: Option[String], googleSubHash: Option[String], caps: Vector[AccountCap])

/** パスワード照合の結果 */
enum PasswordAttempt {
  case Accepted
  case Failed
}

/** アカウントの状態遷移。現在時刻は呼び出し元から UNIX 秒で受ける */
final case class AccountState(
    profile: AccountProfile,
    level: AccountLevel,
    roles: Roles = Roles(),
    tokens: Vector[DedicatedBrowserToken] = Vector.empty,
    devices: Vector[AccountDevice] = Vector.empty,
    caps: Vector[AccountCap] = Vector.empty,
    credential: Option[PasswordCredential] = None,
    readiness: AccountReadiness = AccountReadiness.Ready,
    pending: Map[PendingKind, PendingToken] = Map.empty
) {
  def valid: Boolean = profile.valid && level.valid && roles.permitted(profile.kind) &&
    tokens.forall(_.valid) && tokens.map(_.tokenId).distinct.sizeIs == tokens.size && tokens.map(_.hash).distinct.sizeIs == tokens.size &&
    devices.sizeIs <= 10 && devices.forall(_.valid) && devices.map(_.hash).distinct.sizeIs == devices.size &&
    caps.forall(_.valid) && caps.map(_.capId).distinct.sizeIs == caps.size && caps.map(_.hash).distinct.sizeIs == caps.size &&
    pending != null && pending.forall { case (kind, token) => token.valid && (kind == PendingKind.Email) == token.email.isDefined } &&
    readiness != null && credential != null &&
    (profile.kind match {
      case AccountKind.Password => credential.forall(value => value != null && value.valid) &&
        (readiness == AccountReadiness.Pending || credential.isDefined)
      case AccountKind.Google => credential.isEmpty &&
        (readiness == AccountReadiness.Pending || profile.googleSubHash.exists(DedicatedBrowserTokens.validHash))
      case AccountKind.Client => credential.isEmpty
    })

  def description: AccountDescription = AccountDescription(
    profile.aid,
    profile.uid,
    profile.kind,
    profile.generation,
    profile.expiresAt,
    level.effective,
    roles,
    profile.agreedAt,
    profile.agreementVersion,
    profile.createdAt
  )

  /** 不正な状態、登録準備中、凍結、停止、退会のアカウントと、期限切れのクライアント ID を拒否する */
  def usable(now: Double): Either[AccountRejection, Unit] = {
    if (!AccountProfile.validTime(now) || !valid) Left(AccountRejection.Invalid)
    else if (readiness == AccountReadiness.Pending) Left(AccountRejection.Pending)
    else profile.status match {
      case AccountStatus.Frozen                         => Left(AccountRejection.Frozen)
      case AccountStatus.Banned                         => Left(AccountRejection.Banned)
      case AccountStatus.Deleted                        => Left(AccountRejection.Deleted)
      case AccountStatus.Active if profile.expired(now) => Left(AccountRejection.Expired)
      case AccountStatus.Active                         => Right(())
    }
  }

  /** 投稿時の世代を照合する。キー由来の投稿では、キーが有効かどうかと、UA ハッシュが完全に一致するかも確認する */
  def describe(
      aid: String,
      generation: Int,
      now: Double,
      tokenId: Option[String] = None,
      uaHash: Option[String] = None
  ): Either[AccountRejection, AccountDescription] = {
    if (aid != profile.aid || generation != profile.generation) Left(AccountRejection.Generation)
    else for {
      _ <- usable(now)
      _ <- tokenId.fold[Either[AccountRejection, Unit]](Right(()))(id =>
        DedicatedBrowserTokens.describe(tokens, id, uaHash.getOrElse(""), now).map(_ => ())
      )
    } yield description
  }

  /** 所有アカウントとキャップが利用できる場合だけ、投稿用の情報を返す。自分で発行したキャップは、役割をすべて外すと使えなくなる。強キャップは、使う時点で admin である必要がある */
  def describeForCap(aid: String, hash: String, now: Double): Either[AccountRejection, (AccountDescription, AccountCap)] = {
    if (aid != profile.aid) Left(AccountRejection.Missing)
    else usable(now).flatMap { _ =>
      caps.find(cap =>
        cap.hash == hash && cap.active && (cap.issuedBy != profile.aid || (if (cap.strong) roles.admin else roles.values.nonEmpty))
      )
        .toRight(AccountRejection.CapRevoked).map(cap => (description, cap))
    }
  }

  /** 権限を持つ人は自分宛のキャップを一個まで登録できる。強キャップの登録と他人宛の発行ができるのは管理者だけで、クライアント ID には登録しない */
  def bindCap(cap: AccountCap, issuerIsAdmin: Boolean, now: Double): Either[AccountRejection, AccountState] = usable(now).flatMap { _ =>
    if (!cap.valid || cap.issuedAt > now || cap.revokedAt.isDefined || CapName.parse(cap.name) != Right(cap.name))
      Left(AccountRejection.Invalid)
    else if (profile.kind == AccountKind.Client) Left(AccountRejection.RolesForbidden)
    else if (caps.exists(c => c.capId == cap.capId || c.hash == cap.hash)) Left(AccountRejection.Exists)
    else if (!issuerIsAdmin && (cap.issuedBy != profile.aid || roles.values.isEmpty || cap.strong || caps.exists(_.active)))
      Left(AccountRejection.RolesForbidden)
    else Right(copy(caps = caps :+ cap))
  }

  /** キャップの記録を残して失効させ、失効させたキャップを返す。KV と索引の削除は呼び出し元で行う */
  def revokeCap(capId: String, now: Double): Either[AccountRejection, (AccountState, AccountCap)] = usable(now).flatMap { _ =>
    caps.find(_.capId == capId).toRight(AccountRejection.CapRevoked).map { found =>
      val revoked = if (found.active) found.copy(revokedAt = Some(now)) else found
      val updated = caps.map(cap => if (cap.capId == capId) revoked else cap)
      val kept =
        updated.filterNot(_.active).sortBy(cap => -cap.revokedAt.getOrElse(0d)).take(AccountState.revokedCapLimit).map(_.capId).toSet
      (copy(caps = updated.filter(cap => cap.active || kept.contains(cap.capId))), revoked)
    }
  }

  /** 有効なキャップを失効させ、表示名と強さは同じで照合値だけ新しいキャップを、同じ保存で登録する。失効させたキャップと新しいキャップを返す */
  def reissueCap(
      capId: String,
      nextId: String,
      nextHash: String,
      issuedBy: String,
      issuerIsAdmin: Boolean,
      now: Double
  ): Either[AccountRejection, (AccountState, AccountCap, AccountCap)] =
    caps.find(cap => cap.capId == capId && cap.active).toRight(AccountRejection.CapRevoked).flatMap { previous =>
      val next = AccountCap(nextId, previous.name, nextHash, previous.strong, issuedBy, now)
      revokeCap(capId, now).flatMap { case (revoked, old) => revoked.bindCap(next, issuerIsAdmin, now).map(state => (state, old, next)) }
    }

  /** 古い順の書き込み記録から、キャップごとの直近の書き込みを新しい順に返す */
  def capPosts(log: Vector[AccountPost], limit: Int = 5): Map[String, Vector[AccountPost]] =
    log.filter(post => post.via == AccountVia.Cap && post.result == "posted").groupBy(_.capId.getOrElse(""))
      .collect { case (id, posts) if caps.exists(_.capId == id) => id -> posts.reverse.take(limit) }

  def agreementRequired(version: String): Boolean = version.isEmpty || profile.agreementVersion != version

  /** 利用可能なアカウントの同意版と時刻を更新する。空の版は受け付けない */
  def agree(version: String, now: Double): Either[AccountRejection, AccountState] = usable(now).flatMap { _ =>
    if (version.isEmpty) Left(AccountRejection.Invalid)
    else Right(copy(profile = profile.copy(agreementVersion = version, agreedAt = now)))
  }

  /** 全端末の既存セッションを失効させる。世代が上限に達している場合は更新を拒否する */
  def bumpGeneration: Either[AccountRejection, AccountState] =
    if (profile.generation == Int.MaxValue) Left(AccountRejection.Invalid)
    else Right(copy(profile = profile.copy(generation = profile.generation + 1)))

  /** RPC から受けた UNIX 秒を確認して世代を進める */
  def bumpGeneration(now: Double): Either[AccountRejection, AccountState] =
    if (!AccountProfile.validTime(now)) Left(AccountRejection.Invalid) else bumpGeneration

  /** 管理者が Lv を固定する。None を渡すと固定を外し、投稿による昇格に戻す */
  def setLevelOverride(value: Option[Int], now: Double): Either[AccountRejection, AccountState] =
    if (!AccountProfile.validTime(now) || !valid) Left(AccountRejection.Invalid)
    else level.overridden(value).toRight(AccountRejection.Invalid).map(next => copy(level = next))

  /** 状態が変わったときだけ世代も進め、既存セッションを失効させる */
  def setStatus(status: AccountStatus): Either[AccountRejection, AccountState] =
    if (profile.status == status) Right(this) else bumpGeneration.map(s => s.copy(profile = s.profile.copy(status = status)))

  /** 役割を置き換える。クライアント ID への役割付与は拒否する。権限の判定は assignRoles と grantFirstAdmin で行う */
  private[account] def setRoles(next: Roles): Either[AccountRejection, AccountState] =
    if (!next.permitted(profile.kind)) Left(AccountRejection.RolesForbidden) else Right(copy(roles = next))

  /** actor の権限で役割を置き換える。変えられるのは admin だけで、上位の役割を持つ相手は操作できない */
  def assignRoles(next: Roles, actor: Roles, now: Double): Either[AccountRejection, AccountState] =
    if (!AccountProfile.validTime(now) || !valid) Left(AccountRejection.Invalid)
    else if (!actor.admin || !actor.manages(roles)) Left(AccountRejection.Forbidden)
    else setRoles(next)

  /** 初回の管理者として admin を足す。role:admin 索引にこのアカウントの有効な確保（claimed）がある場合に限る */
  def grantFirstAdmin(claimed: Boolean, now: Double): Either[AccountRejection, AccountState] =
    if (!claimed) Left(AccountRejection.Forbidden)
    else usable(now).flatMap(_ => setRoles(Roles(roles.values + AccountRole.Admin)))

  /** 退会していないアカウントが、索引の値（ログイン ID・Google の sub の HMAC・認証済みのアドレスの正規形）を今も持っているか */
  def holds(kind: AccountIndexKind, value: String): Boolean = profile.status != AccountStatus.Deleted &&
    (kind match {
      case AccountIndexKind.Login  => profile.loginId.contains(value)
      case AccountIndexKind.Google => profile.googleSubHash.contains(value)
      case AccountIndexKind.Email  => profile.emailVerifiedAt.isDefined &&
        profile.email.flatMap(EmailAddress.parse(_).toOption).exists(_.canonical == value)
      case _ => false
    })

  /** 利用できるアカウントの役割を返す。凍結や退会などの状態では空になる */
  def activeRoles(now: Double): Roles = if (usable(now).isRight) roles else Roles()

  /** 利用できる admin か。初回の管理者の確保で、有効な管理者を数えるのに使う */
  def activeAdmin(now: Double): Boolean = roles.admin && usable(now).isRight

  /** 初回の観測は保ったまま端末を更新し、最終観測が新しい十件を残す。空の端末は記録しない */
  def bindDevice(hash: String, keyIpHash: String, now: Double): Either[AccountRejection, AccountState] = usable(now).flatMap { _ =>
    if (hash.isEmpty) Right(this)
    else if (!hash.matches("[pgu](?:[0-9a-f]{18}|[0-9a-f]{16})") || !DedicatedBrowserTokens.validHash(keyIpHash))
      Left(AccountRejection.Invalid)
    else {
      val first = devices.find(_.hash == hash).fold(now)(_.firstSeen)
      Right(copy(devices =
        (AccountDevice(hash, first, now, keyIpHash) +: devices.filterNot(_.hash == hash)).sortBy(d => -d.lastSeen).take(10)
      ))
    }
  }

  /** 未使用キーを一個発行し、前の未使用キーを無効にする。平文は保持しない */
  def issueToken(tokenId: String, hash: String, now: Double): Either[AccountRejection, AccountState] =
    usable(now).flatMap(_ => DedicatedBrowserTokens.issue(tokens, tokenId, hash, now).map(ts => copy(tokens = ts)))

  /** 初回の UA の紐付けと照合をする。拒否する場合も、期限切れのキーを整理した結果を返す */
  def useToken(
      tokenId: String,
      uaHash: String,
      uaLabel: String,
      now: Double
  ): (AccountState, Either[AccountRejection, DedicatedBrowserToken]) = usable(now) match {
    case Left(rejection) => (this, Left(rejection))
    case Right(_)        =>
      val used = DedicatedBrowserTokens.use(tokens, tokenId, uaHash, uaLabel, now)
      (copy(tokens = used.tokens), used.result)
  }

  /** キーを無効にし、そのキーから発行した Cookie の次回照合を拒否させる */
  def revokeToken(tokenId: String, now: Double): Either[AccountRejection, AccountState] =
    usable(now).flatMap(_ => DedicatedBrowserTokens.revoke(tokens, tokenId, now).map(ts => copy(tokens = ts)))

  /** 照合に使う資格情報と、試行前の接続元のロック状態を返す。パスワード方式以外は拒否する */
  def passwordCheck(keyIpHash: String, now: Double): Either[AccountRejection, (PasswordCredential, LoginThrottleDecision)] = {
    if (!AccountProfile.validTime(now) || !valid || profile.kind != AccountKind.Password) Left(AccountRejection.Invalid)
    else credential.toRight(AccountRejection.Invalid).flatMap { value =>
      value.throttle.check(keyIpHash, now).left.map(_ => AccountRejection.Invalid).map(value -> _)
    }
  }

  /** 照合の結果を失敗計数へ反映する。ロック中の接続元は一致しても失敗にする */
  def afterPasswordAttempt(keyIpHash: String, matched: Boolean, now: Double): Either[AccountRejection, (AccountState, PasswordAttempt)] =
    passwordCheck(keyIpHash, now).flatMap { case (value, before) =>
      val updated =
        if (matched && !before.locked) value.throttle.recordSuccess(keyIpHash, now) else value.throttle.recordFailure(keyIpHash, now)
      updated.left.map(_ => AccountRejection.Invalid).map { update =>
        val next = copy(credential = Some(value.copy(throttle = update.state)))
        if (matched && !before.locked) (next, PasswordAttempt.Accepted) else (next, PasswordAttempt.Failed)
      }
    }

  /** ログイン成功時の再計算で、失敗計数を保ったまま現在の方式の資格情報へ置き換える */
  def rehashed(next: PasswordCredential): Either[AccountRejection, AccountState] = credential match {
    case Some(value) if profile.kind == AccountKind.Password && next != null && next.valid && !next.needsRehash =>
      Right(copy(credential = Some(next.copy(throttle = value.throttle))))
    case _ => Left(AccountRejection.Invalid)
  }

  /** パスワードを置き換えて世代を進め、全端末のセッションを失効させる。失敗計数と保留中のトークンは消す */
  def setPassword(next: PasswordCredential, now: Double): Either[AccountRejection, AccountState] = usable(now).flatMap { _ =>
    if (profile.kind != AccountKind.Password || next == null || !next.valid || next.updatedAt > now) Left(AccountRejection.Invalid)
    else bumpGeneration.map(_.copy(credential = Some(next.copy(throttle = LoginThrottle())), pending = Map.empty))
  }

  /** 索引の確定後に利用を開始する。済みなら同じ状態を返し、資格情報などが欠けていれば拒否する */
  def activate(now: Double): Either[AccountRejection, AccountState] = {
    val next = copy(readiness = AccountReadiness.Ready)
    if (!AccountProfile.validTime(now) || !valid) Left(AccountRejection.Invalid)
    else if (readiness == AccountReadiness.Ready) Right(this)
    else if (!next.valid) Left(AccountRejection.Invalid)
    else Right(next)
  }

  /** Google の sub の HMAC が一致する利用可能なアカウントの情報を返す */
  def describeGoogle(subHash: String, now: Double): Either[AccountRejection, AccountDescription] =
    if (profile.kind != AccountKind.Google || !profile.googleSubHash.contains(subHash)) Left(AccountRejection.Invalid)
    else usable(now).map(_ => description)

  /** メールによるパスワード再設定を使えるか。使えるのは、メール認証済みで役割の無い ID・パスワードのアカウントだけ */
  def resettable: Boolean =
    profile.kind == AccountKind.Password && profile.email.isDefined && profile.emailVerifiedAt.isDefined && roles.values.isEmpty

  /**
    * 保留トークンを種別ごとに一つ置き換えて保存する。メール認証は ID・パスワードのアカウントの確認先アドレスを持ち、
    * 再設定は resettable なアカウントに限る
    */
  def issuePending(kind: PendingKind, hash: String, email: Option[String], now: Double): Either[AccountRejection, AccountState] =
    usable(now).flatMap { _ =>
      val token = PendingToken(hash, now + kind.lifetime, email, profile.generation)
      if (!token.valid || (kind == PendingKind.Email) != email.isDefined) Left(AccountRejection.Invalid)
      else if (profile.kind != AccountKind.Password || (kind == PendingKind.Reset && !resettable)) Left(AccountRejection.KindForbidden)
      else Right(copy(pending = pending.updated(kind, token)))
    }

  /** 一致する保留トークンのうち、期限内で発行時と同じ世代のものを返す。消費はしない */
  def pendingFor(kind: PendingKind, hash: String, now: Double): Either[AccountRejection, PendingToken] =
    usable(now).flatMap(_ =>
      pending.get(
        kind
      ).filter(token => token.accepts(hash, now) && token.generation == profile.generation).toRight(AccountRejection.PendingInvalid)
    )

  /**
    * メール認証のトークンを消費してアドレスを確定させ、Lv が 3 未満なら 3 にする（下げない）。
    * 保留中のトークンはすべて捨て、置き換えた前のアドレスがあれば一緒に返す
    */
  def verifyEmail(hash: String, now: Double): Either[AccountRejection, (AccountState, Option[String])] =
    pendingFor(PendingKind.Email, hash, now).flatMap { token =>
      token.email.toRight(AccountRejection.Invalid).map { email =>
        val next = copy(
          profile = profile.copy(email = Some(email), emailVerifiedAt = Some(now)),
          level = level.atLeast(Phoebe.initial(profile.kind, emailVerified = true), now),
          pending = Map.empty
        )
        (next, profile.email.filter(_ != email))
      }
    }

  /** 再設定のトークンを消費してパスワードを置き換え、世代を進める。専ブラキーはすべて無効にする。役割を得たアカウントでは使えない */
  def resetPassword(hash: String, next: PasswordCredential, now: Double): Either[AccountRejection, AccountState] =
    pendingFor(PendingKind.Reset, hash, now).flatMap { _ =>
      if (!resettable) Left(AccountRejection.KindForbidden)
      else setPassword(next, now).map(state =>
        state.copy(tokens = state.tokens.map(token => if (token.revokedAt.isEmpty) token.revoke(now, TokenRevokeReason.Revoked) else token))
      )
    }

  /**
    * クライアント ID を ID・パスワードか Google に移す。aid・Lv・端末・履歴はそのままにして、uid を登録した ID に替え、期限を外す。世代を進め、保留トークンは捨てる。
    * Google は種別の規則で Lv10 にする。generation は移行を始めたセッションの世代
    */
  def convert(target: AccountConversion, uid: String, generation: Int, now: Double): Either[AccountRejection, AccountState] =
    usable(now).flatMap { _ =>
      if (generation != profile.generation) Left(AccountRejection.Generation)
      else if (profile.kind != AccountKind.Client) Left(AccountRejection.KindForbidden)
      else {
        val moved = target match {
          case AccountConversion.ToPassword(next) => copy(
              profile = profile.copy(kind = AccountKind.Password, uid = uid, expiresAt = None, loginId = Some(uid)),
              credential = Some(next.copy(throttle = LoginThrottle()))
            )
          case AccountConversion.ToGoogle(subHash, email) => copy(
              profile = profile.copy(
                kind = AccountKind.Google,
                uid = uid,
                expiresAt = None,
                googleSubHash = Some(subHash),
                email = email,
                emailVerifiedAt = email.map(_ => now)
              ),
              level = AccountLevel(Phoebe.initial(AccountKind.Google, emailVerified = false), now, 0, level.lvOverride)
            )
        }
        val valid = target match {
          case AccountConversion.ToPassword(next)     => next != null && next.valid && next.updatedAt <= now
          case AccountConversion.ToGoogle(subHash, _) => DedicatedBrowserTokens.validHash(subHash)
        }
        if (!valid || !moved.valid) Left(AccountRejection.Invalid) else moved.bumpGeneration.map(_.copy(pending = Map.empty))
      }
    }

  /**
    * 退会する。状態を deleted にして世代を進め、キャップと専ブラキーを失効させ、保留トークンを捨てる。
    * 書き込み記録と uid はそのまま残す。generation は退会を始めたセッションの世代。
    * 退会済みでも、そのセッションの退会が進めた世代（generation + 1）なら同じ結果を返し、索引と KV の後始末をやり直せる
    */
  def withdraw(generation: Int, now: Double): Either[AccountRejection, (AccountState, Withdrawal)] =
    if (
      profile.status == AccountStatus.Deleted && AccountProfile.validTime(now) && valid && generation < Int.MaxValue &&
      profile.generation == generation + 1
    )
      Right((this, Withdrawal(profile.loginId, profile.email, profile.googleSubHash, caps.filter(_.revokedAt.isDefined))))
    else usable(now).flatMap { _ =>
      if (generation != profile.generation) Left(AccountRejection.Generation)
      else bumpGeneration.map { bumped =>
        val revoked = caps.filter(_.active).map(_.copy(revokedAt = Some(now)))
        val next = bumped.copy(
          profile = bumped.profile.copy(status = AccountStatus.Deleted),
          caps = caps.map(cap => revoked.find(_.capId == cap.capId).getOrElse(cap)),
          tokens = tokens.map(token => if (token.revokedAt.isEmpty) token.revoke(now, TokenRevokeReason.Revoked) else token),
          pending = Map.empty
        )
        (next, Withdrawal(profile.loginId, profile.email, profile.googleSubHash, revoked))
      }
    }

  /** 成功した投稿のときだけ、期限、投稿数、Lv、端末、キーの直近五件を更新する。失効済みの ID は復活させない */
  def recordPost(now: Double, post: AccountPost, observation: AccountObservation): Either[AccountRejection, AccountState] = {
    if (!AccountProfile.validTime(now) || !AccountProfile.validTime(post.t)) Left(AccountRejection.Invalid)
    else if (post.result != "posted") Right(this)
    else usable(now).flatMap { _ =>
      bindDevice(observation.deviceHash, observation.keyIpHash, now).map { observed =>
        val recorded = post.tokenId.fold(observed.tokens)(id => DedicatedBrowserTokens.recordPost(observed.tokens, id, post.tokenPost, now))
        observed.copy(profile = observed.profile.afterPost(now), level = level.afterPost(profile.kind, now), tokens = recorded)
      }
    }
  }
}
object AccountState {

  /** 失効させたキャップの記録を残す件数 */
  val revokedCapLimit: Int = 20

  /** 同意、時刻、初期状態を確認してから作成する。パスワード方式と Google は索引の確定まで登録準備中にする */
  def create(
      profile: AccountProfile,
      now: Double,
      credential: Option[PasswordCredential] = None
  ): Either[AccountRejection, AccountState] = {
    val initial =
      profile.copy(expiresAt = if (profile.kind == AccountKind.Client) Some(profile.createdAt + AccountProfile.clientLifetime) else None)
    val state = AccountState(
      initial,
      AccountLevel(Phoebe.initial(profile.kind, profile.emailVerifiedAt.isDefined), now),
      credential = credential,
      readiness = if (profile.kind == AccountKind.Client) AccountReadiness.Ready else AccountReadiness.Pending
    )
    if (
      !initial.valid || !AccountProfile.validTime(now) || profile.createdAt > now || profile.agreedAt > now ||
      profile.emailVerifiedAt.exists(_ > now) || profile.status != AccountStatus.Active || profile.generation != 0 ||
      initial.expired(now) ||
      credential == null || credential.exists(c => c == null || c.updatedAt > now) || !state.valid
    ) Left(AccountRejection.Invalid)
    else Right(state)
  }
}

/** アカウントログのページ位置。64 件ごとにページを替え、16 ページで循環する */
final case class AccountLogPosition(next: Long = 0L) {
  def pageNumber: Long = next / 64
  def pageSlot: Int = (pageNumber % 16).toInt

  /** 枠を再利用する際は前のページを捨て、本文の抜粋を四十文字に制限する */
  def append(page: AccountLogPage, entry: AccountPost): (AccountLogPosition, AccountLogPage) = {
    val existing = if (page.number == pageNumber) page.entries.take((next % 64).toInt) else Vector.empty
    (AccountLogPosition(next + 1), AccountLogPage(pageNumber, existing :+ entry.shortened))
  }
}

/** 保存するログページ。number で循環枠に残った古いページを見分ける */
final case class AccountLogPage(number: Long, entries: Vector[AccountPost])
