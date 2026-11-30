package com.doolan.train.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.doolan.train.R

/** The app's activity icons, matching the bottom menu. */
object ForgeIcons {
    @DrawableRes val WEEK = R.drawable.ic_tab_week
    @DrawableRes val LIFT = R.drawable.ic_tab_lift
    @DrawableRes val RUN = R.drawable.ic_tab_run
    @DrawableRes val HISTORY = R.drawable.ic_tab_history
    @DrawableRes val FOOD = R.drawable.ic_tab_food
    @DrawableRes val STRETCH = R.drawable.ic_stretch
}

/** An icon in a soft tinted circle, used at the start of list rows. */
@Composable
fun IconBadge(@DrawableRes icon: Int, tint: Color, size: Dp = 42.dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.55f))
    }
}

/**
 * The big coloured card at the top of a page: a small caption, a large title, then anything else
 * (stats, a button). [color] is the page's colour: purple for weights, orange for running.
 */
@Composable
fun HeroCard(
    caption: String,
    title: String,
    color: Color,
    @DrawableRes icon: Int? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.78f)))),
    ) {
        if (icon != null) {
            Icon(
                painterResource(icon), contentDescription = null, tint = Color.White.copy(alpha = 0.16f),
                modifier = Modifier.align(Alignment.TopEnd).padding(14.dp).size(52.dp),
            )
        }
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(caption.uppercase(), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.85f))
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White)
            content()
        }
    }
}

/** A bold section heading with an optional small note on the right. */
@Composable
fun SectionHeader(text: String, note: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        note?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** White text on a hero card. */
@Composable
fun HeroText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.92f))
}
