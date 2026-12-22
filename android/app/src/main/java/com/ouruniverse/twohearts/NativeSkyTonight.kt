package com.ouruniverse.twohearts

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private data class SkyStar(val x: Float, val y: Float, val radius: Float, val phase: Float, val speed: Float)

@Composable
internal fun NativeSkyTonightScreen(onBack: () -> Unit) {
    var meteorMode by remember { mutableStateOf(false) }
    val transition = rememberInfiniteTransition(label = "sky")
    val drift by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
        label = "sky-drift"
    )
    val stars = remember { List(190) { i ->
        val seed = (i * 73 + 19) % 997
        SkyStar((seed % 97) / 97f, ((seed * 31) % 991) / 991f,
            .45f + ((seed * 7) % 13) / 10f, (seed % 100) / 13f, .5f + (seed % 9) / 8f)
    } }
    val now = remember { LocalDateTime.now() }
    val phase = remember { moonPhaseFraction(now.toLocalDate().toEpochDay()) }
    val phaseName = remember { moonPhaseName(phase) }
    val dateLabel = remember { now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy · HH:mm", Locale("id", "ID"))) }

    Column(Modifier.fillMaxSize().background(Ink)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Violet) }
            Column(Modifier.weight(1f)) {
                Text("OUR UNIVERSE", color = Muted, fontSize = 9.sp, letterSpacing = 1.8.sp)
                Text("Sky Tonight", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            }
            Text("✦  LIVE SKY", color = Aqua, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawRect(brush = Brush.verticalGradient(listOf(Color(0xFF030713), Color(0xFF0B1734), Color(0xFF17112D))))
                // Soft aurora bands
                for (band in 0..2) {
                    val path = Path()
                    val base = h * (.46f + band * .065f)
                    for (x in 0..w.toInt() step 12) {
                        val y = base + sin(x * .012f + drift * 2f + band) * 22f
                        if (x == 0) path.moveTo(x.toFloat(), y) else path.lineTo(x.toFloat(), y)
                    }
                    path.lineTo(w, h * .78f); path.lineTo(0f, h * .78f); path.close()
                    drawPath(path, Brush.verticalGradient(listOf(
                        if (band == 1) Color(0x3349D9C8) else Color(0x337B72D8),
                        Color.Transparent
                    ), startY = h * .38f, endY = h * .78f))
                }
                stars.forEach { star ->
                    val twinkle = .35f + .65f * abs(sin(drift * 6.28f * star.speed + star.phase))
                    val tint = when ((star.phase.toInt() % 4)) {
                        0 -> Color(0xFFE8F1FF); 1 -> Color(0xFFC5D9FF)
                        2 -> Color(0xFFFFD9ED); else -> Color(0xFFD8CCFF)
                    }
                    drawCircle(tint.copy(alpha = twinkle), star.radius, Offset(star.x * w, star.y * h))
                }
                // Stylized constellation
                val points = listOf(.14f to .29f, .25f to .23f, .34f to .34f, .46f to .25f, .56f to .37f, .67f to .30f)
                for (i in 0 until points.lastIndex) {
                    drawLine(Color(0x557FA9E8), Offset(points[i].first*w, points[i].second*h),
                        Offset(points[i+1].first*w, points[i+1].second*h), 1.dp.toPx())
                }
                points.forEach { drawCircle(Color(0xFFE1EDFF), 2.2.dp.toPx(), Offset(it.first*w, it.second*h)) }
                // Moon glow and disc
                val mx = w * .77f; val my = h * .22f; val radius = w * .105f
                drawCircle(Brush.radialGradient(listOf(Color(0x668FAEFF), Color.Transparent), Offset(mx,my), radius*2.2f), radius*2.2f, Offset(mx,my))
                drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFDCE5FF), Color(0xFF7785AC)), Offset(mx-radius*.28f,my-radius*.3f), radius), radius, Offset(mx,my))
                val shadowOffset = cos(phase * 2f * PI).toFloat() * radius
                drawCircle(Color(0xFF101A35), radius * (1f - abs(cos(phase * 2f * PI).toFloat())).coerceAtLeast(.04f),
                    Offset(mx + shadowOffset, my))
                if (meteorMode) {
                    repeat(9) { i ->
                        val x = ((drift * 1.7f + i * .137f) % 1.15f) * w
                        val y = h * (.08f + ((i * 17) % 27) / 100f) + drift * 80f
                        drawLine(Color.Transparent, Offset(x, y), Offset(x + 42.dp.toPx(), y - 24.dp.toPx()), 2.dp.toPx())
                        drawLine(Color(0x99E5F2FF), Offset(x, y), Offset(x + 42.dp.toPx(), y - 24.dp.toPx()), 1.4.dp.toPx())
                    }
                }
                // Horizon silhouette
                val horizon = Path().apply {
                    moveTo(0f,h*.88f); lineTo(w*.16f,h*.80f); lineTo(w*.28f,h*.86f)
                    lineTo(w*.48f,h*.77f); lineTo(w*.63f,h*.85f); lineTo(w*.82f,h*.79f)
                    lineTo(w,h*.86f); lineTo(w,h); lineTo(0f,h); close()
                }
                drawPath(horizon, Color(0xFF080D1C))
            }
            Column(Modifier.align(Alignment.TopStart).padding(18.dp)) {
                Text("THE NIGHT IS YOURS", color = Color(0xFFC9D8F5), fontSize = 9.sp, letterSpacing = 2.sp)
                Text("Look up. Find our stars.", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
                Text(dateLabel, color = Color(0xFFD5DDF1), fontSize = 10.sp)
                Text("Visualisasi artistik · bukan peta astronomi presisi", color = Color(0xFF9AA8C7), fontSize = 9.sp)
            }
        }
        Card(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Panel2)
        ) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("☾", color = Color(0xFFE3E9FF), fontSize = 34.sp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("FASE BULAN", color = Muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                    Text(phaseName, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("Usia bulan sekitar ${(phase * 29.530588).toInt()} hari", color = Muted, fontSize = 10.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${(phase * 100).toInt()}%", color = Violet, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("siklus lunar", color = Muted, fontSize = 9.sp)
                }
            }
        }
        OutlinedButton(
            onClick = { meteorMode = !meteorMode },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 16.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = if (meteorMode) Aqua else Violet)
        ) {
            Text(if (meteorMode) "Matikan hujan meteor" else "✧  Aktifkan hujan meteor")
        }
    }
}

private fun moonPhaseFraction(epochDay: Long): Double {
    val knownNewMoon = java.time.LocalDate.of(2000, 1, 6).toEpochDay()
    val synodicMonth = 29.53058867
    return (((epochDay - knownNewMoon).toDouble() % synodicMonth) + synodicMonth) % synodicMonth / synodicMonth
}

private fun moonPhaseName(fraction: Double): String {
    val names = listOf("Bulan Baru", "Sabit Muda", "Perbani Awal", "Cembung Muda", "Purnama", "Cembung Tua", "Perbani Akhir", "Sabit Tua")
    return names[((fraction * 8 + .5).toInt()) % 8]
}
