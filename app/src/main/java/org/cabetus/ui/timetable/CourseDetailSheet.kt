package org.cabetus.ui.timetable

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.cabetus.domain.AttendanceGoal
import org.cabetus.domain.AttendanceSource
import org.cabetus.domain.AttendanceStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DATE_FMT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("M/d（E）", Locale.JAPANESE).withZone(ZoneId.of("Asia/Tokyo"))

/**
 * 科目詳細のボトムシート。
 *
 * 概要（出席率・CLASS/LETUS・掲示）と設定（教員・教室・出席目標・シラバス）の 2 面構成は
 * 従来どおり。面は surfaceContainerLow のグルーピングで階層をつけ、主操作は
 * 塗り（CLASS）／アウトライン（LETUS）／テキスト（修正）の 3 段階に整理する。
 */
@Composable
fun CourseDetailSheet(
    detail: CourseDetail?,
    onOpenSyllabus: (String) -> Unit,
    onOpenLetus: (String) -> Unit,
    loadRows: suspend (String) -> List<AttendanceRowUi>,
    setStatus: suspend (String, Long, Int, AttendanceStatus?) -> Unit,
    onChanged: () -> Unit,
    confirmationRevision: List<org.cabetus.data.local.MobileAttendanceConfirmationEntity>,
    attendanceRatePercent: Int?,
    attendanceGoal: AttendanceGoal?,
    scheduleNotices: @Composable () -> Unit,
    goalSettings: @Composable () -> Unit,
    onOpenClass: (() -> Unit)? = null,
) {
    var showSettings by remember { mutableStateOf(false) }
    var showAttendanceDialog by remember { mutableStateOf(false) }
    val overviewScroll = rememberScrollState()
    val settingsScroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(if (showSettings) settingsScroll else overviewScroll)
            .padding(horizontal = 20.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (detail == null) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Column
        }

        if (!showSettings) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CourseAvatar(name = detail.name)
                Column(Modifier.weight(1f)) {
                    Text(
                        detail.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        buildString {
                            append(if (detail.isOnline) "オンライン" else detail.room ?: "教室未設定")
                            if (detail.instructor.isNotBlank()) append("　·　").append(detail.instructor)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { showSettings = true }) {
                    Icon(Icons.Filled.Settings, contentDescription = "授業の設定")
                }
            }

            SectionGroup {
                AttendanceRateBar(
                    ratePercent = attendanceRatePercent,
                    goal = attendanceGoal,
                )
            }

            val letusUrl = detail.letusCourseUrl
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onOpenClass?.invoke() },
                    enabled = onOpenClass != null,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text("CLASS", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { letusUrl?.let(onOpenLetus) },
                    enabled = letusUrl != null,
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        if (letusUrl != null) "この授業のLETUS" else "LETUS未特定",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            SectionGroup {
                scheduleNotices()
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(onClick = { showSettings = false }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "授業詳細に戻る")
                }
                Column(Modifier.weight(1f)) {
                    Text("授業の設定", style = MaterialTheme.typography.titleLarge)
                    Text(
                        detail.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            SectionGroup {
                SectionLabel("基本情報")
                if (detail.instructor.isNotBlank()) {
                    InfoRow("教員", detail.instructor)
                }
                InfoRow("通常の教室", if (detail.isOnline) "オンライン（遠隔）" else (detail.room ?: "—"))
                detail.credits?.let { InfoRow("単位", "${it}単位") }
                InfoRow("科目コード", detail.code)
            }

            SectionGroup {
                SectionLabel("出席（アプリ集計）")
                val attendance = buildString {
                    append("${detail.presentCount} / ${detail.heldCount} 回")
                    detail.effectiveRatePercent?.let { append("（$it%）") }
                }
                InfoRow("出席", attendance)
                if (detail.hasAdjustments) {
                    Text(
                        "手動修正を反映済み",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = { showAttendanceDialog = true },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Icon(Icons.Filled.EditCalendar, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(
                        "出席の詳細・修正",
                        modifier = Modifier.padding(start = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            SectionGroup {
                SectionLabel("出席目標")
                goalSettings()
            }

            SectionGroup {
                SectionLabel("シラバス")
                val hasYear = detail.academicYear > 0
                OutlinedButton(
                    onClick = { onOpenSyllabus(detail.code) },
                    enabled = hasYear,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        "シラバスを開く",
                        modifier = Modifier.padding(start = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (!hasYear) {
                    Text(
                        "シラバスを開くには設定画面で年度を設定してください。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (showAttendanceDialog) {
            AttendanceDetailDialog(
                detail = detail,
                loadRows = loadRows,
                setStatus = setStatus,
                onChanged = onChanged,
                onDismiss = { showAttendanceDialog = false },
                confirmationRevision = confirmationRevision,
            )
        }
    }
}

/** 見出し文字の最初の 1 文字を丸角バッジに載せる。 */
@Composable
private fun CourseAvatar(name: String) {
    Surface(
        modifier = Modifier.size(44.dp),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                name.trim().take(1).ifBlank { "?" },
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

/** シート内のグルーピング面。枠線ではなくトーン差でまとめる。 */
@Composable
private fun SectionGroup(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AttendanceDetailDialog(
    detail: CourseDetail,
    loadRows: suspend (String) -> List<AttendanceRowUi>,
    setStatus: suspend (String, Long, Int, AttendanceStatus?) -> Unit,
    onChanged: () -> Unit,
    onDismiss: () -> Unit,
    confirmationRevision: List<org.cabetus.data.local.MobileAttendanceConfirmationEntity>,
) {
    val code = detail.code
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<AttendanceRowUi>?>(null) }
    var reloadTrigger by remember { mutableIntStateOf(0) }
    var loadedAt by remember { mutableStateOf<Long?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }

    androidx.compose.runtime.LaunchedEffect(code, reloadTrigger, confirmationRevision) {
        try {
            rows = loadRows(code)
            loadedAt = System.currentTimeMillis()
            loadError = null
        } catch (_: Exception) {
            loadError = "記録の再読込に失敗しました。"
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("出席状況", modifier = Modifier.weight(1f))
                    TextButton(onClick = { reloadTrigger++; onChanged() }) { Text("更新") }
                }
                loadedAt?.let { time ->
                    val label = java.time.format.DateTimeFormatter.ofPattern("M/d HH:mm:ss")
                        .withZone(ZoneId.of("Asia/Tokyo")).format(Instant.ofEpochMilli(time))
                    Text("アプリ内記録の読込：$label", style = MaterialTheme.typography.labelSmall)
                }
                if (detail.hasAdjustments) {
                    Text("手動修正が反映されています", style = MaterialTheme.typography.labelSmall)
                }
                detail.officialRatePercent?.let {
                    Text("CLASS の記録上の出席率: $it%", style = MaterialTheme.typography.labelSmall)
                }
                Text("CLASSからの取得ではありません（プレビューのみ）", style = MaterialTheme.typography.labelSmall)
                loadError?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        text = {
            val current = rows
            when {
                current == null -> {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                current.isEmpty() -> {
                    Text(
                        "記録がありません。授業開始通知の「出席にカウント」で記録できます。CLASSブラウザの出欠詳細は現在プレビューのみです。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    LazyColumn(Modifier.heightIn(max = 420.dp)) {
                        items(current, key = { "${it.date}-${it.period}" }) { row ->
                            AttendanceRow(
                                row = row,
                                onSelect = { newStatus ->
                                    scope.launch {
                                        setStatus(code, row.date, row.period, newStatus)
                                        reloadTrigger++
                                        onChanged()
                                    }
                                },
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("閉じる") }
        },
    )
}

@Composable
private fun AttendanceRow(
    row: AttendanceRowUi,
    onSelect: (AttendanceStatus?) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = row.source != AttendanceSource.MOBILE_REGISTRATION) { menuOpen = true }
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                val head = buildString {
                    row.sessionNo?.let { append("第${it}回  ") }
                    append(DATE_FMT.format(Instant.ofEpochMilli(row.date)))
                    append("  ${row.period}限")
                }
                Text(head, style = MaterialTheme.typography.bodyMedium)
                sourceNote(row.source)?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                row.status.label,
                color = statusColor(row.status),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            listOf(
                AttendanceStatus.PRESENT,
                AttendanceStatus.LATE,
                AttendanceStatus.ABSENT,
                AttendanceStatus.HOLIDAY,
            ).forEach { status ->
                DropdownMenuItem(
                    text = { Text(status.label, color = statusColor(status)) },
                    onClick = {
                        menuOpen = false
                        onSelect(status)
                    },
                )
            }
            // 手動修正を解除して元（PDF/アプリ記録）に戻す
            if (row.source == AttendanceSource.MANUAL) {
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("修正を取り消す") },
                    onClick = {
                        menuOpen = false
                        onSelect(null)
                    },
                )
            }
        }
    }
}

private fun sourceNote(source: AttendanceSource): String? = when (source) {
    AttendanceSource.MOBILE_REGISTRATION -> "出席登録画面で確認（最優先・手動変更不可）"
    AttendanceSource.MANUAL -> "手動修正"
    AttendanceSource.LOCAL -> "アプリ記録"
    AttendanceSource.PDF -> "過去の取込記録"
    AttendanceSource.CLASS -> "CLASS取得記録"
    AttendanceSource.NONE -> null
}

@Composable
private fun statusColor(status: AttendanceStatus): Color = when (status) {
    AttendanceStatus.PRESENT -> MaterialTheme.colorScheme.primary
    AttendanceStatus.LATE -> MaterialTheme.colorScheme.tertiary
    AttendanceStatus.ABSENT -> MaterialTheme.colorScheme.error
    AttendanceStatus.HOLIDAY -> MaterialTheme.colorScheme.secondary
    AttendanceStatus.UNRECORDED -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            modifier = Modifier.weight(0.42f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            value,
            modifier = Modifier.weight(0.58f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
