package com.osorio.freemanga

import org.junit.Assert.*
import org.junit.Test

class GrandChangesTwoTest {
    @Test fun popularPagesWrapInBothDirections() {
        assertEquals(0, PopularLoop.index(PopularLoop.midpoint, 20))
        assertEquals(19, PopularLoop.index(PopularLoop.midpoint - 1, 20))
        assertEquals(0, PopularLoop.index(PopularLoop.midpoint + 20, 20))
        assertEquals(4, PopularLoop.index(PopularLoop.center(4), 20))
    }

    @Test fun checksMultipleContentPreferencesIndependently() {
        val work = Work("Public series", "https://zonatmo.org/library/manga/1/public", "ZonaTMO",
            genres = listOf("horror", "Gore"), ranks = mapOf("publisher:adult" to 1))
        assertFalse(ContentPreferences.allows(work, ContentPreferences.defaults))
        assertTrue(ContentPreferences.allows(work, ContentPreferences.defaults + "adult"))
        assertFalse(ContentPreferences.allows(work, setOf("adult", "horror")))
    }

    @Test fun hiddenGenreWaitsForTagsMissingFromTheZonaTmoThumbnail() {
        val card = Work("Neighbors", "https://zonatmo.org/library/manhwa/1/neighbors", "ZonaTMO",
            ranks = TmoExtractor.audienceFlags("0"), category = "manhwa")
        val hideBl = ContentPreferences.defaults - "boys love"
        assertTrue(ContentPreferences.allows(card, ContentPreferences.defaults))
        assertFalse(ContentPreferences.allows(card, hideBl))
        val classified = card.copy(genres = listOf("Boys Love", "Yaoi (Soft)"),
            ranks = card.ranks + ("publisher:zona-genres" to 1))
        assertFalse(ContentPreferences.allows(classified, hideBl))
        assertFalse(ContentPreferences.allowsCommunity("BL Yaoi ♥", emptyList(), hideBl))
        assertFalse(ContentPreferences.allowsCommunity("Editorial", listOf(classified), hideBl))
        assertTrue(ContentPreferences.allowsCommunity("Editorial", listOf(classified,
            classified.copy(title = "Other", genres = listOf("Aventura"))), hideBl))
        assertFalse(ContentPreferences.allows(classified.copy(genres = listOf("Smut")), ContentPreferences.defaults))
        assertFalse(ContentPreferences.allows(card.copy(genres = listOf("Manhwa +19")), ContentPreferences.defaults))
        assertEquals("manhwa", GenreTags.key("Manhwa"))
    }

    @Test fun readsGenreDirectoryLabelsAndKeepsOfficialAddresses() {
        val directory = ZonaCatalog.parseGenres("""
            <main>
              <a href="/tag/boys-love"><span>Boys Love</span> <small>8,309</small></a>
              <a href="/tag/gore"><span>Gore</span> <small>705</small></a>
              <a href="https://example.org/tag/extra">Unrelated</a>
            </main>
        """.trimIndent(), "https://zonatmo.org/generos")
        assertEquals(listOf("boys love", "gore"), directory.map(ZonaGenre::key))
        assertEquals("https://zonatmo.org/tag/boys-love", directory.first().url)
    }

    @Test fun readsPublishedForumImagesRepliesAndNextPage() {
        val raw = """
            {"props":{"posts":{"data":[
              {"id":42,"content":"News","image_path":"https://storage.zonatmo.org/social/posts/example.webp",
               "link_cards":[{"title":"A good manga","url":"https://zonatmo.org/library/manga/7/a-good-manga"}],
               "comments":[{"id":4,"content":"First reply","user":{"name":"Anonymous"}}]}],
             "next_page_url":"https://zonatmo.org/comunidad?page=2"}}}
        """.trimIndent().replace("\"", "&quot;")
        val page = CommunityBoards.parseForum("<div id='app' data-page='$raw'></div>", "https://zonatmo.org/comunidad")
        val post = page.posts.single()
        assertEquals("https://zonatmo.org/comunidad/posts/42", post.url)
        assertEquals(NewsMediaKind.IMAGE, post.media.single().kind)
        assertEquals("A good manga", post.works.single().title)
        assertEquals("First reply", post.replies.single().body)
        assertEquals("https://zonatmo.org/comunidad?page=2", page.next)
    }

    @Test fun showsOnlyPublishedProjectsFromTheSelectedGroup() {
        val html = """
            <main>
              <section id="proyectos">
                <a href="/biblioteca?group=43">Ver todos</a>
                <a href="/library/manga/1/proyecto"><h4>Group project</h4></a>
              </section>
              <section><a href="/library/manga/9/related"><h4>Site recommendation</h4></a></section>
            </main>
        """.trimIndent()
        val board = CommunityBoards.boardFromHtml(html, "https://zonatmo.org/groups/43/a-group")
        assertEquals(listOf("Group project"), board.works.map(Work::title))
        assertEquals("https://zonatmo.org/biblioteca?group=43", board.nextProjects)
    }

    @Test fun restrictsEmbeddedPlayersToSupportedOrigins() {
        assertEquals("https://www.youtube.com/embed/fJ9rUzIMcZQ", NewsMediaParser.embedUrl("https://youtu.be/fJ9rUzIMcZQ"))
        assertEquals("https://player.vimeo.com/video/123456", NewsMediaParser.embedUrl("https://vimeo.com/123456"))
        assertNull(NewsMediaParser.embedUrl("https://vimeo.com.example.org/video/123456"))
    }
}
