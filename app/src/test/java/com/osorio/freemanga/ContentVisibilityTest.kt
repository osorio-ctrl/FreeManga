package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class ContentVisibilityTest{
    @Test fun allOffByDefaultAndIndependent(){
        assertFalse(ContentVisibility.allows(listOf("Yaoi"),emptySet()))
        assertFalse(ContentVisibility.allows(listOf("Yuri"),emptySet()))
        assertFalse(ContentVisibility.allows(listOf("Ecchi"),emptySet()))
        assertFalse(ContentVisibility.allows(listOf("Gore"),emptySet()))
        assertTrue(ContentVisibility.allows(listOf("Romance","Action"),emptySet()))
        assertTrue(ContentVisibility.allows(listOf("Boys' Love"),setOf("boys love")))
        assertFalse(ContentVisibility.allows(listOf("Yaoi","Gore"),setOf("boys love")))
        assertTrue(ContentVisibility.allows(listOf("Yaoi","Gore"),setOf("boys love","gore")))
    }
    @Test fun classificationAndGroupNames(){
        assertFalse(ContentVisibility.groupAllowed("BL Yaoi",emptySet()))
        assertTrue(ContentVisibility.groupAllowed("BL Yaoi",setOf("boys love")))
        assertFalse(ContentVisibility.allows(listOf("suggestive"),emptySet()))
        assertFalse(ContentVisibility.allows(listOf("18+"),emptySet()))
    }
}
