詳細設計書：板top 新規スレッド作成フォームの送信中表示

- 設計者：Claude（夜間タスク）
- 関連Issue：#48（本 Issue）、#17（Web 版新 UI 完全移行。設計 PR #100）、#53（E2E）、#112（PHOEBE 周り・認証 UI）
- 関連する機能要件・外部設計：
  - #48 本文「書き込みボタンが反応していないだけのように見える」「ボタンを"書き込み中…"などに変えたい」
  - PR #118 の利用者コメント（2026-12-16「暫定方針」）：Q1〜Q6 への暫定回答。`design-approved` は未付与で、認証部分は #112 の認証 UI の変更に合わせて再確認する
  - `docs/ui/板top_書き込み欄と投稿後更新の方針.md`（書き込み欄の送信方法と投稿後の扱い）
  - AGENTS.md §4「Web UI」（自然な日本語、アクセシビリティ、非 JS 動作の維持、二重送信の防止）

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - 板top の新規スレッド作成フォームで、送信してから結果が出るまでの間、送信ボタンを「書き込み中…」にして押せなくする。成功した場合は、ページを離れるまでその状態を保つ。
  - ログイン画面で利用者の入力を待つ間は「認証待ち…」と表示する。
  - 入力欄に戻る場合は、元の文言に戻して押せるようにする。
  - 状態は支援技術にも伝える。
- 入出力
  - 入力：フォームの送信操作（送信ボタンのクリック、Enter による送信）。
  - 出力：
    - 送信ボタンの文言・`disabled`・`aria-busy`
    - 支援技術向けの状態の読み上げ（`role="status"`）
  - bbs.cgi への送信内容と応答の解釈は変えない。
- 業務ルール
  - 送信中の文言は、最初の送信もクッキー確認後の再送も「書き込み中…」とする（7.3 Q2）。省略記号は既存の「更新中…」「アップロード中…」に合わせて `…`（U+2026）1 文字とする。
  - 送信中はボタンを押せない（既存の挙動を維持）。
  - ログイン画面（7.3 Q4。#112 に合わせて再確認する。Q8）
    - 利用者の入力を待つ間は「認証待ち…」とし、押せないままにする。
    - ログインして再送する間は「書き込み中…」とする。
    - ログイン画面を閉じた（キャンセルした）ら、元の文言に戻して押せるようにする。
  - 成功して別ページへ移動する場合（7.3 Q1・Q7）
    - 移動が終わる（ページを離れる）まで「書き込み中…」で押せないままにする。
    - 移動しなかった場合（読み込みの中止など）と bfcache から戻った場合は、元の文言に戻して押せるようにする。
  - 失敗（エラー・クッキー確認・応答不明・Lv 不足・認証が必要）で入力欄に戻る場合は、元の文言に戻して押せるようにする。入力内容は既存どおり残す。
  - スピナーや配色の変更はしない。文言と `disabled` に加え、`aria-busy` と `role="status"` の読み上げで支援技術に状態を伝える（7.3 Q3）。
- 制約事項
  - JS が動かない環境（SSR だけの通常 POST）の挙動は変えない。
  - SSR が出力するボタンの文言・`value`・`disabled` は変えず、hydration の不一致を起こさない。加えるのは次の 3 つだけ。
    - `autocomplete="off"`（5 章、7.3 Q6）
    - `aria-busy="false"`
    - 空の `role="status"` 要素
  - bbs.cgi・Monazilla 互換の応答と、送信データ（`submit=書き込む` など）は変えない。
- 対象範囲
  - 対象：`PostingFormIsland` の送信ボタン（「新規スレッド作成」）と、クッキー確認後の再送ボタン（「上記を承諾して書き込む」。7.3 Q5）。どちらも同じフォームの送信ボタンで、同じ送信中状態を共有する。
  - 対象外：
    - 3chiko.html の旧フォーム（read.cgi の書き込み欄など）
    - 認証画面など、ほかの island のボタン
    - スピナーの表示と配色の変更（7.3 Q3）

1.2 既存実装

- 関連するクラス・モジュール・関数
  - `bbs-client/src/main/scala/io/_3ch/bbsclient/islands/PostingFormIsland.scala`
    - `SubmitButton`（`ScalaFnComponent[String]`）：`useFormStatus` の `pending` の間 `disabled` にする。文言は props の `label` のまま変わらない。
    - `ResendButton`：同様に `pending` の間 `disabled` にする。文言は「上記を承諾して書き込む」のまま。
    - `buttonClass`：`disabled:cursor-wait` でカーソルだけ待ち状態にしている。見た目はほぼ変わらない。
  - `bbs-client/src/main/scala/io/_3ch/bbsclient/islands/PostingSubmit.scala`
    - `usePostingSubmit`：`useActionStateAsync` で form action を作る。
    - `submitAction`：bbs.cgi へ POST する。成功時は `dom.window.location.assign(url)`（スレッドを指定した書き込みでは `reload()`）を呼んで `SubmitResult.Idle` を返す。
  - `BoardDetailsIsland` が板top で `PostingFormIsland.Component` を描画する。現行の本番画面で `PostingFormIsland` を使うのは、板top の新規スレッド作成フォーム（`BoardIndexView` 経由）だけ。
- 現状の実装・仕様
  - 送信中は `disabled` になるが、文言も色も変わらない。そのため「反応していない」ように見える（#48 の原因）。
  - 成功時
    - action は `location.assign` を呼んだ直後に完了し、`pending` が `false` に戻る。
    - そのため移動先のページが表示されるまでの間、ボタンは元の文言で押せる状態に戻り、成功した後にも「反応していない」ように見える。
    - ただし `fields.clearPosted` がタイトル・本文を空にする（送信中に編集していなければ）。もう一度押しても `required` の検証で止まるので、同じ内容は再送されない。
  - 認証が必要な応答（`x-auth-required: login`）
    - `AuthClient.requestLogin()` がログイン画面を開く。利用者が閉じるまで action は完了しない（`pending` のまま）。
    - ログインできたら同じ内容を再送する。閉じたら「書き込みには認証・登録が必要です」を表示する。
  - 画像アップロード中に送信した場合、action はすぐに `previous` を返して完了する（送信しない）。
  - PR #112 の 2026-12-16 時点の差分は、次のものを `PostingSubmit`・`PostingFormIsland` から外している。#112 がどう入るかで、認証待ちの表示（Q4）の扱いが変わる（7.3 Q8）。
    - `requestLogin` による再送
    - `SubmitResult.Level`
    - フォーム内の認証の案内
- 再利用する処理
  - `useFormStatus`（送信中判定）、`useActionStateAsync`、`buttonClass`、`SubmitResult`。
- 変更・削除する処理
  - `SubmitButton` と `ResendButton` を 1 つのボタンにまとめ、送信中・認証待ち・移動中に文言を切り替える（3.3）。再送ボタンも送信中は「書き込み中…」にする（7.3 Q5）。
  - `usePostingSubmit` に、action の外で持つ表示用の状態 `SubmitPhase`（通常・認証待ち・移動中）を加える（3.2、7.3 Q1・Q4）。
  - `submitAction` を次のように変える。
    - `requestLogin` の前後で「認証待ち」を出し入れする。
    - 成功時は、移動の直前に「移動中」にする。
    - 移動中になってから一定時間（7.3 Q7）たってもページが残っていれば、通常に戻す。
  - 送信ボタンに `autocomplete="off"`・`aria-busy` を付け、読み上げの要素を加える（5 章、7.3 Q3・Q6）。
- 既存機能への影響
  - `tests/board-islands.test.js` の送信中のテスト（「送信中は送信ボタンを無効にする」）を、無効化に加えて文言も確かめるように変える。成功時にボタンが押せる状態へ戻ることを前提にしたテストは無い。
  - #17（PR #100）で板top・read.cgi の UI を作り直す場合も `PostingFormIsland` を使い続ける前提なので、本変更はそのまま引き継がれる（7.4）。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

該当なし（クライアントの表示だけの変更で、サーバー側の取得・更新は変えない。下書きの localStorage の扱いも変えない）

2.2 データ型

該当なし（同上）

2.3 インターフェース

該当なし（同上）

2.4 データ整合性

該当なし（同上。二重送信の防止は 6 章の「可用性・信頼性」に記す）

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | 所属レイヤー | 依存先 |
| --- | --- | --- | --- |
| `PostingFormIsland` | フォームを描画する。送信ボタンの文言・押せるかどうか・読み上げを、送信中かどうか（`useFormStatus`）と `SubmitPhase` から決める | bbs-client（island） | `PostingSubmit`、`useFormStatus` |
| `PostingSubmit` | 送信、応答の分類、成功時の移動を行う。`SubmitPhase`（認証待ち・移動中）を状態として持ち、移動しなかった場合と bfcache 復帰時に通常へ戻す | bbs-client（island の Hook） | `dom.fetch`、`AuthClient`、`PostingResponse` |

サーバー（bbs）と common には変更が無い。island の props（`PostingFormProps`）も変えない。

3.2 データ型

action の外で持つ、送信ボタンの表示用の状態。

```scala
/** 送信ボタンの表示用の状態。送信中かどうか（useFormStatus）とは別に持つ */
private[islands] enum SubmitPhase {

  /** 通常（送信中かどうかは useFormStatus で決まる） */
  case Ready

  /** ログイン画面で利用者の入力を待っている（action は実行中） */
  case AwaitingAuth

  /** 送信に成功してページの移動を始めた（action は完了している） */
  case Leaving
}
```

`PostingSubmit`（既存の case class）に `phase` を加える。

```scala
/** formに付けるTagMod（action と、マウント前の method）と、直近の送信結果、送信ボタンの表示用の状態 */
private[islands] final case class PostingSubmit(action: TagMod, result: SubmitResult, phase: SubmitPhase)
```

送信ボタンの props。

```scala
/** 送信ボタンの props。resend はクッキー確認後の再送ボタン */
private final case class SubmitButtonProps(label: String, phase: SubmitPhase, resend: Boolean = false)
```

3.3 インターフェース

`PostingFormIsland`

```scala
/** 送信中の送信ボタンの文言 */
private val PendingLabel: String = "書き込み中…"

/** ログイン画面で入力を待つ間の送信ボタンの文言 */
private val AwaitingAuthLabel: String = "認証待ち…"

/**
 * 送信中・認証待ち・移動中の文言。どれでもなければ None
 * pending は useFormStatus の送信中
 */
private def busyLabel(pending: Boolean, phase: SubmitPhase): Option[String]

/**
 * 書き込む/新規スレッド作成/再送の submit ボタン
 * busyLabel があればその文言にして押せなくし、aria-busy を付ける
 * 再送ボタンでなければ、支援技術向けに busyLabel を role="status" で読み上げる
 * form の子でないと効かないため独立させる
 */
private final val SubmitButton: ScalaFnComponent[SubmitButtonProps]
```

- 既存の `ResendButton` は削除し、`SubmitButton(SubmitButtonProps("上記を承諾して書き込む", phase, resend = true))` に置き換える。
- `resend` で決めること
  - `data-cookie-resend` 属性を付ける。
  - 読み上げの要素を出さない（同じ状態を 2 回読み上げないため）。
- 再送ボタンは `SubmitResult.Cookie` の間だけ描画される。`resultView(result)` を `resultView(result, phase)` に変えて `phase` を渡す。
  - 1 回目の応答がクッキー確認でも、再送の応答で認証を求められることがある。再送の後のログイン待ちも「認証待ち…」にするため、`phase` が要る。
  - 成功すると結果が `Idle` になり、再送ボタンは消える。そのため `Leaving` と同時に描画されることはない。

`PostingSubmit`

```scala
/**
 * 送信の action と結果、送信ボタンの表示用の状態を返す
 * requestLogin の前後で AwaitingAuth を出し入れし、成功して location.assign/reload を呼ぶ直前に Leaving にする
 * Leaving になってから LeaveTimeout たってもページが残っていれば Ready に戻す（移動しなかったとみなす）
 * bfcache から戻ったとき（pageshow の persisted）は Ready に戻す
 */
def usePostingSubmit(props: PostingFormIsland.Props, fields: PostingFields, upload: ImgurUpload): HookResult[PostingSubmit]

/** 移動を始めてから、移動しなかったとみなして通常に戻すまでの時間（7.3 Q7） */
private val LeaveTimeout: FiniteDuration
```

- `submitAction` に `phase.setState` を引数 `setPhase: SubmitPhase => Callback` として渡す。

3.4 関数の組み合わせ

```scala
// PostingSubmit.usePostingSubmit
for {
  phase <- useState[SubmitPhase](SubmitPhase.Ready)
  action <- useActionStateAsync[AsyncCallback, SubmitResult, dom.FormData](
    submitAction(props, fields, upload, phase.setState)(_, _),
    SubmitResult.Idle
  )
  ready <- useState(false)
  _ <- useEffectOnMount(/* ready.setState(true) に加えて、pageshow(persisted) で phase.setState(Ready) するリスナーを登録する。cleanup でリスナーを外す */)
  _ <- useEffectWithDeps(phase.value)(/* Leaving になったら LeaveTimeout 後に Ready に戻すタイマーを置く。cleanup でタイマーを解除する */)
} yield PostingSubmit(tag, action.state, phase.value)

// submitAction の認証（変更箇所のみ）
postForm(payload).flatMap { first =>
  if first.auth == "login" then {
    setPhase(SubmitPhase.AwaitingAuth).runNow()
    AuthClient.requestLogin().andThen(_ => setPhase(SubmitPhase.Ready).runNow()).flatMap { ok =>
      if ok then postForm(payload) else Future.successful(first) // 再送の間は Ready + pending で「書き込み中…」
    }
  } else Future.successful(first)
}

// submitAction の成功時（変更箇所のみ）
case PostingOutcome.Posted(redirect) =>
  fields.clearPosted.runNow()
  if props.threadKey.isDefined then {
    setPhase(SubmitPhase.Leaving).runNow()
    dom.window.location.reload()
    SubmitResult.Idle
  } else {
    redirect match {
      case Some(url) =>
        setPhase(SubmitPhase.Leaving).runNow()
        dom.window.location.assign(url)
        SubmitResult.Idle
      case None => SubmitResult.Unknown(NoRedirectMessage) // 移動しないので Leaving にしない
    }
  }

// PostingFormIsland.SubmitButton
ScalaFnComponent[SubmitButtonProps] { props =>
  for {
    status <- useFormStatus
  } yield {
    val busy = busyLabel(status.pending, props.phase)
    val button = <.button(
      ^.className := buttonClass,
      ^.`type` := "submit",
      ^.name := "submit",
      ^.value := "書き込む",
      ^.disabled := busy.isDefined,
      VdomAttr("aria-busy") := busy.isDefined.toString,
      ^.autoComplete := "off", // Firefox が履歴移動で disabled を復元しないようにする（5 章）
      if props.resend then VdomAttr("data-cookie-resend") := "" else TagMod.empty,
      busy.getOrElse(props.label)
    )
    if props.resend then button
    else React.Fragment(button, <.span(^.className := "sr-only", ^.role := "status", busy.getOrElse("")))
  }
}
```

- `pending` は、React の form action の実行中（`submitAction` の `AsyncCallback` が完了するまで）`true` になる。ログイン画面の表示中も含む。
- 状態を変える順序
  - `setPhase(...)` はどれも `postForm` の Future の後、つまり await の後で呼ぶ。React 19 は await をまたいで transition の文脈を引き継がないので、通常の（transition でない）更新になる。そのため、`pending` がまだ `true` の間に先に反映される。
  - 成功時は、action が完了して `pending = false` が反映されても `Leaving` のままなので、元の文言に一瞬戻ることはない。7.1 のテスト（MutationObserver で途中の文言と `disabled` を記録する）で確かめる。
- ログイン画面
  - 閉じた場合：`Ready` に戻した後で action が完了して `pending = false` になるので、元の文言に戻る。
  - ログインした場合：`Ready` に戻った時点で `pending` が `true` なので「書き込み中…」になる。
  - `requestLogin` のイベントを受ける island が無い場合（`handled = false`）：`requestLogin` はすぐ `false` を返すので、`AwaitingAuth` は一瞬で `Ready` に戻る。
- `pageshow` の `persisted` の取り出し方は、`PostingFields.usePostingFields` の既存のリスナーと同じにする。
- `Leaving` の終わり方
  - ページを離れた：移動先のページで island は作り直される。
  - `LeaveTimeout` がたった：`Ready` に戻る。
  - bfcache から戻った：タイマーはすでに解除されているので、`pageshow` で `Ready` に戻す。
- `LeaveTimeout` 後に `Ready` に戻っても、同じ内容は再送されない。成功時の `clearPosted` でタイトル・本文が空になっており、押しても `required` の検証で止まるため。送信中に編集した内容は残り、押せば新しい内容として送られる。

3.5 業務ロジック

- 判定条件（`busyLabel`）：

  | `pending` | `phase` | 文言 | `disabled`・`aria-busy` |
  | --- | --- | --- | --- |
  | true | `AwaitingAuth` | 認証待ち… | true |
  | true | `Ready` | 書き込み中… | true |
  | どちらでも | `Leaving` | 書き込み中… | true |
  | false | `Ready` | 元の文言 | false |
  | false | `AwaitingAuth` | 元の文言（action の外では起きない） | false |

- SSR とマウント直後は `pending = false`、`phase = Ready` なので、文言と `disabled` は現行と同じ。SSR の出力に加わるのは次のものだけ。
  - ボタンの `autocomplete="off"`（5 章「履歴移動で disabled が復元される」）と `aria-busy="false"`
  - ボタンの後ろの空の `role="status"` 要素。内容が変わる前から存在していないと読み上げられないので、常に描画しておく。
- 再送ボタン（クッキー確認）を押した場合も同じフォームの `pending` が `true` になるので、送信ボタンと再送ボタンの両方が「書き込み中…」になる。成功すると再送ボタンは消え、送信ボタンだけが移動中の表示で残る。
- どちらのボタンも `name="submit" value="書き込む"` のままにする。文言を変えても `value` 属性は変えないので、`FormData` に入る値も非 JS の POST も従来どおり。

# 4. UI・画面項目

4.1 UI

- レイアウトとコンポーネント構成は変えない。変わるのは送信ボタンの文字列だけ。
- 読み上げの要素は `sr-only` で画面に出さない。スピナーの表示と配色の変更はしない（7.3 Q3）。
- 文言の長さに合わせてボタンの幅が変わる。ボタンの後ろにはコマンド補助と本文欄が改行して続くため、周りのレイアウトは崩れない。幅の変化を避ける固定幅は、Issue に無いので設けない。
- レスポンシブ対応は既存のまま。

4.2 画面項目

送信ボタン

- 表示・入力形式：`<button type="submit" name="submit" value="書き込む">`
- データ型：文言 `String`、無効 `Boolean`、`aria-busy` `Boolean`
- データ取得元・設定先：`useFormStatus().pending`、`PostingSubmit.phase`
- 表示・入力条件：常に表示（既存どおり）
- 初期値：文言「新規スレッド作成」（スレッドを指定したフォームでは「書き込む」）、押せる、`aria-busy="false"`
- 入力制約：送信中・認証待ち・移動中は押せない

送信状態の読み上げ（画面には出さない）

- 表示・入力形式：`<span class="sr-only" role="status">`（送信ボタンの直後）
- データ型：`String`
- データ取得元・設定先：`busyLabel` の結果（無ければ空）
- 表示・入力条件：常に描画する（再送ボタンには付けない）
- 初期値：空

再送ボタン（クッキー確認の表示中だけ）

- 表示・入力形式：送信ボタンと同じ（`data-cookie-resend` 付き）
- データ型・取得元：送信ボタンと同じ
- 表示・入力条件：`SubmitResult.Cookie` のとき（既存どおり）
- 初期値：文言「上記を承諾して書き込む」、押せる
- 入力制約：送信ボタンと同じ（読み上げの要素は付けない）

4.3 イベント・操作

送信

- 発生条件：送信ボタン・再送ボタンのクリック、入力欄での Enter による送信
- 呼び出す関数・API：`submitAction`（`/test/bbs.cgi` への POST）
- 画面への反映：
  - 送信中は両ボタンとも「書き込み中…」で押せない。
  - 失敗時は元に戻り、結果のメッセージを表示する（既存）。
  - 成功時は、ページを離れるまで送信ボタンが「書き込み中…」のまま（再送ボタンは消える）。
- 画面遷移：成功時は応答の URL（新しいスレッドの read.cgi）へ移動する（既存）。

ログイン画面の表示（認証が必要な応答）

- 発生条件：bbs.cgi の応答に `x-auth-required: login` がある
- 呼び出す関数・API：`AuthClient.requestLogin()`
- 画面への反映：
  - ログイン画面を閉じるまで、ボタンは「認証待ち…」で押せない。
  - ログインしたら、再送の間は「書き込み中…」になる。
  - 閉じたら元の文言に戻り、「書き込みには認証・登録が必要です」を表示する（既存）。
- 画面遷移：なし（ログイン画面は同じページのモーダル）

移動しなかった（`LeaveTimeout` の経過）

- 発生条件：`Leaving` になってから `LeaveTimeout` たっても、ページが残っている
- 呼び出す関数・API：`phase.setState(Ready)`
- 画面への反映：ボタンを元の文言に戻し、押せるようにする。
- 画面遷移：なし

ブラウザの「戻る」で bfcache から復帰

- 発生条件：`pageshow` イベントで `persisted = true`
- 呼び出す関数・API：`phase.setState(Ready)`
- 画面への反映：ボタンを元の文言に戻し、押せるようにする。
- 画面遷移：なし

4.4 画面状態

| 状態 | 送信ボタン | 再送ボタン |
| --- | --- | --- |
| 初期表示（SSR・マウント直後） | 元の文言、押せる | 表示しない |
| 送信中（応答待ち・ログイン後の再送） | 書き込み中…、押せない | 表示中なら 書き込み中…、押せない |
| ログイン画面の表示中 | 認証待ち…、押せない | 表示中なら 認証待ち…、押せない |
| ログイン画面を閉じた | 元の文言、押せる | 表示中なら元の文言、押せる |
| 成功して移動中 | 書き込み中…、押せない | 表示しない（結果が `Idle` になるため） |
| 移動しなかった（`LeaveTimeout` 経過） | 元の文言、押せる | 表示しない |
| 失敗して入力欄に戻った | 元の文言、押せる | Cookie のときだけ表示、元の文言、押せる |
| 画像アップロード中に送信 | 一瞬「書き込み中…」になり、すぐ元に戻る（action が次のマイクロタスクで完了するため。送信はせず、既存のメッセージを表示） | — |
| bfcache から復帰 | 元の文言、押せる | 表示しない |

読み上げの要素は、送信ボタンが「書き込み中…」「認証待ち…」の間はその文言になり、それ以外は空になる。

データ取得中・データなしの状態は該当なし（表示するデータを取得しない）。

# 5. 異常系

送信の失敗（エラー応答・応答不明・通信失敗・Lv 不足・認証が必要）

- 発生箇所：`submitAction`
- 発生条件：既存どおり
- エラー型・例外：`SubmitResult.Error` / `Unknown` / `Level` / `Cookie`（既存）
- 処理継続・中断：action が完了し、`pending` が `false` になる。`Leaving` にはしない。認証が必要な場合は、ログイン画面を閉じた時点で `Ready` に戻している。
- 利用者への通知：既存のメッセージを表示する。ボタンは元の文言に戻る。
- データ・システム状態への影響：なし（入力・下書きは残る）
- 復旧方法：内容を直して再送する。

成功したが移動先の URL が取れない（`NoRedirectMessage`）

- 発生箇所：`submitAction`
- 発生条件：成功の応答に meta refresh の URL が無い
- エラー型・例外：`SubmitResult.Unknown`（既存）
- 処理継続・中断：移動しないので `Leaving` にせず、ボタンを元に戻す。
- 利用者への通知：既存のメッセージ（スレ一覧の再読み込みを促す）
- データ・システム状態への影響：投稿は完了している。タイトル・本文は `clearPosted` で空になっているので、そのまま押しても `required` の検証で止まる（既存と同じ）。
- 復旧方法：既存どおり再読み込みする。

移動しなかった（読み込みの中止など）

- 発生箇所：`location.assign` / `reload` の後
- 発生条件：
  - 利用者がブラウザの読み込みを止めた、移動がブラウザや拡張機能に取り消された、など。
  - 移動先の読み込みが通信の失敗で終わった場合はブラウザのエラーページに移る（ページを離れる）ので、この状態にはならない。
- エラー型・例外：なし。読み込みの中止を検知できる共通のイベントは無いので、`LeaveTimeout` がたったら「移動しなかった」とみなす（7.3 Q7）。
- 処理継続・中断：`LeaveTimeout` までは「書き込み中…」で押せない。たった後は `Ready` に戻し、元の文言で押せるようにする。
- 利用者への通知：ボタンが元に戻る（読み上げの要素も空に戻る）。Issue に無いので、メッセージは足さない。
- データ・システム状態への影響：投稿は完了しており、タイトル・本文と下書きは消えている（送信中に編集していなければ）。押しても `required` の検証で止まるので、同じ内容は再送されない。
- 復旧方法：移動先を開き直すか、続けて別の内容を書き込む。
- 移動が遅いだけで `LeaveTimeout` を超えた場合もボタンは元に戻る。その後に移動が終わればページを離れるので問題ない。

履歴移動で disabled が復元される（Firefox）

- 発生箇所：ブラウザによるフォーム状態の復元
- 発生条件：
  - Firefox で、bfcache を使わずに戻る・再読み込みしたとき（bfcache から追い出された、拡張機能や開発ツールで無効にしている、など）。
  - Firefox は、`autocomplete` が `off` でないフォーム部品の `disabled` を復元することがある。
  - 本設計では離れる時点でボタンが確実に `disabled` なので、現行より起きやすくなる。
- エラー型・例外：なし
- 処理継続・中断：対策しないと、SSR では押せるボタンをブラウザが `disabled` にする。React は hydration で属性の不一致を直さないため、押せないまま残る。
- 利用者への通知：なし
- データ・システム状態への影響：なし
- 対策：
  - 送信ボタンに `autocomplete="off"` を付けて、復元させない（3.4）。
  - SSR の出力が変わるので、hydration のテストの期待値を合わせる。
  - jsdom の自動テストでは再現できないので、実装後に Firefox で手動確認するか、#53 の E2E で確かめる（7.3 Q6）。
- 復旧方法：対策後は不要。

# 6. 非機能要件

性能・スケーラビリティ

- 足すのは状態 1 つ（`useState`）、イベントリスナー 1 つ、移動中だけのタイマー 1 つ。描画は、認証待ちの出入りと、移動中・通常の切り替えの分だけ増える。

可用性・信頼性

- 送信中・認証待ち・移動中は押せない。
- 同じ内容は、成功時のタイトル・本文の消去と `required` によって再送されない。そのため、移動中に押せなくするのは主に表示のためになる。あわせて、送信中に編集した内容を移動中に送ってしまうことも防ぐ（7.3 Q1 の「二重送信を防ぐ」）。
- 移動しなかった場合は `LeaveTimeout` 後に元に戻るので、ボタンが押せないまま残ることは無い。

セキュリティ

- 該当なし（送信データと認証の扱いは変えない。ボタンの状態は認可に使わない）

保守性・拡張性

- 送信ボタンと再送ボタンを 1 つのコンポーネントにまとめ、送信中の扱いを 1 か所にする。

互換性

- 非 JS の POST は変えない。
- SSR の出力に加わるのは、ボタンの `autocomplete="off"`・`aria-busy="false"` と空の読み上げ要素だけ。文言と `value` は変えない。
- bbs.cgi・Monazilla への影響は無い。

アクセシビリティ

- ボタンの文言そのものが変わり、`disabled` も既存どおり付く。
- 送信中・認証待ち・移動中は、ボタンに `aria-busy="true"` を付ける。
- ボタンの直後の `role="status"`（暗黙の `aria-live="polite"`）の要素で、「書き込み中…」「認証待ち…」を読み上げる。押した直後にボタンが `disabled` になるとフォーカスの扱いがブラウザごとに異なり、文言の変化だけでは読み上げられないことがあるため（7.3 Q3）。
- 結果のメッセージには既存の `role="alert"` があるので、変えない。

運用・監視

- 該当なし（クライアントの表示だけ）

リソース・コスト

- クライアントのバンドルがわずかに増える（文言 2 つ、状態 1 つ、タイマー 1 つ）。依存は追加しない。

# 7. その他

7.1 テスト観点

`tests/board-islands.test.js`（Node・jsdom）で確かめる。

- 正常系
  - 送信して応答を待つ間、送信ボタンが「書き込み中…」・`disabled`・`aria-busy="true"` になり、読み上げの要素も「書き込み中…」になる。エラーの応答の後は「新規スレッド作成」・押せる・`aria-busy="false"` に戻り、読み上げの要素は空になる（既存のテストを拡張する）。
  - 成功の応答を処理した後も「書き込み中…」・`disabled` のまま。jsdom は `location.assign`・`reload` を実装しておらず差し替えもできないので、呼び出しそのものではなく応答後の状態で確かめる。
  - 送信から成功の応答の後までボタンの文言と `disabled` を MutationObserver で記録し、途中で一度も「新規スレッド作成」や押せる状態に戻らないことを確かめる。
  - 成功後に `LeaveTimeout` がたつと元に戻る。タイマーは fake timers か、テストで短い値を使って確かめる。
  - スレッドを指定したフォーム（`threadKey` あり、`reload`）でも同様に確かめる。この経路は現在本番で使われていない（7.4）が、同じボタンを使うため。
- 認証
  - 認証が必要な応答で `requestLogin` が呼ばれている間は「認証待ち…」・`disabled`。`ch3s:auth-open` を受けて `handled = true` にし、`resolve` を後で呼ぶテスト用のリスナーを使う。
  - ログインした（`resolve(true)`）後の再送の間は「書き込み中…」になる。再送が成功したら、そのまま「書き込み中…」が残る。
  - ログイン画面を閉じた（`resolve(false)`）ら元の文言に戻り、「書き込みには認証・登録が必要です」が出る。
  - `ch3s:auth-open` を受ける island が無いときは、最終的に元の文言に戻る（途中の一瞬の表示は確かめない）。
- 異常系
  - エラー応答・通信失敗・応答不明・Lv 不足で、元の文言・押せる状態に戻る。
  - 成功したが移動先の URL が無いときは元に戻る（`Leaving` にしない）。
  - 画像アップロード中に送信したときは、最終的に元の文言・押せる状態に戻る（途中の一瞬の表示は確かめない）。
- 境界値・状態遷移
  - クッキー確認の後に再送ボタンを押すと、再送ボタンと送信ボタンの両方が「書き込み中…」になる。成功すると再送ボタンは消え、送信ボタンだけが「書き込み中…」・`disabled` のまま残る。失敗すると両方とも元に戻る。
  - 読み上げの要素は再送ボタンには付かず、`role="status"` の要素は常に 1 つ。
  - 成功後に `pageshow`（`persisted = true`）が起きると元に戻り、タイマーも解除される。`persisted = false` では変わらない（既存テストの `pageshow` の発生方法を使う）。
  - 送信中にタイトル欄で Enter を押しても送信されない（既定のボタンが `disabled` のため）。クッキー確認の表示中は再送ボタンが先にあるので、再送ボタンが既定のボタンになる。
  - すばやく 2 回クリックしても、fetch は 1 回だけ。
  - Firefox の履歴移動で `disabled` が復元されないこと（5 章）は jsdom では確かめられないので、手動確認か #53 の E2E に回す。
- 既存機能への影響
  - SSR（`renderToString`）の出力は、元の文言、`value="書き込む"`、`disabled` なし、`autocomplete="off"`・`aria-busy="false"` 付き、空の `role="status"` 要素あり。既存の hydration テスト（`tests/board-top-hydration.test.js`）で警告が出ない。
  - 送信データ（`submit=書き込む` を含む urlencoded）が変わらない（既存のテスト）。
  - 送信中に本文を編集した下書きが、成功時に消えない（既存のテスト）。
- データ整合性・並行実行
  - 該当なし（サーバー側の状態を扱わない。二重送信の防止は「移動中に押せない」ことで確かめる）。

7.2 設計上の判断

- 検討事項：成功時の移動待ちの間のボタン表示
  - 採用案：`Leaving` の状態を持ち、移動を始めたら「書き込み中…」で押せないままにする。`LeaveTimeout` がたつか bfcache から戻ったら元に戻す。
  - 代替案：
    - (a) `pending` の間だけ切り替える（成功しても action が完了すると元に戻る）。
    - (b) 移動しなかったときは元に戻さない。
  - 採用理由：
    - (a) では、成功後に元の文言へ戻るので、#48 の「反応していないように見える」が移動までの間に再発する。
    - (b) では、移動しなかったときにボタンが押せないまま残る。暫定方針（Q1）は「遷移失敗・キャンセル時は復帰可能にする」としている。
- 検討事項：移動しなかったことの検知
  - 採用案：一定時間（`LeaveTimeout`）がたったら、移動しなかったとみなす（7.3 Q7）。
  - 代替案：
    - Navigation API（`navigation` の `navigateerror`）で中止を検知する。
    - `pagehide` などのページのイベントで検知する。
  - 採用理由：
    - Navigation API は対応ブラウザが限られ、別文書への移動を中止したときにイベントが確実に届くとは限らない。
    - 読み込みを止めた操作をページから検知できる共通のイベントは無い。
    - 時間で戻しても、成功時にタイトル・本文が空になっているので、同じ内容は再送されない。
- 検討事項：表示用の状態を `SubmitResult` の値にするか、別の状態にするか
  - 採用案：別の `useState`（`SubmitPhase`）。
  - 代替案：`SubmitResult` に値を足し、`useActionState` の状態として持つ。
  - 採用理由：
    - `useActionState` の状態は action の外から戻せないので、bfcache からの復帰やタイマーで元に戻せない。
    - action の途中（認証待ち）の状態も表せない。
    - `SubmitResult` は結果のメッセージ表示用で、ボタンの状態とは目的が異なる。
- 検討事項：表示用の状態を真偽値 2 つにするか、列挙型 1 つにするか
  - 採用案：`enum SubmitPhase`（`Ready` / `AwaitingAuth` / `Leaving`）。
  - 代替案：`authWaiting: Boolean` と `leaving: Boolean`。
  - 採用理由：認証待ちと移動中は同時に起きないので、ありえない組み合わせを型で除ける。
- 検討事項：支援技術への伝え方（7.3 Q3）
  - 採用案：ボタンに `aria-busy` を付け、送信ボタンの直後に `role="status"` の要素を置いて状態を読み上げる。
  - 代替案：
    - form に `aria-busy` を付ける。
    - ボタンの文言の変化だけに任せる。
  - 採用理由：
    - 送信中かどうか（`useFormStatus`）は form の子でしか取れないので、form の属性にするには状態を持ち上げる必要がある。
    - ボタンは押した直後に `disabled` になるので、文言の変化だけでは読み上げられないことがある。
- 検討事項：Firefox が履歴移動で `disabled` を復元する問題への対策
  - 採用案：送信ボタンに `autocomplete="off"` を付ける。
  - 代替案：マウント時や `pageshow` で、DOM の `disabled` を直接外す。
  - 採用理由：属性 1 つで復元自体を止められ、React の管理外で DOM を書き換えずに済む。
- 検討事項：送信ボタンと再送ボタンをまとめるか
  - 採用案：1 つの `SubmitButton` にまとめ、props で文言・`data-cookie-resend`・読み上げの要素の有無を切り替える。
  - 代替案：両方のボタンに同じ判定を書き足す。
  - 採用理由：同じ判定と同じ属性の重複をなくすため。

7.3 未決事項・確認事項

2026-12-16 の PR #118 のコメントで Q1〜Q6 に暫定方針が示された。本設計はその方針で書いている。`design-approved` は未付与。

- Q1. 成功して移動を始めた後の表示【暫定決定】
  - 方針：遷移が終わるかページを離れるまで送信状態を保ち、二重送信を防ぐ。失敗・キャンセル・遷移失敗・bfcache 復帰のときは、元に戻せるようにする。
  - 反映：`SubmitPhase.Leaving`。失敗・キャンセルでは `Leaving` にしない。遷移失敗は `LeaveTimeout`（Q7）、bfcache 復帰は `pageshow` で元に戻す。
- Q2. 送信中の文言【暫定決定】
  - 方針：最初の送信も、クッキー確認後の再送も「書き込み中…」で統一する。
- Q3. スピナーなど文言以外の表示【暫定決定】
  - 方針：変えるのは文言と `disabled` だけで、スピナーや配色の変更はしない。`aria-busy` などで支援技術にも状態を伝える。
  - 反映：ボタンの `aria-busy` と、`role="status"` の読み上げ要素（7.2）。
- Q4. ログイン画面の表示中の文言【暫定決定。#112 に合わせて再確認（Q8）】
  - 方針：ログインモーダルで利用者の入力を待つ間は、実際の送信中と区別して「認証待ち…」を暫定採用する。二重送信の防止は保つ。
    - モーダルをキャンセルしたら、通常の表示に戻す。
    - 認証後の再送の間は「書き込み中…」にする。
  - 反映：`SubmitPhase.AwaitingAuth`（3.4）。
- Q5. 再送ボタンにも適用するか【暫定決定】
  - 方針：クッキー確認の再送ボタンにも適用し、共通化する。
- Q6. Firefox の `disabled` 復元への対策【暫定決定】
  - 方針：`autocomplete="off"` を採用する。Firefox の履歴復帰は、手動か #53 の E2E で検証する。
- Q7. 移動しなかったとみなすまでの時間（`LeaveTimeout`）（新規）
  - 質問：Q1 の「遷移失敗・キャンセル時は復帰可能にする」を、移動を始めてから一定時間たってもページが残っていたら元に戻す、という形で実現する（7.2）。その時間を何秒にするか。
  - 選択肢：A）10 秒。B）30 秒。C）時間では戻さず、Navigation API に対応したブラウザでだけ中止を検知する。
  - 推奨案：A。理由：
    - 新しいスレッドの read.cgi への移動は、通常数秒で終わる。
    - 移動が遅くて 10 秒を超えても、成功時にタイトル・本文が空になっているので、同じ内容は再送されない。
    - C は対応ブラウザが限られ、読み込みを止めた場合を確実には拾えない。
- Q8. #112 との関係（新規）
  - 質問：PR #112 の現在の差分は、`PostingSubmit` からログイン画面を開いて再送する処理（`requestLogin`）を外している。#112 が入った後は、どうするか。
  - 選択肢：A）#112 が develop に入るまで本 Issue の実装を待つ。B）先に本 Issue を実装し、#112 が `requestLogin` を外したら `AwaitingAuth` も一緒に外す。C）認証待ちの部分だけ #112 の後に回し、ほかを先に実装する。
  - 推奨案：C。理由：
    - #48 の主な症状（送信中・移動中の表示）は、認証の流れと関係なく直せる。
    - 認証部分は、暫定方針どおり #112 に合わせて再確認できる。
    - B では、#112 で消える可能性のある状態を一度入れることになる。

7.4 特記事項

- `PostingFormIsland` は現在、板top の新規スレッド作成フォームでだけ使われている。#17（PR #100）で read.cgi の書き込み欄を移行してこのフォームを使う場合も、本変更の表示がそのまま適用される。
- 依存の追加は無い。サーバー（bbs）、common、island の props、生成物（app/）にも変更は無い。
- 認証待ちの表示（Q4）は、#112 の認証 UI の変更に合わせて実装前に再確認する（Q8）。

# 8. 詳細設計レビュー

- [ ] 機能要件・外部設計と整合している。
- [ ] 既存実装・影響範囲を把握している。
- [ ] データの取得元・更新先が明確である。
- [ ] 関数の責務・型・インターフェースが適切である。
- [ ] 関数の組み合わせによって仕様を実現できる。
- [ ] UI・画面項目・操作が明確である。
- [ ] 業務ルール・異常系に漏れがない。
- [ ] データ整合性・非機能要件を考慮している。
- [ ] 必要なテスト観点が定義されている。
- [ ] AIによる意図しない仕様追加・変更がない。
- [ ] 設計者が設計判断とその理由を説明できる。

レビュー指摘・対応記録

AI レビュー（サブエージェント、2026-12-11）

1. [中] await 後の `setState` は transition に含まれないので、「action の完了と同じ描画で反映される」という説明は誤り。→ 3.4 の説明を直し、MutationObserver で途中の状態を確かめるテストを 7.1 に加えた。
2. [中] 成功時は `clearPosted` がタイトル・本文を空にし、`required` で止まる。そのため「同じ内容を再送できる」は誤り。→ 1.2・5 章・6 章・Q1 の理由を、表示の問題（#48 の症状の再発）に基づく説明に直した。
3. [中] 成功後は結果が `Idle` になり、再送ボタンは消える。4.4 の再送ボタンの「移動中」「bfcache から復帰」の行と、7.1 の観点が実装と合わない。→「表示しない」に直し、テスト観点も直した。
4. [低] 再送ボタンに `leaving` を渡すには `resultView` のシグネチャ変更が要るが、値は常に `false` になる。→ 当時は `leaving = false` を渡すことにした。2026-12-16 の修正で認証待ちを再送ボタンにも出すことになったので、`resultView(result, phase)` に変えた（下記）。
5. [中] Firefox は bfcache を使わない履歴移動で `disabled` を復元することがあり、hydration では直らない。→ 5 章に異常系を加え、`autocomplete="off"` を採用した（7.2）。確認事項は Q6 とした。
6. [低] `pageshow` のリスナーは、`PostingFields` の既存の書き方と同じにできる。→ 3.4 に明記し、マウント時の effect を 1 つにまとめた。
7. [低] jsdom の制約（`location.assign` 未実装）と、Enter での送信・二重クリック・ログイン画面を閉じたときの観点が無い。→ 7.1 に加えた。
8. [低] 画像アップロード中の送信で、一瞬「書き込み中…」が出る。→ 4.4 に明記し、テストでは最終状態だけを確かめるようにした。
9. [低] 再送ボタンの文言の変更と、移動が止まったときに押せないまま残ることが 7.3 に無い。→ Q5 を加え、Q1 の欠点として書いた。
10. [低] `submitLabel` は 1 回しか使わない一行の関数。→ 削除し、`SubmitButton` の中に書いた。

利用者コメント（PR #118、2026-12-16「暫定方針」）

- Q1：遷移が終わるかページを離れるまで送信状態を保つ。失敗・キャンセル・遷移失敗・bfcache 復帰では元に戻せるようにする。→ `Leaving` に `LeaveTimeout` による復帰を加えた（3.3・3.4・4.3・5 章）。時間の値は Q7 として確認事項にした。
- Q2：両ボタンとも「書き込み中…」。→ 設計どおり。7.3 を暫定決定とした。
- Q3：文言と `disabled` だけ変え、`aria-busy` などで支援技術に伝える。→ `aria-busy` と `role="status"` の読み上げ要素を加えた（3.3・3.4・4.2・6 章・7.2）。
- Q4：ログインモーダルで入力を待つ間は「認証待ち…」。キャンセルしたら通常に戻し、認証後の再送は「書き込み中…」。→ 真偽値の `leaving` を `enum SubmitPhase` に置き換え、`AwaitingAuth` を加えた（3.2〜3.5・4.3・4.4・7.1）。
- Q5：再送ボタンにも適用して共通化する。→ 設計どおり。
- Q6：`autocomplete="off"` を採用し、Firefox は手動か #53 で検証する。→ 設計どおり。
- 認証部分は #112 に合わせて再確認する。→ #112 の現在の差分が `requestLogin` を外していることを 1.2 に記録し、Q8 として確認事項にした。
