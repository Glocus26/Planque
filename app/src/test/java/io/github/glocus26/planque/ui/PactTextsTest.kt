package io.github.glocus26.planque.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** La carte du pacte découpe ces textes en un chiffre et une phrase : sans barre, l'écran planterait. */
class PactTextsTest {

    @Test
    fun `each side of a pact has a value and a sentence`() {
        val texts = TEXT.findAll(File("src/main/res/values/strings.xml").readText()).toList()
        assertEquals(16, texts.size)
        val wrong = texts.filter { it.groupValues[2].split('|').filter(String::isNotBlank).size != 2 }
        assertEquals(emptyList<String>(), wrong.map { it.groupValues[1] })
    }

    private companion object {
        val TEXT = Regex("""<string name="(pact_(?:gain|cost)_\w+)">(.*?)</string>""")
    }
}
