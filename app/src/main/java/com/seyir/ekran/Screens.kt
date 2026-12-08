package com.seyir.ekran

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

enum class Pick(val title: String) { FOCUS("Odak modunda engellenecekler"), BEDTIME("Uyku vaktinde engellenecekler"), PAUSE("Bilinçli duraklama"), LIMIT("Limit koyulacak uygulama") }

// ============================ Kontrol ============================
@Composable
fun ControlScreen() {
    val ctx = LocalContext.current
    val d = Store.data; val s = d.settings
    var pick by remember { mutableStateOf<Pick?>(null) }
    var limitFor by remember { mutableStateOf<String?>(null) }
    var timeFor by remember { mutableStateOf<String?>(null) }
    var stopAsk by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(now()) }
    LaunchedEffect(Store.focusActive) { while (Store.focusActive) { nowMs = now(); delay(1000) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 30.dp)) {
        Text("Kontrol", fontFamily = InterDisplay, fontWeight = FontWeight.Bold, fontSize = 28.sp, modifier = Modifier.padding(top = 14.dp))
        Text("Telefonu sen yönet, o seni değil.", color = Muted)
        PermBanners()
        ProfilesSection()
        CategoryLimitsSection()
        TaperSection()

        // ---------- Odak ----------
        Section("Odak modu")
        val focusApps = d.rules.filter { it.focus }
        Card(accent = C.Indigo) {
            if (Store.focusActive) {
                val left = (d.focusUntil - nowMs).coerceAtLeast(0)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Ring(1f - left.toFloat() / (d.focusPlanned * 60_000L).coerceAtLeast(1), 96.dp, 9.dp, C.Indigo) { Text("%d:%02d".format(left / 60_000, left / 1000 % 60), fontWeight = FontWeight.Bold, fontSize = 18.sp) }
                    Column(Modifier.padding(start = 16.dp)) {
                        Text("Odaktasın 🎯", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("${focusApps.size} uygulama kilitli · ${d.focusBlocked} deneme engellendi", color = Muted, fontSize = 13.sp)
                        Text("Bitiş ${Fmt.time(d.focusUntil)}", color = Muted, fontSize = 13.sp)
                    }
                }
                if (d.focusSource.isNotBlank()) Text(d.focusSource, color = C.Lime, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                OutlinedButton(onClick = { stopAsk = true }, enabled = !s.strict, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(if (s.strict) "Katı mod: bitene kadar sürer" else "Odağı bitir") }
            } else {
                Text("Seçtiğin uygulamaları belirlediğin süre boyunca kilitle.", color = Muted, fontSize = 14.sp)
                Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 25, 50, 90, 120).forEach { m -> Chip("$m dk", false, C.Indigo) { if (focusApps.isEmpty()) pick = Pick.FOCUS else { Store.startFocus(m); MonitorService.refresh(ctx) } } }
                    Chip("Özel", false, C.Indigo) { custom = true }
                }
                val tot = d.focusLogs.sumOf { it.actual }
                if (tot > 0) Text("Toplam odak: ${Fmt.dur(tot * 60_000L)} · ${d.focusLogs.size} oturum", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
            }
            AppStrip(focusApps.map { it.pkg }, "Engellenecek uygulama seç") { pick = Pick.FOCUS }
            val next = d.studyPlan.firstOrNull { it.end > nowMs }
            Toggle(Icons.Rounded.School, "Açık Defter çalışma bloklarında otomatik odak",
                if (next != null) "Sıradaki: ${next.title} · ${java.time.Instant.ofEpochMilli(next.start).atZone(java.time.ZoneId.systemDefault()).let { "%02d.%02d %s".format(it.dayOfMonth, it.monthValue, Fmt.time(next.start)) }}" else "Açık Defter'den plan gelmedi (Açık Defter'i bir kez aç)",
                s.studyFocus, C.Indigo) { v -> Store.settings { it.copy(studyFocus = v) }; if (v && focusApps.isEmpty()) pick = Pick.FOCUS }
        }

        // ---------- Uyku vakti ----------
        Section("Uyku vakti")
        Card(accent = if (s.bedtimeOn) C.Sky else null, pad = 0.dp) {
            Toggle(Icons.Rounded.Bedtime, "Uyku vakti", "${Fmt.hm(s.bedFrom)} – ${Fmt.hm(s.bedTo)}" + if (Store.bedtimeActive()) " · şu an etkin" else "", s.bedtimeOn, C.Sky) { v ->
                Store.settings { it.copy(bedtimeOn = v) }; if (v && d.rules.none { it.bedtime }) pick = Pick.BEDTIME
            }
            Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { timeFor = "from" }, Modifier.weight(1f)) { Text("Başlangıç ${Fmt.hm(s.bedFrom)}") }
                OutlinedButton(onClick = { timeFor = "to" }, Modifier.weight(1f)) { Text("Bitiş ${Fmt.hm(s.bedTo)}") }
            }
            Box(Modifier.padding(horizontal = 14.dp).padding(bottom = 12.dp)) { AppStrip(d.rules.filter { it.bedtime }.map { it.pkg }, "Uyku vaktinde engellenecekleri seç") { pick = Pick.BEDTIME } }
            val ctxG = androidx.compose.ui.platform.LocalContext.current
            Toggle(Icons.Rounded.Contrast, "Uyku vaktine doğru gri ekran",
                if (Gray.granted(ctxG)) "Başlangıçtan 30 dk önce ekran siyah-beyaza geçer, bitişte renk döner" else "Bir kez ADB izni gerekir (Kontrol › Gri ekran)", s.grayBed, C.Indigo) { v ->
                Store.settings { it.copy(grayBed = v) }; Gray.sync(ctxG)
            }
        }

        // ---------- Limitler ----------
        Section("Uygulama limitleri", "Ekle") { pick = Pick.LIMIT }
        val limits = d.rules.filter { it.limitMin > 0 }
        val use = remember(d.reports.lastOrNull()?.updated) { Store.report(today())?.apps?.associate { it.pkg to it.ms } ?: emptyMap() }
        if (limits.isEmpty()) Card(onClick = { pick = Pick.LIMIT }) { Text("Henüz limit yok. Çok vakit geçirdiğin bir uygulamaya günlük süre koy; dolunca Seyir seni durdurur.", color = Muted, fontSize = 14.sp) }
        else Card(pad = 6.dp) {
            limits.forEach { r ->
                val u = use[r.pkg] ?: 0; val lim = r.limitMin * 60_000L + Store.extraUsed(r.pkg) * 5 * 60_000L
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { limitFor = r.pkg }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(r.pkg, 34.dp)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(Apps.label(ctx, r.pkg), fontWeight = FontWeight.Medium)
                        Bar(u.toFloat() / lim, if (u >= lim) C.Red else C.Amber, Modifier.fillMaxWidth().padding(vertical = 4.dp))
                        Text("${Fmt.dur(u)} / ${Fmt.dur(lim)}" + if (Store.extraUsed(r.pkg) > 0) " (+${Store.extraUsed(r.pkg) * 5} dk ek)" else "", color = Muted, fontSize = 12.sp)
                    }
                }
            }
        }

        // ---------- Duraklama ----------
        Section("Bilinçli duraklama", "Seç") { pick = Pick.PAUSE }
        Card {
            Text("Seçtiğin uygulamaları açmadan önce ${s.pauseSec} saniyelik bir nefes ekranı çıkar ve bugün kaç kez açtığını gösterir. Refleksle açmaları azaltır.", color = Muted, fontSize = 14.sp)
            AppStrip(d.rules.filter { it.pause }.map { it.pkg }, "Uygulama seç") { pick = Pick.PAUSE }
        }

        // ---------- Mola ----------
        Section("Mola hatırlatması")
        Card {
            Text("Ekran kesintisiz bu kadar açık kalınca göz molası hatırlatılır.", color = Muted, fontSize = 14.sp)
            Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 20, 30, 45, 60, 90).forEach { m -> Chip(if (m == 0) "Kapalı" else "$m dk", s.breakMin == m) { Store.settings { it.copy(breakMin = m) } } }
            }
        }

        GraySection()
        Section("Kurallar")
        Card(pad = 0.dp) {
            Toggle(Icons.Rounded.Gavel, "Katı mod", if (Friend.on) "Arkadaş kilidi açık: kapatmak için kod gerekir" else "Ek haklar günde ${s.maxExtra} ile sınırlı, odağı erken bitirme kapanır", s.strict, C.Red) { v -> if (!Friend.on) Store.settings { it.copy(strict = v) } }
            SettingRow(Icons.Rounded.MoreTime, "Günlük ek süre hakkı", if (s.strict) "Katı modda bütün uygulamalar için toplam ${s.maxExtra} hak · bugün ${(s.maxExtra - Store.extraTotal()).coerceAtLeast(0)} kaldı" else "Limit dolunca ${s.maxExtra} kez +5 dk", C.Amber) { if (!s.strict) Store.settings { it.copy(maxExtra = (it.maxExtra + 1) % 6) } }
        }
        FriendSection()
    }

    pick?.let { p ->
        if (p == Pick.LIMIT) AppPicker(p, emptySet(), single = true, onDismiss = { pick = null }) { set -> pick = null; set.firstOrNull()?.let { limitFor = it } }
        else {
            val cur = d.rules.filter { when (p) { Pick.FOCUS -> it.focus; Pick.BEDTIME -> it.bedtime; else -> it.pause } }.map { it.pkg }.toSet()
            AppPicker(p, cur, onDismiss = { pick = null }) { set ->
                (cur + set).forEach { pkg ->
                    val r = Store.rule(pkg) ?: AppRule(pkg); val on = pkg in set
                    Store.setRule(when (p) { Pick.FOCUS -> r.copy(focus = on); Pick.BEDTIME -> r.copy(bedtime = on); else -> r.copy(pause = on) })
                }
                pick = null
            }
        }
    }
    limitFor?.let { pkg -> val r = Store.rule(pkg) ?: AppRule(pkg); LimitDialog(r.limitMin, { limitFor = null }) { Store.setRule(r.copy(limitMin = it)); Analyzer.todayUse(ctx, true) } }
    timeFor?.let { k -> TimeDialog(if (k == "from") s.bedFrom else s.bedTo, { timeFor = null }) { v -> Store.settings { if (k == "from") it.copy(bedFrom = v) else it.copy(bedTo = v) } } }
    if (stopAsk) AlertDialog(onDismissRequest = { stopAsk = false }, title = { Text("Odağı bitir?") }, text = { Text("Kalan ${((d.focusUntil - now()) / 60_000 + 1)} dakika iptal edilecek.") },
        confirmButton = { TextButton(onClick = { Store.endFocus(); stopAsk = false; MonitorService.refresh(ctx) }) { Text("Bitir", color = C.Red) } },
        dismissButton = { TextButton(onClick = { stopAsk = false }) { Text("Devam et") } })
    if (custom) {
        var m by remember { mutableIntStateOf(45) }
        AlertDialog(onDismissRequest = { custom = false }, title = { Text("Odak süresi") },
            text = { Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(Fmt.dur(m * 60_000L), fontWeight = FontWeight.Black, fontSize = 28.sp); Slider(m.toFloat(), { m = (it / 5).toInt() * 5 }, valueRange = 5f..480f) } },
            confirmButton = { TextButton(onClick = { custom = false; if (d.rules.none { it.focus }) pick = Pick.FOCUS else { Store.startFocus(m); MonitorService.refresh(ctx) } }) { Text("Başlat") } },
            dismissButton = { TextButton(onClick = { custom = false }) { Text("Vazgeç") } })
    }
}

@Composable
private fun AppStrip(pkgs: List<String>, empty: String, onEdit: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onEdit).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (pkgs.isEmpty()) { Icon(Icons.Rounded.AddCircle, null, tint = C.Teal); Text("  $empty", color = C.Teal) }
        else {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy((-6).dp)) { pkgs.take(8).forEach { AppIcon(it, 30.dp) } }
            Text(if (pkgs.size > 8) "+${pkgs.size - 8}  Düzenle" else "Düzenle", color = C.Teal, fontSize = 14.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppPicker(mode: Pick, initial: Set<String>, single: Boolean = false, onDismiss: () -> Unit, onDone: (Set<String>) -> Unit) {
    val ctx = LocalContext.current
    var sel by remember { mutableStateOf(initial) }
    var q by remember { mutableStateOf("") }
    val usage = remember { Store.data.reports.filter { it.day > today() - 7 }.flatMap { it.apps }.groupBy { it.pkg }.mapValues { e -> e.value.sumOf { it.ms } } }
    val apps by produceState<List<Apps.Info>?>(null) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Apps.launchable(ctx).sortedByDescending { usage[it.pkg] ?: 0 } } }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = C.Surface, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 18.dp)) {
            Text(mode.title, fontWeight = FontWeight.Bold, fontSize = 19.sp)
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(vertical = 10.dp), placeholder = { Text("Uygulama ara") }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true, shape = RoundedCornerShape(16.dp))
            if (!single) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Dikkat dağıtıcıları seç", false) { sel = sel + (apps ?: emptyList()).filter { Apps.distracting(ctx, it.pkg) }.map { it.pkg } }
                if (sel.isNotEmpty()) Chip("Temizle", false, C.Red) { sel = emptySet() }
            }
        }
        val list = apps
        if (list == null) Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else LazyColumn(Modifier.weight(1f, false).heightIn(max = 520.dp), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
            items(list.filter { q.isBlank() || it.label.contains(q, true) }, key = { it.pkg }) { a ->
                val on = a.pkg in sel
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { if (single) onDone(setOf(a.pkg)) else sel = if (on) sel - a.pkg else sel + a.pkg }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(a.pkg, 36.dp)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(a.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Apps.categoryName(a.category) + (usage[a.pkg]?.let { " · 7 günde ${Fmt.dur(it)}" } ?: ""), color = Muted, fontSize = 12.sp)
                    }
                    if (!single) Checkbox(on, { sel = if (it) sel + a.pkg else sel - a.pkg })
                }
            }
        }
        if (!single) Button(onClick = { onDone(sel) }, Modifier.fillMaxWidth().padding(18.dp).navigationBarsPadding().height(50.dp), shape = RoundedCornerShape(16.dp)) { Text("Kaydet (${sel.size})", fontWeight = FontWeight.Bold) }
        else Spacer(Modifier.navigationBarsPadding().height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(min: Int, dismiss: () -> Unit, onSet: (Int) -> Unit) {
    val st = rememberTimePickerState(min / 60, min % 60, true)
    AlertDialog(onDismissRequest = dismiss, text = { TimePicker(st) },
        confirmButton = { TextButton(onClick = { onSet(st.hour * 60 + st.minute); dismiss() }) { Text("Tamam") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Vazgeç") } })
}

// ============================ Günlük ============================
@Composable
fun JournalScreen() {
    val d = Store.data; val s = d.settings
    val days = (today() - 13..today()).toList()
    val vals = days.map { Store.report(it)?.screenMs ?: 0L }
    val reports = d.reports.filter { it.screenMs > 0 }.sortedByDescending { it.day }
    val thisWeek = reports.filter { it.day > today() - 7 }; val lastWeek = reports.filter { it.day in (today() - 13)..(today() - 7) }
    fun avg(l: List<DayReport>) = if (l.isEmpty()) 0L else l.sumOf { it.screenMs } / l.size
    val streak = Insight.streak(d.reports, s.goalMin)
    LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 30.dp)) {
        item {
            Text("Günlük", fontWeight = FontWeight.Black, fontSize = 28.sp, modifier = Modifier.padding(top = 14.dp))
            Text("Her gün ekran kapandıkça yazılan analizlerin.", color = Muted)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile("🔥 $streak", "gün hedefte", Icons.Rounded.EmojiEvents, C.Amber, Modifier.weight(1f))
                Tile(Fmt.short(avg(thisWeek)), "7 gün ort.", Icons.Rounded.Timeline, C.Teal, Modifier.weight(1f))
                val p = Fmt.pct(avg(thisWeek), avg(lastWeek))
                Tile(if (lastWeek.isEmpty()) "–" else (if (p > 0) "+%$p" else "%$p"), "önceki haftaya", Icons.AutoMirroredTrend, if (p > 0) C.Red else C.Green, Modifier.weight(1f))
            }
            Section("Son 14 gün")
            Card { Columns(vals, days.map { Fmt.dow(it, true).take(2) }, C.Teal, 130.dp, goal = s.goalMin * 60_000L, highlight = 13) { i -> Ui.day = days[i]; Ui.tab = 0 } }
            Text("Kesikli çizgi günlük hedef. Bir güne dokun → ayrıntılar.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            Section("Rozetler")
            val badges = Insight.badges(d)
            Card(pad = 8.dp) {
                badges.chunked(2).forEach { row ->
                    Row { row.forEach { b ->
                        Row(Modifier.weight(1f).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(b.icon, fontSize = 26.sp, color = if (b.got) Color.Unspecified else Color.Gray.copy(alpha = 0.3f), modifier = Modifier.padding(end = 8.dp))
                            Column { Text(b.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = if (b.got) C.Ink else Muted); Text(b.desc, color = Muted, fontSize = 11.sp, maxLines = 2) }
                        }
                    }; if (row.size == 1) Spacer(Modifier.weight(1f)) }
                }
            }
            Text("${badges.count { it.got }}/${badges.size} rozet", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            Section("Analizler")
            if (reports.isEmpty()) Text("Henüz analiz yok. Ekranı bir kez kapatıp açınca ilk analiz yazılır.", color = Muted)
        }
        items(reports, key = { it.day }) { r ->
            Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), onClick = { Ui.day = r.day; Ui.tab = 0 }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Fmt.dayLabel(r.day), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(Fmt.dur(r.screenMs), fontWeight = FontWeight.SemiBold, color = if (s.goalMin > 0 && r.screenMs > s.goalMin * 60_000L) C.Amber else C.Teal)
                }
                Text("${r.unlocks} kilit açma · ${r.sessions.size.takeIf { it > 0 }?.let { "$it oturum · " } ?: ""}" + (r.apps.firstOrNull()?.let { "en çok ${Apps.label(LocalContext.current, it.pkg)}" } ?: ""), color = Muted, fontSize = 12.sp)
                if (r.text.isNotBlank()) Text(rich(r.text.substringBefore("\n\n")), color = C.Ink.copy(alpha = 0.8f), fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

val Icons.AutoMirroredTrend get() = Icons.Rounded.TrendingUp

// ============================ Ayarlar ============================
@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val s = Store.s; val p = Ui.perms
    val scope = rememberCoroutineScope()
    var goalDlg by remember { mutableStateOf(false) }
    var timeDlg by remember { mutableStateOf(false) }
    var wipe by remember { mutableStateOf(false) }
    var upd by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 30.dp)) {
        Text("Ayarlar", fontFamily = InterDisplay, fontWeight = FontWeight.Bold, fontSize = 28.sp, modifier = Modifier.padding(top = 14.dp))
        StandbySection()
        Section("İzinler")
        Card(pad = 0.dp) {
            val usage = remember(p) { hasUsageAccess(ctx) }; val ov = remember(p) { Perms.canOverlay(ctx) }; val nl = remember(p) { notifAccess(ctx) }; val bat = remember(p) { Perms.batteryOk(ctx) }
            @Composable fun st(ok: Boolean) = Text(if (ok) "Verildi" else "Ver", color = if (ok) C.Green else C.Amber, fontWeight = FontWeight.SemiBold)
            SettingRow(Icons.Rounded.QueryStats, "Kullanım erişimi", "Ekran süresini okumak için (zorunlu)", trailing = { st(usage) }) { Perms.usage(ctx) }
            SettingRow(Icons.Rounded.Layers, "Diğer uygulamaların üzerinde göster", "Limit, odak, uyku ve duraklama ekranları için", C.Amber, { st(ov) }) { Perms.overlay(ctx) }
            SettingRow(Icons.Rounded.NotificationsActive, "Bildirim erişimi", "Gelen bildirimleri saymak için (isteğe bağlı)", C.Pink, { st(nl) }) { Perms.notifListener(ctx) }
            SettingRow(Icons.Rounded.BatteryChargingFull, "Pil optimizasyonu muafiyeti", "Arka planda kapanmaması için", C.Green, { st(bat) }) { Perms.battery(ctx) }
        }
        Section("Hedefler")
        Card(pad = 0.dp) {
            SettingRow(Icons.Rounded.Flag, "Günlük ekran hedefi", (if (s.goalMin > 0) Fmt.dur(s.goalMin * 60_000L) else "Yok") + if (s.taperOn) " · kademeli: bugün ${Fmt.dur(Goal.current() * 60_000L)}" else "", C.Amber) { goalDlg = true }
        }
        Section("Ekosistem")
        Card(pad = 0.dp) {
            Toggle(Icons.Rounded.Route, "Rota derin odak", if (Eco.installed(ctx, Eco.ROTA)) "Rota'da odak başlayınca odak listendeki uygulamalar kapanır, bitince açılır" else "Rota yüklü değil", s.rotaFocus, C.Lime) { v -> Store.settings { it.copy(rotaFocus = v) } }
            SettingRow(Icons.Rounded.Mood, "İz ile uyku etkisi", if (Eco.installed(ctx, Eco.IZ)) "Gece kullanımın İz ruh hâlinle karşılaştırılır" else "İz yüklü değil", C.Indigo)
            SettingRow(Icons.Rounded.Movie, "Kadraj izleme süresi", if (Eco.installed(ctx, Eco.KADRAJ)) "Video izleme eğlence ve ders olarak ayrışır" else "Kadraj yüklü değil", C.Pink)
            SettingRow(Icons.Rounded.Shield, "Kasa", if (kasa.sdk.KasaSdk.kasaInstalled(ctx)) "Şifreli yedek ve çökme raporu Kasa üzerinden" else "Kasa yüklü değil", C.Teal)
        }
        Section("Köprü · Claude")
        kopru.sync.KopruCard("Yalnızca gönderilir (Claude okur): son 120 günün günlük özeti — ekran süresi, kilit açma, odak dakikası ve en çok kullanılan 5 uygulama. Saat saat kullanım, oturumlar, bildirimler ve kurallar telefonda kalır. Uygulama açıldığında eşitlenir.")
        Section("Analiz")
        Card(pad = 0.dp) {
            Toggle(Icons.Rounded.Summarize, "Günlük analiz bildirimi", "Her gün ${Fmt.hm(s.reportAt)} ve sabah dünün özeti", s.reportNotif) { v -> Store.settings { it.copy(reportNotif = v) }; Reports.scheduleDaily(ctx) }
            if (s.reportNotif) SettingRow(Icons.Rounded.Schedule, "Analiz saati", Fmt.hm(s.reportAt)) { timeDlg = true }
            Toggle(Icons.Rounded.Visibility, "Sürekli izleme", "Ekran kapanınca analiz, limitler ve odak için gerekli", s.monitor) { v -> Store.settings { it.copy(monitor = v) }; if (v) MonitorService.start(ctx) else MonitorService.stop(ctx) }
            Toggle(Icons.Rounded.NotificationsNone, "Canlı özet bildirimi", "Bildirim panelinde bugünkü süre", s.liveNotif) { v -> Store.settings { it.copy(liveNotif = v) }; MonitorService.refresh(ctx) }
            SettingRow(Icons.Rounded.SelfImprovement, "Duraklama süresi", "${s.pauseSec} saniye · 4-4-4 kutu nefesi") { Store.settings { it.copy(pauseSec = listOf(6, 12, 24).let { l -> l[(l.indexOf(it.pauseSec) + 1) % l.size] }) } }
        }
        Section("Veri")
        Card(pad = 0.dp) {
            SettingRow(Icons.Rounded.IosShare, "Verileri dışa aktar (JSON)", "${Store.data.reports.size} günlük rapor, kurallar ve odak geçmişi", C.Sky) {
                val f = File(ctx.cacheDir, "seyir-${java.time.LocalDate.now()}.json").apply { writeText(Store.export()) }
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Dışa aktar"))
            }
            SettingRow(Icons.Rounded.Image, "Haftalık raporu paylaş", "Bu hafta ile geçen haftanın karşılaştırması · görsel", C.Teal) { WeekShare.share(ctx) }
            SettingRow(Icons.Rounded.DeleteSweep, "Geçmişi sil", "Raporları ve odak kayıtlarını siler; kurallar kalır", C.Red) { wipe = true }
        }
        Section("Uygulama")
        Card(pad = 0.dp) {
            SettingRow(Icons.Rounded.SystemUpdate, "Sürüm ${Updater.current(ctx)}", upd ?: "Güncellemeleri denetle") {
                upd = "Denetleniyor…"
                scope.launch {
                    val r = Updater.check()
                    upd = when { r == null -> Updater.lastError ?: "Denetlenemedi"; Updater.newer(r.version, Updater.current(ctx)) -> { Ui.update = r; "Yeni sürüm: ${r.version}" }; else -> "En güncel sürümü kullanıyorsun" }
                }
            }
            SettingRow(Icons.Rounded.Shield, "Gizlilik", "Tüm veriler bu telefonda kalır; rapor metinleri cihazda kural tabanlı üretilir. İnternet yalnızca güncelleme denetimi için kullanılır.", C.Green)
        }
        Text("Seyir · ekranına bak, ama hayatını kaçırma.", color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(20.dp))
    }
    if (goalDlg) {
        var v by remember { mutableIntStateOf(if (s.goalMin > 0) s.goalMin else 180) }
        AlertDialog(onDismissRequest = { goalDlg = false }, title = { Text("Günlük ekran hedefi") },
            text = { Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(Fmt.dur(v * 60_000L), fontWeight = FontWeight.Black, fontSize = 30.sp); Slider(v.toFloat(), { v = (it / 15).toInt() * 15 }, valueRange = 30f..780f) } },
            confirmButton = { TextButton(onClick = { Store.settings { it.copy(goalMin = v) }; goalDlg = false }) { Text("Kaydet") } },
            dismissButton = { TextButton(onClick = { Store.settings { it.copy(goalMin = 0) }; goalDlg = false }) { Text("Hedef yok") } })
    }
    if (timeDlg) TimeDialog(s.reportAt, { timeDlg = false }) { v -> Store.settings { it.copy(reportAt = v) }; Reports.scheduleDaily(ctx) }
    if (wipe) AlertDialog(onDismissRequest = { wipe = false }, title = { Text("Geçmişi sil?") }, text = { Text("Tüm günlük raporlar ve odak kayıtları silinecek. Geri alınamaz.") },
        confirmButton = { TextButton(onClick = { Store.update { it.copy(reports = emptyList(), focusLogs = emptyList()) }; wipe = false }) { Text("Sil", color = C.Red) } },
        dismissButton = { TextButton(onClick = { wipe = false }) { Text("Vazgeç") } })
}
