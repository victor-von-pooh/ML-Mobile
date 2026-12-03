package io.github.victor_von_pooh.mlmobile.notification

import io.github.victor_von_pooh.mlmobile.data.isIdentifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 通知をタップして開いたときの「この問題の学習を見せる」という要求.
 *
 * @property problemId 問題の識別子 (識別子の形に合ったものだけ入る)
 * @property problemName 通知に表示した問題の名前. 無ければ null (画面は識別子を名前の代わりに表示する)
 * @property jobId 終わったジョブの識別子 (識別子の形に合ったものだけ入る). 無ければ null (学習のタブを開くだけ)
 * @property resultId 開く結果の識別子 (識別子の形に合ったものだけ入る). あれば, 学習ではなく結果のタブで詳細を開く. 無ければ null
 * @property connection 要求を作ったときの接続先のキー ([io.github.victor_von_pooh.mlmobile.widget.connectionKeyOf]). 通知が運ぶ. 無ければ null (接続先は問わない)
 */
data class TrainingOpenRequest(
    val problemId: String,
    val problemName: String?,
    val jobId: String? = null,
    val connection: Int? = null,
    val resultId: String? = null,
) {
    /**
     * 今の接続先のキー [current] で開いてよい要求か. キーがあって今と違えば開かない
     * (切り替える前の ML-Studio の通知をタップしても, 前の問題とジョブを新しい ML-Studio で選ばないため).
     */
    fun isFor(current: Int?): Boolean = connection == null || connection == current
}

/**
 * 通知の中身 (Intent の extra) から [TrainingOpenRequest] を作る. 形に合わなければ null を返す.
 *
 * 通知の Intent は, アプリを開く画面 (Activity) が外に公開されているので, 他のアプリも似た Intent を送れる.
 * そのため問題とジョブの識別子は ML-Studio の識別子の形かを調べ, 名前は長すぎれば切る (画面に好きな文字を表示させないため).
 */
fun trainingOpenRequestOf(
    problemId: String?,
    problemName: String?,
    jobId: String? = null,
    connection: Int? = null,
    resultId: String? = null,
): TrainingOpenRequest? {
    if (problemId == null || !isIdentifier(problemId)) return null
    val name = problemName?.trim()?.takeUnless { it.isEmpty() }?.take(MAX_NAME_LENGTH)
    // ジョブの識別子の形が合わなければ, ジョブだけを外す (問題を選んで学習のタブを開くことは続ける)
    return TrainingOpenRequest(problemId, name, jobId?.takeIf(::isIdentifier), connection, resultId?.takeIf(::isIdentifier))
}

private const val MAX_NAME_LENGTH = 80

/**
 * 開く要求の置き場. アプリに 1 つ ([io.github.victor_von_pooh.mlmobile.AppContainer] が持つ).
 *
 * 通知をタップすると Activity ができる (または新しい Intent が届く) が, そのとき画面はまだ「接続した後の画面」に
 * いないことがある (ML-Studio との接続の画面を経由するため). そこで要求を置き場に保持し,
 * 接続した後の画面ができたら読んで [consume] で空にする.
 * 接続先を消す, 替える, 読めなくて捨てるときは [clear] で空にする (別の ML-Studio の要求を新しい ML-Studio で効かせないため).
 */
class TrainingOpenRequests {
    private val _request = MutableStateFlow<TrainingOpenRequest?>(null)

    /** 受けていない要求. 無ければ null. */
    val request: StateFlow<TrainingOpenRequest?> = _request.asStateFlow()

    /** 要求を保持する. まだ受けていない要求は置き換える. */
    fun post(request: TrainingOpenRequest) {
        _request.value = request
    }

    /** 保持している要求を捨てる. */
    fun clear() {
        _request.value = null
    }

    /** 要求 [request] を受けたので空にする. その間に別の要求が来ていたら残す. */
    fun consume(request: TrainingOpenRequest) {
        _request.compareAndSet(request, null)
    }
}
