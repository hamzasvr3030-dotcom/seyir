package com.seyir.ekran

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Limit / odak / profil / uyku vakti engeli ve bilinçli duraklama ekranı (Seyir 2.0). */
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
    /** Vazgeç → Rota'nın sıradaki görevi (Rota yoksa ana ekran). */
    fun giveUp() { if (Eco.installed(this, Eco.ROTA) && Eco.openRota(this)) finish() else home() }

    fun proceed() { Guard.pass = pkg; Guard.fg = pkg; Apps.open(this, pkg); finish() }

    private fun extraKey(r: Reason) = when (r) { Reason.CATEGORY -> "cat:${Apps.cat(this, pkg)}"; Reason.OPENS -> "open:$pkg"; Reason.PROFILE -> "prof:$pkg"; else -> pkg }

    /** Ek süre ver: limit/kategori/açılış hakkı ya da profil için 5 dk izin. */
    fun grant(r: Reason) {
        val k = extraKey(r)
        Store.grantExtra(k)
        if (r == Reason.PROFILE) Store.update { it.copy(pauseSnooze = it.pauseSnooze + ("prof:$pkg" to now() + 5 * 60_000L)) }
        Analyzer.todayUse(this, force = true); proceed()
    }

    @Composable
    private fun BlockScreen(pkg: String, reason: Reason) {
        val s = Store.s
        val label = Apps.label(this, pkg)
        val cat = remember(pkg) { Apps.cat(this, pkg) }
        var used by remember { mutableLongStateOf(0L) }
        var opens by remember { mutableIntStateOf(0) }
        var next by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(pkg) {
            withContext(Dispatchers.Default) {
                used = Analyzer.todayUse(this@BlockActivity, force = true)[pkg] ?: 0L
                opens = Analyzer.todayLaunches(this@BlockActivity)[pkg] ?: 0
                next = Eco.rotaNext(this@BlockActivity)
            }
        }
        val color = when (reason) { Reason.LIMIT, Reason.CATEGORY, Reason.OPENS -> C.Amber; Reason.FOCUS -> C.Indigo; Reason.BEDTIME -> C.Sky; Reason.PROFILE -> C.Indigo; Reason.PAUSE -> C.Teal }
        val catLim = s.catLimits[cat] ?: 0
        val prof = remember { Profiles.active(this) }
        var intent by remember { mutableStateOf<String?>(null) }
        var wait by remember { mutableIntStateOf(s.pauseSec) }
        LaunchedEffect(Unit) { while (wait > 0) { delay(1000); wait-- } }
        var friendAsk by remember { mutableStateOf<Reason?>(null) }

        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(color.copy(alpha = 0.18f), C.Bg, C.Bg))).systemBarsPadding()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 26.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Cap(when (reason) { Reason.PAUSE -> "Bilinçli duraklama"; Reason.FOCUS -> "Odak modu"; Reason.BEDTIME -> "Uyku vakti"; Reason.PROFILE -> "${prof?.emoji ?: ""} ${prof?.name ?: "Profil"}"; Reason.CATEGORY -> "Kategori limiti"; Reason.OPENS -> "Açılış limiti"; Reason.LIMIT -> "Günlük limit" }, color)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) { AppIcon(pkg, 26.dp); Text("  $label", fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
                Spacer(Modifier.height(10.dp))
                val title = when (reason) {
                    Reason.PAUSE -> "$label'ı açmak üzeresin"
                    Reason.LIMIT -> "Bugünlük süre doldu"
                    Reason.CATEGORY -> "$cat süren doldu"
                    Reason.OPENS -> "Bugünlük açılış hakkın bitti"
                    Reason.FOCUS -> "Odaktasın"
                    Reason.BEDTIME -> "Dinlenme zamanı 🌙"
                    Reason.PROFILE -> "${prof?.name ?: "Bu profil"} sürüyor"
                }
                Text(title, fontFamily = InterDisplay, fontWeight = FontWeight.Bold, fontSize = 26.sp, textAlign = TextAlign.Center, lineHeight = 31.sp)
                val sub = when (reason) {
                    Reason.PAUSE -> "Bugün ${Fmt.dur(used)}" + if (catLim > 0) " · ${cat.lowercase(TR)} limitin ${Fmt.dur(catLim * 60_000L)}" else " · $opens kez açtın"
                    Reason.LIMIT -> "${Store.rule(pkg)?.limitMin ?: 0} dakikalık limitine ulaştın. Bugün ${Fmt.dur(used)} kullandın, $opens kez açtın."
                    Reason.CATEGORY -> "${cat.lowercase(TR).replaceFirstChar { it.titlecase(TR) }} uygulamalarında toplam ${Fmt.dur(catLim * 60_000L)} hakkını kullandın."
                    Reason.OPENS -> "Günde en fazla ${Store.rule(pkg)?.openLimit ?: 0} açılış koymuştun; bugün $opens kez açtın."
                    Reason.FOCUS -> "Bitmesine ${((Store.data.focusUntil - now()) / 60_000 + 1)} dakika var." + Store.data.focusSource.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                    Reason.BEDTIME -> "${Fmt.hm(s.bedFrom)}–${Fmt.hm(s.bedTo)} arası dinlenme. Ekran ışığı uykuya dalmayı zorlaştırır."
                    Reason.PROFILE -> (prof?.let { Profiles.summary(it) + " · " + Profiles.rules(it) } ?: "")
                }
                Text(sub, color = Muted, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(22.dp))
                BoxBreath(color)
                Spacer(Modifier.height(22.dp))
                if (reason != Reason.FOCUS) {
                    Text("Niyetin ne?", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Spacer(Modifier.height(10.dp))
                    Narrative.INTENTS.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { (k, t) ->
                                val on = intent == k
                                Text(t, fontSize = 14.sp, textAlign = TextAlign.Center, color = if (on) C.OnAccent else C.Ink, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (on) color else C.Surface).border(1.dp, if (on) color else C.Line, RoundedCornerShape(16.dp))
                                        .clickable { if (intent == null) Store.countIntent(k); intent = k }.padding(vertical = 12.dp, horizontal = 8.dp))
                            }
                        }
                    }
                }
                if (next != null) {
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Surface).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Route, null, tint = C.Lime)
                        Column(Modifier.padding(start = 12.dp)) { Cap("Rota'da sıradaki", C.Lime); Text(next!!, fontWeight = FontWeight.Medium, maxLines = 2) }
                    }
                }
                Spacer(Modifier.height(24.dp))
                // birincil eylem: vazgeçmek (büyük, parlak)
                val rota = remember { Eco.installed(this@BlockActivity, Eco.ROTA) }
                Button(onClick = { giveUp() }, Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = C.Lime, contentColor = Color(0xFF15210A))) {
                    Text(if (rota) "Vazgeç, Rota'ya dön" else "Vazgeç", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                Spacer(Modifier.height(10.dp))
                // ikincil eylemler (sakin)
                val strictLeft = s.maxExtra - Store.extraTotal()
                val canExtra = if (s.strict) strictLeft > 0 else s.maxExtra - Store.extraUsed(extraKey(reason)) > 0
                when (reason) {
                    Reason.PAUSE -> AnimatedVisibility(wait == 0, enter = fadeIn()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Quiet("Yine de aç", Modifier.weight(1f)) { proceed() }
                            Quiet("15 dk ertele", Modifier.weight(1f)) { Store.update { it.copy(pauseSnooze = it.pauseSnooze + (pkg to now() + 15 * 60_000L)) }; proceed() }
                        }
                    }
                    Reason.LIMIT, Reason.CATEGORY, Reason.OPENS, Reason.PROFILE -> AnimatedVisibility(wait == 0, enter = fadeIn()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val t = if (reason == Reason.OPENS) "Bir kez daha aç" else "5 dk daha"
                            when {
                                Friend.on -> Quiet("$t · arkadaş kodu", Modifier.weight(1f)) { friendAsk = reason }
                                canExtra -> Quiet(t, Modifier.weight(1f)) { grant(reason) }
                                else -> {}
                            }
                            if (reason == Reason.PROFILE || reason == Reason.LIMIT) Quiet("15 dk ertele", Modifier.weight(1f), enabled = canExtra || Friend.on) {
                                if (Friend.on) friendAsk = reason else { repeat(3) { Store.grantExtra(extraKey(reason)) }; if (reason == Reason.PROFILE) Store.update { it.copy(pauseSnooze = it.pauseSnooze + ("prof:$pkg" to now() + 15 * 60_000L)) }; Analyzer.todayUse(this@BlockActivity, true); proceed() }
                            }
                        }
                    }
                    Reason.BEDTIME -> if (!s.strict || canExtra) Quiet("15 dk ertele", Modifier.fillMaxWidth()) { Store.update { it.copy(bedSnoozeUntil = now() + 15 * 60_000) }; if (s.strict) Store.grantExtra("bed"); proceed() }
                    Reason.FOCUS -> Text(if (s.strict) "Katı mod açık: odak bitene kadar engel kalkmaz." else "Odağı Seyir'den bitirebilirsin.", color = Muted, fontSize = 13.sp)
                }
                if (wait > 0 && reason != Reason.FOCUS) Text("${wait} sn sonra diğer seçenekler görünecek", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                if (s.strict && reason != Reason.FOCUS) Row(Modifier.padding(top = 14.dp).clip(CircleShape).background(C.Red.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Gavel, null, tint = C.Red, modifier = Modifier.size(14.dp))
                    Text("  Katı mod · kalan ek hak ${strictLeft.coerceAtLeast(0)}/${s.maxExtra}" + if (Friend.on) " · arkadaş kilidi" else "", color = C.Red, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        friendAsk?.let { r ->
            var code by remember { mutableStateOf("") }
            var err by remember { mutableStateOf(false) }
            AlertDialog(onDismissRequest = { friendAsk = null }, title = { Text("Arkadaşının kodu") },
                text = { Column {
                    Text("Ek süre için katı mod PIN'ini verdiğin arkadaşından kodu iste.", color = Muted, fontSize = 14.sp)
                    OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6); err = false }, Modifier.padding(top = 12.dp), singleLine = true, isError = err,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), supportingText = { if (err) Text("Kod yanlış") })
                } },
                confirmButton = { TextButton(onClick = { if (Friend.check(code)) { friendAsk = null; Store.grantExtra("friend:${extraKey(r)}"); grant(r) } else err = true }) { Text("Onayla") } },
                dismissButton = { TextButton(onClick = { friendAsk = null }) { Text("Vazgeç") } })
        }
    }

    @Composable
    private fun Quiet(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
        OutlinedButton(onClick = onClick, modifier.height(50.dp), enabled = enabled, shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, C.Line)) {
            Text(text, color = if (enabled) C.Ink.copy(alpha = 0.8f) else Muted, fontSize = 14.sp, maxLines = 1)
        }
    }

    /** 4-4-4 kutu nefesi: al · tut · ver. */
    @Composable
    private fun BoxBreath(color: Color) {
        val t = rememberInfiniteTransition(label = "nefes")
        val ph by t.animateFloat(0f, 3f, infiniteRepeatable(tween(12_000, easing = LinearEasing)), label = "faz")
        val stage = ph.toInt().coerceIn(0, 2)
        val f = ph - stage
        val scale = when (stage) { 0 -> 0.62f + 0.38f * FastOutSlowInEasing.transform(f); 1 -> 1f; else -> 1f - 0.38f * FastOutSlowInEasing.transform(f) }
        val sec = 4 - (f * 4).toInt().coerceAtMost(3)
        Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val st = 6.dp.toPx(); val inset = st / 2
                drawArc(C.Surface2, 0f, 360f, false, Offset(inset, inset), Size(size.width - st, size.height - st), style = Stroke(st))
                drawArc(Brush.sweepGradient(listOf(color, C.Lime, color)), -90f + stage * 120f, 120f * f, false, Offset(inset, inset), Size(size.width - st, size.height - st), style = Stroke(st, cap = StrokeCap.Round))
                val r = size.minDimension / 2 * 0.78f * scale
                drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.55f), color.copy(alpha = 0.06f)), center, r), r)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(listOf("Nefes al", "Tut", "Nefes ver")[stage], fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
                Text("$sec", fontFamily = InterDisplay, fontWeight = FontWeight.Bold, fontSize = 30.sp, color = C.Ink.copy(alpha = 0.9f))
                Text("4 · 4 · 4", color = Muted, fontSize = 12.sp)
            }
        }
    }
}
