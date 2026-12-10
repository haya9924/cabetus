package org.cabetus.ui.home

import org.cabetus.domain.ClassTimelineResolver
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * ホームの「次のコマ」表示に使う文言の組み立て。
 *
 * 以前は「次 3限 科目名（教室）」のように時限・科目・教室を 1 行に連結し、
 * さらに時刻と「開始まで」を同じ行に詰めていたため、長い科目名や教室名で
 * 何が表示されているのか読み取れなかった。表示は行ごとに分ける前提にして、
 * ここでは 1 行分の短い文言だけを純粋に組み立てる（Compose に依存しない）。
 *
 * 空欄・未設定の項目は推測せず、その行自体を出さない（null を返す）。
 */
internal object NextClassDisplayFormatter {

    /** 時限バッジ。「次・3限」のように時限だけを短く示す。 */
    fun periodBadgeLabel(period: Int): String = "次・${period}限"

    /**
     * 教室と担当教員の行。オンラインのコマは教室名の代わりに「オンライン」。
     * どちらも無ければ null（行を出さない）。
     */
    fun roomAndInstructorLabel(room: String?, isOnline: Boolean, instructor: String): String? {
        val roomPart = when {
            isOnline -> ONLINE_LABEL
            else -> room?.trim()?.takeIf { it.isNotBlank() }
        }
        val instructorPart = instructor.trim().takeIf { it.isNotBlank() }
        return listOfNotNull(roomPart, instructorPart).joinToString("・").takeIf { it.isNotBlank() }
    }

    /** 時限の開始〜終了。終了時刻が分からなければ開始時刻だけを示す。 */
    fun timeWindowLabel(start: LocalTime?, end: LocalTime?): String? {
        if (start == null) return null
        return if (end != null) {
            "%02d:%02d〜%02d:%02d".format(start.hour, start.minute, end.hour, end.minute)
        } else {
            "%02d:%02d〜".format(start.hour, start.minute)
        }
    }

    /**
     * 開始までの残り時間。開始時刻か現在時刻が不明なら出さない。
     * 開始時刻ちょうど（または過ぎている）ときは残り秒数を出さず、近接だけを示す。
     */
    fun countdownLabel(start: LocalTime?, now: LocalDateTime?): String? {
        if (start == null || now == null) return null
        val seconds = ClassTimelineResolver.secondsUntil(start, now.toLocalTime())
        return if (seconds <= 0L) {
            "まもなく開始"
        } else {
            "開始まで " + ClassTimelineResolver.formatDuration(seconds)
        }
    }

    private const val ONLINE_LABEL = "オンライン"
}
