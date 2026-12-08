package com.simoneluconi.betterauto.projection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneMirrorTest {
    @Test
    fun landscapePhoneFillsTheFrame() {
        // 3200×1440 phone in a 1280×720 frame: scale 0.4, 32 px bars above and below
        val p = PhoneMirror.toPhone(640f, 360f, 1280, 720, 3200, 1440)!!
        assertEquals(1600f, p.first, 0.01f)
        assertEquals(720f, p.second, 0.01f)
        assertNull(PhoneMirror.toPhone(640f, 10f, 1280, 720, 3200, 1440))
    }

    @Test
    fun portraitPhoneIsPillarboxed() {
        // 1440×3200 phone: scale 0.225, 324 px wide in the middle (478..802)
        assertNull(PhoneMirror.toPhone(100f, 360f, 1280, 720, 1440, 3200))
        val p = PhoneMirror.toPhone(478f + 162f, 0f, 1280, 720, 1440, 3200)!!
        assertEquals(720f, p.first, 0.5f)
        assertEquals(0f, p.second, 0.01f)
    }
}
