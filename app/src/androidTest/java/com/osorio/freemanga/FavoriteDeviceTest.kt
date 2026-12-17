package com.osorio.freemanga

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class FavoriteDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun control(label: String): SemanticsNodeInteraction {
        val matcher = hasContentDescription(label) and hasClickAction()
        compose.waitUntil(15_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
        return compose.onNode(matcher)
    }

    @Test fun catalogHeartTogglesWithoutLeavingTheGrid() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("app-language", 0).edit().putString("choice", "es").commit()
        context.getSharedPreferences("app-updates", 0).edit().putBoolean("automatic", false).commit()
        context.getSharedPreferences("library", 0).edit().remove("remote").commit()
        val title = StarterCatalog.works.first { it.source == "AnimeBbg" }.title
        ActivityScenario.launch(MainActivity::class.java).use {
            control("Mangas").performClick()
            control("Añadir a favoritos: " + title).performTouchInput { click() }
            control("Quitar de favoritos: " + title).assertIsOn().performTouchInput { click() }
            control("Añadir a favoritos: " + title).assertIsOff()
            assertEquals(emptyList<Work>(), favoriteWorks(context))
        }
    }

    @Test fun heartUpdatesInPlaceAndSurvivesRelaunch() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("app-language", 0).edit().putString("choice", "es").commit()
        context.getSharedPreferences("app-updates", 0).edit().putBoolean("automatic", false).commit()
        val existing = StarterCatalog.works.first { it.title == "Tower of God" }
        val work = Work("Prueba de favoritos", "https://comic.example.org/series", "Web · comic.example.org", language = "es")
        context.getSharedPreferences("library", 0).edit()
            .putString("remote", JSONArray().put(CatalogStore.encodeWork(existing)).toString()).commit()
        ReadingLog(context).use { it.started(work) }
        val add = "Añadir a favoritos: " + work.title
        val remove = "Quitar de favoritos: " + work.title

        ActivityScenario.launch(MainActivity::class.java).use {
            control("Biblioteca").performClick()
            control("Historial").performClick()
            control(add).performTouchInput { click() }
            control(remove).assertIsDisplayed()
            assertEquals(setOf(existing.url, work.url), favoriteWorks(context).map { it.url }.toSet())
            control(remove).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            control("Biblioteca").performClick()
            compose.waitUntil(15_000) {
                compose.onAllNodes(hasContentDescription("Favoritos") and isSelected()).fetchSemanticsNodes().size == 1
            }
            // Library navigation moves the whole pager after the new tab is composed.
            compose.mainClock.advanceTimeBy(500)
            compose.waitForIdle()
            val heart = control(remove).assertIsDisplayed()
            val bounds = heart.fetchSemanticsNode().boundsInRoot
            val controlsAtTap = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()
                .filter { it.boundsInRoot.contains(bounds.center) }
                .flatMap { if (SemanticsProperties.ContentDescription in it.config) it.config[SemanticsProperties.ContentDescription] else emptyList() }
            assertFalse("Navigation covers the favorite action: $controlsAtTap", "Inicio" in controlsAtTap || "Biblioteca" in controlsAtTap || "Cuenta" in controlsAtTap)
            heart.performTouchInput { click() }
            compose.waitForIdle()
            assertEquals("Tap at $bounds, controls $controlsAtTap", listOf(existing.url), favoriteWorks(context).map { it.url })
            control("Historial").performClick()
            control(add).assertIsDisplayed()
        }
    }
}
