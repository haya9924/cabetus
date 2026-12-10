package org.cabetus

import org.cabetus.ui.browser.ClassAttendanceBackgroundController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CLASS の「授業変更」掲示（変更通知）の自動読取を間引く判定のテスト。
 *
 * この判定は 15 分の自動読取バックオフが、無関係なブラウザセッションの前進
 * （ブラウザの開閉・SSO の往復など）で毎回リセットされるのを防ぐためのもの。
 * リセットされると変更通知の取得が連続して走り、モバイル出席の自動確認と
 * 取り合う共有 WebView の枠を占有してしまう。
 *
 * 現在の実装は次のとおり。
 * - 記録が無い初回、時計の巻き戻しは待たない。
 * - 「要再ログイン」中は自動読取がセッションが変わらない限り待つ（本人の操作まで待機）。
 *   手動の更新操作は抑止中でも待たせない。
 * - セッションが変わった場合に通常の間隔（自動15分）を解除するのは「要再ログイン」の
 *   抑止中か手動操作のときだけ。関係ないブラウザの開閉では健康な 15 分間隔を解除しない。
 */
class ScheduleNoticeBackoffPolicyTest {

    private val autoIntervalMs = ClassAttendanceBackgroundController.AUTO_SCHEDULE_INTERVAL_MS
    private val manualIntervalMs = ClassAttendanceBackgroundController.MANUAL_SCHEDULE_INTERVAL_MS

    private fun shouldThrottle(
        manual: Boolean = false,
        authRequired: Boolean = false,
        lastAttemptElapsed: Long?,
        lastAttemptSession: Long? = 1L,
        currentSession: Long = 1L,
        nowElapsed: Long,
    ): Boolean = ClassAttendanceBackgroundController.shouldThrottleScheduleNotices(
        manual = manual,
        authRequired = authRequired,
        lastAttemptElapsed = lastAttemptElapsed,
        lastAttemptSession = lastAttemptSession,
        currentSession = currentSession,
        nowElapsed = nowElapsed,
    )

    @Test
    fun `初回は間引かない`() {
        assertEquals("前提: 自動の間隔は15分", 15 * 60_000L, autoIntervalMs)
        assertFalse(
            "前回の記録が無い初回は待たずに取得する",
            shouldThrottle(
                lastAttemptElapsed = null,
                lastAttemptSession = null,
                currentSession = 1L,
                nowElapsed = 0L,
            ),
        )
    }

    @Test
    fun `通常の15分間隔は維持される`() {
        val lastAttempt = 1_000L

        assertTrue(
            "14分59秒ではまだ待つ",
            shouldThrottle(
                manual = false,
                authRequired = false,
                lastAttemptElapsed = lastAttempt,
                lastAttemptSession = 7L,
                currentSession = 7L,
                nowElapsed = lastAttempt + 14 * 60_000L + 59_000L,
            ),
        )
        assertFalse(
            "15分ちょうどで取得する",
            shouldThrottle(
                manual = false,
                authRequired = false,
                lastAttemptElapsed = lastAttempt,
                lastAttemptSession = 7L,
                currentSession = 7L,
                nowElapsed = lastAttempt + autoIntervalMs,
            ),
        )
    }

    @Test
    fun `手動は5秒の下限だけ`() {
        assertEquals("前提: 手動の下限は5秒", 5_000L, manualIntervalMs)
        val lastAttempt = 1_000L

        assertTrue(
            "4,999ms ではまだ待つ",
            shouldThrottle(
                manual = true,
                authRequired = false,
                lastAttemptElapsed = lastAttempt,
                lastAttemptSession = 3L,
                currentSession = 3L,
                nowElapsed = lastAttempt + 4_999L,
            ),
        )
        assertFalse(
            "5,000ms ちょうどで取得する",
            shouldThrottle(
                manual = true,
                authRequired = false,
                lastAttemptElapsed = lastAttempt,
                lastAttemptSession = 3L,
                currentSession = 3L,
                nowElapsed = lastAttempt + manualIntervalMs,
            ),
        )
    }

    @Test
    fun `ブラウザセッションが進んでも要再ログインでなければ15分の間隔は解除されない`() {
        val lastAttempt = 1_000L

        assertTrue(
            "関係ないブラウザの開閉では15分を待たなければならない（セッション前進でも解除しない）",
            shouldThrottle(
                manual = false,
                authRequired = false,
                lastAttemptElapsed = lastAttempt,
                lastAttemptSession = 1L,
                currentSession = 2L,
                nowElapsed = lastAttempt + 5_001L,
            ),
        )
        assertFalse(
            "15分ちょうどで取得する",
            shouldThrottle(
                manual = false,
                authRequired = false,
                lastAttemptElapsed = lastAttempt,
                lastAttemptSession = 1L,
                currentSession = 2L,
                nowElapsed = lastAttempt + autoIntervalMs,
            ),
        )
    }

    @Test
    fun `要再ログイン中でも手動操作は間引かない`() {
        val lastAttempt = 1_000L

        assertFalse(
            "利用者の明示操作は『要再ログイン』の抑止より優先する（セッションが変わらなくても取得する）",
            shouldThrottle(
                manual = true,
                authRequired = true,
                lastAttemptElapsed = lastAttempt,
                lastAttemptSession = 5L,
                currentSession = 5L,
                nowElapsed = lastAttempt + 6_000L,
            ),
        )
    }

    @Test
    fun `要再ログイン中はセッションが変わらない限り待つ`() {
        val lastAttempt = 1_000L

        assertTrue(
            "3時間経っても、セッションが変わらなければ待つ",
            shouldThrottle(
                manual = false,
                authRequired = true,
                lastAttemptElapsed = lastAttempt,
                lastAttemptSession = 5L,
                currentSession = 5L,
                nowElapsed = lastAttempt + 3L * 60L * 60_000L,
            ),
        )
    }

    @Test
    fun `要再ログイン中でもセッションが進めば5秒後に一度だけ再試行できる`() {
        val lastAttempt = 1_000L

        assertFalse(
            "ログイン成立（セッション前進）で抑止を解き、通常の間隔は解除する",
            shouldThrottle(
                manual = false,
                authRequired = true,
                lastAttemptElapsed = lastAttempt,
                lastAttemptSession = 1L,
                currentSession = 2L,
                nowElapsed = lastAttempt + 5_001L,
            ),
        )
        assertTrue(
            "ログイン処理直後の連打を避けるため、5秒の下限は残す",
            shouldThrottle(
                manual = false,
                authRequired = true,
                lastAttemptElapsed = lastAttempt,
                lastAttemptSession = 1L,
                currentSession = 2L,
                nowElapsed = lastAttempt,
            ),
        )
    }

    @Test
    fun `時計の巻き戻しは待たない`() {
        val lastAttempt = 10_000L

        assertFalse(
            "経過が負になると間隔が永久に空かないため、巻き戻しでは待たない",
            shouldThrottle(
                manual = false,
                authRequired = false,
                lastAttemptElapsed = lastAttempt,
                lastAttemptSession = 1L,
                currentSession = 1L,
                nowElapsed = lastAttempt - 1L,
            ),
        )
    }
}
