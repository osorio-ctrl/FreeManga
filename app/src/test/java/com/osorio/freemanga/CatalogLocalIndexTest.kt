package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class CatalogLocalIndexTest {
    @Test fun accentInsensitiveWithoutRenaming(){
        val w=Work("Cómo criar Villanos correctamente","https://example.com/manga/villanos","test")
        val index=CatalogLocalIndex(listOf(w))
        assertEquals(listOf(w),index.find("como criar villanos correctamente"))
        assertEquals("Cómo criar Villanos correctamente",index.find("villanos").single().title)
        assertTrue(index.find("unrelated").isEmpty())
    }
    @Test fun retainsAliasesAndGenres(){
        val w=Work("森","https://example.com/manga/forest","test",aliases=listOf("Forest"),genres=listOf("Fantasía"))
        val index=CatalogLocalIndex(listOf(w))
        assertEquals(listOf(w),index.find("fantasia"))
        assertEquals(listOf(w),index.find("forest"))
        assertEquals(listOf(w),index.find("森"))
    }
}
