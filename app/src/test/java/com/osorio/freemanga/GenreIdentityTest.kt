package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test

class GenreIdentityTest {
    @Test fun spellingAndLanguageShareOneId(){
        listOf("Girls Love","Girls' Love","Girls’ Love","GIRLS-LOVE","GL","Yuri","Amor entre chicas","Amor entre garotas").forEach{
            assertEquals(it,"girls love",GenreTags.key(it))
        }
        listOf("Boys Love","Boys' Love","BL","Yaoi","Amor entre chicos").forEach{assertEquals("boys love",GenreTags.key(it))}
        listOf("Aventura","Adventure","Aventura 1","Aventura 2","Aventuras","冒険").forEach{assertEquals("adventure",GenreTags.key(it))}
        listOf("Ciencia ficción","Science Fiction","Sci-Fi","Ficção científica").forEach{assertEquals("sci-fi",GenreTags.key(it))}
        assertEquals("slice of life",GenreTags.key("Slice-of-Life"))
        assertEquals("slice of life",GenreTags.key("Cotidiano"))
        assertEquals("Girls' Love",GenreTags.label("girls love","en"))
    }
    @Test fun groupingAndSearchDeduplicateTags(){
        val a=Work("Title A","https://uchuujinmangas.com/manga/a","Uchuujin Mangas",genres=listOf("Girls' Love","Girls Love","GL","Aventura"))
        val b=Work("Title B","https://uchuujinmangas.com/manga/b","Uchuujin Mangas",genres=listOf("Yuri","Adventure"))
        val groups=GenreTags.groups(listOf(a,b))
        assertEquals(setOf("girls love","adventure"),groups.keys)
        assertEquals(2,groups.getValue("girls love").size)
        assertEquals(2,CatalogLocalIndex(listOf(a,b)).find("Amor entre chicas").size)
        assertEquals(2,CatalogLocalIndex(listOf(a,b)).find("Adventure").size)
    }
    @Test fun distinctConceptsStaySeparate(){
        assertNotEquals(GenreTags.key("Romance"),GenreTags.key("Office romance"))
        assertNotEquals(GenreTags.key("Girls Love"),GenreTags.key("Boys Love"))
        assertNotEquals(GenreTags.key("Fantasy"),GenreTags.key("Dark fantasy"))
        assertEquals("4 koma",GenreTags.key("4-koma"))
        assertEquals("unknown tag",GenreTags.key("Unknown-tag"))
    }
    @Test fun backFollowsActualVisits(){
        var history=emptyList<Int>()
        history=NavigationHistory.visit(history,0,5)
        history=NavigationHistory.visit(history,5,6)
        history=NavigationHistory.visit(history,6,2)
        val (first,remaining)=NavigationHistory.back(history,2)
        assertEquals(6,first)
        val (second,next)=NavigationHistory.back(remaining,6)
        assertEquals(5,second)
        assertEquals(0,NavigationHistory.back(next,5).first)
        assertEquals(0,NavigationHistory.back(emptyList(),0).first)
        assertTrue(NavigationHistory.visit(emptyList(),1,1).isEmpty())
    }
}
