package be.hcpl.android.videomerge

import android.net.Uri
import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.provider.MediaStore
import androidx.activity.result.contract.ActivityResultContracts
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class MergeQueueInstrumentedTest {
    @Test
    fun requestsOrderedVideosAndPreservesPickerResultOrder() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val contract = ActivityResultContracts.PickMultipleVisualMedia()
        val request = mergePickerRequest()
        val pickerIntent = contract.createIntent(context, request)
        assertEquals("video/*", pickerIntent.type)
        assertTrue(request.isOrderedSelection)
        if (supportsOrderedPhotoPicker()) {
            assertEquals(MediaStore.ACTION_PICK_IMAGES, pickerIntent.action)
            assertTrue(pickerIntent.getBooleanExtra(MediaStore.EXTRA_PICK_IMAGES_IN_ORDER, false))
        }

        val first = Uri.parse("content://videos/third")
        val second = Uri.parse("content://videos/first")
        val third = Uri.parse("content://videos/second")
        val clipData = ClipData.newRawUri("videos", first).apply {
            addItem(ClipData.Item(second))
            addItem(ClipData.Item(third))
        }
        val result = Intent().apply { setClipData(clipData) }
        assertEquals(listOf(first, second, third), contract.parseResult(Activity.RESULT_OK, result))
        assertEquals(listOf(first), contract.parseResult(Activity.RESULT_OK, Intent().setData(first)))
        assertTrue(contract.parseResult(Activity.RESULT_CANCELED, result).isEmpty())
        assertFalse(contract.parseResult(Activity.RESULT_OK, result).isEmpty())
    }

    @Test
    fun appendsEveryNonMergeResultInOrder() {
        val original = VideoClip(Uri.parse("content://videos/original"), "original.mp4")
        val initial = listOf(original)
        var clips = initial
        EditorMode.entries.filter { it != EditorMode.MERGE }.forEach { mode ->
            val output = VideoClip(Uri.parse("content://videos/${mode.name}"), "${mode.name}.mp4")
            clips = addExportedVideo(clips, mode, output)
            assertEquals(output, clips.last())
        }
        val splitPart = VideoClip(Uri.parse("content://videos/split2"), "split2.mp4")
        clips = addExportedVideo(clips, EditorMode.SPLIT, splitPart)
        assertEquals(7, clips.size)
        assertEquals(original, clips.first())
        assertEquals(splitPart, clips.last())
        assertEquals(clips, addExportedVideo(clips, EditorMode.MERGE, splitPart))
    }

    @Test
    fun totalsActualVideoDurations() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val input = File(context.cacheDir, "merge-duration-test.mp4")
        try {
            instrumentation.context.assets.open("merge-silent-portrait.mp4").use { asset ->
                input.outputStream().use { asset.copyTo(it) }
            }
            val uri = Uri.fromFile(input)
            val total = totalDurationMs(listOf(uri, uri).map { readVideoDurationUs(context, it) / 1_000 })
            assertTrue("Unexpected duration: $total", total in 3800L..4200L)
        } finally {
            input.delete()
        }
    }
}
