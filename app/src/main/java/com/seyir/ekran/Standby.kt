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
    fun week(c: Context): List<Int> = (today() - 6..today()).map { of(c, it) }

    override fun onSensorChanged(e: SensorEvent) {
        val total = e.values.firstOrNull()?.toLong() ?: return
        val p = app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val last = p.getLong("last", -1)
        val day = today()
        var delta = if (last < 0) 0 else total - last
        if (delta < 0) delta = total            // telefon yeniden başlamış
        if (delta > 30_000) delta = 0           // anlamsız sıçrama
        val n = p.getInt("d$day", 0) + delta.toInt()
        p.edit().putLong("last", total).putInt("d$day", n).apply {
            p.all.keys.filter { it.startsWith("d") && (it.drop(1).toLongOrNull() ?: day) < day - 60 }.forEach { remove(it) }
        }.apply()
        today = n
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
        runCatching {
            c.startActivity(Intent(c, StandbyActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
        }
    }

    fun onUnlock() { shownThisLock = false }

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
        setContent { SeyirTheme { StandbyUi(this) { finish() } } }
    }

    /** Şarjdayken ekran açık kalır; gece parlaklık kısılır. */
    fun applyPower(charging: Boolean, night: Boolean) {
        if (charging) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = if (night) 0.04f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
    }
}

private val TRL = Locale("tr")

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
    val ink = if (night) Color(0xFFB45353) else C.Ink
    val sub = if (night) Color(0xFF7A3838) else C.Muted
    val accent = if (night) Color(0xFF9F3A3A) else C.Teal
    val goal = Goal.ms()
    val used = rep?.screenMs ?: 0L
    val steps = Steps.today
    val stepGoal = Store.s.stepGoal.coerceAtLeast(1000)

    Row(
        Modifier.fillMaxSize().background(Color.Black)
            .clickable(remember { MutableInteractionSource() }, null) { close() }
            .padding(horizontal = 28.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Saat, tarih, pil
        Column(Modifier.weight(1.25f)) {
            Text("%02d:%02d".format(nowT.hour, nowT.minute), color = ink, fontSize = 92.sp, fontWeight = FontWeight.Bold, lineHeight = 92.sp)
            Text("${nowT.dayOfMonth} ${nowT.month.getDisplayName(TextStyle.FULL, TRL)} ${nowT.dayOfWeek.getDisplayName(TextStyle.FULL, TRL)}",
                color = sub, fontSize = 18.sp)
            Spacer(Modifier.height(14.dp))
            val (pct, ch) = batt
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (ch) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd, null, tint = if (pct in 0..20 && !ch) C.Red else accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (pct >= 0) "%$pct" + if (ch) " · şarj oluyor" else "" else "Pil", color = ink, fontSize = 16.sp)
            }
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth(0.8f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(C.Surface2)) {
                Box(Modifier.fillMaxWidth((pct.coerceIn(0, 100)) / 100f).fillMaxHeight().background(if (pct in 0..20 && !ch) C.Red else accent))
            }
        }
        // Ekran süresi ve saatlik grafik
        Column(Modifier.weight(1.5f)) {
            Text("EKRAN SÜRESİ", color = sub, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Text(Fmt.dur(used), color = ink, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            if (goal > 0) Text(if (used <= goal) "hedefe ${Fmt.dur(goal - used)} kaldı" else "hedef ${Fmt.dur(used - goal)} aşıldı",
                color = if (used <= goal) sub else C.Red, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            val hourly = rep?.hourly ?: List(24) { 0L }
            Columns(hourly, List(24) { h -> if (h % 6 == 0) "$h" else "" }, accent, 110.dp, highlight = nowT.hour)
            Text("Kilit açma ${rep?.unlocks ?: 0} · Bildirim ${rep?.notifs ?: 0}" + ((rep?.score ?: -1).takeIf { it >= 0 }?.let { " · Odak $it" } ?: ""),
                color = sub, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
        // Adımlar
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            if (Steps.permitted(act) && Steps.available(act)) {
                Ring((steps.toFloat() / stepGoal).coerceIn(0f, 1f), 130.dp, 10.dp, if (night) accent else C.Lime) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.DirectionsWalk, null, tint = sub, modifier = Modifier.size(18.dp))
                        Text("%,d".format(TRL, steps), color = ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text("adım", color = sub, fontSize = 12.sp)
                    }
                }
                Text("hedef ${"%,d".format(TRL, stepGoal)}", color = sub, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            } else Text("Adım sayar için Seyir'i aç ve izin ver", color = sub, fontSize = 13.sp)
        }
    }
}
