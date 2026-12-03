package com.whispercppdemo.ui.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.whispercppdemo.ui.theme.Amber
import com.whispercppdemo.ui.theme.Coral
import java.util.Locale
import kotlin.math.max

fun prettyModelName(fileName: String): String = fileName.removePrefix("ggml-").removeSuffix(".bin")

fun formatMb(mb: Float): String =
    if (mb >= 1024f) String.format(Locale.US, "%.2f GB", mb / 1024f) else String.format(Locale.US, "%.0f MB", mb)

fun formatNumber(value: Float, decimals: Int): String = String.format(Locale.US, "%." + decimals + "f", value)

/** Green-ish below 50, amber below 80, red above (0..100). */
@Composable
fun usageColor(percent: Float): Color {
    val scheme = MaterialTheme.colorScheme
    return when {
        percent < 50f -> scheme.primary
        percent < 80f -> Amber
        else -> Coral
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(text = text, color = color, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun StatRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun AppTabBar(titles: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surface)
            .horizontalScroll(rememberScrollState())
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        titles.forEachIndexed { index, title ->
            val isSelected = index == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isSelected) scheme.primary else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = title,
                    color = if (isSelected) scheme.onPrimary else scheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
fun ChoiceChip(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    val textColor = if (selected) scheme.onPrimary else scheme.onSurface
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) scheme.primary else Color.Transparent)
            .border(1.dp, if (selected) scheme.primary else scheme.outlineVariant, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = textColor.copy(alpha = if (enabled) 1f else 0.45f),
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
fun LabeledSwitch(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Big round record button: microphone when idle, stop square while listening. */
@Composable
fun MicButton(active: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val background = when {
        !enabled -> scheme.surfaceVariant
        active -> scheme.error
        else -> scheme.primary
    }
    val foreground = when {
        !enabled -> scheme.onSurfaceVariant
        active -> scheme.onError
        else -> scheme.onPrimary
    }
    Box(
        modifier = Modifier
            .size(84.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(36.dp)) {
            val w = size.width
            val h = size.height
            if (active) {
                drawRoundRect(
                    color = foreground,
                    topLeft = Offset(w * 0.2f, h * 0.2f),
                    size = Size(w * 0.6f, h * 0.6f),
                    cornerRadius = CornerRadius(w * 0.12f, w * 0.12f)
                )
            } else {
                drawRoundRect(
                    color = foreground,
                    topLeft = Offset(w * 0.35f, 0f),
                    size = Size(w * 0.3f, h * 0.58f),
                    cornerRadius = CornerRadius(w * 0.15f, w * 0.15f)
                )
                drawArc(
                    color = foreground,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.17f, h * 0.2f),
                    size = Size(w * 0.66f, h * 0.5f),
                    style = Stroke(width = w * 0.08f, cap = StrokeCap.Round)
                )
                drawLine(
                    color = foreground,
                    start = Offset(w * 0.5f, h * 0.7f),
                    end = Offset(w * 0.5f, h * 0.92f),
                    strokeWidth = w * 0.08f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = foreground,
                    start = Offset(w * 0.32f, h * 0.94f),
                    end = Offset(w * 0.68f, h * 0.94f),
                    strokeWidth = w * 0.08f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

/** Scrolling equaliser-style bars showing the microphone level. */
@Composable
fun LevelBars(levels: List<Float>, active: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val bars = 48
        val slot = size.width / bars
        val barWidth = slot * 0.55f
        val alpha = if (active) 1f else 0.3f
        for (i in 0 until bars) {
            val index = levels.size - bars + i
            val level = if (index >= 0 && index < levels.size) levels[index] else 0f
            val barHeight = max(size.height * 0.08f, size.height * level.coerceIn(0f, 1f))
            drawRoundRect(
                color = color.copy(alpha = alpha),
                topLeft = Offset(i * slot + (slot - barWidth) / 2f, (size.height - barHeight) / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

/** Line chart of the last [slots] samples; [maxValue] is the top of the chart. */
@Composable
fun Sparkline(values: List<Float>, maxValue: Float, color: Color, modifier: Modifier = Modifier, slots: Int = 60) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawLine(color = gridColor, start = Offset(0f, h), end = Offset(w, h), strokeWidth = 2f)
        drawLine(color = gridColor, start = Offset(0f, 0f), end = Offset(w, 0f), strokeWidth = 1f)
        if (values.size < 2 || maxValue <= 0f) {
            return@Canvas
        }
        val path = Path()
        val first = slots - values.size
        values.forEachIndexed { i, v ->
            val x = w * (first + i) / (slots - 1).toFloat()
            val y = h - (v / maxValue).coerceIn(0f, 1f) * h
            if (i == 0) {
                path.moveTo(x, y)
            } else {
                path.lineTo(x, y)
            }
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}
