package com.seyir.ekran

import android.content.Context
import kopru.sync.Kopru
import kopru.sync.Table
import org.json.JSONArray
import org.json.JSONObject

/**
 * Seyir → Köprü (yalnızca gönderim; Claude okur): son 120 günün günlük özeti —
 * ekran süresi, kilit açma, odak dakikası ve en çok kullanılan 5 uygulama (ad + dakika).
 * Saat saat kullanım, oturumlar, bildirimler ve kurallar telefonda kalır.
 */
class KopruSeyir(private val ctx: Context) : Table {
    override val path = "seyir/days"
    override val pushOnly = true
    override val sendDeletes = false

    override suspend fun local(): List<JSONObject> {
        val from = today() - 120
        return Store.data.reports.filter { it.day >= from && it.screenMs > 0 }.map { r ->
            val top = JSONArray()
            r.apps.filter { !Apps.ignored(ctx, it.pkg) }.sortedByDescending { it.ms }.take(5).forEach { a ->
                top.put(JSONObject().put("uygulama", Apps.label(ctx, a.pkg)).put("dk", a.ms / 60_000).put("acilis", a.launches))
            }
            val focus = r.focusMin.takeIf { it > 0 }
                ?: Store.data.focusLogs.filter { java.time.Instant.ofEpochMilli(it.start).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay() == r.day }.sumOf { it.actual }
            JSONObject().put("id", Kopru.dayStr(r.day)).put("day", Kopru.dayStr(r.day))
                .put("created", maxOf(r.updated, 1L)).put("updated", maxOf(r.updated, r.day * 86_400_000L + 1))
                .put("screen_min", r.screenMs / 60_000).put("unlocks", r.unlocks).put("focus_min", focus).put("top_apps", top).put("source", "seyir")
        }
    }

    override suspend fun apply(rows: List<JSONObject>) {}
}

/** Seyir odak oturumları → Köprü (yalnızca gönderim): Claude "bu hafta kaç saat odaklandım" diyebilsin. */
class KopruSeyirFocus : Table {
    override val path = "seyir/focus"
    override val pushOnly = true
    override val sendDeletes = false   // telefonda en fazla 500 oturum tutulur; eskiler sunucuda kalır

    override suspend fun local(): List<JSONObject> {
        val zone = java.time.ZoneId.systemDefault()
        return Store.data.focusLogs.filter { it.start > 0 && it.actual > 0 }.map { f ->
            val end = f.start + f.actual * 60_000L
            JSONObject().put("id", "f-${f.start}").put("created", f.start).put("updated", end)
                .put("day", java.time.Instant.ofEpochMilli(f.start).atZone(zone).toLocalDate().toString())
                .put("start", f.start).put("planned", f.planned).put("actual", f.actual).put("blocked", f.blocked)
                .put("kind", f.source.take(40)).put("source", "seyir")
        }
    }

    override suspend fun apply(rows: List<JSONObject>) {}
}
