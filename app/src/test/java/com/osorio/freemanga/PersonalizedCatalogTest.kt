package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class PersonalizedCatalogTest{
    private fun work(name:String,genres:List<String>,artists:List<String>)=
        Work(name,"https://manga-oni.com/manga/"+name.lowercase().replace(" ","-")+"/","Manga Oni",genres=genres,artists=artists)
    @Test fun reordersExistingGenresAndBoostsArtistsWithoutNewShelves(){
        val read=work("Already read",listOf("Fantasy","Villainess"),listOf("Artist One"))
        val favorite=work("Matching artist",listOf("Fantasy"),listOf("Artist One"))
        val same=work("Other artist",listOf("Fantasy"),listOf("Artist Two"))
        val other=work("Other work",listOf("Comedy"),listOf("Artist Three"))
        val feed=CatalogLocalIndex(listOf(other,same,favorite))
        val archive=CatalogLocalIndex(listOf(other,read,same,favorite))
        val before=archive.findTitles("other work")
        val result=PersonalizedCatalog.build(feed,archive,listOf(ReadingAffinity(read,100,5,3)))
        assertEquals(feed.shelves.keys.toSet(),result.shelves.keys.toSet())
        assertEquals(feed.shelves.keys.filter{it.startsWith("@")},result.shelves.keys.filter{it.startsWith("@")})
        assertTrue(result.shelves.keys.indexOf("fantasy")<result.shelves.keys.indexOf("comedy"))
        assertEquals(favorite.url,result.shelves.getValue("fantasy").first().url)
        for(key in feed.shelves.keys)assertEquals(feed.shelves.getValue(key).toSet(),result.shelves.getValue(key).toSet())
        assertEquals(before,archive.findTitles("other work"))
    }
    @Test fun openingWithoutReadingDoesNotPersonalize(){
        val a=work("Unread",listOf("Fantasy"),listOf("Artist One"))
        val index=CatalogLocalIndex(listOf(a))
        assertEquals(index.shelves,PersonalizedCatalog.build(index,index,listOf(ReadingAffinity(a,0,0,0))).shelves)
    }
}
