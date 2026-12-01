package org.cabetus.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** テーマ設定モード。DataStore に保存する。 */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * Material 3 のカラーロールに無い、このアプリ固有のセマンティックカラー。
 *
 * - [successContainer] / [onSuccessContainer]: 出席完了などの肯定状態。
 * - [chartSegments]: GP 電卓の項目別グラフ色（index.html の `--seg-1..6`）。
 *   項目インデックスで引くので、ライト／ダークで同じ並びの色相になるよう調整している。
 */
@Immutable
data class CabetusColors(
    val successContainer: Color,
    val onSuccessContainer: Color,
    val chartSegments: List<Color>,
)

/** ライト用の [CabetusColors]。index.html の `--success-*` / `--seg-*` に対応する。 */
private val LightCabetusColors = CabetusColors(
    successContainer = Color(0xFFC9E9D5),
    onSuccessContainer = Color(0xFF0E3D26),
    chartSegments = listOf(
        Color(0xFF3A5BA0), // seg-1 青
        Color(0xFF6E4EA8), // seg-2 紫
        Color(0xFF2F6F63), // seg-3 緑
        Color(0xFF9A5B12), // seg-4 琥珀
        Color(0xFF8C3D5B), // seg-5 薔薇
        Color(0xFF4C6B23), // seg-6 若草
    ),
)

/** ダーク用の [CabetusColors]。ライトとは独立にトーンを調整する。 */
private val DarkCabetusColors = CabetusColors(
    successContainer = Color(0xFF1D4037),
    onSuccessContainer = Color(0xFFA9DEC9),
    chartSegments = listOf(
        Color(0xFFAAC5FF), // seg-1 青
        Color(0xFFCDBDF7), // seg-2 紫
        Color(0xFF8FD9C6), // seg-3 緑
        Color(0xFFF2C07A), // seg-4 琥珀
        Color(0xFFF0A6BE), // seg-5 薔薇
        Color(0xFFC4DE96), // seg-6 若草
    ),
)

/**
 * 現在の [CabetusColors]。`TusTheme` 配下でのみ値が入る。
 * 既定値はライト配色（プレビュー等でテーマ外から参照しても落ちないように）。
 */
val LocalCabetusColors = staticCompositionLocalOf { LightCabetusColors }

/** `MaterialTheme` と同じ感覚で [CabetusColors] を引くための入り口。 */
object CabetusTheme {
    val colors: CabetusColors
        @Composable
        @ReadOnlyComposable
        get() = LocalCabetusColors.current
}

/**
 * index.html のライト配色に対応するフォールバック。
 * 動的カラー・カスタムカラーが使えない場合でも同じトーン階層になるよう全ロールを埋める。
 */
private val FallbackLight = lightColorScheme(
    primary = Color(0xFF3A5BA0),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD9E2FF),
    onPrimaryContainer = Color(0xFF001A41),
    secondary = Color(0xFF4E6A9B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCE3F8),
    onSecondaryContainer = Color(0xFF141C2B),
    tertiary = Color(0xFF7A5BA0),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFEADDFF),
    onTertiaryContainer = Color(0xFF241145),
    background = Color(0xFFFBF8FD),
    onBackground = Color(0xFF1B1B1F),
    surface = Color(0xFFFBF8FD),
    onSurface = Color(0xFF1B1B1F),
    surfaceVariant = Color(0xFFE3E1E7),
    onSurfaceVariant = Color(0xFF44474F),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F2F8),
    surfaceContainer = Color(0xFFEFEDF3),
    surfaceContainerHigh = Color(0xFFE9E7ED),
    surfaceContainerHighest = Color(0xFFE3E1E7),
    outline = Color(0xFF74777F),
    outlineVariant = Color(0xFFC4C6D0),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

/**
 * index.html のダーク配色に対応するフォールバック。
 * ライトの単純な反転ではなく、背景と面のコントラストを個別に調整している。
 */
private val FallbackDark = darkColorScheme(
    primary = Color(0xFFAAC5FF),
    onPrimary = Color(0xFF0B2E60),
    primaryContainer = Color(0xFF2A4779),
    onPrimaryContainer = Color(0xFFD9E2FF),
    secondary = Color(0xFFB5C7EA),
    onSecondary = Color(0xFF1F2B3D),
    secondaryContainer = Color(0xFF3A4356),
    onSecondaryContainer = Color(0xFFDCE3F8),
    tertiary = Color(0xFFD4BBFF),
    onTertiary = Color(0xFF3A2459),
    tertiaryContainer = Color(0xFF4A3A6B),
    onTertiaryContainer = Color(0xFFEADDFF),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE3E2E6),
    surface = Color(0xFF111318),
    onSurface = Color(0xFFE3E2E6),
    surfaceVariant = Color(0xFF44474F),
    onSurfaceVariant = Color(0xFFC4C6D0),
    surfaceContainerLowest = Color(0xFF0C0E13),
    surfaceContainerLow = Color(0xFF191C20),
    surfaceContainer = Color(0xFF1D2024),
    surfaceContainerHigh = Color(0xFF282A2F),
    surfaceContainerHighest = Color(0xFF33353A),
    outline = Color(0xFF8E9099),
    outlineVariant = Color(0xFF44474F),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF3A0906),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

/**
 * カスタムアクセント/背景色から ColorScheme を組み立てる。
 * 指定された色を優先し、未指定の役割はフォールバックスキームを流用する。
 */
private fun customScheme(dark: Boolean, accent: Color?, background: Color?): ColorScheme {
    var s = if (dark) FallbackDark else FallbackLight
    if (accent != null) {
        val onAccent = if (accent.luminance() > 0.5f) Color.Black else Color.White
        s = s.copy(
            primary = accent,
            onPrimary = onAccent,
            secondary = lerp(accent, Color.Gray, 0.3f),
            tertiary = lerp(accent, s.tertiary, 0.5f),
            primaryContainer = lerp(accent, if (dark) Color.Black else Color.White, 0.7f),
            onPrimaryContainer = lerp(accent, if (dark) Color.White else Color.Black, 0.6f),
        )
    }
    if (background != null) {
        val onBg = if (background.luminance() > 0.5f) Color(0xFF1A1A1A) else Color(0xFFECECEC)
        s = s.copy(
            background = background,
            surface = background,
            onBackground = onBg,
            onSurface = onBg,
            surfaceVariant = lerp(background, onBg, 0.08f),
            onSurfaceVariant = lerp(onBg, background, 0.25f),
            surfaceContainerLowest = lerp(background, onBg, 0.02f),
            surfaceContainerLow = lerp(background, onBg, 0.03f),
            surfaceContainer = lerp(background, onBg, 0.05f),
            surfaceContainerHigh = lerp(background, onBg, 0.08f),
            surfaceContainerHighest = lerp(background, onBg, 0.11f),
        )
    }
    return s
}

/**
 * index.html の文字設計（titleLarge 22sp / titleMedium 16sp / bodyMedium 14sp /
 * labelMedium 12sp）を M3 の既定ロールに載せたもの。行間は端末の文字拡大に追従する。
 */
private val TusTypography: Typography = Typography().run {
    copy(
        titleLarge = titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp),
        titleMedium = titleMedium.copy(fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
        labelMedium = labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
    )
}

/**
 * カスタムカラー（設定時）> Material You（動的カラー）> シードカラーのフォールバック
 * の優先順位で ColorScheme を決定する。
 */
@Composable
fun TusTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    customAccent: Int? = null,
    customBackground: Int? = null,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val colorScheme = when {
        customAccent != null || customBackground != null ->
            customScheme(dark, customAccent?.let { Color(it) }, customBackground?.let { Color(it) })

        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        dark -> FallbackDark
        else -> FallbackLight
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = TusTypography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(24.dp),
            extraLarge = RoundedCornerShape(28.dp),
        ),
    ) {
        CompositionLocalProvider(
            LocalCabetusColors provides if (dark) DarkCabetusColors else LightCabetusColors,
            content = content,
        )
    }
}
