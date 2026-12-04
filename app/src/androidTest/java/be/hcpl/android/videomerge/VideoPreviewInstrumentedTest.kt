package be.hcpl.android.videomerge

import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class VideoPreviewInstrumentedTest {
    @Test
    fun readsThumbnailAndDuration() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val input = File(context.cacheDir, "preview-test.mp4")
        try {
            instrumentation.context.assets.open("merge-silent-portrait.mp4").use { asset ->
                input.outputStream().use { asset.copyTo(it) }
            }
            val details = loadVideoDetails(context, Uri.fromFile(input))
            assertTrue("Unexpected duration: ${details.durationMs}", details.durationMs in 1900L..2100L)
            val thumbnail = details.thumbnail
            assertNotNull(thumbnail)
            thumbnail!!
            try {
                assertTrue(Color.blue(thumbnail.getPixel(thumbnail.width / 2, thumbnail.height / 2)) > 180)
            } finally {
                thumbnail.recycle()
            }
        } finally {
            input.delete()
        }
    }
}