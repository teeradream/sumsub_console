package com.metallic.chiaki.stream

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class InPlaceOverlayBlock(
    val id: String,
    val leftNorm: Float,
    val topNorm: Float,
    val widthNorm: Float,
    val heightNorm: Float,
    val english: String,
    val thai: String,
    val zone: String, // "LEFT" | "RIGHT" | "TOP"
    val bgColorHex: String = "#12151E",
    val textColorHex: String = "#FFFFFF"
)

data class HeadlessOverlaySnapshot(
    val subtitles: List<StreamActivity.SubtitleHistoryItem> = emptyList(),
    val popupLeftThai: String = "",
    val popupLeftVisible: Boolean = false,
    val popupRightSender: String = "",
    val popupRightBody: String = "",
    val popupRightThai: String = "",
    val popupRightVisible: Boolean = false,
    val inPlaceBlocks: List<InPlaceOverlayBlock> = emptyList(),
    val noteThai: String = "",
    val noteEnglish: String = "",
    val noteVisible: Boolean = false,
    val connectedTvName: String? = null,
    val localIp: String = "0.0.0.0",
    val isSubtitleEnabled: Boolean = true,
    val isPopupZonesMode: Boolean = false,
    val popupDisplayMode: String = "IN_PLACE",
    val isTtsEnabled: Boolean = false,
    val isTvCastEnabled: Boolean = true,
    val isTranslatingPaused: Boolean = false
)

/**
 * Self-contained OCR -> 0ms Cache / AI 7 Providers -> Thai TTS -> TV Overlay Engine.
 * Runs completely headless inside PsBackgroundService (even when screen is locked or app is in background)
 * and publishes live state to both MainActivity (PS Companion Hub) and StreamActivity (Monitor & Crop Editor).
 */
class HeadlessTranslationEngine(private val appContext: Context) : TextToSpeech.OnInitListener {

    companion object {
        private const val TAG = "SUMSUBEngine"
        private const val PREVIEW_AUTO_HIDE_MS = 3800L
    }

    private val cropPrefs = appContext.getSharedPreferences("ps_translator_crop", Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ocrPrepThread = HandlerThread("SUMSUB-OcrPrep").apply { start() }
    private val ocrPrepHandler = Handler(ocrPrepThread.looper)
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    val translationCacheDb: TranslationCacheDb = TranslationCacheDb(appContext)

    private val _overlayState = MutableStateFlow(HeadlessOverlaySnapshot())
    val overlayState: StateFlow<HeadlessOverlaySnapshot> = _overlayState.asStateFlow()

    var tvOverlayServer: TvOverlayServer? = null
        private set

    // Live style & behavior settings (loaded from cropPrefs)
    var isSubtitleEnabled = true
    var currentSubTextColor = Color.parseColor("#00FF88")
    var currentSpeakerColorMode = "SAME"
    var currentSpeakerCustomColor = Color.parseColor("#FFD700")
    var currentSubFontSize = 26
    var currentSubPosition = "BOTTOM"
    var currentSubVerticalPercent = 15
    var currentSubBgOpacity = 80
    var isSubtitleBgEnabled = true
    var maxHistoryLines = 3
    var mainSubHoldSeconds = 10
    var isFilterShortTextEnabled = true

    var isPopupZonesMode = false
    var popupDisplayMode = "IN_PLACE" // "IN_PLACE" (Auto-HUD overlay on original text) | "CARDS" (Manual Left/Right cards)
    var isAutoHudMissionEnabled = true
    var isPopupLeftEnabled = true
    var isPopupRightEnabled = true
    var isFilterPopupHudEnabled = true
    var popupHoldDurationMs = 5000L
    var popupLeftVerticalPercent = 8
    var popupRightVerticalPercent = 8
    var popupLeftFontSizeSp = 18
    var popupRightFontSizeSp = 18

    var isTtsEnabled = false
    var isGeminiTtsEnabled = true
    var isSkipSpeakerNameInTts = true
    var voiceGenderMode = StreamActivity.VoiceGenderMode.AUTO_AI
    var speechSpeedRate = 1.25f
    var ttsQueueMode = StreamActivity.TtsQueueMode.SMART_QUEUE

    var isPopupTtsEnabled = true
    var popupTtsMode = StreamActivity.PopupTtsMode.SMART_QUEUE
    var popupVoiceTone = StreamActivity.PopupVoiceTone.BRIGHT
    var popupVolume = 0.75f
    var isPopupStereoPanEnabled = false
    var isPopupChimeEnabled = true

    var isTvCastEnabled = true
    var isLocalCacheEnabled = true
    var activeTranslationProvider = StreamActivity.TranslationProvider.GOOGLE_FREE
    var geminiApiKey = ""

    @Volatile
    var isTranslatingPaused = false
        private set

    // Subtitle & popup runtime buffers
    private val subtitleHistory = mutableListOf<StreamActivity.SubtitleHistoryItem>()
    private var lastTranslatedEnglish = ""
    private var lastTranslatedThai = ""
    private var isTranslating = false
    private var pendingOcrEnglish = ""
    private var queuedLatestEnglish = ""

    private var captureFrameCounter = 0
    @Volatile
    var isCapturing = false
        private set
    private var isScanningNote = false

    private var isScanningPopupLeft = false
    private var isScanningPopupRight = false
    private var isTranslatingPopupLeft = false
    private var isTranslatingPopupRight = false
    private var lastPopupLeftEnglish = ""
    private var lastPopupLeftThai = ""
    private var lastPopupRightEnglish = ""
    private var lastPopupRightThai = ""
    private var queuedPopupLeftEnglish = ""
    private var queuedPopupRightEnglish = ""
    private var pendingPopupLeftCandidate = ""
    private var pendingPopupLeftStableTicks = 0
    private var pendingPopupLeftFirstSeenMs = 0L
    private var pendingPopupRightCandidate = ""
    private var pendingPopupRightStableTicks = 0
    private var pendingPopupRightFirstSeenMs = 0L
    private var isPopupLeftVisible = false
    private var isPopupRightVisible = false

    // Auto-HUD In-Place Overlay tracking + Anti-3D Sign Stability Filter
    private data class AutoHudCandidate(
        val zone: String,
        val leftNorm: Float,
        val topNorm: Float,
        val widthNorm: Float,
        val heightNorm: Float,
        val text: String,
        val bgColorHex: String,
        val textColorHex: String,
        var stableTicks: Int = 1,
        var firstSeenMs: Long = System.currentTimeMillis(),
        var lastSeenMs: Long = System.currentTimeMillis()
    )

    private data class ActiveInPlaceEntry(
        var block: InPlaceOverlayBlock,
        var lastSeenMs: Long,
        var createdMs: Long
    )

    @Volatile
    private var isScanningAutoHud = false
    private val pendingAutoHudCandidates = mutableListOf<AutoHudCandidate>()
    private val activeInPlaceEntries = mutableListOf<ActiveInPlaceEntry>()
    private val translatingInPlaceKeys = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private var previewInPlaceBlocks: List<InPlaceOverlayBlock>? = null

    // Fast Pixel-Diff Skip fingerprints (drastically reduces CPU/ML Kit load on Galaxy A14)
    private var lastSubFingerprint: IntArray? = null
    private var lastSubOcrMs: Long = 0L
    private var lastHudFingerprint: IntArray? = null
    private var lastHudOcrMs: Long = 0L

    private var lastNoteThai = ""
    private var lastNoteEnglish = ""
    private var isNoteVisible = false

    // Temporary live preview boxes for TV positioning feedback
    private var previewMainSubText: String? = null
    private var previewPopupLeftText: String? = null
    private var previewPopupRightText: String? = null

    // TTS engines
    private var tts: TextToSpeech? = null
    private var popupTts: TextToSpeech? = null
    private var isPopupTtsReady = false
    private val activeUtterances = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private var lastSpokenThai = ""
    private var lastSpokenTimeMs = 0L
    private var geminiMediaPlayer: MediaPlayer? = null
    private val geminiAudioQueue = java.util.ArrayDeque<File>()
    private var popupMediaPlayer: MediaPlayer? = null
    private val popupGeminiAudioQueue = java.util.ArrayDeque<Pair<File, StreamActivity.PopupSide>>()
    private var popupChimeToneGenerator: ToneGenerator? = null
    private var pendingSmartPopupSpeech: StreamActivity.PendingPopupSpeech? = null

    private var isDestroyed = false

    private val autoHideSubtitleRunnable = Runnable {
        if (!isDestroyed && previewMainSubText == null) {
            subtitleHistory.clear()
            lastTranslatedEnglish = ""
            lastTranslatedThai = ""
            publishStateAndSyncTv()
        }
    }

    private val hidePopupLeftRunnable = Runnable {
        if (!isDestroyed) {
            isPopupLeftVisible = false
            publishStateAndSyncTv()
        }
    }

    private val hidePopupRightRunnable = Runnable {
        if (!isDestroyed) {
            isPopupRightVisible = false
            publishStateAndSyncTv()
        }
    }

    private val hideNoteRunnable = Runnable {
        if (!isDestroyed) {
            isNoteVisible = false
            lastNoteThai = ""
            lastNoteEnglish = ""
            publishStateAndSyncTv()
        }
    }

    private val clearMainPreviewRunnable = Runnable {
        previewMainSubText = null
        publishStateAndSyncTv()
    }

    private val clearLeftPreviewRunnable = Runnable {
        previewPopupLeftText = null
        publishStateAndSyncTv()
    }

    private val clearRightPreviewRunnable = Runnable {
        previewPopupRightText = null
        publishStateAndSyncTv()
    }

    private val clearInPlacePreviewRunnable = Runnable {
        previewInPlaceBlocks = null
        publishStateAndSyncTv()
    }

    init {
        reloadSettingsFromPrefs(syncNow = false)
        tts = TextToSpeech(appContext, this)
        popupTts = TextToSpeech(appContext) { st ->
            if (st == TextToSpeech.SUCCESS) {
                try {
                    popupTts?.language = Locale("th", "TH")
                    isPopupTtsReady = true
                } catch (_: Exception) {}
            }
        }
        startOrStopTvServer()
        publishStateAndSyncTv()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("th", "TH")
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId != null) activeUtterances.remove(utteranceId)
                    mainHandler.post { tryFlushPendingSmartPopupSpeech() }
                }
                override fun onError(utteranceId: String?) {
                    if (utteranceId != null) activeUtterances.remove(utteranceId)
                    mainHandler.post { tryFlushPendingSmartPopupSpeech() }
                }
                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    if (utteranceId != null) activeUtterances.remove(utteranceId)
                    mainHandler.post { tryFlushPendingSmartPopupSpeech() }
                }
            })
        }
    }

    fun reloadSettingsFromPrefs(syncNow: Boolean = true) {
        isSubtitleEnabled = cropPrefs.getBoolean("sub_overlay_enabled", true)
        currentSubTextColor = try {
            Color.parseColor(cropPrefs.getString("sub_text_color", "#00FF88") ?: "#00FF88")
        } catch (_: Exception) {
            Color.parseColor("#00FF88")
        }
        currentSpeakerColorMode = cropPrefs.getString("sub_speaker_color_mode", "SAME") ?: "SAME"
        if (currentSpeakerColorMode !in listOf("SAME", "CUSTOM", "AUTO")) currentSpeakerColorMode = "SAME"
        currentSpeakerCustomColor = try {
            Color.parseColor(cropPrefs.getString("sub_speaker_custom_color", "#FFD700") ?: "#FFD700")
        } catch (_: Exception) {
            Color.parseColor("#FFD700")
        }
        currentSubFontSize = cropPrefs.getInt("sub_font_size_sp", 26).coerceIn(10, 80)
        currentSubPosition = cropPrefs.getString("sub_position", "BOTTOM") ?: "BOTTOM"
        val defaultVert = if (currentSubPosition == "CENTER") 50 else 15
        currentSubVerticalPercent = cropPrefs.getInt("sub_vertical_percent", defaultVert).coerceIn(0, 100)
        currentSubBgOpacity = cropPrefs.getInt("sub_bg_opacity", 80).coerceIn(0, 100)
        isSubtitleBgEnabled = cropPrefs.getBoolean("sub_bg_enabled", true)
        maxHistoryLines = cropPrefs.getInt("sub_history_limit", 3).coerceIn(1, 3)
        mainSubHoldSeconds = cropPrefs.getInt("sub_hold_seconds", 10).coerceIn(0, 20)
        isFilterShortTextEnabled = cropPrefs.getBoolean("filter_short_ui", true)

        isPopupZonesMode = cropPrefs.getBoolean("popup_zones_mode", false)
        popupDisplayMode = cropPrefs.getString("popup_display_mode", "IN_PLACE")
            ?.takeIf { it == "IN_PLACE" || it == "CARDS" } ?: "IN_PLACE"
        isAutoHudMissionEnabled = cropPrefs.getBoolean("auto_hud_mission_enabled", true)
        isPopupLeftEnabled = cropPrefs.getBoolean("popup_left_enabled", true)
        isPopupRightEnabled = cropPrefs.getBoolean("popup_right_enabled", true)
        if (!isPopupZonesMode || popupDisplayMode != "IN_PLACE") {
            activeInPlaceEntries.clear()
            pendingAutoHudCandidates.clear()
        }
        if (!isPopupZonesMode || popupDisplayMode != "CARDS") {
            isPopupLeftVisible = false
            isPopupRightVisible = false
        }
        isFilterPopupHudEnabled = cropPrefs.getBoolean("popup_filter_hud", true)
        popupHoldDurationMs = cropPrefs.getLong("popup_hold_duration_ms", 5000L)
        popupLeftVerticalPercent = cropPrefs.getInt("popup_left_vertical_percent", 8).coerceIn(0, 100)
        popupRightVerticalPercent = cropPrefs.getInt("popup_right_vertical_percent", 8).coerceIn(0, 100)
        popupLeftFontSizeSp = cropPrefs.getInt("popup_left_font_size_sp", 18).coerceIn(10, 48)
        popupRightFontSizeSp = cropPrefs.getInt("popup_right_font_size_sp", 18).coerceIn(10, 48)

        val prevTts = isTtsEnabled
        isTtsEnabled = cropPrefs.getBoolean("tts_voice_enabled", false)
        if (prevTts && !isTtsEnabled) {
            stopAllTtsPlayback()
        }
        isGeminiTtsEnabled = cropPrefs.getBoolean("gemini_tts_enabled", true)
        isSkipSpeakerNameInTts = cropPrefs.getBoolean("skip_speaker_name_tts", true)
        voiceGenderMode = try {
            StreamActivity.VoiceGenderMode.valueOf(
                cropPrefs.getString("voice_gender_mode", StreamActivity.VoiceGenderMode.AUTO_AI.name)
                    ?: StreamActivity.VoiceGenderMode.AUTO_AI.name
            )
        } catch (_: Exception) {
            StreamActivity.VoiceGenderMode.AUTO_AI
        }
        speechSpeedRate = cropPrefs.getFloat("speech_speed_rate", 1.25f)
        ttsQueueMode = try {
            StreamActivity.TtsQueueMode.valueOf(
                cropPrefs.getString("tts_queue_mode", StreamActivity.TtsQueueMode.SMART_QUEUE.name)
                    ?: StreamActivity.TtsQueueMode.SMART_QUEUE.name
            )
        } catch (_: Exception) {
            StreamActivity.TtsQueueMode.SMART_QUEUE
        }

        isPopupTtsEnabled = cropPrefs.getBoolean("popup_tts_enabled", true)
        popupTtsMode = try {
            StreamActivity.PopupTtsMode.valueOf(
                cropPrefs.getString("popup_tts_mode", StreamActivity.PopupTtsMode.SMART_QUEUE.name)
                    ?: StreamActivity.PopupTtsMode.SMART_QUEUE.name
            )
        } catch (_: Exception) {
            StreamActivity.PopupTtsMode.SMART_QUEUE
        }
        popupVoiceTone = try {
            StreamActivity.PopupVoiceTone.valueOf(
                cropPrefs.getString("popup_voice_tone", StreamActivity.PopupVoiceTone.BRIGHT.name)
                    ?: StreamActivity.PopupVoiceTone.BRIGHT.name
            )
        } catch (_: Exception) {
            StreamActivity.PopupVoiceTone.BRIGHT
        }
        popupVolume = cropPrefs.getFloat("popup_volume", 0.75f).coerceIn(0.30f, 1.0f)
        isPopupStereoPanEnabled = cropPrefs.getBoolean("popup_stereo_pan", false)
        isPopupChimeEnabled = cropPrefs.getBoolean("popup_chime", true)

        isTvCastEnabled = cropPrefs.getBoolean("tv_cast_overlay_enabled", true)
        isLocalCacheEnabled = cropPrefs.getBoolean("local_cache_enabled", true)
        geminiApiKey = cropPrefs.getString("gemini_api_key", "")?.trim() ?: ""
        activeTranslationProvider = try {
            val saved = cropPrefs.getString("translation_provider", null)
            if (saved != null) StreamActivity.TranslationProvider.valueOf(saved)
            else StreamActivity.TranslationProvider.GOOGLE_FREE
        } catch (_: Exception) {
            StreamActivity.TranslationProvider.GOOGLE_FREE
        }

        startOrStopTvServer()
        if (syncNow) {
            if (subtitleHistory.isNotEmpty()) scheduleMainSubtitleAutoHide()
            publishStateAndSyncTv()
        }
    }

    private fun startOrStopTvServer() {
        if (isTvCastEnabled) {
            if (tvOverlayServer == null) {
                tvOverlayServer = TvOverlayServer(appContext) {
                    mainHandler.post { publishStateAndSyncTv() }
                }.also { it.start() }
            }
        } else {
            tvOverlayServer?.clearOverlayState()
            tvOverlayServer?.stop()
            tvOverlayServer = null
        }
    }

    fun setTranslatingPaused(paused: Boolean) {
        isTranslatingPaused = paused
        if (paused) {
            clearAllSubtitlesAndSyncTv()
        } else {
            publishStateAndSyncTv()
        }
    }

    /**
     * Live TV preview when dragging Main Subtitle vertical position slider on phone.
     */
    fun previewMainSubVerticalPosition(percent: Int) {
        currentSubVerticalPercent = percent.coerceIn(0, 100)
        previewMainSubText = "ตัวอย่างตำแหน่งซับหลัก (ขึ้น–ลง: $currentSubVerticalPercent%)"
        mainHandler.removeCallbacks(clearMainPreviewRunnable)
        mainHandler.postDelayed(clearMainPreviewRunnable, PREVIEW_AUTO_HIDE_MS)
        publishStateAndSyncTv()
    }

    /**
     * Live TV preview when dragging Left or Right Popup vertical position or font size on phone.
     */
    fun previewPopupVerticalPosition(side: StreamActivity.PopupSide, percent: Int) {
        previewPopupStyle(side = side, verticalPercent = percent, fontSizeSp = null)
    }

    fun previewPopupStyle(side: StreamActivity.PopupSide, verticalPercent: Int? = null, fontSizeSp: Int? = null) {
        if (side == StreamActivity.PopupSide.LEFT) {
            if (verticalPercent != null) popupLeftVerticalPercent = verticalPercent.coerceIn(0, 100)
            if (fontSizeSp != null) popupLeftFontSizeSp = fontSizeSp.coerceIn(10, 48)
            previewPopupLeftText = "ตัวอย่างกล่องคำแนะนำซ้าย (${popupLeftFontSizeSp}sp | สูง ${popupLeftVerticalPercent}%) — ปรับขนาดและขยับขึ้น–ลงเห็นสดบนทีวี"
            mainHandler.removeCallbacks(clearLeftPreviewRunnable)
            mainHandler.postDelayed(clearLeftPreviewRunnable, PREVIEW_AUTO_HIDE_MS)
        } else {
            if (verticalPercent != null) popupRightVerticalPercent = verticalPercent.coerceIn(0, 100)
            if (fontSizeSp != null) popupRightFontSizeSp = fontSizeSp.coerceIn(10, 48)
            previewPopupRightText = "SUMSUB: ตัวอย่างกล่องแชทขวา (${popupRightFontSizeSp}sp | สูง ${popupRightVerticalPercent}%) — ปรับขนาดและขยับขึ้น–ลงเห็นสดบนทีวี"
            mainHandler.removeCallbacks(clearRightPreviewRunnable)
            mainHandler.postDelayed(clearRightPreviewRunnable, PREVIEW_AUTO_HIDE_MS)
        }
        publishStateAndSyncTv()
    }

    fun previewInPlaceSample() {
        previewInPlaceBlocks = listOf(
            InPlaceOverlayBlock(
                id = "preview_left",
                leftNorm = 0.03f,
                topNorm = 0.06f,
                widthNorm = 0.30f,
                heightNorm = 0.09f,
                english = "Preview Left",
                thai = "กด L1 + R1 เพื่อเปิดโหมดโฟกัส (คำแนะนำซ้าย)",
                zone = "LEFT",
                bgColorHex = "#141720",
                textColorHex = "#FFFFFF"
            ),
            InPlaceOverlayBlock(
                id = "preview_phone_1",
                leftNorm = 0.68f,
                topNorm = 0.44f,
                widthNorm = 0.26f,
                heightNorm = 0.09f,
                english = "Preview Phone 1",
                thai = "ไบรอัน: เฮ้ย ถึงไหนแล้ว ตำรวจเริ่มมากันเยอะแล้วนะ",
                zone = "PHONE",
                bgColorHex = "#EDF3FA",
                textColorHex = "#1B2A3A"
            ),
            InPlaceOverlayBlock(
                id = "preview_phone_2",
                leftNorm = 0.68f,
                topNorm = 0.56f,
                widthNorm = 0.26f,
                heightNorm = 0.08f,
                english = "Preview Phone 2",
                thai = "เจสัน: กำลังไป รอตรงท่าเรือเลย",
                zone = "PHONE",
                bgColorHex = "#1C2434",
                textColorHex = "#FFFFFF"
            ),
            InPlaceOverlayBlock(
                id = "preview_bottom_mission",
                leftNorm = 0.31f,
                topNorm = 0.91f,
                widthNorm = 0.38f,
                heightNorm = 0.055f,
                english = "Preview Mission",
                thai = "ขับรถไปที่ท่าเรือเพื่อรับของ (ภารกิจด้านล่างสุด)",
                zone = "BOTTOM_MISSION",
                bgColorHex = "#141824",
                textColorHex = "#FFE082"
            )
        )
        mainHandler.removeCallbacks(clearInPlacePreviewRunnable)
        mainHandler.postDelayed(clearInPlacePreviewRunnable, 4500L)
        publishStateAndSyncTv()
    }

    fun resetPopupCacheAfterCropChange() {
        lastPopupLeftEnglish = ""
        lastPopupLeftThai = ""
        pendingPopupLeftCandidate = ""
        pendingPopupLeftStableTicks = 0
        lastPopupRightEnglish = ""
        lastPopupRightThai = ""
        pendingPopupRightCandidate = ""
        pendingPopupRightStableTicks = 0
        pendingAutoHudCandidates.clear()
        activeInPlaceEntries.clear()
        lastSubFingerprint = null
        lastHudFingerprint = null
        reloadSettingsFromPrefs(syncNow = true)
    }

    fun clearAllSubtitlesAndSyncTv() {
        mainHandler.removeCallbacks(autoHideSubtitleRunnable)
        mainHandler.removeCallbacks(hidePopupLeftRunnable)
        mainHandler.removeCallbacks(hidePopupRightRunnable)
        mainHandler.removeCallbacks(hideNoteRunnable)
        mainHandler.removeCallbacks(clearMainPreviewRunnable)
        mainHandler.removeCallbacks(clearLeftPreviewRunnable)
        mainHandler.removeCallbacks(clearRightPreviewRunnable)
        mainHandler.removeCallbacks(clearInPlacePreviewRunnable)

        previewMainSubText = null
        previewPopupLeftText = null
        previewPopupRightText = null
        previewInPlaceBlocks = null
        activeInPlaceEntries.clear()
        pendingAutoHudCandidates.clear()
        translatingInPlaceKeys.clear()
        lastSubFingerprint = null
        lastHudFingerprint = null
        subtitleHistory.clear()
        lastTranslatedEnglish = ""
        lastTranslatedThai = ""
        queuedLatestEnglish = ""
        lastPopupLeftEnglish = ""
        lastPopupLeftThai = ""
        isPopupLeftVisible = false
        lastPopupRightEnglish = ""
        lastPopupRightThai = ""
        isPopupRightVisible = false
        lastNoteThai = ""
        lastNoteEnglish = ""
        isNoteVisible = false

        stopAllTtsPlayback()
        tvOverlayServer?.clearOverlayState()
        publishStateAndSyncTv(skipTvPush = true)
    }

    fun stopAllTtsPlayback() {
        try { tts?.stop() } catch (_: Exception) {}
        try { popupTts?.stop() } catch (_: Exception) {}
        activeUtterances.clear()
        pendingSmartPopupSpeech = null
        stopGeminiAudioPlayback()
        stopPopupGeminiAudioPlayback()
    }

    fun hidePopupCard(side: StreamActivity.PopupSide) {
        if (side == StreamActivity.PopupSide.LEFT) {
            isPopupLeftVisible = false
            previewPopupLeftText = null
            mainHandler.removeCallbacks(hidePopupLeftRunnable)
        } else {
            isPopupRightVisible = false
            previewPopupRightText = null
            mainHandler.removeCallbacks(hidePopupRightRunnable)
        }
        publishStateAndSyncTv()
    }

    fun hideNoteCard() {
        isNoteVisible = false
        lastNoteThai = ""
        lastNoteEnglish = ""
        mainHandler.removeCallbacks(hideNoteRunnable)
        publishStateAndSyncTv()
    }

    private fun scheduleMainSubtitleAutoHide() {
        mainHandler.removeCallbacks(autoHideSubtitleRunnable)
        if (mainSubHoldSeconds > 0) {
            mainHandler.postDelayed(autoHideSubtitleRunnable, mainSubHoldSeconds * 1000L)
        }
    }

    fun publishStateAndSyncTv(skipTvPush: Boolean = false) {
        val effectiveSubs = if (previewMainSubText != null && subtitleHistory.isEmpty()) {
            listOf(StreamActivity.SubtitleHistoryItem("Preview", previewMainSubText!!))
        } else {
            subtitleHistory.toList()
        }

        val isCardsMode = isPopupZonesMode && popupDisplayMode == "CARDS"
        val isInPlaceMode = isPopupZonesMode && popupDisplayMode == "IN_PLACE"

        val effectiveLeftText = when {
            previewPopupLeftText != null -> previewPopupLeftText!!
            isCardsMode && isPopupLeftEnabled && isPopupLeftVisible && lastPopupLeftThai.isNotEmpty() -> lastPopupLeftThai
            else -> ""
        }
        val effectiveRightText = when {
            previewPopupRightText != null -> previewPopupRightText!!
            isCardsMode && isPopupRightEnabled && isPopupRightVisible && lastPopupRightThai.isNotEmpty() -> lastPopupRightThai
            else -> ""
        }
        val effectiveInPlaceBlocks = when {
            previewInPlaceBlocks != null -> previewInPlaceBlocks!!
            isInPlaceMode -> activeInPlaceEntries.map { it.block }
            else -> emptyList()
        }
        val (rightSender, rightBody) = if (effectiveRightText.isNotEmpty()) {
            parsePopupSenderAndBody(
                StreamActivity.PopupSide.RIGHT,
                if (previewPopupRightText != null) "SUMSUB: preview" else lastPopupRightEnglish,
                effectiveRightText
            )
        } else {
            "" to ""
        }

        val showNote = false

        val srv = tvOverlayServer
        val ip = TvOverlayServer.getLocalWifiIp(appContext)
        val tvName = srv?.connectedTvName

        _overlayState.value = HeadlessOverlaySnapshot(
            subtitles = effectiveSubs,
            popupLeftThai = effectiveLeftText,
            popupLeftVisible = effectiveLeftText.isNotEmpty(),
            popupRightSender = rightSender,
            popupRightBody = rightBody,
            popupRightThai = effectiveRightText,
            popupRightVisible = effectiveRightText.isNotEmpty(),
            inPlaceBlocks = effectiveInPlaceBlocks,
            noteThai = "",
            noteEnglish = "",
            noteVisible = false,
            connectedTvName = tvName,
            localIp = ip,
            isSubtitleEnabled = isSubtitleEnabled,
            isPopupZonesMode = isPopupZonesMode,
            popupDisplayMode = popupDisplayMode,
            isTtsEnabled = isTtsEnabled,
            isTvCastEnabled = isTvCastEnabled,
            isTranslatingPaused = isTranslatingPaused
        )

        if (!skipTvPush && srv != null) {
            srv.isTvCastEnabled = isTvCastEnabled
            val showSubOnTv = (isSubtitleEnabled || previewMainSubText != null) && effectiveSubs.isNotEmpty()
            val subPairs = if (showSubOnTv) {
                effectiveSubs.take(maxHistoryLines).map { Pair(it.english, it.thai) }
            } else {
                emptyList()
            }
            val holdMs = if (previewMainSubText != null) PREVIEW_AUTO_HIDE_MS
            else if (mainSubHoldSeconds <= 0) 0L else mainSubHoldSeconds * 1000L

            srv.updateOverlayState(
                subtitles = subPairs,
                maxHistoryLines = maxHistoryLines,
                fontSizeSp = currentSubFontSize,
                textColorInt = currentSubTextColor,
                bgOpacityPercent = currentSubBgOpacity,
                subBgEnabled = isSubtitleBgEnabled,
                position = currentSubPosition,
                verticalPercent = currentSubVerticalPercent,
                isSubtitleEnabled = isSubtitleEnabled || previewMainSubText != null,
                popupLeftText = effectiveLeftText.ifEmpty { null },
                popupRightText = effectiveRightText.ifEmpty { null },
                popupLeftVerticalPercent = popupLeftVerticalPercent,
                popupRightVerticalPercent = popupRightVerticalPercent,
                noteText = null,
                speakerColorMode = currentSpeakerColorMode,
                speakerCustomColorHex = String.format("#%06X", 0xFFFFFF and currentSpeakerCustomColor),
                subHoldMs = holdMs,
                popupLeftFontSizeSp = popupLeftFontSizeSp,
                popupRightFontSizeSp = popupRightFontSizeSp,
                inPlaceBlocks = effectiveInPlaceBlocks
            )
        }
    }

    /**
     * Processes a captured full video frame off-thread (never stalls GL/UI thread on Galaxy A14).
     * Takes ownership of [capturedBitmap] and recycles it when finished.
     */
    fun processCapturedFrame(capturedBitmap: Bitmap, skipPopups: Boolean = false) {
        if (isDestroyed || isTranslatingPaused || isCapturing || isScanningNote) {
            if (!capturedBitmap.isRecycled) capturedBitmap.recycle()
            return
        }
        isCapturing = true
        ocrPrepHandler.post {
            processCapturedFrameWorker(capturedBitmap, skipPopups)
        }
    }

    private fun computeRegionLumaFingerprint(bmp: Bitmap, rx: Int, ry: Int, rw: Int, rh: Int): IntArray {
        val cols = 8
        val rows = 4
        val out = IntArray(cols * rows)
        val safeW = rw.coerceAtLeast(1)
        val safeH = rh.coerceAtLeast(1)
        val maxX = (bmp.width - 1).coerceAtLeast(0)
        val maxY = (bmp.height - 1).coerceAtLeast(0)
        var idx = 0
        for (r in 0 until rows) {
            val py = (ry + ((r + 0.5f) / rows * safeH).toInt()).coerceIn(0, maxY)
            for (c in 0 until cols) {
                val px = (rx + ((c + 0.5f) / cols * safeW).toInt()).coerceIn(0, maxX)
                val pixel = bmp.getPixel(px, py)
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                out[idx++] = (red * 30 + green * 59 + blue * 11) / 100
            }
        }
        return out
    }

    private fun meanLumaDiff(a: IntArray?, b: IntArray): Float {
        if (a == null || a.size != b.size) return 255f
        var sum = 0
        for (i in a.indices) {
            sum += kotlin.math.abs(a[i] - b[i])
        }
        return sum.toFloat() / a.size
    }

    private fun processCapturedFrameWorker(capturedBitmap: Bitmap, skipPopups: Boolean) {
        if (isDestroyed || isTranslatingPaused || capturedBitmap.isRecycled) {
            if (!capturedBitmap.isRecycled) capturedBitmap.recycle()
            isCapturing = false
            return
        }

        val now = System.currentTimeMillis()
        val isAutoHudInPlace = isPopupZonesMode && popupDisplayMode == "IN_PLACE"
        val isManualPopupCards = isPopupZonesMode && popupDisplayMode == "CARDS"
        val isPopupSettling = pendingPopupLeftCandidate.isNotEmpty() ||
            pendingPopupRightCandidate.isNotEmpty() ||
            pendingAutoHudCandidates.isNotEmpty()
        val shouldScanPopupsThisTick = !skipPopups && isPopupZonesMode &&
            (isPopupSettling || (++captureFrameCounter % 2 == 0))

        var leftPopupBmp: Bitmap? = null
        var rightPopupBmp: Bitmap? = null
        var autoHudBmp: Bitmap? = null
        try {
            val w = capturedBitmap.width
            val h = capturedBitmap.height

            val cropLeftNorm = cropPrefs.getFloat("crop_left", 0.18f).coerceIn(0f, 0.85f)
            val cropTopNorm = cropPrefs.getFloat("crop_top", 0.72f).coerceIn(0f, 0.90f)
            val cropWidthNorm = cropPrefs.getFloat("crop_width", 0.64f).coerceIn(0.10f, 1f - cropLeftNorm)
            val cropHeightNorm = cropPrefs.getFloat("crop_height", 0.22f).coerceIn(0.06f, 1f - cropTopNorm)

            val cropX = (w * cropLeftNorm).toInt().coerceIn(0, (w - 1).coerceAtLeast(0))
            val cropY = (h * cropTopNorm).toInt().coerceIn(0, (h - 1).coerceAtLeast(0))
            val cropW = (w * cropWidthNorm).toInt().coerceIn(40, (w - cropX).coerceAtLeast(1))
            val cropH = (h * cropHeightNorm).toInt().coerceIn(30, (h - cropY).coerceAtLeast(1))

            // Fast Pixel-Diff Skip for main subtitle region (massive CPU savings on Galaxy A14)
            val subFp = computeRegionLumaFingerprint(capturedBitmap, cropX, cropY, cropW, cropH)
            val skipSubOcr = meanLumaDiff(lastSubFingerprint, subFp) < 3.2f && (now - lastSubOcrMs) < 3000L
            val subBitmap = if (!skipSubOcr) {
                lastSubFingerprint = subFp
                lastSubOcrMs = now
                Bitmap.createBitmap(capturedBitmap, cropX, cropY, cropW, cropH)
            } else {
                null
            }

            if (shouldScanPopupsThisTick) {
                if (isAutoHudInPlace && !isScanningAutoHud) {
                    // Check coarse full-frame pixel-diff (includes bottom-center mission objective & held phone)
                    val hudFp = computeRegionLumaFingerprint(capturedBitmap, 0, 0, w, h)
                    val hudStatic = meanLumaDiff(lastHudFingerprint, hudFp) < 2.8f &&
                        pendingAutoHudCandidates.isEmpty() &&
                        (now - lastHudOcrMs) < 2200L
                    if (!hudStatic) {
                        lastHudFingerprint = hudFp
                        lastHudOcrMs = now
                        isScanningAutoHud = true
                        // Cap Auto-HUD OCR bitmap to max 1280x720 for blazing fast single-pass ML Kit even on A14
                        autoHudBmp = if (w > 1280) {
                            val targetW = 1280
                            val targetH = (h * 1280f / w).toInt().coerceAtLeast(1)
                            Bitmap.createScaledBitmap(capturedBitmap, targetW, targetH, true)
                        } else {
                            capturedBitmap.copy(Bitmap.Config.ARGB_8888, false)
                        }
                    } else {
                        // Still refresh stale active overlays expiration check on static frames
                        mainHandler.post { pruneExpiredInPlaceOverlays(now) }
                    }
                } else if (isManualPopupCards) {
                    if (isPopupLeftEnabled && !isScanningPopupLeft) {
                        isScanningPopupLeft = true
                        leftPopupBmp = cropPopupZoneBitmap(capturedBitmap, StreamActivity.PopupSide.LEFT)
                        if (leftPopupBmp == null) isScanningPopupLeft = false
                    }
                    if (isPopupRightEnabled && !isScanningPopupRight) {
                        isScanningPopupRight = true
                        rightPopupBmp = cropPopupZoneBitmap(capturedBitmap, StreamActivity.PopupSide.RIGHT)
                        if (rightPopupBmp == null) isScanningPopupRight = false
                    }
                }
            }

            if (!capturedBitmap.isRecycled) capturedBitmap.recycle()

            autoHudBmp?.let {
                processAutoHudInPlaceFrame(
                    frameBmp = it,
                    subCropLeft = cropLeftNorm,
                    subCropTop = cropTopNorm,
                    subCropRight = (cropLeftNorm + cropWidthNorm).coerceAtMost(1f)
                )
            }
            leftPopupBmp?.let { processPopupZoneBitmap(StreamActivity.PopupSide.LEFT, it) }
            rightPopupBmp?.let { processPopupZoneBitmap(StreamActivity.PopupSide.RIGHT, it) }

            if (subBitmap == null) {
                isCapturing = false
                return
            }

            val ocrBitmap = if (cropW < 640) {
                val scaled = Bitmap.createScaledBitmap(subBitmap, (cropW * 1.5f).toInt(), (cropH * 1.5f).toInt(), true)
                subBitmap.recycle()
                scaled
            } else {
                subBitmap
            }

            val image = InputImage.fromBitmap(ocrBitmap, 0)
            textRecognizer.process(image)
                .addOnSuccessListener { visionText ->
                    if (isDestroyed || isTranslatingPaused) return@addOnSuccessListener
                    val rawText = visionText.text.trim().replace("\n", " ")
                    val fixedText = fixOcrText(rawText)
                    val text = fixedText.replace(Regex("\\s+"), " ").trim()
                    if (text.isNotEmpty() && isDialogueSubtitle(text)) {
                        val isDupPending = isTranslating && isSimilarText(text, pendingOcrEnglish)
                        val isDupQueued = queuedLatestEnglish.isNotEmpty() && isSimilarText(text, queuedLatestEnglish)
                        val isDupLast = isSimilarText(text, lastTranslatedEnglish)
                        val isDupRecent = subtitleHistory.take(2).any { isSimilarText(text, it.english) }

                        if (!isDupPending && !isDupQueued && !isDupLast && !isDupRecent) {
                            if (isTranslating) {
                                queuedLatestEnglish = text
                            } else {
                                startSubtitleTranslation(text)
                            }
                        }
                    }
                }
                .addOnFailureListener { e ->
                    Log.w(TAG, "OCR recognition error: ${e.message}")
                }
                .addOnCompleteListener {
                    if (!ocrBitmap.isRecycled) ocrBitmap.recycle()
                    isCapturing = false
                }
        } catch (e: Exception) {
            Log.w(TAG, "processCapturedFrame error: ${e.message}")
            if (!capturedBitmap.isRecycled) capturedBitmap.recycle()
            autoHudBmp?.let { if (!it.isRecycled) it.recycle(); isScanningAutoHud = false }
            leftPopupBmp?.let { if (!it.isRecycled) it.recycle(); isScanningPopupLeft = false }
            rightPopupBmp?.let { if (!it.isRecycled) it.recycle(); isScanningPopupRight = false }
            isCapturing = false
        }
    }

    // ==================== AUTO-HUD IN-PLACE OVERLAY + ANTI-3D SIGN FILTER ====================

    private fun sampleBlockOverlayColors(bmp: Bitmap, l: Int, t: Int, r: Int, b: Int, zone: String): Pair<String, String> {
        return try {
            val maxX = (bmp.width - 1).coerceAtLeast(0)
            val maxY = (bmp.height - 1).coerceAtLeast(0)
            val pts = listOf(
                (l - 4).coerceIn(0, maxX) to (t + (b - t) / 2).coerceIn(0, maxY),
                (r + 4).coerceIn(0, maxX) to (t + (b - t) / 2).coerceIn(0, maxY),
                (l + (r - l) / 2).coerceIn(0, maxX) to (t - 4).coerceIn(0, maxY),
                (l + (r - l) / 2).coerceIn(0, maxX) to (b + 4).coerceIn(0, maxY)
            )
            var sumLuma = 0
            for ((px, py) in pts) {
                val c = bmp.getPixel(px, py)
                val luma = (((c shr 16) and 0xFF) * 30 + ((c shr 8) and 0xFF) * 59 + (c and 0xFF) * 11) / 100
                sumLuma += luma
            }
            val avgLuma = sumLuma / pts.size
            when {
                zone == "BOTTOM_MISSION" -> "#12151E" to "#FFE082" // GTA bottom-center mission objective -> charcoal + warm gold
                avgLuma >= 152 -> "#F0F5FC" to "#1B2A3A"           // Light phone chat / light card -> soft white cover + dark text
                else -> "#12151E" to "#FFFFFF"                     // Dark tutorial / dark phone UI -> deep charcoal + crisp white
            }
        } catch (_: Exception) {
            if (zone == "BOTTOM_MISSION") "#12151E" to "#FFE082" else "#12151E" to "#FFFFFF"
        }
    }

    private fun isBlockHorizontalHud(
        block: com.google.mlkit.vision.text.Text.TextBlock,
        frameH: Int,
        maxAngleDeg: Double = 8.5
    ): Boolean {
        val lines = block.lines
        if (lines.isEmpty()) return false
        var tiltedCount = 0
        for (line in lines) {
            val cp = line.cornerPoints
            if (cp != null && cp.size >= 2) {
                val dx = (cp[1].x - cp[0].x).toDouble()
                val dy = (cp[1].y - cp[0].y).toDouble()
                if (kotlin.math.abs(dx) > 8.0) {
                    val angleDeg = kotlin.math.abs(Math.toDegrees(kotlin.math.atan2(dy, dx)))
                    if (angleDeg > maxAngleDeg) tiltedCount++
                }
            }
            val lb = line.boundingBox ?: continue
            val lhNorm = lb.height().toFloat() / frameH.coerceAtLeast(1)
            if (lhNorm < 0.010f || lhNorm > 0.088f) return false
        }
        return tiltedCount * 2 <= lines.size
    }

    private fun isValidPhoneHudText(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 4) return false
        // Skip phone status bar / clock / battery / network indicators
        if (Regex("^\\d{1,2}:\\d{2}(?:\\s*(?:AM|PM))?$", RegexOption.IGNORE_CASE).matches(trimmed)) return false
        if (Regex("^(?:5G|4G|LTE|WIFI|SAT|MON|TUE|WED|THU|FRI|SAT|SUN|\\d{1,3}%)$", RegexOption.IGNORE_CASE).matches(trimmed)) return false
        val letterCount = trimmed.count { it.isLetter() }
        if (letterCount < 4) return false
        val nonSpace = trimmed.count { !it.isWhitespace() }.coerceAtLeast(1)
        if (letterCount.toFloat() / nonSpace < 0.45f) return false
        val words = trimmed.split(Regex("\\s+")).filter { w -> w.any { it.isLetter() } }
        return words.size >= 2 || letterCount >= 7
    }

    private fun processAutoHudInPlaceFrame(
        frameBmp: Bitmap,
        subCropLeft: Float,
        subCropTop: Float,
        subCropRight: Float
    ) {
        val fw = frameBmp.width
        val fh = frameBmp.height
        val image = InputImage.fromBitmap(frameBmp, 0)
        textRecognizer.process(image)
            .addOnSuccessListener { visionText ->
                if (!isPopupZonesMode || popupDisplayMode != "IN_PLACE" || isDestroyed || isTranslatingPaused) {
                    return@addOnSuccessListener
                }
                val now = System.currentTimeMillis()

                data class RawHudPiece(
                    val zone: String,
                    val left: Int,
                    val top: Int,
                    val right: Int,
                    val bottom: Int,
                    val text: String
                )

                val rawPieces = mutableListOf<RawHudPiece>()
                val subCropBottom = (subCropTop + cropPrefs.getFloat("crop_height", 0.22f)).coerceIn(0.75f, 0.96f)

                for (block in visionText.textBlocks) {
                    val bb = block.boundingBox ?: continue
                    val l = bb.left.toFloat() / fw
                    val t = bb.top.toFloat() / fh
                    val r = bb.right.toFloat() / fw
                    val b = bb.bottom.toFloat() / fh
                    val cx = (l + r) * 0.5f
                    val cy = (t + b) * 0.5f
                    val bw = r - l
                    val bh = b - t

                    if (b >= 0.995f || t <= 0.005f) continue

                    // Reject overly narrow vertical strips (typically 3D signs / street poles)
                    if (block.lines.size == 1 && bh > bw * 1.25f) continue

                    // Classify into GTA 6 / Console HUD Anchor Zones:
                    // 1. BOTTOM_MISSION: Very bottom-center objective line (y: 84%..99.5%, centered)
                    // 2. LEFT: Top-left tutorial / help box (x: 0%..50%, y: 1.5%..68%)
                    // 3. PHONE: Held-up smartphone / right-side messages & social feed (x: 44%..99%, y: 6%..98.5%)
                    // Center 3D viewport (x: 38%..44% or center y: 10%..72%) & main subtitle box are excluded!
                    val isInsideMainSubRect = cy in (subCropTop - 0.02f)..(subCropBottom - 0.03f) &&
                        cx in (subCropLeft - 0.04f)..(subCropRight + 0.04f)

                    val zone = when {
                        isAutoHudMissionEnabled && cy >= 0.84f && cx in 0.14f..0.86f && bw >= 0.07f -> "BOTTOM_MISSION"
                        isInsideMainSubRect -> null
                        isPopupLeftEnabled && l < 0.38f && r <= 0.50f && t >= 0.015f && b <= 0.68f -> "LEFT"
                        isPopupRightEnabled && r > 0.58f && l >= 0.44f && t >= 0.06f && b <= 0.985f -> "PHONE"
                        else -> null
                    } ?: continue

                    // Anti-3D Perspective / Tilt check (allow up to 16° for character-held tilted smartphone!)
                    val maxAngle = if (zone == "PHONE") 16.0 else 8.5
                    if (!isBlockHorizontalHud(block, fh, maxAngleDeg = maxAngle)) continue

                    val cleaned = fixOcrText(
                        block.text.replace("\n", " ").replace(Regex("\\s+"), " ").trim()
                    )
                    if (cleaned.length < 4) continue
                    rawPieces.add(RawHudPiece(zone, bb.left, bb.top, bb.right, bb.bottom, cleaned))
                }

                // Merge vertically adjacent lines belonging to the SAME card
                // Keep tighter vertical gap inside PHONE so multiple chat bubbles stay separate!
                val merged = mutableListOf<RawHudPiece>()
                val sorted = rawPieces.sortedWith(compareBy<RawHudPiece> { it.zone }.thenBy { it.top }.thenBy { it.left })
                for (p in sorted) {
                    val maxGap = if (p.zone == "PHONE") 0.018f else 0.040f
                    val idx = merged.indexOfLast { existing ->
                        if (existing.zone != p.zone) return@indexOfLast false
                        val vGap = (p.top - existing.bottom).toFloat() / fh
                        val overlapX = (minOf(existing.right, p.right) - maxOf(existing.left, p.left)).toFloat()
                        val minW = minOf(existing.right - existing.left, p.right - p.left).coerceAtLeast(1).toFloat()
                        vGap in -0.015f..maxGap && (overlapX / minW) >= 0.35f
                    }
                    if (idx >= 0) {
                        val ex = merged[idx]
                        merged[idx] = RawHudPiece(
                            zone = ex.zone,
                            left = minOf(ex.left, p.left),
                            top = minOf(ex.top, p.top),
                            right = maxOf(ex.right, p.right),
                            bottom = maxOf(ex.bottom, p.bottom),
                            text = "${ex.text} ${p.text}".replace(Regex("\\s+"), " ").trim()
                        )
                    } else {
                        merged.add(p)
                    }
                }

                // Filter out noise / HUD counters / duplicates of main dialogue subtitles
                val detected = merged.mapNotNull { m ->
                    val txt = if (m.zone == "LEFT" || m.zone == "BOTTOM_MISSION") normalizeLeftPopupButtons(m.text) else m.text
                    val valid = if (m.zone == "PHONE") isValidPhoneHudText(txt) else isValidPopupText(txt)
                    if (!valid) return@mapNotNull null

                    // Never duplicate a dialogue line already translated by the Main Subtitle box!
                    if (lastTranslatedEnglish.isNotEmpty() && isSimilarText(txt, lastTranslatedEnglish)) return@mapNotNull null
                    if (subtitleHistory.take(2).any { isSimilarText(txt, it.english) }) return@mapNotNull null
                    // For BOTTOM_MISSION, skip dialogue lines that start with "SpeakerName: ..." (those belong to Main Subtitle)
                    if (m.zone == "BOTTOM_MISSION" && Regex("^[A-Za-z][A-Za-z0-9' .]{1,18}:\\s+").containsMatchIn(txt)) {
                        return@mapNotNull null
                    }

                    val (bgHex, fgHex) = sampleBlockOverlayColors(frameBmp, m.left, m.top, m.right, m.bottom, m.zone)
                    AutoHudCandidate(
                        zone = m.zone,
                        leftNorm = (m.left.toFloat() / fw).coerceIn(0.01f, 0.94f),
                        topNorm = (m.top.toFloat() / fh).coerceIn(0.01f, 0.96f),
                        widthNorm = ((m.right - m.left).toFloat() / fw).coerceIn(0.08f, 0.68f),
                        heightNorm = ((m.bottom - m.top).toFloat() / fh).coerceIn(0.03f, 0.45f),
                        text = txt,
                        bgColorHex = bgHex,
                        textColorHex = fgHex,
                        stableTicks = 1,
                        firstSeenMs = now,
                        lastSeenMs = now
                    )
                }.take(7)

                mainHandler.post {
                    reconcileAutoHudCandidates(detected, now)
                }
            }
            .addOnCompleteListener {
                if (!frameBmp.isRecycled) frameBmp.recycle()
                isScanningAutoHud = false
            }
    }

    private fun reconcileAutoHudCandidates(detected: List<AutoHudCandidate>, now: Long) {
        if (isDestroyed || isTranslatingPaused || !isPopupZonesMode || popupDisplayMode != "IN_PLACE") return

        var stateDirty = false
        val matchedActiveIndices = mutableSetOf<Int>()
        val nextPending = mutableListOf<AutoHudCandidate>()

        for (cand in detected) {
            val candCx = cand.leftNorm + cand.widthNorm * 0.5f
            val candCy = cand.topNorm + cand.heightNorm * 0.5f

            // 1. Check if this matches an already-visible active in-place overlay at the same anchor
            val activeIdx = activeInPlaceEntries.indexOfFirst { entry ->
                val blk = entry.block
                val blkCx = blk.leftNorm + blk.widthNorm * 0.5f
                val blkCy = blk.topNorm + blk.heightNorm * 0.5f
                blk.zone == cand.zone &&
                    kotlin.math.abs(blkCx - candCx) <= 0.045f &&
                    kotlin.math.abs(blkCy - candCy) <= 0.045f &&
                    isNearlyIdenticalPopupText(blk.english, cand.text)
            }
            if (activeIdx >= 0) {
                matchedActiveIndices.add(activeIdx)
                activeInPlaceEntries[activeIdx].lastSeenMs = now
                continue
            }

            // 2. Anti-3D Sign 2-Frame Stability Check:
            // Must remain at the exact same screen coordinates (±3%) across 2 consecutive scans!
            val prevPending = pendingAutoHudCandidates.firstOrNull { prev ->
                val pCx = prev.leftNorm + prev.widthNorm * 0.5f
                val pCy = prev.topNorm + prev.heightNorm * 0.5f
                prev.zone == cand.zone &&
                    kotlin.math.abs(pCx - candCx) <= 0.03f &&
                    kotlin.math.abs(pCy - candCy) <= 0.03f &&
                    kotlin.math.abs(prev.widthNorm - cand.widthNorm) <= 0.06f &&
                    isNearlyIdenticalPopupText(prev.text, cand.text)
            }

            if (prevPending != null) {
                val ticks = prevPending.stableTicks + 1
                val bestText = if (cand.text.length >= prevPending.text.length) cand.text else prevPending.text
                val updated = cand.copy(
                    text = bestText,
                    stableTicks = ticks,
                    firstSeenMs = prevPending.firstSeenMs,
                    lastSeenMs = now
                )
                val requiredTicks = if (isFilterPopupHudEnabled) 2 else 1
                if (ticks >= requiredTicks) {
                    if (!hasDanglingMidWordTypingTail(bestText) || (now - updated.firstSeenMs) >= 1400L) {
                        val key = "${updated.zone}:${bestText.lowercase().take(48)}"
                        if (translatingInPlaceKeys.add(key)) {
                            translateAndShowInPlaceBlock(updated, key)
                        }
                    } else {
                        nextPending.add(updated)
                    }
                } else {
                    nextPending.add(updated)
                }
            } else {
                nextPending.add(cand)
            }
        }

        // Replace pending list with fresh candidates (prevents stale moving 3D signs from sticking around)
        pendingAutoHudCandidates.clear()
        pendingAutoHudCandidates.addAll(nextPending)

        // Expire active blocks that disappeared from the screen
        if (pruneExpiredInPlaceOverlays(now)) {
            stateDirty = true
        }
        if (stateDirty) {
            publishStateAndSyncTv()
        }
    }

    private fun pruneExpiredInPlaceOverlays(now: Long): Boolean {
        val before = activeInPlaceEntries.size
        activeInPlaceEntries.removeAll { entry ->
            val unseenForMs = now - entry.lastSeenMs
            val ageMs = now - entry.createdMs
            unseenForMs >= 2200L || ageMs >= (popupHoldDurationMs + 8000L)
        }
        val changed = activeInPlaceEntries.size != before
        if (changed) publishStateAndSyncTv()
        return changed
    }

    private fun translateAndShowInPlaceBlock(cand: AutoHudCandidate, dedupKey: String) {
        engineScope.launch {
            try {
                val thai = if (cand.zone == "LEFT" || cand.zone == "BOTTOM_MISSION") {
                    val (protectedEn, btnTokens) = protectPsButtonsForTranslation(cand.text)
                    val rawThai = translateToThai(protectedEn, isPopup = true).trim()
                    restorePsButtonsAfterTranslation(rawThai, btnTokens)
                } else {
                    translateToThai(cand.text, isPopup = true).trim()
                }
                if (thai.isEmpty() || isDestroyed || isTranslatingPaused || !isPopupZonesMode || popupDisplayMode != "IN_PLACE") {
                    return@launch
                }

                previewInPlaceBlocks = null
                mainHandler.removeCallbacks(clearInPlacePreviewRunnable)

                val now = System.currentTimeMillis()
                val newBlock = InPlaceOverlayBlock(
                    id = "${cand.zone}_${(cand.leftNorm * 100).toInt()}_${(cand.topNorm * 100).toInt()}",
                    leftNorm = cand.leftNorm,
                    topNorm = cand.topNorm,
                    widthNorm = cand.widthNorm,
                    heightNorm = cand.heightNorm,
                    english = cand.text,
                    thai = thai,
                    zone = cand.zone,
                    bgColorHex = cand.bgColorHex,
                    textColorHex = cand.textColorHex
                )

                // Replace overlapping block in the same zone (tighter vertical window for PHONE so multi-chat bubbles stay separate!)
                val newCx = newBlock.leftNorm + newBlock.widthNorm * 0.5f
                val newCy = newBlock.topNorm + newBlock.heightNorm * 0.5f
                val yThresh = if (newBlock.zone == "PHONE") 0.055f else 0.11f
                activeInPlaceEntries.removeAll { existing ->
                    val b = existing.block
                    val exCx = b.leftNorm + b.widthNorm * 0.5f
                    val exCy = b.topNorm + b.heightNorm * 0.5f
                    (b.zone == newBlock.zone &&
                        kotlin.math.abs(exCx - newCx) <= 0.14f &&
                        kotlin.math.abs(exCy - newCy) <= yThresh) ||
                        isSimilarThai(b.thai, newBlock.thai)
                }
                activeInPlaceEntries.add(ActiveInPlaceEntry(newBlock, lastSeenMs = now, createdMs = now))
                while (activeInPlaceEntries.size > 6) {
                    activeInPlaceEntries.removeAt(0)
                }
                publishStateAndSyncTv()

                if (isPopupTtsEnabled) {
                    val side = if (cand.zone == "PHONE" || cand.zone == "RIGHT") StreamActivity.PopupSide.RIGHT else StreamActivity.PopupSide.LEFT
                    speakPopupTranslation(side, cand.text, thai)
                }
            } finally {
                translatingInPlaceKeys.remove(dedupKey)
            }
        }
    }

    fun scanOneShotNote(capturedBitmap: Bitmap, onResult: (String?) -> Unit = {}) {
        if (isDestroyed || isScanningNote) {
            if (!capturedBitmap.isRecycled) capturedBitmap.recycle()
            onResult(null)
            return
        }
        isScanningNote = true
        try {
            val w = capturedBitmap.width
            val h = capturedBitmap.height
            val leftNorm = cropPrefs.getFloat("note_crop_left", 0.20f).coerceIn(0f, 0.90f)
            val topNorm = cropPrefs.getFloat("note_crop_top", 0.15f).coerceIn(0f, 0.90f)
            val widthNorm = cropPrefs.getFloat("note_crop_width", 0.60f).coerceIn(0.08f, 1f - leftNorm)
            val heightNorm = cropPrefs.getFloat("note_crop_height", 0.65f).coerceIn(0.06f, 1f - topNorm)

            val cropX = (w * leftNorm).toInt().coerceIn(0, (w - 1).coerceAtLeast(0))
            val cropY = (h * topNorm).toInt().coerceIn(0, (h - 1).coerceAtLeast(0))
            val cropW = (w * widthNorm).toInt().coerceIn(40, (w - cropX).coerceAtLeast(1))
            val cropH = (h * heightNorm).toInt().coerceIn(30, (h - cropY).coerceAtLeast(1))

            val noteBmp = Bitmap.createBitmap(capturedBitmap, cropX, cropY, cropW, cropH)
            if (!capturedBitmap.isRecycled) capturedBitmap.recycle()

            val image = InputImage.fromBitmap(noteBmp, 0)
            textRecognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val raw = visionText.text.trim()
                    if (raw.isBlank()) {
                        isScanningNote = false
                        onResult(null)
                        return@addOnSuccessListener
                    }
                    engineScope.launch {
                        try {
                            val thai = translateToThai(raw, isPopup = true).trim()
                            lastNoteEnglish = raw
                            lastNoteThai = thai
                            isNoteVisible = thai.isNotEmpty()
                            mainHandler.removeCallbacks(hideNoteRunnable)
                            mainHandler.postDelayed(hideNoteRunnable, 12000L)
                            publishStateAndSyncTv()
                            onResult(thai)
                        } finally {
                            isScanningNote = false
                        }
                    }
                }
                .addOnFailureListener {
                    isScanningNote = false
                    onResult(null)
                }
                .addOnCompleteListener {
                    if (!noteBmp.isRecycled) noteBmp.recycle()
                }
        } catch (_: Exception) {
            if (!capturedBitmap.isRecycled) capturedBitmap.recycle()
            isScanningNote = false
            onResult(null)
        }
    }

    private fun startSubtitleTranslation(text: String) {
        isTranslating = true
        pendingOcrEnglish = text

        engineScope.launch {
            try {
                val englishForTranslate = if (isSkipSpeakerNameInTts) stripSpeakerPrefix(text) else text
                val rawThai = translateToThai(englishForTranslate, isPopup = false)
                val thai = if (isSkipSpeakerNameInTts) stripSpeakerPrefix(rawThai) else rawThai

                if (thai.isNotEmpty() && !isDestroyed && !isTranslatingPaused) {
                    val isDupThai = isSimilarThai(thai, lastTranslatedThai) ||
                        subtitleHistory.take(2).any { isSimilarThai(thai, it.thai) }
                    if (isDupThai) {
                        lastTranslatedEnglish = text
                        return@launch
                    }
                    previewMainSubText = null
                    mainHandler.removeCallbacks(clearMainPreviewRunnable)
                    if (thai != englishForTranslate) {
                        lastTranslatedEnglish = text
                    }
                    lastTranslatedThai = thai
                    subtitleHistory.add(0, StreamActivity.SubtitleHistoryItem(englishForTranslate, thai))
                    while (subtitleHistory.size > 3) {
                        subtitleHistory.removeAt(subtitleHistory.size - 1)
                    }
                    publishStateAndSyncTv()
                    scheduleMainSubtitleAutoHide()
                    if (isTtsEnabled && thai != englishForTranslate) {
                        speakTranslation(text, thai)
                    }
                }
            } finally {
                isTranslating = false
                val next = queuedLatestEnglish
                if (next.isNotEmpty() && !isDestroyed && !isTranslatingPaused) {
                    queuedLatestEnglish = ""
                    if (!isSimilarText(next, lastTranslatedEnglish)) {
                        startSubtitleTranslation(next)
                    }
                }
            }
        }
    }

    // --- Popup Zone Cropping, OCR & Settling ---
    private fun cropPopupZoneBitmap(fullBitmap: Bitmap, side: StreamActivity.PopupSide): Bitmap? {
        return try {
            // Must match StreamActivity.getCropPrefix() & getCropDefaults() EXACTLY!
            val prefix = if (side == StreamActivity.PopupSide.LEFT) "popup_left_" else "popup_right_"
            val defs = if (side == StreamActivity.PopupSide.LEFT) {
                floatArrayOf(0.02f, 0.04f, 0.34f, 0.44f)
            } else {
                floatArrayOf(0.60f, 0.50f, 0.38f, 0.44f)
            }
            val w = fullBitmap.width
            val h = fullBitmap.height
            val leftNorm = cropPrefs.getFloat("${prefix}left", defs[0]).coerceIn(0f, 0.90f)
            val topNorm = cropPrefs.getFloat("${prefix}top", defs[1]).coerceIn(0f, 0.90f)
            val widthNorm = cropPrefs.getFloat("${prefix}width", defs[2]).coerceIn(0.08f, 1f - leftNorm)
            val heightNorm = cropPrefs.getFloat("${prefix}height", defs[3]).coerceIn(0.06f, 1f - topNorm)

            val cropX = (w * leftNorm).toInt().coerceIn(0, (w - 1).coerceAtLeast(0))
            val cropY = (h * topNorm).toInt().coerceIn(0, (h - 1).coerceAtLeast(0))
            val cropW = (w * widthNorm).toInt().coerceIn(40, (w - cropX).coerceAtLeast(1))
            val cropH = (h * heightNorm).toInt().coerceIn(30, (h - cropY).coerceAtLeast(1))

            // Avoid redundant 1.5x pre-upscaling (preparePopupBitmapForOcr scales cleanly once)
            Bitmap.createBitmap(fullBitmap, cropX, cropY, cropW, cropH)
        } catch (_: Exception) {
            null
        }
    }

    private fun preparePopupBitmapForOcr(src: Bitmap): Bitmap {
        val scale = if (src.width < 600) 2 else 1
        val scaledW = (src.width * scale).coerceAtLeast(1)
        val scaledH = (src.height * scale).coerceAtLeast(1)
        val pad = 24
        val out = Bitmap.createBitmap(scaledW + pad * 2, scaledH + pad * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.rgb(24, 26, 32))
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, null, Rect(pad, pad, pad + scaledW, pad + scaledH), paint)
        return out
    }

    private fun processPopupZoneBitmap(side: StreamActivity.PopupSide, ocrBitmap: Bitmap) {
        val enhanced = try { preparePopupBitmapForOcr(ocrBitmap) } catch (_: Exception) { ocrBitmap }
        val cropW = enhanced.width
        val image = InputImage.fromBitmap(enhanced, 0)
        textRecognizer.process(image)
            .addOnSuccessListener { visionText ->
                if (!isPopupZonesMode || isDestroyed || isTranslatingPaused) return@addOnSuccessListener
                val text = extractStructuredPopupText(visionText, side, cropW)
                if (text.isEmpty() || !isValidPopupText(text)) {
                    if (side == StreamActivity.PopupSide.LEFT) {
                        pendingPopupLeftCandidate = ""
                        pendingPopupLeftStableTicks = 0
                    } else {
                        pendingPopupRightCandidate = ""
                        pendingPopupRightStableTicks = 0
                    }
                    return@addOnSuccessListener
                }
                if (lastTranslatedEnglish.isNotEmpty() && isSimilarText(text, lastTranslatedEnglish)) return@addOnSuccessListener

                val now = System.currentTimeMillis()
                if (side == StreamActivity.PopupSide.LEFT) {
                    if (isPopupLeftVisible && isNearlyIdenticalPopupText(text, lastPopupLeftEnglish)) {
                        mainHandler.removeCallbacks(hidePopupLeftRunnable)
                        mainHandler.postDelayed(hidePopupLeftRunnable, popupHoldDurationMs)
                        pendingPopupLeftCandidate = text
                        pendingPopupLeftStableTicks = 2
                        return@addOnSuccessListener
                    }
                    if (pendingPopupLeftCandidate.isEmpty() ||
                        text.length > pendingPopupLeftCandidate.length + 1 ||
                        !isNearlyIdenticalPopupText(text, pendingPopupLeftCandidate)
                    ) {
                        pendingPopupLeftCandidate = text
                        pendingPopupLeftStableTicks = 1
                        pendingPopupLeftFirstSeenMs = now
                        return@addOnSuccessListener
                    }
                    pendingPopupLeftStableTicks++
                    if (text.length > pendingPopupLeftCandidate.length) pendingPopupLeftCandidate = text
                    val settled = pendingPopupLeftCandidate
                    if (hasDanglingMidWordTypingTail(settled) && (now - pendingPopupLeftFirstSeenMs) < 1600L) return@addOnSuccessListener
                    if (pendingPopupLeftStableTicks >= 2 && !isNearlyIdenticalPopupText(settled, lastPopupLeftEnglish)) {
                        if (isTranslatingPopupLeft) queuedPopupLeftEnglish = settled
                        else translateAndShowPopup(StreamActivity.PopupSide.LEFT, settled)
                    }
                } else {
                    if (isPopupRightVisible && isNearlyIdenticalPopupText(text, lastPopupRightEnglish)) {
                        mainHandler.removeCallbacks(hidePopupRightRunnable)
                        mainHandler.postDelayed(hidePopupRightRunnable, popupHoldDurationMs)
                        pendingPopupRightCandidate = text
                        pendingPopupRightStableTicks = 2
                        return@addOnSuccessListener
                    }
                    if (pendingPopupRightCandidate.isEmpty() ||
                        text.length > pendingPopupRightCandidate.length + 1 ||
                        !isNearlyIdenticalPopupText(text, pendingPopupRightCandidate)
                    ) {
                        pendingPopupRightCandidate = text
                        pendingPopupRightStableTicks = 1
                        pendingPopupRightFirstSeenMs = now
                        return@addOnSuccessListener
                    }
                    pendingPopupRightStableTicks++
                    if (text.length > pendingPopupRightCandidate.length) pendingPopupRightCandidate = text
                    val settled = pendingPopupRightCandidate
                    if (hasDanglingMidWordTypingTail(settled) && (now - pendingPopupRightFirstSeenMs) < 1600L) return@addOnSuccessListener
                    if (pendingPopupRightStableTicks >= 2 && !isNearlyIdenticalPopupText(settled, lastPopupRightEnglish)) {
                        if (isTranslatingPopupRight) queuedPopupRightEnglish = settled
                        else translateAndShowPopup(StreamActivity.PopupSide.RIGHT, settled)
                    }
                }
            }
            .addOnCompleteListener {
                if (enhanced !== ocrBitmap && !enhanced.isRecycled) enhanced.recycle()
                if (!ocrBitmap.isRecycled) ocrBitmap.recycle()
                if (side == StreamActivity.PopupSide.LEFT) isScanningPopupLeft = false else isScanningPopupRight = false
            }
    }

    private fun translateAndShowPopup(side: StreamActivity.PopupSide, englishText: String) {
        if (side == StreamActivity.PopupSide.LEFT) isTranslatingPopupLeft = true else isTranslatingPopupRight = true
        engineScope.launch {
            try {
                val thai = if (side == StreamActivity.PopupSide.LEFT) {
                    val normalized = normalizeLeftPopupButtons(englishText)
                    val (protectedEn, btnTokens) = protectPsButtonsForTranslation(normalized)
                    val rawThai = translateToThai(protectedEn, isPopup = true).trim()
                    restorePsButtonsAfterTranslation(rawThai, btnTokens)
                } else {
                    translateToThai(englishText, isPopup = true).trim()
                }
                if (thai.isEmpty() || !isPopupZonesMode || isDestroyed || isTranslatingPaused) return@launch

                if (side == StreamActivity.PopupSide.LEFT) {
                    val isUpgrade = englishText.length >= lastPopupLeftEnglish.length + 3 ||
                        !isNearlyIdenticalPopupText(englishText, lastPopupLeftEnglish)
                    if (isPopupLeftVisible && !isUpgrade && isSimilarThai(thai, lastPopupLeftThai)) return@launch
                    previewPopupLeftText = null
                    mainHandler.removeCallbacks(clearLeftPreviewRunnable)
                    lastPopupLeftEnglish = englishText
                    lastPopupLeftThai = thai
                    isPopupLeftVisible = true
                    mainHandler.removeCallbacks(hidePopupLeftRunnable)
                    mainHandler.postDelayed(hidePopupLeftRunnable, popupHoldDurationMs)
                } else {
                    val isUpgrade = englishText.length >= lastPopupRightEnglish.length + 3 ||
                        !isNearlyIdenticalPopupText(englishText, lastPopupRightEnglish)
                    if (isPopupRightVisible && !isUpgrade && isSimilarThai(thai, lastPopupRightThai)) return@launch
                    previewPopupRightText = null
                    mainHandler.removeCallbacks(clearRightPreviewRunnable)
                    lastPopupRightEnglish = englishText
                    lastPopupRightThai = thai
                    isPopupRightVisible = true
                    mainHandler.removeCallbacks(hidePopupRightRunnable)
                    mainHandler.postDelayed(hidePopupRightRunnable, popupHoldDurationMs)
                }
                publishStateAndSyncTv()
                if (isPopupTtsEnabled) {
                    speakPopupTranslation(side, englishText, thai)
                }
            } finally {
                if (side == StreamActivity.PopupSide.LEFT) {
                    isTranslatingPopupLeft = false
                    val next = queuedPopupLeftEnglish
                    if (next.isNotEmpty()) {
                        queuedPopupLeftEnglish = ""
                        if (!isNearlyIdenticalPopupText(next, lastPopupLeftEnglish)) {
                            translateAndShowPopup(StreamActivity.PopupSide.LEFT, next)
                        }
                    }
                } else {
                    isTranslatingPopupRight = false
                    val next = queuedPopupRightEnglish
                    if (next.isNotEmpty()) {
                        queuedPopupRightEnglish = ""
                        if (!isNearlyIdenticalPopupText(next, lastPopupRightEnglish)) {
                            translateAndShowPopup(StreamActivity.PopupSide.RIGHT, next)
                        }
                    }
                }
            }
        }
    }

    // --- Provider Lookup & AI 7-Provider Translation ---
    private fun getProviderApiKey(provider: StreamActivity.TranslationProvider): String {
        val prefKey = when (provider) {
            StreamActivity.TranslationProvider.GEMINI -> "gemini_api_key"
            StreamActivity.TranslationProvider.GROQ -> "api_key_groq"
            StreamActivity.TranslationProvider.CEREBRAS -> "api_key_cerebras"
            StreamActivity.TranslationProvider.OPENAI -> "api_key_openai"
            StreamActivity.TranslationProvider.OPENROUTER -> "api_key_openrouter"
            StreamActivity.TranslationProvider.CUSTOM -> "api_key_custom"
            StreamActivity.TranslationProvider.GOOGLE_FREE -> ""
        }
        if (prefKey.isEmpty()) return ""
        return cropPrefs.getString(prefKey, "")?.trim() ?: ""
    }

    private fun getProviderModel(provider: StreamActivity.TranslationProvider): String {
        if (provider == StreamActivity.TranslationProvider.GOOGLE_FREE) return ""
        return cropPrefs.getString("api_model_${provider.name.lowercase()}", "")
            ?.trim()?.ifEmpty { provider.defaultModel } ?: provider.defaultModel
    }

    private fun getCustomEndpointUrl(): String {
        return cropPrefs.getString("api_custom_url", "")
            ?.trim()?.ifEmpty { StreamActivity.TranslationProvider.CUSTOM.defaultEndpoint }
            ?: StreamActivity.TranslationProvider.CUSTOM.defaultEndpoint
    }

    private suspend fun translateToThai(englishText: String, isPopup: Boolean = false): String = withContext(Dispatchers.IO) {
        val provider = activeTranslationProvider
        val apiKey = getProviderApiKey(provider)
        val isUsingAi = provider != StreamActivity.TranslationProvider.GOOGLE_FREE && apiKey.isNotEmpty()
        val useCache = isLocalCacheEnabled && !englishText.contains("|||")
        val cacheKey = if (isUsingAi) "ai_${if (isPopup) "pop" else "sub"}" else "free_${if (isPopup) "pop" else "sub"}"

        if (useCache) {
            val cached = translationCacheDb.get(cacheKey, englishText)
            if (!cached.isNullOrBlank()) return@withContext cached
        }

        if (isUsingAi) {
            try {
                val aiResult = when (provider) {
                    StreamActivity.TranslationProvider.GEMINI -> translateWithGemini(englishText, apiKey, getProviderModel(provider), isPopup)
                    StreamActivity.TranslationProvider.GROQ,
                    StreamActivity.TranslationProvider.CEREBRAS,
                    StreamActivity.TranslationProvider.OPENAI,
                    StreamActivity.TranslationProvider.OPENROUTER,
                    StreamActivity.TranslationProvider.CUSTOM -> {
                        val endpoint = if (provider == StreamActivity.TranslationProvider.CUSTOM) getCustomEndpointUrl() else provider.defaultEndpoint
                        translateWithOpenAiCompatible(englishText, endpoint, apiKey, getProviderModel(provider), provider, isPopup)
                    }
                    StreamActivity.TranslationProvider.GOOGLE_FREE -> null
                }
                if (!aiResult.isNullOrBlank()) {
                    if (useCache) translationCacheDb.put(cacheKey, englishText, aiResult)
                    return@withContext aiResult
                }
            } catch (e: Exception) {
                Log.w(TAG, "${provider.displayName} fallback to Google Free: ${e.message}")
            }
        }

        val freeResult = translateGoogleFree(englishText)
        if (!isUsingAi && useCache && freeResult != englishText) {
            translationCacheDb.put(cacheKey, englishText, freeResult)
        }
        freeResult
    }

    private fun buildTranslationPrompt(englishText: String, isPopup: Boolean): String {
        return if (isPopup) {
            "Translate this in-game tutorial box or phone text message from English into complete, accurate, natural modern Thai (casual American texting/slang tone when it's a chat message). Do NOT summarize, shorten, or omit any words or sentences. Keep PlayStation button labels exactly as L1, L2, L3, R1, R2, R3, OPTION, TOUCHPAD, or arrows → ← ↑ ↓ (and keep any PSBTN0X placeholders untouched). Ignore stray garbled icon/emoji artifacts. If it begins with 'Name: message', keep the format 'ชื่อ: ข้อความ'. Return ONLY the Thai translation:\n$englishText"
        } else {
            "Translate this American video game subtitle (GTA style) from English into raw, realistic, modern spoken Thai. Use authentic modern Thai slang, street pronouns (กู/มึง/แก/เพื่อน/พวก), uncensored profanity (แม่ง/เชี่ย/เหี้ย/ฉิบหาย/โคตร), and natural exclamations (เฮ้ย/โห/จริงดิ/เก็ตป่ะ/ว่ะ) matching the speaker's American attitude—never stiff textbook Thai or polite ครับ/ค่ะ unless explicitly formal. Return ONLY the Thai translation:\n$englishText"
        }
    }

    private fun cleanAiTranslationOutput(raw: String): String? {
        val cleaned = raw
            .replace(Regex("(?s)<think>.*?</think>"), "")
            .replace(Regex("^(?:คำแปล|แปลว่า|แปล|Thai|TH)\\s*[:：-]\\s*", RegexOption.IGNORE_CASE), "")
            .trim()
            .removeSurrounding("\"")
            .removeSurrounding("'")
            .trim()
        return cleaned.ifEmpty { null }
    }

    private fun translateWithGemini(englishText: String, apiKey: String, model: String, isPopup: Boolean): String? {
        val prompt = buildTranslationPrompt(englishText, isPopup)
        val lowerModel = model.lowercase()
        try {
            val conn = (URL("https://generativelanguage.googleapis.com/v1beta/interactions").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("x-goog-api-key", apiKey)
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Api-Revision", "2026-05-20")
                connectTimeout = 4000
                readTimeout = 5000
                doOutput = true
            }
            val genConfig = JSONObject().apply {
                put("max_output_tokens", 240)
                when {
                    lowerModel.contains("2.5-flash-lite") -> {}
                    lowerModel.contains("3.5-flash-lite") || lowerModel.contains("3.6-flash") || lowerModel.contains("3-flash") ->
                        put("thinking_level", "minimal")
                    lowerModel.contains("3.8-flash") || lowerModel.contains("2.5-flash") || lowerModel.contains("4-argon") ->
                        put("thinking_level", "low")
                }
            }
            val body = JSONObject().apply {
                put("model", model)
                put("store", false)
                put("input", prompt)
                put("generation_config", genConfig)
            }
            conn.outputStream.bufferedWriter().use { it.write(body.toString()) }
            if (conn.responseCode in 200..299) {
                val resText = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val json = JSONObject(resText)
                val sb = StringBuilder()
                val steps = json.optJSONArray("steps")
                if (steps != null) {
                    for (i in 0 until steps.length()) {
                        val step = steps.getJSONObject(i)
                        if (step.optString("type") == "model_output") {
                            val content = step.optJSONArray("content") ?: continue
                            for (j in 0 until content.length()) {
                                val item = content.getJSONObject(j)
                                if (item.optString("type") == "text") sb.append(item.optString("text", ""))
                            }
                        }
                    }
                }
                if (sb.isEmpty()) {
                    val outputs = json.optJSONArray("outputs")
                    if (outputs != null) {
                        for (i in 0 until outputs.length()) {
                            val out = outputs.getJSONObject(i)
                            if (out.optString("type") == "text") sb.append(out.optString("text", ""))
                        }
                    }
                }
                val parsed = cleanAiTranslationOutput(sb.toString())
                if (parsed != null) return parsed
            } else {
                conn.disconnect()
            }
        } catch (_: Exception) {}

        val modelsToTry = if (lowerModel == "gemini-2.5-flash-lite") listOf(model) else listOf(model, "gemini-2.5-flash-lite")
        for (candidate in modelsToTry) {
            try {
                val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/" +
                    URLEncoder.encode(candidate, "UTF-8") +
                    ":generateContent?key=" + URLEncoder.encode(apiKey, "UTF-8")
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    connectTimeout = 4000
                    readTimeout = 5000
                    doOutput = true
                }
                val safetyArray = JSONArray().apply {
                    for (cat in listOf("HARM_CATEGORY_HARASSMENT", "HARM_CATEGORY_HATE_SPEECH", "HARM_CATEGORY_SEXUALLY_EXPLICIT", "HARM_CATEGORY_DANGEROUS_CONTENT")) {
                        put(JSONObject().put("category", cat).put("threshold", "BLOCK_NONE"))
                    }
                }
                val genConfig = JSONObject().apply {
                    put("temperature", 0.35)
                    put("maxOutputTokens", 240)
                    if (candidate.lowercase().contains("2.5-flash")) {
                        put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                    }
                }
                val body = JSONObject().apply {
                    put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                    put("safetySettings", safetyArray)
                    put("generationConfig", genConfig)
                }
                conn.outputStream.bufferedWriter().use { it.write(body.toString()) }
                if (conn.responseCode !in 200..299) {
                    conn.disconnect()
                    continue
                }
                val resText = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val json = JSONObject(resText)
                val candidates = json.optJSONArray("candidates") ?: continue
                if (candidates.length() == 0) continue
                val parts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: continue
                if (parts.length() == 0) continue
                val parsed = cleanAiTranslationOutput(parts.getJSONObject(0).optString("text", ""))
                if (parsed != null) return parsed
            } catch (_: Exception) {
                continue
            }
        }
        return null
    }

    private fun translateWithOpenAiCompatible(
        englishText: String,
        endpoint: String,
        apiKey: String,
        model: String,
        provider: StreamActivity.TranslationProvider,
        isPopup: Boolean
    ): String? {
        val systemPrompt = if (isPopup) {
            "You are a fast video game translator. Translate the given English HUD popup, tutorial tip, or in-game phone message into complete, natural modern Thai (casual American texting/slang tone for messages, without summarizing). Return ONLY the Thai text."
        } else {
            "You are a fast American video game subtitle translator (GTA style). Translate the given English subtitle into raw, realistic, modern spoken Thai using authentic Thai slang, street pronouns, uncensored profanity, and natural modern exclamations matching the speaker's attitude—never stiff textbook Thai. Return ONLY the Thai text."
        }
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
            if (provider == StreamActivity.TranslationProvider.OPENROUTER) {
                setRequestProperty("HTTP-Referer", "https://github.com/teeradream/sumsub_console")
                setRequestProperty("X-Title", "SUMSUB")
            }
            connectTimeout = 3500
            readTimeout = 4500
            doOutput = true
        }
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            put(JSONObject().put("role", "user").put("content", englishText))
        }
        val body = JSONObject().apply {
            put("model", model)
            put("temperature", 0.3)
            put("max_tokens", 200)
            put("messages", messages)
        }
        conn.outputStream.bufferedWriter().use { it.write(body.toString()) }
        if (conn.responseCode !in 200..299) {
            conn.disconnect()
            return null
        }
        val resText = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val json = JSONObject(resText)
        val choices = json.optJSONArray("choices") ?: return null
        if (choices.length() == 0) return null
        val msg = choices.getJSONObject(0).optJSONObject("message") ?: return null
        return cleanAiTranslationOutput(msg.optString("content", ""))
    }

    private suspend fun translateGoogleFree(englishText: String): String = withContext(Dispatchers.IO) {
        val encoded = try { URLEncoder.encode(englishText, "UTF-8") } catch (_: Exception) { return@withContext englishText }
        try {
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=th&dt=t&q=$encoded"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                connectTimeout = 3500
                readTimeout = 3500
            }
            if (conn.responseCode in 200..299) {
                val resp = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val arr = JSONArray(resp)
                val sentences = arr.optJSONArray(0)
                if (sentences != null) {
                    val sb = StringBuilder()
                    for (i in 0 until sentences.length()) {
                        sb.append(sentences.optJSONArray(i)?.optString(0, "") ?: "")
                    }
                    val res = sb.toString().trim()
                    if (res.isNotEmpty()) return@withContext res
                }
            } else {
                conn.disconnect()
            }
        } catch (_: Exception) {}
        englishText
    }

    // --- TTS Engine (Main + Popup) ---
    private fun speakTranslation(englishText: String, thaiText: String) {
        val now = System.currentTimeMillis()
        if (isSimilarThai(thaiText, lastSpokenThai) && (now - lastSpokenTimeMs) < 8000) return
        lastSpokenThai = thaiText
        lastSpokenTimeMs = now

        val isFemale = when (voiceGenderMode) {
            StreamActivity.VoiceGenderMode.AUTO_AI -> isFemaleCharacter(englishText, thaiText)
            StreamActivity.VoiceGenderMode.FEMALE -> true
            StreamActivity.VoiceGenderMode.MALE -> false
        }
        val spokenThai = if (isSkipSpeakerNameInTts) stripSpeakerPrefix(thaiText) else thaiText

        if (geminiApiKey.isNotEmpty() && isGeminiTtsEnabled) {
            engineScope.launch {
                val wavFile = withContext(Dispatchers.IO) {
                    synthesizeGeminiTts(spokenThai, if (isFemale) "Kore" else "Charon", now)
                }
                if (wavFile != null && isTtsEnabled && !isDestroyed) {
                    enqueueGeminiAudio(wavFile)
                } else if (isTtsEnabled && !isDestroyed) {
                    speakWithLocalTts(spokenThai, isFemale, now)
                }
            }
            return
        }
        speakWithLocalTts(spokenThai, isFemale, now)
    }

    private fun synthesizeGeminiTts(thaiText: String, voiceName: String, timestamp: Long): File? {
        return try {
            val conn = (URL("https://generativelanguage.googleapis.com/v1beta/interactions").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("x-goog-api-key", geminiApiKey)
                setRequestProperty("Content-Type", "application/json")
                connectTimeout = 6000
                readTimeout = 10000
                doOutput = true
            }
            val body = JSONObject().apply {
                put("model", "gemini-3.8-flash-lite-tts")
                put("input", JSONArray().put(
                    JSONObject().put("type", "user_input").put("content", JSONArray().put(
                        JSONObject().put("type", "text").put("text", thaiText)
                    ))
                ))
                put("response_format", JSONObject().put("type", "audio"))
                put("generation_config", JSONObject().put("speech_config", JSONArray().put(JSONObject().put("voice", voiceName))))
            }
            conn.outputStream.bufferedWriter().use { it.write(body.toString()) }
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return null
            }
            val resText = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val json = JSONObject(resText)
            val steps = json.optJSONArray("steps") ?: return null
            var base64Audio: String? = null
            for (i in 0 until steps.length()) {
                val step = steps.getJSONObject(i)
                if (step.optString("type") == "model_output") {
                    val content = step.optJSONArray("content") ?: continue
                    for (j in 0 until content.length()) {
                        val item = content.getJSONObject(j)
                        if (item.optString("type") == "audio") base64Audio = item.optString("data", "")
                    }
                }
            }
            if (base64Audio.isNullOrEmpty()) return null
            val bytes = Base64.decode(base64Audio, Base64.DEFAULT)
            val outFile = File(appContext.cacheDir, "gemini_tts_bg_${timestamp}.wav")
            outFile.writeBytes(bytes)
            outFile
        } catch (_: Exception) {
            null
        }
    }

    private fun enqueueGeminiAudio(wavFile: File) {
        when (ttsQueueMode) {
            StreamActivity.TtsQueueMode.QUEUE_ALL -> {
                geminiAudioQueue.addLast(wavFile)
                if (geminiMediaPlayer == null) playNextGeminiAudio()
            }
            StreamActivity.TtsQueueMode.FLUSH_IMMEDIATE -> {
                stopGeminiAudioPlayback()
                geminiAudioQueue.addLast(wavFile)
                playNextGeminiAudio()
            }
            StreamActivity.TtsQueueMode.SMART_QUEUE -> {
                if (geminiMediaPlayer == null && geminiAudioQueue.isEmpty()) {
                    geminiAudioQueue.addLast(wavFile)
                    playNextGeminiAudio()
                } else if (geminiAudioQueue.size <= 1) {
                    geminiAudioQueue.addLast(wavFile)
                } else {
                    stopGeminiAudioPlayback()
                    geminiAudioQueue.addLast(wavFile)
                    playNextGeminiAudio()
                }
            }
        }
    }

    private fun playNextGeminiAudio() {
        if (!isTtsEnabled || isDestroyed) {
            stopGeminiAudioPlayback()
            return
        }
        val nextFile = geminiAudioQueue.pollFirst() ?: run {
            tryFlushPendingSmartPopupSpeech()
            return
        }
        try {
            val mp = MediaPlayer()
            mp.setDataSource(nextFile.absolutePath)
            mp.prepare()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try { mp.playbackParams = PlaybackParams().setSpeed(speechSpeedRate) } catch (_: Exception) {}
            }
            mp.setOnCompletionListener {
                it.release()
                if (geminiMediaPlayer == it) geminiMediaPlayer = null
                nextFile.delete()
                playNextGeminiAudio()
            }
            mp.setOnErrorListener { player, _, _ ->
                player.release()
                if (geminiMediaPlayer == player) geminiMediaPlayer = null
                nextFile.delete()
                playNextGeminiAudio()
                true
            }
            geminiMediaPlayer = mp
            mp.start()
        } catch (_: Exception) {
            nextFile.delete()
            geminiMediaPlayer = null
            playNextGeminiAudio()
        }
    }

    private fun stopGeminiAudioPlayback() {
        try { geminiMediaPlayer?.stop() } catch (_: Exception) {}
        try { geminiMediaPlayer?.release() } catch (_: Exception) {}
        geminiMediaPlayer = null
        while (geminiAudioQueue.isNotEmpty()) geminiAudioQueue.pollFirst()?.delete()
    }

    private fun speakWithLocalTts(thaiText: String, isFemale: Boolean, now: Long) {
        val ttsEngine = tts ?: return
        try {
            val voices = ttsEngine.voices
            if (voices != null) {
                val thVoices = voices.filter { it.locale.language.equals("th", ignoreCase = true) }
                if (thVoices.isNotEmpty()) {
                    val target = if (isFemale) {
                        thVoices.firstOrNull { v ->
                            val n = v.name.lowercase()
                            n.contains("female") || n.contains("woman") || n.contains("thb") || n.contains("thc") || n.contains("cfn") || n.contains("-b-") || n.contains("-c-")
                        } ?: if (thVoices.size > 1) thVoices[1] else thVoices.first()
                    } else {
                        thVoices.firstOrNull { v ->
                            val n = v.name.lowercase()
                            (!n.contains("female") && (n.contains("male") || n.contains("man"))) || n.contains("tha") || n.contains("thd") || n.contains("cfa") || n.contains("-a-") || n.contains("-d-")
                        } ?: thVoices.first()
                    }
                    ttsEngine.voice = target
                }
            }
        } catch (_: Exception) {}
        ttsEngine.setPitch(if (isFemale) 1.15f else 0.75f)
        ttsEngine.setSpeechRate(speechSpeedRate)

        val utteranceId = "bg_sub_voice_$now"
        val queueMode = when (ttsQueueMode) {
            StreamActivity.TtsQueueMode.QUEUE_ALL -> TextToSpeech.QUEUE_ADD
            StreamActivity.TtsQueueMode.FLUSH_IMMEDIATE -> {
                activeUtterances.clear()
                TextToSpeech.QUEUE_FLUSH
            }
            StreamActivity.TtsQueueMode.SMART_QUEUE -> {
                if (!ttsEngine.isSpeaking || activeUtterances.size <= 1) TextToSpeech.QUEUE_ADD
                else {
                    activeUtterances.clear()
                    TextToSpeech.QUEUE_FLUSH
                }
            }
        }
        activeUtterances.add(utteranceId)
        ttsEngine.speak(thaiText, queueMode, null, utteranceId)
    }

    private fun isMainTtsBusy(): Boolean {
        return tts?.isSpeaking == true || activeUtterances.isNotEmpty() || geminiMediaPlayer != null || geminiAudioQueue.isNotEmpty()
    }

    private fun playPopupChime() {
        if (!isPopupChimeEnabled) return
        try {
            if (popupChimeToneGenerator == null) {
                popupChimeToneGenerator = ToneGenerator(AudioManager.STREAM_MUSIC, 38)
            }
            popupChimeToneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 55)
        } catch (_: Exception) {}
    }

    private fun speakPopupTranslation(side: StreamActivity.PopupSide, englishText: String, thaiText: String) {
        if (popupTtsMode == StreamActivity.PopupTtsMode.SMART_QUEUE && isMainTtsBusy()) {
            pendingSmartPopupSpeech = StreamActivity.PendingPopupSpeech(side, englishText, thaiText, System.currentTimeMillis())
            mainHandler.postDelayed({ tryFlushPendingSmartPopupSpeech() }, 2800)
            return
        }
        speakPopupNow(side, thaiText)
    }

    private fun tryFlushPendingSmartPopupSpeech() {
        val pending = pendingSmartPopupSpeech ?: return
        if (isMainTtsBusy()) return
        pendingSmartPopupSpeech = null
        if (!isPopupTtsEnabled || isDestroyed) return
        if (System.currentTimeMillis() - pending.createdAtMs <= 6500L) {
            speakPopupNow(pending.side, pending.thai)
        }
    }

    fun speakPopupNow(side: StreamActivity.PopupSide, thaiText: String) {
        if (thaiText.isBlank() || isDestroyed) return
        playPopupChime()
        val now = System.currentTimeMillis()
        if (geminiApiKey.isNotEmpty() && isGeminiTtsEnabled) {
            val voice = when (popupVoiceTone) {
                StreamActivity.PopupVoiceTone.BRIGHT -> "Puck"
                StreamActivity.PopupVoiceTone.DEEP -> "Fenrir"
                StreamActivity.PopupVoiceTone.NORMAL -> "Aoede"
            }
            engineScope.launch {
                val wav = withContext(Dispatchers.IO) { synthesizeGeminiTts(thaiText, voice, now + 17) }
                if (wav != null && !isDestroyed) enqueuePopupGeminiAudio(wav, side)
                else if (!isDestroyed) speakPopupWithLocalTts(side, thaiText, now)
            }
            return
        }
        speakPopupWithLocalTts(side, thaiText, now)
    }

    private fun speakPopupWithLocalTts(side: StreamActivity.PopupSide, thaiText: String, now: Long) {
        val engine = (if (isPopupTtsReady && popupTts != null) popupTts else tts) ?: return
        val pitch = when (popupVoiceTone) {
            StreamActivity.PopupVoiceTone.BRIGHT -> 1.24f
            StreamActivity.PopupVoiceTone.DEEP -> 0.78f
            StreamActivity.PopupVoiceTone.NORMAL -> 1.02f
        }
        engine.setPitch(pitch)
        engine.setSpeechRate((speechSpeedRate * 1.05f).coerceIn(1.0f, 1.75f))
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, popupVolume)
            putFloat(
                TextToSpeech.Engine.KEY_PARAM_PAN,
                if (isPopupStereoPanEnabled) (if (side == StreamActivity.PopupSide.LEFT) -0.65f else 0.65f) else 0.0f
            )
        }
        val mode = if (engine === popupTts) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        engine.speak(thaiText, mode, params, "bg_popup_${side.name}_$now")
    }

    private fun enqueuePopupGeminiAudio(wavFile: File, side: StreamActivity.PopupSide) {
        while (popupGeminiAudioQueue.size >= 1) popupGeminiAudioQueue.pollFirst()?.first?.delete()
        popupGeminiAudioQueue.addLast(Pair(wavFile, side))
        if (popupMediaPlayer == null) playNextPopupGeminiAudio()
    }

    private fun playNextPopupGeminiAudio() {
        if (isDestroyed) {
            stopPopupGeminiAudioPlayback()
            return
        }
        val next = popupGeminiAudioQueue.pollFirst() ?: return
        val file = next.first
        val side = next.second
        try {
            val mp = MediaPlayer()
            mp.setDataSource(file.absolutePath)
            mp.prepare()
            val lVol = if (isPopupStereoPanEnabled) (if (side == StreamActivity.PopupSide.LEFT) popupVolume else popupVolume * 0.30f) else popupVolume
            val rVol = if (isPopupStereoPanEnabled) (if (side == StreamActivity.PopupSide.RIGHT) popupVolume else popupVolume * 0.30f) else popupVolume
            mp.setVolume(lVol, rVol)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try { mp.playbackParams = PlaybackParams().setSpeed((speechSpeedRate * 1.04f).coerceIn(1.0f, 1.65f)) } catch (_: Exception) {}
            }
            mp.setOnCompletionListener {
                it.release()
                if (popupMediaPlayer == it) popupMediaPlayer = null
                file.delete()
                playNextPopupGeminiAudio()
            }
            mp.setOnErrorListener { player, _, _ ->
                player.release()
                if (popupMediaPlayer == player) popupMediaPlayer = null
                file.delete()
                playNextPopupGeminiAudio()
                true
            }
            popupMediaPlayer = mp
            mp.start()
        } catch (_: Exception) {
            file.delete()
            popupMediaPlayer = null
            playNextPopupGeminiAudio()
        }
    }

    private fun stopPopupGeminiAudioPlayback() {
        try { popupMediaPlayer?.stop() } catch (_: Exception) {}
        try { popupMediaPlayer?.release() } catch (_: Exception) {}
        popupMediaPlayer = null
        while (popupGeminiAudioQueue.isNotEmpty()) popupGeminiAudioQueue.pollFirst()?.first?.delete()
    }

    // --- Text Parsing, Filtering & Similarity Helpers ---
    private fun extractStructuredPopupText(visionText: com.google.mlkit.vision.text.Text, side: StreamActivity.PopupSide, cropW: Int): String {
        data class OcrLineItem(val text: String, val top: Int, val left: Int, val right: Int)
        val rawLines = mutableListOf<OcrLineItem>()
        val psBtnRegex = Regex("^(?:[LR][123IilSZ]|[XO]|OPTION[S]?|TOUCH\\s*PAD|[→←↑↓△□○✕])$", RegexOption.IGNORE_CASE)
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox ?: block.boundingBox
                val cleaned = fixOcrText(line.text.trim())
                    .replace(Regex("[©®™•■◆★☆§¶¢£¥€¦¬]"), " ")
                    .replace(Regex("^(?:->|»|//|vv|✓+)\\s*", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("\\s+(?://|vv|✓+)$", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                val letters = cleaned.count { it.isLetter() }
                if (letters < 2 && !psBtnRegex.matches(cleaned)) continue
                rawLines.add(OcrLineItem(cleaned, box?.top ?: 0, box?.left ?: 0, box?.right ?: 0))
            }
        }
        if (rawLines.isEmpty()) return ""
        val rowTol = (cropW / 40).coerceIn(18, 38)
        val sorted = rawLines.sortedWith { a, b ->
            if (kotlin.math.abs(a.top - b.top) <= rowTol) a.left.compareTo(b.left) else a.top.compareTo(b.top)
        }.toMutableList()
        if (side == StreamActivity.PopupSide.RIGHT && sorted.size >= 3 && cropW > 100) {
            val last = sorted.last()
            val lastWords = last.text.split(" ").filter { it.isNotEmpty() }
            if (lastWords.size <= 2 && last.text.length <= 16 && last.left > (cropW * 0.46f)) sorted.removeAt(sorted.size - 1)
        }
        val mergedRows = mutableListOf<String>()
        var prevTop = -9999
        for (item in sorted) {
            if (mergedRows.isNotEmpty() && kotlin.math.abs(item.top - prevTop) <= rowTol) {
                val prev = mergedRows.removeAt(mergedRows.size - 1)
                if (side == StreamActivity.PopupSide.RIGHT && item.text.length <= 2 && !item.text.any { it.isDigit() }) {
                    mergedRows.add(prev)
                } else {
                    mergedRows.add("$prev ${item.text}")
                }
            } else {
                mergedRows.add(item.text)
                prevTop = item.top
            }
        }
        if (mergedRows.isEmpty()) return ""
        val first = mergedRows[0]
        val firstWords = first.split(" ").filter { it.isNotEmpty() }
        val isSenderHeader = side == StreamActivity.PopupSide.RIGHT &&
            mergedRows.size >= 2 && firstWords.size in 1..2 && first.length in 2..20 &&
            !first.endsWith(".") && !first.endsWith("?") && !first.endsWith("!") && !first.endsWith(":") &&
            first[0].isUpperCase()
        return if (isSenderHeader) {
            val body = mergedRows.drop(1).joinToString(" ").replace(Regex("\\s+"), " ").trim()
            "$first: $body"
        } else {
            mergedRows.joinToString(" ").replace(Regex("\\s+"), " ").trim()
        }
    }

    private fun parsePopupSenderAndBody(side: StreamActivity.PopupSide, englishText: String, thaiText: String): Pair<String, String> {
        val defSender = if (side == StreamActivity.PopupSide.LEFT) "คำแนะนำ" else "ข้อความ"
        val colonIdx = thaiText.indexOf(':')
        if (colonIdx in 1..24) {
            val prefix = thaiText.substring(0, colonIdx).trim()
            val body = thaiText.substring(colonIdx + 1).trim()
            if (prefix.isNotEmpty() && body.isNotEmpty() && prefix.split(Regex("\\s+")).size <= 3) return prefix to body
        }
        val engColonIdx = englishText.indexOf(':')
        if (engColonIdx in 1..20) {
            val engPrefix = englishText.substring(0, engColonIdx).trim()
            if (engPrefix.isNotEmpty() && engPrefix.split(Regex("\\s+")).size <= 2) {
                val body = if (thaiText.startsWith(engPrefix, ignoreCase = true)) {
                    thaiText.removePrefix(engPrefix).trim().removePrefix(":").trim().ifEmpty { thaiText }
                } else thaiText
                return engPrefix to body
            }
        }
        return defSender to thaiText
    }

    private fun isValidPopupText(text: String): Boolean {
        val letterCount = text.count { it.isLetter() }
        if (!isFilterPopupHudEnabled) return letterCount >= 4
        val nonSpace = text.count { !it.isWhitespace() }.coerceAtLeast(1)
        if (letterCount < 6) return false
        if (letterCount.toFloat() / nonSpace < 0.48f) return false
        val rawWords = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val alphaWords = rawWords.map { it.lowercase().replace(Regex("[^a-z0-9-]"), "") }.filter { it.isNotEmpty() }
        val realWords = alphaWords.filter { it.length >= 2 && it.any { c -> c in 'a'..'z' } }
        if (realWords.size < 2 && letterCount < 10) return false
        val hasFraction = Regex("\\b\\d+\\s*/\\s*\\d+\\b").containsMatchIn(text)
        if (hasFraction && alphaWords.size <= 6) return false
        val hasBtnTag = Regex("[(\\[{]\\s*(?:r1|r2|r3|ri|rl|l1|l2|l3|li|ll|x|o|0|a)\\s*[)\\]}]", RegexOption.IGNORE_CASE).containsMatchIn(text)
        if (hasBtnTag && alphaWords.size <= 4) return false
        val upperRatio = text.count { it.isUpperCase() }.toFloat() / letterCount.coerceAtLeast(1)
        if (upperRatio >= 0.88f && (alphaWords.size <= 4 || hasBtnTag || hasFraction)) return false
        if (alphaWords.size <= 3) {
            val btnTokens = setOf("x", "o", "a", "l1", "l2", "l3", "li", "ll", "r1", "r2", "r3", "ri", "rl", "ps", "ls", "rs", "dpad", "d-pad", "pad", "touchpad", "options", "share")
            val hudWords = setOf("hold", "press", "tap", "aim", "fire", "shoot", "reload", "sprint", "drink", "drinks", "eat", "put", "water", "beer", "sit", "stand", "mph", "kmh", "fps", "ammo", "health", "armor", "stamina")
            if (alphaWords.count { it in btnTokens || it in hudWords } >= 2) return false
        }
        return true
    }

    private fun normalizeLeftPopupButtons(raw: String): String {
        var s = raw
        s = s.replace(Regex("[\\u2600-\\u27BF&&[^→←↑↓△□○✕]]"), " ")
        s = s.replace(Regex("[©®™•■◆★☆§¶¢£¥€¦¬|~^`_]"), " ")
        s = s.replace(Regex("\\b(?:d-?pad\\s+right|right\\s+on\\s+(?:the\\s+)?d-?pad)\\b", RegexOption.IGNORE_CASE), "→")
        s = s.replace(Regex("\\b(?:d-?pad\\s+left|left\\s+on\\s+(?:the\\s+)?d-?pad)\\b", RegexOption.IGNORE_CASE), "←")
        s = s.replace(Regex("\\b(?:d-?pad\\s+up|up\\s+on\\s+(?:the\\s+)?d-?pad)\\b", RegexOption.IGNORE_CASE), "↑")
        s = s.replace(Regex("\\b(?:d-?pad\\s+down|down\\s+on\\s+(?:the\\s+)?d-?pad)\\b", RegexOption.IGNORE_CASE), "↓")
        s = s.replace(Regex("\\b(Press|Hold|Tap|Use)\\s+(?:>|->|»)\\s+", RegexOption.IGNORE_CASE), "$1 → ")
        s = s.replace(Regex("\\b(Press|Hold|Tap|Use)\\s+(?:<|<-|«)\\s+", RegexOption.IGNORE_CASE), "$1 ← ")
        s = s.replace(Regex("\\b(Press|Hold|Tap|Use)\\s+\\^\\s+", RegexOption.IGNORE_CASE), "$1 ↑ ")
        s = s.replace(Regex("\\b(Press|Hold|Tap|Use|Release|Click)\\s+(?:LI|Ll|l1|L1)\\b", RegexOption.IGNORE_CASE), "$1 L1")
        s = s.replace(Regex("\\b(Press|Hold|Tap|Use|Release|Click)\\s+(?:L2|12|LZ)\\b", RegexOption.IGNORE_CASE), "$1 L2")
        s = s.replace(Regex("\\b(Press|Hold|Tap|Use|Release|Click)\\s+(?:L3|LS|L\\s*3)\\b", RegexOption.IGNORE_CASE), "$1 L3")
        s = s.replace(Regex("\\b(Press|Hold|Tap|Use|Release|Click)\\s+(?:RI|Rl|r1|R1)\\b", RegexOption.IGNORE_CASE), "$1 R1")
        s = s.replace(Regex("\\b(Press|Hold|Tap|Use|Release|Click)\\s+(?:R2|RZ)\\b", RegexOption.IGNORE_CASE), "$1 R2")
        s = s.replace(Regex("\\b(Press|Hold|Tap|Use|Release|Click)\\s+(?:R3|RS|R\\s*3)\\b", RegexOption.IGNORE_CASE), "$1 R3")
        s = s.replace(Regex("\\b(Press|Hold|Tap|Use)\\s+(?:OPTIONS?|OPT|≡|===|==)\\b", RegexOption.IGNORE_CASE), "$1 OPTION")
        s = s.replace(Regex("\\b(?:OPTIONS\\s+button|OPTION\\s+button)\\b", RegexOption.IGNORE_CASE), "OPTION")
        s = s.replace(Regex("\\bTOUCH\\s*PAD\\b", RegexOption.IGNORE_CASE), "TOUCHPAD")
        s = s.replace(Regex("\\b(?:L1|L2|L3|R1|R2|R3)\\b", RegexOption.IGNORE_CASE)) { it.value.uppercase() }
        s = s.replace(Regex("\\b(Press|Hold|Tap|Use)\\s+[^A-Za-z0-9→←↑↓△□○✕\\s]{1,3}\\s+(to|for|while|and|or|the|your|in|on|at)\\b", RegexOption.IGNORE_CASE), "$1 $2")
        return s.replace(Regex("\\s+"), " ").trim()
    }

    private fun protectPsButtonsForTranslation(text: String): Pair<String, List<String>> {
        val tokens = mutableListOf<String>()
        val btnPattern = Regex("(?:\\b(?:L1|L2|L3|R1|R2|R3|OPTION|TOUCHPAD)\\b|[→←↑↓△□○✕])")
        val protected = btnPattern.replace(text) { m ->
            val idx = tokens.size
            tokens.add(m.value)
            "PSBTN${idx}X"
        }
        return protected to tokens
    }

    private fun restorePsButtonsAfterTranslation(thai: String, tokens: List<String>): String {
        var out = thai
        for ((idx, tok) in tokens.withIndex()) {
            out = out.replace(Regex("PSBTN${idx}X", RegexOption.IGNORE_CASE), " $tok ")
        }
        return out.replace(Regex("\\s+"), " ").trim()
    }

    private fun hasDanglingMidWordTypingTail(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.last() in listOf('.', '!', '?', '"', '\'', ')')) return false
        val lastToken = trimmed.substringAfterLast(' ').lowercase()
        return lastToken.length == 1 && lastToken[0] in 'b'..'z' && lastToken != "i" && lastToken != "a"
    }

    private fun isNearlyIdenticalPopupText(a: String, b: String): Boolean {
        if (a.isBlank() || b.isBlank()) return false
        val cleanA = a.lowercase().replace(Regex("[^a-z0-9 ]"), "").replace(Regex("\\s+"), " ").trim()
        val cleanB = b.lowercase().replace(Regex("[^a-z0-9 ]"), "").replace(Regex("\\s+"), " ").trim()
        if (cleanA.isEmpty() || cleanB.isEmpty()) return false
        if (cleanA == cleanB) return true
        if (kotlin.math.abs(cleanA.length - cleanB.length) >= 3) return false
        val maxLen = maxOf(cleanA.length, cleanB.length)
        return (1.0 - levenshteinDistance(cleanA, cleanB).toDouble() / maxLen) >= 0.92
    }

    private fun levenshteinDistance(s1: String, s2: String): Int {
        val a = s1.lowercase()
        val b = s2.lowercase()
        val costs = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            costs[0] = i
            var nw = i - 1
            for (j in 1..b.length) {
                val cj = minOf(1 + minOf(costs[j], costs[j - 1]), if (a[i - 1] == b[j - 1]) nw else nw + 1)
                nw = costs[j]
                costs[j] = cj
            }
        }
        return costs[b.length]
    }

    private fun isSimilarText(a: String, b: String): Boolean {
        if (a.isBlank() || b.isBlank()) return false
        if (a.equals(b, ignoreCase = true)) return true
        val cleanA = a.lowercase().replace(Regex("[^a-z0-9 ]"), "").trim()
        val cleanB = b.lowercase().replace(Regex("[^a-z0-9 ]"), "").trim()
        if (cleanA.isEmpty() || cleanB.isEmpty()) return false
        if (cleanA == cleanB) return true
        val maxLen = maxOf(cleanA.length, cleanB.length)
        return (1.0 - levenshteinDistance(cleanA, cleanB).toDouble() / maxLen) >= 0.72
    }

    private fun isSimilarThai(a: String, b: String): Boolean {
        if (a.isBlank() || b.isBlank()) return false
        val cleanA = a.replace(Regex("[\\s.,!?\"'()\\-…]"), "")
        val cleanB = b.replace(Regex("[\\s.,!?\"'()\\-…]"), "")
        if (cleanA.isEmpty() || cleanB.isEmpty()) return false
        if (cleanA == cleanB) return true
        val maxLen = maxOf(cleanA.length, cleanB.length)
        return (1.0 - levenshteinDistance(cleanA, cleanB).toDouble() / maxLen) >= 0.80
    }

    private fun isDialogueSubtitle(text: String): Boolean {
        val letterCount = text.count { it.isLetter() }
        if (letterCount == 0) return false
        if (!isFilterShortTextEnabled) return text.length >= 3
        val rawWords = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val cleanWords = rawWords.map { it.lowercase().replace(Regex("[^a-z0-9-]"), "") }.filter { it.isNotEmpty() }
        val meaningfulWords = cleanWords.filter { it.length >= 2 }
        if (meaningfulWords.isEmpty()) return false
        val hasPunct = text.any { it == '.' || it == '?' || it == '!' || it == ',' }
        if (meaningfulWords.size == 1 && (meaningfulWords[0].length < 10 || !hasPunct)) return false
        val upperRatio = text.count { it.isUpperCase() }.toFloat() / letterCount.coerceAtLeast(1)
        if (upperRatio >= 0.85f && meaningfulWords.size <= 5) return false
        if (cleanWords.size <= 6 && (
                Regex("\\b\\d+\\s*/\\s*\\d+\\b").containsMatchIn(text) ||
                    Regex("[(\\[{]\\s*(?:r1|r2|r3|ri|rl|l1|l2|l3|li|ll|x|o|0|a)\\s*[)\\]}]", RegexOption.IGNORE_CASE).containsMatchIn(text)
                )
        ) return false
        val promptWords = setOf("talk", "skip", "attack", "dodge", "interact", "examine", "open", "back", "next", "continue", "menu", "cancel", "r1", "r2", "l1", "l2", "r3", "l3", "ri", "li", "drink", "drinks", "radio", "water", "put", "down", "hold", "press", "use", "pick")
        if (meaningfulWords.size <= 2 && meaningfulWords.all { it in promptWords }) return false
        if (cleanWords.size <= 3 && cleanWords.any { it in setOf("r1", "r2", "l1", "l2", "r3", "l3", "ri", "li") }) return false
        return true
    }

    private fun isFemaleCharacter(englishText: String, thaiText: String): Boolean {
        val engLower = englishText.lowercase()
        val thaiLower = thaiText.lowercase()
        var f = 0
        var m = 0
        for (w in listOf("she", "her", "hers", "lady", "milady", "girl", "woman", "women", "sister", "mother", "queen", "princess", "madam", "miss", "mrs", "daughter", "wife", "aunt")) {
            if (Regex("\\b$w\\b").containsMatchIn(engLower)) f += 2
        }
        if (thaiLower.contains("ค่ะ") || thaiLower.contains("คะ") || thaiLower.contains("ดิฉัน") || thaiLower.contains("นาง")) f += 3
        for (w in listOf("he", "him", "his", "man", "men", "boy", "sir", "lord", "brother", "father", "king", "prince", "master", "mr", "uncle", "son")) {
            if (Regex("\\b$w\\b").containsMatchIn(engLower)) m += 2
        }
        if (thaiLower.contains("ครับ") || thaiLower.contains("ผม") || thaiLower.contains("กระผม")) m += 3
        return f > m
    }

    private fun stripSpeakerPrefix(text: String): String {
        val stripped = text
            .replace(Regex("^\\[[^\\]]{1,28}\\]\\s*"), "")
            .replace(Regex("^\\([^)]{1,28}\\)\\s*"), "")
            .replace(Regex("^[^:\\uFF1A\\n]{1,28}[:\\uFF1A]\\s*"), "")
            .replace(Regex("^[A-Z][A-Za-z0-9\\s'.]{0,22}\\s-\\s+"), "")
            .trim()
        return if (stripped.isNotEmpty()) stripped else text
    }

    private fun fixOcrText(text: String): String {
        var result = text
        val replacements = mapOf(
            "eould" to "could", "eouldn't" to "couldn't", "ean" to "can", "eannot" to "cannot", "ean't" to "can't",
            "eome" to "come", "eomes" to "comes", "eoming" to "coming", "eame" to "came", "eall" to "call",
            "ealled" to "called", "eare" to "care", "eareful" to "careful", "eatch" to "catch", "eause" to "cause",
            "eertain" to "certain", "ehance" to "chance", "ehoose" to "choose", "eity" to "city", "elear" to "clear",
            "elose" to "close", "eold" to "cold", "eontrol" to "control", "eontinue" to "continue", "eorrect" to "correct",
            "eount" to "count", "eourse" to "course", "eover" to "cover", "erime" to "crime", "erazy" to "crazy",
            "beeome" to "become", "beoome" to "become", "beeause" to "because", "beoause" to "because",
            "plaee" to "place", "voiee" to "voice", "faee" to "face", "spaee" to "space", "peaee" to "peace",
            "pieee" to "piece", "priee" to "price", "notiee" to "notice", "offiee" to "office", "poliee" to "police",
            "foree" to "force", "proteet" to "protect", "direet" to "direct", "perfeet" to "perfect",
            "seeret" to "secret", "seene" to "scene", "aecept" to "accept", "effeet" to "effect", "respeet" to "respect"
        )
        for ((typo, fix) in replacements) {
            result = Regex("(?i)\\b$typo\\b").replace(result) { mr ->
                val orig = mr.value
                if (orig.isNotEmpty() && orig[0].isUpperCase()) fix.replaceFirstChar { it.uppercase() } else fix
            }
        }
        return result
    }

    fun destroy() {
        isDestroyed = true
        clearAllSubtitlesAndSyncTv()
        tvOverlayServer?.stop()
        tvOverlayServer = null
        try { tts?.shutdown() } catch (_: Exception) {}
        try { popupTts?.shutdown() } catch (_: Exception) {}
        try { popupChimeToneGenerator?.release() } catch (_: Exception) {}
        try { textRecognizer.close() } catch (_: Exception) {}
        try { translationCacheDb.close() } catch (_: Exception) {}
        try { ocrPrepThread.quitSafely() } catch (_: Exception) {}
        engineScope.cancel()
    }
}
