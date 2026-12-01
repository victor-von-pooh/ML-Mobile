package io.github.victor_von_pooh.mlmobile.notification

import io.github.victor_von_pooh.mlmobile.data.isIdentifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 通知を押して開いたときの「この問題の学習を見せる」という頼み.
 *
 * @property problemId 問題の識別子 (識別子の形に合った物だけ入る)
 * @property problemName 通知に出した問題の名前. 無ければ null (画面は識別子を名前の代わりに出す)
 * @property jobId 終わったジョブの識別子 (識別子の形に合った物だけ入る). 無ければ null (学習のタブを開くだけ)
 */
data class TrainingOpenRequest(val problemId: String, val problemName: String?, val jobId: String? = null)

/**
 * 通知の中身 (Intent の extra) から [TrainingOpenRequest] を作る. 形に合わなければ null を返す.
 *
 * 通知の Intent は, アプリを開く窓 (Activity) が外に公開されているので, 他のアプリも似た Intent を送れる.
 * そのため問題とジョブの識別子は ML-Studio の識別子の形かを調べ, 名前は長すぎれば切る (画面に好きな文字を出させないため).
 */
fun trainingOpenRequestOf(problemId: String?, problemName: String?, jobId: String? = null): TrainingOpenRequest? {
    if (problemId == null || !isIdentifier(problemId)) return null
    val name = problemName?.trim()?.takeUnless { it.isEmpty() }?.take(MAX_NAME_LENGTH)
    // ジョブの識別子の形が合わなければ, ジョブだけを外す (問題を選んで学習のタブを開くことは続ける)
    return TrainingOpenRequest(problemId, name, jobId?.takeIf(::isIdentifier))
}

private const val MAX_NAME_LENGTH = 80

/**
 * 開く頼みの置き場. アプリに 1 つ ([io.github.victor_von_pooh.mlmobile.AppContainer] が持つ).
 *
 * 通知を押すと Activity ができる (または新しい Intent が届く) が, そのとき画面はまだ「つながった後の画面」に
 * いないことがある (ML-Studio との接続の画面を経由するため). そこで頼みを置き場に預け,
 * つながった後の画面ができたら読んで [consume] で空にする.
 */
class TrainingOpenRequests {
    private val _request = MutableStateFlow<TrainingOpenRequest?>(null)

    /** 受けていない頼み. 無ければ null. */
    val request: StateFlow<TrainingOpenRequest?> = _request.asStateFlow()

    /** 頼みを預ける. まだ受けていない頼みは置き換える. */
    fun post(request: TrainingOpenRequest) {
        _request.value = request
    }

    /** 頼み [request] を受けたので空にする. その間に別の頼みが来ていたら残す. */
    fun consume(request: TrainingOpenRequest) {
        _request.compareAndSet(request, null)
    }
}
