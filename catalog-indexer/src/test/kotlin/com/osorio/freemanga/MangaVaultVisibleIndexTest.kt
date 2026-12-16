package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class MangaVaultVisibleIndexTest{
    @Test fun sameSeriesVisibleLinksOnly(){
        val w=Work("Fixture","https://mangavault.lat/manga/fixture-aae196","MangaVault",language="es")
        val rows=EpisodeIndex.mangaVaultVisibleIndex("""[
            ["https://mangavault.lat/manga/fixture-aae196/12.5","Capítulo 12.5"],
            ["https://mangavault.lat/manga/fixture-aae196/0","Capítulo 0"],
            ["https://mangavault.lat/manga/other/1","Capítulo 1"],
            ["https://example.org/manga/fixture-aae196/1","Capítulo 1"],
            ["https://mangavault.lat/manga/fixture-aae196/2","Capítulo 2"]
        ]""",w)
        assertEquals(listOf("0","2","12.5"),rows.map{it.number})
        assertTrue(rows.all{it.source==w.source})
    }
}
