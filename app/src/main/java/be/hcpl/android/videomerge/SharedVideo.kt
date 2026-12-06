package be.hcpl.android.videomerge

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Parcelable

internal enum class SharedVideoTarget {
    MERGE, TRIM, SPLIT, MIX_IMAGE, MIX_AUDIO, COMPRESS, TEXT
}

@Suppress("DEPRECATION")
internal fun sharedVideoUris(intent: Intent): List<Uri> {
    if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return emptyList()
    val streams: List<Parcelable> = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(
            if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Parcelable::class.java)
            else intent.getParcelableExtra<Parcelable>(Intent.EXTRA_STREAM),
        )
        else -> if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Parcelable::class.java).orEmpty()
        } else {
            intent.getParcelableArrayListExtra<Parcelable>(Intent.EXTRA_STREAM).orEmpty()
        }
    }
    val items = if (streams.isNotEmpty()) streams else {
        val clipData = intent.clipData
        if (clipData == null) emptyList() else (0 until clipData.itemCount).mapNotNull { clipData.getItemAt(it).uri }
    }
    require(items.isNotEmpty() && items.all { it is Uri && it.scheme == "content" }) { "Invalid shared video URIs." }
    return items.map { it as Uri }
}
