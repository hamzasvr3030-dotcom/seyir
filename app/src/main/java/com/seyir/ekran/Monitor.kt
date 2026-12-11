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
    override fun onCreate() {
        super.onCreate(); Store.init(this); Notif.channels(this)
        kopru.sync.Kopru.init(this) { listOf(KopruSeyir(this), KopruSeyirFocus()) }
        kopru.sync.Kopru.poke(this, 30_000)
        // Kasa SDK: çökme raporu, açılış testi ve şifreli veri yedeği
        kasa.sdk.KasaSdk.init(this,
            backup = { out -> out.write(Store.export().toByteArray()) },
            restore = { inp -> Store.replace(SJson.decodeFromString(SeyirData.serializer(), inp.readBytes().decodeToString())) })
    }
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
        val g = Goal.current(s)
        val prof = runCatching { Profiles.active(ctx) }.getOrNull()
        val title = if (Store.focusActive) "🎯 Odak modu · ${((Store.data.focusUntil - now()) / 60_000 + 1)} dk kaldı"
            else if (r == null) "Seyir izliyor" else "Bugün ${Fmt.dur(r.screenMs)}" + if (g > 0) " · ${if (r.screenMs <= g * 60_000L) Fmt.dur(g * 60_000L - r.screenMs) + " kaldı" else "hedef aşıldı"}" else ""
        val steps = runCatching { if (s.stepsInNotif) Steps.short(ctx) else null }.getOrNull()
        val text = (r?.let { (if (it.score >= 0) "Odak puanı ${it.score} · " else "") + "${it.unlocks} kilit açma" + (prof?.let { p -> " · ${p.emoji} ${p.name}" } ?: "") } ?: "Ekran kapandığında günün analizi yazılır") + (steps?.let { " · $it" } ?: "")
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
        val merged = if (daily == null && old != null) base.copy(notifs = old.notifs, blocked = old.blocked, pauses = old.pauses, triggers = old.triggers.ifEmpty { base.triggers }, intents = old.intents,
            apps = base.apps.map { a -> a.copy(notifs = old.apps.firstOrNull { it.pkg == a.pkg }?.notifs ?: 0) }) else base
        val focus = Store.focusMinOn(day)
        val g = Goal.current()
        val scored = merged.copy(goalMin = g).let { it.copy(score = Score.of(it, g)) }
        val r = scored.copy(focusMin = focus, text = Insight.write(ctx, scored, Store.data.reports, Store.s, focus))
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
        if (closed != null) Challenges.evaluate(ctx).forEach { (c, ok) ->
            Notif.post(ctx, Notif.ID_GOAL + 10, Notif.REPORT, if (ok) "${c.icon} Meydan okuma tamamlandı!" else "${c.icon} Meydan okuma bozuldu", if (ok) "“${c.title}” bitti. Harika iş — rozetlerine bak." else "“${c.title}” bu sefer olmadı. Yeniden başlamak tek dokunuş.", 3)
        }
        Trend.baseline()
        return closed
    }

    private fun refreshWith(ctx: Context, day: Long, daily: Daily?): DayReport? {
        val base = Analyzer.compute(ctx, day, daily)
        val old = Store.report(day)
        val m = if (daily == null && old != null) base.copy(notifs = old.notifs, blocked = old.blocked, pauses = old.pauses, triggers = old.triggers.ifEmpty { base.triggers }, intents = old.intents) else base
        if (m.screenMs == 0L && old == null) return null
        val focus = Store.focusMinOn(day)
        val g = old?.goalMin?.takeIf { it > 0 } ?: Goal.current()
        val sc = m.copy(goalMin = g).let { it.copy(score = Score.of(it, g)) }
        val r = sc.copy(focusMin = focus, text = Insight.write(ctx, sc, Store.data.reports, Store.s, focus))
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
                runCatching { kopru.sync.Kopru.daily(ctx) }
                Reports.refresh(ctx)?.let { r -> Notif.post(ctx, Notif.ID_REPORT, Notif.REPORT, "Günün analizi · ${Fmt.dur(r.screenMs)}", r.text, 1, r.day) }
                Reports.scheduleDaily(ctx)
            } finally { p.finish() }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) { Store.init(ctx); Reports.scheduleDaily(ctx); MonitorService.start(ctx) }
}

// ============================ Bekçi: ön plan uygulaması ve kurallar ============================
enum class Reason { LIMIT, FOCUS, BEDTIME, PAUSE, PROFILE, CATEGORY, OPENS }

object Guard {
    @Volatile var fg: String? = null
    private var lastQ = 0L
    /** duraklamadan geçilen uygulama (öne başka uygulama gelene kadar geçerli) */
    @Volatile var pass: String? = null
    private var lastBlockAt = 0L; private var lastBlockPkg: String? = null
    var screenSince = 0L; var breakSent = false
    private var lastFg: String? = null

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
        val r = Store.rule(pkg)
        if (Store.focusActive && r?.focus == true) return Reason.FOCUS
        Profiles.active(ctx)?.let { p -> if (Profiles.blocks(ctx, p, pkg) && (Store.data.pauseSnooze["prof:$pkg"] ?: 0L) < now()) return Reason.PROFILE }
        if (r?.bedtime == true && Store.bedtimeActive()) return Reason.BEDTIME
        if (r != null && r.limitMin > 0 && used(ctx, pkg) >= allowed(pkg)) return Reason.LIMIT
        val cat = Apps.cat(ctx, pkg)
        if ((Store.s.catLimits[cat] ?: 0) > 0 && CatLimit.used(ctx, cat) >= CatLimit.allowed(cat)) return Reason.CATEGORY
        if (r != null && r.openLimit > 0 && pass != pkg && Analyzer.todayLaunches(ctx)[pkg] ?: 0 > r.openLimit + Store.extraUsed("open:$pkg")) return Reason.OPENS
        if (r?.pause == true && pass != pkg && (Store.data.pauseSnooze[pkg] ?: 0L) < now()) return Reason.PAUSE
        return null
    }

    fun allowed(pkg: String): Long { val r = Store.rule(pkg) ?: return Long.MAX_VALUE; return r.limitMin * 60_000L + Store.extraUsed(pkg) * 5 * 60_000L }
    fun used(ctx: Context, pkg: String) = Analyzer.todayUse(ctx)[pkg] ?: 0L

    fun tick(ctx: Context) {
        Store.studyTick()?.let { b ->
            if (Store.data.rules.any { it.focus }) Notif.post(ctx, Notif.ID_BREAK, Notif.ALERT, "Çalışma zamanı 📚 ${b.title}", "Odak modu ${Fmt.time(b.end)}'e kadar açık; dikkat dağıtan uygulamalar kilitli.", 2)
        }
        val pkg = poll(ctx) ?: return
        if (pkg == ctx.packageName) return
        if (Apps.ignored(ctx, pkg)) { pass = null; return }
        if (pass != null && pass != pkg) pass = null
        if (pkg != lastFg) { lastFg = pkg; if (Store.rule(pkg)?.openLimit ?: 0 > 0) Analyzer.todayUse(ctx, force = true) }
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
            if (left in 1..5 * 60_000L && Store.warn("$pkg:5")) Notif.post(ctx, Notif.ID_LIMIT, Notif.ALERT, "${Apps.label(ctx, pkg)}: ${Fmt.dur(left)} kaldı", "Bugünkü ${it.limitMin} dakikalık limitine yaklaştın.", 2)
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
                Intent.ACTION_SCREEN_OFF -> { screenOn = false; Guard.reset(); Guard.pass = null; scope.launch { onScreenOff() }; Standby.onScreenOff(c) }
                Intent.ACTION_SCREEN_ON -> { screenOn = true; Guard.screenSince = now(); Guard.breakSent = false; scope.launch { onScreenOn() } }
                Intent.ACTION_USER_PRESENT -> { if (Guard.screenSince == 0L) Guard.screenSince = now(); Standby.onUnlock() }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Store.init(this); Notif.channels(this)
        runCatching { Steps.start(this) }
        ServiceCompat.startForeground(this, Notif.ID_LIVE, Notif.live(this, Store.report(today())),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        ContextCompat.registerReceiver(this, rx, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) }, ContextCompat.RECEIVER_NOT_EXPORTED)
        screenOn = getSystemService(PowerManager::class.java).isInteractive
        Guard.screenSince = now()
        loop = scope.launch {
            var n = 0
            while (isActive) {
                if (screenOn && hasUsageAccess(this@MonitorService)) runCatching { Guard.tick(this@MonitorService) }
                // günde bir kez arka planda Köprü eşitlemesi (son başarılıdan 20 saat geçtiyse)
                runCatching { kopru.sync.Kopru.daily(this@MonitorService) }
                if (screenOn && ++n % 40 == 0) { runCatching { updateLive(Reports.refresh(this@MonitorService)) }; runCatching { Gray.sync(this@MonitorService) } } // ~1 dk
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
        val g = Goal.current()
        if (g > 0 && r.screenMs > g * 60_000L && Store.warn("goal")) Notif.post(this, Notif.ID_GOAL, Notif.ALERT, "Günlük hedefini aştın", "Bugün ${Fmt.dur(r.screenMs)} ekrandaydın (hedef ${Fmt.dur(g * 60_000L)}). Kalan saatleri ekransız geçirmeye ne dersin?")
    }

    private fun onScreenOn() {
        val closed = Reports.rollDay(this)
        if (closed != null && Store.s.reportNotif) Notif.post(this, Notif.ID_REPORT, Notif.REPORT, "Dünün analizi · ${Fmt.dur(closed.screenMs)}", closed.text, 1, closed.day)
        if (Store.data.focusStart > 0 && !Store.focusActive) {
            Store.endFocus(); Notif.post(this, Notif.ID_BREAK, Notif.ALERT, "Odak oturumu bitti 🎯", "Tebrikler! Engellenen uygulamalar yeniden açık.", 2)
        }
    }

    override fun onDestroy() { runCatching { unregisterReceiver(rx) }; Steps.stop(); scope.cancel(); super.onDestroy() }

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
        if (Mute.isMuted(sbn.packageName)) { runCatching { cancelNotification(sbn.key) } }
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
        /** Halka widget'ı v2: kalan süre, odak puanı ve etkin profil. */
        fun views(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            val r = Store.report(today()); val g = Goal.ms()
            val used = r?.screenMs ?: 0
            v.setImageViewBitmap(R.id.w_ring, RingBitmap.draw(if (g > 0) used.toFloat() / g else 0f, 220))
            v.setTextViewText(R.id.w_time, if (g > 0) (if (used <= g) Fmt.dur(g - used) else "+" + Fmt.dur(used - g)) else Fmt.dur(used))
            v.setTextViewText(R.id.w_cap, if (g > 0) (if (used <= g) "kaldı" else "aşıldı") else "bugün")
            v.setTextViewText(R.id.w_score, if ((r?.score ?: -1) >= 0) "${r!!.score}" else "–")
            val prof = runCatching { Profiles.active(ctx) }.getOrNull()
            v.setTextViewText(R.id.w_sub, if (Store.focusActive) "🎯 Odak · ${((Store.data.focusUntil - now()) / 60_000 + 1)} dk" else prof?.let { "${it.emoji} ${it.name}" } ?: "Profil yok")
            v.setTextViewText(R.id.w_top, "Ekran ${Fmt.dur(used)} · ${r?.unlocks ?: 0} açma")
            v.setOnClickPendingIntent(R.id.w_root, Notif.openApp(ctx))
            return v
        }
    }
}
