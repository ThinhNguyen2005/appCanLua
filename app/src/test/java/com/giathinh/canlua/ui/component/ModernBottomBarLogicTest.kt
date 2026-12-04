package com.giathinh.canlua.ui.component

import com.giathinh.canlua.ui.navigation.BottomNavItem
import org.junit.Assert.assertEquals
import org.junit.Test

class ModernBottomBarLogicTest {

    @Test
    fun `farmer and trader bottom bars share compact 4-tab layout starting with SCALE`() {
        assertEquals(4, BottomNavItem.farmerNavItems.size)
        assertEquals(4, BottomNavItem.traderNavItems.size)
        assertEquals(BottomNavItem.SCALE, BottomNavItem.farmerNavItems.first())
        assertEquals(BottomNavItem.SCALE, BottomNavItem.traderNavItems.first())
    }

    @Test
    fun `visualSlotCount reserves middle slot only when center add action is present`() {
        assertEquals(5, visualSlotCount(tabCount = 4, hasCenterAction = true))
        assertEquals(4, visualSlotCount(tabCount = 4, hasCenterAction = false))
    }

    @Test
    fun `visualSlotIndex skips center add slot 2 for tabs on the right side`() {
        assertEquals(0, visualSlotIndex(selectedTabIndex = 0, tabCount = 4, hasCenterAction = true))
        assertEquals(1, visualSlotIndex(selectedTabIndex = 1, tabCount = 4, hasCenterAction = true))
        assertEquals(3, visualSlotIndex(selectedTabIndex = 2, tabCount = 4, hasCenterAction = true))
        assertEquals(4, visualSlotIndex(selectedTabIndex = 3, tabCount = 4, hasCenterAction = true))
    }

    @Test
    fun `visualSlotIndex maps sequentially when center add action is absent`() {
        for (idx in 0 until 4) {
            assertEquals(idx, visualSlotIndex(selectedTabIndex = idx, tabCount = 4, hasCenterAction = false))
        }
    }
}
