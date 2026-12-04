package be.hcpl.android.videomerge

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.Future

internal data class VideoClip(val uri: Uri, val name: String)
internal enum class EditorMode { MERGE, TRIM }

class MainActivity : ComponentActivity() {
	private var clips by mutableStateOf<List<VideoClip>>(emptyList())
	private var trimClip by mutableStateOf<VideoClip?>(null)
	private var mode by mutableStateOf(EditorMode.MERGE)
	private var fadeToBlack by mutableStateOf(false)
	private var normalizeAudio by mutableStateOf(false)
	private var thresholdDb by mutableStateOf(-35f)
	private var beforeFrames by mutableStateOf("3")
	private var afterFrames by mutableStateOf("3")
	private var progress by mutableStateOf<Int?>(null)
	private var analyzing by mutableStateOf(false)
	private val handler = Handler(Looper.getMainLooper())
	private val analysisExecutor = Executors.newSingleThreadExecutor()
	private var analysisTask: Future<*>? = null
	private var transformer: Transformer? = null
	private var outputFile: File? = null
	private var progressRunnable: Runnable? = null
	private var exportGeneration = 0
	@Volatile private var cancelled = false

	private val videoPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
		if (uri != null) {
			try {
				val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
					if (cursor.moveToFirst()) cursor.getString(0) else null
				} ?: getString(R.string.video_fallback)
				val clip = VideoClip(uri, name)
				if (mode == EditorMode.TRIM) trimClip = clip else clips = clips + clip
			} catch (_: SecurityException) {
				showMessage(getString(R.string.error_access))
			}
		}
	}

	private val writePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
		if (granted) startExport() else showMessage(getString(R.string.error_permission))
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val uris = savedInstanceState?.getStringArrayList("video_uris").orEmpty()
		val names = savedInstanceState?.getStringArrayList("video_names").orEmpty()
		clips = uris.mapIndexed { index, uri -> VideoClip(Uri.parse(uri), names.getOrNull(index) ?: getString(R.string.video_fallback)) }
		trimClip = savedInstanceState?.getString("trim_uri")?.let {
			VideoClip(Uri.parse(it), savedInstanceState.getString("trim_name") ?: getString(R.string.video_fallback))
		}
		mode = if (savedInstanceState?.getString("editor_mode") == EditorMode.TRIM.name) EditorMode.TRIM else EditorMode.MERGE
		fadeToBlack = savedInstanceState?.getBoolean("fade_to_black") ?: false
		normalizeAudio = savedInstanceState?.getBoolean("normalize_audio") ?: false
		thresholdDb = savedInstanceState?.getFloat("threshold_db", -35f) ?: -35f
		beforeFrames = savedInstanceState?.getString("before_frames") ?: "3"
		afterFrames = savedInstanceState?.getString("after_frames") ?: "3"
		enableEdgeToEdge()
		setContent {
			MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF176B58), secondary = Color(0xFF49655D))) {
				MergeScreen(
					clips = clips, trimClip = trimClip, mode = mode, thresholdDb = thresholdDb,
					fadeToBlack = fadeToBlack, normalizeAudio = normalizeAudio,
					beforeFrames = beforeFrames, afterFrames = afterFrames, progress = progress, analyzing = analyzing,
					onMode = { mode = it }, onThreshold = { thresholdDb = it }, onFadeToBlack = { fadeToBlack = it },
					onNormalizeAudio = { normalizeAudio = it },
					onBeforeFrames = { beforeFrames = it }, onAfterFrames = { afterFrames = it },
					onAdd = ::addVideo, onRemove = ::removeVideo, onMove = ::moveVideo,
					onExport = ::requestExport, onCancel = ::cancelExport,
				)
			}
		}
	}

	private fun addVideo() {
		try {
			videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
		} catch (_: ActivityNotFoundException) {
			showMessage(getString(R.string.error_picker))
		}
	}

	private fun removeVideo(index: Int) {
		clips = clips.filterIndexed { position, _ -> position != index }
	}

	private fun moveVideo(from: Int, to: Int) {
		val reordered = clips.toMutableList()
		if (from in reordered.indices && to in reordered.indices) {
			reordered.add(to, reordered.removeAt(from))
			clips = reordered
		}
	}

	private fun requestExport() {
		if (mode == EditorMode.MERGE && clips.size < 2) return
		if (mode == EditorMode.TRIM && (trimClip == null || beforeFrames.toIntOrNull() == null || afterFrames.toIntOrNull() == null)) return
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
			checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
		) {
			writePermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
		} else {
			startExport()
		}
	}

	private fun startExport() {
		if (mode == EditorMode.MERGE && clips.size < 2) return
		val trimVideo = if (mode == EditorMode.TRIM) trimClip ?: return else null
		val before = if (trimVideo != null) beforeFrames.toIntOrNull()?.takeIf { it in 0..3000 } ?: return else 0
		val after = if (trimVideo != null) afterFrames.toIntOrNull()?.takeIf { it in 0..3000 } ?: return else 0
		val output = File(cacheDir, "merge_${System.currentTimeMillis()}.mp4")
		outputFile = output
		cancelled = false
		val generation = ++exportGeneration
		progress = 0
		if (trimVideo != null || fadeToBlack || normalizeAudio) {
			val threshold = thresholdDb
			val clipUris = clips.map { it.uri }
			val shouldFade = fadeToBlack
			val shouldNormalize = normalizeAudio
			analyzing = true
			analysisTask = analysisExecutor.submit {
				try {
					val composition = if (trimVideo != null) {
						val ranges = analyzeSilence(this, trimVideo.uri, threshold, before, after)
						if (ranges.isEmpty()) throw IOException(getString(R.string.no_audible_audio))
						createTrimComposition(trimVideo.uri, ranges)
					} else {
						val durations = if (shouldFade) clipUris.map { uri ->
							if (Thread.currentThread().isInterrupted) throw InterruptedException()
							readVideoDurationUs(this, uri)
						} else null
						val gains = if (shouldNormalize) {
							calculateAudioNormalizationGains(clipUris.map { uri -> analyzeAudioLevel(this, uri) })
						} else null
						createVideoMergeComposition(clipUris, durations, gains)
					}
					handler.post {
						if (!cancelled && generation == exportGeneration) {
							analysisTask = null
							analyzing = false
							startTransformer(composition, output, generation)
						}
					}
				} catch (exception: Exception) {
					handler.post { if (!cancelled && generation == exportGeneration) exportFailed(exception) }
				}
			}
		} else {
			try {
				startTransformer(createVideoMergeComposition(clips.map { it.uri }), output, generation)
			} catch (exception: Exception) {
				exportFailed(exception)
			}
		}
	}

	private fun startTransformer(composition: Composition, output: File, generation: Int) {
		try {
			val active = Transformer.Builder(this).addListener(object : Transformer.Listener {
				override fun onCompleted(composition: Composition, result: ExportResult) {
					if (cancelled || generation != exportGeneration) return
					stopProgress()
					transformer = null
					try {
						val uri = saveVideo(output)
						output.delete()
						outputFile = null
						if (mode == EditorMode.TRIM) trimClip = null else clips = emptyList()
						progress = null
						openVideo(uri)
					} catch (exception: Exception) {
						exportFailed(exception)
					}
				}

				override fun onError(composition: Composition, result: ExportResult, exception: ExportException) {
					if (!cancelled && generation == exportGeneration) exportFailed(exception)
				}
			}).build()
			transformer = active
			active.start(composition, output.absolutePath)
			val runnable = object : Runnable {
				override fun run() {
					if (transformer !== active) return
					val holder = ProgressHolder()
					if (active.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress = holder.progress
					handler.postDelayed(this, 500)
				}
			}
			progressRunnable = runnable
			handler.post(runnable)
		} catch (exception: Exception) {
			exportFailed(exception)
		}
	}

	private fun saveVideo(source: File): Uri {
		val values = ContentValues().apply {
			put(MediaStore.Video.Media.DISPLAY_NAME, "merged_${System.currentTimeMillis()}.mp4")
			put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
				put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/ClipComposer")
				put(MediaStore.Video.Media.IS_PENDING, 1)
			}
		}
		val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
			?: throw IOException("Could not create a gallery entry.")
		try {
			val stream = contentResolver.openOutputStream(uri) ?: throw IOException("Could not open the gallery entry.")
			stream.use { output -> source.inputStream().use { input -> input.copyTo(output) } }
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
				val published = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
				if (contentResolver.update(uri, published, null, null) == 0) throw IOException("Could not publish video.")
			}
		} catch (exception: Exception) {
			contentResolver.delete(uri, null, null)
			throw exception
		}
		return uri
	}

	private fun openVideo(uri: Uri) {
		try {
			startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
		} catch (_: ActivityNotFoundException) {
			showMessage(getString(R.string.saved_no_player))
		}
	}

	private fun stopProgress() {
		progressRunnable?.let(handler::removeCallbacks)
		progressRunnable = null
	}

	private fun cancelExport() {
		cancelled = true
		exportGeneration++
		analysisTask?.cancel(true)
		analysisTask = null
		analyzing = false
		stopProgress()
		transformer?.cancel()
		transformer = null
		outputFile?.delete()
		outputFile = null
		progress = null
		showMessage(getString(R.string.export_cancelled))
	}

	private fun exportFailed(exception: Exception) {
		stopProgress()
		transformer = null
		outputFile?.delete()
		outputFile = null
		progress = null
		analyzing = false
		showMessage("${getString(R.string.export_failed)} ${exception.localizedMessage.orEmpty()}")
	}

	private fun showMessage(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putStringArrayList("video_uris", ArrayList(clips.map { it.uri.toString() }))
		outState.putStringArrayList("video_names", ArrayList(clips.map { it.name }))
		outState.putString("trim_uri", trimClip?.uri?.toString())
		outState.putString("trim_name", trimClip?.name)
		outState.putString("editor_mode", mode.name)
		outState.putBoolean("fade_to_black", fadeToBlack)
		outState.putBoolean("normalize_audio", normalizeAudio)
		outState.putFloat("threshold_db", thresholdDb)
		outState.putString("before_frames", beforeFrames)
		outState.putString("after_frames", afterFrames)
	}

	override fun onDestroy() {
		cancelled = true
		exportGeneration++
		analysisTask?.cancel(true)
		analysisExecutor.shutdownNow()
		stopProgress()
		transformer?.cancel()
		outputFile?.delete()
		super.onDestroy()
	}
}