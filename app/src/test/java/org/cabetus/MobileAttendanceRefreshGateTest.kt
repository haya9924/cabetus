package org.cabetus

import org.cabetus.data.network.NetworkTransport
import org.cabetus.domain.ClassPhase
import org.cabetus.domain.ClassSlotState
import org.cabetus.domain.MobileAttendanceEvidence
import org.cabetus.domain.MobileAttendancePollingPolicy
import org.cabetus.domain.MobileAttendanceRefreshGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * モバイル出席の再取得スロットル判定のテスト。
 *
 * 同じキー（対象コマ+通信種別）では一定間隔を空ける。開始を記録していない
 * （busy などで実際には取得していない）場合は due のままにする。
 */
class MobileAttendanceRefreshGateTest {

    private val anyway = MobileAttendanceRefreshGate(intervalMs = 60_000L)

    @Test
    fun `初回は常に due`() {
        assertTrue(anyway.isDue(key = "slot-1:wifi", nowMs = 1_000L))
    }

    @Test
    fun `間隔直前は due ではない`() {
        anyway.markStarted(key = "slot-1:wifi", nowMs = 1_000L)
        assertFalse(anyway.isDue(key = "slot-1:wifi", nowMs = 1_000L + 59_999L))
    }

    @Test
    fun `間隔ちょうどで due`() {
        anyway.markStarted(key = "slot-1:wifi", nowMs = 1_000L)
        assertTrue(anyway.isDue(key = "slot-1:wifi", nowMs = 1_000L + 60_000L))
    }

    @Test
    fun `キーが変われば due`() {
        anyway.markStarted(key = "slot-1:wifi", nowMs = 1_000L)

        assertTrue(anyway.isDue(key = "slot-2:wifi", nowMs = 1_000L + 1L))
        assertTrue(anyway.isDue(key = "slot-1:mobile", nowMs = 1_000L + 1L))
        assertFalse(anyway.isDue(key = "slot-1:wifi", nowMs = 1_000L + 1L))
    }

    @Test
    fun `開始を記録していなければ busy 解除後も due のまま`() {
        anyway.markStarted(key = "slot-1:wifi", nowMs = 1_000L)
        // 開始したコマからは due ではない。
        assertFalse(anyway.isDue(key = "slot-1:wifi", nowMs = 1_000L + 1L))

        // 別キーで取得を試みたが busy で実際には開始していない（markStarted しない）。
        assertTrue(anyway.isDue(key = "slot-2:wifi", nowMs = 1_000L + 2L))
        assertTrue(anyway.isDue(key = "slot-2:wifi", nowMs = 1_000L + 3L))

        // 間隔内でも、直前の開始記録はキーが違うため影響しない。
        assertTrue(anyway.isDue(key = "slot-3:wifi", nowMs = 1_000L + 4L))
    }

    @Test
    fun `時計の巻き戻しは due`() {
        anyway.markStarted(key = "slot-1:wifi", nowMs = 10_000L)
        assertTrue(anyway.isDue(key = "slot-1:wifi", nowMs = 9_999L))
    }

    @Test
    fun `markCompletedは完了時刻を起点に間隔を延ばす`() {
        anyway.markStarted(key = "slot-1:wifi", nowMs = 1_000L)
        anyway.markCompleted(key = "slot-1:wifi", nowMs = 61_000L)

        // 開始（1_000）からではなく完了（61_000）を起点にする。
        assertFalse(anyway.isDue(key = "slot-1:wifi", nowMs = 61_000L + 59_999L))
        assertTrue(anyway.isDue(key = "slot-1:wifi", nowMs = 61_000L + 60_000L))
    }

    @Test
    fun `reset後は同じキーでも即時due`() {
        anyway.markStarted(key = "slot-1:wifi", nowMs = 1_000L)
        // 記録がある間は間隔内なので due ではない。
        assertFalse(anyway.isDue(key = "slot-1:wifi", nowMs = 1_001L))

        anyway.reset()

        // 認証回復後など「待ちたくない」局面なので、同じキーでも即時 due。
        assertTrue(anyway.isDue(key = "slot-1:wifi", nowMs = 1_001L))
    }

    @Test
    fun `実効間隔は呼び出しごとに指定できる`() {
        anyway.markStarted(key = "slot-1:wifi", nowMs = 1_000L)

        assertFalse(
            anyway.isDue(key = "slot-1:wifi", nowMs = 1_000L + 120_000L, effectiveIntervalMs = 180_000L),
        )
        assertTrue(
            anyway.isDue(key = "slot-1:wifi", nowMs = 1_000L + 180_000L, effectiveIntervalMs = 180_000L),
        )
    }

    @Test
    fun `実行時間が長いと完了基準では連続起動しない`() {
        anyway.markStarted(key = "slot-1:wifi", nowMs = 0L)
        // 開始起点：取得に 60 秒かかった場合、完了時点で既に間隔を過ぎている。
        assertTrue(anyway.isDue(key = "slot-1:wifi", nowMs = 60_000L))

        anyway.markCompleted(key = "slot-1:wifi", nowMs = 60_000L)
        // 完了起点：直後はまだ間隔内なので、ブラウザ枠を取り合わない。
        assertFalse(anyway.isDue(key = "slot-1:wifi", nowMs = 60_000L + 1L))
    }

    // --- 自動確認の間隔を決めるポリシー ---

    private val date = LocalDate.of(2026, 7, 6) // 月曜日

    private val now = LocalDateTime.of(2026, 7, 6, 13, 0)

    private fun slot(
        period: Int,
        start: LocalTime?,
        phase: ClassPhase,
        code: String = "C$period",
        end: LocalTime? = start?.plusMinutes(90),
    ) = ClassSlotState(
        period = period,
        courseCode = code,
        name = "科目$period",
        room = null,
        isOnline = false,
        start = start,
        end = end,
        phase = phase,
        remainingSeconds = if (phase == ClassPhase.ONGOING) 60L else null,
    )

    private fun intervalMs(slot: ClassSlotState, at: LocalDateTime, status: MobileAttendanceEvidence.Status) =
        MobileAttendancePollingPolicy.intervalMs(slot, at, status)

    @Test
    fun `受付開始前は短い間隔`() {
        val upcoming = slot(3, LocalTime.of(15, 0), ClassPhase.UPCOMING)
        assertEquals(
            180_000L,
            intervalMs(upcoming, now, MobileAttendanceEvidence.Status.NONE),
        )
        assertEquals(180_000L, MobileAttendancePollingPolicy.HOT_INTERVAL_MS)
    }

    @Test
    fun `授業開始から20分未満は3分ちょうど20分は5分`() {
        val ongoing = slot(3, LocalTime.of(13, 0), ClassPhase.ONGOING)
        assertEquals(1_200L, MobileAttendancePollingPolicy.HOT_WINDOW_SECONDS)

        assertEquals(
            180_000L,
            intervalMs(ongoing, LocalDateTime.of(2026, 7, 6, 13, 19, 59), MobileAttendanceEvidence.Status.NONE),
        )
        assertEquals(
            300_000L,
            intervalMs(ongoing, LocalDateTime.of(2026, 7, 6, 13, 20, 0), MobileAttendanceEvidence.Status.NONE),
        )
    }

    @Test
    fun `受付中は5分出席完了は10分`() {
        // コマの進行状態（UPCOMING/FINISHED）にかかわらず、読み取り結果を優先する。
        val upcoming = slot(3, LocalTime.of(15, 0), ClassPhase.UPCOMING)
        val finished = slot(1, LocalTime.of(9, 0), ClassPhase.FINISHED)

        assertEquals(300_000L, intervalMs(upcoming, now, MobileAttendanceEvidence.Status.PENDING))
        assertEquals(300_000L, intervalMs(finished, now, MobileAttendanceEvidence.Status.PENDING))
        assertEquals(600_000L, intervalMs(upcoming, now, MobileAttendanceEvidence.Status.CONFIRMED))
        assertEquals(600_000L, intervalMs(finished, now, MobileAttendanceEvidence.Status.CONFIRMED))
    }

    @Test
    fun `終了済みのコマは5分`() {
        val finished = slot(1, LocalTime.of(9, 0), ClassPhase.FINISHED)
        assertEquals(300_000L, intervalMs(finished, now, MobileAttendanceEvidence.Status.NONE))
    }

    @Test
    fun `時刻不明のONGOINGは3分`() {
        val unknownStart = slot(3, null, ClassPhase.ONGOING)
        assertEquals(180_000L, intervalMs(unknownStart, now, MobileAttendanceEvidence.Status.NONE))
    }

    @Test
    fun `autoRefreshKeyは同一コマ同一回線で安定しphase変化で変わる`() {
        val upcoming = slot(3, LocalTime.of(15, 0), ClassPhase.UPCOMING)
        val ongoing = slot(3, LocalTime.of(15, 0), ClassPhase.ONGOING)

        val wifiUpcoming = MobileAttendancePollingPolicy.autoRefreshKey(date, upcoming, NetworkTransport.WIFI)
        assertEquals(
            wifiUpcoming,
            MobileAttendancePollingPolicy.autoRefreshKey(date, upcoming, NetworkTransport.WIFI),
        )

        // UPCOMING -> ONGOING はキー変更として扱い、授業開始の瞬間に 1 回だけ即時確認する。
        assertNotEquals(
            wifiUpcoming,
            MobileAttendancePollingPolicy.autoRefreshKey(date, ongoing, NetworkTransport.WIFI),
        )
        // 回線が変われば別人のキャッシュなので別キー。
        assertNotEquals(
            wifiUpcoming,
            MobileAttendancePollingPolicy.autoRefreshKey(date, upcoming, NetworkTransport.CELLULAR),
        )

        // コマが無いときも同じ日・同じ回線なら同一の非空キーになる。
        val noSlot = MobileAttendancePollingPolicy.autoRefreshKey(date, null, NetworkTransport.WIFI)
        assertEquals("2026-07-06:0:-:-:WIFI", noSlot)
        assertEquals(noSlot, MobileAttendancePollingPolicy.autoRefreshKey(date, null, NetworkTransport.WIFI))
    }
}
