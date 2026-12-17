package io.github.glocus26.planque.domain

import io.github.glocus26.planque.domain.LocationTracker.Event
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TrackedLocationTest {

    private val here = GeoPoint(48.85, 2.35)

    @Test
    fun `waits for a slow GPS and tells how many satellites it hears`() = runTest {
        val heard = mutableListOf<Int>()
        val location = TrackedLocation {
            flow {
                emit(Event.Searching(0))
                delay(100_000)
                emit(Event.Searching(4))
                delay(20_000)
                emit(Event.Moved(here, 12f))
            }
        }
        assertEquals(CurrentLocation.Result.Found(here), location.find { heard += it })
        assertEquals(listOf(0, 4), heard)
    }

    @Test
    fun `gives up after three minutes`() = runTest {
        val location = TrackedLocation {
            flow {
                emit(Event.Searching(0))
                awaitCancellation()
            }
        }
        assertEquals(CurrentLocation.Result.NotFound, location.find {})
        assertEquals(180_000L, currentTime)
    }

    @Test
    fun `says when the location is off`() = runTest {
        assertEquals(CurrentLocation.Result.Disabled, TrackedLocation { flowOf(Event.Disabled) }.find {})
    }
}
