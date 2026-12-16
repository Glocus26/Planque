package io.github.glocus26.planque.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Un identifiant présent à la fois dans un écran et dans une vue qu'il inclut fait planter l'écran :
 * ViewBinding prend la première vue trouvée, sans erreur à la compilation.
 */
class LayoutIdsTest {

    private val layouts = File("src/main/res/layout").listFiles { file -> file.extension == "xml" }.orEmpty()
        .associate { it.nameWithoutExtension to it.readText() }

    private fun ids(layout: String) = ID.findAll(layouts.getValue(layout)).map { it.groupValues[1] }.toList()

    @Test
    fun `a screen never shares an id with a view it includes`() {
        assertTrue(layouts.isNotEmpty())
        val clashes = layouts.flatMap { (name, content) ->
            val included = INCLUDE.findAll(content).flatMap { ids(it.groupValues[1]) }.toList()
            (ids(name) + included).groupingBy { it }.eachCount().filterValues { it > 1 }.keys.map { "$name : $it" }
        }
        assertEquals(emptyList<String>(), clashes)
    }

    private companion object {
        val ID = Regex("""android:id="@\+?id/(\w+)"""")
        val INCLUDE = Regex("""layout="@layout/(\w+)"""")
    }
}
