package com.phonepro.mobile.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonepro.mobile.R

// Sovereign EL GOLEA DEV Palette (Article 2)
val SovereignDark = Color(0xFF070B14)      // Surface Dark
val RoyalDeep = Color(0xFF0F1A3D)          // Primary Dark
val RoyalMid = Color(0xFF1A2D6B)           // Primary Mid
val AlgerianGold = Color(0xFFC9A84C)       // Sovereign Gold
val AlgerianGoldWarm = Color(0xFFE8C76A)   // Warm Gold
val SurfaceCard = Color(0xFF0D1424)        // Card Dark Surface
val SurfaceCardElevated = Color(0xFF141F38)// Elevated Surface
val TextMain = Color(0xFFFFFFFF)           // Pure Crisp Radiance
val TextMuted = Color(0xFF94A3B8)          // Muted Label
val SuccessGreen = Color(0xFF10B981)       // Success Status
val WarningAmber = Color(0xFFF59E0B)       // Warning Status
val ErrorRed = Color(0xFFEF4444)           // Error Status

// Text slate scale — single source for the greys screens used to hardcode
val TextSlate200 = Color(0xFFE2E8F0)
val TextSlate300 = Color(0xFFCBD5E1)
val TextSlate400 = Color(0xFF94A3B8)
val TextSlate500 = Color(0xFF64748B)

// Kanban status palette — mirrors the web app tokens (--status-*)
val StatusReceived = Color(0xFF64748B)
val StatusDiagnosed = Color(0xFF8B5CF6)
val StatusProgress = Color(0xFFF59E0B)
val StatusReady = Color(0xFF10B981)
val StatusDelivered = Color(0xFF3B82F6)
val StatusCancelled = Color(0xFFEF4444)

// Verdict and badge tints
val VerdictRedText = Color(0xFFFCA5A5)
val VerdictGreenText = Color(0xFFA7F3D0)
val BadgeGreenBg = Color(0xFF0F261B)
val BadgeRedBg = Color(0xFF2A1215)
val BadgeAmberBg = Color(0xFF2B2211)

// Glass surfaces
val GlassPanel = Color(0xCC0D1424)
val GlassPanelDeep = Color(0x99101A33)
val GlassNavBackground = Color(0xEE0B1224)
val GoldBorderSoft = Color(0x38C9A84C)
val GoldBorderFaint = Color(0x33C9A84C)
val NeuBase = Color(0xFF10192D)
val NeuBaseDeep = Color(0xFF090E1B)

// Icon size grid: 16 dense inline, 20 navigation, 24 default, 28 verdicts/emphasis

// Money: one formatter for the whole app — grouped, no trailing .0
fun formatDzd(amount: Double?): String =
    java.text.DecimalFormat("#,##0.##").format(amount ?: 0.0)


val AlmaraiFamily = FontFamily(
    Font(R.font.almarai_regular, FontWeight.Normal),
    Font(R.font.almarai_bold, FontWeight.Bold)
)

val CairoFamily = FontFamily(
    Font(R.font.cairo_regular, FontWeight.Normal),
    Font(R.font.cairo_bold, FontWeight.Bold)
)

val SovereignTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = CairoFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        color = TextMain
    ),
    headlineMedium = TextStyle(
        fontFamily = CairoFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        color = TextMain
    ),
    titleLarge = TextStyle(
        fontFamily = CairoFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        color = AlgerianGold
    ),
    titleMedium = TextStyle(
        fontFamily = AlmaraiFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        color = TextMain
    ),
    bodyLarge = TextStyle(
        fontFamily = AlmaraiFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        color = TextMain
    ),
    bodyMedium = TextStyle(
        fontFamily = AlmaraiFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        color = TextSlate300
    ),
    labelSmall = TextStyle(
        fontFamily = AlmaraiFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        color = TextMuted
    )
)

private val DarkColorScheme = darkColorScheme(
    primary = AlgerianGold,
    onPrimary = RoyalDeep,
    primaryContainer = RoyalDeep,
    onPrimaryContainer = AlgerianGoldWarm,
    secondary = RoyalMid,
    onSecondary = TextMain,
    background = SovereignDark,
    onBackground = TextMain,
    surface = SurfaceCard,
    onSurface = TextMain,
    surfaceVariant = SurfaceCardElevated,
    onSurfaceVariant = TextSlate200,
    error = ErrorRed,
    onError = Color.White
)

@Composable
fun PhoneProTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = SovereignTypography,
        content = content
    )
}

// -------------------------------------------------------------
// Sovereign Glassmorphic & Neumorphic Design Primitives
// -------------------------------------------------------------

fun Modifier.glassmorphic(
    cornerRadius: Dp = 16.dp,
    backgroundColor: Color = GlassPanel,
    borderColor: Color = GoldBorderFaint,
    borderWidth: Dp = 1.dp
): Modifier = this
    .shadow(elevation = 6.dp, shape = RoundedCornerShape(cornerRadius), spotColor = Color(0x80000000))
    .background(
        brush = Brush.verticalGradient(
            colors = listOf(
                backgroundColor,
                SovereignDark.copy(alpha = 0.6f)
            )
        ),
        shape = RoundedCornerShape(cornerRadius)
    )
    .border(
        width = borderWidth,
        brush = Brush.verticalGradient(
            colors = listOf(
                borderColor,
                Color(0x10FFFFFF)
            )
        ),
        shape = RoundedCornerShape(cornerRadius)
    )

fun Modifier.neumorphic(
    cornerRadius: Dp = 14.dp,
    baseColor: Color = NeuBase,
    highlightColor: Color = Color(0x2EFFFFFF),
    shadowColor: Color = Color(0x73000000),
    elevation: Dp = 4.dp
): Modifier = this
    .shadow(
        elevation = elevation,
        shape = RoundedCornerShape(cornerRadius),
        spotColor = shadowColor,
        ambientColor = highlightColor
    )
    .background(
        brush = Brush.linearGradient(
            colors = listOf(
                baseColor,
                NeuBaseDeep
            ),
            start = Offset(0f, 0f),
            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        ),
        shape = RoundedCornerShape(cornerRadius)
    )
    .border(
        width = 1.dp,
        brush = Brush.linearGradient(
            colors = listOf(
                highlightColor,
                Color.Transparent,
                shadowColor
            ),
            start = Offset(0f, 0f),
            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        ),
        shape = RoundedCornerShape(cornerRadius)
    )

