package com.seyir.ekran

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

val TR: Locale = Locale.forLanguageTag("tr-TR")

object Fmt {
    fun dur(ms: Long): String {
        val m = ms / 60_000
        return when { ms < 60_000 -> if (ms <= 0) "0 dk" else "<1 dk"; m < 60 -> "$m dk"; m % 60 == 0L -> "${m / 60} sa"; else -> "${m / 60} sa ${m % 60} dk" }
    }
    fun short(ms: Long): String { val m = ms / 60_000; return if (m < 60) "${m}dk" else "${m / 60}s${if (m % 60 > 0) " ${m % 60}dk" else ""}" }
    fun time(ms: Long): String = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalTime().let { "%02d:%02d".format(it.hour, it.minute) }
    fun hm(min: Int) = "%02d:%02d".format(min / 60 % 24, min % 60)
    fun day(d: Long): String { val x = LocalDate.ofEpochDay(d); return "${x.dayOfMonth} ${x.month.getDisplayName(TextStyle.FULL, TR)}" }
    fun dow(d: Long, short: Boolean = false): String = LocalDate.ofEpochDay(d).dayOfWeek.getDisplayName(if (short) TextStyle.SHORT else TextStyle.FULL, TR).replaceFirstChar { it.titlecase(TR) }
    fun dayLabel(d: Long) = when (d) { today() -> "Bugün"; today() - 1 -> "Dün"; else -> "${dow(d)}, ${day(d)}" }
    fun pct(a: Long, b: Long) = if (b <= 0) 0 else ((a - b) * 100 / b).toInt()
}

// ============================ Uygulama bilgisi ============================
object Apps {
    data class Info(val pkg: String, val label: String, val category: Int, val system: Boolean)
    private val cache = ConcurrentHashMap<String, Info>()
    private val icons = ConcurrentHashMap<String, ImageBitmap>()
    @Volatile private var homes: Set<String>? = null

    fun info(ctx: Context, pkg: String): Info = cache.getOrPut(pkg) {
        runCatching {
            val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
            Info(pkg, ctx.packageManager.getApplicationLabel(ai).toString(), if (android.os.Build.VERSION.SDK_INT >= 26) ai.category else -1, ai.flags and ApplicationInfo.FLAG_SYSTEM != 0)
        }.getOrElse { Info(pkg, pkg.substringAfterLast('.').replaceFirstChar { it.titlecase(TR) }, -1, false) }
    }
    fun label(ctx: Context, pkg: String) = info(ctx, pkg).label

    fun icon(ctx: Context, pkg: String): ImageBitmap? = icons[pkg] ?: runCatching {
        ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap().also { icons[pkg] = it }
    }.getOrNull()

    fun categoryName(c: Int) = when (c) {
        ApplicationInfo.CATEGORY_SOCIAL -> "Sosyal"; ApplicationInfo.CATEGORY_GAME -> "Oyun"; ApplicationInfo.CATEGORY_VIDEO -> "Video"
        ApplicationInfo.CATEGORY_AUDIO -> "Müzik"; ApplicationInfo.CATEGORY_NEWS -> "Haber"; ApplicationInfo.CATEGORY_PRODUCTIVITY -> "Verimlilik"
        ApplicationInfo.CATEGORY_IMAGE -> "Fotoğraf"; ApplicationInfo.CATEGORY_MAPS -> "Harita"; else -> "Diğer"
    }
    /** Kullanıcının seçtiği ya da sistemin bildirdiği kategori adı. */
    fun cat(ctx: Context, pkg: String): String = Store.s.catOf[pkg] ?: guess(pkg) ?: categoryName(info(ctx, pkg).category)
    private fun guess(pkg: String): String? = when {
        listOf("instagram", "facebook", "twitter", "com.x.", "tiktok", "musically", "snapchat", "reddit", "threads", "pinterest", "linkedin", "tumblr").any { it in pkg } -> "Sosyal"
        listOf("youtube", "netflix", "twitch", "disney", "primevideo", "mubi", "blutv", "exxen", "gain", "perde.oynatici").any { it in pkg } -> "Video"
        listOf("whatsapp", "telegram", "signal", "discord", "messenger", "bip", "mms", "messaging").any { it in pkg } -> "Mesaj"
        else -> null
    }
    val CATS = listOf("Sosyal", "Video", "Oyun", "Mesaj", "Haber", "Müzik", "Fotoğraf", "Verimlilik", "Harita", "Diğer")
    val DISTRACTING = setOf("Sosyal", "Video", "Oyun", "Haber")
    /** Dikkat dağıtıcı sayılan kategoriler (öneri ve sarmal tespiti için). */
    fun distracting(ctx: Context, pkg: String) = cat(ctx, pkg) in DISTRACTING

    fun homes(ctx: Context): Set<String> = homes ?: ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
        .map { it.activityInfo.packageName }.toSet().plus(setOf("com.android.systemui", ctx.packageName)).also { homes = it }

    /** Sayılmayan paketler: ana ekran, sistem arayüzü, Seyir'in kendisi. */
    fun ignored(ctx: Context, pkg: String) = pkg in homes(ctx)

    fun launchable(ctx: Context): List<Info> = ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.packageName }.distinct().filter { it != ctx.packageName }.map { info(ctx, it) }.sortedWith(compareBy(java.text.Collator.getInstance(TR)) { it.label })

    fun open(ctx: Context, pkg: String) = runCatching { ctx.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { ctx.startActivity(it) } }
}

fun hasUsageAccess(ctx: Context): Boolean {
    val ao = ctx.getSystemService(AppOpsManager::class.java)
    val mode = if (android.os.Build.VERSION.SDK_INT >= 29) ao.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else @Suppress("DEPRECATION") ao.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
    return mode == AppOpsManager.MODE_ALLOWED
}

// ============================ Analiz motoru ============================
/** Sistem olay günlüğünden (UsageEvents) gün raporu çıkarır. */
object Analyzer {
    const val RESUMED = 1; const val PAUSED = 2; const val STOPPED = 23
    const val SCREEN_ON = 15; const val SCREEN_OFF = 16; const val UNLOCK = 18; const val SHUTDOWN = 26

    data class Ev(val t: Long, val type: Int, val pkg: String)

    fun events(ctx: Context, from: Long, to: Long): List<Ev> {
        val um = ctx.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val q = um.queryEvents(from, to) ?: return emptyList()
        val out = ArrayList<Ev>(4096); val e = UsageEvents.Event()
        while (q.hasNextEvent()) { q.getNextEvent(e); when (e.eventType) { RESUMED, PAUSED, STOPPED, SCREEN_ON, SCREEN_OFF, UNLOCK, SHUTDOWN -> out += Ev(e.timeStamp, e.eventType, e.packageName ?: "") } }
        return out
    }

    fun compute(ctx: Context, day: Long, daily: Daily? = null): DayReport {
        val s = dayStart(day); val e = dayStart(day + 1)
        val end = minOf(e, now())
        val evs = events(ctx, s - 6 * 3600_000L, end)
        return build(day, s, end, e, evs, { Apps.ignored(ctx, it) }, daily) { Apps.distracting(ctx, it) }
    }

    /** Saf hesap (birim testlenebilir). */
    fun build(day: Long, s: Long, end: Long, dayEnd: Long, evs: List<Ev>, ignored: (String) -> Boolean, daily: Daily? = null, distracting: (String) -> Boolean = { false }): DayReport {
        data class Seg(val pkg: String, val a: Long, val b: Long, val sess: Int)
        val segs = ArrayList<Seg>(); var sessNo = 0
        val notifAt: Map<String, List<Long>> = daily?.notifLog?.groupBy({ it.pkg }, { it.t }) ?: emptyMap()
        val triggers = HashMap<String, Int>()
        val appMs = HashMap<String, Long>(); val launches = HashMap<String, Int>()
        val hourly = LongArray(24); val sessions = ArrayList<Session>()
        var unlocks = 0; var pickups = 0
        var screenOn: Long? = null; var fg: String? = null; var fgSince = 0L; var lastPkg: String? = null
        val sessApps = HashMap<String, Long>()
        var first: Long? = null; var last: Long? = null

        fun addApp(pkg: String, a: Long, b: Long) {
            val x = maxOf(a, s); val y = minOf(b, end)
            if (y <= x || ignored(pkg)) return
            val d = minOf(y - x, 4 * 3600_000L)
            appMs[pkg] = (appMs[pkg] ?: 0) + d; sessApps[pkg] = (sessApps[pkg] ?: 0) + d
            segs += Seg(pkg, x, x + d, sessNo)
        }
        fun closeFg(t: Long) { fg?.let { addApp(it, fgSince, t) }; fg = null }
        fun addSession(a: Long, b: Long) {
            val x = maxOf(a, s); val y = minOf(b, end)
            if (y - x < 1000) { sessApps.clear(); return }
            sessions += Session(x, y, sessApps.maxByOrNull { it.value }?.key)
            sessApps.clear()
            if (first == null || x < first!!) first = x; if (last == null || y > last!!) last = y
            var t = x
            while (t < y) {
                val h = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).hour
                val hourEnd = minOf(y, ((t - s) / 3600_000L + 1) * 3600_000L + s)
                val step = if (hourEnd > t) hourEnd - t else y - t
                hourly[h.coerceIn(0, 23)] += step; t += step
            }
        }

        for (ev in evs) {
            val t = ev.t
            when (ev.type) {
                RESUMED -> {
                    if (screenOn == null) { screenOn = t; if (t >= s) pickups++ }
                    if (fg != ev.pkg) { closeFg(t); fg = ev.pkg; fgSince = t }
                    if (lastPkg != ev.pkg) {
                        if (t >= s && !ignored(ev.pkg)) {
                            launches[ev.pkg] = (launches[ev.pkg] ?: 0) + 1
                            if (notifAt[ev.pkg]?.any { it in (t - 10_000)..t } == true) triggers[ev.pkg] = (triggers[ev.pkg] ?: 0) + 1
                        }
                        lastPkg = ev.pkg
                    }
                }
                PAUSED, STOPPED -> if (fg == ev.pkg) closeFg(t)
                SCREEN_ON -> { if (screenOn == null) { screenOn = t; if (t >= s) pickups++ } }
                SCREEN_OFF, SHUTDOWN -> { closeFg(t); screenOn?.let { addSession(it, t) }; screenOn = null; lastPkg = null; sessNo++ }
                UNLOCK -> if (t >= s) unlocks++
            }
        }
        // devam eden oturum
        closeFg(end); screenOn?.let { addSession(it, end) }

        val screen = sessions.sumOf { it.ms }
        val notifs = daily?.notifs ?: emptyMap()
        val apps = (appMs.keys + notifs.keys).distinct().map { AppUse(it, appMs[it] ?: 0, launches[it] ?: 0, notifs[it] ?: 0) }
            .filter { it.ms > 0 || it.notifs > 0 }.sortedByDescending { it.ms }
        val night = (0..5).sumOf { hourly[it] }
        // sarmal: aynı oturumda, aralarında en fazla 90 sn olan dikkat dağıtıcı uygulama geçişleri
        val spirals = ArrayList<Spiral>()
        var run = ArrayList<Seg>()
        fun closeRun() {
            if (run.isNotEmpty()) {
                val chain = ArrayList<String>(); run.forEach { if (chain.lastOrNull() != it.pkg) chain += it.pkg }
                val a = run.first().a; val b = run.last().b
                if (chain.size >= 3 && chain.distinct().size >= 2 && b - a >= 5 * 60_000L) spirals += Spiral(a, b, chain)
            }
            run = ArrayList()
        }
        for (g in segs) {
            if (!distracting(g.pkg)) { if (g.b - g.a > 60_000) closeRun(); continue }
            val l = run.lastOrNull()
            if (l != null && (l.sess != g.sess || g.a - l.b > 90_000)) closeRun()
            run += g
        }
        closeRun()
        return DayReport(day, screen, appMs.values.sum(), unlocks, pickups, sessions, apps, hourly.toList(), night, first, last,
            notifs.values.sum(), daily?.blocked?.values?.sum() ?: 0, daily?.pauses?.values?.sum() ?: 0, 0, "", now(), end >= dayEnd,
            spirals = spirals, triggers = triggers, intents = daily?.intents ?: emptyMap())
    }

    /** Bugün bir uygulamada geçen süre (limit denetimi için, ~30 sn önbellekli). */
    private var cacheAt = 0L; private var cache: Map<String, Long> = emptyMap(); private var cacheDay = 0L; private var launchCache: Map<String, Int> = emptyMap()
    @Synchronized fun todayUse(ctx: Context, force: Boolean = false): Map<String, Long> {
        if (force || now() - cacheAt > 30_000 || cacheDay != today()) {
            val apps = compute(ctx, today()).apps
            cache = apps.associate { it.pkg to it.ms }; launchCache = apps.associate { it.pkg to it.launches }; cacheAt = now(); cacheDay = today()
        }
        return cache
    }
    /** Bugünkü açılış sayıları (açılış limiti için). */
    @Synchronized fun todayLaunches(ctx: Context): Map<String, Int> { todayUse(ctx); return launchCache }
}

// ============================ Yazılı analiz ============================
object Insight {
    fun write(ctx: Context, r: DayReport, history: List<DayReport>, s: Settings, focusMin: Int): String {
        if (r.screenMs < 60_000 && r.unlocks == 0) return "Bu gün için kayıtlı kullanım yok."
        val prev = history.filter { it.day < r.day && it.day >= r.day - 7 && it.screenMs > 0 }
        val y = history.firstOrNull { it.day == r.day - 1 }
        val avg = if (prev.isNotEmpty()) prev.sumOf { it.screenMs } / prev.size else 0L
        val sb = StringBuilder()
        val isToday = r.day == today()
        sb.append(if (isToday) "Bugün şu ana kadar " else "Bu gün ").append("ekrana toplam **${Fmt.dur(r.screenMs)}** baktın")
        if (y != null && y.screenMs > 0) { val p = Fmt.pct(r.screenMs, y.screenMs); sb.append(when { p > 5 -> " — dünden %$p fazla"; p < -5 -> " — dünden %${-p} az 👏"; else -> " — dünle hemen hemen aynı" }) }
        sb.append(". ")
        if (avg > 0) { val p = Fmt.pct(r.screenMs, avg); if (kotlin.math.abs(p) >= 10) sb.append("Son 7 günlük ortalamanın (${Fmt.dur(avg)}) %${kotlin.math.abs(p)} ${if (p > 0) "üstündesin" else "altındasın"}. ") }
        val gm = if (r.goalMin > 0) r.goalMin else Goal.current(s)
        val goal = gm * 60_000L
        if (gm > 0) sb.append(if (r.screenMs <= goal) "Günlük ${Fmt.dur(goal)} hedefinin içindesin ✓. " else "Günlük hedefini **${Fmt.dur(r.screenMs - goal)}** aştın. ")
        sb.append("\n\n")
        sb.append("Telefonu **${r.unlocks} kez** açtın")
        val awakeH = ((r.lastUse ?: 0) - (r.firstUse ?: 0)) / 3600_000.0
        if (awakeH >= 1 && r.unlocks > 0) sb.append(", yani uyanık olduğun saatlerde ortalama **${(60 / (r.unlocks / awakeH)).toInt().coerceAtLeast(1)} dakikada bir**")
        sb.append(". ")
        r.firstUse?.let { sb.append("İlk kullanım ${Fmt.time(it)}") }; r.lastUse?.let { if (!isToday) sb.append(", son kullanım ${Fmt.time(it)}") }; if (r.firstUse != null) sb.append(". ")
        r.longest?.let { l -> sb.append("En uzun oturum **${Fmt.dur(l.ms)}** (${Fmt.time(l.start)}–${Fmt.time(l.end)}${l.top?.let { " · çoğunlukla " + Apps.label(ctx, it) } ?: ""}). ") }
        sb.append("\n\n")
        val top = r.apps.filter { it.ms > 0 }.take(3)
        if (top.isNotEmpty()) {
            val t0 = top.first(); val share = if (r.appMs > 0) t0.ms * 100 / r.appMs else 0
            sb.append("En çok **${Apps.label(ctx, t0.pkg)}** (${Fmt.dur(t0.ms)}, kullanımının %$share'i)")
            if (top.size > 1) sb.append(", ardından " + top.drop(1).joinToString(" ve ") { "${Apps.label(ctx, it.pkg)} (${Fmt.dur(it.ms)})" })
            sb.append(". ")
            val most = r.apps.maxByOrNull { it.launches }
            if (most != null && most.launches >= 10) sb.append("${Apps.label(ctx, most.pkg)} uygulamasını ${most.launches} kez açtın. ")
        }
        val peak = r.hourly.withIndex().maxByOrNull { it.value }
        if (peak != null && peak.value > 10 * 60_000) sb.append("En yoğun saat **${"%02d".format(peak.index)}:00–${"%02d".format((peak.index + 1) % 24)}:00** (${Fmt.dur(peak.value)}). ")
        if (r.notifs > 0) { val n = r.apps.maxByOrNull { it.notifs }; sb.append("${r.notifs} bildirim aldın" + (n?.takeIf { it.notifs > 0 }?.let { ", en çok ${Apps.label(ctx, it.pkg)} (${it.notifs})" } ?: "") + ". ") }
        if (focusMin > 0) sb.append("${Fmt.dur(focusMin * 60_000L)} odak modunda kaldın. ")
        if (r.blocked > 0) sb.append("Seyir ${r.blocked} kez seni durdurdu. ")
        if (r.pauses > 0) sb.append("${r.pauses} kez açmadan önce duraksadın. ")
        if (r.score >= 0) sb.append("Odak puanın **${r.score}** (${Score.label(r.score)}). ")
        r.spirals.maxByOrNull { it.ms }?.let { sp -> sb.append("En uzun sarmal ${Fmt.time(sp.start)}'ta: ${sp.chain.take(4).joinToString(" → ") { Apps.label(ctx, it) }} (${Fmt.dur(sp.ms)}). ") }
        if (r.launches > 0 && r.triggered > 0) sb.append("${r.launches} açılışın ${r.triggered}'i bir bildirimle başladı. ")
        r.intents.maxByOrNull { it.value }?.takeIf { it.value >= 2 }?.let { sb.append("${Narrative.intentWhy(it.key)} ${it.value} kez uygulama açtın. ") }
        // öneriler
        val tips = mutableListOf<String>()
        if (r.nightMs > 20 * 60_000) tips += "Gece 00:00–06:00 arasında ${Fmt.dur(r.nightMs)} ekrandaydın; uyku vakti modunu açmak uykunu korur."
        top.firstOrNull()?.let { t -> if (t.ms > 90 * 60_000 && (Store.rule(t.pkg)?.limitMin ?: 0) == 0) tips += "${Apps.label(ctx, t.pkg)} için ${((t.ms / 60_000) * 3 / 4 / 15 * 15).coerceAtLeast(15)} dakikalık bir günlük limit deneyebilirsin." }
        if (r.unlocks > 120) tips += "Kilit açma sayın yüksek; sık açtığın uygulamaya bilinçli duraklama eklemek otomatik açmaları azaltır."
        if ((r.longest?.ms ?: 0) > 75 * 60_000) tips += "Uzun oturumlarda 20-20-20 kuralı: 20 dakikada bir, 20 saniye, 6 metre uzağa bak."
        if (tips.isNotEmpty()) sb.append("\n\n💡 ").append(tips.joinToString("\n💡 "))
        return sb.toString().trim()
    }

    data class Badge(val icon: String, val title: String, val desc: String, val got: Boolean)

    fun streak(reports: List<DayReport>, goalMin: Int): Int {
        if (goalMin <= 0) return 0
        val byDay = reports.associateBy { it.day }
        var d = today() - 1; var n = 0
        val t = byDay[today()]; if (t != null && t.screenMs <= goalMin * 60_000L && t.screenMs > 0) n++
        while (true) { val r = byDay[d] ?: break; if (r.screenMs in 1..goalMin * 60_000L) { n++; d-- } else break }
        return n
    }

    fun badges(d: SeyirData): List<Badge> {
        val r = d.reports.filter { it.screenMs > 0 }
        val st = streak(d.reports, d.settings.goalMin)
        val focusH = d.focusLogs.sumOf { it.actual } / 60
        val last7 = r.filter { it.day > today() - 7 }
        return listOf(
            Badge("🌱", "İlk adım", "Seyir'i kullanmaya başla", r.isNotEmpty()),
            Badge("🎯", "Hedefte 3 gün", "3 gün üst üste hedefin altında kal", st >= 3),
            Badge("🏅", "Hedefte 7 gün", "Bir hafta boyunca hedefin altında kal", st >= 7),
            Badge("🏆", "Hedefte 30 gün", "Bir ay boyunca hedefin altında kal", st >= 30),
            Badge("🌙", "Gece kuşu değil", "7 gün boyunca gece kullanımı 10 dk altında", last7.size >= 7 && last7.all { it.nightMs < 10 * 60_000 }),
            Badge("🧘", "Odak çırağı", "Toplam 1 saat odak modu", focusH >= 1),
            Badge("🧠", "Odak ustası", "Toplam 10 saat odak modu", focusH >= 10),
            Badge("🔓", "Az dokunuş", "Bir günü 40'tan az kilit açmayla bitir", r.any { it.final && it.unlocks in 1..39 }),
            Badge("📵", "Dijital detoks", "Bir günü 1 saatten az ekranla bitir", r.any { it.final && it.screenMs in 1..3600_000L }),
            Badge("⏸", "Bilinçli seçim", "Bilinçli duraklama ekranını 10 kez gör", d.reports.sumOf { it.pauses } >= 10),
            // 2.0
            Badge("🌅", "Telefonsuz sabah", "Uyandıktan sonraki ilk saati telefonsuz geçir", r.any { it.final && (it.firstUse ?: 0) >= dayStart(it.day) + (d.settings.bedTo + 60) * 60_000L }),
            Badge("🔕", "Bildirimsiz gün", "Bir günü hiç bildirim almadan bitir", r.any { it.final && it.notifs == 0 && it.screenMs > 30 * 60_000 } && d.settings.muted.isNotEmpty()),
            Badge("🌊", "Sarmalsız hafta", "7 gün boyunca hiç sarmala kapılma", r.filter { it.final }.sortedBy { it.day }.windowed(7).any { w -> w.last().day - w.first().day == 6L && w.all { it.spirals.isEmpty() } }),
            Badge("💯", "Odak puanı 90", "Bir günü 90 ve üstü odak puanıyla bitir", r.any { it.final && it.score >= 90 }),
            Badge("⚔", "Meydan okuyan", "Bir meydan okumayı tamamla", d.challenges.any { it.result == 1 }),
            Badge("⏳", "10 saat kazandın", "Ölçütünün altında kalarak 10 saat kazan", d.settings.baselineMs > 0 && r.sumOf { (d.settings.baselineMs - it.screenMs).coerceAtLeast(0) } >= 36_000_000L),
            Badge("📉", "Kademeli iniş", "Kademeli azaltmayı 4 hafta sürdür", d.settings.taperOn && d.settings.taperStart > 0 && today() - dayOf(d.settings.taperStart) >= 28),
        )
    }
}
