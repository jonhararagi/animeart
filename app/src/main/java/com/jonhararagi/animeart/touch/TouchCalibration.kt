package com.jonhararagi.animeart.touch

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.sqrt

enum class TouchProfileMode {
    PRECISION,
    BALANCED,
    FAST,
    CUSTOM
}

data class TouchCalibrationProfile(
    val mode: TouchProfileMode = TouchProfileMode.BALANCED,
    val strokeStabilization: Float = 0.38f,
    val zoomSensitivity: Float = 1.0f,
    val touchTargetScale: Float = 1.08f
) {
    fun normalized(): TouchCalibrationProfile = copy(
        strokeStabilization = strokeStabilization.coerceIn(0f, 0.8f),
        zoomSensitivity = zoomSensitivity.coerceIn(0.7f, 1.4f),
        touchTargetScale = touchTargetScale.coerceIn(1f, 1.3f)
    )

    companion object {
        fun preset(mode: TouchProfileMode): TouchCalibrationProfile = when (mode) {
            TouchProfileMode.PRECISION -> TouchCalibrationProfile(
                mode = mode,
                strokeStabilization = 0.62f,
                zoomSensitivity = 0.85f,
                touchTargetScale = 1.22f
            )
            TouchProfileMode.BALANCED -> TouchCalibrationProfile(
                mode = mode,
                strokeStabilization = 0.38f,
                zoomSensitivity = 1.0f,
                touchTargetScale = 1.08f
            )
            TouchProfileMode.FAST -> TouchCalibrationProfile(
                mode = mode,
                strokeStabilization = 0.08f,
                zoomSensitivity = 1.25f,
                touchTargetScale = 1.0f
            )
            TouchProfileMode.CUSTOM -> TouchCalibrationProfile()
        }
    }
}

class TouchCalibrationRepository(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    fun load(): TouchCalibrationProfile {
        val mode = runCatching {
            TouchProfileMode.valueOf(
                preferences.getString(KEY_MODE, TouchProfileMode.BALANCED.name)
                    ?: TouchProfileMode.BALANCED.name
            )
        }.getOrDefault(TouchProfileMode.BALANCED)

        return TouchCalibrationProfile(
            mode = mode,
            strokeStabilization = preferences.getFloat(KEY_STABILIZATION, 0.38f),
            zoomSensitivity = preferences.getFloat(KEY_ZOOM, 1.0f),
            touchTargetScale = preferences.getFloat(KEY_TARGET_SCALE, 1.08f)
        ).normalized()
    }

    fun save(profile: TouchCalibrationProfile) {
        val safeProfile = profile.normalized()
        preferences.edit()
            .putString(KEY_MODE, safeProfile.mode.name)
            .putFloat(KEY_STABILIZATION, safeProfile.strokeStabilization)
            .putFloat(KEY_ZOOM, safeProfile.zoomSensitivity)
            .putFloat(KEY_TARGET_SCALE, safeProfile.touchTargetScale)
            .apply()
    }

    fun reset(): TouchCalibrationProfile {
        val profile = TouchCalibrationProfile.preset(TouchProfileMode.BALANCED)
        save(profile)
        return profile
    }

    companion object {
        private const val PREFERENCES_NAME = "kapiart_touch_calibration"
        private const val KEY_MODE = "profile_mode"
        private const val KEY_STABILIZATION = "stroke_stabilization"
        private const val KEY_ZOOM = "zoom_sensitivity"
        private const val KEY_TARGET_SCALE = "touch_target_scale"
    }
}

data class TouchTraceSample(
    val xPixels: Float,
    val yPixels: Float,
    val uptimeMillis: Long,
    val pressure: Float,
    val pointerType: String
)

data class TouchTraceMetrics(
    val sampleCount: Int,
    val elapsedMillis: Long,
    val meanDeviationDp: Float,
    val averageEventIntervalMillis: Float,
    val maximumEventIntervalMillis: Long,
    val averagePressure: Float,
    val pointerTypes: Set<String>
)

object TouchTraceAnalyzer {
    fun analyze(samples: List<TouchTraceSample>, density: Float): TouchTraceMetrics? {
        if (samples.size < 2 || !density.isFinite() || density <= 0f) return null

        val first = samples.first()
        val last = samples.last()
        val deltaX = last.xPixels - first.xPixels
        val deltaY = last.yPixels - first.yPixels
        val lineLength = sqrt(deltaX * deltaX + deltaY * deltaY)

        val deviationPixels = samples.map { sample ->
            if (lineLength > 0.001f) {
                abs(
                    deltaY * sample.xPixels -
                        deltaX * sample.yPixels +
                        last.xPixels * first.yPixels -
                        last.yPixels * first.xPixels
                ) / lineLength
            } else {
                val x = sample.xPixels - first.xPixels
                val y = sample.yPixels - first.yPixels
                sqrt(x * x + y * y)
            }
        }
        val intervals = samples.zipWithNext { start, end ->
            (end.uptimeMillis - start.uptimeMillis).coerceAtLeast(0L)
        }.filter { it > 0L }
        val elapsed = (last.uptimeMillis - first.uptimeMillis).coerceAtLeast(0L)

        return TouchTraceMetrics(
            sampleCount = samples.size,
            elapsedMillis = elapsed,
            meanDeviationDp = deviationPixels.average().toFloat() / density,
            averageEventIntervalMillis = intervals.takeIf { it.isNotEmpty() }
                ?.average()?.toFloat() ?: 0f,
            maximumEventIntervalMillis = intervals.maxOrNull() ?: 0L,
            averagePressure = samples.map { it.pressure.coerceIn(0f, 1.5f) }.average().toFloat(),
            pointerTypes = samples.map { it.pointerType }.filter { it.isNotBlank() }.toSet()
        )
    }
}

object TouchProfileAdvisor {
    /**
     * Tap-to-target distance measures the person's placement accuracy, not the digitizer.
     * Automatic recommendations therefore use a traced gesture's observed path instead.
     */
    fun recommend(averageErrorDp: Float?, sampleCount: Int): TouchProfileMode? {
        if (sampleCount < 9 || averageErrorDp == null || !averageErrorDp.isFinite()) return null
        return when {
            averageErrorDp >= 12f -> TouchProfileMode.PRECISION
            averageErrorDp <= 4f -> TouchProfileMode.FAST
            else -> TouchProfileMode.BALANCED
        }
    }

    fun recommendFromTrace(metrics: TouchTraceMetrics?): TouchProfileMode? {
        if (metrics == null || metrics.sampleCount < 8 || !metrics.meanDeviationDp.isFinite()) return null
        return when {
            metrics.meanDeviationDp >= 8f -> TouchProfileMode.PRECISION
            metrics.meanDeviationDp <= 2.5f &&
                metrics.maximumEventIntervalMillis <= 60L -> TouchProfileMode.FAST
            else -> TouchProfileMode.BALANCED
        }
    }
}

data class TouchDisplayDiagnostics(
    val widthPixels: Int,
    val heightPixels: Int,
    val densityDpi: Int,
    val refreshRateHz: Float,
    val touchSlopPixels: Int,
    val minimumFlingVelocityPixels: Int
) {
    companion object {
        fun read(context: Context): TouchDisplayDiagnostics {
            val metrics = context.resources.displayMetrics
            val viewConfiguration = ViewConfiguration.get(context)
            // Application contexts are not associated with a visual display on Android 11+.
            // DisplayManager is safe to query from the application context and may return no display.
            val refreshRate = runCatching {
                (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
                    ?.getDisplay(Display.DEFAULT_DISPLAY)
                    ?.refreshRate
            }.getOrNull() ?: 0f

            return TouchDisplayDiagnostics(
                widthPixels = metrics.widthPixels,
                heightPixels = metrics.heightPixels,
                densityDpi = metrics.densityDpi,
                refreshRateHz = refreshRate,
                touchSlopPixels = viewConfiguration.scaledTouchSlop,
                minimumFlingVelocityPixels = viewConfiguration.scaledMinimumFlingVelocity
            )
        }
    }
}
