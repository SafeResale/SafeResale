package com.saferesale.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

import androidx.compose.ui.text.font.Font
import com.saferesale.app.R

val HeadingFamily = FontFamily(
    Font(R.font.manrope_400, FontWeight.Normal),
    Font(R.font.manrope_500, FontWeight.SemiBold),
    Font(R.font.manrope_600, FontWeight.ExtraBold),
    Font(R.font.manrope_700, FontWeight.Bold),
    Font(R.font.manrope_800, FontWeight.ExtraBold),
)
val BodyFamily = HeadingFamily

val CoreVTypography = Typography(
    displayLarge  = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.Bold,     fontSize = 57.sp, lineHeight = 64.sp),
    displayMedium = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.Bold,     fontSize = 45.sp, lineHeight = 52.sp),
    displaySmall  = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.ExtraBold, fontSize = 36.sp, lineHeight = 44.sp),
    headlineLarge = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.2).sp, fontSize = 32.sp, lineHeight = 40.sp),
    headlineMedium= TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp, fontSize = 28.sp, lineHeight = 36.sp),
    headlineSmall = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, lineHeight = 32.sp),
    titleLarge    = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium   = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.SemiBold,   fontSize = 16.sp, lineHeight = 24.sp),
    titleSmall    = TextStyle(fontFamily = HeadingFamily, fontWeight = FontWeight.SemiBold,   fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge     = TextStyle(fontFamily = BodyFamily,    fontWeight = FontWeight.Normal,   fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium    = TextStyle(fontFamily = BodyFamily,    fontWeight = FontWeight.Normal,   fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall     = TextStyle(fontFamily = BodyFamily,    fontWeight = FontWeight.Normal,   fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge    = TextStyle(fontFamily = BodyFamily,    fontWeight = FontWeight.SemiBold,   fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium   = TextStyle(fontFamily = BodyFamily,    fontWeight = FontWeight.SemiBold,   fontSize = 13.sp, lineHeight = 18.sp),
    labelSmall    = TextStyle(fontFamily = BodyFamily,    fontWeight = FontWeight.SemiBold,   fontSize = 11.sp, lineHeight = 16.sp),
)
