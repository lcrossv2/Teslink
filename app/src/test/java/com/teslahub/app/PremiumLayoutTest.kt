package com.teslahub.app

import org.junit.Assert.*
import org.junit.Test

class PremiumLayoutTest {
    @Test fun smallPhoneStacksControlsAndSwatches() {
        val compact = PremiumLayout(320, 1f)
        assertFalse(compact.overlaidVehicle)
        assertFalse(compact.inlineQuickActions)
        assertEquals(3, compact.paintColumns)
    }

    @Test fun typicalPhoneUsesReferenceLayout() {
        val phone = PremiumLayout(393, 1f)
        assertTrue(phone.overlaidVehicle)
        assertTrue(phone.inlineQuickActions)
        assertEquals(6, phone.paintColumns)
    }

    @Test fun standard360DpPhoneKeepsQuickActionsInline() {
        val phone = PremiumLayout(360, 1f)
        assertTrue(phone.overlaidVehicle)
        assertTrue(phone.inlineQuickActions)
    }

    @Test fun largeTextStacksEvenOnWideScreens() {
        val largeText = PremiumLayout(600, 1.5f)
        assertFalse(largeText.overlaidVehicle)
        assertFalse(largeText.inlineQuickActions)
        assertEquals(3, largeText.paintColumns)
    }

    @Test fun showcaseUsesTheSavedNicknameWithoutRepeatingTheModel() {
        assertEquals("Gervásio", vehicleDisplayName(null))
        assertEquals("Gervásio", vehicleDisplayName("Tesla Model 3 Gervásio"))
        assertEquals("My electric car", vehicleDisplayName("My electric car"))
        assertEquals("Tesla Model 3", vehicleDisplayName("Tesla Model 3"))
    }
}
