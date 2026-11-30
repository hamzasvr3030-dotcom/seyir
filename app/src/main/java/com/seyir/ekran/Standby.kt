package com.seyir.ekran

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

// ============================ Adım sayar ============================
/**
 * Telefonun adım sensörü (TYPE_STEP_COUNTER) açılıştan beri toplam adımı verir.
 * Her olayda bir öncekiyle farkı alınıp o günün sayacına eklenir; yeniden başlatmada
 * toplam sıfırlandığı için fark negatif çıkarsa yeni toplam kullanılır.
 */
object Steps : SensorEventListener {
    private const val PREF = "steps"
    private var registered = false
    var today by mutableIntStateOf(0); private set

    fun permitted(c: Context) = Build.VERSION.SDK_INT < 29 ||
        c.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    fun available(c: Context) = c.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

    private lateinit var app: Context

    @Synchronized fun start(c: Context) {
        app = c.applicationContext
        today = of(app, today())
        if (registered || !permitted(app)) return
        val sm = app.getSystemService(SensorManager::class.java) ?: return
        val s = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return
        registered = sm.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL, 60_000_000)
    }

    @Synchronized fun stop() {
        if (!registered || !::app.isInitialized) return
        app.getSystemService(SensorManager::class.java)?.unregisterListener(this); registered = false
    }

    fun of(c: Context, day: Long) = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt("d$day", 0)

    /** Hedefe art arda ulaşılan gün sayısı (bugün henüz ulaşılmadıysa dünden geriye sayılır). */
    fun streak(c: Context): Int {
        val goal = Store.s.stepGoal.coerceAtLeast(1000)
        var d = today(); if (of(c, d) < goal) d--
        var n = 0
        while (n < 400 && of(c, d) >= goal) { n++; d-- }
        return n
    }

    /** En uzun seri (kalıcı). */
    fun best(c: Context): Int {
        val p = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val b = maxOf(p.getInt("best", 0), streak(c))
        if (b != p.getInt("best", 0)) p.edit().putInt("best", b).apply()
        return b
    }

    fun reachedToday(c: Context) = of(c, today()) >= Store.s.stepGoal.coerceAtLeast(1000)

    /** Bildirim metni için kısa özet: "👣 4.231 · 🔥 3" */
    fun short(c: Context): String? {
        if (!permitted(c) || !available(c)) return null
        val st = streak(c)
        return "👣 " + "%,d".format(Locale("tr"), of(c, today())) + if (st > 0) " · 🔥 $st" else ""
    }

    @Volatile private var lastLive = 0L
    fun week(c: Context): List<Int> = (today() - 6..today()).map { of(c, it) }

    override fun onSensorChanged(e: SensorEvent) {
        val total = e.values.firstOrNull()?.toLong() ?: return
        val p = app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val last = p.getLong("last", -1)
        val day = today()
        var delta = if (last < 0) 0 else total - last
        if (delta < 0) delta = total            // telefon yeniden başlamış
        if (delta > 30_000) delta = 0           // anlamsız sıçrama
        val before = p.getInt("d$day", 0)
        val n = before + delta.toInt()
        p.edit().putLong("last", total).putInt("d$day", n).apply {
            p.all.keys.filter { it.startsWith("d") && (it.drop(1).toLongOrNull() ?: day) < day - 60 }.forEach { remove(it) }
        }.apply()
        today = n
        val goal = Store.s.stepGoal.coerceAtLeast(1000)
        if (before < goal && n >= goal && p.getLong("notified", -1) != day) {
            p.edit().putLong("notified", day).apply()
            val st = streak(app); val best = best(app)
            Notif.post(app, 41, Notif.ALERT, "🎉 Adım hedefine ulaştın: ${"%,d".format(Locale("tr"), n)}",
                if (st > 1) "🔥 $st gündür serini sürdürüyorsun" + (if (st >= best) " — en uzun serin!" else " · en iyi: $best gün") else "Yeni bir seri başladı. Yarın da devam!")
        }
        // Canlı bildirimdeki adım sayısını en fazla dakikada bir tazele
        val now = System.currentTimeMillis()
        if (now - lastLive > 60_000) {
            lastLive = now
            runCatching { androidx.core.app.NotificationManagerCompat.from(app).notify(Notif.ID_LIVE, Notif.live(app, Store.report(day))) }
        }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}

// ============================ Bekleme ekranı ============================
object Standby {
    const val OFF = 0; const val CHARGING = 1; const val ALWAYS = 2
    /** Bu kilit döneminde zaten gösterildi mi? (Güç tuşuyla kapatınca tekrar açılmasın.) */
    @Volatile var shownThisLock = false

    fun battery(c: Context): Pair<Int, Boolean> {
        val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val sc = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val pct = if (lvl >= 0 && sc > 0) lvl * 100 / sc else -1
        return pct to (st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL)
    }

    fun onScreenOff(c: Context) {
        val mode = Store.s.standby
        if (mode == OFF || shownThisLock) return
        if (mode == CHARGING && !battery(c).second) return
        shownThisLock = true
        // Ekran kapanırken hemen başlatılınca MIUI ekranı yakmıyor; kısa gecikmeyle başlat ve uyandır.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            wake(c)
            runCatching {
                c.startActivity(Intent(c, StandbyActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
            }
        }, 900)
    }

    fun onUnlock() { shownThisLock = false }

    /** Ekranı yakar (kısa süreli uyandırma kilidi). */
    @Suppress("DEPRECATION")
    fun wake(c: Context) = runCatching {
        val pm = c.getSystemService(android.os.PowerManager::class.java)
        pm.newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "seyir:standby").acquire(4000)
    }

    fun label(mode: Int) = when (mode) { CHARGING -> "Şarjdayken"; ALWAYS -> "Her zaman"; else -> "Kapalı" }
}

class StandbyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        Steps.start(this)
        Standby.wake(this)
        setContent { SeyirTheme { StandbyUi(this) { finish() } } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); Standby.wake(this) }

    /** Şarjdayken ekran açık kalır; gece parlaklık kısılır. */
    fun applyPower(charging: Boolean, night: Boolean) {
        if (charging) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = if (night) 0.04f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
    }
}

private val TRL = Locale("tr")

// Premium yeşil palet
private object G {
    val Bg = Color(0xFF030806)
    val Glow = Color(0xFF0E3B2A)
    val Glass = Color(0x1410B981)
    val Edge = Color(0x2934D399)
    val Emerald = Color(0xFF34D399)
    val Mint = Color(0xFF6EE7B7)
    val Lime = Color(0xFFBEF264)
    val Ink = Color(0xFFECFDF5)
    val Sub = Color(0xFF7FA796)
    val Track = Color(0xFF0F241B)
}

@Composable
private fun StandbyUi(act: StandbyActivity, close: () -> Unit) {
    var nowT by remember { mutableStateOf(LocalDateTime.now()) }
    var batt by remember { mutableStateOf(Standby.battery(act)) }
    var rep by remember { mutableStateOf(Store.report(today())) }
    LaunchedEffect(Unit) {
        var n = 0
        while (true) {
            nowT = LocalDateTime.now()
            if (n % 20 == 0) {
                batt = Standby.battery(act); rep = Store.report(today())
                act.applyPower(batt.second, nowT.hour >= 23 || nowT.hour < 6)
            }
            n++; delay(1000)
        }
    }
    val night = nowT.hour >= 23 || nowT.hour < 6
    // Gece: göz yormayan kısık kırmızı
    val ink = if (night) Color(0xFFB45353) else G.Ink
    val sub = if (night) Color(0xFF6E3333) else G.Sub
    val a1 = if (night) Color(0xFF7F2A2A) else G.Emerald
    val a2 = if (night) Color(0xFFA33A3A) else G.Lime
    val glass = if (night) Color(0x0FFF4444) else G.Glass
    val edge = if (night) Color(0x22FF5555) else G.Edge
    val goal = Goal.ms()
    val used = rep?.screenMs ?: 0L
    val steps = Steps.today
    val stepGoal = Store.s.stepGoal.coerceAtLeast(1000)
    val (pct, ch) = batt

    Box(
        Modifier.fillMaxSize().background(G.Bg)
            .background(Brush.radialGradient(
                listOf(if (night) Color(0x22FF2222) else G.Glow.copy(alpha = 0.55f), Color.Transparent),
                center = Offset(260f, 220f), radius = 1400f))
            .clickable(remember { MutableInteractionSource() }, null) { close() }
            .padding(horizontal = 26.dp, vertical = 18.dp),
    ) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            // Saat ve pil
            Column(Modifier.weight(1.2f)) {
                Text("%02d:%02d".format(nowT.hour, nowT.minute), color = ink, fontSize = 104.sp, fontWeight = FontWeight.Light,
                    lineHeight = 104.sp, letterSpacing = (-3).sp)
                Text(nowT.dayOfWeek.getDisplayName(TextStyle.FULL, TRL).uppercase(TRL) + "  ·  " + "${nowT.dayOfMonth} ${nowT.month.getDisplayName(TextStyle.FULL, TRL)}",
                    color = a1, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                Spacer(Modifier.height(18.dp))
                Glass(glass, edge) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (ch) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd, null,
                            tint = if (pct in 0..20 && !ch) C.Red else a1, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (pct >= 0) "%$pct" else "Pil", color = ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(8.dp))
                        Text(if (ch) "şarj oluyor" else "pil", color = sub, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(G.Track)) {
                        Box(Modifier.fillMaxWidth(pct.coerceIn(0, 100) / 100f).fillMaxHeight().clip(RoundedCornerShape(3.dp))
                            .background(Brush.horizontalGradient(if (pct in 0..20 && !ch) listOf(C.Red, C.Amber) else listOf(a1, a2))))
                    }
                }
            }
            // Ekran süresi
            Glass(glass, edge, Modifier.weight(1.45f)) {
                Text("EKRAN SÜRESİ", color = sub, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(Fmt.dur(used), color = ink, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(10.dp))
                    if (goal > 0) Text(if (used <= goal) "${Fmt.dur(goal - used)} kaldı" else "+${Fmt.dur(used - goal)}",
                        color = if (used <= goal) a1 else C.Red, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
                }
                Spacer(Modifier.height(10.dp))
                Bars(rep?.hourly ?: List(24) { 0L }, nowT.hour, a1, Modifier.fillMaxWidth().height(96.dp))
                Row(Modifier.fillMaxWidth().padding(top = 4.dp)) { listOf("00", "06", "12", "18").forEach { Text(it, color = sub, fontSize = 10.sp, modifier = Modifier.weight(1f)) } }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Stat("${rep?.unlocks ?: 0}", "kilit açma", ink, sub)
                    Stat("${rep?.notifs ?: 0}", "bildirim", ink, sub)
                    (rep?.score ?: -1).takeIf { it >= 0 }?.let { Stat("$it", "odak", a1, sub) }
                }
            }
            // Adımlar
            Column(Modifier.weight(0.95f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (Steps.permitted(act) && Steps.available(act)) {
                    Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
                        GradientRing((steps.toFloat() / stepGoal).coerceIn(0f, 1f), a1, a2, Modifier.fillMaxSize())
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.DirectionsWalk, null, tint = a1, modifier = Modifier.size(18.dp))
                            Text("%,d".format(TRL, steps), color = ink, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                            Text("adım", color = sub, fontSize = 12.sp)
                        }
                    }
                    Text("hedef ${"%,d".format(TRL, stepGoal)}  ·  %${(steps * 100 / stepGoal).coerceAtMost(999)}", color = sub, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                    val st = remember(steps) { Steps.streak(act) }
                    if (st > 0) Text("🔥 $st gün seri", color = a2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                } else Text("Adım sayar için Seyir'i aç ve izin ver", color = sub, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun Glass(fill: Color, edge: Color, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.clip(RoundedCornerShape(22.dp)).background(fill)
        .border(1.dp, edge, RoundedCornerShape(22.dp)).padding(horizontal = 18.dp, vertical = 14.dp), content = content)

@Composable
private fun Stat(v: String, l: String, ink: Color, sub: Color) = Column {
    Text(v, color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    Text(l, color = sub, fontSize = 10.sp)
}

@Composable
private fun Bars(values: List<Long>, now: Int, a1: Color, modifier: Modifier) {
    val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    Canvas(modifier) {
        val n = values.size.coerceAtLeast(1); val slot = size.width / n; val w = slot * 0.62f
        values.forEachIndexed { i, v ->
            val h = (v.toFloat() / max * size.height).coerceAtLeast(3f)
            val x = i * slot + (slot - w) / 2
            val brush = if (i == now) Brush.verticalGradient(listOf(G.Lime, G.Mint), startY = size.height - h, endY = size.height)
                else Brush.verticalGradient(listOf(a1, a1.copy(alpha = 0.25f)), startY = size.height - h, endY = size.height)
            drawRoundRect(brush, Offset(x, size.height - h), Size(w, h), CornerRadius(w / 2, w / 2))
        }
    }
}

@Composable
private fun GradientRing(p: Float, a1: Color, a2: Color, modifier: Modifier) =
    Canvas(modifier) {
        val st = 12.dp.toPx(); val inset = st / 2
        val sz = Size(size.width - st, size.height - st)
        val tl = Offset(inset, inset)
        drawArc(G.Track, 0f, 360f, false, tl, sz, style = Stroke(st))
        if (p > 0f) drawArc(Brush.sweepGradient(listOf(a1, a2, a1)), -90f, 360f * p, false, tl, sz, style = Stroke(st, cap = StrokeCap.Round))
    }
