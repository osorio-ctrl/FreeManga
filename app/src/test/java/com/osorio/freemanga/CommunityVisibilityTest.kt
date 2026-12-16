package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class CommunityVisibilityTest{
    private val base=Work("Example","https://zonatmo.org/library/manga/1/example","ZonaTMO")
    private fun group(vararg works:Work)=CommunityGroup("Example group","https://zonatmo.org/groups/1/example","ZonaTMO",works=works.toList(),detailLoaded=true)
    @Test fun unknownAndRestrictedGroupsDoNotRender(){
        val safe=base.copy(genres=listOf("Action"))
        val bl=base.copy(genres=listOf("Yaoi"))
        val adult=base.copy(genres=listOf("R18"))
        assertFalse(CommunityVisibility.allows(group(base),emptySet()))
        assertFalse(CommunityVisibility.allows(group(safe,bl),emptySet()))
        assertFalse(CommunityVisibility.allows(group(safe,adult),emptySet()))
        assertTrue(CommunityVisibility.allows(group(safe),emptySet()))
        assertTrue(CommunityVisibility.allows(group(bl),setOf("boys love")))
        assertFalse(CommunityVisibility.allows(group(bl,adult),setOf("boys love")))
    }
}
