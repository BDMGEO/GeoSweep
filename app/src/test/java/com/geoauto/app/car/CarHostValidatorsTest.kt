package com.geoauto.app.car

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarHostValidatorsTest {
    @Test
    fun releaseApplicationFlagsEnforceHostAllowlist() {
        assertFalse(CarHostValidators.shouldAllowAllCarHosts(0))
    }

    @Test
    fun debuggableApplicationFlagsAllowAllHostsForDhuTesting() {
        assertTrue(CarHostValidators.shouldAllowAllCarHosts(ApplicationInfo.FLAG_DEBUGGABLE))
    }
}
