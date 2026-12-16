package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class NavigationPagesTest{
    @Test fun orderedTabsCrossMenuBoundaries(){
        assertEquals(listOf(0,0,0,1,1,2,2,2),(0 until NavigationPages.count).map(NavigationPages::menu))
        assertEquals(3,NavigationPages.nextMenu(1,1))
        assertEquals(5,NavigationPages.nextMenu(4,1))
        assertEquals(0,NavigationPages.nextMenu(3,-1))
        assertEquals(5,NavigationPages.nextMenu(6,1))
    }
}
