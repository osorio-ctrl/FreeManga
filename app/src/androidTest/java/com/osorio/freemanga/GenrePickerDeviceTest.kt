package com.osorio.freemanga

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class GenrePickerDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun alphabeticalListSupportsCombiningRemovingAndClearingGenres() {
        val labels = linkedMapOf("romance" to "Romance", "music" to "Música", "action" to "Acción",
            "school" to "Escolar", "adventure" to "Aventura", "fantasy" to "Fantasía")
        assertEquals(listOf("action","adventure","school","fantasy","music","romance"), sortedGenreKeys(labels,"es"))
        val adventure = Work("A","https://example.org/a","Web · example.org", genres=listOf("Aventura"))
        val both = adventure.copy(title="B", genres=listOf("Adventure","Romance"))
        var selection by mutableStateOf(emptyList<String>())
        compose.setContent { CatalogGenrePicker(labels,selection) { selection = it } }
        fun open() = compose.onNodeWithContentDescription("Ver todos los géneros").performClick()
        fun option(text: String): SemanticsNodeInteraction {
            compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(isDialog())).performScrollToNode(hasText(text))
            return compose.onNode(hasText(text) and isToggleable() and hasAnyAncestor(isDialog()))
        }
        fun done() = compose.onNodeWithText("Listo").performClick()

        open()
        option("Aventura").performClick()
        option("Romance").performClick()
        done()
        compose.runOnIdle {
            assertTrue(matchesCatalogGenres(both,selection))
            assertFalse(matchesCatalogGenres(adventure,selection))
        }
        open()
        option("Romance").assertIsOn().performClick()
        done()
        compose.runOnIdle { assertEquals(listOf("adventure"),selection) }
        open()
        compose.onNodeWithText("Limpiar selección").performClick()
        done()
        compose.runOnIdle { assertTrue(selection.isEmpty()); assertTrue(matchesCatalogGenres(adventure,selection)) }
    }
}
