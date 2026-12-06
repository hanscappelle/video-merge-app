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
internal enum class TextPlacement { CENTERED, BOTTOM_LEFT }

internal fun parseOverlayDurationUs(seconds: String): Long? =
    seconds.toLongOrNull()?.takeIf { it in 1..86_400 }?.times(1_000_000)

internal fun renderTextOverlay(text: String, videoWidth: Int, videoHeight: Int, placement: TextPlacement): Bitmap {
    require(text.isNotBlank() && videoWidth > 0 && videoHeight > 0)
    val widthFraction = if (placement == TextPlacement.CENTERED) 0.85f else 0.45f
    val maxHeightFraction = if (placement == TextPlacement.CENTERED) 0.4f else 0.22f
    val maxTextSizeFraction = if (placement == TextPlacement.CENTERED) 0.1f else 0.045f
    val alignment = when (placement) {
        TextPlacement.CENTERED -> Layout.Alignment.ALIGN_CENTER
        TextPlacement.BOTTOM_LEFT -> Layout.Alignment.ALIGN_NORMAL
    }
    val width = (videoWidth * widthFraction).toInt().coerceAtLeast(1)
    val maxHeight = (videoHeight * maxHeightFraction).toInt().coerceAtLeast(1)
    val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    fun layout(size: Float): StaticLayout {
        paint.textSize = size
        paint.setShadowLayer((size * 0.08f).coerceAtLeast(1f), 0f, 0f, Color.BLACK)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(alignment)
            .setIncludePad(true)
            .build()
    }
    var low = 1f
    var high = (videoHeight * maxTextSizeFraction).coerceAtLeast(1f)
    repeat(16) {
        val middle = (low + high) / 2
        if (layout(middle).height <= maxHeight) low = middle else high = middle
    }
    val finalLayout = layout(low)
    val bitmap = Bitmap.createBitmap(width, finalLayout.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    finalLayout.draw(Canvas(bitmap))
    return bitmap
}

internal fun renderTextPreview(frame: Bitmap, text: String, placement: TextPlacement): Bitmap {
    val result = frame.copy(Bitmap.Config.ARGB_8888, true)
        ?: throw IllegalStateException("Could not create text preview bitmap.")
    if (text.isNotBlank()) {
        val overlay = renderTextOverlay(text.trim(), frame.width, frame.height, placement)
        try {
            val x = if (placement == TextPlacement.CENTERED) (frame.width - overlay.width) / 2f else frame.width * 0.05f
            val y = if (placement == TextPlacement.CENTERED) (frame.height - overlay.height) / 2f else frame.height * 0.95f - overlay.height
            Canvas(result).drawBitmap(overlay, x, y, null)
        } finally {
            overlay.recycle()
        }
    }
    return result
}

internal fun createTextComposition(
    uri: Uri,
    text: String,
    durationUs: Long? = null,
    placement: TextPlacement = TextPlacement.CENTERED,
): Composition {
    require(text.isNotBlank() && text.length <= MAX_OVERLAY_TEXT_LENGTH && '\n' !in text && '\r' !in text)
    require(durationUs == null || durationUs > 0)
    val overlay = TextOverlay(text.trim(), durationUs, placement)
    val item = EditedMediaItem.Builder(MediaItem.fromUri(uri))
        .setEffects(Effects(emptyList(), listOf(OverlayEffect(listOf(overlay)))))
        .build()
    return Composition.Builder(EditedMediaItemSequence.Builder(item).build()).build()
}

private class TextOverlay(
    private val text: String,
    private val durationUs: Long?,
    private val placement: TextPlacement,
) : BitmapOverlay() {
    private var bitmap: Bitmap? = null
    private val visible = when (placement) {
        TextPlacement.CENTERED -> StaticOverlaySettings.Builder().build()
        TextPlacement.BOTTOM_LEFT -> StaticOverlaySettings.Builder()
            .setBackgroundFrameAnchor(-0.9f, -0.9f)
            .setOverlayFrameAnchor(-1f, -1f)
            .build()
    }
    private val hidden = StaticOverlaySettings.Builder().setAlphaScale(0f).build()

    override fun configure(videoSize: Size) {
        val newBitmap = renderTextOverlay(text, videoSize.width, videoSize.height, placement)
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
