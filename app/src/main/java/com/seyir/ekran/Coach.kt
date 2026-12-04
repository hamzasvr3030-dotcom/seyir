package com.seyir.ekran

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

// ============================ Odak puanı ============================
object Score {
    /** 0–100 günlük skor: toplam süre, gece kullanımı, kilit açma sıklığı ve sarmallar. */
    fun of(r: DayReport, goalMin: Int): Int {
        if (r.screenMs <= 0 && r.unlocks == 0) return -1
        val goal = (if (goalMin > 0) goalMin else 180) * 60_000L
        var s = 100.0
        // süre: hedefin %60'ına kadar cezasız, hedefin 2 katında −35
        val ratio = r.screenMs.toDouble() / goal
        s -= ((ratio - 0.6) / 1.4).coerceIn(0.0, 1.0) * 35
        // gece (00–06): her 10 dk −4, en çok −20
        s -= (r.nightMs / 600_000.0 * 4).coerceAtMost(20.0)
        // kilit açma: 40'tan sonra her 10 açma −2.5, en çok −20
        s -= ((r.unlocks - 40) / 10.0 * 2.5).coerceIn(0.0, 20.0)
        // sarmal: her 10 dk −5, en çok −25
        s -= (r.spiralMs / 600_000.0 * 5).coerceAtMost(25.0)
        return s.roundToInt().coerceIn(0, 100)
    }
    fun label(v: Int) = when { v < 0 -> "veri yok"; v >= 85 -> "harika"; v >= 70 -> "iyi"; v >= 50 -> "dengeli"; v >= 30 -> "dağınık"; else -> "zorlu" }
}

// ============================ Hedef (kademeli azaltma) ============================
object Goal {
    /** Bugün geçerli günlük hedef (dk). Kademeli azaltma açıksa her hafta seçilen oranda düşer. */
    fun current(s: Settings = Store.s): Int {
        if (!s.taperOn || s.taperStart == 0L) return s.goalMin
        val weeks = ((today() - dayOf(s.taperStart)) / 7).toInt().coerceAtLeast(0)
        var g = s.taperBase.toDouble()
        repeat(weeks) { g *= (1 - s.taperPct / 100.0) }
        return maxOf(s.taperFloor, (g / 5).roundToInt() * 5)
    }
    fun nextWeek(s: Settings = Store.s): Int {
        if (!s.taperOn) return s.goalMin
        return maxOf(s.taperFloor, (current(s) * (1 - s.taperPct / 100.0) / 5).roundToInt() * 5)
    }
    fun ms() = current() * 60_000L
}

// ============================ Trend ve kazanılan zaman ============================
object Trend {
    data class Summary(val days: Int, val avg: Long, val total: Long, val best: DayReport?, val worst: DayReport?, val avgScore: Int, val unlocksAvg: Int)

    fun range(from: Long, to: Long): List<DayReport> = Store.data.reports.filter { it.day in from..to && it.screenMs > 0 }

    fun summary(list: List<DayReport>): Summary {
        val n = list.size
        val sc = list.filter { it.score >= 0 }
        return Summary(n, if (n > 0) list.sumOf { it.screenMs } / n else 0, list.sumOf { it.screenMs },
            list.minByOrNull { it.screenMs }, list.maxByOrNull { it.screenMs }, if (sc.isNotEmpty()) sc.sumOf { it.score } / sc.size else -1,
            if (n > 0) list.sumOf { it.unlocks } / n else 0)
    }

    fun week(offset: Int = 0): List<DayReport> { val ws = LocalDate.now().with(DayOfWeek.MONDAY).toEpochDay() - offset * 7L; return range(ws, ws + 6) }
    fun month(ym: YearMonth = YearMonth.now()): List<DayReport> = range(ym.atDay(1).toEpochDay(), ym.atEndOfMonth().toEpochDay())

    /** Yılın en çok kullanılan uygulamaları (rapor geçmişinden). */
    fun topOfYear(n: Int = 5): List<Pair<String, Long>> {
        val y = LocalDate.now().year
        return Store.data.reports.filter { LocalDate.ofEpochDay(it.day).year == y }.flatMap { it.apps }.groupBy { it.pkg }
            .mapValues { e -> e.value.sumOf { it.ms } }.entries.sortedByDescending { it.value }.take(n).map { it.key to it.value }
    }

    /** Karşılaştırma ölçütü: 2.0'a geçmeden önceki ortalama (yoksa ilk 7 günün ortalaması). */
    fun baseline(): Long {
        val b = Store.s.baselineMs
        if (b > 0) return b
        val first = Store.data.reports.filter { it.screenMs > 0 && it.final }.sortedBy { it.day }.take(7)
        if (first.size < 3) return 0
        val avg = first.sumOf { it.screenMs } / first.size
        Store.settings { it.copy(baselineMs = avg) }
        return avg
    }

    /** Bu ay kazanılan zaman (ms): ölçütün altında kalınan her günün farkı. */
    fun gainedMonth(): Long { val b = baseline(); if (b <= 0) return 0; return month().sumOf { (b - it.screenMs).coerceAtLeast(0) } }
    fun gainedToday(): Long { val b = baseline(); val r = Store.report(today()) ?: return 0; if (b <= 0) return 0
        // günün henüz bitmediğini hesaba kat: şu ana kadarki oranla karşılaştır
        val frac = ((now() - dayStart(today())) / 86_400_000.0).coerceIn(0.05, 1.0)
        return ((b * frac).toLong() - r.screenMs).coerceAtLeast(0) }
    /** "≈ 3 kitap" gibi somut karşılık (bir kitap ≈ 3 saat, bir film ≈ 2 saat). */
    fun equivalent(ms: Long): String {
        val h = ms / 3_600_000.0
        return when { h >= 3 -> "≈ ${(h / 3).roundToInt()} kitap"; h >= 2 -> "≈ ${(h / 2).roundToInt()} film"; h >= 0.5 -> "≈ ${(h * 60 / 25).roundToInt()} pomodoro"; else -> "" }
    }
}

// ============================ Uyku etkisi ============================
object Sleep {
    data class Night(val day: Long, val lastUse: Long?, val lateMin: Int, val mood: Int?)

    /** Son kullanım saati ile uyku vakti karşılaştırması (son [n] gün). */
    fun nights(ctx: Context, n: Int = 14): List<Night> {
        val s = Store.s
        val moods = Eco.izMoods(ctx, today() - n, today())
        return (today() - n until today()).mapNotNull { d ->
            val r = Store.report(d); val next = Store.report(d + 1)
            // gece yarısından sonraki kullanım ertesi günün raporundadır
            val after = next?.sessions?.filter { it.start < dayStart(d + 1) + 6 * 3600_000L }?.maxOfOrNull { it.end }
            val last = after ?: r?.lastUse ?: return@mapNotNull null
            val bed = dayStart(d) + s.bedFrom * 60_000L
            Night(d, last, ((last - bed) / 60_000).toInt().coerceAtLeast(0), moods[d + 1] ?: moods[d])
        }
    }
    fun violations(ctx: Context) = nights(ctx).count { it.lateMin > 0 }
    /** Geç kalınan ve kalınmayan gecelerin ertesi günkü ortalama ruh hâli (İz). */
    fun moodEffect(ctx: Context): Pair<Double, Double>? {
        val ns = nights(ctx, 30).filter { it.mood != null }
        val late = ns.filter { it.lateMin > 15 }; val ok = ns.filter { it.lateMin <= 15 }
        if (late.size < 2 || ok.size < 2) return null
        return late.map { it.mood!! }.average() to ok.map { it.mood!! }.average()
    }
}

// ============================ Bağlam profilleri ============================
object Profiles {
    val TEMPLATES = listOf(
        Profile(1, "Ders saati", "📚", (1..5).toList(), 9 * 60, 17 * 60, "", listOf("Sosyal", "Oyun")),
        Profile(2, "Uyku vakti", "🌙", (1..7).toList(), 23 * 60, 7 * 60, "", listOf("Sosyal", "Video", "Oyun"), gray = true),
        Profile(3, "Hafta sonu", "☀", listOf(6, 7), 0, 24 * 60 - 1, "", emptyList()),
        Profile(4, "Kütüphane", "📖", (1..7).toList(), 0, 24 * 60 - 1, "", listOf("Sosyal", "Video", "Oyun", "Haber")),
    )

    @Volatile private var ssidAt = 0L
    @Volatile private var ssidCache: String = ""

    fun ssid(ctx: Context): String {
        if (now() - ssidAt < 30_000) return ssidCache
        ssidAt = now()
        ssidCache = runCatching {
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return@runCatching ""
            @Suppress("DEPRECATION") val s = ctx.applicationContext.getSystemService(WifiManager::class.java).connectionInfo?.ssid ?: ""
            s.trim('"').takeIf { it != "<unknown ssid>" } ?: ""
        }.getOrDefault("")
        return ssidCache
    }

    fun matches(ctx: Context, p: Profile, m: Int = minuteOfDay(), dow: Int = LocalDate.now().dayOfWeek.value): Boolean {
        if (!p.enabled) return false
        // gece yarısını aşan pencerede sabah kısmı bir önceki günün profiline aittir
        val dayOk = if (p.from > p.to && m < p.to) ((dow + 5) % 7 + 1) in p.days else dow in p.days
        if (!dayOk || !Store.inWindow(p.from, p.to + if (p.to == 24 * 60 - 1) 1 else 0, m)) return false
        if (p.ssid.isNotBlank() && !ssid(ctx).equals(p.ssid, true)) return false
        return true
    }

    fun active(ctx: Context): Profile? = Store.s.profiles.firstOrNull { matches(ctx, it) }
    fun blocks(ctx: Context, p: Profile, pkg: String) = pkg in p.blockPkgs || Apps.cat(ctx, pkg) in p.blockCats
    fun summary(p: Profile): String {
        val days = when (p.days.sorted()) { (1..7).toList() -> "her gün"; (1..5).toList() -> "Hft içi"; listOf(6, 7) -> "Cmt–Paz"; else -> p.days.sorted().joinToString(",") { Fmt.dowShort(it) } }
        val time = if (p.from == 0 && p.to >= 24 * 60 - 1) "tüm gün" else "${Fmt.hm(p.from)}–${Fmt.hm(p.to)}"
        return "$days $time" + if (p.ssid.isNotBlank()) " · ${p.ssid} Wi-Fi" else ""
    }
    fun rules(p: Profile): String {
        val parts = mutableListOf<String>()
        if (p.blockCats.isNotEmpty()) parts += p.blockCats.joinToString(" ve ").lowercase(TR) + " kapalı"
        if (p.blockPkgs.isNotEmpty()) parts += "${p.blockPkgs.size} uygulama"
        if (p.gray) parts.add(0, "Gri ekran")
        return parts.joinToString(" + ").replaceFirstChar { it.titlecase(TR) }.ifBlank { "Yalnızca takip" }
    }
}

// ============================ Kategori limitleri ============================
object CatLimit {
    fun used(ctx: Context, cat: String): Long = Analyzer.todayUse(ctx).filterKeys { Apps.cat(ctx, it) == cat }.values.sum()
    fun allowed(cat: String): Long { val m = Store.s.catLimits[cat] ?: 0; return if (m <= 0) Long.MAX_VALUE else m * 60_000L + Store.extraUsed("cat:$cat") * 5 * 60_000L }
}

// ============================ Gri ekran ============================
object Gray {
    fun granted(ctx: Context) = ContextCompat.checkSelfPermission(ctx, "android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED
    const val ADB = "adb shell pm grant com.seyir.ekran android.permission.WRITE_SECURE_SETTINGS"
    fun isOn(ctx: Context) = runCatching { android.provider.Settings.Secure.getInt(ctx.contentResolver, "accessibility_display_daltonizer_enabled", 0) == 1 &&
        android.provider.Settings.Secure.getInt(ctx.contentResolver, "accessibility_display_daltonizer", -1) == 0 }.getOrDefault(false)
    fun set(ctx: Context, on: Boolean): Boolean = runCatching {
        val cr = ctx.contentResolver
        if (on) android.provider.Settings.Secure.putInt(cr, "accessibility_display_daltonizer", 0)
        android.provider.Settings.Secure.putInt(cr, "accessibility_display_daltonizer_enabled", if (on) 1 else 0)
        true
    }.getOrDefault(false)

    /** Etkin profil gri ekran istiyorsa aç; Seyir'in açtığını profil bitince kapat. */
    fun sync(ctx: Context) {
        if (!granted(ctx)) return
        val s = Store.s
        val bed = s.grayBed && s.bedtimeOn && now() >= Store.data.bedSnoozeUntil && Store.inWindow((s.bedFrom - 30 + 1440) % 1440, s.bedTo)
        val want = Profiles.active(ctx)?.gray == true || bed
        val on = isOn(ctx)
        if (want && !on) { if (set(ctx, true)) Store.update { it.copy(grayByUs = true) } }
        else if (!want && on && Store.data.grayByUs) { set(ctx, false); Store.update { it.copy(grayByUs = false) } }
    }
}

// ============================ Arkadaş kilidi ============================
object Friend {
    val on get() = Store.s.friendPin.isNotBlank()
    private fun hash(pin: String, salt: String) = MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()).joinToString("") { "%02x".format(it) }
    fun set(pin: String) { val salt = java.util.UUID.randomUUID().toString(); Store.settings { it.copy(friendPin = hash(pin, salt), friendSalt = salt, strict = true) } }
    fun check(pin: String) = on && hash(pin.trim(), Store.s.friendSalt) == Store.s.friendPin
    fun clear(pin: String): Boolean { if (!check(pin)) return false; Store.settings { it.copy(friendPin = "", friendSalt = "") }; return true }
    /** Arkadaşın vereceği 6 haneli rastgele kod. */
    fun newPin() = (100000..999999).random().toString()
}

// ============================ Bildirim susturma ============================
object Mute {
    const val FOREVER = Long.MAX_VALUE
    fun isMuted(pkg: String) = (Store.s.muted[pkg] ?: 0L) > now()
    fun mute(pkg: String, until: Long) = Store.settings { it.copy(muted = it.muted + (pkg to until)) }
    fun unmute(pkg: String) = Store.settings { it.copy(muted = it.muted - pkg) }
    fun untilTonight() = dayStart(today() + 1)
}

// ============================ Meydan okumalar ============================
object Challenges {
    class Def(val id: String, val icon: String, val title: String, val desc: String, val days: Int, val ok: (Context, DayReport) -> Boolean)

    private fun catMs(ctx: Context, r: DayReport, cat: String) = r.apps.filter { Apps.cat(ctx, it.pkg) == cat }.sumOf { it.ms }

    val ALL = listOf(
        Def("social7", "💬", "7 gün sosyal ≤ 1 sa", "Bir hafta boyunca sosyal medyada günde en çok 1 saat.", 7) { c, r -> catMs(c, r, "Sosyal") <= 3_600_000L },
        Def("night7", "🌙", "Gece 23:00 sonrası sıfır", "7 gece boyunca 23:00'ten sonra telefona dokunma.", 7) { _, r ->
            r.hourly.getOrElse(23) { 0 } < 60_000 && (Store.report(r.day + 1)?.hourly?.take(6)?.sum() ?: 0) < 60_000 },
        Def("goal5", "🎯", "5 gün hedefte", "Beş gün üst üste günlük hedefinin altında kal.", 5) { _, r -> r.screenMs <= (if (r.goalMin > 0) r.goalMin else Goal.current()) * 60_000L },
        Def("morning5", "🌅", "Telefonsuz sabahlar", "5 gün boyunca uyandıktan sonraki ilk saat telefonsuz.", 5) { _, r -> (r.firstUse ?: Long.MAX_VALUE) >= dayStart(r.day) + (Store.s.bedTo + 60) * 60_000L },
        Def("spiral7", "🌀", "Sarmalsız hafta", "7 gün boyunca hiç sarmala kapılma.", 7) { _, r -> r.spirals.isEmpty() },
        Def("unlock3", "🔓", "Günde en çok 40 açma", "3 gün boyunca kilit açmayı 40'ın altında tut.", 3) { _, r -> r.unlocks in 0..40 },
    )
    fun def(id: String) = ALL.firstOrNull { it.id == id }
    fun running() = Store.data.challenges.filter { it.result == 0 }
    fun start(id: String) = Store.update { d -> if (d.challenges.any { it.id == id && it.result == 0 }) d else d.copy(challenges = d.challenges + ChallengeRun(id, today())) }
    fun abandon(id: String) = Store.update { d -> d.copy(challenges = d.challenges.map { if (it.id == id && it.result == 0) it.copy(result = -1, ended = today()) else it }) }
    /** Geçen gün sayısı ve durum (kapanmış günlere göre). */
    fun progress(ctx: Context, run: ChallengeRun): Pair<Int, Boolean> {
        val def = def(run.id) ?: return 0 to false
        var ok = 0
        for (d in run.start until minOf(today(), run.start + def.days)) {
            val r = Store.report(d) ?: return ok to false
            if (!def.ok(ctx, r)) return ok to false
            ok++
        }
        return ok to true
    }
    /** Gün kapanınca çalışır: biten ya da bozulan okumaları işaretler. */
    fun evaluate(ctx: Context): List<Pair<Def, Boolean>> {
        val changed = mutableListOf<Pair<Def, Boolean>>()
        Store.update { d -> d.copy(challenges = d.challenges.map { run ->
            if (run.result != 0) return@map run
            val def = def(run.id) ?: return@map run.copy(result = -1)
            val (n, alive) = progress(ctx, run)
            when { !alive -> { changed += def to false; run.copy(result = -1, ended = today()) }
                n >= def.days -> { changed += def to true; run.copy(result = 1, ended = today()) }
                else -> run }
        }) }
        return changed
    }
    fun completed() = Store.data.challenges.count { it.result == 1 }
}

// ============================ Ekosistem ============================
object Eco {
    const val ROTA = "com.rota.app"; const val IZ = "com.iz.gunluk"; const val KADRAJ = "com.perde.oynatici"
    const val FOCUS_START = "com.rota.action.FOCUS_START"; const val FOCUS_END = "com.rota.action.FOCUS_END"

    fun installed(ctx: Context, p: String) = runCatching { ctx.packageManager.getPackageInfo(p, 0); true }.getOrDefault(false)
    private fun call(ctx: Context, auth: String, method: String, arg: String? = null): Bundle? = runCatching {
        if (ctx.packageManager.resolveContentProvider(auth, 0) == null) return null
        ctx.contentResolver.call(Uri.parse("content://$auth"), method, arg, null)
    }.getOrNull()

    /** Rota'nın bugünkü sıradaki (yapılmamış) görevi. */
    fun rotaNext(ctx: Context): String? = runCatching {
        val b = call(ctx, "$ROTA.eco", "tasks", "${today()},${today()}") ?: return null
        val a = JSONArray(b.getString("json") ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it) }.filter { !it.optBoolean("done") }.sortedBy { it.optInt("time", 9999).let { t -> if (t < 0) 9999 else t } }.firstOrNull()?.optString("title")
    }.getOrNull()

    fun openRota(ctx: Context): Boolean = runCatching {
        val i = ctx.packageManager.getLaunchIntentForPackage(ROTA) ?: return false
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    }.getOrDefault(false)

    /** İz'den gün → ruh hâli (1–5). */
    fun izMoods(ctx: Context, from: Long, to: Long): Map<Long, Int> = runCatching {
        val b = call(ctx, "$IZ.eco", "moods", "$from,$to") ?: return emptyMap()
        val a = JSONArray(b.getString("json") ?: "[]")
        (0 until a.length()).associate { a.getJSONObject(it).let { o -> o.getLong("day") to o.getInt("mood") } }
    }.getOrDefault(emptyMap())

    /** Kadraj'daki izleme: (eğlence dk, ders dk). */
    fun kadraj(ctx: Context, day: Long): Pair<Int, Int>? = runCatching {
        val b = call(ctx, "$KADRAJ.eco", "watch", "$day") ?: return null
        b.getInt("fun") to b.getInt("lesson")
    }.getOrNull()
}

/** Rota derin odak: odak başlayınca seçili uygulamalar kapanır, bitince açılır. */
class RotaFocusReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        Store.init(ctx)
        if (!Store.s.rotaFocus) return
        val sender = if (Build.VERSION.SDK_INT >= 34) sentFromPackage else null
        if (sender != null && sender != Eco.ROTA) return
        if (!kasa.sdk.KasaSdk.trusted(ctx, Eco.ROTA)) return
        when (i.action) {
            Eco.FOCUS_START -> {
                val min = i.getIntExtra("minutes", 25).coerceIn(1, 600)
                val title = i.getStringExtra("title").orEmpty()
                if (!Store.focusActive) Store.startFocus(min, "Rota" + if (title.isNotBlank()) ": $title" else "")
                MonitorService.refresh(ctx)
            }
            Eco.FOCUS_END -> if (Store.data.focusSource.startsWith("Rota")) { Store.endFocus(); MonitorService.refresh(ctx) }
        }
    }
}

/**
 * Seyir'in ekosisteme açtığı veriler (yalnızca ekosistem imzalı uygulamalar):
 *  - call("today") → screenMs, score, nightMs, unlocks, lastUse, goalMin, profile
 *  - call("steps", "fromDay") → today, goal, streak, ok, json [{day, steps}]  (Rota adım alışkanlığı)
 *  - call("plan", extras json [{start,end,title}]) → count  (Açık Defter çalışma blokları → odak modu)
 *  - call("focusLog", "fromMs,toMs") → json [{start, planned, actual, source}]  (Açık Defter: blok yapıldı mı)
 *  - call("days", "from,to") → json [{day, screenMs, score, nightMs, unlocks, lastUse}]  (İz etken analizi, Rota yaşam dengesi)
 */
class EcoProvider : ContentProvider() {
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        Store.init(ctx)
        if (callingPackage != ctx.packageName && !kasa.sdk.KasaSdk.trusted(ctx, callingPackage)) throw SecurityException("Ekosistem dışı uygulama")
        return when (method) {
            "today" -> { val r = Store.report(today()); Bundle().apply {
                putLong("screenMs", r?.screenMs ?: 0); putInt("score", r?.score ?: -1); putLong("nightMs", r?.nightMs ?: 0); putInt("unlocks", r?.unlocks ?: 0)
                putLong("lastUse", r?.lastUse ?: 0); putInt("goalMin", Goal.current()); putString("profile", Profiles.active(ctx)?.name)
            } }
            "days" -> {
                val (a, b) = arg?.split(',')?.mapNotNull { it.trim().toLongOrNull() }?.let { (it.getOrNull(0) ?: today() - 30) to (it.getOrNull(1) ?: today()) } ?: (today() - 30 to today())
                val arr = JSONArray()
                Store.data.reports.filter { it.day in a..b }.forEach { r -> arr.put(JSONObject().put("day", r.day).put("screenMs", r.screenMs).put("score", r.score).put("nightMs", r.nightMs).put("unlocks", r.unlocks).put("lastUse", r.lastUse ?: 0)) }
                Bundle().apply { putString("json", arr.toString()) }
            }
            "plan" -> {
                val arr = JSONArray(extras?.getString("json") ?: "[]")
                val t = System.currentTimeMillis()
                val list = (0 until arr.length()).map { arr.getJSONObject(it) }.map { PlanBlock(it.getLong("start"), it.getLong("end"), it.optString("title").take(80)) }
                    .filter { it.end > t && it.end > it.start }.sortedBy { it.start }.take(400)
                Store.update { it.copy(studyPlan = list) }
                Bundle().apply { putInt("count", list.size); putBoolean("on", Store.s.studyFocus); putBoolean("apps", Store.data.rules.any { r -> r.focus }) }
            }
            "focusLog" -> {
                val (a, b) = arg?.split(',')?.mapNotNull { it.trim().toLongOrNull() }?.let { (it.getOrNull(0) ?: 0L) to (it.getOrNull(1) ?: Long.MAX_VALUE) } ?: (0L to Long.MAX_VALUE)
                val arr = JSONArray()
                val d = Store.data
                (d.focusLogs + listOfNotNull(if (d.focusStart > 0) FocusLog(d.focusStart, d.focusPlanned, ((minOf(System.currentTimeMillis(), d.focusUntil) - d.focusStart) / 60_000).toInt(), d.focusBlocked, d.focusSource) else null))
                    .filter { it.start in a..b }.forEach { arr.put(JSONObject().put("start", it.start).put("planned", it.planned).put("actual", it.actual).put("source", it.source)) }
                Bundle().apply { putString("json", arr.toString()) }
            }
            "steps" -> {
                val from = arg?.trim()?.toLongOrNull() ?: (today() - 30)
                val arr = JSONArray()
                (from..today()).forEach { d -> arr.put(JSONObject().put("day", d).put("steps", Steps.of(ctx, d))) }
                Bundle().apply {
                    putInt("today", Steps.of(ctx, today())); putInt("goal", Store.s.stepGoal); putInt("streak", Steps.streak(ctx))
                    putBoolean("ok", Steps.permitted(ctx) && Steps.available(ctx)); putString("json", arr.toString())
                }
            }
            else -> null
        }
    }
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}

// ============================ Anlatı raporu ============================
object Narrative {
    /** Rakam yerine cümle: Türkçe, kişisel, karşılaştırmalı akşam raporu (kural tabanlı şablonlar). */
    fun evening(ctx: Context, r: DayReport): List<String> {
        val out = mutableListOf<String>()
        val y = Store.report(r.day - 1)
        if (y != null && y.screenMs > 0) {
            val diff = r.screenMs - y.screenMs
            out += when { diff < -5 * 60_000 -> "${if (r.day == today()) "Bugün" else "Bu gün"} dünden **${Fmt.dur(-diff)} daha az**dı."
                diff > 5 * 60_000 -> "${if (r.day == today()) "Bugün" else "Bu gün"} dünden ${Fmt.dur(diff)} daha fazlaydı; yarın yeni bir sayfa."
                else -> "Dünle hemen hemen aynı süre ekrandaydın." }
        }
        r.spirals.maxByOrNull { it.ms }?.let { sp ->
            out += "En uzun sarmalın **${Fmt.time(sp.start)}**'ta yaşandı: ${sp.chain.take(5).joinToString(" → ") { Apps.label(ctx, it) }}, toplam **${Fmt.dur(sp.ms)}**."
        } ?: run { if (r.screenMs > 30 * 60_000) out += "Bugün hiç sarmala kapılmadın — uygulamalar arasında kaybolmadın. 🌊" }
        // profil saatlerinde açılış
        Store.s.profiles.filter { it.enabled && it.blockCats.isNotEmpty() && LocalDate.ofEpochDay(r.day).dayOfWeek.value in it.days && it.from < it.to }.firstOrNull()?.let { p ->
            val a = dayStart(r.day) + p.from * 60_000L; val b = dayStart(r.day) + p.to * 60_000L
            val n = r.sessions.count { it.start in a until b }
            val week = (r.day - 6..r.day).mapNotNull { d -> Store.report(d)?.let { rr -> rr.sessions.count { it.start in dayStart(d) + p.from * 60_000L until dayStart(d) + p.to * 60_000L } } }.filter { it > 0 }
            if (n > 0) out += "${p.name} saatlerinde telefonu **$n kez** açtın" + if (week.size >= 3 && n <= week.min()) " — haftanın en iyisi." else "."
        }
        r.intents.maxByOrNull { it.value }?.takeIf { it.value >= 2 }?.let { (k, v) -> out += "${intentWhy(k)} **$v kez** uygulama açtın." }
        val trig = r.triggers.maxByOrNull { it.value }
        if (trig != null && trig.value >= 3) out += "${Apps.label(ctx, trig.key)} bildirimleri ${trig.value} açılışı tetikledi."
        val g = Trend.gainedMonth()
        if (g >= 3_600_000L) out += "Bu ay **${Fmt.dur(g)}** kazandın ${Trend.equivalent(g)}."
        return out
    }
    fun intentWhy(k: String) = when (k) { "bored" -> "Sıkıldığın için"; "msg" -> "Mesajlara bakmak için"; "search" -> "Bir şey aramak için"; "habit" -> "Alışkanlıkla"; else -> "Bir amaçla" }
    val INTENTS = listOf("msg" to "💬 Mesajlara bakacağım", "bored" to "😶 Sıkıldım", "search" to "🔎 Bir şey arıyorum", "habit" to "🔁 Alışkanlık")
}

fun Fmt.dowShort(iso: Int) = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")[(iso - 1).coerceIn(0, 6)]
