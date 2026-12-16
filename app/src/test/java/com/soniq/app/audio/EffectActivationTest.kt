package com.soniq.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectActivationTest {
    @Test
    fun primarySuccessDoesNotCreateFallback() {
        val primary = Any()
        var fallbackCreated = false
        val result = activateFirstSupported(
            candidates = listOf({ primary }, { fallbackCreated = true; Any() }),
            configure = { true },
            release = {},
        )

        assertSame(primary, result.effect)
        assertTrue(result.failures.isEmpty())
        assertFalse(fallbackCreated)
    }

    @Test
    fun creationFailureFallsBack() {
        val fallback = Any()
        val result = activateFirstSupported(
            candidates = listOf({ throw IllegalStateException("primary unavailable") }, { fallback }),
            configure = { true },
            release = {},
        )

        assertSame(fallback, result.effect)
        assertEquals("CREATE", result.failures.single().stage)
        assertTrue(result.failures.single().detail.contains("primary unavailable"))
    }

    @Test
    fun nullCreationFallsBackWithoutReleasingANonexistentEffect() {
        val fallback = Any()
        var releaseCount = 0
        val result = activateFirstSupported(
            candidates = listOf({ null }, { fallback }),
            configure = { true },
            release = { releaseCount++ },
        )

        assertSame(fallback, result.effect)
        assertEquals(0, releaseCount)
        assertEquals("CREATE", result.failures.single().stage)
    }

    @Test
    fun configurationFailureReleasesBeforeFallback() {
        val primary = Any()
        val fallback = Any()
        var released = false
        var fallbackCreatedAfterRelease = false
        val result = activateFirstSupported(
            candidates = listOf(
                { primary },
                { fallbackCreatedAfterRelease = released; fallback },
            ),
            configure = { it === fallback },
            release = { if (it === primary) released = true },
        )

        assertSame(fallback, result.effect)
        assertTrue(released)
        assertTrue(fallbackCreatedAfterRelease)
        assertEquals("CONFIGURE", result.failures.single().stage)
    }

    @Test
    fun allFailedCandidatesAreReleasedAndNoEffectRemainsActive() {
        val released = mutableListOf<Any>()
        val primary = Any()
        val fallback = Any()
        val result = activateFirstSupported(
            candidates = listOf({ primary }, { fallback }),
            configure = { false },
            release = { released += it },
        )

        assertNull(result.effect)
        assertFalse(result.active)
        assertEquals(listOf(primary, fallback), released)
        assertEquals(listOf("CONFIGURE", "CONFIGURE"), result.failures.map { it.stage })
    }

    @Test
    fun releaseFailureIsRecordedAndDoesNotBlockFallback() {
        val fallback = Any()
        val result = activateFirstSupported(
            candidates = listOf({ Any() }, { fallback }),
            configure = { it === fallback },
            release = { throw IllegalStateException("release failed") },
        )

        assertSame(fallback, result.effect)
        assertTrue(result.failures.any { it.stage == "RELEASE" && it.detail.contains("release failed") })
    }

    @Test
    fun configureExceptionReleasesCandidateAndTriesFallback() {
        val primary = Any()
        val fallback = Any()
        var primaryReleased = false
        val result = activateFirstSupported(
            candidates = listOf({ primary }, { fallback }),
            configure = {
                if (it === primary) throw IllegalArgumentException("bad parameter")
                true
            },
            release = { if (it === primary) primaryReleased = true },
        )

        assertSame(fallback, result.effect)
        assertTrue(primaryReleased)
        assertTrue(result.failures.any { it.stage == "CONFIGURE" && it.detail.contains("bad parameter") })
    }
}
