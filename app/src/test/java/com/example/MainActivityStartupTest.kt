package com.example

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "sw411dp-w411dp-h914dp-normal-long-port-night-420dpi")
class MainActivityStartupTest {

    @Test
    fun `main activity onCreate attaches content container and applies non-floating no-action-bar theme`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val activityInfo = context.packageManager.getActivityInfo(
            ComponentName(context, MainActivity::class.java),
            PackageManager.GET_META_DATA
        )
        assertEquals(R.style.Theme_MyApplication, activityInfo.themeResource)

        // Use create()/destroy() so onCreate() -> enableEdgeToEdge() -> setContent() runs end-to-end
        // without leaving a live RESUMED Choreographer frame callback in the shared Robolectric JVM.
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        try {
            controller.create()
            val activity = controller.get()
            val content = activity.findViewById<ViewGroup>(android.R.id.content)
            assertNotNull("Activity window must provide android.R.id.content", content)
            assertTrue("Compose root view should be attached inside android.R.id.content", content.childCount > 0)

            val windowStyle = activity.theme.obtainStyledAttributes(
                intArrayOf(
                    android.R.attr.windowNoTitle,
                    android.R.attr.windowActionBar,
                    android.R.attr.windowIsFloating
                )
            )
            try {
                assertEquals("windowNoTitle must be true", true, windowStyle.getBoolean(0, false))
                assertEquals("windowActionBar must be false", false, windowStyle.getBoolean(1, true))
                assertEquals("windowIsFloating must be false", false, windowStyle.getBoolean(2, true))
            } finally {
                windowStyle.recycle()
            }
        } finally {
            controller.destroy()
        }
    }
}
