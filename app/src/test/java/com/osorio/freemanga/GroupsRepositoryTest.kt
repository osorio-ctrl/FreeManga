package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class GroupsRepositoryTest {
    @Test fun removesRetiredAndExternalGroups(){
        val html="""<main><a href="/groups/73/miyagi-sensei"><h3>MiyagiComics</h3><img src="https://storage2.zonatmo.org/logo.webp"></a>
            <a href="https://lectortmo.online/grupos/other">Old</a><a href="https://elsewhere.org/groups/1/fake">Fake</a></main>"""
        val groups=GroupsRepository.parseZonaGroups(html,"https://zonatmo.org/groups")
        assertEquals(1,groups.size);assertEquals("MiyagiComics",groups[0].name);assertNotNull(groups[0].avatar)
    }
    @Test fun readsPublishedReactionsAndMediaWithoutInventingCounts(){
        val html="""<article data-post-id="12"><a href="/u/alex">Alex</a><a href="/comunidad/12">Post</a>
            <div class="post-content">Hola<img src="https://storage2.zonatmo.org/a.gif"></div><span data-likes-count="4">4</span></article>"""
        val post=GroupsRepository.parsePosts(html,"https://zonatmo.org/comunidad","ZonaTMO").single()
        assertEquals("Alex",post.author);assertEquals("4",post.likes);assertNull(post.comments)
        assertEquals(listOf("https://storage2.zonatmo.org/a.gif"),post.media)
    }
}