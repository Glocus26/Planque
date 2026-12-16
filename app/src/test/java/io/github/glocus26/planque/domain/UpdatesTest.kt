package io.github.glocus26.planque.domain

import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {

    private val release = Release("0.10.0", "https://github.com/Glocus26/Planque/x.apk", 10, "0".repeat(64))
    private var latest: () -> Release? = { release }
    private var install: () -> Unit = {}

    private fun updates(current: String = "0.9.2", enabled: Boolean = true) = Updates(
        source = object : ReleaseSource {
            override suspend fun latest() = this@UpdatesTest.latest()
        },
        installer = object : ReleaseInstaller {
            override suspend fun install(release: Release, onProgress: (Int) -> Unit) = this@UpdatesTest.install()
        },
        currentVersion = current,
        enabled = enabled,
    )

    @Test
    fun `compares versions number by number`() {
        assertTrue(Updates.isNewer("0.10.0", "0.9.2"))
        assertTrue(Updates.isNewer("v1.0", "0.9.2"))
        assertFalse(Updates.isNewer("0.9.2", "0.9.2"))
        assertFalse(Updates.isNewer("0.9", "0.9.0"))
        assertFalse(Updates.isNewer("demain", "0.9.2"))
    }

    @Test
    fun `offers only a newer version`() = runTest {
        val updates = updates()
        updates.check()
        assertEquals(UpdateState.Available(release), updates.state.value)
        assertEquals(UpdateState.UpToDate, updates("0.10.0").apply { check() }.state.value)
        latest = { null }
        assertEquals(UpdateState.UpToDate, updates().apply { check() }.state.value)
    }

    @Test
    fun `can retry after a failure`() = runTest {
        latest = { throw IOException() }
        val updates = updates()
        updates.check()
        assertEquals(UpdateState.Failed(null), updates.state.value)
        install = { throw IOException() }
        updates.install(release)
        assertEquals(UpdateState.Failed(release), updates.state.value)
        install = {}
        updates.install(release)
        assertEquals(UpdateState.Confirming(release), updates.state.value)
    }

    @Test
    fun `a development build never looks for updates`() = runTest {
        latest = { error("ne doit pas être appelé") }
        val updates = updates(enabled = false)
        updates.check()
        assertEquals(UpdateState.Unavailable, updates.state.value)
    }
}
