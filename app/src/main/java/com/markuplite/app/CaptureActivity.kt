package com.markuplite.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * Invisible launcher entry: screenshots whatever is on screen, then opens the editor.
 * Without the accessibility service enabled it just opens the editor with setup help.
 */
class CaptureActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val svc = ScreenshotService.instance
        if (svc == null) {
            openEditor(captured = false)
            return
        }
        // Let the launch animation / notification shade finish so we shoot the real screen.
        Handler(Looper.getMainLooper()).postDelayed({
            svc.capture(mainExecutor) { bmp ->
                CaptureHolder.pending = bmp
                openEditor(captured = bmp != null, failed = bmp == null)
            }
        }, 450)
    }

    private fun openEditor(captured: Boolean, failed: Boolean = false) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(MainActivity.EXTRA_CAPTURED, captured)
                .putExtra(MainActivity.EXTRA_CAPTURE_FAILED, failed)
        )
        finish()
    }
}
