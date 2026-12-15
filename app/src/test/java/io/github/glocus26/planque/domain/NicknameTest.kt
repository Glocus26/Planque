package io.github.glocus26.planque.domain

import io.github.glocus26.planque.domain.Nickname.ParseResult
import org.junit.Assert.assertEquals
import org.junit.Test

class NicknameTest {

    private fun valid(raw: String): Nickname = (Nickname.parse(raw) as ParseResult.Valid).nickname

    @Test
    fun `trims and collapses spaces`() {
        assertEquals("Le Renard", valid("  Le   Renard ").value)
    }

    @Test
    fun `accepts accents digits and simple punctuation`() {
        listOf("Zoé", "Jean-Lou", "L'ombre_26", "Мира").forEach { assertEquals(it, valid(it).value) }
    }

    @Test
    fun `enforces length limits`() {
        assertEquals(ParseResult.TooShort, Nickname.parse(" a "))
        assertEquals(ParseResult.TooShort, Nickname.parse(""))
        assertEquals(16, valid("a".repeat(16)).value.length)
        assertEquals(ParseResult.TooLong, Nickname.parse("a".repeat(17)))
    }

    @Test
    fun `rejects symbols emoji and punctuation only`() {
        listOf("<b>", "Max🦊", "a​b", "---").forEach {
            assertEquals(it, ParseResult.InvalidCharacter, Nickname.parse(it))
        }
    }

    @Test
    fun `initials use two words or the first two letters`() {
        assertEquals("LE", valid("Lenny").initials)
        assertEquals("JL", valid("jean-lou").initials)
        assertEquals("ÉM", valid("émile").initials)
    }
}
