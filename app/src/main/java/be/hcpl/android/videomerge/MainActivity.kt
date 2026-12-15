package be.hcpl.android.videomerge

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BadParcelableException
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ext.SdkExtensions
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
internal enum class EditorMode { MERGE, TRIM, SPLIT, MIX_AUDIO, COMPRESS, TEXT }

internal fun addExportedVideo(clips: List<VideoClip>, mode: EditorMode, output: VideoClip): List<VideoClip> =
	if (mode == EditorMode.MERGE) clips else clips + output

internal fun supportsOrderedPhotoPicker(): Boolean =
	Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 12

internal fun mergePickerRequest(): PickVisualMediaRequest =
	PickVisualMediaRequest.Builder()
		.setMediaType(ActivityResultContracts.PickVisualMedia.VideoOnly)
		.setOrderedSelection(true)
		.build()

class MainActivity : ComponentActivity() {
	private var clips by mutableStateOf<List<VideoClip>>(emptyList())
	private var trimClip by mutableStateOf<VideoClip?>(null)
	private var splitClip by mutableStateOf<VideoClip?>(null)
	private var mixDestination by mutableStateOf<VideoClip?>(null)
	private var mixSource by mutableStateOf<VideoClip?>(null)
	private var compressionClip by mutableStateOf<VideoClip?>(null)
	private var textClip by mutableStateOf<VideoClip?>(null)
	private var overlayText by mutableStateOf("")
	private var textPlacement by mutableStateOf(TextPlacement.CENTERED)
	private var textFullDuration by mutableStateOf(true)
	private var textSeconds by mutableStateOf("5")
	private var compressionResolution by mutableStateOf(CompressionResolution.P720)
	private var compressionBitrate by mutableStateOf(CompressionBitrate.MEDIUM)
	private var mixSourceLevel by mutableFloatStateOf(0.5f)
	private var mixMuteAudio by mutableStateOf(false)
	private var mixNormalizeAudio by mutableStateOf(false)
	private var selectingMixSource = false
	private var sharedVideos by mutableStateOf<List<VideoClip>>(emptyList())
	private var shareConfirmTarget by mutableStateOf<SharedVideoTarget?>(null)
	private var splitDurationUs by mutableStateOf<Long?>(null)
	private var splitAudioSamples by mutableStateOf<List<Float>>(emptyList())
	private var splitAudioFailed by mutableStateOf(false)
	private var splitPositionFraction by mutableFloatStateOf(0.5f)
	private var splitPointsUs by mutableStateOf<List<Long>>(emptyList())
	private var splitAutomatic by mutableStateOf(false)
	private var splitSectionSeconds by mutableStateOf("60")
	private var splitGapSeconds by mutableStateOf("0")
	private var splitLoading by mutableStateOf(false)
	private var splitFailed by mutableStateOf(false)
	private var mode by mutableStateOf(EditorMode.MERGE)
	private var fadeToBlack by mutableStateOf(false)
	private var fadeOutAtEnd by mutableStateOf(false)
	private var normalizeAudio by mutableStateOf(false)
	private var normalizeTrimAudio by mutableStateOf(false)
	private var thresholdDb by mutableStateOf(-35f)
	private var beforeFrames by mutableStateOf("3")
	private var afterFrames by mutableStateOf("3")
	private var progress by mutableStateOf<Int?>(null)
	private var analyzing by mutableStateOf(false)
	private var trimPreview by mutableStateOf<SilencePreview?>(null)
	private var previewLoading by mutableStateOf(false)
	private var previewFailed by mutableStateOf(false)
	private var silenceAnalysis: SilenceAnalysis? = null
	private var silenceAnalysisUri: Uri? = null
	private var previewRequestedUri: Uri? = null
	private val handler = Handler(Looper.getMainLooper())
	private val analysisExecutor = Executors.newSingleThreadExecutor()
	private var analysisTask: Future<*>? = null
	private var previewAnalysisTask: Future<*>? = null
	private var previewGeneration = 0
	private var splitDurationTask: Future<*>? = null
	private var splitRequestedUri: Uri? = null
	private var splitGeneration = 0
	private var splitRanges: List<VideoRange> = emptyList()
	private var splitExportIndex = 0
	private var splitExportTimestamp = 0L
	private var transformer: Transformer? = null
	private var outputFile: File? = null
	private var progressRunnable: Runnable? = null
	private var exportGeneration = 0
	@Volatile private var cancelled = false

	private val mergeVideoPicker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
		if (uris.isNotEmpty()) {
			try {
				clips = clips + uris.map(::readSelectedVideo)
				if (uris.size > 1 && !supportsOrderedPhotoPicker()) showMessage(getString(R.string.merge_order_unavailable))
			} catch (exception: SecurityException) {
				Log.w("VideoMerge", "Could not access selected merge videos.", exception)
				showMessage(getString(R.string.error_access))
			}
		}
	}

	private val videoPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
		if (uri != null) {
			try {
				val clip = readSelectedVideo(uri)
				val target = when (mode) {
					EditorMode.TRIM -> SharedVideoTarget.TRIM
					EditorMode.SPLIT -> SharedVideoTarget.SPLIT
					EditorMode.MIX_AUDIO -> if (selectingMixSource) SharedVideoTarget.MIX_AUDIO else SharedVideoTarget.MIX_IMAGE
					EditorMode.COMPRESS -> SharedVideoTarget.COMPRESS
					EditorMode.TEXT -> SharedVideoTarget.TEXT
					EditorMode.MERGE -> SharedVideoTarget.MERGE
				}
				assignVideo(target, clip)
			} catch (_: SecurityException) {
				showMessage(getString(R.string.error_access))
			}
		}
	}

	private fun readSelectedVideo(uri: Uri): VideoClip {
		val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
			if (cursor.moveToFirst()) cursor.getString(0) else null
		} ?: getString(R.string.video_fallback)
		return VideoClip(uri, name)
	}

	private fun assignVideo(target: SharedVideoTarget, clip: VideoClip) {
		when (target) {
			SharedVideoTarget.MERGE -> clips = clips + clip
			SharedVideoTarget.TRIM -> {
				trimClip = clip
				silenceAnalysis = null
				silenceAnalysisUri = null
				requestTrimPreview()
			}
			SharedVideoTarget.SPLIT -> {
				splitClip = clip
				splitPointsUs = emptyList()
				splitPositionFraction = 0.5f
				requestSplitDuration()
			}
			SharedVideoTarget.MIX_IMAGE -> mixDestination = clip
			SharedVideoTarget.MIX_AUDIO -> mixSource = clip
			SharedVideoTarget.COMPRESS -> compressionClip = clip
			SharedVideoTarget.TEXT -> textClip = clip
		}
	}

	private fun receiveSharedVideos(intent: Intent) {
		if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return
		if (sharedVideos.isNotEmpty()) {
			showMessage(getString(R.string.share_pending))
			return
		}
		try {
			val uris = sharedVideoUris(intent)
			sharedVideos = uris.map { uri ->
				val type = contentResolver.getType(uri)
				if (type != null && !type.startsWith("video/")) throw IOException("Shared item is not a video.")
				contentResolver.openFileDescriptor(uri, "r")?.use { }
					?: throw IOException("Could not open shared video.")
				readSelectedVideo(uri)
			}
		} catch (exception: IOException) {
			shareFailed(exception)
		} catch (exception: SecurityException) {
			shareFailed(exception)
		} catch (exception: IllegalArgumentException) {
			shareFailed(exception)
		} catch (exception: BadParcelableException) {
			shareFailed(exception)
		}
	}

	private fun shareFailed(exception: Exception) {
		Log.w("VideoMerge", "Could not read shared videos.", exception)
		showMessage(getString(R.string.share_invalid))
	}

	private fun chooseSharedTarget(target: SharedVideoTarget) {
		val existing = when (target) {
			SharedVideoTarget.MERGE -> null
			SharedVideoTarget.TRIM -> trimClip
			SharedVideoTarget.SPLIT -> splitClip
			SharedVideoTarget.MIX_IMAGE -> mixDestination
			SharedVideoTarget.MIX_AUDIO -> mixSource
			SharedVideoTarget.COMPRESS -> compressionClip
			SharedVideoTarget.TEXT -> textClip
		}
		if (existing != null) shareConfirmTarget = target else applySharedTarget(target)
	}

	private fun applySharedTarget(target: SharedVideoTarget) {
		if (sharedVideos.isEmpty() || (sharedVideos.size > 1 && target != SharedVideoTarget.MERGE)) return
		mode = when (target) {
			SharedVideoTarget.MERGE -> EditorMode.MERGE
			SharedVideoTarget.TRIM -> EditorMode.TRIM
			SharedVideoTarget.SPLIT -> EditorMode.SPLIT
			SharedVideoTarget.MIX_IMAGE, SharedVideoTarget.MIX_AUDIO -> EditorMode.MIX_AUDIO
			SharedVideoTarget.COMPRESS -> EditorMode.COMPRESS
			SharedVideoTarget.TEXT -> EditorMode.TEXT
		}
		sharedVideos.forEach { assignVideo(target, it) }
		sharedVideos = emptyList()
		shareConfirmTarget = null
	}

	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
		setIntent(intent)
		receiveSharedVideos(intent)
	}

	private val writePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
		if (granted) startExport() else showMessage(getString(R.string.error_permission))
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val uris = savedInstanceState?.getStringArrayList("video_uris").orEmpty()
		val names = savedInstanceState?.getStringArrayList("video_names").orEmpty()
		clips = uris.mapIndexed { index, uri -> VideoClip(Uri.parse(uri), names.getOrNull(index) ?: getString(R.string.video_fallback)) }
		splitClip = savedInstanceState?.getString("split_uri")?.let {
			VideoClip(Uri.parse(it), savedInstanceState.getString("split_name") ?: getString(R.string.video_fallback))
		}
		mixDestination = savedInstanceState?.getString("mix_destination_uri")?.let {
			VideoClip(Uri.parse(it), savedInstanceState.getString("mix_destination_name") ?: getString(R.string.video_fallback))
		}
		mixSource = savedInstanceState?.getString("mix_source_uri")?.let {
			VideoClip(Uri.parse(it), savedInstanceState.getString("mix_source_name") ?: getString(R.string.video_fallback))
		}
		compressionClip = savedInstanceState?.getString("compression_uri")?.let {
			VideoClip(Uri.parse(it), savedInstanceState.getString("compression_name") ?: getString(R.string.video_fallback))
		}
		textClip = savedInstanceState?.getString("text_uri")?.let {
			VideoClip(Uri.parse(it), savedInstanceState.getString("text_name") ?: getString(R.string.video_fallback))
		}
		val sharedUris = savedInstanceState?.getStringArrayList("shared_video_uris").orEmpty()
		val sharedNames = savedInstanceState?.getStringArrayList("shared_video_names").orEmpty()
		sharedVideos = sharedUris.mapIndexed { index, uri ->
			VideoClip(Uri.parse(uri), sharedNames.getOrNull(index) ?: getString(R.string.video_fallback))
		}
		shareConfirmTarget = savedInstanceState?.getString("share_confirm_target")?.let { saved ->
			SharedVideoTarget.entries.firstOrNull { it.name == saved }
		}
		overlayText = savedInstanceState?.getString("overlay_text") ?: ""
		textPlacement = savedInstanceState?.getString("text_placement")?.let { saved ->
			TextPlacement.entries.firstOrNull { it.name == saved }
		} ?: TextPlacement.CENTERED
		textFullDuration = savedInstanceState?.getBoolean("text_full_duration", true) ?: true
		textSeconds = savedInstanceState?.getString("text_seconds") ?: "5"
		compressionResolution = savedInstanceState?.getString("compression_resolution")?.let { saved ->
			CompressionResolution.entries.firstOrNull { it.name == saved }
		} ?: CompressionResolution.P720
		compressionBitrate = savedInstanceState?.getString("compression_bitrate")?.let { saved ->
			CompressionBitrate.entries.firstOrNull { it.name == saved }
		} ?: CompressionBitrate.MEDIUM
		mixSourceLevel = savedInstanceState?.getFloat("mix_source_level", 0.5f) ?: 0.5f
		mixMuteAudio = savedInstanceState?.getBoolean("mix_mute_audio") ?: false
		mixNormalizeAudio = savedInstanceState?.getBoolean("mix_normalize_audio") ?: false
		splitPointsUs = savedInstanceState?.getLongArray("split_points")?.toList().orEmpty()
		splitPositionFraction = savedInstanceState?.getFloat("split_position", 0.5f) ?: 0.5f
		splitAutomatic = savedInstanceState?.getBoolean("split_automatic") ?: false
		splitSectionSeconds = savedInstanceState?.getString("split_section_seconds") ?: "60"
		splitGapSeconds = savedInstanceState?.getString("split_gap_seconds") ?: "0"
		trimClip = savedInstanceState?.getString("trim_uri")?.let {
			VideoClip(Uri.parse(it), savedInstanceState.getString("trim_name") ?: getString(R.string.video_fallback))
		}
		mode = savedInstanceState?.getString("editor_mode")?.let { savedMode ->
			EditorMode.entries.firstOrNull { it.name == savedMode }
		} ?: EditorMode.MERGE
		fadeToBlack = savedInstanceState?.getBoolean("fade_to_black") ?: false
		fadeOutAtEnd = savedInstanceState?.getBoolean("fade_out_at_end") ?: false
		normalizeAudio = savedInstanceState?.getBoolean("normalize_audio") ?: false
		normalizeTrimAudio = savedInstanceState?.getBoolean("normalize_trim_audio") ?: false
		thresholdDb = savedInstanceState?.getFloat("threshold_db", -35f) ?: -35f
		beforeFrames = savedInstanceState?.getString("before_frames") ?: "3"
		afterFrames = savedInstanceState?.getString("after_frames") ?: "3"
		if (savedInstanceState == null) receiveSharedVideos(intent)
		enableEdgeToEdge()
		setContent {
			AppTheme {
				MergeScreen(
					clips = clips, trimClip = trimClip, splitClip = splitClip,
					mixDestination = mixDestination, mixSource = mixSource, mode = mode, thresholdDb = thresholdDb,
					compressionClip = compressionClip, compressionResolution = compressionResolution,
					compressionBitrate = compressionBitrate,
					textClip = textClip, overlayText = overlayText, textPlacement = textPlacement,
					textFullDuration = textFullDuration, textSeconds = textSeconds,
					mixSourceLevel = mixSourceLevel,
					mixMuteAudio = mixMuteAudio, mixNormalizeAudio = mixNormalizeAudio,
					splitDurationUs = splitDurationUs, splitPositionFraction = splitPositionFraction,
					splitPointsUs = splitPointsUs, splitAudioSamples = splitAudioSamples, splitAudioFailed = splitAudioFailed,
					splitAutomatic = splitAutomatic, splitSectionSeconds = splitSectionSeconds, splitGapSeconds = splitGapSeconds,
					splitLoading = splitLoading, splitFailed = splitFailed,
					fadeToBlack = fadeToBlack, fadeOutAtEnd = fadeOutAtEnd, normalizeAudio = normalizeAudio,
					normalizeTrimAudio = normalizeTrimAudio,
					beforeFrames = beforeFrames, afterFrames = afterFrames, progress = progress, analyzing = analyzing,
					silencePreview = trimPreview, previewLoading = previewLoading, previewFailed = previewFailed,
					onMode = {
						mode = it
						if (it == EditorMode.TRIM) requestTrimPreview()
						if (it == EditorMode.SPLIT) requestSplitDuration()
					},
					onThreshold = { thresholdDb = it; updateTrimPreview() }, onFadeToBlack = { fadeToBlack = it },
					onFadeOutAtEnd = { fadeOutAtEnd = it },
					onNormalizeAudio = { normalizeAudio = it },
					onNormalizeTrimAudio = { normalizeTrimAudio = it },
					onBeforeFrames = { beforeFrames = it; updateTrimPreview() },
					onAfterFrames = { afterFrames = it; updateTrimPreview() },
					onSplitPosition = { splitPositionFraction = it },
					onAddSplitPoint = ::addSplitPoint, onRemoveSplitPoint = ::removeSplitPoint,
					onSplitAutomatic = { splitAutomatic = it }, onSplitSectionSeconds = { splitSectionSeconds = it },
					onSplitGapSeconds = { splitGapSeconds = it },
					onChooseMixDestination = ::chooseMixDestination, onChooseMixSource = ::chooseMixSource,
					onMixSourceLevel = { mixSourceLevel = it },
					onMixMuteAudio = { mixMuteAudio = it },
					onMixNormalizeAudio = { mixNormalizeAudio = it },
					onCompressionResolution = { compressionResolution = it },
					onCompressionBitrate = { compressionBitrate = it },
					onOverlayText = { overlayText = it },
					onTextPlacement = { textPlacement = it },
					onTextFullDuration = { textFullDuration = it }, onTextSeconds = { textSeconds = it },
					onAdd = ::addVideo, onRemove = ::removeVideo, onClear = { clips = emptyList() }, onMove = ::moveVideo,
					onExport = ::requestExport, onCancel = ::cancelExport,
				)
				if (sharedVideos.isNotEmpty() && progress == null) {
					ShareChooser(
						count = sharedVideos.size,
						confirmTarget = shareConfirmTarget,
						onChoose = ::chooseSharedTarget,
						onConfirm = { shareConfirmTarget?.let(::applySharedTarget) },
						onDismiss = {
							if (shareConfirmTarget != null) shareConfirmTarget = null else sharedVideos = emptyList()
						},
					)
				}
			}
		}
			if (mode == EditorMode.TRIM && trimClip != null) requestTrimPreview()
		if (mode == EditorMode.SPLIT && splitClip != null) requestSplitDuration()
	}

	private fun requestSplitDuration() {
		val clip = splitClip ?: return
		if (splitLoading && splitRequestedUri == clip.uri) return
		splitDurationTask?.cancel(true)
		val generation = ++splitGeneration
		val uri = clip.uri
		splitRequestedUri = uri
		splitDurationUs = null
		splitAudioSamples = emptyList()
		splitAudioFailed = false
		splitLoading = true
		splitFailed = false
		splitDurationTask = analysisExecutor.submit {
			try {
				val (audioSamples, audioFailed) = analyzeSplitPreview(
					readDuration = { readVideoDurationUs(this, uri) },
					onDuration = { duration ->
						handler.post {
							if (generation == splitGeneration && splitClip?.uri == uri) {
								splitDurationUs = duration
							}
						}
					},
					analyzeAudio = {
						try {
							calculateAudioTimelineSamples(
								analyzeSilenceData(this, uri, includeVideoFrames = false, requireAudioTrack = false).windows,
							) to false
						} catch (exception: InterruptedException) {
							throw exception
						} catch (exception: Exception) {
							Log.w("VideoMerge", "Could not analyze audio levels for split preview.", exception)
							emptyList<Float>() to true
						}
					},
				)
				handler.post {
					if (generation == splitGeneration && splitClip?.uri == uri) {
						splitAudioSamples = audioSamples
						splitAudioFailed = audioFailed
						splitLoading = false
						splitDurationTask = null
					}
				}
			} catch (exception: Exception) {
				if (exception !is InterruptedException) Log.w("VideoMerge", "Could not read duration for split preview.", exception)
				handler.post {
					if (generation == splitGeneration && splitClip?.uri == uri) {
						splitLoading = false
						splitFailed = exception !is InterruptedException
						splitDurationTask = null
					}
				}
			}
		}
	}

	private fun addSplitPoint() {
		val duration = splitDurationUs ?: return
		val point = (duration * splitPositionFraction).toLong()
		if (point in 1 until duration && point !in splitPointsUs) splitPointsUs = (splitPointsUs + point).sorted()
	}

	private fun removeSplitPoint(pointUs: Long) {
		splitPointsUs = splitPointsUs - pointUs
	}

	private fun requestTrimPreview() {
		val clip = trimClip ?: return
		if (beforeFrames.toIntOrNull()?.let { it in 0..3000 } != true || afterFrames.toIntOrNull()?.let { it in 0..3000 } != true) {
			trimPreview = null
			previewLoading = false
			return
		}
		if (silenceAnalysisUri == clip.uri && silenceAnalysis != null) {
			updateTrimPreview()
			return
		}
		if (previewLoading && previewRequestedUri == clip.uri) return
		previewAnalysisTask?.cancel(true)
		val generation = ++previewGeneration
		val uri = clip.uri
		previewRequestedUri = uri
		previewLoading = true
		previewFailed = false
		trimPreview = null
		previewAnalysisTask = analysisExecutor.submit {
			try {
				val analysis = analyzeSilenceData(this, uri)
				handler.post {
					if (generation == previewGeneration && trimClip?.uri == uri) {
						silenceAnalysis = analysis
						silenceAnalysisUri = uri
						previewAnalysisTask = null
						updateTrimPreview()
					}
				}
			} catch (exception: Exception) {
				handler.post {
					if (generation == previewGeneration && trimClip?.uri == uri) {
						previewAnalysisTask = null
						previewLoading = false
						previewFailed = exception !is InterruptedException
					}
				}
			}
		}
	}

	private fun updateTrimPreview() {
		val clip = trimClip ?: return
		val analysis = silenceAnalysis?.takeIf { silenceAnalysisUri == clip.uri } ?: run {
			requestTrimPreview()
			return
		}
		val before = beforeFrames.toIntOrNull()?.takeIf { it in 0..3000 }
		val after = afterFrames.toIntOrNull()?.takeIf { it in 0..3000 }
		if (before == null || after == null) {
			trimPreview = null
			previewLoading = false
			return
		}
		trimPreview = calculateSilencePreview(analysis, thresholdDb, before, after)
		previewLoading = false
		previewFailed = false
	}

	private fun addVideo() {
		try {
			if (mode == EditorMode.MERGE) {
				mergeVideoPicker.launch(mergePickerRequest())
			} else videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
		} catch (_: ActivityNotFoundException) {
			showMessage(getString(R.string.error_picker))
		}
	}

	private fun chooseMixDestination() {
		selectingMixSource = false
		addVideo()
	}

	private fun chooseMixSource() {
		selectingMixSource = true
		addVideo()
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
		val splitDuration = splitDurationUs
		if (mode == EditorMode.SPLIT && (splitClip == null || splitDuration == null ||
			(if (splitAutomatic) automaticSplitRanges(splitDuration, splitSectionSeconds, splitGapSeconds) == null else splitPointsUs.isEmpty()))) return
		if (mode == EditorMode.MIX_AUDIO &&
			!((mixDestination != null && mixSource != null) ||
				((mixDestination != null || mixSource != null) && (mixMuteAudio || mixNormalizeAudio)))
		) return
		if (mode == EditorMode.COMPRESS && compressionClip == null) return
		if (mode == EditorMode.TEXT && (textClip == null || overlayText.isBlank() || (!textFullDuration && parseOverlayDurationUs(textSeconds) == null))) return
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
			checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
		) {
			writePermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
		} else {
			startExport()
		}
	}

	private fun startExport() {
		if (mode == EditorMode.TEXT) {
			val clip = textClip ?: return
			val output = File(cacheDir, "text_${System.currentTimeMillis()}.mp4")
			outputFile = output
			cancelled = false
			val generation = ++exportGeneration
			progress = 0
			try {
				val durationUs = if (textFullDuration) null else requireNotNull(parseOverlayDurationUs(textSeconds))
				startTransformer(createTextComposition(clip.uri, overlayText, durationUs, textPlacement), output, generation)
			} catch (exception: Exception) {
				exportFailed(exception)
			}
			return
		}
		if (mode == EditorMode.COMPRESS) {
			val clip = compressionClip ?: return
			val output = File(cacheDir, "compressed_${System.currentTimeMillis()}.mp4")
			outputFile = output
			cancelled = false
			val generation = ++exportGeneration
			progress = 0
			val resolution = compressionResolution
			val quality = compressionBitrate
			analyzing = true
			analysisTask = analysisExecutor.submit {
				try {
					val info = readCompressionSourceInfo(this, clip.uri)
					val bitrate = compressionTargetBitrate(info.width, info.height, resolution, quality)
					val composition = createCompressionComposition(clip.uri, resolution)
					handler.post {
						if (!cancelled && generation == exportGeneration) {
							analysisTask = null
							analyzing = false
							startTransformer(composition, output, generation, bitrate)
						}
					}
				} catch (exception: Exception) {
					handler.post { if (!cancelled && generation == exportGeneration) exportFailed(exception) }
				}
			}
			return
		}
		if (mode == EditorMode.MIX_AUDIO) {
			startAudioMixExport()
			return
		}
		if (mode == EditorMode.SPLIT) {
			startSplitExport()
			return
		}
		if (mode == EditorMode.MERGE && clips.size < 2) return
		val trimVideo = if (mode == EditorMode.TRIM) trimClip ?: return else null
		val before = if (trimVideo != null) beforeFrames.toIntOrNull()?.takeIf { it in 0..3000 } ?: return else 0
		val after = if (trimVideo != null) afterFrames.toIntOrNull()?.takeIf { it in 0..3000 } ?: return else 0
		val output = File(cacheDir, "merge_${System.currentTimeMillis()}.mp4")
		outputFile = output
		cancelled = false
		val generation = ++exportGeneration
		progress = 0
		val cachedSilenceAnalysis = if (trimVideo != null && silenceAnalysisUri == trimVideo.uri) silenceAnalysis else null
		if (trimVideo != null) {
			previewGeneration++
			previewAnalysisTask?.cancel(true)
			previewAnalysisTask = null
			previewLoading = false
		}
		if (trimVideo != null || fadeToBlack || fadeOutAtEnd || normalizeAudio) {
			val threshold = thresholdDb
			val clipUris = clips.map { it.uri }
			val shouldFade = fadeToBlack
			val shouldFadeOutAtEnd = fadeOutAtEnd
			val shouldNormalize = normalizeAudio
			analyzing = true
			analysisTask = analysisExecutor.submit {
				try {
					val composition = if (trimVideo != null) {
						val analysis = cachedSilenceAnalysis ?: analyzeSilenceData(this, trimVideo.uri)
						val preview = calculateSilencePreview(analysis, threshold, before, after)
						if (preview.retainedRanges.isEmpty()) throw IOException(getString(R.string.no_audible_audio))
						val audioGain = if (normalizeTrimAudio) {
							calculateOutputNormalizationGain(analyzeAudioLevel(this, trimVideo.uri, preview.retainedRanges))
						} else 1f
						createTrimComposition(trimVideo.uri, preview.retainedRanges, audioGain)
					} else {
						val durations = if (shouldFade || shouldFadeOutAtEnd) clipUris.map { uri ->
							if (Thread.currentThread().isInterrupted) throw InterruptedException()
							readVideoDurationUs(this, uri)
						} else null
						val gains = if (shouldNormalize) {
							calculateAudioNormalizationGains(clipUris.map { uri -> analyzeAudioLevel(this, uri) })
						} else null
						createVideoMergeComposition(
							clipUris,
							durations,
							gains,
							fadeOutAtEnd = shouldFadeOutAtEnd,
							fadeBetweenClips = shouldFade,
						)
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

	private fun startAudioMixExport() {
		val destination = mixDestination
		val source = mixSource
		val singleClip = if (destination == null) source else if (source == null) destination else null
		if (singleClip != null && !mixMuteAudio && !mixNormalizeAudio) return
		val sourceGain = mixSourceLevel
		val destinationGain = 1f - sourceGain
		val muteAudio = mixMuteAudio
		val normalizeAudio = mixNormalizeAudio
		val output = File(cacheDir, "audio_mix_${System.currentTimeMillis()}.mp4")
		outputFile = output
		cancelled = false
		val generation = ++exportGeneration
		progress = 0
		analyzing = true
		analysisTask = analysisExecutor.submit {
			try {
				val composition = if (singleClip != null) {
					val audioGain = if (normalizeAudio && !muteAudio) {
						if (!hasAudioTrack(this, singleClip.uri)) throw IOException(getString(R.string.audio_mix_source_missing))
						calculateOutputNormalizationGain(analyzeAudioLevel(this, singleClip.uri))
					} else 1f
					createAudioProcessingComposition(singleClip.uri, muteAudio, audioGain)
				} else {
					val imageVideo = requireNotNull(destination)
					val audioVideo = requireNotNull(source)
					val destinationDurationUs = readVideoDurationUs(this, imageVideo.uri)
					if (!hasAudioTrack(this, audioVideo.uri)) throw IOException(getString(R.string.audio_mix_source_missing))
					val sourceDurationUs = minOf(destinationDurationUs, readVideoDurationUs(this, audioVideo.uri))
					val normalizedGains = if (normalizeAudio) {
						listOf(
							if (muteAudio) 1f else calculateOutputNormalizationGain(analyzeAudioLevel(this, imageVideo.uri)),
							calculateOutputNormalizationGain(analyzeAudioLevel(this, audioVideo.uri)),
						)
					} else listOf(1f, 1f)
					createAudioMixComposition(
						imageVideo.uri,
						audioVideo.uri,
						sourceDurationUs,
						destinationGain * normalizedGains[0],
						sourceGain * normalizedGains[1],
						muteDestinationAudio = muteAudio,
					)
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
	}

	private fun startSplitExport() {
		val clip = splitClip ?: return
		val duration = splitDurationUs ?: return
		val ranges = try {
			if (splitAutomatic) {
				automaticSplitRanges(duration, splitSectionSeconds, splitGapSeconds) ?: return
			} else {
				calculateSplitRanges(duration, splitPointsUs)
			}
		} catch (exception: IllegalArgumentException) {
			showMessage(getString(R.string.export_failed))
			return
		}
		if (!splitAutomatic && ranges.size < 2) return
		cancelled = false
		splitRanges = ranges
		splitExportIndex = 0
		splitExportTimestamp = System.currentTimeMillis()
		progress = 0
		startNextSplitPart(clip, ++exportGeneration)
	}

	private fun startNextSplitPart(clip: VideoClip, generation: Int) {
		if (cancelled || generation != exportGeneration) return
		if (splitExportIndex >= splitRanges.size) {
			splitGeneration++
			splitDurationTask?.cancel(true)
			splitDurationTask = null
			splitLoading = false
			stopProgress()
			transformer = null
			outputFile?.delete()
			outputFile = null
			progress = null
			splitClip = null
			splitDurationUs = null
			splitAudioSamples = emptyList()
			splitAudioFailed = false
			splitPointsUs = emptyList()
			splitRanges = emptyList()
			showMessage(getString(R.string.split_complete, splitExportIndex))
			return
		}
		val range = splitRanges[splitExportIndex]
		val output = File(cacheDir, "split_${splitExportTimestamp}_${splitExportIndex + 1}.mp4")
		outputFile = output
		try {
			val active = Transformer.Builder(this).addListener(object : Transformer.Listener {
				override fun onCompleted(composition: Composition, result: ExportResult) {
					if (cancelled || generation != exportGeneration) return
					stopProgress()
					transformer = null
					try {
						val saved = saveVideo(output, "split_${splitExportTimestamp}_part_${splitExportIndex + 1}.mp4")
						clips = addExportedVideo(clips, EditorMode.SPLIT, saved)
						output.delete()
						outputFile = null
						splitExportIndex++
						progress = (splitExportIndex * 100 / splitRanges.size).coerceAtMost(99)
						startNextSplitPart(clip, generation)
					} catch (exception: Exception) {
						exportFailed(exception)
					}
				}

				override fun onError(composition: Composition, result: ExportResult, exception: ExportException) {
					if (!cancelled && generation == exportGeneration) exportFailed(exception)
				}
			}).build()
			transformer = active
			active.start(createTrimComposition(clip.uri, listOf(range)), output.absolutePath)
			val runnable = object : Runnable {
				override fun run() {
					if (transformer !== active) return
					val holder = ProgressHolder()
					if (active.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
						progress = (((splitExportIndex + holder.progress / 100f) / splitRanges.size) * 100).toInt().coerceIn(0, 99)
					}
					handler.postDelayed(this, 500)
				}
			}
			progressRunnable = runnable
			handler.post(runnable)
		} catch (exception: Exception) {
			exportFailed(exception)
		}
	}

	private fun startTransformer(composition: Composition, output: File, generation: Int, compression: Int? = null) {
		try {
			val builder = Transformer.Builder(this)
			if (compression != null) {
				builder.setVideoMimeType(COMPRESSION_VIDEO_MIME_TYPE)
					.setEncoderFactory(compressionEncoderFactory(this, compression))
			}
			val active = builder.addListener(object : Transformer.Listener {
				override fun onCompleted(composition: Composition, result: ExportResult) {
					if (cancelled || generation != exportGeneration) return
					stopProgress()
					transformer = null
					try {
						val saved = when (mode) {
							EditorMode.MIX_AUDIO -> saveVideo(output, "audio_mix_${System.currentTimeMillis()}.mp4")
							EditorMode.COMPRESS -> saveVideo(output, "compressed_${System.currentTimeMillis()}.mp4")
							EditorMode.TEXT -> saveVideo(output, "text_${System.currentTimeMillis()}.mp4")
							else -> saveVideo(output)
						}
						clips = addExportedVideo(clips, mode, saved)
						output.delete()
						outputFile = null
						when (mode) {
							EditorMode.TRIM -> {
								trimClip = null
								silenceAnalysis = null
								silenceAnalysisUri = null
								trimPreview = null
							}
							EditorMode.MIX_AUDIO -> {
								mixDestination = null
								mixSource = null
							}
							EditorMode.COMPRESS -> compressionClip = null
							EditorMode.TEXT -> textClip = null
							EditorMode.MERGE -> clips = emptyList()
							EditorMode.SPLIT -> Unit
						}
						progress = null
						openVideo(saved.uri)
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

	private fun saveVideo(source: File): VideoClip = saveVideo(source, "merged_${System.currentTimeMillis()}.mp4")

	private fun saveVideo(source: File, displayName: String): VideoClip {
		val values = ContentValues().apply {
			put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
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
		return VideoClip(uri, displayName)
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
		val savedSplitParts = if (mode == EditorMode.SPLIT) splitExportIndex else 0
		cancelled = true
		exportGeneration++
		analysisTask?.cancel(true)
		previewAnalysisTask?.cancel(true)
		analysisTask = null
		analyzing = false
		stopProgress()
		transformer?.cancel()
		transformer = null
		outputFile?.delete()
		outputFile = null
		progress = null
		if (savedSplitParts > 0) showMessage(getString(R.string.split_cancelled, savedSplitParts))
		else showMessage(getString(R.string.export_cancelled))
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
		outState.putString("split_uri", splitClip?.uri?.toString())
		outState.putString("split_name", splitClip?.name)
		outState.putString("mix_destination_uri", mixDestination?.uri?.toString())
		outState.putString("mix_destination_name", mixDestination?.name)
		outState.putString("mix_source_uri", mixSource?.uri?.toString())
		outState.putString("mix_source_name", mixSource?.name)
		outState.putString("compression_uri", compressionClip?.uri?.toString())
		outState.putString("compression_name", compressionClip?.name)
		outState.putString("text_uri", textClip?.uri?.toString())
		outState.putString("text_name", textClip?.name)
		outState.putStringArrayList("shared_video_uris", ArrayList(sharedVideos.map { it.uri.toString() }))
		outState.putStringArrayList("shared_video_names", ArrayList(sharedVideos.map { it.name }))
		outState.putString("share_confirm_target", shareConfirmTarget?.name)
		outState.putString("overlay_text", overlayText)
		outState.putString("text_placement", textPlacement.name)
		outState.putBoolean("text_full_duration", textFullDuration)
		outState.putString("text_seconds", textSeconds)
		outState.putString("compression_resolution", compressionResolution.name)
		outState.putString("compression_bitrate", compressionBitrate.name)
		outState.putFloat("mix_source_level", mixSourceLevel)
		outState.putBoolean("mix_mute_audio", mixMuteAudio)
		outState.putBoolean("mix_normalize_audio", mixNormalizeAudio)
		outState.putLongArray("split_points", splitPointsUs.toLongArray())
		outState.putFloat("split_position", splitPositionFraction)
		outState.putBoolean("split_automatic", splitAutomatic)
		outState.putString("split_section_seconds", splitSectionSeconds)
		outState.putString("split_gap_seconds", splitGapSeconds)
		outState.putString("trim_uri", trimClip?.uri?.toString())
		outState.putString("trim_name", trimClip?.name)
		outState.putString("editor_mode", mode.name)
		outState.putBoolean("fade_to_black", fadeToBlack)
		outState.putBoolean("fade_out_at_end", fadeOutAtEnd)
		outState.putBoolean("normalize_audio", normalizeAudio)
		outState.putBoolean("normalize_trim_audio", normalizeTrimAudio)
		outState.putFloat("threshold_db", thresholdDb)
		outState.putString("before_frames", beforeFrames)
		outState.putString("after_frames", afterFrames)
	}

	override fun onDestroy() {
		cancelled = true
		exportGeneration++
		analysisTask?.cancel(true)
		splitDurationTask?.cancel(true)
		analysisExecutor.shutdownNow()
		stopProgress()
		transformer?.cancel()
		outputFile?.delete()
		super.onDestroy()
	}
}