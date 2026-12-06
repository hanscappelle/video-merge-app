package be.hcpl.android.videomerge

import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedVideoInstrumentedTest {
    private val first = Uri.parse("content://videos/first")
    private val second = Uri.parse("content://videos/second")

    @Test
    fun readsSingleAndMultipleStreamsInOrder() {
        assertEquals(listOf(first), sharedVideoUris(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, first)))
        assertEquals(
            listOf(second, first),
            sharedVideoUris(Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(
                Intent.EXTRA_STREAM, arrayListOf(second, first),
            )),
        )
    }

    @Test
    fun acceptsClipDataWhenStreamIsMissing() {
        val clip = ClipData.newRawUri("videos", first).apply { addItem(ClipData.Item(second)) }
        assertEquals(listOf(first, second), sharedVideoUris(Intent(Intent.ACTION_SEND_MULTIPLE).apply { clipData = clip }))
    }

    @Test
    fun rejectsMissingOrNonContentStreams() {
        assertThrows(IllegalArgumentException::class.java) { sharedVideoUris(Intent(Intent.ACTION_SEND)) }
        assertThrows(IllegalArgumentException::class.java) {
            sharedVideoUris(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, Uri.parse("file:///video.mp4")))
        }
        assertTrue(sharedVideoUris(Intent(Intent.ACTION_MAIN)).isEmpty())
    }

    @Test
    fun routesSharedVideoAndConfirmsReplacement() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val uri = requireNotNull(context.contentResolver.insert(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "share-routing-test.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            },
        ))
        try {
            instrumentation.context.assets.open("merge-stereo-portrait.mp4").use { asset ->
                requireNotNull(context.contentResolver.openOutputStream(uri)).use { asset.copyTo(it) }
            }
            val intent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_SEND
                type = "video/mp4"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val activity = instrumentation.startActivitySync(intent)
            fun node(text: String): AccessibilityNodeInfo {
                var lastRoot: String? = null
                fun find(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                    if (root == null) return null
                    if (root.text?.toString() == text || root.contentDescription?.toString() == text) return root
                    for (index in 0 until root.childCount) {
                        find(root.getChild(index))?.let { return it }
                    }
                    return null
                }
                repeat(50) {
                    instrumentation.waitForIdleSync()
                    val root = instrumentation.uiAutomation.rootInActiveWindow
                    lastRoot = root?.toString()
                    val found = find(root)
                    if (found != null) return found
                    Thread.sleep(100)
                }
                throw AssertionError("Could not find $text; active window: $lastRoot")
            }
            fun button(text: String): AccessibilityNodeInfo {
                var target: AccessibilityNodeInfo? = node(text)
                while (target != null && !target.isClickable) target = target.parent
                return target ?: throw AssertionError("Could not find button $text")
            }
            fun click(text: String) {
                assertTrue("Could not click $text", button(text).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            }
            try {
                assertNotNull(node("Choose a tool"))
                click("Mix audio: image source")
                assertNotNull(node("Image source video"))
                assertNotNull(node("share-routing-test.mp4"))
                instrumentation.runOnMainSync { activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
                assertNotNull(node("Choose a tool"))
                click("Mix audio: image source")
                assertNotNull(node("Replace selected video?"))
                click("Replace")
                assertNotNull(node("share-routing-test.mp4"))
                val multiple = Intent(context, MainActivity::class.java).apply {
                    action = Intent.ACTION_SEND_MULTIPLE
                    type = "video/mp4"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri, uri))
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                instrumentation.runOnMainSync { activity.startActivity(multiple) }
                assertNotNull(node("Choose a tool"))
                assertNotNull(node("Multiple videos can be added to Merge. Share one video to use the other tools. Check the order after sharing."))
                assertTrue(!button("Trim silence").isEnabled)
                click("Merge")
                assertNotNull(node("2."))
            } finally {
                instrumentation.runOnMainSync { activity.finish() }
            }
        } finally {
            context.contentResolver.delete(uri, null, null)
        }
    }
}
