package io.github.efrul.ozersheli.designsystem.theme

import androidx.annotation.FontRes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.designsystem.R

/**
 * Typography: the M3 type scale on a bundled variable Hebrew font (docs/design/README.md §3).
 * Android ships Hebrew only as Noto Sans Hebrew 400/700, so M3's 500-weight roles need a bundled variable font.
 */
object OzerFonts {
    private val weights = listOf(300, 400, 500, 600, 700, 800)

    private fun variable(@FontRes res: Int): FontFamily = FontFamily(
        weights.map { w ->
            Font(
                resId = res,
                weight = FontWeight(w),
                variationSettings = FontVariation.Settings(FontVariation.weight(w)),
            )
        },
    )

    val Heebo: FontFamily by lazy { variable(R.font.heebo) }
    val Rubik: FontFamily by lazy { variable(R.font.rubik) }
    val Assistant: FontFamily by lazy { variable(R.font.assistant) }

    fun family(choice: FontChoice): FontFamily = when (choice) {
        FontChoice.HEEBO -> Heebo
        FontChoice.RUBIK -> Rubik
        FontChoice.ASSISTANT -> Assistant
        FontChoice.SYSTEM -> FontFamily.Default
    }
}

/**
 * Builds the M3 [Typography] for [font]. Letter spacing is 0 for Hebrew, and every style is raised to at least
 * [minWeight] (high-contrast preset).
 */
fun ozerTypography(font: FontChoice, minWeight: Int = 0): Typography {
    val base = Typography(fontFamily = OzerFonts.family(font))
    fun TextStyle.adapt(): TextStyle {
        val weight = fontWeight?.weight ?: FontWeight.Normal.weight
        return copy(
            letterSpacing = 0.sp,
            fontWeight = FontWeight(maxOf(weight, minWeight)),
        )
    }
    return Typography(
        displayLarge = base.displayLarge.adapt(),
        displayMedium = base.displayMedium.adapt(),
        displaySmall = base.displaySmall.adapt(),
        headlineLarge = base.headlineLarge.adapt(),
        headlineMedium = base.headlineMedium.adapt(),
        headlineSmall = base.headlineSmall.adapt(),
        titleLarge = base.titleLarge.adapt(),
        titleMedium = base.titleMedium.adapt(),
        titleSmall = base.titleSmall.adapt(),
        bodyLarge = base.bodyLarge.adapt(),
        bodyMedium = base.bodyMedium.adapt(),
        bodySmall = base.bodySmall.adapt(),
        labelLarge = base.labelLarge.adapt(),
        labelMedium = base.labelMedium.adapt(),
        labelSmall = base.labelSmall.adapt(),
        displayLargeEmphasized = base.displayLargeEmphasized.adapt(),
        displayMediumEmphasized = base.displayMediumEmphasized.adapt(),
        displaySmallEmphasized = base.displaySmallEmphasized.adapt(),
        headlineLargeEmphasized = base.headlineLargeEmphasized.adapt(),
        headlineMediumEmphasized = base.headlineMediumEmphasized.adapt(),
        headlineSmallEmphasized = base.headlineSmallEmphasized.adapt(),
        titleLargeEmphasized = base.titleLargeEmphasized.adapt(),
        titleMediumEmphasized = base.titleMediumEmphasized.adapt(),
        titleSmallEmphasized = base.titleSmallEmphasized.adapt(),
        bodyLargeEmphasized = base.bodyLargeEmphasized.adapt(),
        bodyMediumEmphasized = base.bodyMediumEmphasized.adapt(),
        bodySmallEmphasized = base.bodySmallEmphasized.adapt(),
        labelLargeEmphasized = base.labelLargeEmphasized.adapt(),
        labelMediumEmphasized = base.labelMediumEmphasized.adapt(),
        labelSmallEmphasized = base.labelSmallEmphasized.adapt(),
    )
}
