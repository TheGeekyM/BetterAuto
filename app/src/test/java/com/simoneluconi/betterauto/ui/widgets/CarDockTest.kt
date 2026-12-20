package com.simoneluconi.betterauto.ui.widgets

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class CarDockTest {
    @Test
    fun theStateReadsWhatTheCarSaidAndNothingElse() {
        val hvac = CarDock.parse(JSONObject("""{"id":1,"ok":true,"ac":true,"temp":22.5,"fan":3,"recirc":false}"""))
        assertEquals(CarDock.Hvac(ac = true, tempC = 22.5, fan = 3, recirc = false), hvac)
    }

    @Test
    fun aTapOnTheVolumeBarIsALevelOfTheCar() {
        assertEquals(0, CarDock.stepsTo(0f, 30))
        assertEquals(15, CarDock.stepsTo(0.5f, 30))
        assertEquals(30, CarDock.stepsTo(1.2f, 30))
    }
}
