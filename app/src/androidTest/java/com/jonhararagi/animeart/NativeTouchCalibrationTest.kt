package com.jonhararagi.animeart

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jonhararagi.animeart.touch.TouchCalibrationProfile
import com.jonhararagi.animeart.touch.TouchCalibrationRepository
import com.jonhararagi.animeart.touch.TouchProfileMode
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeTouchCalibrationTest {
    @Test
    fun displayDiagnosticsReadAndroidExposedMetrics() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val diagnostics = com.jonhararagi.animeart.touch.TouchDisplayDiagnostics.read(context)

        org.junit.Assert.assertTrue(diagnostics.widthPixels > 0)
        org.junit.Assert.assertTrue(diagnostics.heightPixels > 0)
        org.junit.Assert.assertTrue(diagnostics.densityDpi > 0)
        org.junit.Assert.assertTrue(diagnostics.touchSlopPixels >= 0)
    }

    @Test
    fun profilePersistsLocallyAndResetRestoresBalancedDefaults() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = TouchCalibrationRepository(context)
        val expected = TouchCalibrationProfile(
            mode = TouchProfileMode.CUSTOM,
            strokeStabilization = 0.55f,
            zoomSensitivity = 1.18f,
            touchTargetScale = 1.24f
        )

        repository.save(expected)
        assertEquals(expected, repository.load())

        val reset = repository.reset()
        assertEquals(TouchProfileMode.BALANCED, reset.mode)
        assertEquals(TouchCalibrationProfile.preset(TouchProfileMode.BALANCED), repository.load())
    }
}
