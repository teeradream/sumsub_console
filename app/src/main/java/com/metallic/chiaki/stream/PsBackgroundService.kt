package com.metallic.chiaki.stream

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Observer
import com.metallic.chiaki.R
import com.metallic.chiaki.common.LogManager
import com.metallic.chiaki.common.Preferences
import com.metallic.chiaki.lib.ConnectInfo
import com.metallic.chiaki.main.MainActivity
import com.metallic.chiaki.session.StreamInput
import com.metallic.chiaki.session.StreamSession
import com.metallic.chiaki.session.StreamState
import com.metallic.chiaki.session.StreamStateConnected
import com.metallic.chiaki.session.StreamStateConnecting
import com.metallic.chiaki.session.StreamStateCreateError
import com.metallic.chiaki.session.StreamStateIdle
import com.metallic.chiaki.session.StreamStateLoginPinRequest
import com.metallic.chiaki.session.StreamStateQuit
import com.metallic.chiaki.tibansub.ui.presettings.EffectivePerformanceTier
import com.metallic.chiaki.tibansub.ui.presettings.PreSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

enum class PsConnectionStatus {
    IDLE,
    CONNECTING,
    CONNECTED,
    PIN_REQUIRED,
    ERROR
}

data class BackgroundPsSnapshot(
    val status: PsConnectionStatus = PsConnectionStatus.IDLE,
    val consoleName: String = "",
    val consoleHost: String = "",
    val isPs5: Boolean = true,
    val errorMessage: String? = null,
    val pinIncorrect: Boolean = false,
    val isGameAudioMuted: Boolean = true,
    val isMonitorAttached: Boolean = false,
    val overlay: HeadlessOverlaySnapshot = HeadlessOverlaySnapshot()
)

/**
 * Persistent Foreground Service running PS5/PS4 Remote Play (libchiaki) + Offscreen EGL Frame Grabber
 * + ML Kit OCR + 0ms Cache / AI 7 Providers + Thai TTS + TV Overlay Server (:8791).
 *
 * Allows users to:
 * - Connect to PS5 directly from the PS Hub without entering the full Remote Play screen
 * - Control all subtitle/voice/AI settings live from the PS Hub
 * - Switch to other apps or lock the phone screen while subtitles keep streaming to TV
 * - Open the Remote Play monitor / crop editor at any time with zero-disconnect Surface hot-swap
 */
class PsBackgroundService : Service() {

    companion object {
        private const val TAG = "PsBackgroundService"
        private const val CHANNEL_ID = "sumsub_ps_background"
        private const val NOTIF_ID = 8790

        const val ACTION_START_PS = "com.tibansub.action.START_PS_BG"
        const val ACTION_STOP_PS = "com.tibansub.action.STOP_PS_BG"
        const val ACTION_TOGGLE_TTS = "com.tibansub.action.TOGGLE_TTS_BG"
        const val ACTION_TOGGLE_PAUSE = "com.tibansub.action.TOGGLE_PAUSE_BG"

        const val EXTRA_CONNECT_INFO = "extra_connect_info"
        const val EXTRA_CONSOLE_NAME = "extra_console_name"

        private val _state = MutableStateFlow(BackgroundPsSnapshot())
        val state: StateFlow<BackgroundPsSnapshot> = _state.asStateFlow()

        @Volatile
        var activeInstance: PsBackgroundService? = null
            private set

        fun isSessionActive(): Boolean {
            val st = _state.value.status
            return activeInstance != null && (st == PsConnectionStatus.CONNECTING || st == PsConnectionStatus.CONNECTED || st == PsConnectionStatus.PIN_REQUIRED)
        }

        fun startBackgroundSession(context: Context, connectInfo: ConnectInfo, consoleName: String) {
            val intent = Intent(context, PsBackgroundService::class.java).apply {
                action = ACTION_START_PS
                putExtra(EXTRA_CONNECT_INFO, connectInfo)
                putExtra(EXTRA_CONSOLE_NAME, consoleName)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopBackgroundSession(context: Context) {
            activeInstance?.disconnectAndStop() ?: run {
                try {
                    context.stopService(Intent(context, PsBackgroundService::class.java))
                } catch (_: Exception) {}
                _state.value = BackgroundPsSnapshot()
            }
        }

        fun notifySettingsChanged() {
            activeInstance?.reloadSettingsLive()
        }

        fun submitLoginPin(pin: String) {
            activeInstance?.streamSession?.setLoginPin(pin)
        }

        fun setGameAudioMuted(muted: Boolean) {
            activeInstance?.applyGameAudioMuted(muted)
        }

        fun setTranslatingPaused(paused: Boolean) {
            activeInstance?.applyTranslatingPaused(paused)
        }

        fun previewMainSubVertical(percent: Int) {
            activeInstance?.engine?.previewMainSubVerticalPosition(percent)
        }

        fun previewPopupVertical(side: StreamActivity.PopupSide, percent: Int) {
            activeInstance?.engine?.previewPopupVerticalPosition(side, percent)
        }

        fun previewPopupStyle(side: StreamActivity.PopupSide, verticalPercent: Int? = null, fontSizeSp: Int? = null) {
            activeInstance?.engine?.previewPopupStyle(side, verticalPercent, fontSizeSp)
        }

        fun previewInPlaceSample() {
            activeInstance?.engine?.previewInPlaceSample()
        }

        fun notifyCropBoxChanged() {
            activeInstance?.engine?.resetPopupCacheAfterCropChange()
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pixelCopyThread = HandlerThread("SUMSUB-PixelCopy").apply { start() }
    private val pixelCopyHandler = Handler(pixelCopyThread.looper)
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var streamSession: StreamSession? = null
        private set
    var streamInput: StreamInput? = null
        private set
    var engine: HeadlessTranslationEngine? = null
        private set
    private var offscreenGrabber: OffscreenGlFrameGrabber? = null

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    @Volatile
    private var attachedMonitorSurfaceView: SurfaceView? = null
    @Volatile
    private var monitorSkipPopupsProvider: (() -> Boolean)? = null

    private var currentConnectInfo: ConnectInfo? = null
    private var currentConsoleName: String = "PlayStation"
    private var isGameAudioMuted: Boolean = true
    private var lastNotifUpdateMs: Long = 0L
    @Volatile
    private var activePerfTier: EffectivePerformanceTier = EffectivePerformanceTier.BALANCED

    private val sessionStateObserver = Observer<StreamState> { s ->
        handleStreamStateChanged(s)
    }

    private val captureLoopRunnable = object : Runnable {
        override fun run() {
            val eng = engine
            val sess = streamSession
            val connected = sess?.state?.value == StreamStateConnected
            if (connected && eng != null && !eng.isCapturing && !eng.isTranslatingPaused) {
                captureNextFrame(eng)
            }
            mainHandler.postDelayed(this, activePerfTier.captureIntervalMs)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_PS -> {
                disconnectAndStop()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_TTS -> {
                val prefs = getSharedPreferences("ps_translator_crop", Context.MODE_PRIVATE)
                val next = !prefs.getBoolean("tts_voice_enabled", false)
                prefs.edit().putBoolean("tts_voice_enabled", next).apply()
                reloadSettingsLive()
                return START_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                val paused = !(engine?.isTranslatingPaused ?: false)
                applyTranslatingPaused(paused)
                return START_STICKY
            }
            ACTION_START_PS -> {
                @Suppress("DEPRECATION")
                val info = intent.getParcelableExtra<ConnectInfo>(EXTRA_CONNECT_INFO)
                val name = intent.getStringExtra(EXTRA_CONSOLE_NAME) ?: "PlayStation"
                if (info == null) {
                    disconnectAndStop()
                    return START_NOT_STICKY
                }
                startForegroundWithNotification("กำลังเชื่อมต่อ $name...")
                connectToConsole(info, name)
                return START_STICKY
            }
            else -> {
                if (streamSession == null) {
                    disconnectAndStop()
                    return START_NOT_STICKY
                }
                return START_STICKY
            }
        }
    }

    private fun connectToConsole(connectInfo: ConnectInfo, consoleName: String) {
        // Tear down any existing session first without killing the service
        teardownSessionOnly()

        currentConnectInfo = connectInfo
        currentConsoleName = consoleName

        val cropPrefs = getSharedPreferences("ps_translator_crop", Context.MODE_PRIVATE)
        val autoMuteBg = cropPrefs.getBoolean("auto_mute_bg_game_audio", true)
        isGameAudioMuted = if (autoMuteBg) true else cropPrefs.getBoolean("game_audio_muted", false)
        cropPrefs.edit().putBoolean("game_audio_muted", isGameAudioMuted).apply()

        acquireLocks()

        // Initialize headless translation engine + TV overlay server
        val eng = HeadlessTranslationEngine(applicationContext)
        engine = eng
        serviceScope.launch {
            eng.overlayState.collectLatest { ov ->
                _state.value = _state.value.copy(overlay = ov)
                val now = System.currentTimeMillis()
                if (now - lastNotifUpdateMs >= 800L) {
                    lastNotifUpdateMs = now
                    updateNotification()
                }
            }
        }

        // Resolve device performance tier (e.g. LITE 720p/600ms on Galaxy A14, FLAGSHIP 1080p/350ms on S26)
        activePerfTier = PreSettingsRepository.resolvePerformanceTier(applicationContext)
        val grabW = connectInfo.videoProfile.width.coerceIn(640, activePerfTier.maxGrabWidth)
        val grabH = connectInfo.videoProfile.height.coerceIn(360, activePerfTier.maxGrabHeight)
        val grabber = OffscreenGlFrameGrabber(grabW, grabH)
        offscreenGrabber = grabber

        // Create libchiaki StreamSession
        val prefs = Preferences(applicationContext)
        val logManager = LogManager(applicationContext)
        val input = StreamInput(applicationContext, prefs)
        streamInput = input

        val session = StreamSession(connectInfo, logManager, prefs.logVerbose, input)
        session.isAudioMuted = isGameAudioMuted
        session.setOutputSurface(grabber.surface)
        session.state.observeForever(sessionStateObserver)
        streamSession = session

        _state.value = BackgroundPsSnapshot(
            status = PsConnectionStatus.CONNECTING,
            consoleName = consoleName,
            consoleHost = connectInfo.host,
            isPs5 = connectInfo.ps5,
            errorMessage = null,
            pinIncorrect = false,
            isGameAudioMuted = isGameAudioMuted,
            isMonitorAttached = false,
            overlay = eng.overlayState.value
        )
        updateNotification()

        session.resume()
        mainHandler.removeCallbacks(captureLoopRunnable)
        mainHandler.postDelayed(captureLoopRunnable, 600L)
    }

    private fun handleStreamStateChanged(state: StreamState) {
        when (state) {
            is StreamStateConnecting -> {
                _state.value = _state.value.copy(
                    status = PsConnectionStatus.CONNECTING,
                    errorMessage = null,
                    pinIncorrect = false
                )
                updateNotification()
            }
            is StreamStateConnected -> {
                // Re-apply mute state and active surface once connected
                streamSession?.isAudioMuted = isGameAudioMuted
                val monSv = attachedMonitorSurfaceView
                if (monSv != null && monSv.holder?.surface?.isValid == true) {
                    streamSession?.setOutputSurface(monSv.holder.surface)
                } else {
                    offscreenGrabber?.surface?.let { streamSession?.setOutputSurface(it) }
                }
                _state.value = _state.value.copy(
                    status = PsConnectionStatus.CONNECTED,
                    errorMessage = null,
                    pinIncorrect = false
                )
                updateNotification()
            }
            is StreamStateLoginPinRequest -> {
                _state.value = _state.value.copy(
                    status = PsConnectionStatus.PIN_REQUIRED,
                    pinIncorrect = state.pinIncorrect
                )
                updateNotification()
            }
            is StreamStateQuit -> {
                Log.w(TAG, "PS Remote Play quit: ${state.reason} / ${state.reasonString}")
                engine?.clearAllSubtitlesAndSyncTv()
                val msg = if (state.reason.isError) {
                    state.reasonString?.takeIf { it.isNotBlank() } ?: "การเชื่อมต่อ PS Remote Play หลุด (${state.reason})"
                } else {
                    null
                }
                _state.value = _state.value.copy(
                    status = if (msg != null) PsConnectionStatus.ERROR else PsConnectionStatus.IDLE,
                    errorMessage = msg,
                    isMonitorAttached = false
                )
                teardownSessionOnly()
                releaseLocks()
                stopForegroundCompat()
                stopSelf()
            }
            is StreamStateCreateError -> {
                Log.e(TAG, "PS Remote Play create error: ${state.error}")
                engine?.clearAllSubtitlesAndSyncTv()
                _state.value = _state.value.copy(
                    status = PsConnectionStatus.ERROR,
                    errorMessage = "เชื่อมต่อ PS ไม่สำเร็จ: ${state.error}",
                    isMonitorAttached = false
                )
                teardownSessionOnly()
                releaseLocks()
                stopForegroundCompat()
                stopSelf()
            }
            is StreamStateIdle -> {}
        }
    }

    private fun captureNextFrame(eng: HeadlessTranslationEngine) {
        val sv = attachedMonitorSurfaceView
        val skipPopups = monitorSkipPopupsProvider?.invoke() ?: false
        if (sv != null && sv.holder?.surface?.isValid == true && sv.width > 100 && sv.height > 100) {
            val copyW = if (activePerfTier == EffectivePerformanceTier.LITE) 960 else 1280
            val copyH = if (activePerfTier == EffectivePerformanceTier.LITE) 540 else 720
            val bmp = Bitmap.createBitmap(copyW, copyH, Bitmap.Config.ARGB_8888)
            try {
                PixelCopy.request(sv, bmp, { result ->
                    if (result == PixelCopy.SUCCESS) {
                        eng.processCapturedFrame(bmp, skipPopups = skipPopups)
                    } else {
                        bmp.recycle()
                    }
                }, pixelCopyHandler)
            } catch (_: Exception) {
                bmp.recycle()
            }
        } else {
            offscreenGrabber?.captureFrame { bmp ->
                if (bmp != null) {
                    eng.processCapturedFrame(bmp, skipPopups = false)
                }
            }
        }
    }

    fun captureOneShotNoteFromMonitor(onResult: (String?) -> Unit) {
        val eng = engine ?: run { onResult(null); return }
        val sv = attachedMonitorSurfaceView
        if (sv != null && sv.holder?.surface?.isValid == true && sv.width > 100 && sv.height > 100) {
            val bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
            try {
                PixelCopy.request(sv, bmp, { result ->
                    if (result == PixelCopy.SUCCESS) {
                        eng.scanOneShotNote(bmp, onResult)
                    } else {
                        bmp.recycle()
                        onResult(null)
                    }
                }, pixelCopyHandler)
            } catch (_: Exception) {
                bmp.recycle()
                onResult(null)
            }
        } else {
            offscreenGrabber?.captureFrame { bmp ->
                if (bmp != null) eng.scanOneShotNote(bmp, onResult) else onResult(null)
            }
        }
    }

    /**
     * Hot-swaps the active libchiaki MediaCodec output Surface from the offscreen EGL grabber
     * onto StreamActivity's SurfaceView with zero PS5 reconnection delay.
     */
    fun attachMonitorSurface(surfaceView: SurfaceView, skipPopupsProvider: () -> Boolean) {
        attachedMonitorSurfaceView = surfaceView
        monitorSkipPopupsProvider = skipPopupsProvider
        val sess = streamSession ?: return
        sess.attachToSurfaceView(surfaceView) {
            // When SurfaceView is destroyed, immediately swap back to offscreen grabber (NEVER pass null!)
            detachMonitorSurface(surfaceView)
        }
        val holderSurface = surfaceView.holder?.surface
        if (holderSurface != null && holderSurface.isValid) {
            sess.setOutputSurface(holderSurface)
        }
        _state.value = _state.value.copy(isMonitorAttached = true)
    }

    /**
     * Hot-swaps the active MediaCodec output Surface back to the headless OffscreenGlFrameGrabber
     * so PS5 stays connected and translating in the background after closing the monitor screen.
     */
    fun detachMonitorSurface(surfaceView: SurfaceView? = null) {
        if (surfaceView != null && attachedMonitorSurfaceView !== surfaceView) return
        attachedMonitorSurfaceView = null
        monitorSkipPopupsProvider = null
        val offSurface = offscreenGrabber?.surface
        if (offSurface != null && offSurface.isValid) {
            streamSession?.setOutputSurface(offSurface)
        }
        _state.value = _state.value.copy(isMonitorAttached = false)
    }

    fun reloadSettingsLive() {
        activePerfTier = PreSettingsRepository.resolvePerformanceTier(applicationContext)
        val cropPrefs = getSharedPreferences("ps_translator_crop", Context.MODE_PRIVATE)
        val muted = cropPrefs.getBoolean("game_audio_muted", isGameAudioMuted)
        isGameAudioMuted = muted
        streamSession?.isAudioMuted = muted
        engine?.reloadSettingsFromPrefs(syncNow = true)
        _state.value = _state.value.copy(isGameAudioMuted = muted)
        updateNotification()
    }

    fun applyGameAudioMuted(muted: Boolean) {
        isGameAudioMuted = muted
        getSharedPreferences("ps_translator_crop", Context.MODE_PRIVATE)
            .edit().putBoolean("game_audio_muted", muted).apply()
        streamSession?.isAudioMuted = muted
        _state.value = _state.value.copy(isGameAudioMuted = muted)
        updateNotification()
    }

    fun applyTranslatingPaused(paused: Boolean) {
        engine?.setTranslatingPaused(paused)
        updateNotification()
    }

    fun disconnectAndStop() {
        engine?.clearAllSubtitlesAndSyncTv()
        teardownSessionOnly()
        releaseLocks()
        _state.value = BackgroundPsSnapshot(status = PsConnectionStatus.IDLE)
        stopForegroundCompat()
        stopSelf()
    }

    private fun teardownSessionOnly() {
        mainHandler.removeCallbacks(captureLoopRunnable)
        attachedMonitorSurfaceView = null
        monitorSkipPopupsProvider = null
        streamSession?.let { sess ->
            try { sess.state.removeObserver(sessionStateObserver) } catch (_: Exception) {}
            try { sess.shutdown() } catch (_: Exception) {}
        }
        streamSession = null
        streamInput = null
        try { offscreenGrabber?.release() } catch (_: Exception) {}
        offscreenGrabber = null
        try { engine?.destroy() } catch (_: Exception) {}
        engine = null
    }

    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SUMSUB::PsBackgroundWakeLock").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "WakeLock failed: ${e.message}")
        }
        try {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "SUMSUB::PsBackgroundWifiLock").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "WifiLock failed: ${e.message}")
        }
    }

    private fun releaseLocks() {
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        wakeLock = null
        try { wifiLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        wifiLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "SUMSUB การเชื่อมต่อ PS5 เบื้องหลัง",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "แสดงสถานะการเชื่อมต่อ PS5 และแปลซับแบบเบื้องหลัง (ล็อกจอหรือพับแอปได้)"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(overrideText: String? = null): Notification {
        val snap = _state.value
        val ov = snap.overlay

        val openMainPi = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_ps_hub", true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openMonitorPi = PendingIntent.getActivity(
            this,
            11,
            Intent(this, StreamActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(StreamActivity.EXTRA_ATTACH_BACKGROUND_SERVICE, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleTtsPi = PendingIntent.getService(
            this,
            12,
            Intent(this, PsBackgroundService::class.java).apply { action = ACTION_TOGGLE_TTS },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopPi = PendingIntent.getService(
            this,
            13,
            Intent(this, PsBackgroundService::class.java).apply { action = ACTION_STOP_PS },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when (snap.status) {
            PsConnectionStatus.CONNECTED -> {
                val tvLabel = ov.connectedTvName?.let { " | TV: $it" } ?: ""
                val pauseLabel = if (ov.isTranslatingPaused) " (หยุดแปลชั่วคราว)" else ""
                "SUMSUB เชื่อมต่อ ${snap.consoleName}$tvLabel$pauseLabel"
            }
            PsConnectionStatus.CONNECTING -> "SUMSUB กำลังเชื่อมต่อ ${snap.consoleName}..."
            PsConnectionStatus.PIN_REQUIRED -> "SUMSUB กรุณากรอกรหัส PIN ของ PS"
            else -> "SUMSUB โหมดเบื้องหลัง"
        }

        val contentText = overrideText ?: when {
            ov.isTranslatingPaused -> "หยุดการแปลชั่วคราว | แตะเพื่อเปิดหน้าควบคุม PS"
            ov.subtitles.isNotEmpty() -> ov.subtitles.first().thai
            snap.status == PsConnectionStatus.CONNECTED -> "กำลังแปลเบื้องหลัง (พับแอปหรือล็อกหน้าจอได้)"
            else -> "กำลังเตรียมระบบแปลภาษา..."
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(contentText)
            .setContentIntent(openMainPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "เปิดจอมอนิเตอร์", openMonitorPi)
            .addAction(0, if (ov.isTtsEnabled) "ปิดพากย์" else "เปิดพากย์", toggleTtsPi)
            .addAction(0, "ตัดการเชื่อมต่อ", stopPi)
            .build()
    }

    private fun startForegroundWithNotification(initialText: String) {
        val notif = buildNotification(initialText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun updateNotification() {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification())
        } catch (_: Exception) {}
    }

    private fun stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Exception) {}
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep running if user swiped app from Recents while playing on TV!
        // User can disconnect cleanly anytime from Notification bar or PS Hub.
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        teardownSessionOnly()
        releaseLocks()
        serviceScope.cancel()
        pixelCopyThread.quitSafely()
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }
}
