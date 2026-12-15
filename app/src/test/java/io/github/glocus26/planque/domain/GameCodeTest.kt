package io.github.glocus26.planque.domain

import io.github.glocus26.planque.domain.GameCode.ParseResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameCodeTest {

    @Test
    fun `normalizes case spaces and dashes`() {
        listOf("K7Q2", "k7q2", " k7-q2 ").forEach {
            assertEquals("K7Q2", (GameCode.parse(it) as ParseResult.Valid).code.value)
        }
    }

    @Test
    fun `rejects wrong lengths`() {
        listOf("", "K7Q", "K7Q22").forEach { assertEquals(ParseResult.Incomplete, GameCode.parse(it)) }
    }

    @Test
    fun `rejects ambiguous or unknown characters`() {
        listOf("K7Q0", "O7Q2", "1ABC", "ABCI", "ABCL", "ÉABC").forEach {
            assertEquals(it, ParseResult.InvalidCharacter, GameCode.parse(it))
        }
    }

    @Test
    fun `reads its own QR code and no other`() {
        val code = (GameCode.parse("K7Q2") as ParseResult.Valid).code
        assertEquals(code, GameCode.fromQr(code.qrContent))
        listOf("K7Q2", "https://example.com/K7Q2", "PLANQUE:K7Q", "").forEach { assertNull(it, GameCode.fromQr(it)) }
    }
}
