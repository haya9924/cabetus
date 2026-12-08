package org.cabetus.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.cabetus.data.local.MoodleCourseEntity
import org.cabetus.data.network.NetworkStatus
import org.cabetus.data.network.NetworkStatusFormatter
import org.cabetus.domain.ClassPhase
import org.cabetus.domain.ClassSlotState
import org.cabetus.domain.ClassTimelineResolver
import org.cabetus.domain.LetusClassLinkResolver
import org.cabetus.domain.MobileAttendanceEvidence
import org.cabetus.ui.browser.ClassAttendanceBackgroundController
import org.cabetus.ui.theme.CabetusTheme
import java.time.LocalDateTime

/**
 * ホームの「今日の授業」タイル（[ClassCard]）と、その部品・LETUS 対応付けピッカー。
 *
 * 時間割画面の「実施中」ポップアップからも **同じタイル** を出すため、
 * [HomeScreen] から切り出して共有する（UI を二重実装しない）。
 * ここには状態を持たず、値とコールバックだけを受け取る。
 */

/** 実施中授業に LETUS コースを対応付けるピッカーの対象（開いた時点の値を固定する）。 */
internal data class LetusPickerTarget(
    val courseCode: String,
    val courseName: String,
    val academicYear: Int,
    val currentUrl: String?,
)

private val HERO_ON_CONTAINER_ALPHA = 0.8f

/**
 * 今日の授業のヒーローカード。
 *
 * 実施中のコマ・次のコマ・出席状況・接続状況を 1 枚の primaryContainer 面にまとめ、
 * 主操作は塗り（CLASS）、アウトライン（LETUS）、テキスト（詳細）の 3 段階にする。
 */
@Composable
internal fun ClassCard(
    state: HomeClassState,
    attendancePanel: List<MobileAttendanceEvidence.PageCourseDisplay>,
    mobile: ClassAttendanceBackgroundController.MobileStatus,
    scheduleRunning: Boolean,
    canRefreshMobile: Boolean,
    onRefreshMobile: () -> Unit,
    campusLabel: String?,
    network: NetworkStatus,
    onOpenClass: () -> Unit,
    onOpenLetus: (String) -> Unit,
    onRefreshNetwork: () -> Unit,
    onConfigureLetus: () -> Unit,
    /**
     * 時間割の「実施中」インライン展開で、タイルを閉じる導線を出す。
     * null（ホーム）では従来どおり折りたたみ導線を出さない。
     */
    onCollapse: (() -> Unit)? = null,
) {
    var showDetails by rememberSaveable { mutableStateOf(false) }
    // CLASS ボタンは自動確認中も無効化しない。openForegroundBrowser は背景の確認を安全に
    // 中断し、Ticket 1 以降は取得済みの有効なスナップショットを失敗で破棄しないため。
    // 対応付けのピッカーはブラウザを開かないので、自動読み取り中も使える。
    val timeline = state.timeline
    val letusLink = state.letusLink
    val current = timeline.current
    val next = timeline.next
    // コースページを特定できたときだけ「この授業のLETUS」を出す。
    val courseLink = letusLink as? LetusClassLinkResolver.Result.Course
    val onHero = MaterialTheme.colorScheme.onPrimaryContainer
    val heroSecondary = onHero.copy(alpha = HERO_ON_CONTAINER_ALPHA)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = onHero,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (current != null) {
                CurrentClassBlock(current, onCollapse)
            } else {
                // 実施中のコマが無いときも、状態ピルと次（または終了）の案内だけは同じ面に出す。
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusPill(
                        label = if (next != null) "次の授業" else "予定なし",
                        container = MaterialTheme.colorScheme.primary,
                        content = MaterialTheme.colorScheme.onPrimary,
                    )
                    Text(
                        when {
                            next != null -> "${next.period}限"
                            timeline.slots.isEmpty() -> "本日"
                            else -> "終了"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = heroSecondary,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    when {
                        next != null -> next.name
                        timeline.slots.isEmpty() -> "今日の授業はありません"
                        else -> "本日の授業は終了しました"
                    },
                    fontSize = 19.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = onHero,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (next == null) {
                    Text(
                        "時間割に登録されたコマがここに表示されます。",
                        style = MaterialTheme.typography.labelMedium,
                        color = heroSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // 出席状況は実施中のコマの有無によらず、CLASS の画面に写した授業ブロックだけで示す。
            AttendancePanelSection(
                courses = attendancePanel,
                mobile = mobile,
                scheduleRunning = scheduleRunning,
                canRefreshMobile = canRefreshMobile,
                onRefreshMobile = onRefreshMobile,
            )

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = onOpenClass,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 34.dp),
                    ) {
                        Icon(
                            Icons.Filled.CalendarToday,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            "CLASS",
                            modifier = Modifier.padding(start = 5.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (current != null) {
                        if (courseLink != null) {
                            OutlinedButton(
                                onClick = { onOpenLetus(courseLink.url) },
                                border = BorderStroke(1.dp, onHero.copy(alpha = 0.34f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = onHero),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f, fill = false).heightIn(min = 34.dp),
                            ) {
                                Text(
                                    "この授業のLETUS",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        } else {
                            // 実施中の授業ではトップへ逃がさず、対応付けを促す。
                            OutlinedButton(
                                onClick = onConfigureLetus,
                                border = BorderStroke(1.dp, onHero.copy(alpha = 0.34f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = onHero),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f, fill = false).heightIn(min = 34.dp),
                            ) {
                                Text(
                                    "この授業のLETUSを設定",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                TextButton(
                    onClick = { showDetails = !showDetails },
                    colors = ButtonDefaults.textButtonColors(contentColor = onHero),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        if (showDetails) "詳細を閉じる" else "詳細",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            if (letusLink != null && !letusLink.isCourseSpecific && !showDetails) {
                Text(letusLink.detailText, style = MaterialTheme.typography.labelSmall, color = heroSecondary)
            }
            if (showDetails) {
                // 今日のコマ一覧は展開時だけ出す（折りたたみ時はヒーローをコンパクトに保つ）。
                if (timeline.slots.isNotEmpty()) {
                    TodaySlotsRow(timeline.slots)
                }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (letusLink != null) {
                        Text(
                            letusLink.detailText,
                            style = MaterialTheme.typography.labelSmall,
                            color = heroSecondary,
                        )
                    }
                    Text(
                        "時限時刻はアプリ既定の時程（1限08:50〜10:20 ほか）。CLASSの時程と異なる場合があります。" +
                            "CLASSはトップページを開き、出席登録は行いません。",
                        style = MaterialTheme.typography.labelSmall,
                        color = heroSecondary,
                    )
                    Text(
                        MobileAttendanceEvidence.SCOPE_NOTE,
                        style = MaterialTheme.typography.labelSmall,
                        color = heroSecondary,
                    )
                    Text(
                        "ホーム表示中に自動確認。出席の入力・送信は行いません。",
                        style = MaterialTheme.typography.labelSmall,
                        color = heroSecondary,
                    )
                    Text(
                        MobileAttendanceEvidence.PENDING_NOTE,
                        style = MaterialTheme.typography.labelSmall,
                        color = heroSecondary,
                    )
                    // 対応付けのやり直しは詳細の中に置き、主操作の行を広げない。
                    if (current != null && courseLink != null) {
                        TextButton(
                            onClick = onConfigureLetus,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                "LETUSリンク変更",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            if (next != null) {
                NextClassBlock(next, timeline.now)
            }

            // 接続状況は同じ面の最下部に小さな補助行として統合する。
            HorizontalDivider(color = onHero.copy(alpha = 0.12f))
            HeroNetworkRow(
                campusLabel = campusLabel,
                checking = mobile.running,
                network = network,
                onRefresh = onRefreshNetwork,
            )
        }
    }
}


/** 丸い状態ピル。実施中は本文の前に小さなドットを添える。 */
@Composable
private fun StatusPill(
    label: String,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color,
    showDot: Boolean = false,
) {
    Surface(color = container, contentColor = content, shape = CircleShape) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (showDot) {
                Box(Modifier.size(5.dp).background(content, CircleShape))
            }
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

/** 実施中／終了／予定を短いラベルで表す。 */
private fun phaseLabel(phase: ClassPhase): String = when (phase) {
    ClassPhase.ONGOING -> "実施中"
    ClassPhase.FINISHED -> "終了"
    ClassPhase.UPCOMING -> "予定"
}

/**
 * 実施中授業に LETUS コースを対応付けるピッカー。
 *
 * [onConfirm] には LETUS のコースページとして検証できる URL だけを渡す。
 * 保存が成功するまでピッカーを閉じない（呼び出し側が [saving] を管理する）。
 */
@Composable
internal fun LetusCoursePickerDialog(
    courseCode: String,
    courseName: String,
    courses: List<MoodleCourseEntity>,
    currentUrl: String?,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onOpenLetusLogin: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val candidates = courses
        .mapNotNull { course ->
            val id = LetusClassLinkResolver.courseViewId(course.url) ?: return@mapNotNull null
            id to course
        }
        .distinctBy { it.first }
    var selectedId by remember(courseCode) { mutableStateOf<String?>(null) }
    val selected = candidates.firstOrNull { it.first == selectedId }
    val currentId = LetusClassLinkResolver.courseViewId(currentUrl)

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("LETUSコースの対応付け") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "$courseName（$courseCode）に開くLETUSコースを選んでください。",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (candidates.isEmpty()) {
                    Text(
                        "LETUSのコース情報がありません。LETUSにログインし、コース一覧を更新すると選べるようになります。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onOpenLetusLogin, enabled = !saving) {
                        Text("LETUSにログイン")
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(candidates, key = { it.first }) { (id, course) ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable(enabled = !saving) { selectedId = id }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    if (id == selectedId) "●" else "○",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(course.name, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        if (id == currentId) "ID $id・現在のリンク" else "ID $id",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                selected?.let { (id, course) ->
                    Text(
                        "「${course.name}」（ID $id）に設定します。",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (error != null) {
                    Text(
                        "保存できませんでした: $error",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (saving) {
                    Text("保存中…", style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    selected?.let { (id, _) -> onConfirm(LetusClassLinkResolver.courseUrl(id)) }
                },
                // 保存中は二重送信しない。候補未選択では保存しない。
                enabled = !saving && selected != null,
            ) { Text("このコースに設定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("キャンセル") }
        },
    )
}

@Composable
private fun NextClassBlock(next: ClassSlotState, now: LocalDateTime?) {
    val onHero = MaterialTheme.colorScheme.onPrimaryContainer
    val start = next.start
    val startText = if (start != null) "%02d:%02d〜".format(start.hour, start.minute) else "時刻未設定"
    val roomOrOnline = when {
        next.isOnline -> "オンライン"
        !next.room.isNullOrBlank() -> "教室 ${next.room}"
        else -> null
    }
    val bottomText = buildString {
        append(startText)
        if (roomOrOnline != null) append("　·　").append(roomOrOnline)
        if (start != null && now != null) {
            append("（開始まで ")
            append(
                ClassTimelineResolver.formatDuration(
                    ClassTimelineResolver.secondsUntil(start, now.toLocalTime()),
                ),
            )
            append("）")
        }
    }
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = onHero.copy(alpha = 0.16f))
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Text(
                "次の授業",
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Bold,
                color = onHero.copy(alpha = 0.8f),
                maxLines = 1,
                softWrap = false,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    "${next.period}限　${next.name}",
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = onHero,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    bottomText,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    color = onHero.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** One compact strip: keep the current slot pinned; only the other slots scroll. */
@Composable
private fun TodaySlotsRow(slots: List<ClassSlotState>) {
    val current = slots.firstOrNull { it.phase == ClassPhase.ONGOING }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (current != null) {
            TodaySlotChip(current, Modifier.weight(0.55f))
        }
        Row(
            Modifier.weight(if (current != null) 0.45f else 1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            slots.filter { it !== current }.forEach { slot ->
                TodaySlotChip(slot, Modifier.widthIn(max = 160.dp))
            }
        }
    }
}

@Composable
private fun TodaySlotChip(slot: ClassSlotState, modifier: Modifier) {
    val onHero = MaterialTheme.colorScheme.onPrimaryContainer
    val ongoing = slot.phase == ClassPhase.ONGOING
    val mark = when (slot.phase) {
        ClassPhase.ONGOING -> "●"
        ClassPhase.FINISHED -> "✓"
        ClassPhase.UPCOMING -> "○"
    }
    Surface(
        modifier = modifier,
        color = if (ongoing) {
            MaterialTheme.colorScheme.primary
        } else {
            onHero.copy(alpha = 0.08f)
        },
        contentColor = if (ongoing) MaterialTheme.colorScheme.onPrimary else onHero,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (ongoing) "●${slot.period}限" else "$mark${slot.period}限",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (ongoing) MaterialTheme.colorScheme.onPrimary else onHero.copy(alpha = 0.85f),
                maxLines = 1,
                softWrap = false,
            )
            Text(
                slot.name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (ongoing) FontWeight.Bold else FontWeight.Normal,
                color = if (ongoing) MaterialTheme.colorScheme.onPrimary else onHero.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CurrentClassBlock(slot: ClassSlotState, onCollapse: (() -> Unit)? = null) {
    val onHero = MaterialTheme.colorScheme.onPrimaryContainer
    val heroSecondary = onHero.copy(alpha = HERO_ON_CONTAINER_ALPHA)
    val ongoing = slot.phase == ClassPhase.ONGOING
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(
                    // インライン展開中だけ、見出し行のタップで閉じられるようにする。
                    if (onCollapse != null) {
                        Modifier
                            .clip(MaterialTheme.shapes.small)
                            .clickable(
                                onClickLabel = "実施中の授業タイルを閉じる",
                                onClick = onCollapse,
                            )
                    } else {
                        Modifier
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            StatusPill(
                label = phaseLabel(slot.phase),
                container = if (ongoing) {
                    MaterialTheme.colorScheme.primary
                } else {
                    onHero.copy(alpha = 0.12f)
                },
                content = if (ongoing) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    onHero
                },
                showDot = ongoing,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${slot.period}限",
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = heroSecondary,
                    maxLines = 1,
                    softWrap = false,
                )
                if (onCollapse != null) {
                    // 折りたたみ導線（AssignmentsScreen の CalendarFoldRow と同じ向き）。
                    Icon(
                        Icons.Filled.KeyboardArrowUp,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = heroSecondary,
                    )
                }
            }
        }
        Text(
            slot.name,
            fontSize = 19.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Bold,
            color = onHero,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        heroTimeMeta(slot)?.let { meta ->
            Text(
                meta,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = heroSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 授業自体の残り時間。出席確認の残り時間とは別に、ラベルで区別する。
        slot.remainingSeconds?.let { remaining ->
            Text(
                "授業あと " + ClassTimelineResolver.formatDuration(remaining),
                style = MaterialTheme.typography.labelSmall,
                color = heroSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 「出席状況（CLASS）」のセクション。
 *
 * CLASS の画面に写した授業ブロックを表示順のまま並べ、科目名の隣にその行の状態だけを出す。
 * 行が無い場合は科目名も状態も推測せず、自動確認の実行中か「状況未確認」だけを示す。
 * 読み取り時刻はセクションに 1 回だけ出し、行ごとには繰り返さない。
 * 推測（「推定」）や自動確認のメッセージは行に出さない。
 */
@Composable
private fun AttendancePanelSection(
    courses: List<MobileAttendanceEvidence.PageCourseDisplay>,
    mobile: ClassAttendanceBackgroundController.MobileStatus,
    scheduleRunning: Boolean,
    canRefreshMobile: Boolean,
    onRefreshMobile: () -> Unit,
) {
    val onHero = MaterialTheme.colorScheme.onPrimaryContainer
    val heroSecondary = onHero.copy(alpha = HERO_ON_CONTAINER_ALPHA)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                "出席状況（CLASS）",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = onHero,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // 自動確認を待たずに、その場で読み取り直せる小さな導線。
            TextButton(
                onClick = onRefreshMobile,
                enabled = !mobile.running && canRefreshMobile,
                colors = ButtonDefaults.textButtonColors(contentColor = onHero),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    if (mobile.running) "確認中…" else "再確認",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (courses.isEmpty()) {
            Text(
                when {
                    mobile.running -> "確認中…"
                    mobile.authRequired -> "CLASS にログインしてください"
                    scheduleRunning -> "授業変更の確認後に自動確認します…"
                    mobile.failed -> "自動確認できませんでした（状況未確認）"
                    else -> MobileAttendanceEvidence.STATUS_UNKNOWN_LABEL
                },
                style = MaterialTheme.typography.labelSmall,
                color = heroSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            courses.forEach { course ->
                AttendancePanelRow(course.attendance, course.courseName)
            }
            // 手動反映という表現を避け、中立的に最後の確認時刻だけをセクションに 1 回示す。
            lastCheckedLabel(courses.first().attendance)?.let { checked ->
                Text(
                    checked,
                    style = MaterialTheme.typography.labelSmall,
                    color = heroSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 1 授業ブロック分の行。科目名の隣に、その行で明示された状態だけを出す。 */
@Composable
private fun AttendancePanelRow(
    attendance: MobileAttendanceEvidence.Display,
    courseName: String,
) {
    val onHero = MaterialTheme.colorScheme.onPrimaryContainer
    val heroSecondary = onHero.copy(alpha = HERO_ON_CONTAINER_ALPHA)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = onHero.copy(alpha = 0.07f),
        contentColor = onHero,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    courseName,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = onHero,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                AttendanceStatusPill(attendance)
            }
            if (attendance.isPending) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    attendance.remainingSeconds?.let { remaining ->
                        Text(
                            "受付あと " + ClassTimelineResolver.formatDuration(remaining),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = onHero,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    attendance.windowLabel?.let { window ->
                        Text(
                            "受付 $window",
                            style = MaterialTheme.typography.labelSmall,
                            color = heroSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 出席状況の小さなピル。
 *
 * 明示された「出席完了」「受付中」だけを出し、それ以外は「状況未確認」にまとめる。
 * 自動確認の短いメッセージや推測・案内は行に出さない。
 */
@Composable
private fun AttendanceStatusPill(attendance: MobileAttendanceEvidence.Display) {
    val onHero = MaterialTheme.colorScheme.onPrimaryContainer
    val (label, container, content) = when {
        attendance.isConfirmed -> Triple(
            "出席完了",
            CabetusTheme.colors.successContainer,
            CabetusTheme.colors.onSuccessContainer,
        )
        attendance.isPending -> Triple(
            "受付中",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        else -> Triple(
            MobileAttendanceEvidence.STATUS_UNKNOWN_LABEL,
            onHero.copy(alpha = 0.12f),
            onHero,
        )
    }
    Surface(color = container, contentColor = content, shape = CircleShape) {
        Row(
            modifier = Modifier
                .widthIn(max = 220.dp)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (attendance.isConfirmed) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                label,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}


/** 授業時刻と教室（またはオンライン）を 1 行のメタ情報にまとめる。 */
private fun heroTimeMeta(slot: ClassSlotState): String? {
    val start = slot.start
    val end = slot.end
    val timePart = when {
        start != null && end != null -> "%02d:%02d〜%02d:%02d".format(
            start.hour, start.minute, end.hour, end.minute,
        )
        start != null -> "%02d:%02d〜".format(start.hour, start.minute)
        else -> null
    }
    val roomPart = when {
        slot.isOnline -> "オンライン"
        !slot.room.isNullOrBlank() -> "教室 ${slot.room}"
        else -> null
    }
    return when {
        timePart != null && roomPart != null -> "$timePart　·　$roomPart"
        else -> timePart ?: roomPart
    }
}

/** 最後に確認した時刻（手動・自動を問わない中立的な表記）。 */
private fun lastCheckedLabel(display: MobileAttendanceEvidence.Display): String? {
    val capturedAt = display.capturedAt ?: return null
    val clock = "%02d:%02d".format(capturedAt.hour, capturedAt.minute)
    val age = display.ageSeconds?.let { MobileAttendanceEvidence.formatAge(it) + "前" }
    return if (age == null) "$clock 時点" else "$clock 時点（$age）"
}

/**
 * ヒーローカード最下部の接続状況の補助行。
 *
 * 常時大きな説明は出さず、初期状態は折りたたみ。接続種別の詳細・学内判定ができない旨・
 * CLASS への接続やログインを保証しない注意は、展開したときだけ表示する。
 */
@Composable
private fun HeroNetworkRow(
    campusLabel: String?,
    checking: Boolean,
    network: NetworkStatus,
    onRefresh: () -> Unit,
) {
    var showDetails by rememberSaveable { mutableStateOf(false) }
    val onHero = MaterialTheme.colorScheme.onPrimaryContainer
    val heroSecondary = onHero.copy(alpha = HERO_ON_CONTAINER_ALPHA)
    val unverified = network.isKnown && network.isConnected && !network.isValidated
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { showDetails = !showDetails }
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                modifier = Modifier.size(18.dp),
                shape = CircleShape,
                color = onHero.copy(alpha = 0.09f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Wifi,
                        contentDescription = null,
                        modifier = Modifier.size(11.dp),
                        tint = if (unverified) {
                            MaterialTheme.colorScheme.error
                        } else {
                            onHero.copy(alpha = 0.8f)
                        },
                    )
                }
            }
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "接続状況",
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = onHero.copy(alpha = 0.84f),
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    if (checking) "CLASSで接続を確認中…" else campusLabel ?: "CLASSの学内判定を取得",
                    modifier = Modifier.weight(1f),
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    color = onHero.copy(alpha = 0.84f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (unverified) {
                Text(
                    "未検証",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            TextButton(
                onClick = { showDetails = !showDetails },
                colors = ButtonDefaults.textButtonColors(contentColor = onHero),
                modifier = Modifier.widthIn(min = 56.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    if (showDetails) "閉じる" else "詳細",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (showDetails) {
            Column(
                Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(NetworkStatusFormatter.summaryLabel(network), style = MaterialTheme.typography.labelSmall, color = heroSecondary)
                Text(NetworkStatusFormatter.typeLabel(network), style = MaterialTheme.typography.labelSmall, color = heroSecondary)
                Text(
                    NetworkStatusFormatter.stateLabel(network),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (unverified) MaterialTheme.colorScheme.error else onHero,
                )
                Text(
                    campusLabel ?: "CLASSの学内判定は取得できていません",
                    style = MaterialTheme.typography.labelSmall,
                    color = heroSecondary,
                )
                Text(
                    "CLASSの表示を自動確認します。表示がない場合、学外とは断定しません。\n" +
                        NetworkStatusFormatter.CLASS_CONNECTION_CAVEAT,
                    style = MaterialTheme.typography.labelSmall,
                    color = heroSecondary,
                )
                TextButton(
                    onClick = onRefresh,
                    colors = ButtonDefaults.textButtonColors(contentColor = onHero),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(
                        "再取得",
                        modifier = Modifier.padding(start = 6.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
