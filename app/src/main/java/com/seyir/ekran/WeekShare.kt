package com.seyir.ekran

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Bu hafta ile geçen haftayı karşılaştıran, paylaşılabilir rapor görseli (1080×1350). */
object WeekShare {
    private val TRL = Locale("tr")

    data class Wk(val avgMs: Long, val totalMs: Long, val unlocks: Int, val steps: Int, val score: Int, val daily: List<Long>, val days: Int)

    private fun wk(ctx: Context, offset: Int): Wk {
        val ws = LocalDate.now().with(java.time.DayOfWeek.MONDAY).toEpochDay() - offset * 7L
        val reps = (ws..ws + 6).map { d -> Store.report(d) }
        val have = reps.filterNotNull().filter { it.screenMs > 0 }
        val n = have.size.coerceAtLeast(1)
        val sc = have.filter { it.score >= 0 }
        return Wk(have.sumOf { it.screenMs } / n, have.sumOf { it.screenMs }, have.sumOf { it.unlocks } / n,
            (ws..ws + 6).sumOf { Steps.of(ctx, it) }, if (sc.isEmpty()) -1 else sc.sumOf { it.score } / sc.size,
            reps.map { it?.screenMs ?: 0L }, have.size)
    }

    fun render(ctx: Context): Bitmap {
        val a = wk(ctx, 0); val b = wk(ctx, 1)
        val W = 1080; val H = 1350
        val bm = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bm)
        val bg = Paint().apply { shader = LinearGradient(0f, 0f, 0f, H.toFloat(), 0xFF04120C.toInt(), 0xFF0B1F18.toInt(), Shader.TileMode.CLAMP) }
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bg)
        val ink = 0xFFECFDF5.toInt(); val sub = 0xFF7FA796.toInt(); val em = 0xFF34D399.toInt(); val lime = 0xFFBEF264.toInt(); val red = 0xFFF87171.toInt()
        fun p(size: Float, color: Int, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val ws = LocalDate.now().with(java.time.DayOfWeek.MONDAY)
        val f = DateTimeFormatter.ofPattern("d MMMM", TRL)
        c.drawText("SEYİR · HAFTALIK RAPOR", 72f, 120f, p(34f, em, true))
        c.drawText("${ws.format(f)} – ${ws.plusDays(6).format(f)}", 72f, 172f, p(36f, sub))

        // büyük sayı: günlük ortalama
        c.drawText(Fmt.dur(a.avgMs), 72f, 330f, p(130f, ink, true))
        c.drawText("günlük ortalama ekran süresi", 72f, 385f, p(36f, sub))
        if (b.avgMs > 0) {
            val diff = a.avgMs - b.avgMs
            val pct = (kotlin.math.abs(diff) * 100 / b.avgMs).toInt()
            val good = diff <= 0
            c.drawText((if (good) "▼ %$pct azaldı" else "▲ %$pct arttı") + "  ·  geçen hafta ${Fmt.dur(b.avgMs)}", 72f, 450f, p(38f, if (good) em else red, true))
        }

        // 7 günlük çubuklar
        val top = 520f; val bh = 300f; val max = (a.daily + b.daily).maxOrNull()?.coerceAtLeast(1L) ?: 1L
        val slot = (W - 144f) / 7f; val bw = slot * 0.5f
        val days = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")
        for (i in 0 until 7) {
            val x = 72f + i * slot + (slot - bw) / 2
            val hb = b.daily[i].toFloat() / max * bh
            val ha = a.daily[i].toFloat() / max * bh
            c.drawRoundRect(RectF(x - bw * 0.1f, top + bh - hb, x + bw * 0.45f, top + bh), 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3334D399 })
            c.drawRoundRect(RectF(x + bw * 0.55f, top + bh - ha.coerceAtLeast(6f), x + bw * 1.1f, top + bh), 12f, 12f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, top, 0f, top + bh, lime, em, Shader.TileMode.CLAMP) })
            c.drawText(days[i], x + bw * 0.1f, top + bh + 50f, p(30f, sub))
        }
        c.drawText("■ bu hafta   ", 72f, top + bh + 110f, p(28f, lime))
        c.drawText("■ geçen hafta", 280f, top + bh + 110f, p(28f, 0x8834D399.toInt()))

        // kutular
        fun box(ix: Int, iy: Int, v: String, l: String, d: String?, good: Boolean?) {
            val bx = 72f + ix * 480f; val by = 1000f + iy * 160f
            c.drawRoundRect(RectF(bx, by, bx + 456f, by + 140f), 28f, 28f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1A34D399 })
            c.drawText(v, bx + 32f, by + 66f, p(48f, ink, true))
            c.drawText(l, bx + 32f, by + 112f, p(28f, sub))
            if (d != null) { val pp = p(28f, if (good == true) em else red, true); c.drawText(d, bx + 424f - pp.measureText(d), by + 66f, pp) }
        }
        fun delta(x: Long, y: Long, lowerBetter: Boolean): Pair<String?, Boolean?> {
            if (y <= 0) return null to null
            val pct = ((x - y) * 100 / y).toInt(); if (pct == 0) return "=" to true
            return (if (pct > 0) "+%$pct" else "−%${-pct}") to ((pct < 0) == lowerBetter)
        }
        val d1 = delta(a.totalMs, b.totalMs, true); box(0, 0, Fmt.dur(a.totalMs), "toplam ekran", d1.first, d1.second)
        val d2 = delta(a.unlocks.toLong(), b.unlocks.toLong(), true); box(1, 0, "${a.unlocks}", "günlük kilit açma", d2.first, d2.second)
        val d3 = delta(a.steps.toLong(), b.steps.toLong(), false); box(0, 1, "%,d".format(TRL, a.steps), "adım · 🔥 ${Steps.streak(ctx)} gün seri", d3.first, d3.second)
        box(1, 1, if (a.score >= 0) "${a.score}" else "–", "ortalama odak puanı", null, null)
        return bm
    }

    fun share(ctx: Context) {
        val f = File(ctx.cacheDir, "seyir-hafta-${LocalDate.now()}.png")
        f.outputStream().use { render(ctx).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Haftalık raporu paylaş").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
