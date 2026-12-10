package org.cabetus.ui.home

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.cabetus.data.ai.AssistantContext
import org.cabetus.data.ai.AssistantRepository
import org.cabetus.data.ai.AssistantResult
import org.cabetus.data.classweb.MobileAttendanceRepository
import org.cabetus.data.local.AssignmentDao
import org.cabetus.data.local.AssignmentEntity
import org.cabetus.data.local.ClassCourseDao
import org.cabetus.data.local.MoodleCourseDao
import org.cabetus.data.local.NotificationHistoryDao
import org.cabetus.data.local.TimetableDao
import org.cabetus.data.network.NetworkMonitor
import org.cabetus.data.network.NetworkStatus
import org.cabetus.data.settings.SettingsRepository
import org.cabetus.data.weather.WeatherRepository
import org.cabetus.data.weather.WeatherSummary
import org.cabetus.domain.AttendanceGoalMonitor
import org.cabetus.domain.AttendanceRiskRow
import org.cabetus.domain.ClassSlotState
import org.cabetus.domain.ClassTimeline
import org.cabetus.domain.ClassTimelineResolver
import org.cabetus.domain.attendanceRiskRows
import org.cabetus.domain.LetusClassLinkResolver
import org.cabetus.domain.MobileAttendanceEvidence
import org.cabetus.domain.MobileAttendancePollingPolicy
import org.cabetus.domain.MobileAttendanceRefreshGate
import org.cabetus.notification.NotificationHelper
import org.cabetus.ui.browser.ClassAttendanceBackgroundController
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

data class HomeUiState(
    val dateLabel: String = "",
    val pending: List<AssignmentEntity> = emptyList(),
    val aiConfigured: Boolean = false,
    val pendingCount: Int = 0,
    val academicYear: Int = 0,
)

/**
 * ホームの授業カードが 1 つの状態として描画する値。
 *
 * 時間割タイムラインと、その実施中授業に対応する LETUS リンクは同じ入力から
 * 同じタイミングで決まるため、別々に購読せず 1 つの状態にまとめる。
 * 初期値は空のタイムライン（[HomeViewModel.timeline] の初期値）とリンクなし。
 */
data class HomeClassState(
    val timeline: ClassTimeline,
    val letusLink: LetusClassLinkResolver.Result? = null,
    val academicYear: Int = 0,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val assignmentDao: AssignmentDao,
    private val timetableDao: TimetableDao,
    private val classCourseDao: ClassCourseDao,
    private val moodleCourseDao: MoodleCourseDao,
    private val weatherRepository: WeatherRepository,
    private val assistantRepository: AssistantRepository,
    private val notificationHelper: NotificationHelper,
    private val notificationHistoryDao: NotificationHistoryDao,
    private val networkMonitor: NetworkMonitor,
    private val mobileAttendanceRepository: MobileAttendanceRepository,
    private val backgroundController: ClassAttendanceBackgroundController,
    attendanceGoalMonitor: AttendanceGoalMonitor,
) : ViewModel() {

    private val dateFmt = DateTimeFormatter.ofPattern("M月d日（E）", Locale.JAPANESE)

    /** アプリの表示・判定に使う基準タイムゾーン（日本時間）。 */
    private val zone: ZoneId = ZoneId.of("Asia/Tokyo")

    val uiState: StateFlow<HomeUiState> = combine(
        settingsRepository.settings,
        assignmentDao.observePending(),
        flow { while (true) { emit(LocalDate.now(zone)); delay(60_000) } },
    ) { settings, pending, today ->
        HomeUiState(
            dateLabel = today.format(dateFmt),
            pending = pending.take(10),
            aiConfigured = settings.ai.isConfigured && settings.notifications.dailySummary,
            pendingCount = pending.size,
            academicYear = settings.academicYear,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeUiState())

    private val jstTicker = secondTicker()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), replay = 1)

    /**
     * 今日の授業と実施中授業の残り時間。
     *
     * 画面が購読している間だけ1秒ごとに現在時刻を流し、時限境界・日付境界をまたいでも
     * 「実施中／次／終了」と残り時間が追従する。時刻は日本時間（Asia/Tokyo）を使う。
     */
    val timeline: StateFlow<ClassTimeline> = combine(
        timetableDao.observeAll(),
        classCourseDao.observeAll(),
        jstTicker,
    ) { cells, courses, now ->
        ClassTimelineResolver.resolve(
            cells = cells,
            nameByCode = courses.associate { it.code to it.name },
            now = now,
            instructorByCode = courses.associate { it.code to it.instructor },
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        ClassTimeline(
            date = LocalDate.now(zone),
            now = null,
            slots = emptyList(),
            current = null,
            next = null,
        ),
    )

    /**
     * 端末のネットワーク状態。画面表示中だけ NetworkCallback を登録する。
     * CLASS への到達性やログイン状態を判定するものではない。
     */
    private val networkRestart = MutableStateFlow(0)

    val networkStatus: StateFlow<NetworkStatus> = networkRestart
        .flatMapLatest { networkMonitor.status }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NetworkStatus.Unknown)

    private val _weather = MutableStateFlow<WeatherSummary?>(null)
    val weather: StateFlow<WeatherSummary?> = _weather.asStateFlow()

    /**
     * 背景読み取り（モバイル出席確認）の進行・要再ログイン状態。
     * ホーム表示中だけ自動更新を回す判定にも使う。
     */
    val mobileStatus = backgroundController.mobileStatus
    val scheduleStatus = backgroundController.scheduleStatus
    private fun tryRefreshScheduleNotices() {
        backgroundController.tryStartScheduleNotices()
    }

    /** ホーム画面が表示中かどうか。自動更新・タイマーの購読を表示中だけに限定する。 */
    private val homeVisible = MutableStateFlow(false)

    /** ホーム画面の表示状態を伝える。 */
    fun setHomeVisible(visible: Boolean) {
        homeVisible.value = visible
    }

    /** 手動「再確認」の要求回数。値を変えて自動確認の判定を再評価させる。 */
    private val manualRefreshNonce = MutableStateFlow(0)
    private var handledManualNonce = 0

    /** 要再ログインを検出したときのブラウザセッション（ログインで進むまで自動確認を抑止）。 */
    private var authLatchSession: Long? = null

    /**
     * 要再ログインを解消した（ブラウザセッションが進んだ）と判断した読み取りの完了時刻。
     * セッションが進んだ瞬間にラッチを外しただけでは、同じ読み取り結果が
     * 「要再ログイン」のままなので再ラッチして自動確認が再開しなくなってしまう。
     * 解消判断をした完了時刻と同じ間は再ラッチせず、次回 due で新しい読み取りを始める。
     */
    private var authLatchReleasedAt: Long? = null

    /**
     * 出席状況の手動再確認。認証切れの抑止を解除し、次に判定された時点で
     * 背景の自動読取を追い出してすぐ実行する（ブラウザ枠が空くのを待たせない）。
     */
    fun refreshMobileAttendance() {
        authLatchSession = null
        manualRefreshNonce.update { it + 1 }
    }

    /**
     * 手動「再確認」を出せるか。実行中・未接続のときは出さない。
     * 自動確認の対象コマが無くても、読み取り専用の状況確認はいつでも再実行できる。
     */
    val canRefreshMobile: StateFlow<Boolean> = combine(
        networkStatus,
        mobileStatus,
    ) { network, mobile ->
        !mobile.running && network.isKnown && network.isConnected
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /**
     * 実施中授業の出席状況（PENDING / CONFIRMED / 状況未確認）。
     *
     * CLASS モバイル出席登録の読み取り結果（[MobileAttendanceRepository.snapshot]）を、
     * 表示中のコマ・現在時刻・端末ネットワークと突き合わせて評価する。
     * 背景読み取りが「要再ログイン」を返している間（[mobileStatus] の
     * [ClassAttendanceBackgroundController.MobileStatus.authRequired]）だけ
     * [MobileAttendanceEvidence.LoginState.LOGGED_OUT] として評価し、古い読み取り結果を使わない。
     * それ以外はログイン状態を確認できていないため
     * [MobileAttendanceEvidence.LoginState.UNKNOWN] とする（設定の lastFetchResult / loggedIn から
     * ログイン切れを推測しない）。ホームで状態として出すのは
     * [MobileAttendanceEvidence.Status.CONFIRMED]（出席完了）と
     * [MobileAttendanceEvidence.Status.PENDING]（出席確認中。受付終了までの残り秒を出す）だけで、
     * 失効・非該当・受付終了（[MobileAttendanceEvidence.Status.EXPIRED]）は
     * 「状況未確認」にまとめる。未提出や残り期限を推測して表示しない。
     *
     * 評価は [timeline]（1秒ごとの現在時刻）と組み合わせているので、PENDING の残り秒は
     * 毎秒更新され、受付終了を過ぎれば EXPIRED（状況未確認）に変わる。
     * これは授業自体の残り時間（[ClassSlotState.remainingSeconds]）とは別の値である。
     */
    val campusNetworkLabel: StateFlow<String?> = combine(
        mobileAttendanceRepository.snapshot, networkStatus, timeline, mobileStatus,
    ) { snapshot, network, _, mobile ->
        org.cabetus.domain.CampusNetworkEvidence.label(snapshot, network, System.currentTimeMillis(), mobile.authRequired)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * CLASS の画面に写した授業ブロックの出席表示（画面の表示順のまま）。
     *
     * 実施中のコマの有無には依存せず、[MobileAttendanceRepository.snapshot] の
     * [org.cabetus.data.classweb.MobileAttendanceSnapshot.pageCourses] だけを評価する。
     * 現在時刻は JST ティッカーから直接取り、端末ネットワークと
     * 背景読み取りの要再ログイン状態を併せて渡す。キャッシュが失効していれば空リスト。
     */
    val attendancePanel: StateFlow<List<MobileAttendanceEvidence.PageCourseDisplay>> = combine(
        mobileAttendanceRepository.snapshot,
        jstTicker,
        networkStatus,
        mobileStatus,
    ) { snapshot, now, network, mobile ->
        MobileAttendanceEvidence.evaluatePage(
            snapshot = snapshot,
            now = now,
            currentTransport = network.transport.takeIf { network.isKnown && network.isConnected },
            currentNetworkKnown = network.isKnown && network.isConnected,
            loginState = if (mobile.authRequired) {
                MobileAttendanceEvidence.LoginState.LOGGED_OUT
            } else {
                MobileAttendanceEvidence.LoginState.UNKNOWN
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 画面表示中だけ購読する LETUS コース一覧（[classState] と共有）。 */
    val letusCourses = moodleCourseDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * ホームの授業カードの状態（タイムライン＋実施中授業の LETUS リンク＋設定年度）。
     *
     * CLASS の科目と LETUS のコースは、ユーザーが確認した対応付け
     * （[SettingsRepository.classAttendanceMappings] / [SettingsRepository.classLetusMappings]）
     * があるときだけ明示的に結ぶ。仮コード（CLASSWEB-）の科目は、出席対応から
     * 正式コードが一意に決まるときだけその正式コードで照合する（複数なら推測しない）。
     * 明示マッピングが無い場合、[LetusClassLinkResolver] は LETUS 名末尾の科目コード、
     * 次に科目名の完全一致でコースページを特定し、曖昧・不一致なら LETUS トップへ逃がす
     * （別授業を開かない）。実施中の授業が無いときは null（LETUS の導線を出さない）。
     *
     * タイムラインとリンクは同じ入力から同時に決まるので、画面では 1 状態として描画する。
     */
    val classState: StateFlow<HomeClassState> = combine(
        timeline,
        letusCourses,
        settingsRepository.settings,
        settingsRepository.classAttendanceMappings,
        settingsRepository.classLetusMappings,
    ) { classTimeline, moodleCourses, settings, attendanceMappings, letusMappings ->
        val year = settings.academicYear
        val link = classTimeline.current?.let { current ->
            val localCode = current.courseCode
            // 仮コード（CLASSWEB-）の科目は、年度内で値が一致する正式コードが
            // ちょうど 1 件のときだけその正式コードを照合に使う。複数ならローカルコードのまま。
            val officialAlias = attendanceMappings
                .filter { (key, value) -> key.startsWith("$year:") && value == localCode }
                .keys
                .map { it.removePrefix("$year:") }
                .distinct()
                .singleOrNull()
            val resolvedCode = officialAlias ?: localCode
            // 明示マッピングはローカルコードで引き、リゾルバには解決後のコードの下で渡す。
            val explicitUrl = letusMappings["$year:$localCode"]
            LetusClassLinkResolver.resolve(
                courseCode = resolvedCode,
                courseName = current.name,
                explicitUrlByCourseCode = explicitUrl?.let { mapOf(resolvedCode to it) } ?: emptyMap(),
                moodleCourses = moodleCourses.map {
                    LetusClassLinkResolver.MoodleCourseRef(id = it.id, name = it.name, url = it.url)
                },
            )
        }
        HomeClassState(
            timeline = classTimeline,
            letusLink = link,
            academicYear = year,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        HomeClassState(timeline = timeline.value, letusLink = null),
    )

    /**
     * 実施中授業の LETUS コース対応付けを、現在の設定年度に対して保存する。
     * [url] が null ならその科目の対応付けだけを削除する。
     * 呼び出し側は対象の [courseCode] を引数で渡す（実施中のコマが変わっても保存先が
     * ぶれないよう、画面側で対象コードを捕捉してから呼ぶ）。
     */
    suspend fun setCurrentClassLetusCourse(year: Int, courseCode: String, url: String?) {
        settingsRepository.saveClassLetusMapping(year, courseCode, url)
    }

    suspend fun openForegroundBrowser(launch: () -> Boolean): Boolean =
        backgroundController.openForeground(launch)

    val unreadCount: StateFlow<Int> = notificationHistoryDao.observeUnreadCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /**
     * 出席目標の危険科目（通知と同じ判定をホームにも出す）。
     *
     * [AttendanceGoalMonitor.evaluations] と時間割・設定年度を合成し、年度一致・時間割に
     * 存在する科目・残り欠席可能回数 2 以下だけを残り回数の昇順（同数はコード順）で返す。
     * 科目名は時間割の名称、空なら科目コード。ここでは通知を出さず、既存の通知判定も変えない。
     */
    val attendanceRisks: StateFlow<List<AttendanceRiskRow>> = combine(
        attendanceGoalMonitor.evaluations,
        timetableDao.observeAll(),
        settingsRepository.settings,
    ) { evaluations, cells, settings ->
        attendanceRiskRows(evaluations, cells, settings.academicYear)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _aiState = MutableStateFlow<AiCardState>(AiCardState.Idle)
    val aiState: StateFlow<AiCardState> = _aiState.asStateFlow()

    init {
        // 天気を取得
        viewModelScope.launch {
            val campus = settingsRepository.current().campus
            _weather.value = weatherRepository.getWeather(campus)
        }
        // AIサマリのキャッシュを反映
        viewModelScope.launch {
            val (date, text) = settingsRepository.dailySummaryCache.first()
            val todayKey = LocalDate.now().toString()
            if (date == todayKey && text.isNotBlank()) {
                _aiState.value = AiCardState.Loaded(text)
            }
        }
        // ホーム表示中だけ、実施中コマ／直前に始まるコマの出席確認を自動で読み取る。
        // 非表示時は timeline / networkStatus を購読しない（1秒タイマーを動かさない）。
        // 時間割が未登録の間は、変更通知の自動読取でブラウザ枠を先取りしない
        // （初回の時間割取り込みを優先する）。時間割が登録されれば従来どおり動作する。
        viewModelScope.launch {
            // 直前に起動に失敗したキーとその時刻。ゲートを消費せずに再試行を間引くためのローカル記録。
            var lastFailedKey: String? = null
            var lastFailedAt = 0L
            // 直前に起動したキー。次回の間隔を「完了時刻」から数えるために覚えておく。
            var activeRunKey: String? = null
            // 同じキーでは間隔を空ける。実際に起動・完了した時点で記録する。
            val refreshGate = MobileAttendanceRefreshGate()

            // 読み取りは WebView 巡回で数十秒かかる。開始時刻ではなく完了時刻を次回の起点に
            // しないと、60秒かかった読み取りの直後にまた起動してブラウザ枠を占有し続ける。
            launch {
                var wasRunning = mobileStatus.value.running
                mobileStatus.collect { status ->
                    if (wasRunning && !status.running) {
                        activeRunKey?.let { key ->
                            refreshGate.markCompleted(key, SystemClock.elapsedRealtime())
                            activeRunKey = null
                        }
                    }
                    wasRunning = status.running
                }
            }

            homeVisible
                .flatMapLatest { visible ->
                    if (visible) {
                        combine(
                            timeline,
                            networkStatus,
                            timetableDao.observeAll()
                                .map { it.isNotEmpty() }
                                .distinctUntilChanged(),
                            manualRefreshNonce,
                        ) { classTimeline, network, hasTimetable, manualNonce ->
                            AutoRefreshInput(classTimeline, network, hasTimetable, manualNonce)
                        }
                    } else {
                        emptyFlow<AutoRefreshInput>()
                    }
                }
                .collect { (classTimeline, network, hasTimetable, manualNonce) ->
                    if (!homeVisible.value) return@collect
                    if (!network.isKnown || !network.isConnected) return@collect

                    val session = backgroundController.browserSession.value
                    val mobile = mobileStatus.value
                    val manualPending = manualNonce != handledManualNonce
                    // 手動の「再確認」は時間割が未登録・時刻が未確定でも受け付ける（自動だけを抑止する）。
                    // ここで落とすと、読み取り専用の再確認ボタンが見えているのに無反応になる。
                    if (!hasTimetable && !manualPending) return@collect
                    // 認証切れの抑止はブラウザセッションが進む（ログイン成立）まで保持する。
                    // セッションが進んだら抑止を解き、待たずに次の自動確認を許可する。
                    // ただし同じ読み取り結果（completedAt が同じ）の間は再ラッチしない。
                    if (authLatchSession != null && authLatchSession != session) {
                        authLatchSession = null
                        authLatchReleasedAt = mobile.completedAt
                        refreshGate.reset()
                        lastFailedKey = null
                    }
                    // 手動再確認は抑止を解いてすぐ実行できるようにする。
                    if (manualPending) authLatchSession = null
                    if (!manualPending && mobile.authRequired && authLatchSession == null &&
                        mobile.completedAt != authLatchReleasedAt
                    ) {
                        authLatchSession = session
                    }
                    val authLatched = mobile.authRequired &&
                        authLatchSession != null && authLatchSession == session

                    // 実施中、または開始15分前から出席受付が開くコマを対象にする。
                    val slot = autoCheckTargetSlot(classTimeline)
                    // 時刻未確定（timeline の初期値 now = null）の間は自動では開始しない。
                    // ここで待たないと、ダミー初期値がブラウザ枠を先取りして時間割の読込を妨げる。
                    // 手動の再確認だけは時刻が分からなくても実行できるようにする。
                    val nowDateTime = classTimeline.now
                    if (!manualPending && nowDateTime == null) return@collect
                    // 対象コマの今わかっている状態で次の確認間隔を変える
                    // （受付開始前後は短く、出席完了後は長く）。
                    val status = if (slot == null || nowDateTime == null) {
                        MobileAttendanceEvidence.Status.NONE
                    } else {
                        MobileAttendanceEvidence.evaluate(
                            snapshot = mobileAttendanceRepository.snapshot.value,
                            now = nowDateTime,
                            dayOfWeek = classTimeline.date.dayOfWeek.value,
                            period = slot.period,
                            courseCode = slot.courseCode,
                            currentTransport = network.transport,
                            currentNetworkKnown = true,
                            loginState = if (mobile.authRequired) {
                                MobileAttendanceEvidence.LoginState.LOGGED_OUT
                            } else {
                                MobileAttendanceEvidence.LoginState.UNKNOWN
                            },
                        ).status
                    }
                    // ブラウザセッション・手動要求回数はキーに含めない。含めると、ブラウザの開閉や
                    // SSO の往復のたびに間隔がリセットされ、読み取りが連続起動してブラウザ枠を
                    // 占有し続ける（時間割の更新・取り込みができない原因）。
                    val key = MobileAttendancePollingPolicy.autoRefreshKey(
                        date = classTimeline.date,
                        slot = slot,
                        transport = network.transport,
                    )
                    val baseInterval = slot?.let { s ->
                        // 時刻未確定のときは対象コマの状態が分からないので既定間隔でよい。
                        nowDateTime?.let { MobileAttendancePollingPolicy.intervalMs(s, it, status) }
                    } ?: AUTO_REFRESH_THROTTLE_MS
                    // 失敗が続くときは少し長めに空ける（CLASS 側の一時エラーで連打しない）。
                    val interval = if (mobile.failed && !mobile.authRequired) {
                        maxOf(baseInterval, MobileAttendancePollingPolicy.FAILURE_BACKOFF_MS)
                    } else {
                        baseInterval
                    }
                    val nowElapsed = SystemClock.elapsedRealtime()
                    val due = (slot != null || manualPending) && !authLatched &&
                        (manualPending || refreshGate.isDue(key, nowElapsed, interval))

                    if (due) {
                        if (manualPending) {
                            // 手動の再確認は背景の自動読取（変更通知など）を追い出して即実行する。
                            // ここで待たせると利用者の操作が「実行できない」ように見える。
                            if (backgroundController.startMobileAttendanceManual()) {
                                handledManualNonce = manualNonce
                                activeRunKey = key
                                // 認証ラッチは「要再ログイン」を確認している間だけ保持する。
                                // beginMobileAttendance が authRequired を下ろすため、
                                // ここでの無条件なラッチは不要（下ろし忘れるとセッション前進で誤ってリセットする）。
                                refreshGate.markStarted(key, SystemClock.elapsedRealtime())
                            }
                            return@collect
                        }
                        // ブラウザ枠が空くのを待つ（次の1秒 emission で再評価される）。
                        if (backgroundController.isBrowserBusy) return@collect
                        // 起動に失敗した直後は、同じキーで毎秒繰り返さない（ゲートは消費しない）。
                        val recentlyFailed = lastFailedKey == key &&
                            nowElapsed - lastFailedAt < MobileAttendancePollingPolicy.FAILURE_BACKOFF_MS
                        if (recentlyFailed) return@collect
                        if (backgroundController.tryStartMobileAttendance()) {
                            // 実際に起動できたときだけゲートを消費する。
                            refreshGate.markStarted(key, nowElapsed)
                            activeRunKey = key
                            // ラッチは「要再ログイン」を確認している間だけ保持する。
                            if (mobile.authRequired) authLatchSession = session
                        } else {
                            lastFailedKey = key
                            lastFailedAt = nowElapsed
                        }
                        // 起動できなかった場合も、変更通知にブラウザ枠を渡さず次の emission で再試行する。
                        return@collect
                    }
                    // モバイル出席確認が対象・due でないときだけ変更通知を読む。
                    // 時間割が無い間は変更通知で枠を先取りしない（初回取り込みを優先）。
                    if (hasTimetable) tryRefreshScheduleNotices()
                }
        }
    }

    fun refreshWeather() {
        viewModelScope.launch {
            val campus = settingsRepository.current().campus
            _weather.value = weatherRepository.getWeather(campus)
        }
    }

    /** ネットワーク状態を取り直す（NetworkCallback を登録し直して現在値を再取得）。 */
    fun refreshNetworkStatus() {
        networkRestart.update { it + 1 }
    }

    fun generateSummary() {
        viewModelScope.launch {
            _aiState.value = AiCardState.Loading
            val settings = settingsRepository.current()
            if (!settings.ai.isConfigured || !settings.notifications.dailySummary) {
                _aiState.value = AiCardState.NotConfigured
                return@launch
            }
            val state = uiState.value
            val timeline = timeline.value
            val context = AssistantContext(
                dateLabel = timeline.date.format(dateFmt),
                todayClasses = timeline.slots.map {
                    "${it.period}限 ${it.name}${it.room?.let { r -> "（$r）" } ?: ""}"
                },
                pendingAssignments = state.pending.take(8).map {
                    "${it.courseName} ${it.title}（${NotificationHelper.formatDeadline(it.deadline)}）"
                },
                weather = _weather.value?.let { "${it.label} ${it.currentTemp?.toInt() ?: ""}℃" },
            )
            when (val result = assistantRepository.generate(settings.ai, context)) {
                is AssistantResult.Success -> {
                    _aiState.value = AiCardState.Loaded(result.text)
                    settingsRepository.setDailySummaryCache(LocalDate.now().toString(), result.text)
                }

                is AssistantResult.Error -> _aiState.value = AiCardState.Error(result.message)
                AssistantResult.NotConfigured -> _aiState.value = AiCardState.NotConfigured
            }
        }
    }

    /**
     * 秒境界に合わせて現在時刻を流す。残り時間表示が1秒ごとに正しく減るようにし、
     * 端末の時刻変更・日付跨ぎにも追従する。時刻は日本時間（Asia/Tokyo）で流す。
     */
    private fun secondTicker(): Flow<LocalDateTime> = flow {
        while (true) {
            val now = LocalDateTime.now(zone)
            emit(now)
            val sleepMs = 1_000L - (now.nano / 1_000_000L)
            delay(sleepMs.coerceIn(1L, 1_000L))
        }
    }

    internal companion object {
        /**
         * 対象コマが決まらないときの自動確認の間隔（3分）。
         * コマが決まっている間は [MobileAttendancePollingPolicy] が状態に応じた間隔を返す。
         */
        const val AUTO_REFRESH_THROTTLE_MS = 180_000L

        /** 授業開始の何秒前から出席確認を自動で試すか（CLASS は約10分前から受付）。 */
        const val PRE_CLASS_WINDOW_SECONDS = 15 * 60L

        /**
         * 自動出席確認の対象コマ。
         *
         * 実施中のコマがあればそれを、無ければ開始まで [PRE_CLASS_WINDOW_SECONDS] 以内の
         * 次のコマを返す（開始時刻ちょうども含む）。時刻未確定（[ClassTimeline.now] が null）や
         * 対象外なら null。
         */
        fun autoCheckTargetSlot(timeline: ClassTimeline): ClassSlotState? {
            timeline.current?.let { return it }
            val now = timeline.now ?: return null
            val next = timeline.next ?: return null
            val start = next.start ?: return null
            val secondsUntilStart = ClassTimelineResolver.secondsUntil(start, now.toLocalTime())
            return next.takeIf { secondsUntilStart <= PRE_CLASS_WINDOW_SECONDS }
        }
    }
}

/** ホーム表示中の自動確認 combine の入力。 */
private data class AutoRefreshInput(
    val timeline: ClassTimeline,
    val network: NetworkStatus,
    val hasTimetable: Boolean,
    val manualNonce: Int,
)

sealed interface AiCardState {
    data object Idle : AiCardState
    data object Loading : AiCardState
    data class Loaded(val text: String) : AiCardState
    data class Error(val message: String) : AiCardState
    data object NotConfigured : AiCardState
}
