package app.hunch

import org.junit.Assert.assertEquals
import org.junit.Test

/** The app's point preview must match the proxy's scoring (proxy/src/score.js). */
class ScoringTest {
    @Test
    fun coinFlipScoresZero() {
        assertEquals(0, Points.ifRight(50))
        assertEquals(0, Points.ifWrong(50))
    }

    @Test
    fun pointsFollowTheBrierRule() {
        assertEquals(64, Points.ifRight(70))
        assertEquals(-96, Points.ifWrong(70))
        assertEquals(99, Points.ifRight(95))
        assertEquals(-261, Points.ifWrong(95))
    }

    @Test
    fun pricesKeepSignificantDigits() {
        assertEquals("$0.00000189", Fmt.price(0.0000018891986773587013))
        assertEquals("$64.27", Fmt.price(64.27243057998908))
        assertEquals("$0.0565", Fmt.price(0.05653135020996868))
        assertEquals("$97,123", Fmt.price(97123.4))
    }

    @Test
    fun countdownReadsNaturally() {
        assertEquals("2h 05m", Fmt.countdown((2 * 3600 + 5 * 60) * 1000L))
        assertEquals("4m 10s", Fmt.countdown(250_000))
        assertEquals("12s", Fmt.countdown(12_000))
    }
}
