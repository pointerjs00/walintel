package pt.walintel.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.inspector.WindowInspector
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.robolectric.shadows.ShadowLooper
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Records the whole screen as src/test/screenshots/[name].png; see [presentScreen]. */
@OptIn(ExperimentalRoborazziApi::class)
fun captureScreen(name: String) {
    presentScreen()
    captureScreenRoboImage("src/test/screenshots/$name.png")
}

/**
 * Makes every window present what it has drawn, and fails if the activity's window is blank. Call
 * it before any capture.
 *
 * On API 37 a capture reads the last frame the window really presented, and the native renderer
 * drops a frame that comes too soon (in real time) after the window's previous one. A phone draws
 * it at the next vsync; Robolectric does not. A screen with nothing left to animate draws its
 * content once, so on a warm JVM that frame was lost and the capture only had the window's
 * background, with the content in the semantics tree all the same. So: wait in real time, then
 * draw once more.
 */
fun presentScreen() {
    ShadowLooper.idleMainLooper()
    Thread.sleep(PRESENT_GAP_MS)
    val windows = WindowInspector.getGlobalWindowViews()
    windows.forEach(View::invalidate)
    ShadowLooper.idleMainLooper()
    windows.mapNotNull { it.findViewById<View>(android.R.id.content)?.context?.activity() }
        .distinct()
        .forEach { assertTrue(it.hasContentOnScreen(), "The screen is blank: only the window's background was drawn") }
}

private fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.activity()
    else -> null
}

/**
 * Whether the presented window has something other than its own (one colour) background. Fails
 * closed: a background that is not a [ColorDrawable] gives no colour to compare with, so the check
 * fails instead of letting a blank window through.
 */
private fun Activity.hasContentOnScreen(): Boolean {
    val view = window.decorView
    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    var result: Int? = null
    PixelCopy.request(window, bitmap, { result = it }, Handler(Looper.getMainLooper()))
    ShadowLooper.idleMainLooper()
    assertEquals(PixelCopy.SUCCESS, result, "PixelCopy")
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    bitmap.recycle()
    val background = assertNotNull(
        (view.background as? ColorDrawable)?.color,
        "The window's background is not a ColorDrawable, so a blank window cannot be detected",
    )
    return pixels.any { it != pixels[0] } || pixels[0] != background
}

/** Well over the renderer's limit between frames (about 2 ms). */
private const val PRESENT_GAP_MS = 8L
