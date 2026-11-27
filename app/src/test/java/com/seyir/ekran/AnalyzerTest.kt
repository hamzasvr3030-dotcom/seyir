package com.seyir.ekran

import org.junit.Assert.*
import org.junit.Test

class AnalyzerTest {
    private val m = 60_000L
    private val s = 1_000_000_000_000L
    private fun ev(t: Long, type: Int, pkg: String = "") = Analyzer.Ev(s + t, type, pkg)

    @Test fun sessionsAppsUnlocks() {
        val evs = listOf(
            ev(-30 * m, Analyzer.SCREEN_ON), ev(-30 * m, Analyzer.RESUMED, "a"),   // gün başlamadan açık
            ev(10 * m, Analyzer.SCREEN_OFF),
            ev(60 * m, Analyzer.SCREEN_ON), ev(60 * m + 5000, Analyzer.UNLOCK),
            ev(61 * m, Analyzer.RESUMED, "home"), ev(62 * m, Analyzer.PAUSED, "home"),
            ev(62 * m, Analyzer.RESUMED, "b"), ev(80 * m, Analyzer.PAUSED, "b"),
            ev(80 * m, Analyzer.RESUMED, "a"), ev(90 * m, Analyzer.SCREEN_OFF),
        )
        val r = Analyzer.build(0, s, s + 24 * 60 * m, s + 24 * 60 * m, evs, { it == "home" })
        assertEquals(2, r.sessions.size)
        assertEquals(10 * m + 30 * m, r.screenMs)          // 10 dk (kırpılmış) + 30 dk
        assertEquals(1, r.unlocks)
        assertEquals(20 * m, r.apps.first { it.pkg == "a" }.ms)
        assertEquals(18 * m, r.apps.first { it.pkg == "b" }.ms)
        assertNull(r.apps.firstOrNull { it.pkg == "home" })
        assertEquals(1, r.apps.first { it.pkg == "b" }.launches)
        assertEquals(r.screenMs, r.hourly.sum())
        assertEquals("b", r.sessions[1].top)
    }

    @Test fun ongoingSessionClosedAtNow() {
        val evs = listOf(ev(0, Analyzer.SCREEN_ON), ev(1000, Analyzer.RESUMED, "x"))
        val r = Analyzer.build(0, s, s + 5 * m, s + 24 * 60 * m, evs, { false })
        assertEquals(5 * m, r.screenMs); assertFalse(r.final)
        assertEquals(5 * m - 1000, r.apps.single().ms)
    }

    @Test fun durationFormat() {
        assertEquals("2 sa 14 dk", Fmt.dur(134 * m)); assertEquals("45 dk", Fmt.dur(45 * m)); assertEquals("3 sa", Fmt.dur(180 * m))
    }

    @Test fun streakCounts() {
        val t = today()
        val rs = listOf(DayReport(t - 2, screenMs = 60 * m), DayReport(t - 1, screenMs = 100 * m), DayReport(t, screenMs = 50 * m))
        assertEquals(3, Insight.streak(rs, 120))
        assertEquals(1, Insight.streak(rs, 90))
    }
}
