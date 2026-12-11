package app.voxen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun LargeTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, fontSize = 34.sp, fontWeight = FontWeight.Bold,
        color = vox().text, letterSpacing = 0.2.sp)
}

/** A titled, rounded, grouped card in the iOS "inset grouped list" style. */
@Composable
fun GroupedSection(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) {
            Text(title.uppercase(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                color = vox().textMuted, letterSpacing = 0.8.sp,
                modifier = Modifier.padding(start = 20.dp, bottom = 8.dp))
        }
        Column(
            Modifier.fillMaxWidth()
                .background(vox().card, RoundedCornerShape(16.dp))
                .padding(vertical = 4.dp),
        ) { content() }
    }
}

@Composable
fun GroupRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    tint: Color = vox().accent,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        icon?.let {
            Box(
                Modifier.size(30.dp).background(tint.copy(alpha = 0.15f), RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(it, null, Modifier.size(18.dp), tint = tint)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, color = vox().text)
            if (subtitle != null) {
                Text(subtitle, fontSize = 13.sp, color = vox().textMuted, lineHeight = 16.sp)
            }
        }
        trailing()
    }
}

@Composable
fun VoxButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val p = vox()
    val bg = when {
        !enabled -> p.accent.copy(alpha = 0.3f)
        danger -> p.danger
        primary -> p.accent
        else -> p.card
    }
    val fg = if (!primary && !danger) p.text else Color.White
    Box(
        modifier
            .fillMaxWidth()
            .height(50.dp)
            .background(bg, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Circular progress ring used for recording countdown and conversion progress. */
@Composable
fun ProgressRing(
    progress: Float?,
    modifier: Modifier = Modifier,
    stroke: Float = 8f,
    color: Color = vox().accent,
) {
    androidx.compose.foundation.Canvas(modifier) {
        val s = size.minDimension
        drawArc(
            color = color.copy(alpha = 0.2f), startAngle = -90f, sweepAngle = 360f, useCenter = false,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
            topLeft = Offset(stroke, stroke), size = Size(s - 2 * stroke, s - 2 * stroke),
        )
        if (progress != null) {
            drawArc(
                color = color, startAngle = -90f, sweepAngle = 360f * progress.coerceIn(0f, 1f), useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
                topLeft = Offset(stroke, stroke), size = Size(s - 2 * stroke, s - 2 * stroke),
            )
        }
    }
}

fun formatDuration(ms: Long): String {
    val total = ms / 1000
    return "%d:%02d".format(total / 60, total % 60)
}
