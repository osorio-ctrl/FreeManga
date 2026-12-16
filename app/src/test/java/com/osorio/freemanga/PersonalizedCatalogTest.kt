package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class PersonalizedCatalogTest{
    private fun work(name:String,genres:List<String>,artists:List<String>)=
        Work(name,"https://manga-oni.com/manga/"+name.lowercase().replace(" ","-")+"/","Manga Oni",genres=genres,artists=artists)
    @Test fun actualHistoryPromotesGenresTagsAndArtistsWithoutChangingSearch(){
        val read=work("Already read",listOf("Fantasy","Villainess"),listOf("Artist One"))
        val favorite=work("Matching artist",listOf("Fantasy"),listOf("Artist One"))
        val tag=work("Matching tag",listOf("Villainess"),listOf("Artist Two"))
        val other=work("Other work",listOf("Comedy"),listOf("Artist Three"))
        val feed=CatalogLocalIndex(listOf(other,read))
        val archive=CatalogLocalIndex(listOf(other,read,tag,favorite))
        val before=archive.findTitles("other work")
        val result=PersonalizedCatalog.build(feed,archive,listOf(ReadingAffinity(read,100,5,3)))
        assertEquals("@personal",result.shelves.keys.first())
        assertEquals(favorite.url,result.shelves.getValue("@personal").first().url)
        assertTrue(result.shelves.getValue("@personal").none{it.url==read.url})
        assertTrue(result.shelves.containsKey("villainess"))
        assertEquals("Artist One",result.artistLabels.values.single())
        assertEquals(listOf(favorite.url,read.url),result.shelves.getValue("@artist:artist one").map{it.url})
        assertTrue(result.shelves.containsKey("comedy"))
        assertEquals(before,archive.findTitles("other work"))
    }
    @Test fun openingWithoutReadingDoesNotPersonalize(){
        val a=work("Unread",listOf("Fantasy"),listOf("Artist One"))
        val index=CatalogLocalIndex(listOf(a))
        val result=PersonalizedCatalog.build(index,index,listOf(ReadingAffinity(a,0,0,0)))
        assertEquals(index.shelves,result.shelves)
        assertEquals(0,result.priorityCount)
    }
}
