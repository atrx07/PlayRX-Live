package com.playrx.live

import org.junit.Assert.*
import org.junit.Test

class SyncProfileTest {
    @Test fun keyboardKeepsOffsetWhenAndroidRenumbersItsUsbPort() {
        val yamaha = syncProfile(11, "PSR-E463", "card=1;device=0", true)
        assertEquals(yamaha, syncProfile(11, "PSR-E463", "card=2;device=0", true))
        assertNotEquals(yamaha, syncProfile(11, "PSR-SX700", "card=1;device=0", true))
        assertNotEquals(yamaha, syncProfile(2, "Phone", "", false))
    }
}
