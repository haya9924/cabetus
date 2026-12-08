package org.cabetus.ui.timetable
import androidx.compose.ui.layout.onSizeChanged

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.cabetus.domain.AttendanceGoalCalculator
import org.cabetus.domain.AttendanceGoalMonitor
import org.cabetus.domain.ClassScheduleNoticeOrganizer
import org.cabetus.domain.ClassTimelineResolver
import org.cabetus.domain.HighlightSlot
import org.cabetus.domain.LetusClassLinkResolver
import org.cabetus.domain.NextClassResolver
import org.cabetus.domain.PeriodTimes
import org.cabetus.domain.goalLabel
import org.cabetus.ui.browser.BrowserIntents
import org.cabetus.ui.browser.BrowserUrlPolicy
import org.cabetus.ui.home.ClassCard
import org.cabetus.ui.home.HomeViewModel
import org.cabetus.ui.home.LetusCoursePickerDialog
import org.cabetus.ui.home.LetusPickerTarget
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DAY_LABELS = listOf("月", "火", "水", "木", "金", "土")

private val TIMETABLE_ZONE: ZoneId = ZoneId.of("Asia/Tokyo")
private val SAVED_AT_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d HH:mm")
private val TODAY_LABEL_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d（E）")

/** 時限欄の幅。 */
private val PERIOD_COLUMN_WIDTH = 30.dp

/** 曜日ヘッダの高さ。 */
private val HEADER_HEIGHT = 26.dp

/** グリッドの上に確保するヘッダ分。残りを7行で等分する。 */
private val HEADER_TOTAL_HEIGHT = HEADER_HEIGHT

/** 今日の列に敷く淡い面。強調（今／次／注意）の枠線・バッジと重ねても邪魔にならない濃さ。 */
private const val TODAY_COLUMN_ALPHA = 0.35f
private const val TODAY_CELL_ALPHA = 0.30f

/** 展開時にグリッドの高さが未計測だった場合の予備比率。 */
private const val EXPANDED_GRID_HEIGHT_RATIO = 0.72f

/** 「いまのコマ」帯に出す値。グリッドから引いた 1 コマ分の表示用の要約。 */
private data class CurrentSlotSummary(
    val courseCode: String,
    val name: String,
    val period: Int,
    val start: LocalTime?,
    val end: LocalTime?,
    val ongoing: Boolean,
    val room: String?,
    val isOnline: Boolean,
    val remainingSeconds: Long?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetableScreen(
    onOpenSyllabus: (String) -> Unit,
    viewModel: TimetableViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val mobileConfirmations by viewModel.mobileConfirmationUpdates.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val goals by viewModel.goalEvaluations.collectAsStateWithLifecycle()
    val lastFetch by viewModel.lastAttendanceFetch.collectAsStateWithLifecycle()
    val backgroundStatus by viewModel.backgroundStatus.collectAsStateWithLifecycle()
    val timetableImport by viewModel.timetableImportStatus.collectAsStateWithLifecycle()
    val mappingModel: org.cabetus.ui.browser.ClassAttendanceTourViewModel = hiltViewModel()
    val mappingChoices by mappingModel.mappingChoices.collectAsStateWithLifecycle()
    val mappingMessage by mappingModel.mappingMessage.collectAsStateWithLifecycle()
    var showMappings by remember { mutableStateOf(false) }

    // 「実施中」ポップアップではホームと同じタイルをそのまま出す（UI を二重実装しない）。
    // HomeViewModel はこの画面の NavBackStackEntry に紐づけて取得する。
    val homeViewModel: HomeViewModel = hiltViewModel()
    val homeClassState by homeViewModel.classState.collectAsStateWithLifecycle()
    val homeAttendancePanel by homeViewModel.attendancePanel.collectAsStateWithLifecycle()
    val homeCampusLabel by homeViewModel.campusNetworkLabel.collectAsStateWithLifecycle()
    val homeNetwork by homeViewModel.networkStatus.collectAsStateWithLifecycle()
    val homeLetusCourses by homeViewModel.letusCourses.collectAsStateWithLifecycle()
    val homeMobileStatus by homeViewModel.mobileStatus.collectAsStateWithLifecycle()
    val homeScheduleStatus by homeViewModel.scheduleStatus.collectAsStateWithLifecycle()
    val homeCanRefreshMobile by homeViewModel.canRefreshMobile.collectAsStateWithLifecycle()
    // 実施中タイルのインライン展開と LETUS 対応付けの状態（HomeScreen と同じ扱い）。
    var cardExpanded by rememberSaveable { mutableStateOf(false) }
    var letusPickerTarget by remember { mutableStateOf<LetusPickerTarget?>(null) }
    var letusPickerSaving by remember { mutableStateOf(false) }
    var letusPickerError by remember { mutableStateOf<String?>(null) }
    // 展開でグリッドが縮まないよう、折りたたみ時の実測高さを保持する。
    var latchedGridHeightPx by remember { mutableIntStateOf(0) }
    val scrollState = rememberScrollState()
    val transition = updateTransition(cardExpanded, label = "timetableOngoingCard")
    // 折りたたみへ戻るアニメーション中も、カードが帯へ縮む様子を見せる。
    val showExpandedLayout = transition.currentState || transition.targetState

    // 閉じたら先頭（帯）へ戻す。
    LaunchedEffect(cardExpanded) {
        if (!cardExpanded) scrollState.animateScrollTo(0)
    }
    LaunchedEffect(backgroundStatus.result) {
        backgroundStatus.result?.let { mappingModel.acceptBackgroundResult(it) }
    }
    val syncing = backgroundStatus.running
    var syncError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val timetableEmpty = state.grid.isEmpty()
    var selectedCode by remember { mutableStateOf<String?>(null) }
    fun openBrowser(url: String) {
        scope.launch {
            if (!viewModel.openForegroundBrowser { BrowserIntents.open(context, url) }) {
                Toast.makeText(context, "ブラウザを開けませんでした。少し待って再試行してください。", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // 30秒ごとに現在時刻を更新し、時限境界をまたいでもハイライトが追従する
    val jst = remember { TIMETABLE_ZONE }
    val now by produceState(LocalDateTime.now(jst)) {
        while (true) {
            delay(30_000)
            value = LocalDateTime.now(jst)
        }
    }
    val today = now.dayOfWeek.value // 1=Mon..7=Sun
    // 授業中のコマ、なければ次のコマをハイライト対象にする
    val highlight = remember(state.grid, now) {
        NextClassResolver.resolveSlot(state.grid.keys, now)
    }
    val currentSlot = remember(highlight, state.grid, now) {
        highlight?.let { slot ->
            val cell = state.grid[slot.dayOfWeek to slot.period]?.firstOrNull() ?: return@let null
            val times = PeriodTimes.of(slot.period)
            CurrentSlotSummary(
                courseCode = cell.courseCode,
                name = cell.name,
                period = slot.period,
                start = times?.start,
                end = times?.end,
                ongoing = slot.isOngoing,
                room = cell.room,
                isOnline = cell.isOnline,
                remainingSeconds = if (slot.isOngoing && times != null) {
                    ClassTimelineResolver.remainingSeconds(times.end, now.toLocalTime())
                } else {
                    null
                },
            )
        }
    }
    // 同じ日の次のコマ（帯の補足に使う）。
    val nextSlotName = remember(currentSlot, state.grid, now) {
        currentSlot?.let { current ->
            ((current.period + 1)..7).firstNotNullOfOrNull { period ->
                state.grid[now.dayOfWeek.value to period]?.firstOrNull()?.let { cell ->
                    cell.name to PeriodTimes.of(period)?.start
                }
            }
        }
    }

    // 取り込み・同期・エラーが動いている/失敗しているときだけ副題をその状況に譲る。
    val statusLine = when {
        timetableImport.running -> "CLASSから時間割を取り込み中…"
        syncing -> "出欠を更新中…"
        syncError != null -> syncError.orEmpty()
        backgroundStatus.message.isNotBlank() -> backgroundStatus.message
        else -> TODAY_LABEL_FORMAT.format(now) + (highlight?.let { h ->
            " · ${h.period}限 ${if (h.isOngoing) "実施中" else "次"}"
        } ?: "")
    }

    // インライン展開を閉じる操作は 1 か所にまとめる。
    fun closeCard() {
        cardExpanded = false
        letusPickerTarget = null
        letusPickerError = null
    }

    // ホームの自動出席確認は「タイルを展開している間だけ」許可する。
    // （ホームと同じく、閉じている間は背景のモバイル確認を動かさない。）
    DisposableEffect(lifecycleOwner, homeViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME ->
                    homeViewModel.setHomeVisible(cardExpanded && !letusPickerSaving)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP ->
                    homeViewModel.setHomeVisible(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            homeViewModel.setHomeVisible(false)
        }
    }
    LaunchedEffect(cardExpanded, letusPickerTarget != null) {
        val resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        homeViewModel.setHomeVisible(
            cardExpanded && resumed && letusPickerTarget == null && !letusPickerSaving,
        )
    }

    // 実施中のコマが終わった（または消えた）らタイルは自動で閉じる。
    // ただし timeline の初期値（now == null の空タイムライン）では閉じない。
    // jstTicker が動く前の初回 emission で、開いた直後に閉じてしまうため。
    LaunchedEffect(cardExpanded, currentSlot?.ongoing, homeClassState.timeline.current) {
        val slotGone = currentSlot?.ongoing != true
        val classGone = homeClassState.timeline.now != null &&
            homeClassState.timeline.current == null
        if (cardExpanded && (slotGone || classGone)) {
            closeCard()
        }
    }

    BackHandler(enabled = cardExpanded) { closeCard() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            // 通常の「… 実施中」を出しているときだけ、副題のタップでも開閉できる。
            val statusLineOpensCard = !timetableImport.running && !syncing &&
                syncError == null && backgroundStatus.message.isBlank() &&
                highlight?.isOngoing == true
            TopAppBar(
                title = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                        modifier = Modifier.then(
                            if (statusLineOpensCard) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClickLabel = if (cardExpanded) {
                                        "実施中の授業タイルを閉じる"
                                    } else {
                                        "実施中の授業タイルを開く"
                                    },
                                ) { cardExpanded = !cardExpanded }
                            } else {
                                Modifier
                            },
                        ),
                    ) {
                        Text("時間割")
                        Text(
                            statusLine,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (syncError != null) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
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
                    if (!syncing && mappingChoices.isNotEmpty()) {
                        TextButton(onClick = { showMappings = true }) { Text("科目対応") }
                    }
                    val refreshTimetable = timetableEmpty && !syncing
                    IconButton(
                        enabled = !timetableImport.running,
                        onClick = {
                            syncError = null
                            if (refreshTimetable) {
                                if (!viewModel.retryTimetableImport()) syncError = "CLASSの確認が終わってから再試行してください"
                            } else if (syncing) viewModel.cancelAttendanceSync() else scope.launch {
                                try { viewModel.startAttendanceSync() }
                                catch (_: IllegalArgumentException) { syncError = "設定で年度を保存してください" }
                                catch (e: IllegalStateException) { syncError = e.message }
                            }
                        },
                    ) {
                        val label = when {
                            refreshTimetable -> "時間割を取得"
                            syncing -> "出欠更新を中止"
                            else -> "出欠の更新"
                        }
                        Icon(Icons.Filled.Refresh, contentDescription = label)
                    }
                    if (!syncing && backgroundStatus.authRequired) {
                        TextButton(onClick = { openBrowser(BrowserUrlPolicy.CLASS_URL) }) { Text("ログイン") }
                    }
                    IconButton(onClick = { openBrowser(BrowserUrlPolicy.CLASS_URL) }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "CLASSを開く")
                    }
                },
            )
        },
    ) { padding ->
        // AssignmentsScreen のカレンダー展開と同じ考え方で、展開時は画面全体を
        // 縦スクロールさせ、折りたたみ時は従来どおり「スクロールなしで収まる」1 画面にする。
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val viewportHeight = maxHeight

            // 折りたたみ時: 残り高さを使い、実測した高さを展開時の基準にする。
            // 展開時: その実測高さを保ち、カード分だけ画面が伸びる。
            val lockedGridHeight = with(LocalDensity.current) {
                if (latchedGridHeightPx > 0) {
                    latchedGridHeightPx.toDp()
                } else {
                    viewportHeight * EXPANDED_GRID_HEIGHT_RATIO
                }
            }

            @Composable
            fun Grid(sizing: Modifier) {
                // sizing は呼び出し側の ColumnScope（weight）で作る。
                BoxWithConstraints(
                    Modifier
                        .fillMaxWidth()
                        .then(sizing)
                        .onSizeChanged { if (it.height > 0) latchedGridHeightPx = it.height },
                ) {
                    // 画面幅から時限欄を引いた残りを6曜日で等分する。スクロールなしで全体を収める。
                    val dayWidth = (maxWidth - PERIOD_COLUMN_WIDTH) / 6
                    // ヘッダを引いた残りを7時限で等分する。
                    val rowHeight = ((maxHeight - HEADER_TOTAL_HEIGHT) / 7).coerceAtLeast(0.dp)
                    Column(Modifier.fillMaxSize()) {
                        TimetableHeader(today = today, dayWidth = dayWidth)
                        for (period in 1..7) {
                            TimetableRow(
                                period = period,
                                dayWidth = dayWidth,
                                rowHeight = rowHeight,
                                today = today,
                                state = state,
                                goals = goals,
                                highlight = highlight,
                                onSelect = { code -> selectedCode = code },
                            )
                        }
                    }
                }
            }

            val columnModifier = if (showExpandedLayout) {
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 8.dp)
                    .padding(bottom = 8.dp)
            } else {
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp)
            }

            Column(
                columnModifier,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!showExpandedLayout) {
                    currentSlot?.let { slot ->
                        CurrentSlotStrip(
                            slot = slot,
                            nextName = nextSlotName?.first,
                            nextStart = nextSlotName?.second,
                            // 実施中はインライン展開、次のコマは従来どおり詳細。
                            onOpen = {
                                if (slot.ongoing) {
                                    cardExpanded = true
                                } else {
                                    selectedCode = slot.courseCode
                                }
                            },
                        )
                    }
                } else {
                    // 帯の位置に、ホームと同じタイルを上から展開する。
                    transition.AnimatedVisibility(
                        visible = { it },
                        enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                        exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                    ) {
                        ClassCard(
                            state = homeClassState,
                            attendancePanel = homeAttendancePanel,
                            mobile = homeMobileStatus,
                            scheduleRunning = homeScheduleStatus.running,
                            canRefreshMobile = homeCanRefreshMobile,
                            onRefreshMobile = { homeViewModel.refreshMobileAttendance() },
                            campusLabel = homeCampusLabel,
                            network = homeNetwork,
                            onOpenClass = { openBrowser(BrowserUrlPolicy.CLASS_URL) },
                            onOpenLetus = ::openBrowser,
                            onRefreshNetwork = { homeViewModel.refreshNetworkStatus() },
                            onConfigureLetus = {
                                homeClassState.timeline.current?.let { current ->
                                    letusPickerError = null
                                    letusPickerSaving = false
                                    letusPickerTarget = LetusPickerTarget(
                                        courseCode = current.courseCode,
                                        courseName = current.name,
                                        academicYear = homeClassState.academicYear,
                                        currentUrl = (homeClassState.letusLink
                                            as? LetusClassLinkResolver.Result.Course)?.url,
                                    )
                                }
                            },
                            onCollapse = { closeCard() },
                        )
                    }
                }

                TimetableLegend(mode = state.colorMode)

                Grid(
                    sizing = if (showExpandedLayout) {
                        Modifier.height(lockedGridHeight)
                    } else {
                        Modifier.weight(1f)
                    },
                )

                BottomAuxRow(
                    lastFetch = lastFetch,
                    empty = timetableEmpty,
                    running = syncing,
                    onAction = {
                        syncError = null
                        if (timetableEmpty && !syncing) {
                            if (!viewModel.retryTimetableImport()) {
                                syncError = "CLASSの確認が終わってから再試行してください"
                            }
                        } else if (!syncing) {
                            scope.launch {
                                try { viewModel.startAttendanceSync() }
                                catch (_: IllegalArgumentException) { syncError = "設定で年度を保存してください" }
                                catch (e: IllegalStateException) { syncError = e.message }
                            }
                        }
                    },
                )
            }
        }

        if (timetableEmpty && timetableImport.failed && !timetableImport.running) {
            val message = if (timetableImport.authRequired) {
                "CLASSにログインしてから学生時間割表を開いてください。"
            } else {
                timetableImport.message.ifBlank { "時間割を取り込めませんでした。" }
            }
            Box(
                Modifier.fillMaxSize().padding(padding).padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(message, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { openBrowser(BrowserUrlPolicy.CLASS_URL) }) {
                            Text(if (timetableImport.authRequired) "CLASSにログイン" else "CLASSで時間割を開く")
                        }
                        Text(
                            "CLASSの「学生時間割表」を開き、取り込みプレビューから保存できます。",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }

    if (showMappings) AlertDialog(
        onDismissRequest = { showMappings = false }, title = { Text("取得科目と時間割の対応") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("保存済み出欠を反映する科目を確認してください。時間割のコマ自体は変更しません。")
            mappingChoices.forEach { choice -> TextButton(onClick = { mappingModel.confirmMapping(choice) }) { Text(choice.label + "：対応を保存") } }
            mappingMessage?.let { Text(it) }
        } }, confirmButton = { TextButton(onClick = { showMappings = false }) { Text("閉じる") } },
    )

    val pickerTarget = letusPickerTarget
    if (pickerTarget != null) {
        LetusCoursePickerDialog(
            courseCode = pickerTarget.courseCode,
            courseName = pickerTarget.courseName,
            courses = homeLetusCourses,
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
                scope.launch {
                    letusPickerSaving = true
                    letusPickerError = null
                    val result = runCatching {
                        homeViewModel.setCurrentClassLetusCourse(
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

    selectedCode?.let { code ->
        key(code) {
            val sheetState = rememberModalBottomSheetState()
            var detail by remember { mutableStateOf<CourseDetail?>(null) }
            var detailReload by remember { mutableIntStateOf(0) }
            var goalError by remember { mutableStateOf<String?>(null) }
            val scheduleStatus by viewModel.scheduleStatus.collectAsStateWithLifecycle()
            val mappings by viewModel.scheduleCourseMappings.collectAsStateWithLifecycle()
            val snapshot = scheduleStatus.snapshot
            val notices = remember(snapshot, state.grid, state.academicYear, mappings) {
                val year = state.academicYear
                val aliases = if (year > 0) mappings.entries
                    .filter { it.key.startsWith("$year:") }
                    .groupBy({ it.value }, { it.key.removePrefix("$year:") }) else emptyMap()
                val courses = state.grid.values.flatten().map {
                    ClassScheduleNoticeOrganizer.Course(
                        code = it.courseCode,
                        name = it.name,
                        officialCodeAlias = if (it.courseCode.startsWith("CLASSWEB-")) {
                            aliases[it.courseCode]?.singleOrNull()
                        } else null,
                    )
                }
                ClassScheduleNoticeOrganizer.organize(snapshot?.titles.orEmpty(), courses)
            }
            val evaluation = goals[code]?.takeIf { it.academicYear == state.academicYear }
            val rate = state.grid.values.asSequence().flatten().firstOrNull { it.courseCode == code }
                ?.effectiveRatePercent
            LaunchedEffect(lifecycleOwner, viewModel) {
                lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    viewModel.autoRefreshScheduleNotices()
                }
            }
            LaunchedEffect(detailReload, mobileConfirmations) {
                detail = viewModel.loadDetail(code)
            }

            ModalBottomSheet(
                onDismissRequest = { selectedCode = null },
                sheetState = sheetState,
            ) {
                CourseDetailSheet(
                    detail = detail,
                    onOpenSyllabus = { selectedCode = null; onOpenSyllabus(it) },
                    onOpenLetus = ::openBrowser,
                    attendanceRatePercent = if (state.academicYear > 0) rate else detail?.effectiveRatePercent,
                    attendanceGoal = evaluation?.goal,
                    scheduleNotices = {
                        CourseScheduleNotices(
                            status = scheduleStatus,
                            notices = notices.byCourse[code].orEmpty(),
                            unmatched = notices.unmatched,
                            onRefresh = {
                                if (!viewModel.refreshScheduleNotices()) {
                                    Toast.makeText(context, "すぐに更新できません。少し待って再試行してください。", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onOpenClass = { openBrowser(BrowserUrlPolicy.CLASS_URL) },
                        )
                    },
                    loadRows = viewModel::loadAttendanceRows,
                    setStatus = viewModel::setAttendanceStatus,
                    onChanged = { detailReload++ },
                    confirmationRevision = mobileConfirmations,
                    onOpenClass = { openBrowser(BrowserUrlPolicy.CLASS_URL) },
                    goalSettings = {
                        if (state.academicYear > 0) {
                            AttendanceGoalEditor(
                                totalClasses = evaluation?.goal?.totalClasses,
                                mode = evaluation?.goal?.mode?.name,
                                value = evaluation?.goal?.value,
                                resultLabel = evaluation?.result.goalLabel(),
                                onSave = { total, mode, value -> scope.launch {
                                    try {
                                        viewModel.saveGoal(code, total, mode, value)
                                        goalError = null
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        goalError = "保存できませんでした。設定データをご確認ください。"
                                    }
                                } },
                                onRemove = { scope.launch {
                                    try {
                                        viewModel.removeGoal(code)
                                        goalError = null
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        goalError = "解除できませんでした。"
                                    }
                                } },
                            )
                        } else {
                            Text("出席目標を設定するには、設定画面で年度を設定してください。")
                        }
                        goalError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    },
                )
            }
        }
    }
}

/**
 * 「いまのコマ」を 2 段に圧縮した帯。押すと [CourseDetailSheet] を開く。
 *
 * 1 段目: 状態ピル・時限と時刻・科目名・残り時間。
 * 2 段目: 教室・次のコマ。グリッドの高さを最大限残すため、これ以上は展開しない。
 */
@Composable
private fun CurrentSlotStrip(
    slot: CurrentSlotSummary,
    nextName: String?,
    nextStart: LocalTime?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer
    val secondary = onContainer.copy(alpha = 0.8f)
    val timeLabel = buildString {
        append("${slot.period}限")
        slot.start?.let { append(" ${clock(it)}") }
        slot.end?.let { append("〜${clock(it)}") }
    }
    val trailing = when {
        slot.remainingSeconds != null ->
            "あと" + ClassTimelineResolver.formatDuration(slot.remainingSeconds)
        slot.start != null -> "${clock(slot.start)}〜"
        else -> ""
    }
    val subline = buildString {
        when {
            slot.isOnline -> append("オンライン")
            !slot.room.isNullOrBlank() -> append(slot.room)
            else -> append("教室未設定")
        }
        nextName?.let {
            append("　·　次 ${it}")
            nextStart?.let { start -> append(" ${clock(start)}") }
        }
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(
                onClickLabel = if (slot.ongoing) "授業のタイルを開く" else "授業の詳細を開く",
                onClick = onOpen,
            ),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = onContainer,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    color = if (slot.ongoing) MaterialTheme.colorScheme.primary else onContainer.copy(alpha = 0.14f),
                    contentColor = if (slot.ongoing) MaterialTheme.colorScheme.onPrimary else onContainer,
                    shape = CircleShape,
                ) {
                    Text(
                        if (slot.ongoing) "実施中" else "次",
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Text(
                    timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = secondary,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    slot.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = onContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (trailing.isNotEmpty()) {
                    Text(
                        trailing,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = secondary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                if (slot.ongoing) {
                    // 展開できることを示す折りたたみ導線（CalendarFoldRow と同じ向き）。
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = secondary,
                    )
                }
            }
            Text(
                subline,
                style = MaterialTheme.typography.labelSmall,
                color = onContainer.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 凡例。実施中・次のコマ・欠席注意・今日を 1 行にまとめる。 */
@Composable
private fun TimetableLegend(mode: org.cabetus.data.settings.TimetableColorMode) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LegendItem(
            color = MaterialTheme.colorScheme.primary,
            borderColor = Color.Transparent,
            label = "実施中",
        )
        LegendItem(
            color = Color.Transparent,
            borderColor = MaterialTheme.colorScheme.primary,
            label = "次のコマ",
        )
        LegendItem(
            color = MaterialTheme.colorScheme.errorContainer,
            borderColor = MaterialTheme.colorScheme.error,
            label = "欠席注意",
        )
        LegendItem(
            color = MaterialTheme.colorScheme.secondaryContainer,
            borderColor = Color.Transparent,
            label = "今日",
        )
        Text(
            if (mode == org.cabetus.data.settings.TimetableColorMode.ATTENDANCE_RATE) "自動配色" else "手動配色",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun LegendItem(color: Color, borderColor: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color)
                .border(1.dp, borderColor, RoundedCornerShape(2.dp)),
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** 曜日ヘッダ行。時限欄と同じ幅のダミーを先頭に置いて本文と桁を揃える。高さは固定。 */
@Composable
private fun TimetableHeader(today: Int, dayWidth: Dp) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(HEADER_HEIGHT),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(PERIOD_COLUMN_WIDTH))
        DAY_LABELS.forEachIndexed { idx, label ->
            val isToday = (idx + 1) == today
            Box(
                modifier = Modifier
                    .width(dayWidth)
                    .fillMaxHeight()
                    .padding(horizontal = 1.dp, vertical = 1.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (isToday) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = TODAY_COLUMN_ALPHA * 0.5f)
                        },
                    )
                    .padding(vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                        color = if (isToday) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun TimetableRow(
    period: Int,
    dayWidth: Dp,
    rowHeight: Dp,
    today: Int,
    state: TimetableUiState,
    goals: Map<String, AttendanceGoalMonitor.Evaluation>,
    highlight: HighlightSlot?,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight),
    ) {
        PeriodLabel(period = period, rowHeight = rowHeight)
        for (dayIdx in 1..6) {
            val cells = state.grid[dayIdx to period].orEmpty()
            val isHighlightSlot = highlight?.dayOfWeek == dayIdx && highlight.period == period
            val isOngoing = isHighlightSlot && highlight?.isOngoing == true
            val isNext = isHighlightSlot && highlight?.isOngoing == false
            val risky = cells.any { cellIsRisky(it, goals) }
            TimetableCell(
                cells = cells,
                dayWidth = dayWidth,
                rowHeight = rowHeight,
                colorMode = state.colorMode,
                isToday = dayIdx == today,
                isOngoing = isOngoing,
                isNext = isNext,
                risky = risky,
                goals = goals,
                onSelect = onSelect,
            )
        }
    }
}

@Composable
private fun PeriodLabel(period: Int, rowHeight: Dp) {
    val showTimes = rowHeight >= 34.dp
    Column(
        modifier = Modifier
            .width(PERIOD_COLUMN_WIDTH)
            .height(rowHeight)
            .padding(horizontal = 1.dp, vertical = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "$period",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        if (showTimes) {
            PeriodTimes.of(period)?.let { time ->
                Text(
                    text = clock(time.start),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 9.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = clock(time.end),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 9.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * 1 コマのセル。
 *
 * 塗りは [timetableCellColors]（出席率の自動配色／科目ごとの手動配色）にそのまま従い、
 * 強調は「今」「次」「!」の枠線とバッジだけで付ける（色の塗りを上書きしない）。
 * 今日の列は下地に淡い secondaryContainer を重ねる。
 */
@Composable
private fun TimetableCell(
    cells: List<TimetableCellUi>,
    dayWidth: Dp,
    rowHeight: Dp,
    colorMode: org.cabetus.data.settings.TimetableColorMode,
    isToday: Boolean,
    isOngoing: Boolean,
    isNext: Boolean,
    risky: Boolean,
    goals: Map<String, AttendanceGoalMonitor.Evaluation>,
    onSelect: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = timetableCellColors(scheme, colorMode, cells.firstOrNull(), risky)
    val borderColor = when {
        isOngoing -> scheme.primary
        isNext -> scheme.primary
        risky -> scheme.error
        else -> Color.Transparent
    }
    val borderWidth = when {
        isOngoing -> 2.dp
        isNext || risky -> 1.dp
        else -> 0.dp
    }
    val shape = RoundedCornerShape(8.dp)
    val badge = when {
        isOngoing -> "今"
        isNext -> "次"
        risky -> "!"
        else -> null
    }

    Box(
        modifier = Modifier
            .width(dayWidth)
            .height(rowHeight)
            .padding(1.dp)
            .clip(shape)
            .background(
                if (isToday && cells.isEmpty()) {
                    scheme.secondaryContainer.copy(alpha = TODAY_CELL_ALPHA)
                } else {
                    container
                },
            )
            .then(
                if (borderWidth > 0.dp) Modifier.border(borderWidth, borderColor, shape) else Modifier,
            )
            .clickable(enabled = cells.isNotEmpty()) {
                cells.firstOrNull()?.let { onSelect(it.courseCode) }
            }
            .padding(horizontal = 3.dp, vertical = 2.dp),
    ) {
        if (cells.isEmpty()) return@Box
        val first = cells.first()
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            // バッジ行。文字サイズ拡大時もここだけは固定で確保する。
            if (badge != null) {
                Surface(
                    color = when {
                        risky && !isOngoing && !isNext -> scheme.errorContainer
                        else -> scheme.primary
                    },
                    contentColor = when {
                        risky && !isOngoing && !isNext -> scheme.onErrorContainer
                        else -> scheme.onPrimary
                    },
                    shape = RoundedCornerShape(3.dp),
                ) {
                    Text(
                        badge,
                        modifier = Modifier.padding(horizontal = 3.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 9.sp),
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Text(
                text = first.name,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 11.sp,
                ),
                fontWeight = FontWeight.SemiBold,
                color = if (risky) scheme.onErrorContainer else content,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildString {
                when {
                    first.isOnline -> append("オンライン")
                    !first.room.isNullOrBlank() -> append(first.room)
                    else -> Unit
                }
                remainingAbsences(first, goals)?.let { remaining ->
                    if (isNotEmpty()) append(" · ")
                    append(if (remaining < 0) "欠席不可" else "あと${remaining}回")
                }
                if (isNotEmpty() && cells.size > 1) append(" · ")
                if (cells.size > 1) append("ほか${cells.size - 1}")
            }
            if (meta.isNotEmpty()) {
                Text(
                    meta,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 9.sp),
                    color = if (risky) scheme.onErrorContainer.copy(alpha = 0.85f) else content.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 一番下の補助行。最終保存と取り込み／更新の導線だけを置く。 */
@Composable
private fun BottomAuxRow(
    lastFetch: Long?,
    empty: Boolean,
    running: Boolean,
    onAction: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                Icons.Filled.Schedule,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                when {
                    empty -> "時間割が未取り込みです"
                    lastFetch != null -> "最終保存 " + SAVED_AT_FORMAT.format(
                        Instant.ofEpochMilli(lastFetch).atZone(TIMETABLE_ZONE),
                    )
                    else -> "出欠は未取得です"
                },
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onAction,
                enabled = !running,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier.widthIn(min = 56.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    if (empty) "取り込み" else "更新",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** 残り欠席可能回数（注意対象のみ。3 回以上余裕がある科目は出さない）。 */
private fun remainingAbsences(
    slot: TimetableCellUi,
    goals: Map<String, AttendanceGoalMonitor.Evaluation>,
): Int? {
    val result = goals[slot.courseCode]?.result as? AttendanceGoalCalculator.Result.Computed
        ?: return null
    val remaining = result.remainingAbsences
    return if (remaining <= 2) remaining else null
}

private fun cellIsRisky(
    slot: TimetableCellUi,
    goals: Map<String, AttendanceGoalMonitor.Evaluation>,
): Boolean = remainingAbsences(slot, goals) != null

/** "HH:mm"。時限時刻の表示を 1 か所にまとめる。 */
private fun clock(time: LocalTime): String = "%02d:%02d".format(time.hour, time.minute)
