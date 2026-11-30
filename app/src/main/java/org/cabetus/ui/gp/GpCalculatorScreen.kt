package org.cabetus.ui.gp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.cabetus.domain.GpCalculator
import org.cabetus.domain.GpCalculator.Grade
import org.cabetus.ui.theme.CabetusTheme
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode

private val HUNDRED: BigDecimal = BigDecimal.valueOf(100)
private const val DEFAULT_TARGET_GP = 2
private const val DEFAULT_MAX = "100"
private val TARGET_GPS = listOf(4, 3, 2, 1)

/** 評価レールのトラック幅（ラベルはこの右側に置く）。 */
private val RAIL_TRACK_WIDTH = 36.dp

/** 狭い画面で評価レール全体を詰める幅。 */
private val COMPACT_RAIL_WIDTH = 56.dp

/** 狭い画面で入力欄を圧迫しないための、トラックと目盛りラベルの詰めた幅。 */
private val COMPACT_TRACK_WIDTH = 26.dp
private val COMPACT_LABEL_INSET = 30.dp

/** レール幅がこれ未満なら目盛りラベルを省き、棒と罫線だけを残す。 */
private val RAIL_COMPACT_BREAKPOINT = 400.dp

/** レールの高さがこれ未満なら目盛りラベルを省き、棒と罫線だけを残す。 */
private val RAIL_LABEL_MIN_HEIGHT = 160.dp

/** レールの目盛り。threshold は点数（上端が 100、下端が 0）。 */
private data class RailMark(val label: String, val threshold: Int)

private val RAIL_MARKS = listOf(
    RailMark("S", 100),
    RailMark("90", 90),
    RailMark("80", 80),
    RailMark("70", 70),
    RailMark("60", 60),
    RailMark("D", 0),
)
private const val NUMERIC_INPUT_LIMIT = 16
private val DECIMAL_INPUT = Regex("-?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)")
private val COUNT_INPUT = Regex("-?[0-9]+")

private enum class GpMode { PREDICT, REQUIRE }

/**
 * 画面で編集中の1項目。数値は入力途中の文字列のまま保持し、計算時にだけ解釈する。
 * 数値の不正を画面の入力欄で勝手に消さないため、0%の項目も含めて文字列で持つ。
 */
private data class GpItemInput(
    val id: Long,
    val name: String,
    val weight: String,
    val score: String,
    val max: String,
    val isAttendance: Boolean = false,
    val total: String = "",
    val completed: String = "0",
    val present: String = "0",
    val expected: String = "",
)

private data class TargetOption(
    val id: Long,
    val name: String,
    val weight: BigDecimal,
)

private fun initialGpItems(): List<GpItemInput> = listOf(
    GpItemInput(
        id = 1L,
        name = "出席",
        weight = "",
        score = "",
        max = "",
        isAttendance = true,
        total = "",
        completed = "0",
        present = "0",
        expected = "",
    ),
    GpItemInput(id = 2L, name = "中間", weight = "", score = "", max = DEFAULT_MAX),
    GpItemInput(id = 3L, name = "期末", weight = "", score = "", max = DEFAULT_MAX),
    GpItemInput(id = 4L, name = "課題", weight = "", score = "", max = DEFAULT_MAX),
)

/** 入力値を保存し、画面回転やプロセス再生成後も復元する。 */
private val GpItemListSaver: Saver<List<GpItemInput>, Any> = listSaver<List<GpItemInput>, Any>(
    save = { rows ->
        rows.map { row ->
            arrayListOf<Any>(
                row.id,
                row.name,
                row.weight,
                row.score,
                row.max,
                row.isAttendance,
                row.total,
                row.completed,
                row.present,
                row.expected,
            )
        }
    },
    restore = { saved ->
        val restored = saved.mapNotNull { entry ->
            val values = entry as? List<*> ?: return@mapNotNull null
            val id = (values.getOrNull(0) as? Number)?.toLong() ?: return@mapNotNull null
            GpItemInput(
                id = id,
                name = values.getOrNull(1) as? String ?: "",
                weight = values.getOrNull(2) as? String ?: "",
                score = values.getOrNull(3) as? String ?: "",
                max = values.getOrNull(4) as? String ?: DEFAULT_MAX,
                isAttendance = values.getOrNull(5) as? Boolean ?: false,
                total = values.getOrNull(6) as? String ?: "",
                completed = values.getOrNull(7) as? String ?: "0",
                present = values.getOrNull(8) as? String ?: "0",
                expected = values.getOrNull(9) as? String ?: "",
            )
        }
        restored.takeIf { it.isNotEmpty() }
    },
)

private fun GpItemInput.displayName(): String =
    name.trim().ifBlank { if (isAttendance) "出席" else "名称未設定の項目" }

private fun parseWeight(text: String): BigDecimal? {
    val trimmed = text.trim()
    val value = if (trimmed.isEmpty()) BigDecimal.ZERO else parseDecimal(trimmed) ?: return null
    return value.takeIf { it.signum() >= 0 && it <= HUNDRED }
}

private fun formatDecimal(value: BigDecimal): String =
    value.stripTrailingZeros().toPlainString()

/**
 * 他の項目の比重から、この項目を合計100%ちょうどにする比重を求める。
 *
 * 空欄の比重は0%として扱う。他の比重が不正、他の合計が100%以上、
 * 提案が入力上限を超える、または現在値と同じ数値なら提案しない。
 * 現在値が不正でも提案を返し、明示的な操作で置き換えられるようにする。
 */
internal fun suggestRemainingWeight(
    currentWeight: String,
    otherWeights: Iterable<String>,
): String? {
    var othersSum = BigDecimal.ZERO
    for (other in otherWeights) {
        val weight = parseWeight(other) ?: return null
        othersSum = othersSum.add(weight)
        if (othersSum >= HUNDRED) return null
    }

    val suggestion = HUNDRED.subtract(othersSum)
    val formatted = formatDecimal(suggestion)
    if (formatted.length > NUMERIC_INPUT_LIMIT) return null

    val current = parseWeight(currentWeight)
    if (current != null && current.compareTo(suggestion) == 0) return null
    return formatted
}

private fun gradeForGp(gp: Int): Grade = when (gp) {
    4 -> Grade.S
    3 -> Grade.A
    2 -> Grade.B
    else -> Grade.C
}

private fun parseDecimal(text: String): BigDecimal? =
    text.takeIf(DECIMAL_INPUT::matches)?.toBigDecimalOrNull()

// 全角数字は受け付けるが、符号や小数点などを削って別の値に変えない。
private fun normalizeNumber(input: String): String = buildString(input.length) {
    for (char in input) {
        append(when (char) {
            in '０'..'９' -> '0' + (char - '０')
            '．' -> '.'
            '－', '−' -> '-'
            else -> char
        })
    }
}

private fun parseCountField(
    text: String,
    label: String,
    field: String,
    issues: MutableList<String>,
    min: Int,
    max: Int,
): Int? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) {
        issues += "「$label」の${field}を入力してください。"
        return null
    }
    val value = trimmed.takeIf(COUNT_INPUT::matches)?.toIntOrNull()
    if (value == null) {
        issues += "「$label」の${field}は整数で入力してください。"
        return null
    }
    if (value < min || value > max) {
        issues += "「$label」の${field}は${min}〜${max}回の範囲で入力してください。"
        return null
    }
    return value
}

private fun parseDecimalField(
    text: String,
    label: String,
    field: String,
    issues: MutableList<String>,
    mustBePositive: Boolean,
): BigDecimal? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) {
        issues += "「$label」の${field}を入力してください。"
        return null
    }
    val value = parseDecimal(trimmed)
    if (value == null) {
        issues += "「$label」の${field}は数値で入力してください。"
        return null
    }
    if (mustBePositive && value.signum() <= 0) {
        issues += "「$label」の${field}は0より大きい数値で入力してください。"
        return null
    }
    if (!mustBePositive && value.signum() < 0) {
        issues += "「$label」の${field}は0以上で入力してください。"
        return null
    }
    return value
}

private fun buildAttendance(
    row: GpItemInput,
    label: String,
    isReverseTarget: Boolean,
    issues: MutableList<String>,
): GpCalculator.Attendance? {
    val total = parseCountField(
        row.total,
        label,
        "授業総回数（公休を除く）",
        issues,
        min = 1,
        max = 200,
    )
    val completed = parseCountField(
        row.completed,
        label,
        "終了済み回数",
        issues,
        min = 0,
        max = 200,
    )
    val present = parseCountField(
        row.present,
        label,
        "出席済み回数",
        issues,
        min = 0,
        max = 200,
    )
    if (total == null || completed == null || present == null) return null

    if (completed > total) {
        issues += "「$label」の終了済み回数は授業総回数（${total}回）以下で入力してください。"
        return null
    }
    if (present > completed) {
        issues += "「$label」の出席済み回数は終了済み回数（${completed}回）以下で入力してください。"
        return null
    }

    val remaining = total - completed
    val expected = when {
        isReverseTarget -> null
        row.expected.isBlank() && remaining == 0 -> 0
        row.expected.isBlank() -> {
            issues += "「$label」の今後出席見込みを入力してください（残り${remaining}回）。"
            null
        }

        else -> parseCountField(
            row.expected,
            label,
            "今後出席見込み",
            issues,
            min = 0,
            max = remaining,
        )
    }

    if (!isReverseTarget && expected == null) return null
    return GpCalculator.Attendance(
        total = total,
        completed = completed,
        present = present,
        expectedAdditional = expected,
    )
}

private data class BuildOutcome(
    val items: List<GpCalculator.Item>,
    val issues: List<String>,
    val weightSum: BigDecimal?,
)

/**
 * 画面入力を [GpCalculator] のモデルへ変換する。
 *
 * 比重が空欄なら0%として扱い、0%の項目の得点・出席入力は一切参照しない。
 * 出席行は正の比重のとき必ず出席モデルとして組み立て、組み立てられない場合は
 * 通常項目へ読み替えず計算を止める。
 */
private fun buildOutcome(
    rows: List<GpItemInput>,
    mode: GpMode,
    targetId: Long,
): BuildOutcome {
    val issues = mutableListOf<String>()
    val items = mutableListOf<GpCalculator.Item>()
    var weightSum = BigDecimal.ZERO
    var weightsComplete = true

    rows.forEach { row ->
        val label = row.displayName()
        val weight = parseWeight(row.weight)
        if (weight == null) {
            issues += "「$label」の比重は0〜100の数値で入力してください。"
            weightsComplete = false
            // 行と項目の対応が崩れないよう、計算に使われないプレースホルダーを入れる。
            items += GpCalculator.Item(BigDecimal.ZERO, null, null, null)
            return@forEach
        }
        weightSum = weightSum.add(weight)

        val isReverseTarget = mode == GpMode.REQUIRE && row.id == targetId

        if (row.isAttendance) {
            if (weight.signum() == 0) {
                // 0%なので出席の入力は参照しない。通常項目としても扱わない。
                items += GpCalculator.Item(weight, null, null, null)
                return@forEach
            }
            val attendance = buildAttendance(row, label, isReverseTarget, issues)
            if (attendance != null) {
                items += GpCalculator.Item(weight, null, null, attendance)
            } else {
                // 出席モデルを作れない行は通常項目として流さない。対応だけ保つ。
                items += GpCalculator.Item(weight, null, null, null)
            }
            return@forEach
        }

        if (weight.signum() == 0) {
            items += GpCalculator.Item(weight, null, null, null)
            return@forEach
        }

        val score = if (isReverseTarget) {
            // 逆算対象の得点は GpCalculator.required が参照しない。
            null
        } else {
            parseDecimalField(row.score, label, "得点", issues, mustBePositive = false)
        }
        val max = parseDecimalField(row.max, label, "満点", issues, mustBePositive = true)
        if (score != null && max != null && score > max) {
            issues += "「$label」の得点は満点（${formatDecimal(max)}点）以下で入力してください。"
        }
        items += GpCalculator.Item(weight, score, max, null)
    }

    if (weightsComplete) {
        if (weightSum.compareTo(HUNDRED) != 0) {
            issues += "比重の合計が100%になっていません（現在 ${formatDecimal(weightSum)}%）。" +
                "空欄の比重は0%として扱います。"
        }
    } else {
        issues += "比重の合計を計算できません。すべての比重を確認してください。"
    }

    if (mode == GpMode.REQUIRE) {
        val hasPositive = rows.any { row ->
            val weight = parseWeight(row.weight)
            weight != null && weight.signum() > 0
        }
        if (!hasPositive) {
            issues += "逆算するには、比重が0%より大きい項目が1つ必要です。"
        }
    }

    return BuildOutcome(
        items = items,
        issues = issues.distinct(),
        weightSum = weightSum.takeIf { weightsComplete },
    )
}
/** 表示用の寄与（レールと凡例で共有）。 */
private data class Segment(
    val name: String,
    val points: BigDecimal,
    val color: Color,
)

/** 目標GPの点数（REQUIRE の破線用）。 */
private fun targetScore(targetGp: Int): BigDecimal =
    BigDecimal.valueOf(gradeForGp(targetGp).minimum.toLong())

/** 各項目の獲得点（0〜100換算）を色付きで返す。 */
@Composable
private fun contributionSegments(
    items: List<GpCalculator.Item>,
    names: List<String>,
): List<Segment> {
    val palette = CabetusTheme.colors.chartSegments
    val segments = mutableListOf<Segment>()
    items.forEachIndexed { index, item ->
        val weight = item.weight ?: return@forEachIndexed
        if (weight.signum() <= 0) return@forEachIndexed
        val point = run {
            val attendance = item.attendance
            if (attendance != null) {
                val total = BigDecimal.valueOf(attendance.total.toLong())
                if (total.signum() == 0) return@forEachIndexed
                val attended = BigDecimal.valueOf(
                    (attendance.present + (attendance.expectedAdditional ?: 0)).toLong(),
                )
                weight.multiply(attended).divide(total, 4, RoundingMode.HALF_UP)
            } else {
                val score = item.score ?: return@forEachIndexed
                val max = item.max?.takeIf { it.signum() > 0 } ?: return@forEachIndexed
                weight.multiply(score).divide(max, 4, RoundingMode.HALF_UP)
            }
        }
        segments += Segment(
            name = names.getOrNull(index)?.takeIf { it.isNotBlank() } ?: "項目${index + 1}",
            points = point.max(BigDecimal.ZERO),
            color = if (palette.isEmpty()) Color.Unspecified else palette[index % palette.size],
        )
    }
    return segments
}

/** 項目インデックス固定のグラフ色（seg-1..6 を循環）。 */
@Composable
private fun chartColorFor(index: Int, fallback: Color = Color.Unspecified): Color {
    val palette = CabetusTheme.colors.chartSegments
    if (palette.isEmpty()) return fallback
    return palette[index % palette.size]
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GpCalculatorScreen(
    onBack: () -> Unit,
    attendanceImport: @Composable (onApply: (present: Int, completed: Int) -> Unit) -> Unit = {},
) {
    var rows by rememberSaveable(stateSaver = GpItemListSaver) {
        mutableStateOf(initialGpItems())
    }
    var nextId by rememberSaveable { mutableStateOf(5L) }
    var modeName by rememberSaveable { mutableStateOf(GpMode.PREDICT.name) }
    var targetGp by rememberSaveable { mutableStateOf(DEFAULT_TARGET_GP) }
    var targetId by rememberSaveable { mutableStateOf(-1L) }
    var editingId by rememberSaveable { mutableStateOf(-1L) }
    val contentScroll = rememberScrollState()
    val scrollScope = rememberCoroutineScope()

    val mode = GpMode.entries.firstOrNull { it.name == modeName } ?: GpMode.PREDICT
    val positiveTargets = rows.filter { row ->
        parseWeight(row.weight)?.signum() == 1
    }
    val effectiveTargetId = targetId
        .takeIf { id -> positiveTargets.any { it.id == id } }
        ?: positiveTargets.firstOrNull()?.id
        ?: -1L
    LaunchedEffect(mode, effectiveTargetId) {
        if (mode == GpMode.REQUIRE) targetId = effectiveTargetId
    }
    val targetRow = rows.firstOrNull { it.id == effectiveTargetId }
    val targetOptions = positiveTargets.map { row ->
        TargetOption(
            id = row.id,
            name = row.displayName(),
            weight = parseWeight(row.weight) ?: BigDecimal.ZERO,
        )
    }
    val goalGrade = gradeForGp(targetGp)
    val targetIndex = rows.indexOfFirst { it.id == effectiveTargetId }

    val outcome = remember(rows, mode, effectiveTargetId) {
        buildOutcome(rows, mode, effectiveTargetId)
    }
    val prediction = if (outcome.issues.isEmpty() && mode == GpMode.PREDICT) {
        GpCalculator.predict(outcome.items)
    } else {
        null
    }
    val requirement = if (
        outcome.issues.isEmpty() &&
        mode == GpMode.REQUIRE &&
        targetIndex >= 0
    ) {
        GpCalculator.required(outcome.items, targetIndex, goalGrade)
    } else {
        null
    }
    val calculationIssue = when {
        outcome.issues.isNotEmpty() -> null
        mode == GpMode.PREDICT && prediction == null ->
            "予想GPを計算できませんでした。入力内容を確認してください。"

        mode == GpMode.REQUIRE && targetIndex < 0 ->
            "逆算する項目を選択してください。"

        mode == GpMode.REQUIRE && requirement == null ->
            "必要値を計算できませんでした。入力内容を確認してください。"

        else -> null
    }
    val issues = outcome.issues + listOfNotNull(calculationIssue)
    val targetMax = targetRow
        ?.takeUnless { it.isAttendance }
        ?.max
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.toBigDecimalOrNull()

    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val compactScreen = screenWidthDp < RAIL_COMPACT_BREAKPOINT.value
    val names = rows.map { it.displayName() }
    val segments = contributionSegments(outcome.items, names)
    val impossible = requirement == GpCalculator.Requirement.Impossible

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text("GP電卓")
                        Text(
                            if (mode == GpMode.PREDICT) "予想GP" else "目標から逆算",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(contentScroll)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WeightSummaryBar(weightSum = outcome.weightSum, rows = rows)

            ModeSelector(
                mode = mode,
                onModeChange = { next ->
                    val switching = next != mode
                    modeName = next.name
                    // 明示的に逆算へ切り替えたときだけ先頭へ戻す（入力変更では動かさない）。
                    if (switching && next == GpMode.REQUIRE) {
                        scrollScope.launch { contentScroll.animateScrollTo(0) }
                    }
                },
            )

            // 逆算の条件は結果より上に置き、一覧をスクロールしなくても選べるようにする。
            if (mode == GpMode.REQUIRE) {
                RequirementSettingsCard(
                    targetOptions = targetOptions,
                    selectedId = effectiveTargetId,
                    targetGp = targetGp,
                    onSelectTarget = { targetId = it },
                    onSelectGp = { targetGp = it },
                )
            }

            ResultCard(
                mode = mode,
                prediction = prediction,
                requirement = requirement,
                targetGp = targetGp,
                targetName = targetRow?.displayName() ?: "対象項目",
                targetMax = targetMax,
            )

            // 左に入力項目、右に評価レール。verticalScroll 配下でも親の高さが
            // 無限にならないよう、IntrinsicSize.Max で入力リストの高さに揃える。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max)
                    .heightIn(min = 300.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ItemList(
                    rows = rows,
                    mode = mode,
                    targetId = effectiveTargetId,
                    segments = segments,
                    onEdit = { editingId = it },
                    onAdd = {
                        val id = nextId
                        nextId = nextId + 1L
                        rows = rows + GpItemInput(
                            id = id,
                            name = "追加項目",
                            weight = "",
                            score = "",
                            max = DEFAULT_MAX,
                        )
                        editingId = id
                    },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                GradeRail(
                    segments = segments,
                    total = prediction?.score,
                    target = if (mode == GpMode.REQUIRE) targetScore(targetGp) else null,
                    impossible = impossible,
                    compact = compactScreen,
                    modifier = Modifier
                        .width(if (compactScreen) COMPACT_RAIL_WIDTH else 80.dp)
                        .fillMaxHeight(),
                )
            }

            if (segments.isNotEmpty()) {
                LegendRow(segments = segments)
            }

            if (issues.isNotEmpty()) {
                IssuesCard(issues)
            }

            NotesCard()
            Spacer(Modifier.height(12.dp))
        }
    }

    val editingRow = rows.firstOrNull { it.id == editingId }
    if (editingRow != null) {
        val weightSuggestion = suggestRemainingWeight(
            currentWeight = editingRow.weight,
            otherWeights = rows.asSequence()
                .filter { it.id != editingRow.id }
                .map { it.weight }
                .asIterable(),
        )
        ItemEditorDialog(
            item = editingRow,
            isTarget = mode == GpMode.REQUIRE && editingRow.id == effectiveTargetId,
            mode = mode,
            weightSuggestion = weightSuggestion,
            onChange = { updated ->
                rows = rows.map { if (it.id == updated.id) updated else it }
            },
            onDelete = if (editingRow.isAttendance) {
                null
            } else {
                {
                    rows = rows.filterNot { it.id == editingRow.id }
                    if (targetId == editingRow.id) targetId = -1L
                    editingId = -1L
                }
            },
            onDismiss = { editingId = -1L },
            attendanceImport = attendanceImport,
        )
    }
}

/**
 * 比重の 1 行要約。項目ごとの色チップ付き % を並べ、合計を縦罫で区切る。
 * 合計が 100% でないときは error 系の色に寄せる（数値は隠さない）。
 */
@Composable
private fun WeightSummaryBar(weightSum: BigDecimal?, rows: List<GpItemInput>) {
    val complete = weightSum?.compareTo(HUNDRED) == 0
    val scheme = MaterialTheme.colorScheme
    val accent = if (complete) scheme.primary else scheme.error
    val total = weightSum ?: BigDecimal.ZERO
    val delta = weightSum?.takeUnless { complete }?.let { HUNDRED.subtract(it) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = scheme.surfaceContainerLow,
        contentColor = scheme.onSurface,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, top = 7.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "比重",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    rows.forEachIndexed { index, row ->
                        val weight = parseWeight(row.weight)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(chartColorFor(index, scheme.primary))
                                    .then(
                                        if (weight == null || weight.signum() == 0) {
                                            Modifier.background(
                                                chartColorFor(index, scheme.primary).copy(alpha = 0.45f),
                                            )
                                        } else {
                                            Modifier
                                        },
                                    ),
                            )
                            Text(
                                weight?.let { "${formatDecimal(it)}%" } ?: "—",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (weight == null) scheme.error else scheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                VerticalDivider(Modifier.height(14.dp), color = scheme.outlineVariant)
                Text(
                    if (weightSum == null) "エラー / 100%" else "${formatDecimal(total)} / 100%",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (complete) scheme.onSurface else scheme.error,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            // 不足／超過は数値を隠さず、合計の下に短く添える。
            if (delta != null) {
                Text(
                    if (delta.signum() > 0) {
                        "あと${formatDecimal(delta)}%不足"
                    } else {
                        "${formatDecimal(delta.abs())}%超過"
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 10.dp, bottom = 6.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.error,
                    maxLines = 1,
                    textAlign = TextAlign.End,
                )
            }
            // 3dp の進捗バー。100% のときだけ primary、それ以外は error。
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(scheme.surfaceContainerHigh),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth((total.toFloat() / 100f).coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(accent),
                )
            }
        }
    }
}

@Composable
private fun ModeSelector(
    mode: GpMode,
    onModeChange: (GpMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = mode == GpMode.PREDICT,
            onClick = { onModeChange(GpMode.PREDICT) },
            label = { Text("予想GP", maxLines = 1) },
            modifier = Modifier.weight(1f),
        )
        FilterChip(
            selected = mode == GpMode.REQUIRE,
            onClick = { onModeChange(GpMode.REQUIRE) },
            label = { Text("目標から逆算", maxLines = 1) },
            modifier = Modifier.weight(1f),
        )
    }
}

private data class ResultColors(val container: Color, val content: Color)

@Composable
private fun resultColors(grade: Grade?, impossible: Boolean): ResultColors {
    val scheme = MaterialTheme.colorScheme
    if (impossible) return ResultColors(scheme.errorContainer, scheme.onErrorContainer)
    return when (grade) {
        Grade.S -> ResultColors(scheme.primaryContainer, scheme.onPrimaryContainer)
        Grade.A -> ResultColors(scheme.tertiaryContainer, scheme.onTertiaryContainer)
        Grade.B -> ResultColors(scheme.secondaryContainer, scheme.onSecondaryContainer)
        Grade.C -> ResultColors(scheme.surfaceVariant, scheme.onSurfaceVariant)
        Grade.D -> ResultColors(scheme.errorContainer, scheme.onErrorContainer)
        null -> ResultColors(scheme.surfaceVariant, scheme.onSurfaceVariant)
    }
}

/**
 * 結果カード。左に大きな値、右に評価の丸バッジ、下に短い補足。
 * 到達不能（[GpCalculator.Requirement.Impossible]）は errorContainer に切り替える。
 */
@Composable
private fun ResultCard(
    mode: GpMode,
    prediction: GpCalculator.Prediction?,
    requirement: GpCalculator.Requirement?,
    targetGp: Int,
    targetName: String,
    targetMax: BigDecimal?,
) {
    val impossible = requirement == GpCalculator.Requirement.Impossible
    val grade = when {
        prediction != null -> prediction.grade
        requirement is GpCalculator.Requirement.Points ||
            requirement is GpCalculator.Requirement.Attend -> gradeForGp(targetGp)

        else -> null
    }
    val colors = resultColors(grade, impossible)
    val bigValue = when {
        mode == GpMode.PREDICT && prediction != null -> formatDecimal(prediction.score)
        requirement is GpCalculator.Requirement.Points -> formatDecimal(requirement.points)
        requirement is GpCalculator.Requirement.Attend -> "${requirement.additional}"
        else -> "—"
    }
    val unit = when {
        impossible -> ""
        mode == GpMode.PREDICT -> "点"
        requirement is GpCalculator.Requirement.Points -> "点"
        requirement is GpCalculator.Requirement.Attend -> "回"
        else -> "点"
    }
    val label = when {
        mode == GpMode.PREDICT -> "予想GP"
        requirement is GpCalculator.Requirement.Points -> "必要得点"
        requirement is GpCalculator.Requirement.Attend -> "必要な追加出席"
        impossible -> "逆算結果"
        else -> "逆算結果"
    }
    val subline = when {
        mode == GpMode.PREDICT && prediction != null ->
            "予想得点 ${prediction.score.toPlainString()} / 100 ・ 評価 ${prediction.grade.name}"

        mode == GpMode.PREDICT ->
            "入力が完了すると予想GPを表示します。"

        requirement is GpCalculator.Requirement.Points ->
            "「$targetName」で GP$targetGp（${gradeForGp(targetGp).name}）に必要な得点" +
                (targetMax?.let { "（満点 ${formatDecimal(it)}点）" } ?: "")

        requirement is GpCalculator.Requirement.Attend ->
            "「$targetName」で必要。残り${requirement.remaining}回（出席見込みは使いません）"

        impossible ->
            "「$targetName」で必要な値が満点または残り回数を超えています。"

        else ->
            "条件を満たすと必要値を表示します。"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = colors.container,
        contentColor = colors.content,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.content.copy(alpha = 0.75f),
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            bigValue,
                            fontSize = 29.sp,
                            lineHeight = 32.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = colors.content,
                            maxLines = 1,
                        )
                        if (unit.isNotEmpty()) {
                            Text(
                                unit,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.content.copy(alpha = 0.8f),
                                modifier = Modifier.padding(start = 3.dp, bottom = 3.dp),
                            )
                        }
                    }
                }
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                    color = colors.content,
                    contentColor = colors.container,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            grade?.name ?: (if (impossible) "!" else "—"),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                        )
                    }
                }
            }
            Text(
                subline,
                style = MaterialTheme.typography.labelSmall,
                color = colors.content.copy(alpha = 0.85f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (mode == GpMode.REQUIRE && !impossible) {
                val target = targetScore(targetGp)
                Text(
                    "目標 GP$targetGp（${gradeForGp(targetGp).name}・${target.toPlainString()}点）",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.content.copy(alpha = 0.8f),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun IssuesCard(issues: List<String>) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                Icons.Filled.Warning,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    "入力を確認してください",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                ) {
                    Text(
                        if (expanded) {
                            "入力の問題を閉じる"
                        } else {
                            "入力の問題を表示（${issues.size}件）"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                if (expanded) {
                    issues.forEach { issue ->
                        Text("・$issue", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

/**
 * 入力項目リスト。枠線を外した surfaceContainerLow の面に行を並べ、
 * 行間は HorizontalDivider で区切る。追加ボタンはリスト直下に置く。
 */
@Composable
private fun ItemList(
    rows: List<GpItemInput>,
    mode: GpMode,
    targetId: Long,
    segments: List<Segment>,
    onEdit: (Long) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.fillMaxWidth()) {
                rows.forEachIndexed { index, item ->
                    key(item.id) {
                        val weight = parseWeight(item.weight)
                        val isTarget = mode == GpMode.REQUIRE && item.id == targetId
                        if (index > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(onClickLabel = "項目を編集") { onEdit(item.id) }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(chartColorFor(index, MaterialTheme.colorScheme.primary)),
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        item.displayName(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (isTarget) {
                                        Text(
                                            "目標",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(MaterialTheme.colorScheme.primary)
                                                .padding(horizontal = 4.dp),
                                            maxLines = 1,
                                        )
                                    }
                                }
                                Text(
                                    when {
                                        item.isAttendance && item.total.isNotBlank() ->
                                            "出席 ${item.present} / ${item.total}回"

                                        item.isAttendance -> "出席回数を入力"
                                        item.score.isNotBlank() -> "得点 ${item.score} / ${item.max}点"
                                        else -> "タップして入力"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            WeightValue(weight, MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        TextButton(
            onClick = onAdd,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(
                "項目を追加",
                modifier = Modifier.padding(start = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/**
 * 評価レール。下から項目ごとの寄与点を積み上げ、右側に S〜D の目盛りを置く。
 *
 * 高さは親の `height(IntrinsicSize.Max)` で入力リストと揃う。Canvas は
 * Intrinsics を実装しているので `verticalScroll` 配下でも安全に高さを要求できる。
 * 縦位置はすべて「上端からの比率」で計算する（寄与の積み上げだけが下端基準）。
 */
@Composable
private fun GradeRail(
    segments: List<Segment>,
    total: BigDecimal?,
    target: BigDecimal?,
    impossible: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val description = buildString {
        append("評価レール。")
        if (total != null) append("合計 ${total.toPlainString()}点。")
        segments.forEach { append("${it.name} ${it.points.setScale(1, RoundingMode.HALF_UP)}点。") }
    }
    val density = LocalDensity.current
    val gapPx = with(density) { 1.dp.toPx() }
    val trackWidth = if (compact) COMPACT_TRACK_WIDTH else RAIL_TRACK_WIDTH
    val labelInset = if (compact) COMPACT_LABEL_INSET else RAIL_TRACK_WIDTH + 4.dp
    val labelLeftPx = with(density) { labelInset.toPx() }
    val labelMinHeightPx = with(density) { RAIL_LABEL_MIN_HEIGHT.toPx() }

    Column(
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = description },
        horizontalAlignment = Alignment.Start,
    ) {
        Layout(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 2.dp),
            content = {
                // 目盛りラベル（S/90/80/70/60/D）。測定して 1 - threshold/100 の位置へ置く。
                // 高さが足りない画面では測定後に配置だけを省き、棒と罫線は残す。
                RAIL_MARKS.forEach { mark ->
                    Text(
                        mark.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 9.sp),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Canvas(
                    Modifier
                        .width(trackWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(6.dp)),
                ) {
                    val trackHeight = size.height
                    // 背景のトラック。
                    drawRoundRect(
                        color = scheme.surfaceContainerHigh,
                        size = size,
                        cornerRadius = CornerRadius(6.dp.toPx()),
                    )
                    // 寄与を下から積み上げる（1dp の隙間で区切る）。
                    var bottom = trackHeight
                    segments.forEach { segment ->
                        val fraction = (segment.points.toFloat() / 100f).coerceIn(0f, 1f)
                        val rawHeight = trackHeight * fraction
                        if (rawHeight > 0f) {
                            val segmentHeight = (rawHeight - gapPx).coerceAtLeast(0f)
                            drawRect(
                                color = if (impossible) scheme.error else segment.color,
                                topLeft = Offset(0f, bottom - segmentHeight),
                                size = Size(size.width, segmentHeight),
                            )
                            bottom -= rawHeight
                        }
                    }
                    // 閾値グリッド線。上端から (1 - threshold/100) * height。
                    RAIL_MARKS.filter { it.threshold > 0 }.forEach { mark ->
                        val y = (1f - mark.threshold / 100f) * trackHeight
                        drawLine(
                            color = scheme.outlineVariant,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                    // 逆算モードの目標点（破線）。
                    target?.let { value ->
                        val fraction = (value.toFloat() / 100f).coerceIn(0f, 1f)
                        val y = (1f - fraction) * trackHeight
                        drawLine(
                            color = scheme.primary,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(
                                floatArrayOf(6.dp.toPx(), 4.dp.toPx()),
                            ),
                        )
                    }
                }
            },
        ) { measurables, constraints ->
            // 先頭 6 個がラベル、最後が Canvas。
            val labelPlaceables = measurables.dropLast(1).map {
                it.measure(constraints.copy(minWidth = 0, minHeight = 0))
            }
            val canvasPlaceable = measurables.last().measure(constraints.copy(minWidth = 0))
            val showLabels = constraints.maxHeight >= labelMinHeightPx
            val maxLabelWidth = if (showLabels) labelPlaceables.maxOfOrNull { it.width } ?: 0 else 0
            val width = maxOf(canvasPlaceable.width, labelLeftPx.toInt() + maxLabelWidth)
            val height = canvasPlaceable.height
            layout(width, height) {
                if (showLabels) {
                    RAIL_MARKS.forEachIndexed { index, mark ->
                        val placeable = labelPlaceables[index]
                        // 上端から (1 - threshold/100) の位置にラベルの中心を合わせる。
                        val centerY = (1f - mark.threshold / 100f) * height
                        val y = (centerY - placeable.height / 2f).toInt()
                            .coerceIn(0, (height - placeable.height).coerceAtLeast(0))
                        placeable.placeRelative(labelLeftPx.toInt(), y)
                    }
                }
                canvasPlaceable.placeRelative(0, 0)
            }
        }
        Text(
            total?.let { formatDecimal(it) } ?: "—",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.ExtraBold,
            color = if (impossible) scheme.error else scheme.onSurface,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** 凡例。項目名と獲得点を色付きで並べる。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LegendRow(segments: List<Segment>) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        segments.forEach { segment ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(segment.color),
                )
                Text(
                    segment.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${segment.points.setScale(1, RoundingMode.HALF_UP)}点",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun RequirementSettingsCard(
    targetOptions: List<TargetOption>,
    selectedId: Long,
    targetGp: Int,
    onSelectTarget: (Long) -> Unit,
    onSelectGp: (Int) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("逆算の条件", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Text(
                "正の比重の項目を1つ選び、目標GPを指定します。他の項目の得点・出席見込みは入力値のまま固定します。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (targetOptions.isEmpty()) {
                Text(
                    "比重が0%より大きい項目がありません。入力項目で比重を設定してください。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                val selectedTarget = targetOptions.firstOrNull { it.id == selectedId }
                    ?: targetOptions.firstOrNull()
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val targetSelector: @Composable (Modifier) -> Unit = { modifier ->
                        SelectorField(
                            label = "逆算する項目",
                            value = selectedTarget?.name ?: "比重を入力",
                            enabled = selectedTarget != null,
                            modifier = modifier,
                        ) { dismiss ->
                            targetOptions.forEach { option ->
                                key(option.id) {
                                    val selected = option.id == selectedTarget?.id
                                    DropdownMenuItem(
                                        modifier = Modifier.semantics { this.selected = selected },
                                        trailingIcon = if (selected) {
                                            { Icon(Icons.Filled.Check, contentDescription = null) }
                                        } else {
                                            null
                                        },
                                        text = {
                                            Text("${option.name}（${formatDecimal(option.weight)}%）")
                                        },
                                        onClick = {
                                            onSelectTarget(option.id)
                                            dismiss()
                                        },
                                    )
                                }
                            }
                        }
                    }
                    val gpSelector: @Composable (Modifier) -> Unit = { modifier ->
                        SelectorField(
                            label = "目標GP",
                            value = "GP$targetGp（${gradeForGp(targetGp).name}）",
                            enabled = true,
                            modifier = modifier,
                        ) { dismiss ->
                            TARGET_GPS.forEach { gp ->
                                key(gp) {
                                    val selected = gp == targetGp
                                    DropdownMenuItem(
                                        modifier = Modifier.semantics { this.selected = selected },
                                        trailingIcon = if (selected) {
                                            { Icon(Icons.Filled.Check, contentDescription = null) }
                                        } else {
                                            null
                                        },
                                        text = { Text("GP$gp（${gradeForGp(gp).name}）") },
                                        onClick = {
                                            onSelectGp(gp)
                                            dismiss()
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // 2 列に収まらない横幅・文字サイズでは縦 1 列にして切れを防ぐ。
                    if (maxWidth >= 244.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            targetSelector(Modifier.weight(1f))
                            gpSelector(Modifier.weight(1f))
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            targetSelector(Modifier.fillMaxWidth())
                            gpSelector(Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            Text(
                "GP4=S、GP3=A、GP2=B、GP1=C として計算します。Dは逆算の対象外です。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** ラベル・現在値・展開アイコンを持つ、横スクロールなしの選択欄。 */
@Composable
private fun SelectorField(
    label: String,
    value: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    menu: @Composable (dismiss: () -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
        Box {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable(enabled = enabled, role = Role.Button, onClickLabel = "${label}を選ぶ") {
                        expanded = true
                    },
                shape = MaterialTheme.shapes.small,
                color = scheme.surfaceContainerHigh,
                contentColor = if (enabled) scheme.onSurface else scheme.onSurfaceVariant,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .heightIn(min = 44.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        value,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (enabled) {
                        Icon(
                            Icons.Filled.ArrowDropDown,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                menu { expanded = false }
            }
        }
    }
}

/** 比重の表示。不正値は「比重エラー」バッジで示し、数値を黙って隠さない。 */
@Composable
private fun WeightValue(weight: BigDecimal?, style: androidx.compose.ui.text.TextStyle) {
    val scheme = MaterialTheme.colorScheme
    if (weight == null) {
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = scheme.errorContainer,
            contentColor = scheme.onErrorContainer,
        ) {
            Text(
                "比重エラー",
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
    } else {
        Text(
            "${formatDecimal(weight)}%",
            style = style,
            fontWeight = FontWeight.ExtraBold,
            color = scheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * 項目エディタ。AlertDialog ではなく ModalBottomSheet で編集し、
 * 入力中の値は文字列のまま保持して計算時だけ解釈する。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ItemEditorDialog(
    item: GpItemInput,
    isTarget: Boolean,
    mode: GpMode,
    weightSuggestion: String?,
    onChange: (GpItemInput) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    attendanceImport: @Composable (onApply: (present: Int, completed: Int) -> Unit) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.displayName(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Filled.Delete, contentDescription = "この項目を削除")
                    }
                }
            }
            ItemEditor(item, isTarget, mode, weightSuggestion, onChange, attendanceImport)
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                contentPadding = PaddingValues(vertical = 10.dp),
            ) {
                Text("完了", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ItemEditor(
    item: GpItemInput,
    isTarget: Boolean,
    mode: GpMode,
    weightSuggestion: String?,
    onChange: (GpItemInput) -> Unit,
    attendanceImport: @Composable (onApply: (present: Int, completed: Int) -> Unit) -> Unit,
) {
    val hideTargetScore = isTarget && mode == GpMode.REQUIRE && !item.isAttendance
    val hideTargetEstimate = isTarget && mode == GpMode.REQUIRE && item.isAttendance

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (isTarget) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Text(
                    "逆算の対象",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }

        if (!item.isAttendance) {
            OutlinedTextField(
                value = item.name,
                onValueChange = { onChange(item.copy(name = it.take(24))) },
                label = { Text("項目名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        OutlinedTextField(
            value = item.weight,
            onValueChange = { if (it.length <= NUMERIC_INPUT_LIMIT) onChange(item.copy(weight = normalizeNumber(it))) },
            label = { Text("比重（空欄は0%）") },
            suffix = { Text("%") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )

        // 他の項目の合計から、100% ちょうどになる残りをその場で埋められるようにする。
        if (weightSuggestion != null) {
            TextButton(
                onClick = { onChange(item.copy(weight = weightSuggestion)) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "残りの比重を入力（${weightSuggestion}%）",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        if (item.isAttendance) {
            AttendanceFields(
                item = item,
                hideTargetEstimate = hideTargetEstimate,
                onChange = onChange,
            )
            AttendanceImportSlot(
                item = item,
                onChange = onChange,
                attendanceImport = attendanceImport,
            )
        } else {
            if (hideTargetScore) {
                InfoLine(
                    "逆算対象の得点は使いません。他の項目の得点から必要値を求めます。",
                )
                DecimalField(
                    value = item.max,
                    label = "満点",
                    suffix = "点",
                    onChange = { onChange(item.copy(max = it)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DecimalField(
                        value = item.score,
                        label = "得点",
                        suffix = "点",
                        onChange = { onChange(item.copy(score = it)) },
                        modifier = Modifier.weight(1f),
                    )
                    DecimalField(
                        value = item.max,
                        label = "満点",
                        suffix = "点",
                        onChange = { onChange(item.copy(max = it)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun AttendanceFields(
    item: GpItemInput,
    hideTargetEstimate: Boolean,
    onChange: (GpItemInput) -> Unit,
) {
    CountField(
        value = item.total,
        label = "授業総回数（公休を除く）",
        onChange = { onChange(item.copy(total = it)) },
        modifier = Modifier.fillMaxWidth(),
    )
    CountField(
        value = item.completed,
        label = "終了済み回数",
        onChange = { onChange(item.copy(completed = it)) },
        modifier = Modifier.fillMaxWidth(),
    )
    CountField(
        value = item.present,
        label = "出席済み回数",
        onChange = { onChange(item.copy(present = it)) },
        modifier = Modifier.fillMaxWidth(),
    )

    if (hideTargetEstimate) {
        InfoLine(
            "逆算対象の出席見込みは使いません。授業総回数・終了済み・出席済みから必要回数を求めます。",
        )
    } else {
        CountField(
            value = item.expected,
            label = "今後出席見込み",
            onChange = { onChange(item.copy(expected = it)) },
            modifier = Modifier.fillMaxWidth(),
        )
        val total = item.total.trim().toIntOrNull()
        val completed = item.completed.trim().toIntOrNull()
        if (total != null && completed != null && total in 1..200 && completed in 0..total) {
            val remaining = total - completed
            Text(
                "残り${remaining}回。見込みが空欄でも、残り0回なら0として扱います。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AttendanceImportSlot(
    item: GpItemInput,
    onChange: (GpItemInput) -> Unit,
    attendanceImport: @Composable (onApply: (present: Int, completed: Int) -> Unit) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
        Text("保存済みの出席記録", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Text(
            "取り込むと、出席済み回数と終了済み回数だけを更新します。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        attendanceImport { present, completed ->
            val safeCompleted = completed.coerceAtLeast(0)
            val safePresent = present.coerceIn(0, safeCompleted)
            onChange(
                item.copy(
                    completed = safeCompleted.toString(),
                    present = safePresent.toString(),
                ),
            )
        }
    }
}

@Composable
private fun DecimalField(
    value: String,
    label: String,
    suffix: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= NUMERIC_INPUT_LIMIT) onChange(normalizeNumber(it)) },
        label = { Text(label) },
        suffix = { Text(suffix) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

@Composable
private fun CountField(
    value: String,
    label: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= NUMERIC_INPUT_LIMIT) onChange(normalizeNumber(it)) },
        label = { Text(label) },
        suffix = { Text("回") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
private fun InfoLine(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text,
            modifier = Modifier.padding(10.dp),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun NotesCard() {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "この試算について",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                ) {
                    Text(
                        if (expanded) "注意事項を閉じる" else "注意事項を表示",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (expanded) {
                Text(
                    "・科目独自の合格条件（出席回数の下限、課題ごとの必須条件など）は反映しません。",
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    "・遅刻・早退・公欠の扱いは、科目や教員の基準と異なる場合があります。",
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    "・GPの閾値は S=90、A=80、B=70、C=60、D=0 として計算します。",
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    "・総合点の表示は小数第2位まで。必要得点は1点単位で切り上げます（小数の満点を超える場合は満点まで）。",
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    "・入力内容に基づく試算です。正式な評価はシラバスや授業の案内を確認してください。",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}
