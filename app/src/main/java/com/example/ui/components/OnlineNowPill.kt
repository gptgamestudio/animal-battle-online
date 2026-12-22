package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.EmeraldOnline

/**
 * Displays the real live count of players currently marked online in Firestore presence.
 * Never fabricates placeholder counts — callers should only render it once presence data loads.
 */
@Composable
fun OnlineNowPill(
    onlineCount: Int,
    modifier: Modifier = Modifier,
    label: String = "ONLINE",
    testTag: String = "online_now_pill",
    onClick: (() -> Unit)? = null
) {
    val safeCount = onlineCount.coerceAtLeast(0)
    val accessibilityText = if (safeCount == 1) "1 player online now" else "$safeCount players online now"
    val interactiveModifier = if (onClick != null) {
        Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
    } else {
        Modifier
    }

    Surface(
        color = EmeraldOnline.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, EmeraldOnline.copy(alpha = 0.65f)),
        modifier = modifier
            .then(interactiveModifier)
            .semantics { contentDescription = accessibilityText }
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(EmeraldOnline.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(EmeraldOnline)
                        .border(0.5.dp, EmeraldOnline, CircleShape)
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = "$safeCount $label",
                style = MaterialTheme.typography.labelMedium,
                color = EmeraldOnline,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
