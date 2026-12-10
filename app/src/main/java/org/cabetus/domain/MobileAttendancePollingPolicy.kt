package org.cabetus.domain

import org.cabetus.data.network.NetworkTransport
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * モバイル出席の自動確認（バックグラウンドでの読み取り）の間隔を決める純粋ロジック。
 *
 * 自動確認は CLASS のモバイル出席登録を WebView で開いて読み取るため、
 * **確認を増やすほど受付開始の検出は速くなるが、ブラウザ枠と通信を占有する**。
 * 逆に間隔を広げるとブラウザは空くが、受付が開いた直後に取り逃がして
 * 「状況未確認」のまま授業が進んでしまう。このトレードオフを、
 * 「いま受付が開きやすい時間帯か」「すでに出席を確認できたか」で場合分けして調整する。
 *
 * Android・コルーチンに依存しない。アロケーションを避けるため、文字列連結は
 * キー生成時だけに限定し、間隔の判定は定数とプリミティブ比較だけで行う。
 */
object MobileAttendancePollingPolicy {

    /** 開始15分前〜開始後20分は受付開始を落とさないための短い間隔。 */
    const val HOT_INTERVAL_MS = 180_000L          // 3分

    /** 授業開始からこの秒数までを「受付が開きやすい」時間帯として扱う。 */
    const val HOT_WINDOW_SECONDS = 20L * 60        // 20分

    /** 授業中盤以降・受付中の再確認。 */
    const val LATE_INTERVAL_MS = 300_000L          // 5分

    const val PENDING_INTERVAL_MS = 300_000L       // 5分

    /** 出席完了後は15分キャッシュを切らさない程度に確認する。 */
    const val CONFIRMED_INTERVAL_MS = 600_000L     // 10分

    /** 取得失敗・起動失敗が続くときの再試行間隔。 */
    const val FAILURE_BACKOFF_MS = 180_000L        // 3分

    /**
     * スロットル用のキー。ブラウザセッション・手動要求回数は含めない（含めると間隔が毎回リセットされる）。
     *
     * [MobileAttendanceRefreshGate] はキーが変わると即時 due になるため、
     * キーに「変わるたびに再取得したいもの」だけを入れる。ブラウザセッション ID や
     * 手動要求の回数を含めると、無関係な操作のたびに間隔がリセットされ、
     * 自動確認が連続して走ってしまう（ブラウザ枠を占有し続ける）。
     *
     * [ClassSlotState.phase] を含めるのは、UPCOMING -> ONGOING の変化をキー変更として扱い、
     * 授業開始の瞬間に 1 回だけ即時確認するため。これがないと、開始前の確認から
     * 最大で 1 間隔ぶん受付開始の検出が遅れる。
     *
     * コマが無いときは period=0・courseCode/phase を "-" にして、同じ日・同じ通信種別なら
     * 同一キーになるようにする（毎回 due にならないようにする）。
     */
    fun autoRefreshKey(
        date: LocalDate,
        slot: ClassSlotState?,
        transport: NetworkTransport,
    ): String =
        "${date}:${slot?.period ?: 0}:${slot?.courseCode ?: "-"}:${slot?.phase?.name ?: "-"}:${transport.name}"

    /**
     * 対象コマの状態と現在時刻から次回の自動確認までの待ち時間を決める。
     *
     * 判定順は「確定済みか」→「受付中か」→「コマの進行状態」。
     * 出席完了が取れているのに短い間隔で読み続けるのは無駄なブラウザ占有なので、
     * キャッシュ（15分）を切らさない範囲まで間隔を伸ばす。
     * 受付中は締切が近いので中程度、受付前〜開始直後は最も短くする。
     */
    fun intervalMs(
        slot: ClassSlotState,
        now: LocalDateTime,
        status: MobileAttendanceEvidence.Status,
    ): Long = when {
        status == MobileAttendanceEvidence.Status.CONFIRMED -> CONFIRMED_INTERVAL_MS
        status == MobileAttendanceEvidence.Status.PENDING -> PENDING_INTERVAL_MS
        slot.phase == ClassPhase.UPCOMING -> HOT_INTERVAL_MS
        slot.phase == ClassPhase.ONGOING -> ongoingIntervalMs(slot, now)
        // FINISHED: 受付は終わっているので、念のための再確認だけを遅めに行う。
        else -> LATE_INTERVAL_MS
    }

    /**
     * 実施中の間隔。開始から [HOT_WINDOW_SECONDS] 未満は受付が開きやすいので短く、
     * それ以降は中盤以降として間隔を伸ばす。
     *
     * 開始時刻が不明なコマは経過を判断できないため、取りこぼしを避けて短い側に倒す。
     * 端末の時計が巻き戻って経過が負になった場合も同様に短い側にする
     * （経過が負なら「開始直後」とみなすほうが安全で、計算も単純になる）。
     */
    private fun ongoingIntervalMs(slot: ClassSlotState, now: LocalDateTime): Long {
        val start = slot.start ?: return HOT_INTERVAL_MS
        val elapsed = ChronoUnit.SECONDS.between(start, now.toLocalTime())
        return if (elapsed < HOT_WINDOW_SECONDS) HOT_INTERVAL_MS else LATE_INTERVAL_MS
    }
}
