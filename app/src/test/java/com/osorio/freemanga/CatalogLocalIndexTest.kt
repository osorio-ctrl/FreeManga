package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class CatalogLocalIndexTest {
    @Test fun accentInsensitiveWithoutRenaming(){
        val w=Work("Cómo criar Villanos correctamente","https://www.kumanga.com/manga/villanos","KuManga")
        val index=CatalogLocalIndex(listOf(w))
        assertEquals(listOf(w),index.find("como criar villanos correctamente"))
        assertEquals("Cómo criar Villanos correctamente",index.find("villanos").single().title)
        assertTrue(index.find("unrelated").isEmpty())
    }
    @Test fun searchKeepsTitleGenreArtistAndTagResultsSeparate(){
        val w=Work("Fantasy Hero","https://www.kumanga.com/manga/fantasy","KuManga",genres=listOf("Fantasía","Isekai"),artists=listOf("Fantasy Studio"))
        val index=CatalogLocalIndex(listOf(w))
        val sections=index.searchSections("fantasy")
        assertEquals(listOf(w),sections["Títulos"])
        assertEquals(listOf(w),sections["Géneros"])
        assertEquals(listOf(w),sections["Artistas"])
        assertEquals(listOf(w),index.searchSections("isekai")["Etiquetas"])
        assertNull(index.searchSections("isekai")["Títulos"])
    }
    @Test fun retiredSourcesExcludedFromIndex(){
        val retired=Work("Old title","https://lectortmo.online/manga/test","LectorTMO")
        assertTrue(CatalogLocalIndex(listOf(retired)).works.isEmpty())
    }
    @Test fun retainsAliasesAndGenres(){
        val w=Work("森","https://www.kumanga.com/manga/forest","KuManga",aliases=listOf("Forest"),genres=listOf("Fantasía"))
        val index=CatalogLocalIndex(listOf(w))
        assertEquals(listOf(w),index.find("fantasia"))
        assertEquals(listOf(w),index.find("forest"))
        assertEquals(listOf(w),index.find("森"))
    }
}
