package com.tiviinc.stream

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsHubScrollLogicTest {
    @Test fun hubResetsScrollToTop() = assertTrue(SettingsHubScrollLogic.resetsScroll(-1))
    @Test fun subPagesKeepTheirScroll() {
        assertFalse(SettingsHubScrollLogic.resetsScroll(0))
        assertFalse(SettingsHubScrollLogic.resetsScroll(6))
    }
}
