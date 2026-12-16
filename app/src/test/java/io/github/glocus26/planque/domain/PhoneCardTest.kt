package io.github.glocus26.planque.domain

import io.github.glocus26.planque.ui.joinedGame
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneCardTest {

    private val lobby = joinedGame()
    private val playing = lobby.copy(lobby = lobby.lobby.copy(startedAt = 1_000))
    private val capture = CaptureCode.parse("0427")!!
    private val encounter = Encounter(playerId = "u2", expiresAt = 5_000, code = capture)

    private fun exchange(content: String?) = PhoneCard.read(PhoneCard.answer(PhoneCard.request, content))

    @Test
    fun `a phone in the lobby gives the game code`() {
        val content = exchange(PhoneCard.content(lobby, emptyList(), now = 0))!!
        assertEquals(lobby.lobby.code, GameCode.fromQr(content))
        assertNull(CaptureCode.fromQr(content))
    }

    @Test
    fun `once the game is on, only a contact gives a code`() {
        assertNull(PhoneCard.content(playing, emptyList(), now = 2_000))
        assertNull(PhoneCard.content(playing, listOf(encounter), now = 5_000))
        val content = exchange(PhoneCard.content(playing, listOf(encounter), now = 2_000))!!
        assertEquals(capture, CaptureCode.fromQr(content))
        assertNull(GameCode.fromQr(content))
    }

    @Test
    fun `without a game there is nothing to give`() {
        assertNull(PhoneCard.content(GameState.None(), listOf(encounter), now = 0))
        assertNull(exchange(null))
    }

    @Test
    fun `ignores other readers and cards`() {
        assertArrayEquals(PhoneCard.refusal, PhoneCard.answer(byteArrayOf(0, 1, 2), "PLANQUE:K7Q2"))
        assertNull(PhoneCard.read(PhoneCard.refusal))
        assertNull(PhoneCard.read(ByteArray(0)))
    }
}
