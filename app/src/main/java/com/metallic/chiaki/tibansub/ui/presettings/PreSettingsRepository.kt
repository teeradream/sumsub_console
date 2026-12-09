package com.metallic.chiaki.tibansub.ui.presettings

import android.app.ActivityManager
import android.content.Context
import com.metallic.chiaki.common.AppStateBackupManager
import com.metallic.chiaki.common.Preferences
import com.metallic.chiaki.stream.CustomZoneStore
import com.metallic.chiaki.stream.PsBackgroundService
import com.metallic.chiaki.stream.StreamActivity

enum class EffectivePerformanceTier(
    val captureIntervalMs: Long,
    val maxGrabWidth: Int,
    val maxGrabHeight: Int,
    val disableAnimatedBg: Boolean
) {
    LITE(captureIntervalMs = 600L, maxGrabWidth = 1280, maxGrabHeight = 720, disableAnimatedBg = true),
    BALANCED(captureIntervalMs = 450L, maxGrabWidth = 1280, maxGrabHeight = 720, disableAnimatedBg = false),
    FLAGSHIP(captureIntervalMs = 350L, maxGrabWidth = 1920, maxGrabHeight = 1080, disableAnimatedBg = false)
}

/**
 * Two-way synchronized state holder reading & writing the exact same SharedPreferences keys
 * ("ps_translator_crop" + default Chiaki Preferences) used by PsBackgroundService,
 * PsCompanionHubScreen, and StreamActivity's 3-line (☰) menu.
 */
data class PreSettingsSnapshot(
    val subOverlayEnabled: Boolean = true,
    val subTextColorHex: String = "#00FF88",
    val showSpeakerNameInSub: Boolean = true,
    val subSpeakerColorMode: String = "SAME", // SAME, CUSTOM, AUTO
    val subSpeakerCustomColorHex: String = "#FFD700",
    val subFontSizeSp: Int = 26,
    val subPosition: String = "BOTTOM",
    val subVerticalPercent: Int = 15,
    val subBgEnabled: Boolean = true,
    val subBgOpacity: Int = 80,
    val subHistoryLimit: Int = 3,
    val subHoldSeconds: Int = 10,
    val popupZonesMode: Boolean = false,
    val popupDisplayMode: String = "IN_PLACE", // "IN_PLACE" (GTA 6 Auto-HUD) | "CARDS" (Custom 1-5 In-Place Frames)
    val customZoneCount: Int = 2,
    val autoHudMissionEnabled: Boolean = true,
    val popupLeftEnabled: Boolean = true,
    val popupRightEnabled: Boolean = true,
    val popupLeftVerticalPercent: Int = 8,
    val popupRightVerticalPercent: Int = 8,
    val popupLeftFontSizeSp: Int = 18,
    val popupRightFontSizeSp: Int = 18,
    val popupHoldDurationMs: Long = 5000L,
    val popupFilterHud: Boolean = true,
    val filterShortUi: Boolean = true,
    val performanceProfile: String = "AUTO", // AUTO, LITE, BALANCED, FLAGSHIP
    val ttsVoiceEnabled: Boolean = false,
    val geminiTtsEnabled: Boolean = true,
    val skipSpeakerNameInTts: Boolean = true,
    val voiceGenderMode: String = "AUTO_AI",
    val speechSpeedRate: Float = 1.25f,
    val ttsQueueMode: String = "SMART_QUEUE",
    val popupTtsEnabled: Boolean = true,
    val popupTtsMode: String = "SMART_QUEUE",
    val popupVoiceTone: String = "BRIGHT",
    val popupVolume: Float = 0.75f,
    val popupStereoPan: Boolean = false,
    val popupChime: Boolean = true,
    val gameAudioMuted: Boolean = true,
    val autoMuteBgGameAudio: Boolean = true,
    val tvCastOverlayEnabled: Boolean = true,
    val localCacheEnabled: Boolean = true,
    val activeProvider: StreamActivity.TranslationProvider = StreamActivity.TranslationProvider.GOOGLE_FREE,
    val customApiUrl: String = "",
    val providerKeys: Map<StreamActivity.TranslationProvider, String> = emptyMap(),
    val providerModels: Map<StreamActivity.TranslationProvider, String> = emptyMap(),
    val resolution: Preferences.Resolution = Preferences.Resolution.RES_720P,
    val fps: Preferences.FPS = Preferences.FPS.FPS_60,
    val codec: Preferences.Codec = Preferences.Codec.CODEC_H265,
    val onScreenControls: Boolean = false
)

class PreSettingsRepository(private val context: Context) {
    companion object {
        fun isLowEndDevice(context: Context): Boolean {
            return try {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val memInfo = ActivityManager.MemoryInfo()
                am?.getMemoryInfo(memInfo)
                val totalMemBytes = memInfo.totalMem
                (am?.isLowRamDevice == true) ||
                    (totalMemBytes in 1L..4_800_000_000L) ||
                    (Runtime.getRuntime().availableProcessors() <= 6)
            } catch (_: Exception) {
                false
            }
        }

        fun resolvePerformanceTier(context: Context, profileOverride: String? = null): EffectivePerformanceTier {
            val prefs = context.getSharedPreferences("ps_translator_crop", Context.MODE_PRIVATE)
            val saved = (profileOverride ?: prefs.getString("performance_profile", "AUTO") ?: "AUTO").uppercase()
            return when (saved) {
                "LITE" -> EffectivePerformanceTier.LITE
                "BALANCED" -> EffectivePerformanceTier.BALANCED
                "FLAGSHIP" -> EffectivePerformanceTier.FLAGSHIP
                else -> if (isLowEndDevice(context)) EffectivePerformanceTier.LITE else EffectivePerformanceTier.BALANCED
            }
        }
    }

    private val cropPrefs = context.getSharedPreferences("ps_translator_crop", Context.MODE_PRIVATE)
    private val streamPrefs = Preferences(context)

    private fun keyPrefName(provider: StreamActivity.TranslationProvider): String = when (provider) {
        StreamActivity.TranslationProvider.GEMINI -> "gemini_api_key"
        StreamActivity.TranslationProvider.GROQ -> "api_key_groq"
        StreamActivity.TranslationProvider.CEREBRAS -> "api_key_cerebras"
        StreamActivity.TranslationProvider.OPENAI -> "api_key_openai"
        StreamActivity.TranslationProvider.OPENROUTER -> "api_key_openrouter"
        StreamActivity.TranslationProvider.CUSTOM -> "api_key_custom"
        StreamActivity.TranslationProvider.GOOGLE_FREE -> ""
    }

    private fun modelPrefName(provider: StreamActivity.TranslationProvider): String =
        "api_model_${provider.name.lowercase()}"

    fun load(): PreSettingsSnapshot {
        val savedProv = cropPrefs.getString("translation_provider", null)
        val provider = try {
            if (savedProv != null) StreamActivity.TranslationProvider.valueOf(savedProv)
            else StreamActivity.TranslationProvider.GOOGLE_FREE
        } catch (_: Exception) {
            StreamActivity.TranslationProvider.GOOGLE_FREE
        }

        val keys = mutableMapOf<StreamActivity.TranslationProvider, String>()
        val models = mutableMapOf<StreamActivity.TranslationProvider, String>()
        for (p in StreamActivity.TranslationProvider.values()) {
            val kName = keyPrefName(p)
            keys[p] = if (kName.isEmpty()) "" else (cropPrefs.getString(kName, "") ?: "")
            models[p] = if (p == StreamActivity.TranslationProvider.GOOGLE_FREE) ""
            else (cropPrefs.getString(modelPrefName(p), "")?.ifBlank { p.defaultModel } ?: p.defaultModel)
        }

        val subPos = cropPrefs.getString("sub_position", "BOTTOM") ?: "BOTTOM"
        val defVert = if (subPos == "CENTER") 50 else 15

        return PreSettingsSnapshot(
            subOverlayEnabled = cropPrefs.getBoolean("sub_overlay_enabled", true),
            subTextColorHex = cropPrefs.getString("sub_text_color", "#00FF88") ?: "#00FF88",
            showSpeakerNameInSub = cropPrefs.getBoolean("show_speaker_name_in_sub", true),
            subSpeakerColorMode = cropPrefs.getString("sub_speaker_color_mode", "SAME") ?: "SAME",
            subSpeakerCustomColorHex = cropPrefs.getString("sub_speaker_custom_color", "#FFD700") ?: "#FFD700",
            subFontSizeSp = cropPrefs.getInt("sub_font_size_sp", 26).coerceIn(10, 80),
            subPosition = subPos,
            subVerticalPercent = cropPrefs.getInt("sub_vertical_percent", defVert).coerceIn(0, 100),
            subBgEnabled = cropPrefs.getBoolean("sub_bg_enabled", true),
            subBgOpacity = cropPrefs.getInt("sub_bg_opacity", 80).coerceIn(0, 100),
            subHistoryLimit = cropPrefs.getInt("sub_history_limit", 3).coerceIn(1, 3),
            subHoldSeconds = cropPrefs.getInt("sub_hold_seconds", 10).coerceIn(0, 20),
            popupZonesMode = cropPrefs.getBoolean("popup_zones_mode", false),
            popupDisplayMode = cropPrefs.getString("popup_display_mode", "IN_PLACE")
                ?.takeIf { it == "IN_PLACE" || it == "CARDS" } ?: "IN_PLACE",
            customZoneCount = CustomZoneStore.loadZones(cropPrefs).count { it.enabled },
            autoHudMissionEnabled = cropPrefs.getBoolean("auto_hud_mission_enabled", true),
            popupLeftEnabled = cropPrefs.getBoolean("popup_left_enabled", true),
            popupRightEnabled = cropPrefs.getBoolean("popup_right_enabled", true),
            popupLeftVerticalPercent = cropPrefs.getInt("popup_left_vertical_percent", 8).coerceIn(0, 100),
            popupRightVerticalPercent = cropPrefs.getInt("popup_right_vertical_percent", 8).coerceIn(0, 100),
            popupLeftFontSizeSp = cropPrefs.getInt("popup_left_font_size_sp", 18).coerceIn(10, 48),
            popupRightFontSizeSp = cropPrefs.getInt("popup_right_font_size_sp", 18).coerceIn(10, 48),
            popupHoldDurationMs = cropPrefs.getLong("popup_hold_duration_ms", 5000L),
            popupFilterHud = cropPrefs.getBoolean("popup_filter_hud", true),
            filterShortUi = cropPrefs.getBoolean("filter_short_ui", true),
            performanceProfile = cropPrefs.getString("performance_profile", "AUTO")
                ?.takeIf { it in listOf("AUTO", "LITE", "BALANCED", "FLAGSHIP") } ?: "AUTO",
            ttsVoiceEnabled = cropPrefs.getBoolean("tts_voice_enabled", false),
            geminiTtsEnabled = cropPrefs.getBoolean("gemini_tts_enabled", true),
            skipSpeakerNameInTts = cropPrefs.getBoolean("skip_speaker_name_tts", true),
            voiceGenderMode = cropPrefs.getString("voice_gender_mode", "AUTO_AI") ?: "AUTO_AI",
            speechSpeedRate = cropPrefs.getFloat("speech_speed_rate", 1.25f),
            ttsQueueMode = cropPrefs.getString("tts_queue_mode", "SMART_QUEUE") ?: "SMART_QUEUE",
            popupTtsEnabled = cropPrefs.getBoolean("popup_tts_enabled", true),
            popupTtsMode = cropPrefs.getString("popup_tts_mode", "SMART_QUEUE") ?: "SMART_QUEUE",
            popupVoiceTone = cropPrefs.getString("popup_voice_tone", "BRIGHT") ?: "BRIGHT",
            popupVolume = cropPrefs.getFloat("popup_volume", 0.75f).coerceIn(0.30f, 1.0f),
            popupStereoPan = cropPrefs.getBoolean("popup_stereo_pan", false),
            popupChime = cropPrefs.getBoolean("popup_chime", true),
            gameAudioMuted = cropPrefs.getBoolean("game_audio_muted", true),
            autoMuteBgGameAudio = cropPrefs.getBoolean("auto_mute_bg_game_audio", true),
            tvCastOverlayEnabled = cropPrefs.getBoolean("tv_cast_overlay_enabled", true),
            localCacheEnabled = cropPrefs.getBoolean("local_cache_enabled", true),
            activeProvider = provider,
            customApiUrl = cropPrefs.getString("api_custom_url", "")
                ?.ifBlank { StreamActivity.TranslationProvider.CUSTOM.defaultEndpoint }
                ?: StreamActivity.TranslationProvider.CUSTOM.defaultEndpoint,
            providerKeys = keys,
            providerModels = models,
            resolution = streamPrefs.resolution,
            fps = streamPrefs.fps,
            codec = streamPrefs.codec,
            onScreenControls = streamPrefs.onScreenControlsEnabled
        )
    }

    fun save(snapshot: PreSettingsSnapshot, notifyBackgroundService: Boolean = true) {
        val ed = cropPrefs.edit()
            .putBoolean("sub_overlay_enabled", snapshot.subOverlayEnabled)
            .putString("sub_text_color", snapshot.subTextColorHex)
            .putBoolean("show_speaker_name_in_sub", snapshot.showSpeakerNameInSub)
            .putString("sub_speaker_color_mode", snapshot.subSpeakerColorMode)
            .putString("sub_speaker_custom_color", snapshot.subSpeakerCustomColorHex)
            .putInt("sub_font_size_sp", snapshot.subFontSizeSp.coerceIn(10, 80))
            .putString("sub_position", snapshot.subPosition)
            .putInt("sub_vertical_percent", snapshot.subVerticalPercent.coerceIn(0, 100))
            .putBoolean("sub_bg_enabled", snapshot.subBgEnabled)
            .putInt("sub_bg_opacity", snapshot.subBgOpacity.coerceIn(0, 100))
            .putInt("sub_history_limit", snapshot.subHistoryLimit.coerceIn(1, 3))
            .putInt("sub_hold_seconds", snapshot.subHoldSeconds.coerceIn(0, 20))
            .putBoolean("popup_zones_mode", snapshot.popupZonesMode)
            .putString("popup_display_mode", snapshot.popupDisplayMode)
            .putBoolean("auto_hud_mission_enabled", snapshot.autoHudMissionEnabled)
            .putBoolean("popup_left_enabled", snapshot.popupLeftEnabled)
            .putBoolean("popup_right_enabled", snapshot.popupRightEnabled)
            .putInt("popup_left_vertical_percent", snapshot.popupLeftVerticalPercent.coerceIn(0, 100))
            .putInt("popup_right_vertical_percent", snapshot.popupRightVerticalPercent.coerceIn(0, 100))
            .putInt("popup_left_font_size_sp", snapshot.popupLeftFontSizeSp.coerceIn(10, 48))
            .putInt("popup_right_font_size_sp", snapshot.popupRightFontSizeSp.coerceIn(10, 48))
            .putLong("popup_hold_duration_ms", snapshot.popupHoldDurationMs)
            .putBoolean("popup_filter_hud", snapshot.popupFilterHud)
            .putBoolean("filter_short_ui", snapshot.filterShortUi)
            .putString("performance_profile", snapshot.performanceProfile)
            .putBoolean("tts_voice_enabled", snapshot.ttsVoiceEnabled)
            .putBoolean("gemini_tts_enabled", snapshot.geminiTtsEnabled)
            .putBoolean("skip_speaker_name_tts", snapshot.skipSpeakerNameInTts)
            .putString("voice_gender_mode", snapshot.voiceGenderMode)
            .putFloat("speech_speed_rate", snapshot.speechSpeedRate)
            .putString("tts_queue_mode", snapshot.ttsQueueMode)
            .putBoolean("popup_tts_enabled", snapshot.popupTtsEnabled)
            .putString("popup_tts_mode", snapshot.popupTtsMode)
            .putString("popup_voice_tone", snapshot.popupVoiceTone)
            .putFloat("popup_volume", snapshot.popupVolume.coerceIn(0.30f, 1.0f))
            .putBoolean("popup_stereo_pan", snapshot.popupStereoPan)
            .putBoolean("popup_chime", snapshot.popupChime)
            .putBoolean("game_audio_muted", snapshot.gameAudioMuted)
            .putBoolean("auto_mute_bg_game_audio", snapshot.autoMuteBgGameAudio)
            .putBoolean("tv_cast_overlay_enabled", snapshot.tvCastOverlayEnabled)
            .putBoolean("local_cache_enabled", snapshot.localCacheEnabled)
            .putString("translation_provider", snapshot.activeProvider.name)
            .putString("api_custom_url", snapshot.customApiUrl.trim())

        snapshot.providerKeys.forEach { (prov, key) ->
            val kName = keyPrefName(prov)
            if (kName.isNotEmpty()) ed.putString(kName, key.trim())
        }
        snapshot.providerModels.forEach { (prov, model) ->
            if (prov != StreamActivity.TranslationProvider.GOOGLE_FREE) {
                ed.putString(modelPrefName(prov), model.trim())
            }
        }
        ed.apply()

        streamPrefs.resolution = snapshot.resolution
        streamPrefs.fps = snapshot.fps
        streamPrefs.codec = snapshot.codec
        streamPrefs.onScreenControlsEnabled = snapshot.onScreenControls

        if (notifyBackgroundService) {
            PsBackgroundService.notifySettingsChanged()
        }
        AppStateBackupManager.autoBackupAsync(context)
    }
}
