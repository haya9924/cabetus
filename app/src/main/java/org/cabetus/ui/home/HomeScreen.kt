package org.cabetus.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.cabetus.data.local.AssignmentEntity
import org.cabetus.data.local.MoodleCourseEntity
import org.cabetus.data.network.NetworkStatus
import org.cabetus.data.network.NetworkStatusFormatter
import org.cabetus.domain.AttendanceRiskRow
import org.cabetus.domain.ClassPhase
import org.cabetus.domain.ClassSlotState
import org.cabetus.domain.ClassTimelineResolver
import org.cabetus.domain.LetusClassLinkResolver
import org.cabetus.domain.MobileAttendanceEvidence
import org.cabetus.domain.attendanceRiskSummary
import org.cabetus.notification.NotificationHelper
import org.cabetus.ui.browser.BrowserIntents
import org.cabetus.ui.browser.BrowserUrlPolicy
import org.cabetus.ui.browser.ClassAttendanceBackgroundController
import org.cabetus.ui.theme.CabetusTheme
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val HOME_ZONE: ZoneId = ZoneId.of("Asia/Tokyo")
private val DUE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 見出し右の件数ラベル。一覧は先頭 10 件だけなので、
 * 全件数と表示件数が違うときはその旨を短く添える。
 */
private fun pendingCountLabel(pendingCount: Int, shown: Int): String =
    if (pendingCount > shown) "${pendingCount}件（先頭${shown}件）" else "${pendingCount}件"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenSettings: () -> Unit,
    onOpenAssignments: () -> Unit,
    onOpenNotifications: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val classState by viewModel.classState.collectAsStateWithLifecycle()
    val attendancePanel by viewModel.attendancePanel.collectAsStateWithLifecycle()
    val campusLabel by viewModel.campusNetworkLabel.collectAsStateWithLifecycle()
    val letusCourses by viewModel.letusCourses.collectAsStateWithLifecycle()
    val network by viewModel.networkStatus.collectAsStateWithLifecycle()
    val weather by viewModel.weather.collectAsStateWithLifecycle()
    val aiState by viewModel.aiState.collectAsStateWithLifecycle()
    val unreadCount by viewModel.unreadCount.collectAsStateWithLifecycle()
    val attendanceRisks by viewModel.attendanceRisks.collectAsStateWithLifecycle()
    val mobileStatus by viewModel.mobileStatus.collectAsStateWithLifecycle()
    val scheduleStatus by viewModel.scheduleStatus.collectAsStateWithLifecycle()
    val canRefreshMobile by viewModel.canRefreshMobile.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    fun openBrowser(url: String) {
        scope.launch {
            if (!viewModel.openForegroundBrowser { BrowserIntents.open(context, url) }) {
                android.widget.Toast.makeText(context, "ブラウザを開けませんでした。少し待って再試行してください。", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    // 対応付けの保存先が実施中のコマの変化でぶれないよう、科目コード・名称・年度・
    // 現在のリンクをピッカーを開いた時点でまとめて捕捉する。
    var letusPickerTarget by remember { mutableStateOf<LetusPickerTarget?>(null) }
    var letusPickerSaving by remember { mutableStateOf(false) }
    var letusPickerError by remember { mutableStateOf<String?>(null) }

    // ホームが見えている間だけ自動の出席確認を許可する。
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.setHomeVisible(true)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> viewModel.setHomeVisible(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        // 既に RESUMED の状態で戻ってきた場合、ON_RESUME が来ないので即時に同期する。
        viewModel.setHomeVisible(
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
        )
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setHomeVisible(false)
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("ホーム")
                    Text(
                        if (state.dateLabel.isBlank()) "今日のキャンパス"
                        else "${state.dateLabel} · 今日のキャンパス",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            actions = {
                IconButton(onClick = onOpenNotifications) {
                    BadgedBox(badge = {
                        if (unreadCount > 0) {
                            Badge(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ) { Text(if (unreadCount > 99) "99+" else "$unreadCount") }
                        }
                    }) {
                        Icon(Icons.Filled.Notifications, contentDescription = "通知履歴")
                    }
                }
            },
        )
    }) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp),
        ) {
            item { WeatherCard(weather) { viewModel.refreshWeather() } }

            item {
                SectionHeader(title = "今日の授業", trailing = "いまの予定")
                ClassCard(
                    state = classState,
                    attendancePanel = attendancePanel,
                    mobile = mobileStatus,
                    scheduleRunning = scheduleStatus.running,
                    canRefreshMobile = canRefreshMobile,
                    onRefreshMobile = { viewModel.refreshMobileAttendance() },
                    campusLabel = campusLabel,
                    network = network,
                    onOpenClass = { openBrowser(BrowserUrlPolicy.CLASS_URL) },
                    onOpenLetus = ::openBrowser,
                    onRefreshNetwork = { viewModel.refreshNetworkStatus() },
                    onConfigureLetus = {
                        classState.timeline.current?.let { current ->
                            letusPickerError = null
                            letusPickerSaving = false
                            letusPickerTarget = LetusPickerTarget(
                                courseCode = current.courseCode,
                                courseName = current.name,
                                academicYear = classState.academicYear,
                                currentUrl = (classState.letusLink as? LetusClassLinkResolver.Result.Course)?.url,
                            )
                        }
                    },
                )
            }

            item {
                SectionHeader(
                    title = "残っている課題",
                    trailing = pendingCountLabel(state.pendingCount, state.pending.size),
                    trailingAction = {
                        TextButton(
                            onClick = onOpenAssignments,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) { Text("すべて見る ›", maxLines = 1, softWrap = false) }
                    },
                )
                PendingAssignmentsGroup(
                    pending = state.pending,
                    pendingCount = state.pendingCount,
                    onOpenAssignments = onOpenAssignments,
                    onOpenAssignment = { a ->
                        if (a.url.isNotBlank()) {
                            openBrowser(a.url)
                        }
                    },
                )
            }

            if (attendanceRisks.isNotEmpty()) {
                item {
                    SectionHeader(title = "出席目標", trailing = "注意のある科目")
                    AttendanceRiskCard(attendanceRisks)
                }
            }

            item {
                SectionHeader(title = "キャンパスの情報", trailing = "必要なときに確認")
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        ClassScheduleNoticesCard(scheduleStatus) { openBrowser(BrowserUrlPolicy.CLASS_URL) }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        AiCard(
                            aiState = aiState,
                            configured = state.aiConfigured,
                            onGenerate = { viewModel.generateSummary() },
                            onOpenSettings = onOpenSettings,
                        )
                    }
                }
            }
        }
    }

    val pickerTarget = letusPickerTarget
    if (pickerTarget != null) {
        LetusCoursePickerDialog(
            courseCode = pickerTarget.courseCode,
            courseName = pickerTarget.courseName,
            courses = letusCourses,
            currentUrl = pickerTarget.currentUrl,
            saving = letusPickerSaving,
            error = letusPickerError,
            onDismiss = {
                if (!letusPickerSaving) {
                    letusPickerTarget = null
                    letusPickerError = null
                }
            },
            onOpenLetusLogin = { openBrowser(BrowserUrlPolicy.LETUS_URL) },
            onConfirm = { url ->
                // 保存には現在のコマではなく、ピッカーを開いたときの科目コード・年度を使う。
                scope.launch {
                    letusPickerSaving = true
                    letusPickerError = null
                    val result = runCatching {
                        viewModel.setCurrentClassLetusCourse(
                            pickerTarget.academicYear,
                            pickerTarget.courseCode,
                            url,
                        )
                    }
                    letusPickerSaving = false
                    if (result.isSuccess) {
                        letusPickerTarget = null
                    } else {
                        letusPickerError = result.exceptionOrNull()?.message
                            ?: "LETUSの対応付けを保存できませんでした"
                    }
                }
            },
        )
    }
}

/** セクション見出し。右側に補足テキストと任意の操作を並べる。 */
@Composable
private fun SectionHeader(
    title: String,
    trailing: String? = null,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 6.dp, start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailing != null) {
            Text(
                trailing,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
        trailingAction?.invoke()
    }
}

/**
 * 天気の常時表示は 1 行の要約だけに留める（縦の占有を小さく保つ）。
 * 時間別の予報は初期状態では畳んでおき、ボタンで開いたときだけ出す。
 * 取得できなかった場合も同じ 1 行の高さに収める。
 */
@Composable
private fun WeatherCard(
    weather: org.cabetus.data.weather.WeatherSummary?,
    onRefresh: () -> Unit,
) {
    var showHourly by rememberSaveable { mutableStateOf(false) }
    val hasHourly = weather != null && weather.hourly.isNotEmpty()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    modifier = Modifier.size(36.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(weather?.emoji ?: "🌡️", fontSize = 18.sp, maxLines = 1)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    if (weather != null) {
                        Text(
                            buildString {
                                append(weather.label)
                                weather.currentTemp?.let { append("　${it.toInt()}℃") }
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            buildString {
                                weather.maxTemp?.let { append("最高 ${it.toInt()}℃　") }
                                weather.minTemp?.let { append("最低 ${it.toInt()}℃　") }
                                weather.precipProbability?.let { append("降水 ${it}%") }
                            }.trim(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            "天気を取得できませんでした",
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (hasHourly) {
                    TextButton(
                        onClick = { showHourly = !showHourly },
                        modifier = Modifier.widthIn(min = 64.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            if (showHourly) "閉じる" else "時間別",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                IconButton(onClick = onRefresh, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.Refresh, contentDescription = "更新")
                }
            }
            if (showHourly && hasHourly) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    weather?.hourly?.forEach { h -> HourlyCell(h) }
                }
            }
        }
    }
}

@Composable
private fun HourlyCell(h: org.cabetus.data.weather.HourlyForecast) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(h.hourLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(h.emoji, fontSize = 20.sp)
        Text(h.temp?.let { "${it}℃" } ?: "—", style = MaterialTheme.typography.bodySmall)
        Text(
            h.precip?.let { "${it}%" } ?: "",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * 今日の授業のヒーローカード。
 *
 * 実施中のコマ・次のコマ・出席状況・接続状況を 1 枚の primaryContainer 面にまとめ、
 * 主操作は塗り（CLASS）、アウトライン（LETUS）、テキスト（詳細）の 3 段階にする。
 */
@OptIn(ExperimentalLayoutApi::class)

/**
 * 残っている課題を 1 つのグループ面にまとめる。
 *
 * 期限チップを左、科目名つきのタイトルを中央、シェブロンを右に置く 1 行リスト。
 * 全件数は見出しに出し、一覧が先頭のみの場合はその旨を最下部に添える。
 */
@Composable
private fun PendingAssignmentsGroup(
    pending: List<AssignmentEntity>,
    pendingCount: Int,
    onOpenAssignments: () -> Unit,
    onOpenAssignment: (AssignmentEntity) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        if (pending.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "未提出の課題はありません 🎉",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = onOpenAssignments,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) { Text("課題タブを開く") }
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                pending.forEachIndexed { index, assignment ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }
                    AssignmentRow(assignment) { onOpenAssignment(assignment) }
                }
                if (pendingCount > pending.size) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Text(
                        // 一覧は先頭 10 件だけを出すので、全件数を別に見出しで示す。
                        "先頭${pending.size}件を表示（全${pendingCount}件）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

/** 期限チップ。今日・期限切れだけ errorContainer で強調する。 */
@Composable
private fun DueChip(deadline: Long?) {
    val due = deadline?.let { Instant.ofEpochMilli(it).atZone(HOME_ZONE) }
    val today = LocalDate.now(HOME_ZONE)
    val dueDate = due?.toLocalDate()
    val urgent = dueDate != null && !dueDate.isAfter(today)
    val dayLabel = when {
        dueDate == null -> "期限なし"
        dueDate == today -> "今日"
        dueDate == today.plusDays(1) -> "明日"
        else -> "${dueDate.monthValue}/${dueDate.dayOfMonth}"
    }
    Surface(
        modifier = Modifier.widthIn(min = 52.dp),
        shape = RoundedCornerShape(8.dp),
        color = if (urgent) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (urgent) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Column(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Text(
                dayLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
            due?.let { value ->
                Text(
                    value.format(DUE_TIME_FORMAT),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * 出席目標の危険科目を 1 枚のコンパクトなカードで知らせる。
 *
 * 科目名は先頭 1 件だけを出し、残りは「ほか N 科目」にまとめて最大 2 行に収める。
 * 対象が無ければ何も描画しない（ホームの縦の占有を増やさない）。
 */
@Composable
private fun AttendanceRiskCard(risks: List<AttendanceRiskRow>) {
    val summary = attendanceRiskSummary(risks) ?: return
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = summary },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                modifier = Modifier.size(30.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.12f),
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                val head = risks.first()
                Text(
                    head.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (head.remainingAbsences < 0) {
                        "記録済み分で目標達成不可"
                    } else {
                        "あと${head.remainingAbsences}回欠席すると出席目標を下回ります"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (risks.size > 1) {
                    Text(
                        "ほか${risks.size - 1}科目",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}


/**
 * 今日のひとこと。
 *
 * AI が未設定（[configured] が false、または状態が未設定）のときは、
 * 本文や生成ボタンを出さず、一行の案内と設定への導線だけを残す。
 */
@Composable
private fun AiCard(
    aiState: AiCardState,
    configured: Boolean,
    onGenerate: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val aiUnavailable = !configured || aiState is AiCardState.NotConfigured
    if (aiUnavailable) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                Icons.Filled.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("今日のひとこと", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    "オフ／未設定",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(
                onClick = onOpenSettings,
                modifier = Modifier.widthIn(min = 56.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text("設定", maxLines = 1, softWrap = false)
            }
        }
    } else {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "今日のひとこと",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                TextButton(
                    onClick = onGenerate,
                    enabled = aiState !is AiCardState.Loading,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        if (aiState is AiCardState.Loaded) "再生成" else "生成する",
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            when (aiState) {
                is AiCardState.Loaded -> Text(aiState.text, style = MaterialTheme.typography.bodySmall)
                AiCardState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("生成中…", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 8.dp))
                }

                is AiCardState.Error -> Text(
                    "エラー: ${aiState.message}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )

                AiCardState.NotConfigured -> Text(
                    "設定でAIのAPIを設定すると利用できます。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                AiCardState.Idle -> Text(
                    "ボタンを押すと今日のアドバイスを生成します。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 期限チップ＋タイトル＋シェブロンの 1 行リスト。 */
@Composable
private fun AssignmentRow(a: AssignmentEntity, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DueChip(a.deadline)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                a.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                a.courseName.ifBlank {
                    a.deadlineText.ifBlank { NotificationHelper.formatDeadline(a.deadline) }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.size(2.dp))
        Text(
            "\u203A",
            fontSize = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
