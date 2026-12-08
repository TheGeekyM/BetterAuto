package com.simoneluconi.betterauto.map.cameras

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraChimeTest {
    @Test
    fun chimesOnlyWhenTooFastAndClose() {
        assertTrue(CameraWatch.tooFast(90.0, 80, 250.0))
        assertFalse(CameraWatch.tooFast(84.0, 80, 250.0)) // within the 5 km/h margin
        assertFalse(CameraWatch.tooFast(90.0, 80, 450.0)) // still far
        assertFalse(CameraWatch.tooFast(120.0, null, 100.0)) // no limit known
    }
}
