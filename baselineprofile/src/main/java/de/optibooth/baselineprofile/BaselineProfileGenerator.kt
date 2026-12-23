package de.optibooth.baselineprofile

import androidx.test.platform.app.InstrumentationRegistry
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Critical user journeys for the baseline profile: cold start into the live view, the template
 * picker, the gallery and the settings dialog. Run on the tablet:
 * `./gradlew :app:generateBaselineProfile` (reinstalls the app; test data only).
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        device.waitForIdle()
        // Settings (gear in the top bar) and back.
        device.findObject(By.desc(appText("common_settings")))?.let {
            it.click()
            device.wait(Until.hasObject(By.text(appText("common_done"))), 3_000)
            device.pressBack()
            device.waitForIdle()
        }
        // Gallery and back.
        device.findObject(By.descContains(appText("cd_gallery")))?.let {
            it.click()
            device.waitForIdle()
            device.pressBack()
            device.waitForIdle()
        }
    }

    /** Text of the app under test in the device language. */
    private fun appText(name: String): String {
        val res = InstrumentationRegistry.getInstrumentation().context.packageManager.getResourcesForApplication(PACKAGE)
        return res.getString(res.getIdentifier(name, "string", PACKAGE))
    }

    private companion object {
        const val PACKAGE = "de.optibooth"
    }
}
