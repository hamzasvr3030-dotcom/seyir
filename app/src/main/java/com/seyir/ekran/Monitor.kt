package com.seyir.ekran

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.ZoneId

class SeyirApp : Application() {
    override fun onCreate() { super.onCreate(); Store.init(this); Notif.channels(this) }
}

// ============================ Bildirimler ============================
object Notif {
    const val LIVE = "live"; const val ALERT = "alert"; const val REPORT = "report"
    const val ID_LIVE = 1; const val ID_REPORT = 2; const val ID_BREAK = 3; const val ID_GOAL = 4; const val ID_LIMIT = 5

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(LIVE, "Canlı özet", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel(ALERT, "Limit ve mola uyarıları", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(REPORT, "Günlük analiz", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun openApp(ctx: Context, tab: Int = 0, day: Long? = null): PendingIntent = PendingIntent.getActivity(ctx, 10 + tab + (day?.toInt() ?: 0) % 1000,
        Intent(ctx, MainActivity::class.java).putExtra("tab", tab).apply { day?.let { putExtra("day", it) } }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun live(ctx: Context, r: DayReport?): android.app.Notification {
        val s = Store.s
        val title = if (Store.focusActive) "🎯 Odak modu · ${((Store.data.focusUntil - now()) / 60_000 + 1)} dk kaldı"
            else if (r == null) "Seyir izliyor" else "Bugün ${Fmt.dur(r.screenMs)}" + if (s.goalMin > 0) " · hedefin %${(r.screenMs * 100 / (s.goalMin * 60_000L)).coerceAtMost(999)}" else ""
        val text = r?.let { "${it.unlocks} kilit açma" + (it.apps.firstOrNull()?.let { a -> " · en çok ${Apps.label(ctx, a.pkg)} ${Fmt.dur(a.ms)}" } ?: "") } ?: "Ekran kapandığında günün analizi yazılır"
        return NotificationCompat.Builder(ctx, LIVE).setSmallIcon(R.drawable.ic_notif).setContentTitle(title).setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false).setContentIntent(openApp(ctx))
            .setPriority(NotificationCompat.PRIORITY_MIN).setColor(0xFF2DD4BF.toInt()).build()
    }

    fun post(ctx: Context, id: Int, ch: String, title: String, text: String, tab: Int = 0, day: Long? = null) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val n = NotificationCompat.Builder(ctx, ch).setSmallIcon(R.drawable.ic_notif).setContentTitle(title).setContentText(text.replace("**", "").lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.replace("**", ""))).setAutoCancel(true).setContentIntent(openApp(ctx, tab, day)).setColor(0xFF2DD4BF.toInt()).build()
        runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }
    }
}

// ============================ Rapor yazımı ============================
object Reports {
    /** Günün raporunu yeniden hesaplar, yorumunu yazar ve kaydeder. */
    fun refresh(ctx: Context, day: Long = today()): DayReport? {
        if (!hasUsageAccess(ctx)) return null
        val daily = Store.data.daily.takeIf { it.day == day }
        val base = Analyzer.compute(ctx, day, daily)
        val old = Store.report(day)
        // gün değişiminden sonra yazılan raporlarda sayaçlar kaybolmasın
        val merged = if (daily == null && old != null) base.copy(notifs = old.notifs, blocked = old.blocked, pauses = old.pauses,
            apps = base.apps.map { a -> a.copy(notifs = old.apps.firstOrNull { it.pkg == a.pkg }?.notifs ?: 0) }) else base
        val focus = Store.focusMinOn(day)
        val r = merged.copy(focusMin = focus, text = Insight.write(ctx, merged, Store.data.reports, Store.s, focus))
        Store.putReport(r)
        return r
    }

    /** Gün değiştiyse dünü kapat, sayaçları sıfırla; eksik günleri (son 7) doldur. */
    fun rollDay(ctx: Context): DayReport? {
        if (!hasUsageAccess(ctx)) return null
        val d = Store.data
        var closed: DayReport? = null
        if (d.daily.day != today()) {
            closed = refreshWith(ctx, d.daily.day, d.daily)
            Store.update { it.copy(daily = Daily()) }
        }
        for (x in today() - 7 until today()) { val r = Store.report(x); if (r == null || !r.final) refreshWith(ctx, x, null) }
        return closed
    }

    private fun refreshWith(ctx: Context, day: Long, daily: Daily?): DayReport? {
        val base = Analyzer.compute(ctx, day, daily)
        val old = Store.report(day)
        val m = if (daily == null && old != null) base.copy(notifs = old.notifs, blocked = old.blocked, pauses = old.pauses) else base
        if (m.screenMs == 0L && old == null) return null
        val focus = Store.focusMinOn(day)
        val r = m.copy(focusMin = focus, text = Insight.write(ctx, m, Store.data.reports, Store.s, focus))
        Store.putReport(r); return r
    }

    fun scheduleDaily(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, 50, Intent(ctx, ReportReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        am.cancel(pi)
        if (!Store.s.reportNotif) return
        val m = Store.s.reportAt
        var t = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + m * 60_000L
        if (t <= now()) t += 86_400_000L
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi) }
    }
}

class ReportReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Store.init(ctx)
        val p = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                Reports.rollDay(ctx)
                Reports.refresh(ctx)?.let { r -> Notif.post(ctx, Notif.ID_REPORT, Notif.REPORT, "Günün analizi · ${Fmt.dur(r.screenMs)}", r.text, 0, r.day) }
                Reports.scheduleDaily(ctx)
            } finally { p.finish() }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) { Store.init(ctx); Reports.scheduleDaily(ctx); MonitorService.start(ctx) }
}

// ============================ Bekçi: ön plan uygulaması ve kurallar ============================
enum class Reason { LIMIT, FOCUS, BEDTIME, PAUSE }

object Guard {
    @Volatile var fg: String? = null
    private var lastQ = 0L
    /** duraklamadan geçilen uygulama (öne başka uygulama gelene kadar geçerli) */
    @Volatile var pass: String? = null
    private var lastBlockAt = 0L; private var lastBlockPkg: String? = null
    var screenSince = 0L; var breakSent = false

    fun reset() { fg = null; lastQ = 0; breakSent = false }

    fun poll(ctx: Context): String? {
        val um = ctx.getSystemService(UsageStatsManager::class.java) ?: return fg
        val t = now(); val from = if (lastQ == 0L) t - 15 * 60_000 else lastQ - 3000
        val q = um.queryEvents(from, t) ?: return fg
        val e = UsageEvents.Event()
        while (q.hasNextEvent()) { q.getNextEvent(e); if (e.eventType == Analyzer.RESUMED) fg = e.packageName }
        lastQ = t
        return fg
    }

    fun reasonFor(ctx: Context, pkg: String): Reason? {
        if (pkg == ctx.packageName || Apps.ignored(ctx, pkg)) return null
        val r = Store.rule(pkg) ?: return null
        if (Store.focusActive && r.focus) return Reason.FOCUS
        if (r.bedtime && Store.bedtimeActive()) return Reason.BEDTIME
        if (r.limitMin > 0 && used(ctx, pkg) >= allowed(pkg)) return Reason.LIMIT
        if (r.pause && pass != pkg) return Reason.PAUSE
        return null
    }

    fun allowed(pkg: String): Long { val r = Store.rule(pkg) ?: return Long.MAX_VALUE; return r.limitMin * 60_000L + Store.extraUsed(pkg) * 5 * 60_000L }
    fun used(ctx: Context, pkg: String) = Analyzer.todayUse(ctx)[pkg] ?: 0L

    fun tick(ctx: Context) {
        val pkg = poll(ctx) ?: return
        if (pkg == ctx.packageName) return
        if (Apps.ignored(ctx, pkg)) { pass = null; return }
        if (pass != null && pass != pkg) pass = null
        val reason = reasonFor(ctx, pkg)
        if (reason != null) {
            val t = now()
            if (lastBlockPkg == pkg && t - lastBlockAt < 2500) return
            lastBlockAt = t; lastBlockPkg = pkg
            Store.countBlock(pkg, reason == Reason.PAUSE)
            runCatching { ctx.startActivity(Intent(ctx, BlockActivity::class.java).putExtra("pkg", pkg).putExtra("reason", reason.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }
            return
        }
        // limit uyarısı: son 5 dakika
        Store.rule(pkg)?.takeIf { it.limitMin > 0 }?.let {
            val left = allowed(pkg) - used(ctx, pkg)
            if (left in 1..5 * 60_000L && Store.warn("$pkg:5")) Notif.post(ctx, Notif.ID_LIMIT, Notif.ALERT, "${Apps.label(ctx, pkg)}: ${Fmt.dur(left)} kaldı", "Bugünkü ${it.limitMin} dakikalık limitine yaklaştın.", 1)
        }
        // mola hatırlatması
        val bm = Store.s.breakMin
        if (bm > 0 && !breakSent && screenSince > 0 && now() - screenSince > bm * 60_000L) {
            breakSent = true
            Notif.post(ctx, Notif.ID_BREAK, Notif.ALERT, "$bm dakikadır ekrandasın 👀", "Kısa bir mola: 20 saniye boyunca uzağa bak, omuzlarını gevşet, biraz su iç.")
        }
    }
}

// ============================ İzleme servisi ============================
class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    @Volatile private var screenOn = true

    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> { screenOn = false; Guard.reset(); Guard.pass = null; scope.launch { onScreenOff() } }
                Intent.ACTION_SCREEN_ON -> { screenOn = true; Guard.screenSince = now(); Guard.breakSent = false; scope.launch { onScreenOn() } }
                Intent.ACTION_USER_PRESENT -> { if (Guard.screenSince == 0L) Guard.screenSince = now() }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Store.init(this); Notif.channels(this)
        ServiceCompat.startForeground(this, Notif.ID_LIVE, Notif.live(this, Store.report(today())),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        ContextCompat.registerReceiver(this, rx, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) }, ContextCompat.RECEIVER_NOT_EXPORTED)
        screenOn = getSystemService(PowerManager::class.java).isInteractive
        Guard.screenSince = now()
        loop = scope.launch {
            var n = 0
            while (isActive) {
                if (screenOn && hasUsageAccess(this@MonitorService)) runCatching { Guard.tick(this@MonitorService) }
                if (screenOn && ++n % 40 == 0) runCatching { updateLive(Reports.refresh(this@MonitorService)) } // ~1 dk
                delay(1500)
            }
        }
        scope.launch { runCatching { Reports.rollDay(this@MonitorService); updateLive(Reports.refresh(this@MonitorService)) } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "refresh") scope.launch { runCatching { updateLive(Reports.refresh(this@MonitorService)) } }
        return START_STICKY
    }

    private fun updateLive(r: DayReport?) {
        if (Store.s.liveNotif || Build.VERSION.SDK_INT < 33) runCatching { NotificationManagerCompat.from(this).notify(Notif.ID_LIVE, Notif.live(this, r)) }
        SeyirWidget.updateAll(this)
    }

    private fun onScreenOff() {
        if (Store.focusActive.not() && Store.data.focusStart > 0) Store.endFocus()
        val r = Reports.refresh(this) ?: return
        updateLive(r)
        val g = Store.s.goalMin
        if (g > 0 && r.screenMs > g * 60_000L && Store.warn("goal")) Notif.post(this, Notif.ID_GOAL, Notif.ALERT, "Günlük hedefini aştın", "Bugün ${Fmt.dur(r.screenMs)} ekrandaydın (hedef ${Fmt.dur(g * 60_000L)}). Kalan saatleri ekransız geçirmeye ne dersin?")
    }

    private fun onScreenOn() {
        val closed = Reports.rollDay(this)
        if (closed != null && Store.s.reportNotif) Notif.post(this, Notif.ID_REPORT, Notif.REPORT, "Dünün analizi · ${Fmt.dur(closed.screenMs)}", closed.text, 2, closed.day)
        if (Store.data.focusStart > 0 && !Store.focusActive) {
            Store.endFocus(); Notif.post(this, Notif.ID_BREAK, Notif.ALERT, "Odak oturumu bitti 🎯", "Tebrikler! Engellenen uygulamalar yeniden açık.", 1)
        }
    }

    override fun onDestroy() { runCatching { unregisterReceiver(rx) }; scope.cancel(); super.onDestroy() }

    companion object {
        fun start(ctx: Context) {
            if (!Store.s.monitor || !hasUsageAccess(ctx)) return
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, MonitorService::class.java)) }
        }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, MonitorService::class.java)) }
        fun refresh(ctx: Context) { if (Store.s.monitor && hasUsageAccess(ctx)) runCatching { ctx.startService(Intent(ctx, MonitorService::class.java).setAction("refresh")) } }
    }
}

// ============================ Bildirim sayacı ============================
class NotifCounter : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        Store.init(this)
        if (sbn.isOngoing || sbn.packageName == packageName) return
        if (sbn.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0) return
        Store.countNotif(sbn.packageName)
    }
}

fun notifAccess(ctx: Context): Boolean = AndroidSettings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")?.contains(ctx.packageName) == true

// ============================ Widget ============================
class SeyirWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) { Store.init(ctx); ids.forEach { mgr.updateAppWidget(it, views(ctx)) } }
    companion object {
        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, SeyirWidget::class.java))
            if (ids.isNotEmpty()) { val v = views(ctx); ids.forEach { mgr.updateAppWidget(it, v) } }
        }
        fun views(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            val r = Store.report(today()); val g = Store.s.goalMin * 60_000L
            v.setTextViewText(R.id.w_time, Fmt.dur(r?.screenMs ?: 0))
            v.setTextViewText(R.id.w_sub, "${r?.unlocks ?: 0} kilit açma" + if (Store.focusActive) " · 🎯 odak" else "")
            v.setProgressBar(R.id.w_bar, 100, if (g > 0) ((r?.screenMs ?: 0) * 100 / g).toInt().coerceAtMost(100) else 0, false)
            v.setTextViewText(R.id.w_top, r?.apps?.take(2)?.joinToString("  ·  ") { "${Apps.label(ctx, it.pkg)} ${Fmt.short(it.ms)}" } ?: "Henüz kullanım yok")
            v.setOnClickPendingIntent(R.id.w_root, Notif.openApp(ctx))
            return v
        }
    }
}
