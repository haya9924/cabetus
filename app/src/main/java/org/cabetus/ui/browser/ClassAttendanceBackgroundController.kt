package org.cabetus.ui.browser

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import org.cabetus.data.classweb.ClassAttendanceTour
import org.cabetus.data.classweb.ClassScheduleNoticesDom
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ClassAttendanceBackgroundController @Inject constructor(@ApplicationContext private val context: Context) {
    data class Status(val running: Boolean = false, val message: String = "", val saved: Int = 0,
                      val total: Int = 0, val authRequired: Boolean = false, val result: ClassAttendanceTour.State? = null)
    /**
     * モバイル出席確認モードの進行・結果。
     *
     * [failed] は「今回の確認が取得できずに終わった」ことを表す。読み取り前の既存スナップショットは
     * 失敗では消さないため、[failed] と「表示できる出席情報があるか」は別物である。
     * [authRequired] と [failed] は同時に true になり得る（認証切れも失敗の一種）。
     */
    data class MobileStatus(val running: Boolean = false, val message: String = "",
                            val authRequired: Boolean = false, val failed: Boolean = false,
                            val completedAt: Long? = null)
    /** 変更通知一覧モード。前回の検証済み一覧は失敗時も保持する。 */
    data class ScheduleStatus(
        val running: Boolean = false,
        val snapshot: ClassScheduleNoticesDom.Snapshot? = null,
        val refreshedAt: Long? = null,
        val failed: Boolean = false,
        val authRequired: Boolean = false,
    )
    /**
     * 時間割の初回取り込みモード。
     *
     * 年度・学期は画面から取得できないため推定しない（未設定も許容）。既存の時間割がある
     * 状態では取り込まず、[failed] と [authRequired] で結果を区別する。出欠の保存・通知は行わない。
     */
    data class TimetableStatus(
        val running: Boolean = false,
        val message: String = "",
        val insertedCells: Int = 0,
        val createdCourses: Int = 0,
        val failed: Boolean = false,
        val authRequired: Boolean = false,
        val completedAt: Long? = null,
    )
    private val mutable = MutableStateFlow(Status())
    val status = mutable.asStateFlow()
    private val mobileMutable = MutableStateFlow(MobileStatus())
    val mobileStatus = mobileMutable.asStateFlow()
    private val scheduleMutable = MutableStateFlow(ScheduleStatus())
    val scheduleStatus = scheduleMutable.asStateFlow()
    private var scheduleAttemptElapsed: Long? = null
    private var scheduleAttemptSession: Long? = null
    private val timetableMutable = MutableStateFlow(TimetableStatus())
    val timetableStatus = timetableMutable.asStateFlow()
    private val browserSessionMutable = MutableStateFlow(0L)
    val browserSession = browserSessionMutable
    // Main-thread ownership gate: no second foreground or background WebView during a tour.
    private var browserOwners = 0
    private var foregroundRequested = false
    private val foregroundOpened = MutableStateFlow(false)
    // 手動操作が背景の自動読取を追い出す間、自動読取がスロットを取り返さないようにする。
    // 追い出しの待機中に自動側が running=true を予約すると、せっかく空けた枠を再び奪って
    // 手動操作が永久に始められなくなるため、自動開始経路だけを止める。
    // 手動操作が二重に来た場合（連打）にも片方の終了で自動側を早く解禁しないよう、
    // 単純な boolean ではなく進行中の手動追い出しの数を数える（main スレッド前提・同期的な増減）。
    private var manualPreemptCount = 0
    /** 手動操作が背景の自動読取を追い出している最中かどうか（自動開始経路の抑止用）。 */
    private val manualPreempting: Boolean get() = manualPreemptCount > 0

    /** 利用者の明示操作を自動読取より優先する。出欠巡回は中断しない。 */
    suspend fun openForeground(launch: () -> Boolean): Boolean {
        if (foregroundRequested || browserOwners > 0 || mutable.value.running) return false
        foregroundRequested = true
        foregroundOpened.value = false
        try {
            if (mobileMutable.value.running || scheduleMutable.value.running ||
                timetableMutable.value.running
            ) {
                try {
                    cancel()
                } catch (_: RuntimeException) {
                    return false
                }
                if (kotlinx.coroutines.withTimeoutOrNull(5_000) {
                        kotlinx.coroutines.flow.combine(
                            mobileStatus, scheduleStatus, timetableStatus,
                        ) { m, s, t -> !m.running && !s.running && !t.running }.first { it }
                    } == null
                ) return false
            }
            if (!launch()) return false
            // Activity の onCreate がブラウザを取得するまで自動読取を再開しない。
            return kotlinx.coroutines.withTimeoutOrNull(5_000) {
                foregroundOpened.first { it }
            } == true
        } finally {
            foregroundRequested = false
        }
    }
    val isBrowserBusy: Boolean
        get() = browserOwners > 0 || mutable.value.running || mobileMutable.value.running ||
            scheduleMutable.value.running || timetableMutable.value.running
    fun browserOpened(): Boolean {
        if (isBrowserBusy) return false
        browserOwners++
        foregroundOpened.value = true
        return true
    }
    fun browserClosed() {
        browserOwners = (browserOwners - 1).coerceAtLeast(0)
        browserSessionMutable.value += 1
    }

    /**
     * ログインが [BrowserActivity] の外（例: ログイン画面や SSO の完了）で成立したことを通知する。
     *
     * 自動読取は「要再ログイン」の間、ブラウザセッションが進むまで再試行しない。セッションを
     * 進めることで、認証切れの抑止を解除して次の自動確認を許可する。進行中の確認は中断しない。
     */
    fun notifyAuthUpdated() {
        browserSessionMutable.value += 1
    }
    /** 現在「要再ログイン」を確認しているか（自動読取の抑止中か）。 */
    fun hasAuthRequired(): Boolean =
        mobileMutable.value.authRequired || scheduleMutable.value.authRequired
    fun start() {
        if (mutable.value.running) return
        check(!foregroundRequested) { "ブラウザを開いています。" }
        check(!mobileMutable.value.running) { "モバイル出席確認中です。完了してから更新してください。" }
        check(!scheduleMutable.value.running) { "変更通知を確認中です。完了してから更新してください。" }
        check(!timetableMutable.value.running) { "時間割を取り込み中です。完了してから更新してください。" }
        check(browserOwners == 0) { "CLASSブラウザを閉じてから更新してください。" }
        mutable.value = Status(running = true, message = "CLASSに接続中")
        try {
            ContextCompat.startForegroundService(context, Intent(context, ClassAttendanceTourService::class.java).setAction(ClassAttendanceTourService.START))
        } catch (_: RuntimeException) {
            mutable.value = Status(message = "更新を開始できません。アプリを表示して再試行してください。")
        }
    }
    fun cancel() { context.startService(Intent(context, ClassAttendanceTourService::class.java).setAction(ClassAttendanceTourService.CANCEL)) }
    /**
     * 実行中の自動読取を中止し、ブラウザ枠が空くまで待つ。
     * 取得済みの有効なスナップショットは中止では破棄されない（TourService 側の finally が
     * 認証切れ・受付対象なしの確定だけで破棄する）。
     *
     * ブラウザ表示中・利用者の明示操作中は追い出さない（false）。中止要求の送出に失敗した
     * 場合も false。待ち時間は 5 秒で打ち切り、呼び出し側が状態を見て判断する。
     */
    private suspend fun preemptAutoReads(cancelMobile: Boolean, cancelSchedule: Boolean): Boolean {
        if (foregroundRequested || browserOwners > 0) return false
        val targetRunning = (cancelMobile && mobileMutable.value.running) ||
            (cancelSchedule && scheduleMutable.value.running)
        if (targetRunning) {
            try {
                cancel()
            } catch (_: RuntimeException) {
                return false
            }
        }
        return kotlinx.coroutines.withTimeoutOrNull(5_000) {
            kotlinx.coroutines.flow.combine(mobileStatus, scheduleStatus) { m, s ->
                (!cancelMobile || !m.running) && (!cancelSchedule || !s.running)
            }.first { it }
        } != null
    }
    /** 時間割の取り込みを中止し、枠が空くまで待つ（手動の出欠更新の前提条件）。 */
    private suspend fun preemptTimetableImport(): Boolean {
        if (!timetableMutable.value.running) return true
        try {
            cancel()
        } catch (_: RuntimeException) {
            return false
        }
        return kotlinx.coroutines.withTimeoutOrNull(5_000) {
            timetableStatus.first { !it.running }
        } != null
    }

    /**
     * 出欠の更新（START 巡回）を手動操作として実行する。
     *
     * 背景のモバイル出席確認・変更通知は追い出して中止する（利用者の明示操作を優先）。
     * 時間割の取り込み中も中止する。追い出せない場合（ブラウザ表示中など）は従来の
     * `start()` と同じメッセージで失敗させる。ブラウザ枠の予約（running=true）は
     * フラグを下ろす前に済ませ、追い出し直後に自動読取が割り込まないようにする。
     */
    suspend fun startAttendanceSyncManual() {
        if (mutable.value.running) return
        try {
            manualPreemptCount++
            if (!preemptAutoReads(cancelMobile = true, cancelSchedule = true)) {
                // 追い出しに失敗した場合はブラウザ枠を二重に予約しない（自動読取がまだ持っている）。
                throw IllegalStateException("CLASSに接続中です。少し待ってから更新してください。")
            }
            if (foregroundRequested || browserOwners > 0) {
                throw IllegalStateException("CLASSブラウザを閉じてから更新してください。")
            }
            if (mutable.value.running) return
            if (!preemptTimetableImport()) {
                throw IllegalStateException("時間割を取り込み中です。完了してから更新してください。")
            }
            if (foregroundRequested || browserOwners > 0) {
                throw IllegalStateException("CLASSブラウザを閉じてから更新してください。")
            }
            mutable.value = Status(running = true, message = "CLASSに接続中")
            try {
                ContextCompat.startForegroundService(context, Intent(context, ClassAttendanceTourService::class.java).setAction(ClassAttendanceTourService.START))
            } catch (_: RuntimeException) {
                mutable.value = Status(message = "更新を開始できません。アプリを表示して再試行してください。")
            }
        } finally {
            manualPreemptCount--
        }
    }

    /** 時間割の初回取り込み。mobile/schedule を追い出して試行する。 */
    suspend fun startInitialTimetableManual(): Boolean {
        try {
            manualPreemptCount++
            if (!preemptAutoReads(cancelMobile = true, cancelSchedule = true)) return false
            return beginInitialTimetable()
        } finally {
            manualPreemptCount--
        }
    }

    /** 変更通知を手動更新（mobile を追い出し、schedule 実行中ならそれを尊重）。 */
    suspend fun startScheduleNoticesManual(): Boolean {
        try {
            manualPreemptCount++
            if (!preemptAutoReads(cancelMobile = true, cancelSchedule = false)) return false
            // 要再ログインを解消した（ログイン成立後のセッション）とみなして再試行できるようにする。
            // beginScheduleNotices 側のスロットルが「要再ログイン中は間引く」ため、
            // 手動操作ではこの抑止を解いて開始を試みる必要がある。
            if (scheduleMutable.value.authRequired) {
                scheduleMutable.value = scheduleMutable.value.copy(authRequired = false)
            }
            return beginScheduleNotices(manual = true)
        } finally {
            manualPreemptCount--
        }
    }

    /** ホームの「再確認」。schedule を追い出して即実行する。 */
    suspend fun startMobileAttendanceManual(): Boolean {
        try {
            manualPreemptCount++
            if (!preemptAutoReads(cancelMobile = false, cancelSchedule = true)) return false
            return beginMobileAttendance()
        } finally {
            manualPreemptCount--
        }
    }
    /** Synchronously reserves the mobile-attendance slot, then asks the service to start. */
    fun tryStartMobileAttendance(): Boolean {
        // 手動操作の追い出し中は、空けた枠を自動読取に取り返させない。
        if (manualPreempting) return false
        return beginMobileAttendance()
    }
    private fun beginMobileAttendance(): Boolean {
        if (isBrowserBusy || foregroundRequested) return false
        mobileMutable.value = MobileStatus(running = true, message = "確認中…")
        return try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ClassAttendanceTourService::class.java).setAction("org.cabetus.classTour.MOBILE")
            )
            true
        } catch (_: RuntimeException) {
            mobileMutable.value = MobileStatus(
                message = "取得できません",
                failed = true,
                completedAt = System.currentTimeMillis(),
            )
            false
        }
    }
    internal fun publish(value: Status) { mutable.value = value }
    internal fun publishMobile(value: MobileStatus) { mobileMutable.value = value }
    /**
     * 変更通知一覧の自動読取を開始する。既存の出欠巡回・モバイル出席確認とは排他。
     * 前回の検証済み一覧は開始時・失敗時とも保持し、成功時だけ差し替える。
     */
    fun tryStartScheduleNotices(manual: Boolean = false): Boolean {
        // 自動読取だけを止める。手動（画面の更新操作）は追い出し後に自分で開始する。
        if (!manual && manualPreempting) return false
        return beginScheduleNotices(manual)
    }
    private fun beginScheduleNotices(manual: Boolean): Boolean {
        if (isBrowserBusy || foregroundRequested) return false
        val current = scheduleMutable.value
        val session = browserSession.value
        val now = SystemClock.elapsedRealtime()
        if (shouldThrottleScheduleNotices(
                manual = manual,
                authRequired = current.authRequired,
                lastAttemptElapsed = scheduleAttemptElapsed,
                lastAttemptSession = scheduleAttemptSession,
                currentSession = session,
                nowElapsed = now,
            )
        ) return false
        scheduleAttemptElapsed = now
        scheduleAttemptSession = session
        scheduleMutable.value = current.copy(running = true, failed = false, authRequired = false)
        return try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ClassAttendanceTourService::class.java).setAction(ClassAttendanceTourService.SCHEDULE)
            )
            true
        } catch (_: RuntimeException) {
            scheduleMutable.value = scheduleMutable.value.copy(running = false, failed = true)
            false
        }
    }
    internal fun publishSchedule(value: ScheduleStatus) { scheduleMutable.value = value }
    /**
     * 既存の時間割が空のときだけ開始する初回取り込み。
     *
     * 出欠巡回・モバイル出席確認・変更通知と同じブラウザ枠を同期的に予約し、
     * 既存モードと同時に実行しない。年度・学期は推定も変更もしない。
     * false はブラウザ枠が使用中の場合だけ。開始エラーは状態で通知する。
     */
    fun tryStartInitialTimetable(): Boolean {
        // 手動操作の追い出し中は、空けた枠を自動読取に取り返させない。
        if (manualPreempting) return false
        return beginInitialTimetable()
    }
    private fun beginInitialTimetable(): Boolean {
        if (isBrowserBusy || foregroundRequested) return false
        timetableMutable.value = timetableMutable.value.copy(
            running = true, failed = false, authRequired = false, message = "時間割を確認中",
        )
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ClassAttendanceTourService::class.java)
                    .setAction(ClassAttendanceTourService.TIMETABLE),
            )
        } catch (_: RuntimeException) {
            timetableMutable.value = timetableMutable.value.copy(
                running = false,
                failed = true,
                completedAt = System.currentTimeMillis(),
                message = "時間割を取り込めません。アプリを表示して再試行してください。",
            )
        }
        return true
    }
    internal fun publishTimetable(value: TimetableStatus) { timetableMutable.value = value }

    internal companion object {
        internal const val AUTO_SCHEDULE_INTERVAL_MS = 15 * 60_000L
        internal const val MANUAL_SCHEDULE_INTERVAL_MS = 5_000L

        /**
         * 変更通知の自動読取を間引くかどうか。
         * ブラウザセッションが進んだときにバックオフを解除するのは「要再ログイン」の抑止中だけ。
         * 関係ないブラウザの開閉や SSO の往復で 15 分の間隔が毎回リセットされないようにする。
         *
         * - 「要再ログイン」中は自動読取を本人の操作（手動更新・ログイン成立）まで待つ。
         *   - 時計の巻き戻し・初回は待たない。
         * - セッションが進んだ場合に通常の間隔を解除するのは、要再ログインの抑止中か
         *   手動操作のときだけ。関係ないブラウザの開閉では健康な 15 分の自動間隔を解除しない。
         */
        internal fun shouldThrottleScheduleNotices(
            manual: Boolean,
            authRequired: Boolean,
            lastAttemptElapsed: Long?,
            lastAttemptSession: Long?,
            currentSession: Long,
            nowElapsed: Long,
        ): Boolean {
            if (lastAttemptElapsed == null) return false
            // 経過時間が負になると間隔が永久に空かないため、巻き戻しでは待たない。
            if (nowElapsed < lastAttemptElapsed) return false
            val elapsed = nowElapsed - lastAttemptElapsed
            val sessionChanged = lastAttemptSession != currentSession
            // 「要再ログイン」中はログイン成立（ブラウザセッションの前進）まで自動読取を待つ。
            // 手動の更新操作は抑止より優先する（本人の操作なので待たせない）。
            if (!manual && authRequired && !sessionChanged) return true
            val interval = if (manual) MANUAL_SCHEDULE_INTERVAL_MS else AUTO_SCHEDULE_INTERVAL_MS
            // セッションが進んだ場合に通常の間隔を解除するのは、要再ログインの抑止中か
            // 手動操作のときだけ。関係ないブラウザの開閉（ログイン中の別画面など）で
            // 健康な自動間隔（15分）がリセットされると、変更通知が連続してWebView枠を占有する。
            // 解除するときも最低5秒は空け、連続したセッション更新で tight loop にならないようにする。
            val effectiveInterval = if (sessionChanged && (manual || authRequired)) {
                MANUAL_SCHEDULE_INTERVAL_MS
            } else {
                interval
            }
            return elapsed < effectiveInterval
        }
    }
}
