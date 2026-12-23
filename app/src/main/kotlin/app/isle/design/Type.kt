package app.isle.design

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.isle.R

/**
 * Google Sans Flex with its roundness axis turned all the way up. The file is bundled, so no font
 * provider and no network is involved. Scripts it does not cover fall back to the system font.
 */
@OptIn(ExperimentalTextApi::class)
val IsleFont: FontFamily = FontFamily(
    listOf(400, 500, 600, 700, 800).map { weight ->
        Font(
            resId = R.font.isle_flex,
            weight = FontWeight(weight),
            variationSettings = FontVariation.Settings(
                FontVariation.weight(weight),
                FontVariation.Setting("ROND", 100f),
            ),
        )
    },
)

/** Digits of equal width, so that running clocks do not wobble. */
const val TABULAR_DIGITS = "tnum"

object IslandType {
    val Compact = TextStyle(
        fontFamily = IsleFont,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = TABULAR_DIGITS,
    )
    val Title = TextStyle(
        fontFamily = IsleFont,
        fontWeight = FontWeight.Bold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
    )
    val Body = TextStyle(
        fontFamily = IsleFont,
        fontWeight = FontWeight.Medium,
        fontSize = 14.5.sp,
        lineHeight = 19.sp,
    )
    val Label = TextStyle(
        fontFamily = IsleFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.5.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = TABULAR_DIGITS,
    )
    val Display = TextStyle(
        fontFamily = IsleFont,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 36.sp,
        lineHeight = 42.sp,
        fontFeatureSettings = TABULAR_DIGITS,
    )
}

/** Material's type scale, set in [IsleFont] and with heavier headings. */
val IsleTypography: Typography = Typography().run {
    fun TextStyle.isle(weight: FontWeight? = null) =
        copy(fontFamily = IsleFont, fontWeight = weight ?: fontWeight)
    copy(
        displayLarge = displayLarge.isle(FontWeight.ExtraBold),
        displayMedium = displayMedium.isle(FontWeight.ExtraBold),
        displaySmall = displaySmall.isle(FontWeight.ExtraBold),
        headlineLarge = headlineLarge.isle(FontWeight.ExtraBold),
        headlineMedium = headlineMedium.isle(FontWeight.Bold),
        headlineSmall = headlineSmall.isle(FontWeight.Bold),
        titleLarge = titleLarge.isle(FontWeight.Bold),
        titleMedium = titleMedium.isle(FontWeight.Bold),
        titleSmall = titleSmall.isle(FontWeight.SemiBold),
        bodyLarge = bodyLarge.isle(),
        bodyMedium = bodyMedium.isle(),
        bodySmall = bodySmall.isle(),
        labelLarge = labelLarge.isle(FontWeight.SemiBold),
        labelMedium = labelMedium.isle(FontWeight.SemiBold),
        labelSmall = labelSmall.isle(FontWeight.SemiBold),
    )
}
