package com.voxly.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the pure, context-free parts of the freeze sentinel: stall
 * classification and the /proc/self/stat CPU parser. The looper-driven tick itself
 * is not testable on the JVM (no main looper) — it is deliberately ~15 lines and
 * reviewed against the design.
 */
class FreezeSentinelTest {

    private val hard = 5000L
    private val report = 10_000L

    // ===================== stall classification =====================

    @Test
    fun `soft stall below hard threshold is SOFT`() {
        assertEquals(
            FreezeSentinel.StallLevel.SOFT,
            FreezeSentinel.classify(3000L, foreground = true, hard, report)
        )
    }

    @Test
    fun `hard stall reaches hard threshold even in background`() {
        assertEquals(
            FreezeSentinel.StallLevel.HARD,
            FreezeSentinel.classify(5000L, foreground = false, hard, report)
        )
    }

    @Test
    fun `long stall in background is HARD not HARD_REPORT`() {
        // 12s stall while backgrounded must NOT pop a page (often the OEM freezer /
        // doze, not a user-facing freeze).
        assertEquals(
            FreezeSentinel.StallLevel.HARD,
            FreezeSentinel.classify(12_000L, foreground = false, hard, report)
        )
    }

    @Test
    fun `long foreground stall is HARD_REPORT`() {
        assertEquals(
            FreezeSentinel.StallLevel.HARD_REPORT,
            FreezeSentinel.classify(10_000L, foreground = true, hard, report)
        )
    }

    // ===================== /proc/self/stat parser =====================

    @Test
    fun `parseSelfStat extracts utime+stime in ms`() {
        // comm contains spaces and parens; fields after comm: state(0) ppid(1) … cmajflt(10)
        // utime(11) stime(12). utime/stime are the ONLY values that matter.
        val raw = "12345 (voxly: main) S " +
            (1..10).joinToString(" ") + " " + // 11 placeholder fields (state + 10)
            "150 250 " + // utime(11), stime(12) → index 11/12
            "0 0 0 0 0 0 0 0 0"
        assertEquals((150 + 250) * 10, FreezeSentinel.ProcessStat.parseSelfStat(raw))
    }

    @Test
    fun `parseSelfStat tolerates malformed input`() {
        assertEquals(0L, FreezeSentinel.ProcessStat.parseSelfStat(""))
        assertEquals(0L, FreezeSentinel.ProcessStat.parseSelfStat("12345 (x) R no numbers here"))
    }
}
