package com.osorio.freemanga

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class GenrePickerDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun carouselExpandsInPlaceAndKeepsCombinedSelection() {
        val labels = linkedMapOf("romance" to "Romance", "music" to "Música", "action" to "Acción",
            "school" to "Escolar", "adventure" to "Aventura", "fantasy" to "Fantasía")
        assertEquals(listOf("action", "adventure", "school", "fantasy", "music", "romance"), sortedGenreKeys(labels, "es"))
        val adventure = Work("A", "https://example.org/a", "Web · example.org", genres = listOf("Aventura"))
        val both = adventure.copy(title = "B", genres = listOf("Adventure", "Romance"))
        var selection by mutableStateOf(emptyList<String>())
        compose.setContent {
            Column(Modifier.width(260.dp)) {
                CatalogGenrePicker(labels, selection) { selection = it }
                Text("Portadas")
            }
        }
        fun coverTop() = compose.onNodeWithText("Portadas").getUnclippedBoundsInRoot().top
        val collapsed = coverTop()
        compose.onNodeWithText("Acción").assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(labels.size - 1)
        compose.onNodeWithText("Romance").performClick()
        compose.onNodeWithContentDescription("Ver todos los géneros").performClick()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        labels.values.forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        assertTrue(coverTop() > collapsed)
        compose.onNodeWithText("Aventura").performClick()
        compose.onNodeWithText("Romance").assertIsSelected()
        compose.runOnIdle {
            assertTrue(matchesCatalogGenres(both, selection))
            assertFalse(matchesCatalogGenres(adventure, selection))
        }
        compose.onNodeWithContentDescription("Mostrar menos géneros").performClick()
        assertEquals(collapsed, coverTop())
        compose.onNodeWithText("Romance").assertIsSelected().performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.onNodeWithText("Acción").assertIsDisplayed()
        compose.onNodeWithText("Aventura").assertIsSelected().performClick()
        compose.runOnIdle { assertTrue(selection.isEmpty()) }
    }

    @Test fun mangaGridContinuesWhenScrolledAndWhenFiltersLeaveAShortPage() {
        val works = (1..65).map { n ->
            Work("Aventuras del viajero $n", "https://example.org/serie/$n", "Web · example.org",
                genres = if (n == 1 || n > 60) listOf("Adventure", "Romance") else listOf("Adventure"))
        }
        var count by mutableIntStateOf(36)
        var genres by mutableStateOf(emptyList<String>())
        var ready by mutableStateOf(false)
        compose.setContent {
            val index = remember(count) { CatalogLocalIndex(works.take(count)) }
            HomeCatalog(index, refreshing = !ready, hasMore = count < works.size, sourcesFailed = false,
                onRetry = {}, onMore = {
                    ready = false
                    count = if (count == 36) 60 else works.size
                },
                topSpace = 0.dp, bottomSpace = 0.dp, isSaved = { false }, onOpen = {}, onSave = {},
                articles = emptyList(), onArticle = {}, mixed = false, popularWorks = emptyList(), activePage = true,
                official = emptyMap(), enabledContent = ContentPreferences.defaults, pagesRead = 0, harvested = 0,
                showHarvest = false, onHarvestShown = {}, genres = genres, kind = null, onGenres = { genres = it },
                onKind = {}, onBrowseGenre = {})
        }
        fun visible(title: String) = compose.onAllNodesWithContentDescription(title).fetchSemanticsNodes().isNotEmpty()
        compose.waitUntil(10000) { visible(works.first().title) }
        compose.runOnIdle { ready = true }
        val grid = compose.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        grid.performScrollToIndex(35)
        compose.waitUntil(10000) { count == 60 }
        // Keep the second page pending until a combined filter has reduced the grid to one cover.
        grid.performScrollToIndex(0)
        compose.onNodeWithContentDescription("Ver todos los géneros").performClick()
        compose.onNodeWithText("Aventura").performClick()
        compose.onNodeWithText("Romance").performClick()
        compose.onNodeWithContentDescription("Mostrar menos géneros").performClick()
        compose.waitUntil(10000) { visible(works.first().title) && !visible(works[1].title) }
        compose.runOnIdle { ready = true }
        compose.waitUntil(10000) { count == works.size && visible(works[60].title) }
    }
}
