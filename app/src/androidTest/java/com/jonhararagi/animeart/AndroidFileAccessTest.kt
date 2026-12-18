package com.jonhararagi.animeart

import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidFileAccessTest {
    @Test
    fun nativeAppStartsWithoutWebViewOrBroadStoragePermissions() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val content = activity.findViewById<ViewGroup>(android.R.id.content)
                assertTrue("The default launch must be the native Compose experience", content.getChildAt(0) is ComposeView)
                assertFalse(
                    "The native launch must not create a WebView",
                    containsWebView(content)
                )

                val packageInfo = activity.packageManager.getPackageInfo(
                    activity.packageName,
                    android.content.pm.PackageManager.GET_PERMISSIONS
                )
                val requested = packageInfo.requestedPermissions.orEmpty().toSet()
                assertFalse("Image import must not request broad storage permission",
                    requested.contains(android.Manifest.permission.READ_EXTERNAL_STORAGE))
                assertFalse("Image import must not request broad image permission",
                    requested.contains("android.permission.READ_MEDIA_IMAGES"))
                assertFalse("Image import must not request broad video permission",
                    requested.contains("android.permission.READ_MEDIA_VIDEO"))
            }
        }
    }

    private fun containsWebView(view: android.view.View): Boolean {
        if (view is android.webkit.WebView) return true
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                if (containsWebView(view.getChildAt(index))) return true
            }
        }
        return false
    }
}
