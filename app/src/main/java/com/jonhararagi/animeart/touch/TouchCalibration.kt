package com.jonhararagi.animeart.touch

import android.content.Context
import android.os.Build
import android.view.ViewConfiguration
import android.view.WindowManager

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

object TouchProfileAdvisor {
    fun recommend(averageErrorDp: Float?, sampleCount: Int): TouchProfileMode? {
        if (sampleCount < 9 || averageErrorDp == null || !averageErrorDp.isFinite()) return null
        return when {
            averageErrorDp >= 12f -> TouchProfileMode.PRECISION
            averageErrorDp <= 4f -> TouchProfileMode.FAST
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
            @Suppress("DEPRECATION")
            val refreshRate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.display?.refreshRate ?: 0f
            } else {
                (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                    .defaultDisplay.refreshRate
            }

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
