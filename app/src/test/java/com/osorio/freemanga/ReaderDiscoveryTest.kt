package com.osorio.freemanga

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

class ReaderDiscoveryTest {
    @Test fun zoomPreservesThePinchPointAndRestoresNormalSwipes() {
        val zoom = ReaderZoom()
        zoom.transform(2f,Offset(50f,25f),Offset.Zero,200f,400f)
        assertEquals(Offset(-50f,-25f),zoom.offset)
        zoom.transform(5f,Offset.Zero,Offset(900f,0f),200f,400f)
        assertEquals(4f,zoom.scale,0f)
        assertEquals(300f,zoom.offset.x,0f)
        zoom.transform(.1f,Offset.Zero,Offset.Zero,200f,400f)
        assertEquals(Offset.Zero,zoom.offset)
        assertEquals(1f,zoom.scale,0f)
    }
    @Test fun recommendationsRespectHiddenContentAndExposeTheirSharedTraits() {
        fun work(id: Int,title: String,tags: List<String>,artist: String) =
            Work(title,"https://mangadex.org/title/$id","MangaDex",genres=tags,artists=listOf(artist))
        val anchor = work(1,"The Orchard",listOf("Fantasy","Cooking"),"A")
        val match = work(2,"Winter Menu",listOf("Cocina"),"A")
        val hidden = work(3,"Night Feast",listOf("Cocina","Fantasy"),"B")
        val unrelated = work(4,"Space Race",listOf("Sports"),"C")
        val index = CatalogLocalIndex(listOf(anchor,match,hidden,unrelated))
        val rows = index.similar(anchor) { it.url != hidden.url }
        assertEquals(listOf("Winter Menu"), rows.map { it.work.title })
        assertEquals(listOf("cooking"),rows.single().genres)
    }
}
