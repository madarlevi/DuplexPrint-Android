package io.github.madarlevi.duplexprint

import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Opens a waiting document in the real app, and looks at the preview on the screen. */
@RunWith(AndroidJUnit4::class)
class PreviewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation = instrumentation.uiAutomation
    private val context = instrumentation.targetContext
    private val inbox = File(context.filesDir, "Inbox")
    private val job = File(context.filesDir, "Job")

    @Before @After fun clean() { inbox.deleteRecursively(); job.deleteRecursively() }

    @Test fun previewShowsThePagesAndZooms() {
        inbox.mkdirs()
        val file = File(inbox, "1_próba.pdf")
        // Two pages with a red square in the middle.
        PdfDocument().run {
            for (number in 1..2) startPage(PdfDocument.PageInfo.Builder(595, 842, number).create()).let {
                it.canvas.drawRect(268f, 391f, 328f, 451f, Paint().apply { color = Color.RED })
                finishPage(it)
            }
            file.outputStream().use(::writeTo)
            close()
        }
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.EXTRA_INBOX_FILE, file.name),
        )
        try {
            tap(find("Előnézet"))
            find("1. oldal · 1. lap, előoldal")
            waitFor("the first page") { red() > 0 }
            tap(find("1. oldal"))
            waitFor("the enlarged view") { root("1. oldal · 1. lap, előoldal") == null && red() > 0 }
            SystemClock.sleep(500)
            val before = red()
            pinch()
            waitFor("zooming (from $before to ${red()})") { red() > before * 3 }
        } finally {
            activity.finish()
        }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 15_000
        while (!condition()) {
            assertTrue("Not seen: $what", SystemClock.uptimeMillis() < end)
            SystemClock.sleep(100)
        }
    }

    private fun root(text: String): AccessibilityNodeInfo? {
        fun search(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.text?.toString() == text || node.contentDescription?.toString() == text) return node
            for (i in 0 until node.childCount) search(node.getChild(i))?.let { return it }
            return null
        }
        return search(automation.rootInActiveWindow)
    }

    private fun find(text: String): Rect {
        var bounds: Rect? = null
        waitFor(text) { bounds = root(text)?.let { node -> Rect().also(node::getBoundsInScreen) }; bounds != null }
        return bounds!!
    }

    private fun red(): Int {
        val screen = automation.takeScreenshot() ?: return 0
        var count = 0
        for (y in 0 until screen.height step 4) for (x in 0 until screen.width step 4) if (screen.getPixel(x, y) == Color.RED) count++
        return count
    }

    private fun tap(target: Rect) {
        val time = SystemClock.uptimeMillis()
        val at = listOf(target.exactCenterX() to target.exactCenterY())
        send(time, MotionEvent.ACTION_DOWN, at)
        send(time, MotionEvent.ACTION_UP, at)
    }

    /** Two fingers moving apart around the middle of the screen. */
    private fun pinch() {
        val metrics = context.resources.displayMetrics
        val time = SystemClock.uptimeMillis()
        fun fingers(distance: Float) = listOf(-1, 1).map { metrics.widthPixels / 2f + it * distance to metrics.heightPixels / 2f }
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        send(time, MotionEvent.ACTION_DOWN, fingers(60f).take(1))
        send(time, MotionEvent.ACTION_POINTER_DOWN or second, fingers(60f))
        for (step in 1..20) { SystemClock.sleep(16); send(time, MotionEvent.ACTION_MOVE, fingers(60f + step * metrics.widthPixels * 0.018f)) }
        send(time, MotionEvent.ACTION_POINTER_UP or second, fingers(60f + metrics.widthPixels * 0.36f))
        send(time, MotionEvent.ACTION_UP, fingers(60f + metrics.widthPixels * 0.36f).take(1))
    }

    private fun send(downTime: Long, action: Int, points: List<Pair<Float, Float>>) {
        val properties = points.indices.map { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }.toTypedArray()
        val coordinates = points.map { (px, py) -> MotionEvent.PointerCoords().apply { x = px; y = py; pressure = 1f; size = 1f } }.toTypedArray()
        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, points.size, properties, coordinates, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        automation.injectInputEvent(event, true)
        event.recycle()
    }
}
