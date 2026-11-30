package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.victor_von_pooh.mlmobile.MLMobileApplication
import io.github.victor_von_pooh.mlmobile.data.Problem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 選んだ問題. 学習, 結果, 写真のタブはこの問題の名前を出す.
 *
 * 名前も持ち回す (学習の進み具合などの答えは問題の名前を持たないので, 問題のタブで読んだ名前を他のタブで出すため).
 *
 * @property id 問題の識別子
 * @property name 画面に出す問題の名前
 */
data class SelectedProblem(val id: String, val name: String) {
    companion object {
        /** 一覧の問題 [problem] を選んだ問題にする. */
        fun of(problem: Problem): SelectedProblem = SelectedProblem(problem.id, problem.displayName)
    }
}

/**
 * つながった後の画面の全てのタブが共有する様子 (今は選んだ問題だけ).
 *
 * つながった後の画面の行き先 (`MainRoute`) に 1 つだけ作られ, タブを移っても同じ物を使う
 * (各タブの画面の ViewModel はタブの行き先ごとに作られるので, タブの間で値を渡すにはその外側の物に持たせる).
 * 殻との接続の画面に移ると行き先ごと消えるので, 選んだ問題も消える (つなぐ先が替わると問題も替わるため).
 *
 * 選んだ問題は [SavedStateHandle] に書く. SavedStateHandle は, 画面の回転に加えて, 裏に回ったアプリを
 * Android が記憶のために止めて開き直したときにも値を戻してくれる置き場 (書けるのは文字や数などの小さな値だけ).
 *
 * @param savedState 画面の行き先ごとの小さな値の置き場. 作り方 [factory] が Android から受け取って渡す
 * @param onSelected 問題を選んだときに呼ぶ処理. ホーム画面のウィジェットが選んだ問題を読めるよう, 端末に覚えるのに使う
 */
class MainViewModel(
    private val savedState: SavedStateHandle,
    private val onSelected: (SelectedProblem) -> Unit = {},
) : ViewModel() {
    private val _selected = MutableStateFlow(restore())

    /** 選んだ問題. まだ選んでいなければ null. */
    val selected: StateFlow<SelectedProblem?> = _selected.asStateFlow()

    /** 問題 [problem] を選ぶ. */
    fun select(problem: SelectedProblem) {
        // SavedStateHandle は `handle[鍵] = 値` で書く
        savedState[KEY_ID] = problem.id
        savedState[KEY_NAME] = problem.name
        _selected.value = problem
        onSelected(problem)
    }

    /**
     * 読み直した問題の一覧 [problems] に合わせて, 選んだ問題の名前を新しくする.
     *
     * 一覧に無い問題 (消された, 一覧を読めなかった) を選んでいるときは, 選んだまま残す
     * (読み直しの失敗で選んだ問題が消えないようにするため. ML-Studio の問題の欄と同じ扱い).
     */
    fun update(problems: List<Problem>) {
        val current = _selected.value ?: return
        val found = problems.firstOrNull { it.id == current.id } ?: return
        if (found.displayName != current.name) select(SelectedProblem.of(found))
    }

    /** 置き場から選んだ問題を読み戻す. 書いていなければ null. */
    private fun restore(): SelectedProblem? {
        // get<型>(鍵) は置き場の値を読む. 書いていなければ null
        val id = savedState.get<String>(KEY_ID) ?: return null
        val name = savedState.get<String>(KEY_NAME) ?: id
        return SelectedProblem(id, name)
    }

    companion object {
        private const val KEY_ID = "selected_problem_id"
        private const val KEY_NAME = "selected_problem_name"

        /**
         * この ViewModel の作り方.
         *
         * `createSavedStateHandle()` は, 作る ViewModel の行き先に結んだ置き場を Android から受け取る.
         * 箱 (AppContainer) は引数でなく, Android から受け取る Application から取る (選んだ問題をウィジェットに渡すためだけに使うので,
         * 画面の呼び出し側の引数を増やさない).
         */
        val factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                // 選んだ問題はウィジェットにも渡す. Application は ViewModel の作り方の中で Android から受け取る
                val container = (this[APPLICATION_KEY] as? MLMobileApplication)?.container
                MainViewModel(createSavedStateHandle(), onSelected = { container?.widgetUpdater?.onProblemSelected(it) })
            }
        }
    }
}
