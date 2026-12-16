package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class GardenProgressTest{
    @Test fun continuousGrowthAndCycle(){
        assertEquals(0f,GardenProgress.from(0.0).fraction,0f)
        assertEquals(.5f,GardenProgress.from(6.0).fraction,.0001f)
        assertEquals(0,GardenProgress.from(11.99).grown)
        assertEquals(1,GardenProgress.from(12.0).grown)
        assertEquals(0f,GardenProgress.from(12.0).fraction,0f)
        assertEquals(0,GardenProgress.from(120.0).species)
        assertEquals(10,GardenProgress.from(120.0).grown)
    }
}
