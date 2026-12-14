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
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoHistoryFilter
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 選んだ問題. 学習, 結果, 写真のタブはこの問題の名前を表示する.
 *
 * 名前も持ち回す (学習の進捗などの応答は問題の名前を持たないので, 問題のタブで読んだ名前を他のタブで表示するため).
 *
 * @property id 問題の識別子
 * @property name 画面に表示する問題の名前
 * @property parts 段の名前の並び (段の呼び名「2 段目「傘」」の順に使う). 段が 1 つの問題と, 一覧をまだ読んでいないときに通知などから選んだ問題は空
 */
data class SelectedProblem(val id: String, val name: String, val parts: List<String> = emptyList()) {
    companion object {
        /** 一覧の問題 [problem] を選んだ問題にする. */
        fun of(problem: Problem): SelectedProblem = SelectedProblem(problem.id, problem.displayName, problem.parts)
    }
}

/**
 * 接続した後の画面の全てのタブが共有する状態 (今は選んだ問題だけ).
 *
 * 接続した後の画面の行き先 (`MainRoute`) に 1 つだけ作られ, タブを移っても同じものを使う
 * (各タブの画面の ViewModel はタブの行き先ごとに作られるので, タブの間で値を渡すにはその外側のものに持たせる).
 * ML-Studio との接続の画面に移ると行き先ごと消えるので, 選んだ問題も消える (接続先が替わると問題も替わるため).
 *
 * 選んだ問題は [SavedStateHandle] に書く. SavedStateHandle は, 画面の回転に加えて, バックグラウンドに回ったアプリを
 * Android がメモリを空けるために止めて開き直したときにも値を戻してくれる保存先 (書けるのは文字や数などの小さな値だけ).
 *
 * @param savedState 画面の行き先ごとの小さな値の保存先. 作り方 [factory] が Android から受け取って渡す
 * @param onSelected 問題を選んだときに呼ぶ処理. ホーム画面のウィジェットが選んだ問題を読めるよう, 端末に保存するのに使う
 */
class MainViewModel(
    private val savedState: SavedStateHandle,
    private val onSelected: (SelectedProblem) -> Unit = {},
) : ViewModel() {
    private val _selected = MutableStateFlow(restore())

    /** 選んだ問題. まだ選んでいなければ null. */
    val selected: StateFlow<SelectedProblem?> = _selected.asStateFlow()

    private val _acknowledged = MutableStateFlow<Set<String>>(emptySet())

    /**
     * 結果の「承知の上で結論を見る」をタップした結果の識別子の集まり (結果の一覧と詳細が共有する).
     *
     * 結果のタブの ViewModel は問題ごとに作られ, 並びの変わりで古いものが残りうるので, 承知の記憶は
     * 問題をまたいで 1 か所のここに置き, 結果のタブを離れるときと問題を替えるときに全て消す.
     * 画面の回転では保たれる. 端末には保存しない.
     */
    val acknowledged: StateFlow<Set<String>> = _acknowledged.asStateFlow()

    /** 結果 [id] の「承知の上で結論を見る」をタップしたことを保持する. */
    fun acknowledge(id: String) {
        _acknowledged.update { it + id }
    }

    /** 承知の記憶を空にする (結果のタブを離れたとき). */
    fun clearAcknowledged() {
        _acknowledged.value = emptySet()
    }

    private val _resultsFilter = MutableStateFlow(ResultsFilter())

    /**
     * 結果の一覧の絞り込み. 結果のタブを離れても, 画面を回しても保ち, 問題を替えたときに外す
     * (問題ごとに結果の中身が違うので, 前の問題の条件を持ち越さないため). 端末には保存しない.
     */
    val resultsFilter: StateFlow<ResultsFilter> = _resultsFilter.asStateFlow()

    /** 結果の一覧の絞り込みを [filter] にする. */
    fun setResultsFilter(filter: ResultsFilter) {
        _resultsFilter.value = filter
    }

    private val _photoHistoryFilter = MutableStateFlow(PhotoHistoryFilter())

    /**
     * 写真のタブの履歴の絞り込み. 画面を回しても, タブを離れても保ち, 別の問題を選んだときに空にする
     * (問題ごとに履歴の中身が違うため). 端末には保存しない.
     */
    val photoHistoryFilter: StateFlow<PhotoHistoryFilter> = _photoHistoryFilter.asStateFlow()

    /** 写真の履歴の絞り込みを [filter] にする. */
    fun setPhotoHistoryFilter(filter: PhotoHistoryFilter) {
        _photoHistoryFilter.value = filter
    }

    private val _requestedJob = MutableStateFlow<String?>(null)

    /**
     * 学習のタブで曲線を開くジョブの識別子. 開く要求が無ければ null.
     * 「実行中の学習」で 1 件をタップしたとき [openJob] が置き, 学習のタブが受けたら [consumeRequestedJob] で空にする.
     * 別の問題を選んだときも空にする.
     */
    val requestedJob: StateFlow<String?> = _requestedJob.asStateFlow()

    private val _requestedFromResult = MutableStateFlow(false)

    /**
     * [requestedJob] が, 結果の詳細から開く要求かどうか. 学習のタブは, そのジョブが一覧に無いときに理由を表示する
     * (結果の元になった学習は, ジョブを消したなどで一覧に無いことがあるため).
     */
    val requestedFromResult: StateFlow<Boolean> = _requestedFromResult.asStateFlow()

    /**
     * 問題 [problem] を選び, その学習のタブでジョブ [job] の曲線を開く要求を置く.
     * [fromResult] は結果の詳細の「元の学習の loss 曲線」から開くときに true にする.
     */
    fun openJob(problem: SelectedProblem, job: String, fromResult: Boolean = false) {
        select(problem)
        _requestedFromResult.value = fromResult
        _requestedJob.value = job
    }

    /** 学習のタブがジョブ [job] の要求を受け取ったときに呼び, 空にする. 別のジョブの要求に替わっていたら残す. */
    fun consumeRequestedJob(job: String) {
        _requestedJob.update { if (it == job) null else it }
    }

    private val _requestedResult = MutableStateFlow<String?>(null)

    /**
     * 結果のタブで詳細を開く結果の識別子. 開く要求が無ければ null.
     * 新しい結果の通知をタップしたとき [openResult] が置き, 結果のタブが処理したら [consumeRequestedResult] で空にする.
     * 別の問題を選んだときも空にする.
     */
    val requestedResult: StateFlow<String?> = _requestedResult.asStateFlow()

    /** 問題 [problem] を選び, その結果のタブで結果 [result] の詳細を開く要求を置く. */
    fun openResult(problem: SelectedProblem, result: String) {
        select(problem)
        _requestedResult.value = result
    }

    /** 結果 [result] の要求を処理したので空にする. 別の結果の要求に替わっていたら残す. */
    fun consumeRequestedResult(result: String) {
        _requestedResult.update { if (it == result) null else it }
    }

    /** 最後に読んだ問題の一覧. 一覧を読まずに選んだ問題 (通知から開いたときなど) に段の並びを付けるのに使う. */
    private var loadedProblems: List<Problem> = emptyList()

    /**
     * 問題 [problem] を選ぶ. 別の問題に替えるときは, 承知の記憶と結果の絞り込みも空にする.
     *
     * [problem] に段の並びが無いとき (通知, 実行中の学習の欄, ショートカットから開いたとき) は, 読んだ一覧から
     * 同じ問題の段の並びを引く. 一覧にも無く, 同じ問題を選び直すときは, 今の段の並びを残す
     * (段の呼び名が「1 段目「天気」」から「「天気」の段」に戻らないようにするため).
     */
    fun select(problem: SelectedProblem) {
        val current = _selected.value
        // 一覧にある問題は, 一覧の段の並びに従う (段が 1 つに減った問題は空に戻す)
        val parts = problem.parts.ifEmpty {
            loadedProblems.firstOrNull { it.id == problem.id }?.parts
                ?: if (current?.id == problem.id) current.parts else emptyList()
        }
        val chosen = problem.copy(parts = parts)
        if (current?.id != chosen.id) {
            clearAcknowledged()
            _resultsFilter.value = ResultsFilter()
            _photoHistoryFilter.value = PhotoHistoryFilter()
            // 前の問題のために置いた「曲線を開く要求」を, 別の問題の画面で開かない
            _requestedJob.value = null
            _requestedFromResult.value = false
            _requestedResult.value = null
        }
        // SavedStateHandle は `handle[キー] = 値` で書く
        savedState[KEY_ID] = chosen.id
        savedState[KEY_NAME] = chosen.name
        savedState[KEY_PARTS] = ArrayList(chosen.parts)
        _selected.value = chosen
        onSelected(chosen)
    }

    /**
     * 再読み込みした問題の一覧 [problems] に合わせて, 選んだ問題の名前と段の並びを新しくする.
     *
     * 一覧に無い問題 (消された, 一覧を読めなかった) を選んでいるときは, 選んだまま残す
     * (再読み込みの失敗で選んだ問題が消えないようにするため. ML-Studio の問題の欄と同じ扱い).
     */
    fun update(problems: List<Problem>) {
        loadedProblems = problems
        val current = _selected.value ?: return
        val found = problems.firstOrNull { it.id == current.id } ?: return
        if (found.displayName != current.name || found.parts != current.parts) select(SelectedProblem.of(found))
    }

    /** 保存先から選んだ問題を読み戻す. 書いていなければ null. */
    private fun restore(): SelectedProblem? {
        // get<型>(キー) は保存先の値を読む. 書いていなければ null
        val id = savedState.get<String>(KEY_ID) ?: return null
        val name = savedState.get<String>(KEY_NAME) ?: id
        val parts = savedState.get<ArrayList<String>>(KEY_PARTS).orEmpty()
        return SelectedProblem(id, name, parts)
    }

    companion object {
        private const val KEY_ID = "selected_problem_id"
        private const val KEY_NAME = "selected_problem_name"
        private const val KEY_PARTS = "selected_problem_parts"

        /**
         * この ViewModel の作り方.
         *
         * `createSavedStateHandle()` は, 作る ViewModel の行き先に結んだ保存先を Android から受け取る.
         * コンテナ (AppContainer) は引数でなく, Android から受け取る Application から取る (選んだ問題をウィジェットに渡すためだけに使うので,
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
