package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class WorkIdentityTest {
    @Test fun deduplicatesVisibleWorksWithoutDeletingEditions(){
        val a=Work("Deliciosa serpiente","https://uchuujinmangas.com/manga/a","Uchuujin Mangas",genres=listOf("Aventura 1"))
        val b=Work("deliciosa serpiente","https://zonatmo.org/library/manga/4/b","ZonaTMO",genres=listOf("Adventure"))
        val c=a.copy(url="https://uchuujinmangas.com/manga/c",title="Deliciosa Serpiente")
        val index=CatalogLocalIndex(listOf(a,b,c))
        assertEquals(1,index.works.size)
        assertEquals(3,index.identity.editions(index.works.single()).size)
        assertEquals(1,index.find("deliciosa serpiente").size)
        assertTrue(index.identity.same(a,b))
        assertEquals(1,GenreTags.groups(index.works).getValue("adventure").size)
    }
    @Test fun aliasesKeepDifferentLanguageEditions(){
        val a=Work("Cómo criar villanos correctamente","https://uchuujinmangas.com/manga/a","Uchuujin Mangas",language="es",aliases=listOf("How to raise villains"))
        val b=Work("How to raise villains","https://zonatmo.org/library/manga/4/b","ZonaTMO",language="en")
        val index=CatalogLocalIndex(listOf(a,b),"en")
        assertEquals("How to raise villains",index.works.single().title)
        assertEquals(1,index.find("como criar villanos correctamente").size)
    }
    @Test fun conflictingAuthorsAndShortTitlesStaySeparate(){
        val a=Work("Long identical title","https://uchuujinmangas.com/manga/a","Uchuujin Mangas",artists=listOf("Author A"))
        val b=Work(a.title,"https://zonatmo.org/library/manga/4/b","ZonaTMO",artists=listOf("Author B"))
        assertEquals(2,WorkIdentity(listOf(a,b)).works.size)
        assertEquals(2,WorkIdentity(listOf(a.copy(title="Love",artists=emptyList()),b.copy(title="Love",artists=emptyList()))).works.size)
    }
    @Test fun normalizesGenresAndNumberedTags(){
        assertEquals("adventure",GenreTags.key("Aventura 2"))
        assertEquals("adventure",GenreTags.key("Adventure"))
        assertEquals("action",GenreTags.key("Ação"))
        assertEquals("Aventura",GenreTags.label("adventure","pt"))
    }
}
