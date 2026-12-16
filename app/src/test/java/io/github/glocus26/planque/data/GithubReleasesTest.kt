package io.github.glocus26.planque.data

import io.github.glocus26.planque.data.update.parseRelease
import io.github.glocus26.planque.domain.Release
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class GithubReleasesTest {

    private val hash = "ab".repeat(32)

    private fun body(url: String = "https://github.com/Glocus26/Planque/releases/download/v1.0.0/planque.apk", digest: String = "\"sha256:$hash\"") =
        """{"tag_name":"v1.0.0","name":"x","assets":[{"name":"notes.txt","size":1,"browser_download_url":"x"},
        {"name":"planque.apk","size":42,"browser_download_url":"$url","digest":$digest}]}"""

    @Test
    fun `reads the apk and its fingerprint`() {
        assertEquals(
            Release("1.0.0", "https://github.com/Glocus26/Planque/releases/download/v1.0.0/planque.apk", 42, hash),
            parseRelease(body()),
        )
    }

    @Test
    fun `refuses what it cannot verify`() {
        for (bad in listOf("<html>", "{}", """{"tag_name":"v1"}""", body(digest = "null"), body(url = "https://example.com/planque.apk"))) {
            assertThrows(bad, IOException::class.java) { parseRelease(bad) }
        }
    }
}
