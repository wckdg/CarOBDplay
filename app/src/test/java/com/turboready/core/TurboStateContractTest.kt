package com.turboready.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurboStateContractTest {
    private val now = 1_800_000_000_000L
    private fun live(t: Double, level: TempLevel, cd: CooldownState = CooldownState.Idle, src: TempSource = TempSource.OIL) =
        LiveState(status = ConnStatus.CONNECTED, displayTemp = t, source = src, level = level, cooldown = cd)
    private fun p(st: LiveState, lang: Lang = Lang.SK) = TurboPayload.from(st, 1, 2, 3, 4, lang, now)

    @Test fun statesAndColours() {
        assertEquals(TurboPublicState.COLD to 1, p(live(40.0, TempLevel.COLD)).let { it.state to it.color })
        assertEquals(TurboPublicState.WARM to 2, p(live(70.0, TempLevel.WARM)).let { it.state to it.color })
        assertEquals(TurboPublicState.READY to 3, p(live(90.0, TempLevel.READY)).let { it.state to it.color })
        val cd = p(live(90.0, TempLevel.READY, CooldownState.Running(45, 60, 0.7)))
        assertEquals(TurboPublicState.COOLDOWN, cd.state); assertEquals(4, cd.color); assertEquals(45, cd.cooldownSec)
        assertEquals(TurboPublicState.DONE, p(live(90.0, TempLevel.READY, CooldownState.Done(1))).state)
    }

    @Test fun notConnectedIsUnknown() {
        val x = p(LiveState(status = ConnStatus.CONNECTING))
        assertEquals(TurboPublicState.UNKNOWN, x.state)
        assertFalse(x.usable(now))
    }

    @Test fun mapRoundTrip() {
        val a = p(live(87.4, TempLevel.READY, CooldownState.Running(30, 60, 0.5), TempSource.COOLANT))
        val m = a.toMap()
        assertEquals(a, TurboPayload.read { m[it] })
        // values as strings (e.g. read from an old cursor) are accepted too
        assertEquals(a, TurboPayload.read { m[it]?.toString() })
        assertNull(TurboPayload.read { null })
    }

    @Test fun freshness() {
        val a = p(live(90.0, TempLevel.READY))
        assertTrue(a.usable(now + 9_000))
        assertFalse(a.usable(now + 11_000))
    }

    @Test fun subtitleSlovak() {
        val ready = p(live(85.0, TempLevel.READY))
        assertEquals("🟢 85 °C ŠLIAP · Daft Punk", TurboSubtitle.withArtist("Daft Punk", ready, now))
        val cold = p(live(42.0, TempLevel.COLD))
        assertEquals("🔴 42 °C JEMNE · Daft Punk", TurboSubtitle.withArtist("Daft Punk", cold, now))
        val cd = p(live(92.0, TempLevel.READY, CooldownState.Running(45, 60, 0.7)))
        assertEquals("🔵 TURBO 45 s · 92 °C · Daft Punk", TurboSubtitle.withArtist("Daft Punk", cd, now))
        val done = p(live(92.0, TempLevel.READY, CooldownState.Done(1)))
        assertEquals("🔵 MÔŽEŠ VYPNÚŤ · Daft Punk", TurboSubtitle.withArtist("Daft Punk", done, now))
        val water = p(live(75.0, TempLevel.WARM, src = TempSource.COOLANT))
        assertEquals("🟠 H2O 75 °C SKORO · Daft Punk", TurboSubtitle.withArtist("Daft Punk", water, now))
    }

    @Test fun subtitleEnglishAndFallbacks() {
        val ready = p(live(85.0, TempLevel.READY), Lang.EN)
        assertEquals("🟢 85 °C PUSH", TurboSubtitle.withArtist("", ready, now))
        // old order on request, long artist lists keep the engine part in front
        assertEquals("Daft Punk · 🟢 85 °C PUSH", TurboSubtitle.withArtist("Daft Punk", ready, now, engineFirst = false))
        assertEquals("🟢 85 °C PUSH · A, B, C & D", TurboSubtitle.withArtist("A, B, C & D", ready, now))
        // stale or missing data -> music untouched
        assertEquals("Daft Punk", TurboSubtitle.withArtist("Daft Punk", ready, now + 60_000))
        assertEquals("Daft Punk", TurboSubtitle.withArtist("Daft Punk", null, now))
        assertNull(TurboSubtitle.withArtist(null, null, now))
    }
}
