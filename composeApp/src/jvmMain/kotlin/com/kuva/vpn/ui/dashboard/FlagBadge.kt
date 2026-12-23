package com.kuva.vpn.ui.dashboard

// PATCH 073z: the drawn flags were ugly - the user is right. The exit-IP
// card's emoji flags (regional-indicator pairs) render beautifully on
// Windows, so FlagBadge now renders the SAME emoji instead of a drawn
// badge. Same call sites (chip + country sheet rows) need no surgery:
// replace this file and both pick the new rendering up.
// Unknown codes keep the neutral ISO-letters badge.

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** same renderer as the dashboard's flagOf - regional-indicator emoji. */
private fun flagEmoji(cc: String): String = try {
    cc.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
} catch (_: Exception) { "" }

@Composable
fun FlagBadge(cc: String, badgeSize: Dp = 18.dp) {
    val code = cc.uppercase()
    if (code.length != 2 || code.any { it < 'A' || it > 'Z' }) {
        Box(
            Modifier
                .size(badgeSize)
                .clip(CircleShape)
                .background(Color(0xFF39344E)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                code.take(2),
                fontSize = (badgeSize.value * 0.42f).sp,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
            )
        }
        return
    }
    Text(
        flagEmoji(code),
        fontSize = (badgeSize.value * 0.72f).sp,
        // give the glyph a touch more room than the nominal badge so the
        // emoji never clips at 16-18 dp
        modifier = Modifier.size(badgeSize + 4.dp),
    )
}
