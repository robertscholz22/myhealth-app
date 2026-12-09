package com.myhealth.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.myhealth.resources.Res
import com.myhealth.resources.inter_bold
import com.myhealth.resources.inter_medium
import com.myhealth.resources.inter_regular
import com.myhealth.resources.inter_semibold
import org.jetbrains.compose.resources.Font

/**
 * Inter font family bundled via Compose Multiplatform resources (Android & iOS) with refined
 * weights, tighter display/title tracking, and OpenType tabular numerals (`tnum`) on metric roles.
 */
@Composable
fun myHealthTypography(): Typography {
    val regular = Font(Res.font.inter_regular, FontWeight.Normal)
    val medium = Font(Res.font.inter_medium, FontWeight.Medium)
    val semiBold = Font(Res.font.inter_semibold, FontWeight.SemiBold)
    val bold = Font(Res.font.inter_bold, FontWeight.Bold)

    return remember(regular, medium, semiBold, bold) {
        val inter = FontFamily(regular, medium, semiBold, bold)
        Typography(
            displayLarge = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.Bold,
                fontSize = 44.sp,
                lineHeight = 50.sp,
                letterSpacing = (-1.0).sp,
                fontFeatureSettings = "tnum",
            ),
            displayMedium = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.Bold,
                fontSize = 36.sp,
                lineHeight = 42.sp,
                letterSpacing = (-0.75).sp,
                fontFeatureSettings = "tnum",
            ),
            displaySmall = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.Bold,
                fontSize = 30.sp,
                lineHeight = 36.sp,
                letterSpacing = (-0.5).sp,
                fontFeatureSettings = "tnum",
            ),
            headlineLarge = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp,
                lineHeight = 34.sp,
                letterSpacing = (-0.5).sp,
                fontFeatureSettings = "tnum",
            ),
            headlineMedium = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                lineHeight = 30.sp,
                letterSpacing = (-0.4).sp,
                fontFeatureSettings = "tnum",
            ),
            headlineSmall = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.SemiBold,
                fontSize = 20.sp,
                lineHeight = 26.sp,
                letterSpacing = (-0.3).sp,
                fontFeatureSettings = "tnum",
            ),
            titleLarge = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                lineHeight = 26.sp,
                letterSpacing = (-0.3).sp,
                fontFeatureSettings = "tnum",
            ),
            titleMedium = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                letterSpacing = (-0.15).sp,
            ),
            titleSmall = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.sp,
            ),
            bodyLarge = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.Normal,
                fontSize = 15.5.sp,
                lineHeight = 22.sp,
                letterSpacing = 0.sp,
            ),
            bodyMedium = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.Normal,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.sp,
            ),
            bodySmall = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.Normal,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                letterSpacing = 0.1.sp,
                fontFeatureSettings = "tnum",
            ),
            labelLarge = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                letterSpacing = 0.sp,
                fontFeatureSettings = "tnum",
            ),
            labelMedium = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                letterSpacing = 0.25.sp,
                fontFeatureSettings = "tnum",
            ),
            labelSmall = TextStyle(
                fontFamily = inter,
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                letterSpacing = 0.35.sp,
                fontFeatureSettings = "tnum",
            ),
        )
    }
}
