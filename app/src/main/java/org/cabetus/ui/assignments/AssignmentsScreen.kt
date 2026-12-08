package org.cabetus.ui.assignments

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.cabetus.data.local.AssignmentEntity
import org.cabetus.data.local.LifecycleStatus
import org.cabetus.data.local.SubmissionStatus
import org.cabetus.domain.isPendingAssignment
import org.cabetus.notification.NotificationHelper
import org.cabetus.ui.browser.BrowserIntents
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val ASSIGNMENT_ZONE: ZoneId = ZoneId.of("Asia/Tokyo")
private val DUE_CLOCK_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val FETCH_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d HH:mm")
private const val DAY_MILLIS = 24L * 60 * 60 * 1000

/** 一覧上部のサマリー。未提出の件数と「いま」に近い期限を 1 ブロックにまとめる。 */
private data class AssignmentSummary(
    val pending: Int,
    val dueToday: Int,
    val within24h: Int,
    val next: AssignmentEntity?,
)

/**
 * サマリーの元になる件数を数える。
 *
 * [items] は現在の絞り込み後の一覧（[AssignmentsUiState.assignments]）を想定するが、
 * ステータス絞り込みが「すべて」でも未提出だけを数えるため [isPendingAssignment] で再度絞る。
 */
private fun summarizeAssignments(items: List<AssignmentEntity>, now: Long): AssignmentSummary {
    val pending = items.filter { it.isPendingAssignment() }
    val today = Instant.ofEpochMilli(now).atZone(ASSIGNMENT_ZONE).toLocalDate()
    val dueToday = pending.count { item ->
        item.deadline?.let { Instant.ofEpochMilli(it).atZone(ASSIGNMENT_ZONE).toLocalDate() } == today
    }
    val within24h = pending.count { item ->
        val deadline = item.deadline
        deadline != null && deadline in now..(now + DAY_MILLIS)
    }
    val upcoming = pending
        .filter { it.deadline != null && it.deadline >= now }
        .minByOrNull { it.deadline!! }
    val next = upcoming ?: pending.filter { it.deadline != null }.minByOrNull { it.deadline!! }
    return AssignmentSummary(
        pending = pending.size,
        dueToday = dueToday,
        within24h = within24h,
        next = next,
    )
}

/** 期限チップの表示内容。今日・期限切れは errorContainer で強調する。 */
private data class DueChipState(val dayLabel: String, val timeLabel: String?, val urgent: Boolean)

private fun dueChipState(deadline: Long?, now: Long): DueChipState {
    val due = deadline?.let { Instant.ofEpochMilli(it).atZone(ASSIGNMENT_ZONE) }
        ?: return DueChipState("期限なし", null, urgent = false)
    val today = Instant.ofEpochMilli(now).atZone(ASSIGNMENT_ZONE).toLocalDate()
    val date = due.toLocalDate()
    val urgent = !date.isAfter(today)
    val dayLabel = when (date) {
        today -> "今日"
        today.plusDays(1) -> "明日"
        else -> "${date.monthValue}/${date.dayOfMonth}"
    }
    return DueChipState(dayLabel, due.format(DUE_CLOCK_FORMAT), urgent)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AssignmentsScreen(
    onOpenHidden: () -> Unit = {},
    viewModel: AssignmentsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val fetchInfo by viewModel.fetchInfo.collectAsStateWithLifecycle()
    var showCalendar by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // 長押しで「何を非表示にするか」を選ぶ対象の課題。
    var hideTarget by remember { mutableStateOf<AssignmentEntity?>(null) }
    // 上部の非表示管理ボタンの長押しヘルプ。
    var showHiddenHelp by remember { mutableStateOf(false) }

    // 期日区分の判定は ViewModel の1分ティッカーで再評価されるため、
    // ここでは表示用の現在時刻を 1 回だけ取れば十分。
    val now = System.currentTimeMillis()
    val summary = summarizeAssignments(state.assignments, now)

    hideTarget?.let { target ->
        HideTargetDialog(
            assignment = target,
            onDismiss = { hideTarget = null },
            onHideOnlyThis = {
                viewModel.setIgnored(target.id, true)
                hideTarget = null
            },
            onHideWholeCourse = {
                scope.launch {
                    val result = runCatching { viewModel.hideCourse(target.courseId) }
                    if (result.isSuccess) {
                        hideTarget = null
                    } else {
                        val message = result.exceptionOrNull()?.message
                            ?: "コースを非表示にできませんでした"
                        snackbarHostState.showSnackbar(message)
                    }
                }
            },
        )
    }

    if (showHiddenHelp) {
        AlertDialog(
            onDismissRequest = { showHiddenHelp = false },
            icon = { Icon(Icons.Filled.VisibilityOff, contentDescription = null) },
            title = { Text("非表示の管理") },
            text = {
                Text(
                    "このボタンを押すと、非表示にした課題とコースの一覧を開きます。" +
                        "課題カードの非表示ボタンを長押しすると、その課題だけ、または" +
                        "同じコースの課題をまとめて非表示にできます。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showHiddenHelp = false
                        onOpenHidden()
                    },
                ) { Text("非表示の管理") }
            },
            dismissButton = {
                TextButton(onClick = { showHiddenHelp = false }) { Text("キャンセル") }
            },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text("課題")
                        Text(
                            "未提出を期限の近い順に表示",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                actions = {
                    IconButton(onClick = { showCalendar = !showCalendar }) {
                        Icon(
                            Icons.Filled.CalendarMonth,
                            contentDescription = if (showCalendar) "カレンダーを閉じる" else "カレンダーを表示",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    LongPressActionButton(
                        label = "非表示にしたもの",
                        longClickLabel = "非表示の管理について",
                        onClick = onOpenHidden,
                        onLongClick = { showHiddenHelp = true },
                    ) {
                        Icon(Icons.Filled.VisibilityOff, contentDescription = null)
                    }
                    IconButton(onClick = { viewModel.refresh() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "取得")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        ) {
            // 更新中の細いプログレスバー（面を押し下げない 3dp）。
            if (isRefreshing) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
            }
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "summary") {
                    SummaryCard(summary = summary)
                }

                item(key = "updated") {
                    FetchStatusRow(fetchInfo = fetchInfo, onRefresh = { viewModel.refresh() })
                }

                item(key = "calendar-fold") {
                    CalendarFoldRow(
                        expanded = showCalendar,
                        month = monthLabel(state.filteredAssignments, now),
                        dueCount = monthDueCount(state.filteredAssignments, now),
                        onToggle = { showCalendar = !showCalendar },
                    )
                }
                if (showCalendar) {
                    item(key = "calendar") {
                        AssignmentCalendarPanel(state)
                    }
                }

                stickyHeader(key = "controls") {
                    ControlsRow(
                        state = state,
                        onSort = viewModel::setSort,
                        onStatus = viewModel::setStatusFilter,
                        onDue = viewModel::setDueFilter,
                        onToggleCourse = viewModel::toggleCourse,
                        onClearCourses = viewModel::clearCourses,
                        onOpenHidden = onOpenHidden,
                        onHiddenLongClick = { showHiddenHelp = true },
                    )
                }

                if (state.assignments.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            state = state,
                            onClearFilters = viewModel::clearFilters,
                            onOpenHidden = onOpenHidden,
                        )
                    }
                } else {
                    state.sections.forEach { section ->
                        if (section.label != null) {
                            item(key = "header-${section.label}") {
                                SectionHeader(label = section.label, count = section.items.size)
                            }
                        }
                        items(section.items, key = { it.id }) { a ->
                            AssignmentCard(
                                a = a,
                                now = now,
                                onOpen = {
                                    if (a.url.isNotBlank()) {
                                        BrowserIntents.open(context, a.url)
                                    }
                                },
                                onIgnore = { viewModel.setIgnored(a.id, true) },
                                onCourseHide = { hideTarget = a },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 月ラベル（"6月"）。カレンダー折りたたみ行の要約に使う。 */
private fun monthLabel(items: List<AssignmentEntity>, now: Long): String {
    val month = YearMonth.from(Instant.ofEpochMilli(now).atZone(ASSIGNMENT_ZONE))
    return "${month.monthValue}月"
}

/** 表示中の月に期限がある課題の件数。 */
private fun monthDueCount(items: List<AssignmentEntity>, now: Long): Int {
    val month = YearMonth.from(Instant.ofEpochMilli(now).atZone(ASSIGNMENT_ZONE))
    return items.count { item ->
        item.deadline?.let { YearMonth.from(Instant.ofEpochMilli(it).atZone(ASSIGNMENT_ZONE)) } == month
    }
}

/**
 * 上部のサマリー。未提出・今日締切・24時間以内の件数と最短の期限を 1 ブロックで示す。
 */
@Composable
private fun SummaryCard(summary: AssignmentSummary) {
    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = onContainer,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "未提出の課題",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = onContainer.copy(alpha = 0.72f),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SummaryStat("${summary.pending}", "未提出", Modifier.weight(1f))
                StatDivider(onContainer)
                SummaryStat("${summary.dueToday}", "今日締切", Modifier.weight(1f))
                StatDivider(onContainer)
                SummaryStat("${summary.within24h}", "24時間以内", Modifier.weight(1f))
            }
            HorizontalDivider(color = onContainer.copy(alpha = 0.14f))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "最短",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = onContainer.copy(alpha = 0.75f),
                    maxLines = 1,
                )
                Text(
                    summary.next?.let { next ->
                        "${next.title} ・ ${NotificationHelper.formatDeadline(next.deadline)}"
                    } ?: "期限のある未提出課題はありません",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = onContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SummaryStat(value: String, label: String, modifier: Modifier = Modifier) {
    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            color = onContainer,
            maxLines = 1,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = onContainer.copy(alpha = 0.8f),
            maxLines = 1,
        )
    }
}

@Composable
private fun StatDivider(content: androidx.compose.ui.graphics.Color) {
    Box(
        Modifier
            .padding(horizontal = 10.dp)
            .widthIn(min = 1.dp)
            .height(30.dp)
            .background(content.copy(alpha = 0.14f)),
    )
}

/** 最終更新の試行を 1 行に圧縮し、再取得はテキストボタンにする。 */
@Composable
private fun FetchStatusRow(fetchInfo: FetchInfo, onRefresh: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Filled.Refresh,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    if (fetchInfo.isNeverFetched) "まだ取得していません" else {
                        val time = Instant.ofEpochMilli(fetchInfo.lastFetchAt)
                            .atZone(ASSIGNMENT_ZONE)
                            .format(FETCH_TIME_FORMAT)
                        "最終更新の試行：$time"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (fetchInfo.lastFetchResult.isNotBlank()) {
                    Text(
                        fetchInfo.lastFetchResult,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            TextButton(
                onClick = onRefresh,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) { Text("再取得", maxLines = 1, softWrap = false) }
        }
    }
}

/** カレンダーを初期状態で畳んでおく 1 行。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CalendarFoldRow(
    expanded: Boolean,
    month: String,
    dueCount: Int,
    onToggle: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .combinedClickable(
                onClickLabel = if (expanded) "カレンダーを閉じる" else "カレンダーを開く",
                onClick = onToggle,
            ),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                Icons.Filled.CalendarMonth,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "カレンダー",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Text(
                "$month・期限${dueCount}件",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * スクロールしても固定される操作行。並び替え・絞り込み・非表示管理を 1 行にまとめる。
 */
@Composable
private fun ControlsRow(
    state: AssignmentsUiState,
    onSort: (SortMode) -> Unit,
    onStatus: (StatusFilter) -> Unit,
    onDue: (DueFilter) -> Unit,
    onToggleCourse: (String) -> Unit,
    onClearCourses: () -> Unit,
    onOpenHidden: () -> Unit,
    onHiddenLongClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SortButton(current = state.sortMode, onSelect = onSort)
            FilterButton(
                state = state,
                onStatus = onStatus,
                onDue = onDue,
                onToggleCourse = onToggleCourse,
                onClearCourses = onClearCourses,
            )
            HiddenChip(onClick = onOpenHidden, onLongClick = onHiddenLongClick)
        }
    }
}

/** 「非表示」チップ。短押しで一覧、長押しで管理の説明を開く。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HiddenChip(onClick: () -> Unit, onLongClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .heightIn(min = 34.dp)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClickLabel = "非表示の管理", onLongClickLabel = "非表示の管理について", onLongClick = onLongClick, onClick = onClick)
            .semantics {
                role = Role.Button
                contentDescription = "非表示の管理"
            },
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier.padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                Icons.Filled.VisibilityOff,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text("非表示", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/** 空状態。条件の説明と解除・非表示管理への導線を中央にまとめる。 */
@Composable
private fun EmptyState(
    state: AssignmentsUiState,
    onClearFilters: () -> Unit,
    onOpenHidden: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 28.dp, bottom = 16.dp, start = 8.dp, end = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            Icons.Filled.FilterList,
            contentDescription = null,
            modifier = Modifier.size(28.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "この条件に合う課題はありません。",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        if (state.hasNarrowingFilter) {
            Text(
                state.filterSummary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Text(
            "非表示の課題・コースは非表示の管理から確認できます。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onClearFilters) { Text("絞り込みをすべて解除") }
            TextButton(onClick = onOpenHidden) { Text("非表示の管理") }
        }
    }
}

/**
 * 長押しで対象選択を開く非表示ダイアログ。
 *
 * 「この課題のみ」は課題の ignored フラグだけを立てる。コース単位の非表示は
 * 親（[AssignmentsScreen]）が suspend の [AssignmentsViewModel.hideCourse] を実行する。
 */
@Composable
private fun HideTargetDialog(
    assignment: AssignmentEntity,
    onDismiss: () -> Unit,
    onHideOnlyThis: () -> Unit,
    onHideWholeCourse: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.VisibilityOff, contentDescription = null) },
        title = { Text("非表示にする対象") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    assignment.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 3,
                )
                Text(
                    "この課題だけを非表示にするか、同じコース「${assignment.courseName}」の" +
                        "課題をまとめて非表示にするかを選んでください。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.material3.OutlinedButton(
                    onClick = onHideOnlyThis,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("この課題だけを非表示") }
                androidx.compose.material3.FilledTonalButton(
                    onClick = onHideWholeCourse,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("コース全体を非表示") }
                Text(
                    "非表示の管理から元に戻せます。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("キャンセル") }
        },
    )
}

/**
 * 48dp のタップ領域を持つアイコンボタン。短押しと長押しで別の操作を行う。
 * 長押し中は親カードのクリック（課題を開く）は発火しない。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LongPressActionButton(
    label: String,
    longClickLabel: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .combinedClickable(
                onClickLabel = label,
                onLongClickLabel = longClickLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .semantics {
                role = Role.Button
                contentDescription = label
            },
        contentAlignment = Alignment.Center,
    ) {
        icon()
    }
}

/** 期日区分の見出し。区分名と件数を並べる。 */
@Composable
private fun SectionHeader(label: String, count: Int) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 2.dp, start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            "$count",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    CircleShape,
                )
                .padding(horizontal = 7.dp, vertical = 1.dp),
        )
    }
}

@Composable
private fun SortButton(
    current: SortMode,
    onSelect: (SortMode) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = { expanded = true },
            label = { Text(current.label, maxLines = 1, softWrap = false) },
            leadingIcon = {
                Icon(
                    Icons.AutoMirrored.Filled.Sort,
                    contentDescription = null,
                    Modifier.size(AssistChipDefaults.IconSize),
                )
            },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            SortMode.entries.forEach { mode ->
                DropdownMenuItem(
                    leadingIcon = {
                        RadioButton(selected = current == mode, onClick = null)
                    },
                    text = { Text(mode.label) },
                    onClick = {
                        onSelect(mode)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun FilterButton(
    state: AssignmentsUiState,
    onStatus: (StatusFilter) -> Unit,
    onDue: (DueFilter) -> Unit,
    onToggleCourse: (String) -> Unit,
    onClearCourses: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val activeCount = (if (state.statusFilter != StatusFilter.PENDING) 1 else 0) +
        (if (state.dueFilter != DueFilter.ALL) 1 else 0) +
        state.selectedCourses.size
    val label = if (activeCount == 0) "絞り込み" else "絞り込み ($activeCount)"

    Box {
        AssistChip(
            onClick = { expanded = true },
            label = { Text(label, maxLines = 1, softWrap = false) },
            leadingIcon = {
                Icon(
                    Icons.Filled.FilterList,
                    contentDescription = null,
                    Modifier.size(AssistChipDefaults.IconSize),
                )
            },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            MenuSectionLabel("ステータス")
            StatusFilter.entries.forEach { f ->
                DropdownMenuItem(
                    leadingIcon = { RadioButton(selected = state.statusFilter == f, onClick = null) },
                    text = { Text(f.label) },
                    onClick = { onStatus(f) },
                )
            }
            HorizontalDivider()
            MenuSectionLabel("期日")
            DueFilter.entries.forEach { f ->
                DropdownMenuItem(
                    leadingIcon = { RadioButton(selected = state.dueFilter == f, onClick = null) },
                    text = { Text(f.label) },
                    onClick = { onDue(f) },
                )
            }
            if (state.courses.isNotEmpty()) {
                HorizontalDivider()
                MenuSectionLabel("科目")
                DropdownMenuItem(
                    leadingIcon = {
                        Checkbox(checked = state.selectedCourses.isEmpty(), onCheckedChange = null)
                    },
                    text = { Text("すべて") },
                    onClick = { onClearCourses() },
                )
                state.courses.forEach { course ->
                    DropdownMenuItem(
                        leadingIcon = {
                            Checkbox(checked = course in state.selectedCourses, onCheckedChange = null)
                        },
                        text = { Text(course, maxLines = 1) },
                        onClick = { onToggleCourse(course) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MenuSectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

/**
 * 課題 1 行。左に期限チップ、中央にタイトルと科目、右に状態バッジと非表示ボタン。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun AssignmentCard(
    a: AssignmentEntity,
    now: Long,
    onOpen: () -> Unit,
    onIgnore: () -> Unit,
    onCourseHide: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .combinedClickable(onClickLabel = "課題を開く", onClick = onOpen),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DueChip(dueChipState(a.deadline, now))
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        a.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    StatusBadge(a)
                }
                Text(
                    a.courseName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            LongPressActionButton(
                label = "「${a.title}」を非表示にする",
                longClickLabel = "非表示にする対象を選ぶ",
                onClick = onIgnore,
                onLongClick = onCourseHide,
            ) {
                Icon(
                    Icons.Filled.VisibilityOff,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 期限チップ。今日・期限切れだけ errorContainer で強調する。 */
@Composable
private fun DueChip(state: DueChipState) {
    Surface(
        modifier = Modifier.widthIn(min = 52.dp),
        shape = RoundedCornerShape(8.dp),
        color = if (state.urgent) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (state.urgent) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Column(
            Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Text(
                state.dayLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
            state.timeLabel?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun StatusBadge(a: AssignmentEntity) {
    val (text, container, content) = when {
        a.submissionStatus == SubmissionStatus.SUBMITTED || a.submissionStatus == SubmissionStatus.COMPLETED ->
            Triple(
                "提出済み",
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.onPrimaryContainer,
            )
        a.lifecycleStatus == LifecycleStatus.PASSED ->
            Triple(
                "期限切れ",
                MaterialTheme.colorScheme.errorContainer,
                MaterialTheme.colorScheme.onErrorContainer,
            )
        a.lifecycleStatus == LifecycleStatus.BEFORE_START ->
            Triple(
                "開始前",
                MaterialTheme.colorScheme.tertiaryContainer,
                MaterialTheme.colorScheme.onTertiaryContainer,
            )
        else -> Triple(
            "未提出",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = container,
        contentColor = content,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
            maxLines = 1,
            softWrap = false,
        )
    }
}
