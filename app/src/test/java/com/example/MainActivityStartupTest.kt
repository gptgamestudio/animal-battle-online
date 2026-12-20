package com.example

import android.os.Looper
import android.view.ViewGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "sw411dp-w411dp-h914dp-normal-long-port-night-420dpi")
class MainActivityStartupTest {

    @Test
    fun `main activity launches in portrait night config with valid content container and theme`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        controller.setup()
        shadowOf(Looper.getMainLooper()).idle()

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

        controller.pause().stop().destroy()
    }
}
