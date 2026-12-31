package com.geoauto.app.benchmark

import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GeoSweepMacrobenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun coldStartup() = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        iterations = 5,
        startupMode = StartupMode.COLD,
        setupBlock = { prepareFirstRun(device) },
    ) {
        startActivityAndWait()
        check(device.wait(Until.hasObject(By.pkg(TARGET_PACKAGE)), UI_TIMEOUT_MS))
    }

    @Test
    fun mapPanFrameTiming() = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        iterations = 5,
        startupMode = StartupMode.WARM,
        setupBlock = { prepareFirstRun(device) },
    ) {
        startActivityAndWait()
        check(device.wait(Until.hasObject(By.desc("Map layers")), UI_TIMEOUT_MS))
        val width = device.displayWidth
        val height = device.displayHeight
        repeat(8) {
            device.swipe(
                width * 3 / 4,
                height / 2,
                width / 4,
                height / 2,
                18,
            )
        }
    }

    private fun prepareFirstRun(device: UiDevice) {
        device.executeShellCommand("pm grant $TARGET_PACKAGE android.permission.ACCESS_COARSE_LOCATION")
        device.executeShellCommand("pm grant $TARGET_PACKAGE android.permission.ACCESS_FINE_LOCATION")
        device.executeShellCommand("pm grant $TARGET_PACKAGE android.permission.POST_NOTIFICATIONS")
        device.pressHome()
        device.executeShellCommand("am start -n $TARGET_PACKAGE/com.geoauto.app.ui.MainActivity")
        device.wait(Until.findObject(By.text("I Understand")), 3000)?.click()
        device.wait(Until.findObject(By.text("Not Now")), 1500)?.click()
        check(device.wait(Until.hasObject(By.desc("Map layers")), UI_TIMEOUT_MS))
        device.pressHome()
    }

    private companion object {
        const val TARGET_PACKAGE = "app.geosweep.benchmark"
        const val UI_TIMEOUT_MS = 15_000L
    }
}
