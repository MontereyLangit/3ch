詳細設計書：板top 新規スレッド作成フォームの送信中表示

- 設計者：Claude（夜間タスク）
- 関連Issue：#48（本 Issue）、#17（Web 版新 UI 完全移行。設計 PR #100）、#53（E2E）
- 関連する機能要件・外部設計：
  - #48 本文「書き込みボタンが反応していないだけのように見える」「ボタンを"書き込み中…"などに変えたい」
  - `docs/ui/板top_書き込み欄と投稿後更新の方針.md`（書き込み欄の送信方法と投稿後の扱い）
  - AGENTS.md §4「Web UI」（自然な日本語、アクセシビリティ、非 JS 動作の維持、二重送信の防止）

# 1. 仕様・既存実装

1.1 仕様

- 機能概要
  - 板top の新規スレッド作成フォームで、送信してから結果が出るまで（または移動先のページへ移るまで）の間、送信ボタンの文言を「書き込み中…」に変え、押せない状態にする。送信が終わって入力欄に戻る場合は元の文言・押せる状態に戻す。
- 入出力
  - 入力：フォームの送信操作（送信ボタンのクリック、Enter による送信）。
  - 出力：送信ボタンの文言と `disabled` 状態。bbs.cgi への送信内容・応答の解釈は変えない。
- 業務ルール
  - 送信中の文言は「書き込み中…」とする（#48 の例示どおり。文言は 7.3 Q2）。省略記号は既存の「更新中…」「アップロード中…」に合わせて `…`（U+2026）1 文字とする。
  - 送信中はボタンを押せない（既存の挙動を維持）。
  - 成功して別ページへ移動する場合は、移動が始まるまで「書き込み中…」と押せない状態を保つ（7.3 Q1）。
  - 失敗（エラー・クッキー確認・応答不明・Lv 不足・認証が必要）で入力欄に戻る場合は、元の文言に戻して押せる状態にする。入力内容は既存どおり残す。
- 制約事項
  - JS が動かない環境（SSR だけの通常 POST）の挙動は変えない。SSR の出力のボタンの文言・`value`・`disabled` は変えない（hydration の不一致を起こさない）。`autocomplete="off"` だけを加える（5 章、7.3 Q6）。
  - bbs.cgi・Monazilla 互換の応答、送信データ（`submit=書き込む` など）は変えない。
- 対象範囲
  - 対象：`PostingFormIsland` の送信ボタン（「新規スレッド作成」）と、クッキー確認後の再送ボタン（「上記を承諾して書き込む」。7.3 Q5）。どちらも同じフォームの送信ボタンで、同じ送信中状態を共有する。
  - 対象外：3chiko.html の旧フォーム（read.cgi の書き込み欄など）、認証画面などほかの island のボタン、送信中のスピナー表示（7.3 Q3）。

1.2 既存実装

- 関連するクラス・モジュール・関数
  - `bbs-client/src/main/scala/io/_3ch/bbsclient/islands/PostingFormIsland.scala`
    - `SubmitButton`（`ScalaFnComponent[String]`）：`useFormStatus` の `pending` の間 `disabled` にする。文言は props の `label` のまま変わらない。
    - `ResendButton`：同様に `pending` の間 `disabled`。文言は「上記を承諾して書き込む」のまま。
    - `buttonClass`：`disabled:cursor-wait` でカーソルだけ待ち状態にしている。見た目はほぼ変わらない。
  - `bbs-client/src/main/scala/io/_3ch/bbsclient/islands/PostingSubmit.scala`
    - `usePostingSubmit`：`useActionStateAsync` で form action を作る。
    - `submitAction`：bbs.cgi へ POST し、成功時は `dom.window.location.assign(url)`（スレッドを指定した書き込みでは `reload()`）を呼んで `SubmitResult.Idle` を返す。
  - `BoardDetailsIsland` が板top で `PostingFormIsland.Component` を描画する。現行の本番画面で `PostingFormIsland` を使うのは板top の新規スレッド作成フォームだけ（`BoardIndexView` 経由）。
- 現状の実装・仕様
  - 送信中は `disabled` になるが、文言も色も変わらないため「反応していない」ように見える（#48 の原因）。
  - 成功時は action が `location.assign` を呼んだ直後に完了するので、`pending` が `false` に戻る。移動先のページが表示されるまでの間、ボタンは元の文言で押せる状態に戻る。このため、成功した後にも「反応していない」ように見える。なお成功時は `fields.clearPosted` がタイトル・本文を空にする（送信中に編集していなければ）ので、もう一度押しても `required` の検証で止まり、同じ内容は再送されない。
  - 認証が必要な応答（`x-auth-required: login`）では `AuthClient.requestLogin()` がログイン画面を開き、利用者が閉じるまで action は完了しない（`pending` のまま）。
  - 画像アップロード中に送信した場合、action はすぐに `previous` を返して完了する（送信しない）。
- 再利用する処理
  - `useFormStatus`（送信中判定）、`useActionStateAsync`、`buttonClass`、`SubmitResult`。
- 変更・削除する処理
  - `SubmitButton` と `ResendButton` を、送信中・移動中に文言を切り替えるボタンにまとめる（3.3）。再送ボタンも送信中は「書き込み中…」にする（7.3 Q5）。
  - `usePostingSubmit` に「成功して移動中」の状態を加える（3.3、7.3 Q1）。
  - `submitAction` の成功時の処理で、移動の直前にその状態を立てる。
  - 送信ボタンに `autocomplete="off"` を付ける（5 章、7.3 Q6）。
- 既存機能への影響
  - `tests/board-islands.test.js` の送信中のテスト（「送信中は送信ボタンを無効にする」）は、無効化に加えて文言も確かめるように変える。成功時にボタンが押せる状態へ戻ることを前提にしたテストは無い。
  - #17（PR #100）で板top・read.cgi の UI を作り直す場合も `PostingFormIsland` を使い続ける前提なので、本変更はそのまま引き継がれる（7.4）。

# 2. データストレージ層インターフェース

2.1 データ取得・更新方針

該当なし（クライアントの表示だけの変更で、サーバー側の取得・更新は変えない。下書きの localStorage の扱いも変えない）

2.2 データ型

該当なし（同上）

2.3 インターフェース

該当なし（同上）

2.4 データ整合性

該当なし（同上。二重送信の防止は 6 の「可用性・信頼性」に記す）

# 3. 内部関数インターフェース

3.1 責務分割

| モジュール | 責務 | 所属レイヤー | 依存先 |
| --- | --- | --- | --- |
| `PostingFormIsland` | フォームの描画。送信ボタンの文言と押せるかどうかを、送信中・移動中の状態から決める | bbs-client（island） | `PostingSubmit`、`useFormStatus` |
| `PostingSubmit` | 送信と応答の分類、成功時の移動。移動中かどうかを状態として持つ | bbs-client（island の Hook） | `dom.fetch`、`AuthClient`、`PostingResponse` |

サーバー（bbs）・common には変更が無い。island の props（`PostingFormProps`）も変えない。

3.2 データ型

`PostingSubmit`（既存の case class）に移動中のフラグを加える。

```scala
/**
 * formに付けるTagMod（action と、マウント前の method）と、直近の送信結果
 * leaving は送信に成功してページの移動を始めたあと
 */
private[islands] final case class PostingSubmit(action: TagMod, result: SubmitResult, leaving: Boolean)
```

送信ボタンの props。

```scala
/** 送信ボタンの props。leaving は送信に成功して移動を始めたあと。resend はクッキー確認後の再送ボタン */
private final case class SubmitButtonProps(label: String, leaving: Boolean, resend: Boolean = false)
```

3.3 インターフェース

`PostingFormIsland`

```scala
/** 送信中の送信ボタンの文言 */
private val PendingLabel: String = "書き込み中…"

/**
 * 書き込む/新規スレッド作成/再送の submit ボタン
 * 送信中（useFormStatus）と移動中は文言を PendingLabel にして押せなくする
 * form の子でないと効かないため独立させる
 */
private final val SubmitButton: ScalaFnComponent[SubmitButtonProps]
```

- 既存の `ResendButton` は `SubmitButton(SubmitButtonProps("上記を承諾して書き込む", leaving = false, resend = true))` に置き換えて削除する。`resend` は `data-cookie-resend` 属性を付けるかどうか。再送ボタンは `SubmitResult.Cookie` の間だけ描画され、成功すると結果が `Idle` になって消えるので、`leaving = true` と同時に描画されることはない。そのため `resultView(result)` のシグネチャは変えず、`leaving = false` を渡す。

`PostingSubmit`

```scala
/**
 * 送信の action と結果、移動中の状態を返す
 * 成功して location.assign/reload を呼ぶ直前に leaving を true にする
 * bfcache から戻ったとき（pageshow の persisted）は leaving を false に戻す
 */
def usePostingSubmit(props: PostingFormIsland.Props, fields: PostingFields, upload: ImgurUpload): HookResult[PostingSubmit]
```

- `submitAction` に移動中を立てる `Callback`（`leaving.setState(true)`）を引数で渡す。

3.4 関数の組み合わせ

```scala
// PostingSubmit.usePostingSubmit
for {
  leaving <- useState(false)
  action <- useActionStateAsync[AsyncCallback, SubmitResult, dom.FormData](
    submitAction(props, fields, upload, leaving.setState(true))(_, _),
    SubmitResult.Idle
  )
  ready <- useState(false)
  _ <- useEffectOnMount(/* ready.setState(true) に加えて、pageshow(persisted) で leaving.setState(false) するリスナーを登録する。cleanup でリスナーを外す */)
} yield PostingSubmit(tag, action.state, leaving.value)

// submitAction の成功時（変更箇所のみ）
case PostingOutcome.Posted(redirect) =>
  fields.clearPosted.runNow()
  if props.threadKey.isDefined then {
    markLeaving.runNow()
    dom.window.location.reload()
    SubmitResult.Idle
  } else {
    redirect match {
      case Some(url) =>
        markLeaving.runNow()
        dom.window.location.assign(url)
        SubmitResult.Idle
      case None => SubmitResult.Unknown(NoRedirectMessage) // 移動しないので leaving は立てない
    }
  }

// PostingFormIsland.SubmitButton
ScalaFnComponent[SubmitButtonProps] { props =>
  for {
    status <- useFormStatus
  } yield {
    val busy = status.pending || props.leaving
    <.button(
      ^.className := buttonClass,
      ^.`type` := "submit",
      ^.name := "submit",
      ^.value := "書き込む",
      ^.disabled := busy,
      ^.autoComplete := "off", // Firefox が履歴移動で disabled を復元しないようにする（5 章）
      if props.resend then VdomAttr("data-cookie-resend") := "" else TagMod.empty,
      if busy then PendingLabel else props.label
    )
  }
}
```

- `pending` は React の form action の実行中（`submitAction` の `AsyncCallback` が完了するまで）`true` になる。ログイン画面の表示中も含む（7.3 Q4）。
- `leaving.setState(true)` は `AsyncCallback.fromFuture(...).map` の中、つまり await の後で呼ぶ。React 19 は await をまたいで transition の文脈を引き継がないので、これは通常の（transition でない）更新になり、`pending` がまだ `true` の間に先に反映される。その後 action が完了して `pending = false` が反映されても `leaving = true` なので、元の文言に一瞬戻ることはない。これは 7.1 のテスト（MutationObserver で途中の文言と `disabled` を記録する）で確かめる。
- `pageshow` の `persisted` の取り出し方は `PostingFields.usePostingFields` の既存のリスナーと同じにする。
- `leaving` は一度 `true` になると、bfcache からの復帰以外では戻らない（移動先のページで island は作り直される）。

3.5 業務ロジック

- 判定条件：`busy = useFormStatus.pending || leaving`（再送ボタンでは `leaving` は常に `false`）。`busy` のとき文言は「書き込み中…」、`disabled = true`。それ以外は元の文言、`disabled = false`。
- SSR とマウント直後は `pending = false`、`leaving = false` なので、文言と `disabled` は現行と同じ。ボタンに `autocomplete="off"` が加わる（5 章「履歴移動で disabled が復元される」）。
- 再送ボタン（クッキー確認）を押した場合も、同じフォームの `pending` が `true` になるので、送信ボタンと再送ボタンの両方が「書き込み中…」になる。成功すると再送ボタンは消え、送信ボタンだけが移動中の表示で残る。どちらのボタンも `name="submit" value="書き込む"` のままなので送信データは変わらない。
- 文言を変えても `value` 属性は変えない（`FormData` に入る値、非 JS の POST は従来どおり）。

# 4. UI・画面項目

4.1 UI

- レイアウト・コンポーネント構成は変えない。送信ボタンの文字列だけが変わる。
- 文言の長さが変わるので、ボタンの幅が変わる。ボタンの後ろにはコマンド補助と本文欄が改行して続くため、周りのレイアウトは崩れない。幅の変化を避けるための固定幅は設けない（Issue に無いため）。
- レスポンシブ対応は既存のまま。

4.2 画面項目

送信ボタン

- 表示・入力形式：`<button type="submit" name="submit" value="書き込む">`
- データ型：文言 `String`、無効 `Boolean`
- データ取得元・設定先：`useFormStatus().pending`、`PostingSubmit.leaving`
- 表示・入力条件：常に表示（既存どおり）
- 初期値：文言「新規スレッド作成」（スレッドを指定したフォームでは「書き込む」）、押せる
- 入力制約：送信中・移動中は押せない

再送ボタン（クッキー確認の表示中だけ）

- 表示・入力形式：同上（`data-cookie-resend` 付き）
- データ型・取得元：同上
- 表示・入力条件：`SubmitResult.Cookie` のとき（既存どおり）
- 初期値：文言「上記を承諾して書き込む」、押せる
- 入力制約：同上

4.3 イベント・操作

送信

- 発生条件：送信ボタン・再送ボタンのクリック、入力欄での Enter による送信
- 呼び出す関数・API：`submitAction`（`/test/bbs.cgi` への POST）
- 画面への反映：送信中は両ボタンとも「書き込み中…」で押せない。失敗時は元に戻り、結果のメッセージを表示する（既存）。成功時は送信ボタンが移動が始まるまで「書き込み中…」のまま（再送ボタンは消える）。
- 画面遷移：成功時は応答の URL（新しいスレッドの read.cgi）へ移動する（既存）。

ブラウザの「戻る」で bfcache から復帰

- 発生条件：`pageshow` イベントで `persisted = true`
- 呼び出す関数・API：`leaving.setState(false)`
- 画面への反映：ボタンを元の文言・押せる状態に戻す。
- 画面遷移：なし

4.4 画面状態

| 状態 | 送信ボタン | 再送ボタン |
| --- | --- | --- |
| 初期表示（SSR・マウント直後） | 元の文言、押せる | 表示しない |
| 送信中（応答待ち、ログイン画面の表示中を含む） | 書き込み中…、押せない | 表示中なら 書き込み中…、押せない |
| 成功して移動中 | 書き込み中…、押せない | 表示しない（結果が `Idle` になるため） |
| 失敗して入力欄に戻った | 元の文言、押せる | Cookie のときだけ表示、元の文言、押せる |
| 画像アップロード中に送信 | 一瞬（action が次のマイクロタスクで完了するまで）書き込み中…になり、すぐ元に戻る（送信しない。既存のメッセージを表示） | — |
| bfcache から復帰 | 元の文言、押せる | 表示しない |

データ取得中・データなしの状態は該当なし（表示するデータを取得しない）。

# 5. 異常系

送信の失敗（エラー応答・応答不明・通信失敗・Lv 不足・認証が必要）

- 発生箇所：`submitAction`
- 発生条件：既存どおり
- エラー型・例外：`SubmitResult.Error` / `Unknown` / `Level` / `Cookie`（既存）
- 処理継続・中断：action が完了し、`pending` が `false` になる。`leaving` は立てない。
- 利用者への通知：既存のメッセージ表示。ボタンは元の文言に戻る。
- データ・システム状態への影響：なし（入力・下書きは残る）
- 復旧方法：内容を直して再送する。

成功したが移動先の URL が取れない（`NoRedirectMessage`）

- 発生箇所：`submitAction`
- 発生条件：成功の応答に meta refresh の URL が無い
- エラー型・例外：`SubmitResult.Unknown`（既存）
- 処理継続・中断：移動しないので `leaving` は立てず、ボタンを元に戻す。
- 利用者への通知：既存のメッセージ（スレ一覧の再読み込みを促す）
- データ・システム状態への影響：投稿は完了している。タイトル・本文は `clearPosted` で空になっているので、そのまま押しても `required` の検証で止まる（既存と同じ）。
- 復旧方法：既存どおり再読み込み。

移動が始まらない・止められた

- 発生箇所：`location.assign` / `reload` の後
- 発生条件：利用者がブラウザの読み込みを止めた、移動先の読み込みに失敗したなど
- エラー型・例外：なし（ページ側からは検知しない）
- 処理継続・中断：ボタンは「書き込み中…」で押せないまま残る。
- 利用者への通知：なし（ブラウザの読み込み表示に任せる）
- データ・システム状態への影響：投稿は完了しており、タイトル・本文と下書きは消えている（送信中に編集していなければ）。ボタンは押せないまま残るので、続けて別のスレッドを立てるには再読み込みが必要になる。
- 復旧方法：再読み込み、または移動先を開き直す（7.3 Q1 の選択肢 B を採る場合はこの状態は起きない。Q1 の欠点として記す）。

履歴移動で disabled が復元される（Firefox）

- 発生箇所：ブラウザのフォーム状態の復元
- 発生条件：Firefox で、bfcache を使わずに（追い出された、拡張機能・開発ツールで無効など）戻る・再読み込みしたとき。Firefox は `autocomplete` が `off` でないフォーム部品の `disabled` を復元することがある。本設計では離れる時点でボタンが確実に `disabled` なので、現行より起きやすくなる。
- エラー型・例外：なし
- 処理継続・中断：対策しなければ、SSR では押せるボタンがブラウザによって `disabled` にされ、React は hydration で属性の不一致を直さないため、押せないまま残る。
- 利用者への通知：なし
- データ・システム状態への影響：なし
- 対策：送信ボタンに `autocomplete="off"` を付け、復元させない（3.4）。SSR の出力が変わるので hydration のテストの期待値を合わせる。自動テスト（jsdom）では再現できないので、実装後に Firefox で手動確認するか #53 の E2E で確かめる（7.3 Q6）。
- 復旧方法：対策後は不要。

# 6. 非機能要件

性能・スケーラビリティ

- 状態を 1 つ（`useState`）とイベントリスナーを 1 つ足すだけ。描画の回数は送信の前後で変わらない。

可用性・信頼性

- 送信中は既存どおり押せない。成功時のタイトル・本文の消去と `required` によって同じ内容は再送されないので、移動中に押せなくするのは主に表示のため（#48 の症状が移動中に再発しないようにする）。送信中に編集した内容を移動中に送ってしまうこともなくなる。

セキュリティ

- 該当なし（送信データ・認証の扱いを変えない。ボタンの状態は認可に使わない）

保守性・拡張性

- 送信ボタンと再送ボタンを 1 つのコンポーネントにまとめ、送信中の扱いを 1 か所にする。

互換性

- 非 JS の POST は変えない。SSR の出力はボタンに `autocomplete="off"` が加わるだけで、文言・`value` は変えない。bbs.cgi・Monazilla への影響は無い。

アクセシビリティ

- ボタンの文言そのものが変わるので、支援技術でも状態がわかる。`disabled` は既存どおり。送信中にフォーカスがボタンにある場合の読み上げはブラウザ・支援技術の挙動に任せる（`aria-live` は付けない。Issue に無く、結果のメッセージには既に `role="alert"` がある）。

運用・監視

- 該当なし（クライアントの表示だけ）

リソース・コスト

- クライアントのバンドルがわずかに増える（文言と状態 1 つ）。依存は追加しない。

# 7. その他

7.1 テスト観点

`tests/board-islands.test.js`（Node・jsdom）で確かめる。

- 正常系
  - 送信して応答待ちの間、送信ボタンの文言が「書き込み中…」で `disabled`。応答（エラー）後に「新規スレッド作成」に戻り、押せる（既存のテストを拡張）。
  - 成功の応答が片付いたあとも「書き込み中…」で `disabled` のまま（jsdom は `location.assign`・`reload` を実装しておらず差し替えもできないので、呼び出しそのものではなく応答後の状態で確かめる）。
  - 送信から成功の応答後まで MutationObserver でボタンの文言と `disabled` を記録し、途中で「新規スレッド作成」や押せる状態に一度も戻らないこと。
  - スレッドを指定したフォーム（`threadKey` あり、`reload`）でも同様。この経路は現在本番で使われていない（7.4）が、同じボタンを使うので確かめる。
- 異常系
  - エラー応答・通信失敗・応答不明・Lv 不足・認証が必要（ログイン画面を閉じた）で、元の文言・押せる状態に戻る。
  - 成功だが移動先の URL が無いときは元に戻る（`leaving` を立てない）。
  - ログイン画面を閉じた（`requestLogin` が `false` を返した）ときに元に戻る。
  - 画像アップロード中の送信では最終的に元の文言・押せる状態に戻る（途中の一瞬の表示は確かめない）。
- 境界値・状態遷移
  - クッキー確認 → 再送ボタンを押したとき、再送ボタン・送信ボタンの両方が「書き込み中…」になる。成功すると再送ボタンは消え、送信ボタンだけが「書き込み中…」で `disabled` のまま残る。失敗すると両方とも元に戻る。
  - 成功後の `pageshow`（`persisted = true`）で元に戻る。`persisted = false` では変わらない（既存テストの `pageshow` の発生方法を使う）。
  - 送信中にタイトル欄で Enter を押しても送信されない（既定のボタンが `disabled` のため）。クッキー確認の表示中は再送ボタンが先にあるので、それが既定のボタンになる。
  - すばやく 2 回クリックしても fetch は 1 回だけ。
  - Firefox の履歴移動で `disabled` が復元されないこと（5 章）は jsdom では確かめられないので、手動確認か #53 の E2E に回す。
- 既存機能への影響
  - SSR（`renderToString`）の出力が元の文言、`value="書き込む"`、`disabled` なし、`autocomplete="off"` 付き。hydration の警告が出ない（既存の hydration テスト `tests/board-top-hydration.test.js`）。
  - 送信データ（`submit=書き込む` を含む urlencoded）が変わらない（既存のテスト）。
  - 送信中に本文を編集した下書きが成功時に消えない（既存のテスト）。
- データ整合性・並行実行
  - 該当なし（サーバー側の状態を扱わない。二重送信の防止は「移動中に押せない」ことで確かめる）。

7.2 設計上の判断

- 検討事項：成功時の移動待ちの間のボタン表示
  - 採用案：`leaving` の状態を持ち、移動を始めたら「書き込み中…」で押せないままにする。bfcache から戻ったときだけ元に戻す。
  - 代替案：`pending` の間だけ切り替える（成功しても action 完了で元に戻る）。
  - 採用理由：成功後に元の文言へ戻ると、#48 の「反応していないように見える」が移動までの間に再発し、同じ内容を再送できてしまうため。
- 検討事項：`leaving` を `SubmitResult` の値（例：`SubmitResult.Leaving`）にするか、別の状態にするか
  - 採用案：別の `useState`。
  - 代替案：`SubmitResult` に値を足し、`useActionState` の状態で持つ。
  - 採用理由：`useActionState` の状態は action の外から戻せないので、bfcache からの復帰で元に戻せない。`SubmitResult` は結果のメッセージ表示用で、ボタンの状態とは目的が異なる。
- 検討事項：Firefox が履歴移動で `disabled` を復元する問題への対策
  - 採用案：送信ボタンに `autocomplete="off"` を付ける。
  - 代替案：マウント時や `pageshow` で DOM の `disabled` を直接外す。
  - 採用理由：属性 1 つで復元自体を止められ、React の管理外で DOM を書き換えずに済む。
- 検討事項：送信ボタンと再送ボタンをまとめるか
  - 採用案：1 つの `SubmitButton` にまとめ、props で文言と `data-cookie-resend` を切り替える。
  - 代替案：両方に同じ判定を書き足す。
  - 採用理由：同じ判定・同じ属性の重複をなくす。

7.3 未決事項・確認事項

- Q1. 成功して移動を始めたあとも「書き込み中…」のままにするか
  - 選択肢：A）移動が始まるまで（bfcache から戻るまで）「書き込み中…」で押せないままにする。B）送信の応答を受けた時点で元の文言に戻す（現行の `pending` だけで切り替える）。
  - 推奨案：A。理由：B では成功から移動までの間（新しいスレッドの read.cgi の読み込み中）に元の文言で押せる状態に戻り、#48 の「反応していないように見える」症状が残るため。なお同じ内容の再送は、成功時にタイトル・本文が空になり `required` で止まるので、B でも起きない。A の欠点は、利用者が読み込みを止めるなどして移動しなかった場合にボタンが押せないまま残り、続けて書くには再読み込みが必要になること。
- Q2. 送信中の文言
  - 選択肢：A）両ボタンとも「書き込み中…」（#48 の例示）。B）新規スレッド作成のボタンだけ「作成中…」または「スレッド作成中…」。
  - 推奨案：A。理由：Issue の例示どおりで、送信ボタンの `value` も「書き込む」で統一されているため。B を選ぶ場合は `SubmitButtonProps` に送信中の文言を持たせるだけで対応できる。
- Q3. スピナーなど文言以外の表示を足すか
  - 選択肢：A）文言だけ変える。B）リロードボタンと同じようにアイコンを回す、ボタンの色を変えるなど。
  - 推奨案：A。理由：Issue が求めているのは文言の変更で、新しい画像や配色は #17・#116 の UI の見直しで決めるのが適切なため。
- Q4. ログイン画面の表示中も「書き込み中…」と出してよいか
  - 選択肢：A）出す（送信の処理が続いているため）。B）ログイン画面の表示中は元の文言に戻す。
  - 推奨案：A。理由：ログインが終わると同じ内容を自動で再送するので、処理中であることに変わりはない。B は `requestLogin` の前後で状態を出し入れする必要があり、変更が大きくなるため。

- Q5. クッキー確認の再送ボタン（「上記を承諾して書き込む」）も送信中は「書き込み中…」にするか
  - 選択肢：A）する。B）しない（Issue が挙げているのは新規スレッド作成のボタンだけ）。
  - 推奨案：A。理由：同じフォームの送信ボタンで同じ「反応していないように見える」問題があり、1 つのコンポーネントにまとめると判定が 1 か所で済むため。
- Q6. Firefox の `disabled` 復元への対策（`autocomplete="off"`）を本 Issue で入れるか
  - 選択肢：A）入れる。B）入れず、既知の危険として記録する。
  - 推奨案：A。理由：本設計で離れる時点のボタンが確実に `disabled` になるため、現行より起きやすくなる。属性 1 つで防げる。確認は手動か #53 の E2E になる。

7.4 特記事項

- `PostingFormIsland` は現在、板top の新規スレッド作成フォームでだけ使われている。#17（PR #100）で read.cgi の書き込み欄を移行してこのフォームを使う場合も、本変更の表示がそのまま適用される。
- 依存の追加は無い。サーバー（bbs）、common、island の props、生成物（app/）に変更は無い。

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
2. [中] 成功時は `clearPosted` がタイトル・本文を空にし `required` で止まるので、「同じ内容を再送できる」は誤り。→ 1.2・5 章・6 章・Q1 の理由を、表示の問題（#48 の症状の再発）に基づく説明に直した。
3. [中] 成功後は結果が `Idle` になり再送ボタンは消えるので、4.4 の再送ボタンの「移動中」「bfcache から復帰」の行と 7.1 の観点が実装と合わない。→「表示しない」に直し、テスト観点を直した。
4. [低] 再送ボタンに `leaving` を渡すには `resultView` のシグネチャ変更が要るが、常に `false` になる。→ 再送ボタンには `leaving = false` を渡すと明記し、`resultView` は変えない。
5. [中] Firefox は bfcache を使わない履歴移動で `disabled` を復元することがあり、hydration で直らない。→ 5 章に異常系を加え、`autocomplete="off"` を採用（7.2）。Q6 として確認事項にした。
6. [低] `pageshow` のリスナーは `PostingFields` の既存の書き方と同じにできる。→ 3.4 に明記し、マウント時の effect を 1 つにまとめた。
7. [低] jsdom の制約（`location.assign` 未実装）と、Enter での送信・二重クリック・ログイン画面を閉じたときの観点が無い。→ 7.1 に加えた。
8. [低] 画像アップロード中の送信で一瞬「書き込み中…」が出る。→ 4.4 に明記し、テストは最終状態だけを確かめるようにした。
9. [低] 再送ボタンの文言変更と、移動が止まったときに押せないまま残ることが 7.3 に無い。→ Q5 を加え、Q1 の欠点に書いた。
10. [低] `submitLabel` は 1 回しか使わない一行の関数。→ 削除し、`SubmitButton` の中に書いた。
