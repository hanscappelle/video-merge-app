package be.hcpl.android.videomerge

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.media3.common.MediaItem
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects

internal const val MAX_OVERLAY_TEXT_LENGTH = 100

internal fun parseOverlayDurationUs(seconds: String): Long? =
    seconds.toLongOrNull()?.takeIf { it in 1..86_400 }?.times(1_000_000)

internal fun createTextComposition(uri: Uri, text: String, durationUs: Long? = null): Composition {
    require(text.isNotBlank() && text.length <= MAX_OVERLAY_TEXT_LENGTH && '\n' !in text && '\r' !in text)
    require(durationUs == null || durationUs > 0)
    val overlay = CenteredTextOverlay(text.trim(), durationUs)
    val item = EditedMediaItem.Builder(MediaItem.fromUri(uri))
        .setEffects(Effects(emptyList(), listOf(OverlayEffect(listOf(overlay)))))
        .build()
    return Composition.Builder(EditedMediaItemSequence.Builder(item).build()).build()
}

private class CenteredTextOverlay(private val text: String, private val durationUs: Long?) : BitmapOverlay() {
    private var bitmap: Bitmap? = null
    private val visible = StaticOverlaySettings.Builder().build()
    private val hidden = StaticOverlaySettings.Builder().setAlphaScale(0f).build()

    override fun configure(videoSize: Size) {
        val width = (videoSize.width * 0.85f).toInt().coerceAtLeast(1)
        val maxHeight = (videoSize.height * 0.4f).toInt().coerceAtLeast(1)
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        fun layout(size: Float): StaticLayout {
            paint.textSize = size
            paint.setShadowLayer((size * 0.08f).coerceAtLeast(1f), 0f, 0f, Color.BLACK)
            return StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(true)
                .build()
        }
        var low = 1f
        var high = (videoSize.height * 0.1f).coerceAtLeast(1f)
        repeat(16) {
            val middle = (low + high) / 2
            if (layout(middle).height <= maxHeight) low = middle else high = middle
        }
        val finalLayout = layout(low)
        val newBitmap = Bitmap.createBitmap(width, finalLayout.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        finalLayout.draw(Canvas(newBitmap))
        bitmap?.recycle()
        bitmap = newBitmap
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap = checkNotNull(bitmap)

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
        if (durationUs == null || presentationTimeUs < durationUs) visible else hidden

    override fun release() {
        try {
            super.release()
        } finally {
            bitmap?.recycle()
            bitmap = null
        }
    }
}
