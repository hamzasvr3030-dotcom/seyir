package com.seyir.ekran

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors

fun today(): Long = LocalDate.now().toEpochDay()
fun now(): Long = System.currentTimeMillis()
fun dayStart(day: Long): Long = LocalDate.ofEpochDay(day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
fun dayOf(ms: Long): Long = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
fun minuteOfDay(ms: Long = now()): Int = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime().let { it.hour * 60 + it.minute }

@Serializable data class AppUse(val pkg: String, val ms: Long, val launches: Int, val notifs: Int = 0)
@Serializable data class Session(val start: Long, val end: Long, val top: String? = null) { val ms get() = end - start }
/** Arka arkaya geçilen dikkat dağıtıcı uygulama zinciri. */
@Serializable data class Spiral(val start: Long, val end: Long, val chain: List<String>) { val ms get() = end - start }
@Serializable data class NotifEv(val t: Long, val pkg: String)

@Serializable
data class DayReport(
    val day: Long,
    /** ekranın açık kaldığı süre */
    val screenMs: Long = 0,
    /** uygulamalarda geçen süre (ana ekran hariç) */
    val appMs: Long = 0,
    val unlocks: Int = 0,
    val pickups: Int = 0,
    val sessions: List<Session> = emptyList(),
    val apps: List<AppUse> = emptyList(),
    val hourly: List<Long> = List(24) { 0L },
    val nightMs: Long = 0,
    val firstUse: Long? = null,
    val lastUse: Long? = null,
    val notifs: Int = 0,
    val blocked: Int = 0,
    val pauses: Int = 0,
    val focusMin: Int = 0,
    val text: String = "",
    val updated: Long = 0,
    val final: Boolean = false,
    // 2.0
    val spirals: List<Spiral> = emptyList(),
    /** paket → bildirimden sonraki 10 sn içinde yapılan açılış sayısı */
    val triggers: Map<String, Int> = emptyMap(),
    /** niyet → sayısı (duraklama ekranında seçilen) */
    val intents: Map<String, Int> = emptyMap(),
    val score: Int = -1,
    val goalMin: Int = 0,
) {
    val longest: Session? get() = sessions.maxByOrNull { it.ms }
    val launches: Int get() = apps.sumOf { it.launches }
    val triggered: Int get() = triggers.values.sum()
    val spiralMs: Long get() = spirals.sumOf { it.ms }
}

@Serializable
data class AppRule(
    val pkg: String,
    /** günlük limit (dk), 0 = yok */
    val limitMin: Int = 0,
    /** açmadan önce bilinçli duraklama */
    val pause: Boolean = false,
    /** odak modunda engellenir */
    val focus: Boolean = false,
    /** uyku vaktinde engellenir */
    val bedtime: Boolean = false,
    /** günlük en fazla açılış, 0 = yok */
    val openLimit: Int = 0,
) { val empty get() = limitMin == 0 && !pause && !focus && !bedtime && openLimit == 0 }

/** Açık Defter'in gönderdiği çalışma bloğu (epoch ms). */
@Serializable data class PlanBlock(val start: Long, val end: Long, val title: String)

@Serializable data class FocusLog(val start: Long, val planned: Int, val actual: Int, val blocked: Int, val source: String = "")

/** Bağlama duyarlı profil: saat, gün ve Wi-Fi ağına göre kendiliğinden devreye girer. */
@Serializable
data class Profile(
    val id: Long,
    val name: String,
    val emoji: String,
    /** 1 = Pazartesi … 7 = Pazar */
    val days: List<Int> = (1..7).toList(),
    val from: Int = 9 * 60,
    val to: Int = 17 * 60,
    /** boş = her ağ; dolu = yalnızca bu Wi-Fi'ye bağlıyken */
    val ssid: String = "",
    val blockCats: List<String> = emptyList(),
    val blockPkgs: List<String> = emptyList(),
    val gray: Boolean = false,
    val enabled: Boolean = true,
)

@Serializable data class ChallengeRun(val id: String, val start: Long, val result: Int = 0 /* 0 sürüyor, 1 başarı, -1 bozuldu */, val ended: Long = 0)

@Serializable
data class Settings(
    val onboarded: Boolean = false,
    val monitor: Boolean = true,
    val goalMin: Int = 180,
    val reportAt: Int = 22 * 60 + 30,
    val reportNotif: Boolean = true,
    val breakMin: Int = 30,
    val liveNotif: Boolean = true,
    val strict: Boolean = false,
    val maxExtra: Int = 3,
    val pauseSec: Int = 12,
    val bedtimeOn: Boolean = false,
    val bedFrom: Int = 23 * 60,
    val bedTo: Int = 7 * 60,
    /** uyku vaktinden 30 dk önce ekranı griye çevir */
    val grayBed: Boolean = false,
    val unlockGoal: Int = 0,
    // 2.0
    val profiles: List<Profile> = emptyList(),
    /** kategori → günlük toplam limit (dk) */
    val catLimits: Map<String, Int> = emptyMap(),
    /** paket → kullanıcının seçtiği kategori */
    val catOf: Map<String, String> = emptyMap(),
    val taperOn: Boolean = false,
    val taperPct: Int = 10,
    val taperStart: Long = 0,
    val taperBase: Int = 180,
    val taperFloor: Int = 60,
    /** arkadaş kilidi: PIN'in tuzlu SHA-256 özeti; boş = kapalı */
    val friendPin: String = "",
    val friendSalt: String = "",
    /** paket → bildirimlerin susturulduğu son an */
    val muted: Map<String, Long> = emptyMap(),
    /** kazanılan zaman için başlangıç ortalaması (ms/gün) */
    val baselineMs: Long = 0,
    val rotaFocus: Boolean = true,
    val appLock: Boolean = false,
    val reduceMotion: Boolean = false,
    val ecoTheme: Boolean = true,
    /** Bekleme ekranı: 0 kapalı, 1 şarjdayken, 2 her zaman */
    val standby: Int = 1,
    val stepGoal: Int = 8000,
    /** Açık Defter'deki çalışma bloklarında odak modunu kendiliğinden başlat. */
    val studyFocus: Boolean = true,
    val stepsInNotif: Boolean = true,
)

/** Günlük sayaçlar (gün değişince rapora işlenip sıfırlanır). */
@Serializable
data class Daily(
    val day: Long = today(),
    val extra: Map<String, Int> = emptyMap(),
    val blocked: Map<String, Int> = emptyMap(),
    val pauses: Map<String, Int> = emptyMap(),
    val notifs: Map<String, Int> = emptyMap(),
    val warned: List<String> = emptyList(),
    // 2.0
    val notifLog: List<NotifEv> = emptyList(),
    val intents: Map<String, Int> = emptyMap(),
)

@Serializable
data class SeyirData(
    val settings: Settings = Settings(),
    val rules: List<AppRule> = emptyList(),
    val focusUntil: Long = 0,
    val focusStart: Long = 0,
    val focusPlanned: Int = 0,
    val focusBlocked: Int = 0,
    val focusLogs: List<FocusLog> = emptyList(),
    val bedSnoozeUntil: Long = 0,
    val daily: Daily = Daily(),
    val reports: List<DayReport> = emptyList(),
    // 2.0
    val focusSource: String = "",
    val challenges: List<ChallengeRun> = emptyList(),
    /** Seyir'in gri ekranı açıp açmadığı (kapatırken yalnızca kendi açtığını kapatır) */
    val grayByUs: Boolean = false,
    /** paket → ertelenmiş duraklama bitişi */
    val pauseSnooze: Map<String, Long> = emptyMap(),
    /** Açık Defter çalışma planı (yaklaşan bloklar) ve odağı başlatılmış blokların başlangıçları. */
    val studyPlan: List<PlanBlock> = emptyList(),
    val studyStarted: List<Long> = emptyList(),
)

val SJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

object Store {
    var data by mutableStateOf(SeyirData()); private set
    private lateinit var file: File
    private val io = Executors.newSingleThreadExecutor()
    val s get() = data.settings

    @Synchronized fun init(ctx: Context) {
        if (::file.isInitialized) return
        file = File(ctx.filesDir, "seyir.json")
        val bak = File(file.path + ".bak")
        data = listOf(file, bak).firstNotNullOfOrNull { f -> runCatching { SJson.decodeFromString(SeyirData.serializer(), f.readText()) }.getOrNull() } ?: SeyirData()
    }

    @Synchronized fun update(f: (SeyirData) -> SeyirData) {
        data = f(data)
        val snap = data
        io.execute { write(snap) }
    }

    /** Kasa geri yüklemesi: bütün veriyi değiştirir ve hemen diske yazar. */
    @Synchronized fun replace(d: SeyirData) { data = d; write(d) }

    private fun write(d: SeyirData) {
        runCatching {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(SJson.encodeToString(SeyirData.serializer(), d))
            if (file.exists()) file.copyTo(File(file.path + ".bak"), true)
            tmp.renameTo(file) || run { file.delete(); tmp.renameTo(file) }
        }
    }

    fun settings(f: (Settings) -> Settings) = update { it.copy(settings = f(it.settings)) }
    fun rule(pkg: String) = data.rules.firstOrNull { it.pkg == pkg }
    fun setRule(r: AppRule) = update { d -> d.copy(rules = (d.rules.filter { it.pkg != r.pkg } + r).filter { !it.empty }) }
    fun report(day: Long) = data.reports.firstOrNull { it.day == day }

    fun putReport(r: DayReport) = update { d ->
        val list = (d.reports.filter { it.day != r.day } + r).sortedBy { it.day }
        // 21 günden eski raporların oturum listesini kırp (dosya küçük kalsın)
        val cut = today() - 21
        d.copy(reports = list.map { if (it.day < cut && it.sessions.size > 0) it.copy(sessions = emptyList()) else it }.takeLast(800))
    }

    private fun daily(d: SeyirData) = if (d.daily.day == today()) d.daily else Daily()
    fun countNotif(pkg: String) = update { d -> val x = daily(d); d.copy(daily = x.copy(notifs = x.notifs + (pkg to (x.notifs[pkg] ?: 0) + 1), notifLog = (x.notifLog + NotifEv(now(), pkg)).takeLast(800))) }
    fun countBlock(pkg: String, pause: Boolean) = update { d ->
        val x = daily(d)
        val nd = if (pause) x.copy(pauses = x.pauses + (pkg to (x.pauses[pkg] ?: 0) + 1)) else x.copy(blocked = x.blocked + (pkg to (x.blocked[pkg] ?: 0) + 1))
        d.copy(daily = nd, focusBlocked = if (!pause && d.focusUntil > now()) d.focusBlocked + 1 else d.focusBlocked)
    }
    fun countIntent(k: String) = update { d -> val x = daily(d); d.copy(daily = x.copy(intents = x.intents + (k to (x.intents[k] ?: 0) + 1))) }
    fun grantExtra(key: String, n: Int = 1) = update { d -> val x = daily(d); d.copy(daily = x.copy(extra = x.extra + (key to (x.extra[key] ?: 0) + n))) }
    fun extraUsed(key: String) = data.daily.takeIf { it.day == today() }?.extra?.get(key) ?: 0
    /** Bugün bütün uygulamalarda kullanılan ek hak sayısı. */
    fun extraTotal() = data.daily.takeIf { it.day == today() }?.extra?.filterKeys { !it.startsWith("friend:") }?.values?.sum() ?: 0
    fun warn(key: String): Boolean {
        if (data.daily.day == today() && key in data.daily.warned) return false
        update { d -> val x = daily(d); d.copy(daily = x.copy(warned = x.warned + key)) }; return true
    }

    // ---------- odak ----------
    val focusActive get() = data.focusUntil > now()
    fun startFocus(min: Int, source: String = "") = update { it.copy(focusStart = now(), focusUntil = now() + min * 60_000L, focusPlanned = min, focusBlocked = 0, focusSource = source) }
    fun endFocus() = update { d ->
        if (d.focusStart == 0L) return@update d
        val actual = ((minOf(now(), d.focusUntil) - d.focusStart) / 60_000).toInt().coerceAtLeast(0)
        d.copy(focusUntil = 0, focusStart = 0, focusSource = "", focusLogs = (d.focusLogs + FocusLog(d.focusStart, d.focusPlanned, actual, d.focusBlocked, d.focusSource)).takeLast(500))
    }

    /** Şu an bir çalışma bloğundaysa ve odak yoksa odağı başlatır. Başlattıysa bloğu döner. */
    fun studyTick(): PlanBlock? {
        if (!s.studyFocus || focusActive) return null
        val t = now()
        val b = data.studyPlan.firstOrNull { t >= it.start && t < it.end - 60_000 && it.start !in data.studyStarted } ?: return null
        val min = ((b.end - t) / 60_000).toInt().coerceAtLeast(1)
        update { it.copy(focusStart = t, focusUntil = b.end, focusPlanned = min, focusBlocked = 0, focusSource = "Açık Defter · ${b.title}",
            studyStarted = (it.studyStarted + b.start).takeLast(300)) }
        return b
    }

    fun inWindow(from: Int, to: Int, m: Int = minuteOfDay()) = if (from <= to) m in from until to else m >= from || m < to

    fun bedtimeActive(): Boolean {
        val s = s; if (!s.bedtimeOn || now() < data.bedSnoozeUntil) return false
        return inWindow(s.bedFrom, s.bedTo)
    }

    fun focusMinOn(day: Long) = data.focusLogs.filter { dayOf(it.start) == day }.sumOf { it.actual } +
        (if (data.focusStart > 0 && dayOf(data.focusStart) == day) ((minOf(now(), data.focusUntil) - data.focusStart) / 60_000).toInt() else 0)

    fun export(): String = SJson.encodeToString(SeyirData.serializer(), data)
}
