package ru.liturgyguide.ui

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.inspector.WindowInspector
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Opt-in diagnostics on an isolated preview emulator only. Compose captureToImage omits
 * separate dialog windows, the system bars and the keyboard. Capture the full display
 * only when Android reports this preview as the foreground application.
 */
internal fun captureReadingScreen(name: String) {
    if (InstrumentationRegistry.getArguments().getString("feoriaScreens") != "1") return
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context = instrumentation.targetContext
    require(context.packageName == "ru.liturgyguide.preview")
    require(name.matches(Regex("[a-z0-9-]+")))
    val automation = instrumentation.uiAutomation
    instrumentation.waitForIdleSync()
    // Separate modal windows can reach Compose idle before the compositor presents
    // them on a busy emulator. Let window events settle before sampling the frame.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val frame = CountDownLatch(1)
        instrumentation.runOnMainSync {
            val root = WindowInspector.getGlobalWindowViews().lastOrNull {
                it.isShown && it.isHardwareAccelerated && it.hasWindowFocus()
            }
            if (root == null) frame.countDown()
            else {
                root.viewTreeObserver.registerFrameCommitCallback { frame.countDown() }
                root.invalidate()
            }
        }
        check(frame.await(8, TimeUnit.SECONDS)) { "No committed preview frame for $name" }
    }
    SystemClock.sleep(600)
    try { automation.waitForIdle(300L, 2000L) } catch (_: java.util.concurrent.TimeoutException) {
        instrumentation.waitForIdleSync()
    }
    fun previewIsForeground() =
        automation.rootInActiveWindow?.packageName?.toString() == context.packageName
    check(previewIsForeground()) { "Preview lost focus before $name" }
    // The test surface can reach idle while a dialog's first frame is still pending.
    // Sample only the preview interior, avoiding the system clock and navigation bar.
    fun hasContent(bitmap: Bitmap): Boolean {
        val sample = if (bitmap.config == Bitmap.Config.HARDWARE)
            checkNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, false)) else bitmap
        try {
            val background = sample.getPixel(sample.width / 2, sample.height / 2)
            var changed = 0
            for (row in 4..36) for (col in 2..18) {
                if (sample.getPixel(sample.width * col / 20, sample.height * row / 40) != background)
                    if (++changed >= 6) return true
            }
            return false
        } finally { if (sample !== bitmap) sample.recycle() }
    }
    fun capture(): Bitmap {
        repeat(5) {
            check(previewIsForeground()) { "Preview lost focus before $name" }
            val frame = checkNotNull(automation.takeScreenshot())
            if (hasContent(frame)) return frame
            frame.recycle()
            SystemClock.sleep(160)
        }
        error("No content in preview for $name")
    }
    val image = capture()
    try {
        check(previewIsForeground()) { "Preview lost focus during $name" }
        val dir = File(context.filesDir, "reading-screens")
        check(dir.isDirectory || dir.mkdirs())
        File(dir, "$name.png").outputStream().use { out ->
            check(image.compress(Bitmap.CompressFormat.PNG, 100, out))
        }
    } finally { image.recycle() }
}

/** A bitmap may still be decoding after the first frame. Do not block a small
 * viewport where the illustration is outside the visible part of the list. */
internal fun ComposeTestRule.captureHome(name: String) {
    if (InstrumentationRegistry.getArguments().getString("feoriaScreens") != "1") return
    if (onAllNodesWithTag("visit_preview").fetchSemanticsNodes().any { !it.boundsInRoot.isEmpty }) {
        waitUntil(8_000) {
            onAllNodesWithTag("visit_art_ready", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        waitForIdle()
    }
    captureReadingScreen(name)
}
