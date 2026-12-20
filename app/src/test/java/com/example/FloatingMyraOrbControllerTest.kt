package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.WindowManager
import com.example.voice.overlay.FloatingMyraOrbController
import com.example.voice.session.VoiceSessionPhase
import com.example.voice.wakeword.WakeListenerState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FloatingMyraOrbControllerTest {

    @Test
    fun floatingOrbDrawsAcrossAllWakeStatesAndSessionPhases() {
        val context = RuntimeEnvironment.getApplication()
        val controller = FloatingMyraOrbController(context) {}

        // Grant overlay permission isn't trivial without shadow Settings.canDrawOverlays,
        // so instantiate the inner FloatingOrbView via reflection to verify Canvas drawing directly.
        val orbClass = Class.forName(
            "com.example.voice.overlay.FloatingMyraOrbController\$FloatingOrbView"
        )
        val constructor = orbClass.getDeclaredConstructor(
            android.content.Context::class.java,
            WindowManager.LayoutParams::class.java,
            WindowManager::class.java,
            Function0::class.java
        )
        constructor.isAccessible = true

        val wm = context.getSystemService(android.content.Context.WINDOW_SERVICE) as WindowManager
        val params = WindowManager.LayoutParams(240, 240)
        val view = constructor.newInstance(context, params, wm, {}) as View

        val updateWake = orbClass.getDeclaredMethod(
            "updateWakeState",
            WakeListenerState::class.java,
            Boolean::class.javaPrimitiveType
        ).apply { isAccessible = true }
        val updatePhase = orbClass.getDeclaredMethod(
            "updateSessionPhase",
            VoiceSessionPhase::class.java,
            Boolean::class.javaPrimitiveType
        ).apply { isAccessible = true }
        val updateLevel = orbClass.getDeclaredMethod(
            "updateAudioLevel",
            Float::class.javaPrimitiveType
        ).apply { isAccessible = true }
        val stopAnimations = orbClass.getDeclaredMethod("stopAnimations").apply {
            isAccessible = true
        }

        view.measure(
            View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 240, 240)

        val bitmap = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Draw across wake states
        WakeListenerState.entries.forEach { state ->
            updateWake.invoke(view, state, false)
            view.draw(canvas)
        }

        // Draw across session phases and audio levels + rejected flash
        VoiceSessionPhase.entries.forEachIndexed { idx, phase ->
            updatePhase.invoke(view, phase, idx == 0)
            updateLevel.invoke(view, if (idx % 2 == 0) 0f else 0.88f)
            view.draw(canvas)
        }

        // Verify content description updates
        assertTrue(view.contentDescription.toString().contains("MYRA Floating Assistant Orb"))
        stopAnimations.invoke(view)
        bitmap.recycle()

        // Ensure controller safely reports not visible before overlay permission
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(controller.isVisible())
    }
}
