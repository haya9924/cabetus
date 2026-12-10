package org.cabetus

import org.cabetus.ui.home.NextClassDisplayFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * ホーム「次のコマ」表示の文言テスト。
 *
 * [NextClassDisplayFormatter] は時限バッジ・教室と担当教員・時間帯・開始までの
 * 4 行を、それぞれ短い 1 行分の文言として組み立てる。ここで守るのは
 * 「長い科目名や教室名が入っても行が崩れない」「区切りは中黒（・）1 種類」
 * 「空欄・未設定の項目は推測せず行ごと出さない（null）」の 3 点で、
 * 教室と教員を詰め込んで読み取れなくなっていた以前の表示への逆戻りを防ぐ。
 */
class HomeNextClassFormattingTest {

    @Test
    fun `時限バッジは次と時限だけ`() {
        assertEquals("次・3限", NextClassDisplayFormatter.periodBadgeLabel(3))
        assertEquals("次・1限", NextClassDisplayFormatter.periodBadgeLabel(1))
    }

    @Test
    fun `教室と担当教員は中黒で1行にまとまる`() {
        assertEquals(
            "A101・山田 太郎",
            NextClassDisplayFormatter.roomAndInstructorLabel("A101", false, "山田 太郎"),
        )
    }

    @Test
    fun `オンラインは教室名の代わりにオンラインと出す`() {
        assertEquals(
            "オンライン・山田 太郎",
            NextClassDisplayFormatter.roomAndInstructorLabel(null, isOnline = true, instructor = "山田 太郎"),
        )
        // オンラインのコマは教室名より「オンライン」を優先する。
        assertEquals(
            "オンライン",
            NextClassDisplayFormatter.roomAndInstructorLabel("A101", isOnline = true, instructor = ""),
        )
        assertEquals(
            "オンライン",
            NextClassDisplayFormatter.roomAndInstructorLabel("   ", isOnline = true, instructor = "   "),
        )
    }

    @Test
    fun `教室だけでも教員だけでも行を出す`() {
        assertEquals("A101", NextClassDisplayFormatter.roomAndInstructorLabel("A101", false, ""))
        assertEquals("山田 太郎", NextClassDisplayFormatter.roomAndInstructorLabel(null, false, "山田 太郎"))
        assertEquals("山田 太郎", NextClassDisplayFormatter.roomAndInstructorLabel("   ", false, "山田 太郎"))
    }

    @Test
    fun `教室も教員も無ければ行を出さない`() {
        assertNull(NextClassDisplayFormatter.roomAndInstructorLabel(null, false, ""))
        assertNull(NextClassDisplayFormatter.roomAndInstructorLabel("", false, ""))
        assertNull(NextClassDisplayFormatter.roomAndInstructorLabel("   ", false, "   "))
    }

    @Test
    fun `前後の空白はトリムされる`() {
        assertEquals(
            "A101・山田 太郎",
            NextClassDisplayFormatter.roomAndInstructorLabel("  A101  ", false, "  山田 太郎  "),
        )
    }

    @Test
    fun `時間帯は開始と終了をつなぐ`() {
        assertEquals(
            "13:00〜14:30",
            NextClassDisplayFormatter.timeWindowLabel(LocalTime.of(13, 0), LocalTime.of(14, 30)),
        )
    }

    @Test
    fun `終了時刻が無ければ開始時刻だけを示す`() {
        assertEquals("13:00〜", NextClassDisplayFormatter.timeWindowLabel(LocalTime.of(13, 0), null))
    }

    @Test
    fun `開始時刻が無ければ時間帯の行を出さない`() {
        assertNull(NextClassDisplayFormatter.timeWindowLabel(null, LocalTime.of(14, 30)))
        assertNull(NextClassDisplayFormatter.timeWindowLabel(null, null))
    }

    @Test
    fun `開始までは分と秒で示す`() {
        val now = LocalDateTime.of(2026, 7, 6, 12, 47, 26) // 13:00 まで 754 秒
        assertEquals(
            "開始まで 12分34秒",
            NextClassDisplayFormatter.countdownLabel(LocalTime.of(13, 0), now),
        )
    }

    @Test
    fun `開始時刻ちょうど以降はまもなく開始`() {
        assertEquals(
            "まもなく開始",
            NextClassDisplayFormatter.countdownLabel(
                LocalTime.of(13, 0),
                LocalDateTime.of(2026, 7, 6, 13, 0, 0),
            ),
        )
        assertEquals(
            "まもなく開始",
            NextClassDisplayFormatter.countdownLabel(
                LocalTime.of(13, 0),
                LocalDateTime.of(2026, 7, 6, 13, 0, 1),
            ),
        )
    }

    @Test
    fun `開始時刻か現在時刻が無ければ残り時間の行を出さない`() {
        assertNull(NextClassDisplayFormatter.countdownLabel(null, LocalDateTime.of(2026, 7, 6, 12, 47, 26)))
        assertNull(NextClassDisplayFormatter.countdownLabel(LocalTime.of(13, 0), null))
    }

    @Test
    fun `長い教員名でも区切りは中黒の1行にまとまる`() {
        val label = NextClassDisplayFormatter.roomAndInstructorLabel(
            "E501",
            isOnline = false,
            instructor = "山田 太郎（非常勤）",
        )
        assertEquals("E501・山田 太郎（非常勤）", label)
        assertFalse("改行を挟まない", label!!.contains("\n"))
        assertEquals("区切りの「・」は 1 個だけ", 1, label.count { it == '・' })
    }
}
