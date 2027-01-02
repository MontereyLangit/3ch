package io._3ch.bbsclient.islands.components.thread

import io._3ch.bbsclient.api.SubjectSource
import io._3ch.bbsclient.model.thread.SubjectList
import io._3ch.bbsclient.storage.SeenThreads
import io._3ch.ch3.common.model.{BbsSubject, BbsSubjects, BoardId, ThreadKey}
import japgolly.scalajs.react.*
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.{Failure, Success}

/**
  * スレ一覧の再取得と既読レス数の読み込み
  */
private[islands] object SubjectsHook {

  /**
    * スレ一覧の表示状態
    *
    * @param subjects スレ一覧
    * @param now 現在時刻（Unixミリ秒）
    * @param loading 読み込み中フラグ
    * @param status 更新状況の表示文言
    * @param seen スレのキーごとの既読レス数
    */
  final case class State(subjects: BbsSubjects, now: Double, loading: Boolean, status: String, seen: Map[String, Int])

  /**
    * スレ一覧の状態と操作
    *
    * @param state スレ一覧の表示状態
    * @param reload subject.txtを再取得する処理
    * @param reloadIdle 取得中の要求がない場合のみ再取得する処理
    * @param modSeen 既読レス数を変更する処理
    */
  final case class Subjects(
      state: State,
      reload: Callback,
      reloadIdle: Callback,
      modSeen: (Map[String, Int] => Map[String, Int]) => Callback
  )

  private def loadSeen(bbs: BoardId, threads: List[BbsSubject]): Future[Map[String, Int]] =
    SeenThreads.load(threads.map(SubjectList.rowKey(bbs, _)))

  /**
    * スレ一覧の状態と操作を返します
    *
    * 初回描画はサーバーと同じ内容にし、既読レス数はマウント後に読み込む
    *
    * @param bbs 板ID
    * @param subjectText subject.txtの内容
    * @param now サーバー描画時刻（Unixミリ秒）
    * @return スレ一覧の状態と操作のHookResult
    */
  def useSubjects(bbs: BoardId, subjectText: String, now: Double): HookResult[Subjects] =
    for {
      state <- useState(State(BbsSubjects.create(subjectText), now, loading = false, status = "", seen = Map.empty))
      request <- useRef(Option.empty[dom.AbortController])
      // 表示中に保存した値でおすすめ順を変えないように、読んだことのあるスレは読み直さない
      loaded <- useRef(Set.empty[ThreadKey])
      _ <- useEffectOnMount(CallbackTo {
        loaded.value = state.value.subjects.value.map(_.key).toSet
        loadSeen(bbs, state.value.subjects.value).foreach(seen => state.modState(s => s.copy(seen = s.seen ++ seen)).runNow())
        Callback {
          request.value.foreach(_.abort())
          request.value = None
        }
      })
    } yield {
      val reload = state.modState(_.copy(loading = true, status = "更新中…")) >> Callback {
        request.value.foreach(_.abort())
        val controller = new dom.AbortController()
        request.value = Option(controller)
        SubjectSource.read(bbs, controller.signal).onComplete { result =>
          if !controller.signal.aborted then {
            request.value = None
            result match {
              case Success(subjects) =>
                val added = subjects.value.filterNot(thread => loaded.value.contains(thread.key))
                loaded.value = loaded.value ++ added.map(_.key)
                state.modState(_.copy(subjects = subjects, now = js.Date.now(), loading = false, status = "")).runNow()
                loadSeen(bbs, added).foreach(seen => state.modState(s => s.copy(seen = s.seen ++ seen)).runNow())
              case Failure(_) => state.modState(_.copy(loading = false, status = "更新できませんでした")).runNow()
            }
          }
        }
      }
      Subjects(
        state.value,
        reload,
        CallbackTo(request.value.isEmpty).flatMap(isIdle => Callback.when(isIdle)(reload)),
        change => state.modState(current => current.copy(seen = change(current.seen)))
      )
    }
}
