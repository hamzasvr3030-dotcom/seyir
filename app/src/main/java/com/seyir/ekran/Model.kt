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

@Serializable data class AppUse(val pkg: String, val ms: Long, val launches: Int, val notifs: Int = 0)
@Serializable data class Session(val start: Long, val end: Long, val top: String? = null) { val ms get() = end - start }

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
) {
    val longest: Session? get() = sessions.maxByOrNull { it.ms }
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
) { val empty get() = limitMin == 0 && !pause && !focus && !bedtime }

@Serializable data class FocusLog(val start: Long, val planned: Int, val actual: Int, val blocked: Int)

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
    val pauseSec: Int = 6,
    val bedtimeOn: Boolean = false,
    val bedFrom: Int = 23 * 60,
    val bedTo: Int = 7 * 60,
    val unlockGoal: Int = 0,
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
    fun countNotif(pkg: String) = update { d -> val x = daily(d); d.copy(daily = x.copy(notifs = x.notifs + (pkg to (x.notifs[pkg] ?: 0) + 1))) }
    fun countBlock(pkg: String, pause: Boolean) = update { d ->
        val x = daily(d)
        val nd = if (pause) x.copy(pauses = x.pauses + (pkg to (x.pauses[pkg] ?: 0) + 1)) else x.copy(blocked = x.blocked + (pkg to (x.blocked[pkg] ?: 0) + 1))
        d.copy(daily = nd, focusBlocked = if (!pause && d.focusUntil > now()) d.focusBlocked + 1 else d.focusBlocked)
    }
    fun grantExtra(pkg: String) = update { d -> val x = daily(d); d.copy(daily = x.copy(extra = x.extra + (pkg to (x.extra[pkg] ?: 0) + 1))) }
    fun extraUsed(pkg: String) = data.daily.takeIf { it.day == today() }?.extra?.get(pkg) ?: 0
    fun warn(key: String): Boolean {
        if (data.daily.day == today() && key in data.daily.warned) return false
        update { d -> val x = daily(d); d.copy(daily = x.copy(warned = x.warned + key)) }; return true
    }

    // ---------- odak ----------
    val focusActive get() = data.focusUntil > now()
    fun startFocus(min: Int) = update { it.copy(focusStart = now(), focusUntil = now() + min * 60_000L, focusPlanned = min, focusBlocked = 0) }
    fun endFocus() = update { d ->
        if (d.focusStart == 0L) return@update d
        val actual = ((minOf(now(), d.focusUntil) - d.focusStart) / 60_000).toInt().coerceAtLeast(0)
        d.copy(focusUntil = 0, focusStart = 0, focusLogs = (d.focusLogs + FocusLog(d.focusStart, d.focusPlanned, actual, d.focusBlocked)).takeLast(500))
    }

    fun bedtimeActive(): Boolean {
        val s = s; if (!s.bedtimeOn || now() < data.bedSnoozeUntil) return false
        val m = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
        return if (s.bedFrom <= s.bedTo) m in s.bedFrom until s.bedTo else m >= s.bedFrom || m < s.bedTo
    }

    fun focusMinOn(day: Long) = data.focusLogs.filter { dayOf(it.start) == day }.sumOf { it.actual } +
        (if (data.focusStart > 0 && dayOf(data.focusStart) == day) ((minOf(now(), data.focusUntil) - data.focusStart) / 60_000).toInt() else 0)

    fun export(): String = SJson.encodeToString(SeyirData.serializer(), data)
}
