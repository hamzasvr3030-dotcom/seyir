package com.seyir.ekran

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object C {
    val Bg = Color(0xFF070B12); val Surface = Color(0xFF101722); val Surface2 = Color(0xFF182131); val Line = Color(0xFF243044)
    val Ink = Color(0xFFE8EDF5); val Muted = Color(0xFF8A96AD)
    val Teal = Color(0xFF2DD4BF); val Indigo = Color(0xFF7C8CFF); val Amber = Color(0xFFF5B14C); val Red = Color(0xFFF0606B)
    val Green = Color(0xFF4ADE80); val Pink = Color(0xFFF472B6); val Sky = Color(0xFF38BDF8)
}
val Muted get() = C.Muted

@Composable
fun SeyirTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(primary = C.Teal, onPrimary = Color(0xFF00201C), secondary = C.Indigo, background = C.Bg, surface = C.Surface,
        surfaceVariant = C.Surface2, onSurface = C.Ink, onBackground = C.Ink, onSurfaceVariant = C.Muted, outline = C.Line, error = C.Red,
        surfaceContainer = C.Surface, surfaceContainerHigh = C.Surface2, surfaceContainerHighest = C.Surface2, surfaceContainerLow = C.Surface)) {
        androidx.compose.runtime.CompositionLocalProvider(LocalContentColor provides C.Ink, content = content)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, pad: Dp = 16.dp, accent: Color? = null, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(modifier.clip(shape).background(if (accent != null) Brush.linearGradient(listOf(accent.copy(alpha = 0.18f), C.Surface)) else Brush.linearGradient(listOf(C.Surface, C.Surface)))
        .border(1.dp, if (accent != null) accent.copy(alpha = 0.3f) else C.Line, shape).let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(pad), content = content)
}

@Composable
fun Section(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
        if (action != null) Text(action, color = C.Teal, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onAction?.invoke() }.padding(4.dp))
    }
}

@Composable
fun Tile(value: String, label: String, icon: ImageVector, color: Color, modifier: Modifier = Modifier) {
    Card(modifier, pad = 12.dp) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        Text(value, fontWeight = FontWeight.Bold, fontSize = 19.sp, modifier = Modifier.padding(top = 6.dp), maxLines = 1)
        Text(label, color = Muted, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
fun Ring(progress: Float, size: Dp, stroke: Dp, color: Color, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val st = stroke.toPx(); val inset = st / 2
            val sz = Size(this.size.width - st, this.size.height - st)
            drawArc(C.Surface2, -90f, 360f, false, Offset(inset, inset), sz, style = Stroke(st))
            val p = progress.coerceIn(0f, 1f)
            drawArc(Brush.sweepGradient(listOf(color, C.Indigo, color)), -90f, 360f * p, false, Offset(inset, inset), sz, style = Stroke(st, cap = StrokeCap.Round))
            if (progress > 1f) drawArc(C.Red, -90f, 360f * (progress - 1f).coerceAtMost(1f), false, Offset(inset, inset), sz, style = Stroke(st * 0.45f, cap = StrokeCap.Round))
        }
        content()
    }
}

@Composable
fun Bar(p: Float, color: Color, modifier: Modifier = Modifier.fillMaxWidth()) {
    Box(modifier.height(6.dp).clip(CircleShape).background(C.Surface2)) {
        Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(color))
    }
}

/** Basit sütun grafik; goal > 0 ise kesikli hedef çizgisi. */
@Composable
fun Columns(values: List<Long>, labels: List<String>, color: Color, height: Dp = 120.dp, goal: Long = 0, highlight: Int = -1, onClick: ((Int) -> Unit)? = null) {
    val max = maxOf(values.maxOrNull() ?: 0, goal, 1)
    Column {
        Box(Modifier.fillMaxWidth().height(height)) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                values.forEachIndexed { i, v ->
                    Box(Modifier.weight(1f).fillMaxHeight().let { m -> if (onClick != null) m.clickable { onClick(i) } else m }, contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().fillMaxHeight((v.toFloat() / max).coerceAtLeast(if (v > 0) 0.02f else 0f)).clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                            .background(if (i == highlight) C.Amber else if (goal > 0 && v > goal) C.Red.copy(alpha = 0.85f) else color))
                    }
                }
            }
            if (goal > 0) Canvas(Modifier.fillMaxSize()) {
                val y = size.height * (1f - goal.toFloat() / max)
                drawLine(C.Amber, Offset(0f, y), Offset(size.width, y), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            labels.forEach { Text(it, Modifier.weight(1f), fontSize = 10.sp, color = Muted, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
    }
}

@Composable
fun AppIcon(pkg: String, size: Dp = 36.dp) {
    val ctx = LocalContext.current
    val bmp = remember(pkg) { Apps.icon(ctx, pkg) }
    if (bmp != null) Image(bmp, null, Modifier.size(size).clip(RoundedCornerShape(size / 4)))
    else Box(Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(C.Surface2), contentAlignment = Alignment.Center) { Text(Apps.label(ctx, pkg).take(1), fontWeight = FontWeight.Bold) }
}

@Composable
fun Chip(text: String, selected: Boolean, color: Color = C.Teal, onClick: () -> Unit) {
    Text(text, fontSize = 14.sp, color = if (selected) Color(0xFF00201C) else C.Ink, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.clip(CircleShape).background(if (selected) color else C.Surface2).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp))
}

@Composable
fun SettingRow(icon: ImageVector, title: String, sub: String? = null, color: Color = C.Teal, trailing: @Composable (() -> Unit)? = null, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(color.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = color, modifier = Modifier.size(20.dp)) }
        Column(Modifier.padding(start = 12.dp).weight(1f)) { Text(title, fontWeight = FontWeight.Medium, fontSize = 15.sp); if (sub != null) Text(sub, color = Muted, fontSize = 13.sp) }
        trailing?.invoke()
    }
}

@Composable
fun Toggle(icon: ImageVector, title: String, sub: String?, value: Boolean, color: Color = C.Teal, onChange: (Boolean) -> Unit) =
    SettingRow(icon, title, sub, color, { Switch(value, onChange, colors = SwitchDefaults.colors(checkedTrackColor = color, checkedThumbColor = Color.White)) }) { onChange(!value) }

/** **kalın** işaretli metni biçimler. */
fun rich(s: String): AnnotatedString = buildAnnotatedString {
    var bold = false
    s.split("**").forEach { part -> if (bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = C.Ink)) { append(part) } else append(part); bold = !bold }
}
