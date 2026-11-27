package com.seyir.ekran

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Limit / odak / uyku vakti engeli ve bilinçli duraklama ekranı. */
class BlockActivity : ComponentActivity() {
    private var pkg by mutableStateOf("")
    private var reason by mutableStateOf(Reason.LIMIT)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        read(intent)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() { home() } })
        setContent { SeyirTheme { key(pkg, reason) { BlockScreen(pkg, reason) } } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); read(intent) }
    private fun read(i: Intent) { pkg = i.getStringExtra("pkg") ?: ""; reason = runCatching { Reason.valueOf(i.getStringExtra("reason") ?: "") }.getOrDefault(Reason.LIMIT) }

    fun home() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish()
    }

    fun proceed() { Guard.pass = pkg; Guard.fg = pkg; Apps.open(this, pkg); finish() }

    @Composable
    private fun BlockScreen(pkg: String, reason: Reason) {
        val s = Store.s
        val label = Apps.label(this, pkg)
        val used = remember(pkg) { Analyzer.todayUse(this, force = true)[pkg] ?: 0L }
        val opens = remember(pkg) { Analyzer.compute(this, today()).apps.firstOrNull { it.pkg == pkg }?.launches ?: 0 }
        val color = when (reason) { Reason.LIMIT -> C.Amber; Reason.FOCUS -> C.Indigo; Reason.BEDTIME -> C.Sky; Reason.PAUSE -> C.Teal }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(color.copy(alpha = 0.25f), C.Bg, C.Bg))).systemBarsPadding().padding(28.dp)) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                if (reason == Reason.PAUSE) Breath(color, s.pauseSec) else {
                    Box(Modifier.size(110.dp).clip(CircleShape).background(color.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                        Icon(when (reason) { Reason.FOCUS -> Icons.Rounded.CenterFocusStrong; Reason.BEDTIME -> Icons.Rounded.Bedtime; else -> Icons.Rounded.HourglassBottom }, null, tint = color, modifier = Modifier.size(54.dp))
                    }
                }
                Spacer(Modifier.height(24.dp))
                Row(verticalAlignment = Alignment.CenterVertically) { AppIcon(pkg, 28.dp); Text("  $label", fontWeight = FontWeight.SemiBold, fontSize = 18.sp) }
                Spacer(Modifier.height(12.dp))
                val (title, body) = when (reason) {
                    Reason.LIMIT -> "Bugünlük süre doldu" to "${Store.rule(pkg)?.limitMin ?: 0} dakikalık limitine ulaştın. Bugün ${Fmt.dur(used)} kullandın, $opens kez açtın."
                    Reason.FOCUS -> "Odak modundasın" to "Bitmesine ${((Store.data.focusUntil - now()) / 60_000 + 1)} dakika var. Odaklandığın işe geri dön — $label seni bekler."
                    Reason.BEDTIME -> "Uyku vakti 🌙" to "${Fmt.hm(s.bedFrom)}–${Fmt.hm(s.bedTo)} arası dinlenme zamanı. Ekran ışığı uykuya dalmayı zorlaştırır."
                    Reason.PAUSE -> "Bir nefes al" to "Bugün $label uygulamasını $opens kez açtın ve ${Fmt.dur(used)} kullandın.\nGerçekten şimdi mi açmak istiyorsun?"
                }
                Text(title, fontWeight = FontWeight.Black, fontSize = 28.sp, textAlign = TextAlign.Center)
                Text(body, color = Muted, fontSize = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { home() }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(containerColor = color)) {
                    Text(if (reason == Reason.PAUSE) "Vazgeç" else "Ana ekrana dön", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color(0xFF0A0F18))
                }
                when (reason) {
                    Reason.LIMIT -> if (!s.strict) {
                        val left = s.maxExtra - Store.extraUsed(pkg)
                        if (left > 0) OutlinedButton(onClick = { Store.grantExtra(pkg); Analyzer.todayUse(this@BlockActivity, force = true); proceed() }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(18.dp)) {
                            Text("5 dakika daha ($left hak kaldı)", color = C.Ink)
                        } else Text("Bugünkü ek süre hakların bitti.", color = Muted, modifier = Modifier.align(Alignment.CenterHorizontally))
                    }
                    Reason.BEDTIME -> if (!s.strict) OutlinedButton(onClick = { Store.update { it.copy(bedSnoozeUntil = now() + 15 * 60_000) }; proceed() }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(18.dp)) { Text("15 dakika ertele", color = C.Ink) }
                    Reason.PAUSE -> {
                        var wait by remember { mutableIntStateOf(s.pauseSec) }
                        LaunchedEffect(Unit) { while (wait > 0) { delay(1000); wait-- } }
                        OutlinedButton(onClick = { proceed() }, Modifier.fillMaxWidth().height(50.dp), enabled = wait == 0, shape = RoundedCornerShape(18.dp)) {
                            Text(if (wait > 0) "Yine de aç ($wait)" else "Yine de aç", color = if (wait > 0) Muted else C.Ink)
                        }
                    }
                    Reason.FOCUS -> Text(if (s.strict) "Katı mod açık: odak bitene kadar engel kalkmaz." else "Odağı Seyir'den bitirebilirsin.", color = Muted, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                }
            }
        }
    }

    @Composable
    private fun Breath(color: Color, sec: Int) {
        val t = rememberInfiniteTransition(label = "nefes")
        val sc by t.animateFloat(0.7f, 1.15f, infiniteRepeatable(tween(4000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "s")
        val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(8000, easing = LinearEasing)), label = "p")
        Box(Modifier.size(170.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(170.dp).scale(sc).clip(CircleShape).background(Brush.radialGradient(listOf(color.copy(alpha = 0.55f), color.copy(alpha = 0.05f)))))
            Text(if (phase < 0.5f) "nefes al" else "nefes ver", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        }
    }
}
