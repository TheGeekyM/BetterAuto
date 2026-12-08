package com.simoneluconi.betterauto.assist

import com.simoneluconi.betterauto.assist.AutoClimateRules.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoClimateRulesTest {
    @Test
    fun comfortableCabinOffersNothing() {
        assertEquals(Action.NONE, AutoClimateRules.decide(cabinC = 22.0, outsideC = 25.0).action)
        assertEquals(Action.NONE, AutoClimateRules.decide(cabinC = 27.9, outsideC = 40.0).action)
        assertEquals(Action.NONE, AutoClimateRules.decide(cabinC = 14.1, outsideC = 0.0).action)
    }

    @Test
    fun noCabinReadingOffersNothing() {
        assertEquals(Action.NONE, AutoClimateRules.decide(cabinC = null, outsideC = 45.0).action)
    }

    @Test
    fun hotCabinOffersCoolingAtAComfortableTarget() {
        val mild = AutoClimateRules.decide(cabinC = 41.0, outsideC = 30.0)
        assertEquals(Action.COOL, mild.action)
        assertEquals(22, mild.targetC)
    }

    @Test
    fun scorchingOutsideRaisesTheCoolTargetSoItDoesNotBlastIce() {
        val scorching = AutoClimateRules.decide(cabinC = 48.0, outsideC = 42.0)
        assertEquals(Action.COOL, scorching.action)
        assertEquals(23, scorching.targetC)
    }

    @Test
    fun coldCabinOffersWarming() {
        val mild = AutoClimateRules.decide(cabinC = 9.0, outsideC = 10.0)
        assertEquals(Action.WARM, mild.action)
        assertEquals(23, mild.targetC)
        val freezing = AutoClimateRules.decide(cabinC = 2.0, outsideC = -5.0)
        assertEquals(Action.WARM, freezing.action)
        assertEquals(24, freezing.targetC)
    }
}
