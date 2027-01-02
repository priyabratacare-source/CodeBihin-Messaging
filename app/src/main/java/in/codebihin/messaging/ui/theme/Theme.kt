package `in`.codebihin.messaging.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object CodeBihinColors {
    val PrimaryBlue = Color(0xFF1565D8)
    val PrimaryBlueDark = Color(0xFF0A43B0)
    val PrimaryBlueLight = Color(0xFFEAF2FE)
    val BubbleOutgoing = Color(0xFF1F66C1)
    val BubbleIncoming = Color(0xFFF1F5FB)
    val UnreadBadge = Color(0xFFEC487A)
    val BackgroundWhite = Color(0xFFFFFFFF)
    val SurfaceSoft = Color(0xFFF7F9FC)
    val BorderLight = Color(0xFFE2E8F0)
    val TextPrimary = Color(0xFF0F172A)
    val TextSecondary = Color(0xFF64748B)
    val SuccessGreen = Color(0xFF059669)
    val SuccessSoft = Color(0xFFECFDF5)
    val WarningAmber = Color(0xFFD97706)
    val WarningSoft = Color(0xFFFFFBEB)
    val DangerRed = Color(0xFFDC2626)
    val DangerSoft = Color(0xFFFEF2F2)
}

private val LightColors = lightColorScheme(
    primary = CodeBihinColors.PrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = CodeBihinColors.PrimaryBlueLight,
    onPrimaryContainer = CodeBihinColors.PrimaryBlueDark,
    secondary = Color(0xFF0EA5E9),
    onSecondary = Color.White,
    background = CodeBihinColors.BackgroundWhite,
    onBackground = CodeBihinColors.TextPrimary,
    surface = CodeBihinColors.BackgroundWhite,
    onSurface = CodeBihinColors.TextPrimary,
    surfaceVariant = CodeBihinColors.SurfaceSoft,
    onSurfaceVariant = CodeBihinColors.TextSecondary,
    outline = CodeBihinColors.BorderLight,
    error = CodeBihinColors.DangerRed,
    onError = Color.White,
    errorContainer = CodeBihinColors.DangerSoft,
    onErrorContainer = CodeBihinColors.DangerRed
)

private val CodeBihinTypography = Typography(
    headlineLarge = TextStyle(
        fontSize = 28.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 30.sp
    ),
    headlineSmall = TextStyle(
        fontSize = 20.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 26.sp
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 14.sp
    )
)

private val CodeBihinShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun CodeBihinTheme(
    livePrimary: Color = CodeBihinColors.PrimaryBlue,
    liveSecondary: Color = Color(0xFF0EA5E9),
    cardRadiusDp: Int = 16,
    content: @Composable () -> Unit
) {
    val dynamicColors = LightColors.copy(
        primary = livePrimary,
        secondary = liveSecondary,
        primaryContainer = livePrimary.copy(alpha = 0.12f)
    )
    val r = cardRadiusDp.coerceIn(6, 28)
    val dynamicShapes = Shapes(
        small = RoundedCornerShape((r - 6).coerceAtLeast(4).dp),
        medium = RoundedCornerShape(r.dp),
        large = RoundedCornerShape((r + 4).dp),
        extraLarge = RoundedCornerShape((r + 10).dp)
    )
    MaterialTheme(
        colorScheme = dynamicColors,
        typography = CodeBihinTypography,
        shapes = dynamicShapes,
        content = content
    )
}
