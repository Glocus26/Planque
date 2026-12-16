package io.github.glocus26.planque.data

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioNoiseTest {

    @Test
    fun `cues are short, audible and do not click`() {
        for (sound in listOf(RadioNoise.opening(), RadioNoise.closing())) {
            assertTrue(sound.size < RadioNoise.SAMPLE_RATE / 5)
            val peak = sound.maxOf { abs(it.toInt()) }
            assertTrue("crête $peak", peak in 3_000..30_000)
            assertEquals(0, sound.first().toInt())
            assertEquals(0, sound.last().toInt())
        }
    }
}
