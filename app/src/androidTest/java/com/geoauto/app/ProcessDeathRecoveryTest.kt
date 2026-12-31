package com.geoauto.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.geoauto.app.ui.GeoSweepFtueGate
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** These phases are invoked separately by the host workflow with a force-stop between them. */
@RunWith(AndroidJUnit4::class)
class ProcessDeathRecoveryTest {
    @Test
    fun prepareAcceptedNoticeForProcessRestart() {
        assumeTrue(phase() == "prepare")
        val prefs = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences(GeoSweepFtueGate.PREFS_NAME, 0)
        assertTrue(prefs.edit().putBoolean(GeoSweepFtueGate.KEY_HAS_ACCEPTED_SAFETY_NOTICE, true).commit())
    }

    @Test
    fun acceptedNoticeIsRestoredAfterProcessRestart() {
        assumeTrue(phase() == "verify")
        val prefs = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences(GeoSweepFtueGate.PREFS_NAME, 0)
        assertTrue(
            "Accepted safety notice state was lost across process death",
            prefs.getBoolean(GeoSweepFtueGate.KEY_HAS_ACCEPTED_SAFETY_NOTICE, false),
        )
    }

    private fun phase(): String? = InstrumentationRegistry.getArguments().getString("processDeathPhase")
}
