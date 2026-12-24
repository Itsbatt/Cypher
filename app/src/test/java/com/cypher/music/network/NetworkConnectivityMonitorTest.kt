package com.cypher.music.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkConnectivityMonitorTest {

    @Test
    fun `returns true only when both internet and validated capabilities are present`() {
        assertTrue(isNetworkValidatedOnline(hasInternet = true, isValidated = true))
        assertFalse(isNetworkValidatedOnline(hasInternet = true, isValidated = false))
        assertFalse(isNetworkValidatedOnline(hasInternet = false, isValidated = true))
        assertFalse(isNetworkValidatedOnline(hasInternet = false, isValidated = false))
    }
}
