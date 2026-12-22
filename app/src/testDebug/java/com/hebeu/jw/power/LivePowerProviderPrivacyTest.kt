package com.hebeu.jw.power

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LivePowerProviderPrivacyTest {
    @Test fun publicLiveBuildExposesManualReadingsOnly() = runBlocking {
        val provider = powerProvider()
        assertTrue(provider is ManualPowerProvider)
        assertEquals(PowerCapability.MANUAL_ONLY, provider.capabilities().capability)
        assertFalse(provider.capabilities().canBrowseRooms)
        assertFalse(provider.capabilities().canAutoRefresh)
        assertTrue(provider.communities().isEmpty())
    }
}
