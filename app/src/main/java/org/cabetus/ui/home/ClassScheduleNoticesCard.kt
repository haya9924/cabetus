package org.cabetus.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.cabetus.ui.browser.ClassAttendanceBackgroundController.ScheduleStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val noticeTimeFormat = DateTimeFormatter.ofPattern("M/d HH:mm").withZone(ZoneId.of("Asia/Tokyo"))

/**
 * キャンパス情報グループ内の「授業変更のお知らせ」行。
 *
 * 親が surfaceContainerLow の面を用意するため、ここではカードを作らず
 * 行（タイトル・状況・掲示一覧・CLASSへの導線）だけを描く。
 */
@Composable
internal fun ClassScheduleNoticesCard(status: ScheduleStatus, openClass: () -> Unit) {
    val snapshot = status.snapshot
    val subtitle = when {
        status.running -> "休講・実施場所変更の掲示を取得中…"
        status.authRequired -> "CLASSでログインしてください。"
        status.failed -> "最新の掲示を確認できませんでした。"
        snapshot == null -> "CLASSの掲示を未確認です。"
        snapshot.titles.isEmpty() -> "新しいお知らせはありません"
        else -> "${snapshot.titles.size}件の掲示"
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                Icons.Filled.EventNote,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    "授業変更のお知らせ",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(
                onClick = openClass,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text("確認", maxLines = 1, softWrap = false)
            }
        }
        if (snapshot != null && (snapshot.titles.isNotEmpty() || status.refreshedAt != null)) {
            Column(
                Modifier.fillMaxWidth().padding(start = 44.dp, end = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                snapshot.titles.take(5).forEach {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (snapshot.hasMore || snapshot.titles.size > 5) {
                    Text(
                        "この行には一覧の一部のみ表示しています。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                status.refreshedAt?.let {
                    Text(
                        "取得時点: ${noticeTimeFormat.format(Instant.ofEpochMilli(it))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
