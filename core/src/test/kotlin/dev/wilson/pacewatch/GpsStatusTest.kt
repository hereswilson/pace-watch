package dev.wilson.pacewatch

import dev.wilson.pacewatch.domain.*
import org.junit.Assert.*
import org.junit.Test

class GpsStatusTest {
    @Test
    fun readinessUsesAccuracyAndFreshness() {
        val g = GpsStatus()
        assertEquals("GPS searching", g.label(1000))
        g.fix(1000, 8.0)
        assertEquals("GPS good", g.label(2000))
        g.fix(2000, 65.0)
        assertEquals("GPS low accuracy", g.label(2000))
        g.fix(1500, 2.0)
        assertEquals("GPS low accuracy", g.label(2000))
        assertEquals("GPS stale", g.label(18000))
        g.fix(19000, null)
        assertEquals("GPS accuracy unknown", g.label(19000))
        g.off = true
        assertEquals("GPS off", g.label(19000))
    }
}
