package com.osorio.freemanga

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class MangoAndDiscoveryTest {
    @Test fun publicSynonymsFindTheRequestedWorksAcrossLanguages() {
        val catalog = CatalogLocalIndex(StarterCatalog.works)
        assertEquals("Goblin Inc.", catalog.findRanked(listOf("goblin inc")).first().title)
        assertEquals("The Otherworldly Family Man", catalog.findRanked(listOf("otherwordly man")).first().title)
        val original = catalog.findRanked(listOf("frieren")).first()
        assertTrue(original.url.endsWith("/12447/sousou-no-frieren"))
        val sideStory = original.copy(title = "Sousou no Frieren: Betsutan", aliases = emptyList(),
            cover = null, url = "https://zonatmo.org/library/manga/1/betsutan")
        assertEquals(original, CatalogLocalIndex(listOf(sideStory, original)).findRanked(listOf("Frieren")).first())
        assertFalse(EditionCompatibility.sameWork(original, sideStory))
    }

    @Test fun firstSourceAppearsWhileAnotherSourceIsStillWaiting() = runBlocking {
        val slow = Sources.all.first { it.name == "MangaDex" }
        val series = StarterCatalog.works.first { it.title == "Goblin Inc." }
        val quick = Sources.match(series.url)!!
        val released = CompletableDeferred<Unit>()
        val session = LiveCatalogSession(listOf(slow, quick), "goblin inc", { source, _, _ ->
            if (source == slow) released.await()
            CatalogResult(source, if (source == quick) listOf(series) else emptyList(), Status.OK)
        }, pauseMs = 0L)
        val result = withTimeout(1500) {
            session.next { if (it.works.any { work -> work.url == series.url }) released.complete(Unit) }
        }
        assertEquals(listOf(series), result.works)
    }

    @Test fun claimingARecipeNeedsBothTheChallengeAndUnspentMangoes() {
        assertEquals(30, MangoRecipes.all.size)
        assertTrue(MangoRecipes.all.filter { it.goal == ReadingGoal.Genres }.all { it.target(MangoRecipes.maxTier) <= 20 })
        val recipe = MangoRecipes.all.first()
        val full = MangoProgress().afterReading(PagesPerMango)
        assertTrue(MangoProgress().challengeComplete(recipe, PagesPerMango))
        assertFalse(MangoProgress().canUnlock(recipe, PagesPerMango))
        assertEquals(1, full.available)
        assertEquals(full, full.redeem(recipe, recipe.target(1) - 1))
        val claimed = full.redeem(recipe, recipe.target(1))
        assertEquals(1, claimed.levels[recipe.id])
        assertEquals(0, claimed.available)
        assertEquals(claimed, claimed.afterReading(PagesPerMango))
        assertEquals(claimed, claimed.redeem(recipe, recipe.target(2)))
        assertTrue(recipe.target(13) > recipe.target(2))
        assertTrue(recipe.cost(13) > recipe.cost(2))
    }
}
