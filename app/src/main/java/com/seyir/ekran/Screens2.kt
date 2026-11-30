package com.seyir.ekran

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle

// ============================ Analiz ============================
@Composable
fun AnalysisScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val d = Store.data
    var day by remember { mutableLongStateOf(today()) }
    val r = Store.report(day)
    var period by remember { mutableIntStateOf(0) } // 0 hafta, 1 ay
    var sleep by remember { mutableStateOf<List<Sleep.Night>?>(null) }
    var moodFx by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var kadraj by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(Unit) { withContext(Dispatchers.Default) { sleep = Sleep.nights(ctx); moodFx = Sleep.moodEffect(ctx) } }
    LaunchedEffect(day) { kadraj = withContext(Dispatchers.Default) { Eco.kadraj(ctx, day) } }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) scope.launch { val ok = withContext(Dispatchers.Default) { MonthlyPdf.write(ctx, YearMonth.now(), uri) }; android.widget.Toast.makeText(ctx, if (ok) "Aylık rapor kaydedildi" else "Rapor kaydedilemedi", android.widget.Toast.LENGTH_SHORT).show() }
    }
    LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 30.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Cap(if (day == today()) "Akşam raporu · ${Fmt.hm(Store.s.reportAt)}" else Fmt.dayLabel(day), C.Teal)
                    Text("Günün analizi", fontFamily = InterDisplay, fontWeight = FontWeight.Bold, fontSize = 28.sp)
                }
                IconButton(onClick = { day-- }) { Icon(Icons.Rounded.ChevronLeft, "Önceki gün") }
                IconButton(onClick = { day++ }, enabled = day < today()) { Icon(Icons.Rounded.ChevronRight, "Sonraki gün") }
            }
            if (r == null) Text("Bu güne ait rapor yok.", color = Muted, modifier = Modifier.padding(vertical = 30.dp))
        }
        if (r != null) item {
            // anlatı raporu
            val lines = remember(r.updated) { Narrative.evening(ctx, r) }
            Card(Modifier.fillMaxWidth().padding(top = 12.dp), accent = C.Teal) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ScoreBadge(r.score)
                    Column(Modifier.padding(start = 12.dp)) { Text("Odak puanı", color = Muted, fontSize = 12.sp); Text(Score.label(r.score).replaceFirstChar { it.titlecase(TR) }, fontWeight = FontWeight.SemiBold) }
                }
                Spacer(Modifier.height(10.dp))
                if (lines.isEmpty()) Text("Gün ilerledikçe burada cümlelerle anlatılan bir rapor oluşur.", color = Muted)
                lines.forEach { Text(rich(it), color = C.Ink.copy(alpha = 0.9f), fontSize = 16.sp, lineHeight = 24.sp, modifier = Modifier.padding(vertical = 3.dp)) }
            }
            // sarmallar
            if (r.spirals.isNotEmpty()) {
                Section("Sarmallar")
                Card(pad = 6.dp) {
                    r.spirals.sortedByDescending { it.ms }.take(5).forEach { sp ->
                        Column(Modifier.fillMaxWidth().padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${Fmt.time(sp.start)}", fontWeight = FontWeight.SemiBold, modifier = Modifier.width(56.dp))
                                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                                    sp.chain.take(8).forEachIndexed { i, p -> if (i > 0) Icon(Icons.Rounded.ChevronRight, null, tint = Muted, modifier = Modifier.size(14.dp)); AppIcon(p, 24.dp) }
                                }
                                Text(Fmt.dur(sp.ms), color = C.Warm, fontWeight = FontWeight.SemiBold)
                            }
                            Text(sp.chain.take(5).joinToString(" → ") { Apps.label(ctx, it) }, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 56.dp, top = 2.dp))
                        }
                    }
                }
            }
            // tetikleyiciler
            Section("Tetikleyiciler")
            if (!notifAccess(ctx)) Card(onClick = { Perms.notifListener(ctx) }, accent = C.Amber) {
                Text("Bildirim erişimi gerekli", fontWeight = FontWeight.SemiBold)
                Text("Hangi bildirimin kaç açılışa yol açtığını görmek için bildirim erişimini ver. Dokun →", color = Muted, fontSize = 13.sp)
            } else if (r.triggers.isEmpty()) Card { Text("Bugün hiçbir açılış bir bildirimle başlamadı. 👏", color = Muted) }
            else Card(pad = 6.dp) {
                Text("${r.launches} açılışın ${r.triggered}'i bildirimle başladı", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(10.dp))
                r.triggers.entries.sortedByDescending { it.value }.take(6).forEach { (p, n) ->
                    val launches = r.apps.firstOrNull { it.pkg == p }?.launches ?: n
                    var muted by remember(p) { mutableStateOf(Mute.isMuted(p)) }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(p, 34.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text("${Apps.label(ctx, p)} bildirimleri", fontWeight = FontWeight.Medium)
                            Text("$launches açılışın $n'i bildirimle başladı", color = Muted, fontSize = 12.sp)
                        }
                        FilledTonalButton(onClick = { if (muted) Mute.unmute(p) else Mute.mute(p, Mute.untilTonight()); muted = !muted }, contentPadding = PaddingValues(horizontal = 14.dp)) {
                            Text(if (muted) "Susturuldu" else "Sustur", fontSize = 13.sp)
                        }
                    }
                }
                Text("Sustur: o uygulamanın bildirimleri gün sonuna kadar sessizce kaldırılır.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(10.dp))
            }
            // niyetler
            if (r.intents.isNotEmpty()) {
                Section("Niyetlerin")
                Card {
                    val tot = r.intents.values.sum().coerceAtLeast(1)
                    Narrative.INTENTS.forEach { (k, t) ->
                        val n = r.intents[k] ?: 0
                        if (n > 0) Column(Modifier.padding(vertical = 5.dp)) {
                            Row { Text(t, Modifier.weight(1f), fontSize = 14.sp); Text("$n kez", fontWeight = FontWeight.SemiBold) }
                            Bar(n.toFloat() / tot, if (k == "bored" || k == "habit") C.Amber else C.Teal, Modifier.fillMaxWidth().padding(top = 4.dp))
                        }
                    }
                }
            }
            // gece kullanımı / uyku etkisi
            Section("Gece kullanımı")
            Card(accent = C.Indigo) {
                val nights = sleep
                val last = nights?.lastOrNull { it.day == day - 1 } ?: nights?.lastOrNull()
                if (last?.lastUse != null) {
                    Text("Son kullanım ${Fmt.time(last.lastUse)}" + if (last.lateMin > 0) " · uyku vaktinden ${Fmt.dur(last.lateMin * 60_000L)} sonra" else " · uyku vaktinden önce ✓", fontWeight = FontWeight.SemiBold)
                } else Text("Gece verisi birikiyor.", color = Muted)
                Text("Gece 00–06 kullanımı: ${Fmt.dur(r.nightMs)}", color = Muted, fontSize = 13.sp)
                if (nights != null && nights.isNotEmpty()) {
                    Text("Son ${nights.size} gecede ${nights.count { it.lateMin > 0 }} kez uyku vaktini aştın.", color = Muted, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    Columns(nights.map { it.lateMin.toLong() * 60_000L }, nights.map { Fmt.dow(it.day, true).take(2) }, C.Indigo, 70.dp)
                }
                moodFx?.let { (late, ok) ->
                    Text("İz'e göre geç yattığın gecelerin ertesinde ruh hâlin ortalama ${"%.1f".format(late)}, zamanında yattığında ${"%.1f".format(ok)}.", fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                } ?: run { if (Eco.installed(ctx, Eco.IZ)) Text("İz ruh hâli kayıtları biriktikçe uyku etkisi burada karşılaştırılır.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
            }
            kadraj?.let { (fun_, lesson) ->
                if (fun_ + lesson > 0) {
                    Section("Kadraj izleme")
                    Card {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Tile(Fmt.dur(lesson * 60_000L), "ders", Icons.Rounded.School, C.Lime, Modifier.weight(1f))
                            Tile(Fmt.dur(fun_ * 60_000L), "eğlence", Icons.Rounded.Movie, C.Pink, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        item {
            // trend
            Section("Trend")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip("Haftalık", period == 0) { period = 0 }; Chip("Aylık", period == 1) { period = 1 } }
            val cur = if (period == 0) Trend.week() else Trend.month()
            val prev = if (period == 0) Trend.week(1) else Trend.month(YearMonth.now().minusMonths(1))
            val a = Trend.summary(cur); val b = Trend.summary(prev)
            Spacer(Modifier.height(10.dp))
            Card {
                Row {
                    Column(Modifier.weight(1f)) { Text("Ortalama", color = Muted, fontSize = 12.sp); Big(Fmt.dur(a.avg), 24) }
                    if (b.days > 0) { val p = Fmt.pct(a.avg, b.avg); Text((if (p > 0) "▲ %$p" else "▼ %${-p}") + "\n" + if (period == 0) "geçen haftaya" else "geçen aya", color = if (p > 0) C.Warm else C.Lime, fontSize = 13.sp, textAlign = TextAlign.End) }
                }
                val days = if (period == 0) (LocalDate.now().with(java.time.DayOfWeek.MONDAY).toEpochDay()..LocalDate.now().with(java.time.DayOfWeek.MONDAY).toEpochDay() + 6).toList()
                    else (YearMonth.now().atDay(1).toEpochDay()..YearMonth.now().atEndOfMonth().toEpochDay()).toList()
                Spacer(Modifier.height(10.dp))
                Columns(days.map { Store.report(it)?.screenMs ?: 0 }, days.mapIndexed { i, x -> if (period == 0) Fmt.dow(x, true).take(1) else if (i % 5 == 0) "${i + 1}" else "" }, C.Teal, 110.dp, goal = Goal.ms(), highlight = days.indexOf(today()))
                Spacer(Modifier.height(10.dp))
                a.best?.let { Text("En iyi gün: ${Fmt.dayLabel(it.day)} · ${Fmt.dur(it.screenMs)}", fontSize = 13.sp, color = C.Lime) }
                a.worst?.let { Text("En yoğun gün: ${Fmt.dayLabel(it.day)} · ${Fmt.dur(it.screenMs)}", fontSize = 13.sp, color = C.Warm) }
                if (a.avgScore >= 0) Text("Ortalama odak puanı ${a.avgScore} · günde ${a.unlocksAvg} kilit açma", fontSize = 13.sp, color = Muted)
            }
            // kazanılan zaman
            val gained = Trend.gainedMonth()
            Section("Kazanılan zaman")
            Card(accent = C.Lime) {
                if (Trend.baseline() <= 0) Text("Birkaç gün veri birikince, eski alışkanlığına göre ne kadar zaman kazandığın burada görünür.", color = Muted)
                else {
                    Text("Bu ay", color = Muted, fontSize = 12.sp)
                    Big(Fmt.dur(gained), 30, C.Lime)
                    Text("${Trend.equivalent(gained)}".ifBlank { "Henüz küçük ama başladın." }, fontWeight = FontWeight.SemiBold)
                    Text("Ölçüt: başlangıçtaki günlük ortalaman ${Fmt.dur(Trend.baseline())}", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
            // yılın en çokları
            val top = Trend.topOfYear()
            if (top.isNotEmpty()) {
                Section("${LocalDate.now().year} yılının en çok kullanılanları")
                Card(pad = 6.dp) { top.forEachIndexed { i, (p, ms) -> Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", color = Muted, modifier = Modifier.width(22.dp)); AppIcon(p, 28.dp); Text("  " + Apps.label(ctx, p), Modifier.weight(1f)); Text(Fmt.dur(ms), fontWeight = FontWeight.SemiBold) } } }
            }
            Section("Aylık rapor")
            Card(onClick = { pdf.launch("Seyir ${YearMonth.now().month.getDisplayName(TextStyle.FULL, TR)} ${YearMonth.now().year}.pdf") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PictureAsPdf, null, tint = C.Teal)
                    Column(Modifier.padding(start = 12.dp)) { Text("Aylık rapor PDF'i", fontWeight = FontWeight.SemiBold); Text("Grafikli, yorumlu aylık özet", color = Muted, fontSize = 13.sp) }
                }
            }
            Section("Geçmiş analizler")
        }
        items(d.reports.filter { it.screenMs > 0 && it.day != day }.sortedByDescending { it.day }.take(30), key = { it.day }) { x ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), onClick = { day = x.day }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Fmt.dayLabel(x.day), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (x.score >= 0) Text("${x.score}  ", color = scoreColor(x.score), fontWeight = FontWeight.Bold)
                    Text(Fmt.dur(x.screenMs), color = if (x.goalMin > 0 && x.screenMs > x.goalMin * 60_000L) C.Warm else C.Teal)
                }
            }
        }
    }
}

fun scoreColor(v: Int) = when { v >= 70 -> C.Lime; v >= 45 -> C.Teal; v >= 0 -> C.Warm; else -> C.Muted }

@Composable
fun ScoreBadge(v: Int, size: Int = 52) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(scoreColor(v).copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Text(if (v >= 0) "$v" else "–", fontFamily = InterDisplay, fontWeight = FontWeight.Bold, fontSize = (size * 0.4).sp, color = scoreColor(v))
    }
}

// ============================ Rozetler ve meydan okumalar ============================
@Composable
fun BadgesScreen() {
    val ctx = LocalContext.current
    val d = Store.data
    var tick by remember { mutableIntStateOf(0) }
    val streak = Insight.streak(d.reports, Goal.current())
    val badges = Insight.badges(d)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 30.dp)) {
        Text("Rozetler", fontFamily = InterDisplay, fontWeight = FontWeight.Bold, fontSize = 28.sp, modifier = Modifier.padding(top = 14.dp))
        Text("Küçük zaferler, sürdürülebilir değişim.", color = Muted)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("🔥 $streak", "gün hedefte", Icons.Rounded.EmojiEvents, C.Amber, Modifier.weight(1f))
            Tile("${badges.count { it.got }}/${badges.size}", "rozet", Icons.Rounded.MilitaryTech, C.Lime, Modifier.weight(1f))
            Tile("${Challenges.completed()}", "meydan okuma", Icons.Rounded.Flag, C.Teal, Modifier.weight(1f))
        }
        Section("Meydan okumalar")
        key(tick) {
            val running = Challenges.running()
            running.forEach { run ->
                val def = Challenges.def(run.id) ?: return@forEach
                val (n, alive) = Challenges.progress(ctx, run)
                Card(Modifier.fillMaxWidth().padding(bottom = 8.dp), accent = if (alive) C.Teal else C.Red) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(def.icon, fontSize = 28.sp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(def.title, fontWeight = FontWeight.SemiBold)
                            Text("$n / ${def.days} gün" + if (!alive) " · bozuldu" else "", color = Muted, fontSize = 13.sp)
                        }
                        TextButton(onClick = { Challenges.abandon(run.id); tick++ }) { Text("Bırak", color = Muted) }
                    }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(def.days) { i -> Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(when { i < n -> C.Lime; i == n && run.start + i == today() -> C.Teal.copy(alpha = 0.5f); else -> C.Surface2 })) }
                    }
                }
            }
            Challenges.ALL.filter { c -> running.none { it.id == c.id } }.forEach { c ->
                val done = d.challenges.count { it.id == c.id && it.result == 1 }
                Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.icon, fontSize = 26.sp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(c.title, fontWeight = FontWeight.SemiBold)
                            Text(c.desc + if (done > 0) " · $done kez başardın" else "", color = Muted, fontSize = 13.sp)
                        }
                        FilledTonalButton(onClick = { Challenges.start(c.id); tick++ }) { Text("Başla") }
                    }
                }
            }
        }
        Section("Rozetler")
        Card(pad = 8.dp) {
            badges.chunked(2).forEach { row ->
                Row { row.forEach { b ->
                    Row(Modifier.weight(1f).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(44.dp).clip(CircleShape).background(if (b.got) C.Lime.copy(alpha = 0.14f) else C.Surface2), contentAlignment = Alignment.Center) {
                            Text(b.icon, fontSize = 22.sp, color = if (b.got) Color.Unspecified else Color.Gray.copy(alpha = 0.3f))
                        }
                        Column(Modifier.padding(start = 8.dp)) { Text(b.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = if (b.got) C.Ink else Muted); Text(b.desc, color = Muted, fontSize = 11.sp, maxLines = 2) }
                    }
                }; if (row.size == 1) Spacer(Modifier.weight(1f)) }
            }
        }
        Section("Seriler")
        Card {
            val days = (today() - 27..today()).toList()
            val g = Goal.current()
            Text("Son 4 hafta · yeşil = hedefte", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            days.chunked(7).forEach { w ->
                Row(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    w.forEach { x -> val r = Store.report(x)
                        Box(Modifier.weight(1f).height(22.dp).clip(RoundedCornerShape(6.dp)).background(when {
                            r == null || r.screenMs == 0L -> C.Surface2; g > 0 && r.screenMs <= (if (r.goalMin > 0) r.goalMin else g) * 60_000L -> C.Lime.copy(alpha = 0.75f); else -> C.Warm.copy(alpha = 0.55f) }),
                            contentAlignment = Alignment.Center) { Text("${LocalDate.ofEpochDay(x).dayOfMonth}", fontSize = 10.sp, color = C.Bg) }
                    }
                }
            }
        }
    }
}

// ============================ Kontrol 2.0 bölümleri ============================
@Composable
fun ProfilesSection() {
    val ctx = LocalContext.current
    val s = Store.s
    var edit by remember { mutableStateOf<Profile?>(null) }
    var add by remember { mutableStateOf(false) }
    val active = Profiles.active(ctx)
    Section("Profiller", "Ekle") { add = true }
    if (s.profiles.isEmpty()) Card(onClick = { add = true }) {
        Text("Bağlama duyarlı profiller saat, gün ve Wi-Fi ağına göre kendiliğinden devreye girer. Örneğin kampüs Wi-Fi'ı = ders modu.", color = Muted, fontSize = 14.sp)
        Text("Profil ekle →", color = C.Teal, modifier = Modifier.padding(top = 8.dp))
    }
    s.profiles.forEach { p ->
        val on = active?.id == p.id
        Card(Modifier.fillMaxWidth().padding(bottom = 8.dp), accent = if (on) C.Teal else null, onClick = { edit = p }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.emoji, fontSize = 26.sp)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, fontWeight = FontWeight.SemiBold)
                        if (on) Text("  şu an etkin", color = C.Lime, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(Profiles.summary(p), color = Muted, fontSize = 13.sp)
                    Text(Profiles.rules(p), color = C.Ink.copy(alpha = 0.75f), fontSize = 13.sp)
                }
                Switch(p.enabled, { v -> Store.settings { st -> st.copy(profiles = st.profiles.map { if (it.id == p.id) it.copy(enabled = v) else it }) } },
                    colors = SwitchDefaults.colors(checkedTrackColor = C.Teal, checkedThumbColor = Color.White))
            }
        }
    }
    if (add) AlertDialog(onDismissRequest = { add = false }, title = { Text("Profil ekle") },
        text = { Column { Profiles.TEMPLATES.forEach { t -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { add = false; edit = t.copy(id = now()) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(t.emoji, fontSize = 22.sp); Column(Modifier.padding(start = 12.dp)) { Text(t.name, fontWeight = FontWeight.Medium); Text(Profiles.summary(t) + " · " + Profiles.rules(t), color = Muted, fontSize = 12.sp) } } }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { add = false; edit = Profile(now(), "Yeni profil", "⭐") }.padding(10.dp)) { Text("➕  Boş profil", fontWeight = FontWeight.Medium) }
        } }, confirmButton = { TextButton(onClick = { add = false }) { Text("Kapat") } })
    edit?.let { p -> ProfileEditor(p) { edit = null } }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileEditor(p0: Profile, dismiss: () -> Unit) {
    val ctx = LocalContext.current
    var p by remember { mutableStateOf(p0) }
    var time by remember { mutableStateOf<String?>(null) }
    var pick by remember { mutableStateOf(false) }
    val exists = Store.s.profiles.any { it.id == p0.id }
    val loc = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) p = p.copy(ssid = Profiles.ssid(ctx).ifBlank { p.ssid }) }
    ModalBottomSheet(onDismissRequest = dismiss, containerColor = C.Surface, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(p.emoji, { p = p.copy(emoji = it.take(2)) }, Modifier.width(70.dp), singleLine = true)
                OutlinedTextField(p.name, { p = p.copy(name = it.take(30)) }, Modifier.weight(1f).padding(start = 8.dp), singleLine = true, label = { Text("Ad") })
            }
            Section("Günler")
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { (1..7).forEach { i -> Chip(Fmt.dowShort(i).take(2), i in p.days) { p = p.copy(days = if (i in p.days) p.days - i else (p.days + i).sorted()) } } }
            Section("Saat")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { time = "from" }, Modifier.weight(1f)) { Text("Başlangıç ${Fmt.hm(p.from)}") }
                OutlinedButton(onClick = { time = "to" }, Modifier.weight(1f)) { Text("Bitiş ${Fmt.hm(p.to)}") }
            }
            TextButton(onClick = { p = p.copy(from = 0, to = 24 * 60 - 1) }) { Text("Tüm gün") }
            Section("Wi-Fi ağı (isteğe bağlı)")
            OutlinedTextField(p.ssid, { p = p.copy(ssid = it) }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("ör. kampus-wifi · boş = her ağ") })
            TextButton(onClick = {
                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) { val sid = Profiles.ssid(ctx); if (sid.isNotBlank()) p = p.copy(ssid = sid) else android.widget.Toast.makeText(ctx, "Wi-Fi'ya bağlı değilsin ya da konum kapalı", android.widget.Toast.LENGTH_SHORT).show() }
                else loc.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            }) { Text("Bağlı olduğum ağı kullan") }
            Text("Android, Wi-Fi adını okumak için konum izni ister; konum hiçbir yere gönderilmez.", color = Muted, fontSize = 12.sp)
            Section("Kapatılacak kategoriler")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Apps.CATS.forEach { c -> Chip(c, c in p.blockCats) { p = p.copy(blockCats = if (c in p.blockCats) p.blockCats - c else p.blockCats + c) } }
            }
            Section("Ayrıca kapatılacak uygulamalar", "Seç") { pick = true }
            if (p.blockPkgs.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { p.blockPkgs.take(10).forEach { AppIcon(it, 30.dp) } }
            Spacer(Modifier.height(8.dp))
            Card(pad = 0.dp) {
                Toggle(Icons.Rounded.Contrast, "Gri ekran", if (Gray.granted(ctx)) "Profil süresince ekran siyah-beyaz" else "Bir kez ADB izni gerekir (Kontrol › Gri ekran)", p.gray, C.Indigo) { p = p.copy(gray = it) }
            }
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (exists) OutlinedButton(onClick = { Store.settings { s -> s.copy(profiles = s.profiles.filter { it.id != p.id }) }; dismiss() }) { Text("Sil", color = C.Red) }
                Button(onClick = {
                    Store.settings { s -> s.copy(profiles = if (exists) s.profiles.map { if (it.id == p.id) p else it } else s.profiles + p) }
                    if (p.gray || p0.gray) Gray.sync(ctx); dismiss()
                }, Modifier.weight(1f).height(50.dp), enabled = p.days.isNotEmpty() && p.name.isNotBlank()) { Text("Kaydet", fontWeight = FontWeight.Bold) }
            }
        }
    }
    time?.let { k -> TimeDialog(if (k == "from") p.from else p.to, { time = null }) { v -> p = if (k == "from") p.copy(from = v) else p.copy(to = v) } }
    if (pick) AppPicker(Pick.FOCUS, p.blockPkgs.toSet(), onDismiss = { pick = false }) { set -> p = p.copy(blockPkgs = set.toList()); pick = false }
}

@Composable
fun CategoryLimitsSection() {
    val ctx = LocalContext.current
    val s = Store.s
    var edit by remember { mutableStateOf<String?>(null) }
    var add by remember { mutableStateOf(false) }
    Section("Kategori limitleri", "Ekle") { add = true }
    val use = remember(Store.report(today())?.updated) { Store.report(today())?.apps.orEmpty().groupBy { Apps.cat(ctx, it.pkg) }.mapValues { e -> e.value.sumOf { it.ms } } }
    if (s.catLimits.isEmpty()) Card(onClick = { add = true }) { Text("Tek tek uygulama yerine grup limiti: \"Sosyal toplam 1 sa\". Çubuk %80'de sarıya döner.", color = Muted, fontSize = 14.sp) }
    else Card(pad = 6.dp) {
        s.catLimits.entries.sortedBy { Apps.CATS.indexOf(it.key) }.forEach { (cat, min) ->
            val u = use[cat] ?: 0; val lim = min * 60_000L + Store.extraUsed("cat:$cat") * 5 * 60_000L
            val p = u.toFloat() / lim
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { edit = cat }.padding(10.dp)) {
                Row { Text(cat, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f)); Text("${Fmt.dur(u)} / ${Fmt.dur(lim)}", color = Muted, fontSize = 13.sp) }
                Bar(p, when { p >= 1f -> C.Red; p >= 0.8f -> C.Amber; else -> C.Lime }, Modifier.fillMaxWidth().padding(top = 6.dp))
            }
        }
    }
    if (add) AlertDialog(onDismissRequest = { add = false }, title = { Text("Kategori seç") }, text = {
        Column { Apps.CATS.filter { it !in s.catLimits }.forEach { c -> Text(c, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { add = false; edit = c }.padding(12.dp)) } }
    }, confirmButton = { TextButton(onClick = { add = false }) { Text("Kapat") } })
    edit?.let { cat -> LimitDialog(s.catLimits[cat] ?: 0, { edit = null }) { v -> Store.settings { it.copy(catLimits = if (v > 0) it.catLimits + (cat to v) else it.catLimits - cat) }; Analyzer.todayUse(ctx, true) } }
}

@Composable
fun TaperSection() {
    val s = Store.s
    Section("Kademeli azaltma")
    Card(accent = if (s.taperOn) C.Lime else null, pad = 0.dp) {
        Toggle(Icons.Rounded.TrendingDown, "Kademeli azaltma", if (s.taperOn) "Hedef her hafta %${s.taperPct} düşer · ${Fmt.dur(Goal.current() * 60_000L)} → ${Fmt.dur(Goal.nextWeek() * 60_000L)}" else "Günlük hedefi her hafta biraz düşür", s.taperOn, C.Lime) { v ->
            Store.settings { it.copy(taperOn = v, taperStart = if (v) now() else 0, taperBase = if (it.goalMin > 0) it.goalMin else 180) }
        }
        if (s.taperOn) Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 12.dp)) {
            Text("Haftalık düşüş", color = Muted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(5, 10, 15, 20).forEach { v -> Chip("%$v", s.taperPct == v, C.Lime) { Store.settings { it.copy(taperPct = v) } } } }
            Text("Alt sınır", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(45, 60, 90, 120).forEach { v -> Chip(Fmt.dur(v * 60_000L), s.taperFloor == v, C.Lime) { Store.settings { it.copy(taperFloor = v) } } } }
        }
    }
}

@Composable
fun GraySection() {
    val ctx = LocalContext.current
    val granted = remember(Ui.perms) { Gray.granted(ctx) }
    val clip = LocalClipboardManager.current
    var on by remember { mutableStateOf(Gray.isOn(ctx)) }
    Section("Gri ekran")
    Card(accent = if (on) C.Indigo else null) {
        Text("Belirli saatlerde ekranı siyah-beyaz yapmak renklerin çekiciliğini azaltır. Profillerde \"Gri ekran\"ı açınca o saatlerde kendiliğinden devreye girer.", color = Muted, fontSize = 14.sp)
        if (!granted) {
            Text("Bir kez bilgisayardan ADB ile izin ver:", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
            Text(Gray.ADB, fontSize = 12.sp, color = C.Sky, modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(10.dp)).background(C.Surface2).clickable { clip.setText(AnnotatedString(Gray.ADB)); android.widget.Toast.makeText(ctx, "Komut kopyalandı", android.widget.Toast.LENGTH_SHORT).show() }.padding(10.dp))
        } else Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Şimdi gri ekran", Modifier.weight(1f))
            Switch(on, { v -> if (Gray.set(ctx, v)) { on = v; Store.update { it.copy(grayByUs = v) } } }, colors = SwitchDefaults.colors(checkedTrackColor = C.Indigo, checkedThumbColor = Color.White))
        }
    }
}

@Composable
fun FriendSection() {
    var show by remember { mutableStateOf<String?>(null) }
    var off by remember { mutableStateOf(false) }
    Section("Arkadaş kilidi")
    Card(accent = if (Friend.on) C.Red else null) {
        Text(if (Friend.on) "Açık: ek süre ve katı modu kapatmak için arkadaşının kodu gerekir." else "Katı mod PIN'ini bir arkadaşına ver; ek süre için onun kodu gerekir. Kod telefonda yalnızca şifreli özet olarak saklanır.", color = Muted, fontSize = 14.sp)
        Row(Modifier.padding(top = 10.dp)) {
            if (!Friend.on) Button(onClick = { val pin = Friend.newPin(); Friend.set(pin); show = pin }) { Text("Kod oluştur") }
            else OutlinedButton(onClick = { off = true }) { Text("Kilidi kaldır") }
        }
    }
    show?.let { pin -> AlertDialog(onDismissRequest = { show = null }, title = { Text("Arkadaşının kodu") },
        text = { Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Big(pin.chunked(3).joinToString(" "), 40, C.Lime)
            Text("Bu kodu şimdi arkadaşına gönder ya da yazdır. Bu pencere kapanınca kod bir daha gösterilmez. Katı mod da açıldı.", color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
        } }, confirmButton = { TextButton(onClick = { show = null }) { Text("Arkadaşıma verdim") } }) }
    if (off) {
        var code by remember { mutableStateOf("") }; var err by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { off = false }, title = { Text("Arkadaş kilidini kaldır") },
            text = { OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6); err = false }, isError = err, singleLine = true, label = { Text("Arkadaşının kodu") }) },
            confirmButton = { TextButton(onClick = { if (Friend.clear(code)) off = false else err = true }) { Text("Kaldır") } },
            dismissButton = { TextButton(onClick = { off = false }) { Text("Vazgeç") } })
    }
}

// ============================ Aylık rapor PDF'i ============================
object MonthlyPdf {
    fun write(ctx: Context, ym: YearMonth, uri: Uri): Boolean = runCatching {
        val list = Trend.month(ym)
        val sum = Trend.summary(list)
        val prev = Trend.summary(Trend.month(ym.minusMonths(1)))
        val doc = PdfDocument()
        val W = 595; val H = 842; val M = 44f
        val page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, 1).create())
        val c = page.canvas
        val bg = Paint().apply { color = 0xFF05111B.toInt() }
        c.drawRect(0f, 0f, W.toFloat(), 150f, bg)
        fun p(size: Float, col: Long, bold: Boolean = false) = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = col.toInt(); isFakeBoldText = bold }
        c.drawText("SEYİR · AYLIK RAPOR", M, 52f, p(11f, 0xFF38BDF8, true))
        c.drawText("${ym.month.getDisplayName(TextStyle.FULL, TR).replaceFirstChar { it.titlecase(TR) }} ${ym.year}", M, 90f, p(30f, 0xFFE5F5FF, true))
        c.drawText("${sum.days} gün kayıt · günlük ortalama ${Fmt.dur(sum.avg)} · toplam ${Fmt.dur(sum.total)}", M, 120f, p(12f, 0xFF7F9DB5))
        // kutular
        val boxes = listOf("Ortalama" to Fmt.dur(sum.avg), "Odak puanı" to (if (sum.avgScore >= 0) "${sum.avgScore}" else "–"), "Kilit açma/gün" to "${sum.unlocksAvg}", "Kazanılan" to Fmt.dur(Trend.baseline().let { b -> if (b <= 0) 0 else list.sumOf { (b - it.screenMs).coerceAtLeast(0) } }))
        val bw = (W - 2 * M - 3 * 10) / 4
        boxes.forEachIndexed { i, (k, v) ->
            val x = M + i * (bw + 10); val y = 172f
            c.drawRoundRect(x, y, x + bw, y + 64f, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEEF6FC.toInt() })
            c.drawText(k, x + 10, y + 22, p(9.5f, 0xFF5A7890)); c.drawText(v, x + 10, y + 48, p(17f, 0xFF05111B, true))
        }
        // günlük sütun grafik
        val gy = 270f; val gh = 170f
        c.drawText("Günlük ekran süresi", M, gy, p(12f, 0xFF05111B, true))
        val days = (ym.atDay(1).toEpochDay()..ym.atEndOfMonth().toEpochDay()).toList()
        val vals = days.map { Store.report(it)?.screenMs ?: 0 }
        val goal = Goal.ms()
        val max = maxOf(vals.maxOrNull() ?: 1, goal, 1).toFloat()
        val cw = (W - 2 * M) / days.size
        vals.forEachIndexed { i, v ->
            val h = v / max * gh; val x = M + i * cw
            c.drawRoundRect(x + 1.5f, gy + 14 + gh - h, x + cw - 1.5f, gy + 14 + gh, 3f, 3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (if (goal > 0 && v > goal) 0xFFFB923C else 0xFF38BDF8).toInt() })
            if (i % 5 == 0) c.drawText("${i + 1}", x + 2, gy + gh + 28, p(8f, 0xFF7F9DB5))
        }
        if (goal > 0) { val y = gy + 14 + gh - goal / max * gh; c.drawLine(M, y, W - M, y, Paint().apply { color = 0xFFA3E635.toInt(); strokeWidth = 1.2f; pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f, 4f), 0f) }) }
        // yorum
        var y = gy + gh + 60
        c.drawText("Yorum", M, y, p(12f, 0xFF05111B, true)); y += 8
        val lines = mutableListOf<String>()
        if (prev.days > 0) { val pc = Fmt.pct(sum.avg, prev.avg); lines += if (pc < 0) "Günlük ortalaman geçen aya göre %${-pc} azaldı — güzel bir ilerleme." else if (pc > 0) "Günlük ortalaman geçen aya göre %$pc arttı; kategori limitleri ve profiller yardımcı olabilir." else "Geçen ayla aynı düzeydesin." }
        sum.best?.let { lines += "En iyi günün ${Fmt.day(it.day)} (${Fmt.dur(it.screenMs)}), en yoğun günün ${sum.worst?.let { w -> "${Fmt.day(w.day)} (${Fmt.dur(w.screenMs)})" }}." }
        val spirals = list.sumOf { it.spirals.size }; if (spirals > 0) lines += "Bu ay $spirals sarmal yaşandı, toplam ${Fmt.dur(list.sumOf { it.spiralMs })}."
        val trig = list.sumOf { it.triggered }; val launches = list.sumOf { it.launches }; if (launches > 0) lines += "Açılışların %${trig * 100 / launches}'i bir bildirimle başladı."
        val night = list.sumOf { it.nightMs }; if (night > 0) lines += "Gece 00–06 arası toplam ${Fmt.dur(night)} ekrandaydın."
        val bored = list.sumOf { it.intents["bored"] ?: 0 }; if (bored > 0) lines += "Sıkıldığın için $bored kez uygulama açtın."
        val tp = p(11.5f, 0xFF1C3850)
        lines.forEach { l ->
            val lay = android.text.StaticLayout.Builder.obtain("• $l", 0, l.length + 2, tp, (W - 2 * M).toInt()).setLineSpacing(2f, 1f).build()
            c.save(); c.translate(M, y + 8); lay.draw(c); c.restore(); y += lay.height + 8
        }
        // en çok kullanılanlar
        y += 14
        c.drawText("En çok kullanılanlar", M, y, p(12f, 0xFF05111B, true)); y += 18
        list.flatMap { it.apps }.groupBy { it.pkg }.mapValues { e -> e.value.sumOf { it.ms } }.entries.sortedByDescending { it.value }.take(8).forEach { (pk, ms) ->
            c.drawText(Apps.label(ctx, pk), M, y, p(11f, 0xFF05111B)); c.drawText(Fmt.dur(ms), W - M - 80, y, p(11f, 0xFF05111B, true)); y += 17
        }
        c.drawText("Seyir · tüm veriler cihazda hesaplandı", M, H - 28f, p(8.5f, 0xFF7F9DB5))
        doc.finishPage(page)
        ctx.contentResolver.openOutputStream(uri)?.use { doc.writeTo(it) }
        doc.close()
        true
    }.getOrDefault(false)
}

@Composable
fun StandbySection() {
    val ctx = LocalContext.current
    val s = Store.s
    Section("Bekleme ekranı ve adımlar")
    Card(accent = if (s.standby != Standby.OFF) C.Teal else null, pad = 0.dp) {
        SettingRow(Icons.Rounded.Nightlight, "Kilit ekranında bekleme ekranı", "Ekran kapanınca yatay pano: saat, pil, ekran süresi grafiği, adımlar")
        Row(Modifier.padding(horizontal = 14.dp).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(Standby.OFF, Standby.CHARGING, Standby.ALWAYS).forEach { m -> Chip(Standby.label(m), s.standby == m) { Store.settings { it.copy(standby = m) } } }
        }
        if (s.standby == Standby.ALWAYS) Text("Şarjda değilken pano ekranın normal kapanma süresi kadar görünür.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp).padding(bottom = 10.dp))
        if (s.standby != Standby.OFF && !android.provider.Settings.canDrawOverlays(ctx))
            SettingRow(Icons.Rounded.Warning, "Üstte gösterme izni gerekli", "Pano ekran kapanınca açılabilsin diye — dokun", C.Amber) {
                ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
            }
        SettingRow(Icons.Rounded.Preview, "Şimdi önizle", null) { ctx.startActivity(Intent(ctx, StandbyActivity::class.java)) }
        if (android.os.Build.MANUFACTURER.equals("Xiaomi", true) || android.os.Build.MANUFACTURER.equals("Redmi", true) || android.os.Build.MANUFACTURER.equals("POCO", true))
            SettingRow(Icons.Rounded.RestartAlt, "Xiaomi: Otomatik başlatmayı aç", "Kapalıysa güncellemeden ya da yeniden başlatmadan sonra Seyir çalışmaz, pano açılmaz — dokun", C.Amber) {
                val autostart = Intent().setComponent(android.content.ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
                runCatching { ctx.startActivity(autostart) }.onFailure {
                    ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                }
            }
    }
    Card(pad = 0.dp, modifier = Modifier.padding(top = 10.dp)) {
        if (!Steps.available(ctx)) SettingRow(Icons.Rounded.DirectionsWalk, "Adım sayar", "Bu telefonda adım sensörü yok")
        else if (!Steps.permitted(ctx)) SettingRow(Icons.Rounded.DirectionsWalk, "Adım sayar", "Fiziksel etkinlik izni gerekli — dokun", C.Amber) {
            ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        } else {
            SettingRow(Icons.Rounded.DirectionsWalk, "Bugün ${"%,d".format(java.util.Locale("tr"), Steps.today)} adım", "Hedef ${"%,d".format(java.util.Locale("tr"), s.stepGoal)} · son 7 gün aşağıda", C.Lime)
            val st = remember(Steps.today, s.stepGoal) { Steps.streak(ctx) }; val best = remember(Steps.today, s.stepGoal) { Steps.best(ctx) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(Triple("🔥 $st", "güncel seri", C.Lime), Triple("🏆 $best", "en uzun seri", C.Amber),
                    Triple(if (Steps.reachedToday(ctx)) "✓" else "%${(Steps.today * 100 / s.stepGoal.coerceAtLeast(1)).coerceAtMost(100)}", "bugünkü hedef", C.Teal)).forEach { (v, l, c) ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(c.copy(alpha = 0.1f)).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(v, color = c, fontWeight = FontWeight.Bold, fontSize = 18.sp); Text(l, color = Muted, fontSize = 11.sp)
                    }
                }
            }
            Text("Seri: adım hedefine her gün ulaştığın art arda günler. Hedefe ulaşınca bildirim gelir.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
            Columns(Steps.week(ctx).map { it.toLong() }, (today() - 6..today()).map { Fmt.dow(it, true).take(2) }, C.Lime, 70.dp, goal = s.stepGoal.toLong())
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(5000, 8000, 10000, 12000).forEach { v -> Chip("%,d".format(java.util.Locale("tr"), v), s.stepGoal == v, C.Lime) { Store.settings { it.copy(stepGoal = v) } } }
            }
            Toggle(Icons.Rounded.Notifications, "Adımları bildirimde göster", "Sürekli bildirimde 👣 adım ve 🔥 seri", s.stepsInNotif, C.Lime) { v -> Store.settings { it.copy(stepsInNotif = v) } }
        }
    }
}
