package com.seyir.ekran

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AS
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object Ui {
    var tab by mutableIntStateOf(0)
    var day by mutableLongStateOf(today())
    var perms by mutableIntStateOf(0) // izin durumu değişince artar
    var appSheet by mutableStateOf<String?>(null)
    var update by mutableStateOf<Updater.Rel?>(null)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        Store.init(this)
        handle(intent)
        setContent {
            SeyirTheme {
                Box(Modifier.fillMaxSize().background(C.Bg)) {
                    if (!Store.s.onboarded || !hasUsageAccess(this@MainActivity)) Onboarding() else Shell()
                    Ui.appSheet?.let { AppSheet(it) { Ui.appSheet = null } }
                    Ui.update?.let { UpdateDialog(it) { Ui.update = null } }
                }
            }
        }
        lifecycleScope.launch {
            val p = getSharedPreferences("upd", MODE_PRIVATE)
            if (System.currentTimeMillis() - p.getLong("last", 0) < 6 * 3600_000L) return@launch
            val r = Updater.check() ?: return@launch
            p.edit().putLong("last", System.currentTimeMillis()).apply()
            if (Updater.newer(r.version, Updater.current(this@MainActivity)) && p.getString("skip", null) != r.version) Ui.update = r
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }
    private fun handle(i: Intent?) { i ?: return; if (i.hasExtra("tab")) Ui.tab = i.getIntExtra("tab", 0); if (i.hasExtra("day")) { Ui.day = i.getLongExtra("day", today()); if (Ui.tab != 1) Ui.tab = 0 } }

    override fun onResume() {
        super.onResume()
        kopru.sync.Kopru.poke(this, 2000)
        // Adım sayar: izni bir kez iste
        if (android.os.Build.VERSION.SDK_INT >= 29 && !Steps.permitted(this) && Steps.available(this) &&
            !getSharedPreferences("ui", MODE_PRIVATE).getBoolean("askedSteps", false)) {
            getSharedPreferences("ui", MODE_PRIVATE).edit().putBoolean("askedSteps", true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.ACTIVITY_RECOGNITION), 91)
        }
        runCatching { Steps.start(this) }
        Ui.perms++
        if (hasUsageAccess(this)) {
            MonitorService.start(this); Reports.scheduleDaily(this)
            lifecycleScope.launch(Dispatchers.Default) { Reports.rollDay(this@MainActivity); Reports.refresh(this@MainActivity) }
        }
    }
}

// ============================ Tanıtım / izinler ============================
@Composable
fun Onboarding() {
    val ctx = LocalContext.current
    val granted = remember(Ui.perms) { hasUsageAccess(ctx) }
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Spacer(Modifier.height(30.dp))
        Box(Modifier.size(84.dp).clip(RoundedCornerShape(26.dp)).background(C.Teal.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Visibility, null, tint = C.Teal, modifier = Modifier.size(44.dp)) }
        Text("Seyir", fontFamily = InterDisplay, fontWeight = FontWeight.Bold, fontSize = 38.sp, modifier = Modifier.padding(top = 18.dp))
        Text("Telefonu neden açtığını, nerede kaybolduğunu gör; sakin ve yargısız bir koçla değiş.", color = Muted, fontSize = 17.sp)
        Spacer(Modifier.height(24.dp))
        listOf(
            Triple(Icons.Rounded.Insights, "Her ekran kapanışında analiz", "Süre, kilit açma, oturum, saat saat dağılım ve yorumlu günlük rapor."),
            Triple(Icons.Rounded.HourglassBottom, "Uygulama limitleri", "Süre dolunca engel ekranı; istersen ek 5 dakika hakkı."),
            Triple(Icons.Rounded.CenterFocusStrong, "Odak modu ve uyku vakti", "Seçtiğin uygulamaları belli süre ya da saatlerde kilitle."),
            Triple(Icons.Rounded.SelfImprovement, "Bilinçli duraklama", "Refleksle açtığın uygulamalardan önce bir nefes."),
            Triple(Icons.Rounded.Lock, "Tamamen cihazda", "Verilerin telefondan çıkmaz; internet yalnızca güncelleme denetimi için."),
        ).forEach { (ic, t, d) -> Row(Modifier.padding(vertical = 8.dp)) { Icon(ic, null, tint = C.Teal); Column(Modifier.padding(start = 14.dp)) { Text(t, fontWeight = FontWeight.SemiBold); Text(d, color = Muted, fontSize = 14.sp) } } }
        Spacer(Modifier.height(20.dp))
        Card(accent = if (granted) C.Green else C.Amber) {
            Text(if (granted) "✓ Kullanım erişimi verildi" else "1. Kullanım erişimi gerekli", fontWeight = FontWeight.Bold)
            Text("Ayarlar'da listeden Seyir'i bul ve \"Kullanım erişimine izin ver\"i aç. Bu izin olmadan ekran süresi okunamaz.", color = Muted, fontSize = 14.sp)
            if (!granted) Button(onClick = { Perms.usage(ctx) }, Modifier.padding(top = 10.dp)) { Text("Ayarları aç") }
        }
        Spacer(Modifier.height(20.dp))
        Button(onClick = { Store.settings { it.copy(onboarded = true) }; Perms.notifs(ctx); MonitorService.start(ctx) }, enabled = granted, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(18.dp)) {
            Text("Başla", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        Text("Diğer izinleri (diğer uygulamaların üzerinde gösterme, bildirim erişimi) Kontrol ve Ayarlar sekmesinden istediğin zaman verebilirsin.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
    }
}

object Perms {
    fun usage(ctx: android.content.Context) = runCatching { ctx.startActivity(Intent(AS.ACTION_USAGE_ACCESS_SETTINGS).setData(Uri.parse("package:${ctx.packageName}"))) }
        .recoverCatching { ctx.startActivity(Intent(AS.ACTION_USAGE_ACCESS_SETTINGS)) }
    fun overlay(ctx: android.content.Context) = runCatching { ctx.startActivity(Intent(AS.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))) }
    fun notifListener(ctx: android.content.Context) = runCatching { ctx.startActivity(Intent(AS.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    fun battery(ctx: android.content.Context) = runCatching {
        @Suppress("BatteryLife") ctx.startActivity(Intent(AS.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
    }
    fun notifs(ctx: android.content.Context) { if (Build.VERSION.SDK_INT >= 33 && ctx is ComponentActivity) ctx.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }
    fun canOverlay(ctx: android.content.Context) = AS.canDrawOverlays(ctx)
    fun batteryOk(ctx: android.content.Context) = ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
}

// ============================ Kabuk ============================
@Composable
fun Shell() {
    Scaffold(containerColor = C.Bg, bottomBar = {
        NavigationBar(containerColor = C.Surface) {
            listOf(Icons.Rounded.Today to "Bugün", Icons.Rounded.Insights to "Analiz", Icons.Rounded.Tune to "Kontrol", Icons.Rounded.MilitaryTech to "Rozetler", Icons.Rounded.Settings to "Ayarlar").forEachIndexed { i, (ic, l) ->
                NavigationBarItem(Ui.tab == i, { Ui.tab = i; if (i == 0) Ui.day = today() }, { Icon(ic, l) }, label = { Text(l, fontSize = 11.sp, maxLines = 1) },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = C.OnAccent, indicatorColor = C.Teal, selectedTextColor = C.Teal, unselectedIconColor = Muted, unselectedTextColor = Muted))
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).statusBarsPadding()) {
            when (Ui.tab) { 0 -> TodayScreen(); 1 -> AnalysisScreen(); 2 -> ControlScreen(); 3 -> BadgesScreen(); else -> SettingsScreen() }
        }
    }
}

// ============================ Bugün ============================
@Composable
fun TodayScreen() {
    val ctx = LocalContext.current
    val day = Ui.day
    var live by remember(day) { mutableStateOf(Store.report(day)) }
    var loading by remember(day) { mutableStateOf(false) }
    val stored = Store.report(day)
    LaunchedEffect(stored?.updated) { if (stored != null && (live == null || stored.updated > live!!.updated)) live = stored }
    LaunchedEffect(day) { loading = true; withContext(Dispatchers.Default) { runCatching { Reports.refresh(ctx, day) }.getOrNull() }?.let { live = it }; loading = false }
    val r = live
    val s = Store.s
    var allApps by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 30.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val who = kasa.sdk.rememberUserName()
                    Cap(Fmt.dow(day).uppercase(TR) + (if (day != today()) " · ${Fmt.day(day)}" else "") + (who?.let { " · MERHABA, ${it.uppercase(TR)}" } ?: ""), C.Teal)
                    Text(if (day == today()) "Bugün" else Fmt.dayLabel(day), fontFamily = InterDisplay, fontWeight = FontWeight.Bold, fontSize = 28.sp)
                }
                Profiles.active(ctx)?.takeIf { day == today() }?.let { p -> Text("${p.emoji} ${p.name}", fontSize = 13.sp, color = C.Ink, modifier = Modifier.clip(CircleShape).background(C.Surface2).clickable { Ui.tab = 2 }.padding(horizontal = 12.dp, vertical = 6.dp)) }
                IconButton(onClick = { Ui.day = day - 1 }) { Icon(Icons.Rounded.ChevronLeft, "Önceki gün") }
                IconButton(onClick = { Ui.day = day + 1 }, enabled = day < today()) { Icon(Icons.Rounded.ChevronRight, "Sonraki gün") }
            }
            PermBanners()
            if (r == null) { Box(Modifier.fillMaxWidth().padding(60.dp), contentAlignment = Alignment.Center) { if (loading) CircularProgressIndicator() else Text("Bu güne ait veri yok.\nAndroid ayrıntılı olayları yaklaşık bir hafta saklar.", color = Muted, textAlign = TextAlign.Center) } }
        }
        if (r != null) {
            item {
                val goal = (if (r.goalMin > 0 && day != today()) r.goalMin else Goal.current()) * 60_000L
                Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                    Ring(if (goal > 0) r.screenMs.toFloat() / goal else 0f, 236.dp, 18.dp, C.Teal) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Big(Fmt.dur(r.screenMs), 34)
                            Cap("ekran süresi")
                            if (goal > 0) Text("hedef ${Fmt.dur(goal)} · " + if (r.screenMs <= goal) "${Fmt.dur(goal - r.screenMs)} kaldı" else "${Fmt.dur(r.screenMs - goal)} fazla", color = if (r.screenMs <= goal) C.Lime else C.Warm, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    Box(Modifier.align(Alignment.TopEnd)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) { ScoreBadge(r.score, 58); Text("odak puanı", color = Muted, fontSize = 10.sp) }
                    }
                }
                if (day == today()) Trend.gainedToday().takeIf { it >= 10 * 60_000 }?.let { g ->
                    Text("🧠 Bugün şimdiye kadar ${Fmt.dur(g)} kazandın", color = C.Lime, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp))
                }
                val y = Store.report(day - 1)
                if (y != null && y.screenMs > 0) { val p = Fmt.pct(r.screenMs, y.screenMs); Text((if (p >= 0) "▲ %$p" else "▼ %${-p}") + " dünden" + if (day == today()) " (günün tamamıyla)" else "", color = if (p > 0) C.Amber else C.Green, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tile("${r.unlocks}", "kilit açma", Icons.Rounded.LockOpen, C.Indigo, Modifier.weight(1f))
                    Tile("${r.sessions.size}", "oturum", Icons.Rounded.PhoneAndroid, C.Teal, Modifier.weight(1f))
                    Tile(r.longest?.let { Fmt.short(it.ms) } ?: "–", "en uzun", Icons.Rounded.Timer, C.Amber, Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tile(r.firstUse?.let { Fmt.time(it) } ?: "–", "ilk kullanım", Icons.Rounded.WbSunny, C.Sky, Modifier.weight(1f))
                    Tile(if (notifAccess(ctx)) "${r.notifs}" else "–", "bildirim", Icons.Rounded.Notifications, C.Pink, Modifier.weight(1f))
                    Tile(Fmt.short(r.nightMs), "gece (00–06)", Icons.Rounded.Bedtime, C.Indigo, Modifier.weight(1f))
                }
                if (r.blocked + r.pauses + r.focusMin > 0) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Tile("${r.blocked}", "engellendi", Icons.Rounded.Block, C.Red, Modifier.weight(1f))
                        Tile("${r.pauses}", "duraklama", Icons.Rounded.SelfImprovement, C.Teal, Modifier.weight(1f))
                        Tile(Fmt.short(r.focusMin * 60_000L), "odak", Icons.Rounded.CenterFocusStrong, C.Indigo, Modifier.weight(1f))
                    }
                }
                Section("Son 7 gün", "ort. ${Fmt.dur((day - 6..day).mapNotNull { Store.report(it)?.screenMs?.takeIf { v -> v > 0 } }.let { l -> if (l.isEmpty()) 0L else l.sum() / l.size })}") { Ui.tab = 1 }
                Card { val ds = (day - 6..day).toList(); Columns(ds.map { Store.report(it)?.screenMs ?: 0 }, ds.map { if (it == today()) "Bugün" else Fmt.dow(it, true).take(1) }, C.Teal, 90.dp, goal = goal, highlight = 6) { i -> Ui.day = ds[i] } }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tile("${r.unlocks}", "kilit açma", Icons.Rounded.LockOpen, C.Indigo, Modifier.weight(1f))
                    Tile(if (notifAccess(ctx)) "${r.notifs}" else "–", "bildirim", Icons.Rounded.Notifications, C.Pink, Modifier.weight(1f))
                    Tile("${r.launches}", "açılış", Icons.Rounded.TouchApp, C.Teal, Modifier.weight(1f))
                }
                val peak = r.hourly.withIndex().maxByOrNull { it.value }
                Section("Saat saat", peak?.takeIf { it.value > 0 }?.let { "en yoğun %02d:00".format(it.index) })
                Card { Columns(r.hourly, (0..23).map { if (it % 6 == 0) "%02d".format(it) else "" }, C.Teal, 110.dp, highlight = peak?.takeIf { it.value > 0 }?.index ?: -1) }
                r.triggers.maxByOrNull { it.value }?.takeIf { it.value >= 2 }?.let { (p, n) ->
                    Card(Modifier.fillMaxWidth().padding(top = 10.dp), onClick = { Ui.tab = 1 }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(p, 30.dp)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) { Cap("Tetikleyici", C.Amber); Text("${Apps.label(ctx, p)} bildirimleri $n açılışı başlattı", fontSize = 14.sp) }
                            Text("Sustur ›", color = C.Teal, fontSize = 13.sp)
                        }
                    }
                }
                Section("Günün analizi", if (day == today()) "Yenile" else null) { Ui.day = today(); MonitorService.refresh(ctx) }
                Card(accent = C.Teal) {
                    Text(rich(r.text.ifBlank { "Analiz ekran kapandığında yazılır." }), color = C.Ink.copy(alpha = 0.85f), fontSize = 15.sp, lineHeight = 22.sp)
                    Text("Son güncelleme ${Fmt.time(r.updated)}" + if (r.final) " · gün kapandı" else "", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp))
                }
                Section("Uygulamalar", if (r.apps.size > 8) (if (allApps) "Daha az" else "Tümü (${r.apps.size})") else null) { allApps = !allApps }
            }
            items(if (allApps) r.apps else r.apps.take(8), key = { it.pkg }) { a -> AppRow(a, r.apps.firstOrNull()?.ms ?: 1) }
            item {
                if (r.sessions.isNotEmpty()) {
                    Section("Oturumlar (son 12)")
                    Card(pad = 4.dp) {
                        r.sessions.takeLast(12).reversed().forEach { se ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${Fmt.time(se.start)} – ${Fmt.time(se.end)}", fontSize = 14.sp, modifier = Modifier.width(110.dp))
                                Text(Fmt.dur(se.ms), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.width(72.dp))
                                se.top?.let { AppIcon(it, 20.dp); Text("  " + Apps.label(ctx, it), color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AppRow(a: AppUse, max: Long) {
    val ctx = LocalContext.current
    val rule = Store.rule(a.pkg)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { Ui.appSheet = a.pkg }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(a.pkg, 40.dp)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Apps.label(ctx, a.pkg), fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f, false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (rule?.limitMin ?: 0 > 0) Icon(Icons.Rounded.HourglassBottom, "Limit", tint = C.Amber, modifier = Modifier.padding(start = 4.dp).size(14.dp))
                if (rule?.pause == true) Icon(Icons.Rounded.SelfImprovement, "Duraklama", tint = C.Teal, modifier = Modifier.padding(start = 4.dp).size(14.dp))
                if (rule?.focus == true) Icon(Icons.Rounded.CenterFocusStrong, "Odak", tint = C.Indigo, modifier = Modifier.padding(start = 4.dp).size(14.dp))
            }
            Spacer(Modifier.height(4.dp))
            val lim = (rule?.limitMin ?: 0) * 60_000L
            Bar(if (lim > 0) a.ms.toFloat() / lim else a.ms.toFloat() / max, if (lim > 0 && a.ms >= lim) C.Red else if (lim > 0) C.Amber else C.Teal)
            Text("${a.launches} açılış" + (if (a.notifs > 0) " · ${a.notifs} bildirim" else "") + (if (lim > 0) " · limit ${Fmt.dur(lim)}" else ""), color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
        }
        Text(Fmt.dur(a.ms), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
fun PermBanners() {
    val ctx = LocalContext.current
    val p = Ui.perms
    val overlay = remember(p) { Perms.canOverlay(ctx) }
    val battery = remember(p) { Perms.batteryOk(ctx) }
    val needOverlay = Store.data.rules.isNotEmpty() || Store.s.bedtimeOn
    if (needOverlay && !overlay) Card(Modifier.fillMaxWidth().padding(top = 8.dp), accent = C.Amber, onClick = { Perms.overlay(ctx) }) {
        Text("⚠ Engelleme için izin gerekli", fontWeight = FontWeight.SemiBold)
        Text("Limit, odak ve duraklama ekranlarının çıkabilmesi için \"Diğer uygulamaların üzerinde göster\" iznini ver. Dokun →", color = Muted, fontSize = 13.sp)
    }
    if (!battery && Store.s.monitor) Card(Modifier.fillMaxWidth().padding(top = 8.dp), accent = C.Indigo, onClick = { Perms.battery(ctx) }) {
        Text("Arka planda kesintisiz çalışsın", fontWeight = FontWeight.SemiBold)
        Text("Pil optimizasyonundan muaf tutarsan sistem Seyir'i kapatmaz. Dokun →", color = Muted, fontSize = 13.sp)
    }
}

// ============================ Uygulama ayrıntısı ============================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSheet(pkg: String, dismiss: () -> Unit) {
    val ctx = LocalContext.current
    val rule = Store.rule(pkg) ?: AppRule(pkg)
    val hist = (today() - 13..today()).map { d -> Store.report(d)?.apps?.firstOrNull { it.pkg == pkg }?.ms ?: 0L }
    var limitDlg by remember { mutableStateOf(false) }
    var catDlg by remember { mutableStateOf(false) }
    var openDlg by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = dismiss, containerColor = C.Surface) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 30.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkg, 52.dp)
                Column(Modifier.padding(start = 14.dp)) { Text(Apps.label(ctx, pkg), fontWeight = FontWeight.Bold, fontSize = 20.sp); Text(Apps.cat(ctx, pkg) + " · kategoriyi değiştir", color = C.Teal, modifier = Modifier.clickable { catDlg = true }) }
            }
            Section("Son 14 gün")
            Columns(hist, (today() - 13..today()).map { Fmt.dow(it, true).take(2) }, C.Teal, 100.dp, goal = rule.limitMin * 60_000L)
            val week = hist.takeLast(7).filter { it > 0 }
            Text("Günlük ortalama ${Fmt.dur(if (week.isNotEmpty()) week.sum() / week.size else 0)} · 14 günde toplam ${Fmt.dur(hist.sum())}", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            Section("Kurallar")
            Card(pad = 0.dp) {
                SettingRow(Icons.Rounded.HourglassBottom, "Günlük limit", if (rule.limitMin > 0) Fmt.dur(rule.limitMin * 60_000L) else "Yok", C.Amber) { limitDlg = true }
                SettingRow(Icons.Rounded.TouchApp, "Açılış limiti", if (rule.openLimit > 0) "Günde en fazla ${rule.openLimit} açılış" else "Yok", C.Pink) { openDlg = true }
                Toggle(Icons.Rounded.SelfImprovement, "Bilinçli duraklama", "Açmadan önce ${Store.s.pauseSec} sn nefes", rule.pause) { Store.setRule(rule.copy(pause = it)) }
                Toggle(Icons.Rounded.CenterFocusStrong, "Odak modunda engelle", null, rule.focus, C.Indigo) { Store.setRule(rule.copy(focus = it)) }
                Toggle(Icons.Rounded.Bedtime, "Uyku vaktinde engelle", if (Store.s.bedtimeOn) "${Fmt.hm(Store.s.bedFrom)}–${Fmt.hm(Store.s.bedTo)}" else "Uyku vakti kapalı", rule.bedtime, C.Sky) { Store.setRule(rule.copy(bedtime = it)) }
            }
            TextButton(onClick = { Apps.open(ctx, pkg) }, Modifier.padding(top = 8.dp)) { Text("Uygulamayı aç") }
        }
    }
    if (limitDlg) LimitDialog(rule.limitMin, { limitDlg = false }) { Store.setRule(rule.copy(limitMin = it)); Analyzer.todayUse(ctx, true) }
    if (catDlg) AlertDialog(onDismissRequest = { catDlg = false }, title = { Text("Kategori") }, text = {
        Column { Apps.CATS.forEach { c -> Text(c, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { Store.settings { it.copy(catOf = it.catOf + (pkg to c)) }; catDlg = false }.padding(12.dp), fontWeight = if (Apps.cat(ctx, pkg) == c) FontWeight.Bold else FontWeight.Normal) } }
    }, confirmButton = { TextButton(onClick = { catDlg = false }) { Text("Kapat") } })
    if (openDlg) {
        var v by remember { mutableIntStateOf(if (rule.openLimit > 0) rule.openLimit else 10) }
        AlertDialog(onDismissRequest = { openDlg = false }, title = { Text("Açılış limiti") },
            text = { Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("Günde en fazla $v açılış", fontWeight = FontWeight.Bold, fontSize = 22.sp); Slider(v.toFloat(), { v = it.toInt() }, valueRange = 1f..50f) } },
            confirmButton = { TextButton(onClick = { Store.setRule(rule.copy(openLimit = v)); openDlg = false }) { Text("Kaydet") } },
            dismissButton = { Row { if (rule.openLimit > 0) TextButton(onClick = { Store.setRule(rule.copy(openLimit = 0)); openDlg = false }) { Text("Kaldır", color = C.Red) }; TextButton(onClick = { openDlg = false }) { Text("Vazgeç") } } })
    }
}

@Composable
fun LimitDialog(cur: Int, dismiss: () -> Unit, onSet: (Int) -> Unit) {
    var v by remember { mutableIntStateOf(if (cur > 0) cur else 30) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Günlük limit") },
        text = { Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(Fmt.dur(v * 60_000L), fontWeight = FontWeight.Black, fontSize = 30.sp)
            Slider(v.toFloat(), { v = (it / 5).toInt() * 5 }, valueRange = 5f..240f)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(15, 30, 60, 90, 120).forEach { m -> Chip("$m", v == m) { v = m } } }
        } },
        confirmButton = { TextButton(onClick = { onSet(v); dismiss() }) { Text("Kaydet") } },
        dismissButton = { Row { if (cur > 0) TextButton(onClick = { onSet(0); dismiss() }) { Text("Limiti kaldır", color = C.Red) }; TextButton(onClick = dismiss) { Text("Vazgeç") } } })
}
