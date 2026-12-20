package com.markuplite.app

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.Executor

/**
 * Lets the app grab the screen without a permission prompt each time.
 * The user enables it once in Settings > Accessibility. It reads no screen content or events.
 */
class ScreenshotService : AccessibilityService() {

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    fun capture(executor: Executor, onDone: (Bitmap?) -> Unit) {
        takeScreenshot(Display.DEFAULT_DISPLAY, executor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val buffer = result.hardwareBuffer
                val bmp = runCatching {
                    Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                }.getOrNull()
                buffer.close()
                onDone(bmp)
            }
            override fun onFailure(errorCode: Int) = onDone(null)
        })
    }

    companion object {
        @Volatile var instance: ScreenshotService? = null
    }
}

/** Hands a captured bitmap to MainActivity (too big for an Intent extra). */
object CaptureHolder {
    @Volatile var pending: Bitmap? = null
    fun take(): Bitmap? = pending.also { pending = null }
}
