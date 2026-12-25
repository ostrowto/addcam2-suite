package com.example.addcam2

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Federal Standard Blue design palette for AddCam 2.
 */
object AcColors {
    val BgDeep = Color(0xFF004472)        // Main backdrop
    val Well = Color(0xFF0F4267)          // Inner control well / recessed panel
    val SurfaceCard = Color(0xFF09568D)   // Card & dialog surface
    val SurfaceRaised = Color(0xFF0D649E) // Highlighted button / tile
    val Border = Color(0xFF3B6BA5)        // Standard hairline border
    val BorderBright = Color(0xFF47ADD5)  // Focused / active border
    val Cyan = Color(0xFF0090C7)          // Primary Federal cyan accent
    val CyanLight = Color(0xFF47ADD5)     // High-contrast cyan text/highlight
    val ActionBlue = Color(0xFF0065B1)    // Primary action button
    val TextPrimary = Color(0xFFF6FBFF)   // Crisp white-blue primary text
    val TextSecondary = Color(0xFFD6E9FA) // Soft ice secondary text
    val TextMuted = Color(0xFF8EB1D6)     // Muted sky helper text
    val OkGreen = Color(0xFF2CF59B)       // Connected / live / healthy
    val AlertRed = Color(0xFFE32934)      // Recording / error / disconnect
    val LossCoral = Color(0xFFFF6B78)     // Soft error text
    val Gold = Color(0xFFFFD452)          // Warning / active badge
    val Amber = Color(0xFFFFCC00)         // Highlight / active tab
}

private val FederalBlueScheme = darkColorScheme(
    primary = AcColors.CyanLight,
    onPrimary = AcColors.TextPrimary,
    primaryContainer = AcColors.ActionBlue,
    onPrimaryContainer = AcColors.TextPrimary,
    secondary = AcColors.Cyan,
    onSecondary = AcColors.TextPrimary,
    background = AcColors.BgDeep,
    onBackground = AcColors.TextPrimary,
    surface = AcColors.SurfaceCard,
    onSurface = AcColors.TextPrimary,
    surfaceVariant = AcColors.Well,
    onSurfaceVariant = AcColors.TextSecondary,
    outline = AcColors.Border,
    error = AcColors.AlertRed,
    onError = AcColors.TextPrimary
)

@Composable
fun AddCam2Theme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FederalBlueScheme,
        content = content
    )
}

@Composable
fun LanguageSelectorPill(
    currentLang: AppLang,
    onSelect: (AppLang) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(AcColors.Well)
            .border(BorderStroke(1.dp, AcColors.Border), RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppLang.entries.forEach { lang ->
            val selected = lang == currentLang
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (selected) AcColors.Cyan else Color.Transparent)
                    .clickable { onSelect(lang) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = lang.code,
                    color = if (selected) AcColors.TextPrimary else AcColors.TextMuted,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}

/**
 * Stylized flat vector gold crown for the HOST role (no diamonds or jewels).
 */
@Composable
fun HostCrownIcon(
    size: Dp = 24.dp,
    tint: Color = AcColors.Gold,
    modifier: Modifier = Modifier
) {
    Icon(
        painter = painterResource(id = R.drawable.ic_host_crown),
        contentDescription = "HOST",
        tint = tint,
        modifier = modifier.size(size)
    )
}
