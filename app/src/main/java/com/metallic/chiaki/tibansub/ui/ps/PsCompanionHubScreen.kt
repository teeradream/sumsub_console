package com.metallic.chiaki.tibansub.ui.ps

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VideogameAsset
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metallic.chiaki.common.DiscoveredDisplayHost
import com.metallic.chiaki.common.DisplayHost
import com.metallic.chiaki.common.ManualDisplayHost
import com.metallic.chiaki.common.Preferences
import com.metallic.chiaki.lib.DiscoveryHost
import com.metallic.chiaki.stream.BackgroundPsSnapshot
import com.metallic.chiaki.stream.PsBackgroundService
import com.metallic.chiaki.stream.PsConnectionStatus
import com.metallic.chiaki.stream.StreamActivity
import com.metallic.chiaki.stream.TranslationCacheDb
import com.metallic.chiaki.tibansub.ui.presettings.PreSettingsSnapshot
import com.metallic.chiaki.tibansub.ui.theme.*
import kotlin.math.roundToInt

private val SUB_COLOR_OPTIONS = listOf(
    "#00FF88" to "เขียว",
    "#FFD700" to "เหลือง",
    "#FFFFFF" to "ขาว",
    "#3BF0FF" to "ฟ้า",
    "#FF77D4" to "ชมพู",
    "#FF9E42" to "ส้ม"
)

/**
 * PlayStation Companion Hub Screen:
 * - Connects PS5/PS4 in background (Headless Foreground Service) without forcing Remote Play video screen
 * - Collapses PS connection box into a compact status bar once connected
 * - Clearly displays live status: PS, TV, Game Audio, Subtitles, Pause/Stop All, and Open Remote Monitor
 * - Houses the complete 3-line (☰) live settings in 4 clean sub-tabs (Subtitles, Voice, AI & Cache, Stream & System)
 * - Live TV preview boxes move in real time on TV while dragging Left/Right/Main vertical position sliders
 */
@Composable
fun PsCompanionHubScreen(
    bgState: BackgroundPsSnapshot,
    displayHosts: List<DisplayHost>,
    settings: PreSettingsSnapshot,
    cacheSentenceCount: Int,
    gameCategories: List<TranslationCacheDb.GameCategoryInfo>,
    activeGameId: String,
    isIgnoringBatteryOpt: Boolean,
    onUpdateSettings: (PreSettingsSnapshot) -> Unit,
    onConnectBackgroundHost: (DisplayHost) -> Unit,
    onWakePsHost: (DisplayHost) -> Unit,
    onDeleteManualHost: (ManualDisplayHost) -> Unit,
    onAddManualHostIp: (String) -> Unit,
    onOpenPsPairing: (String?) -> Unit,
    onOpenRemoteMonitor: () -> Unit,
    onOpenCustomZoneEditor: () -> Unit,
    onTogglePauseAll: (Boolean) -> Unit,
    onDisconnectPs: () -> Unit,
    onSubmitLoginPin: (String) -> Unit,
    onSelectActiveGame: (String) -> Unit,
    onRequestIgnoreBatteryOpt: () -> Unit,
    onBack: () -> Unit
) {
    var selectedSettingsTab by remember { mutableStateOf(0) } // 0=ซับไตเติล, 1=เสียงพากย์, 2=AI & คลังซับ, 3=โหมด & ระบบ
    var expandHostListWhenConnected by remember { mutableStateOf(false) }
    var showAddIpSheet by remember { mutableStateOf(false) }
    var manualIpInput by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf("") }

    val isConnected = bgState.status == PsConnectionStatus.CONNECTED
    val isConnecting = bgState.status == PsConnectionStatus.CONNECTING
    val isPinRequired = bgState.status == PsConnectionStatus.PIN_REQUIRED
    val ov = bgState.overlay

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top Navigation Bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0x66130A2B))
                    .border(1.dp, Color.White.copy(alpha = 0.30f), CircleShape)
                    .clickable { onBack() }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "กลับ", tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "หน้าหลัก",
                    fontFamily = TibanPromptFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = Color.White
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayStationLogoIcon(modifier = Modifier.size(24.dp, 18.dp), tint = TibanColors.AccentCyan)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "PlayStation Hub",
                    fontFamily = TibanPromptFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = Color.White
                )
            }

            Spacer(modifier = Modifier.width(64.dp))
        }

        // 1. PS CONNECTION CARD — Auto-collapses to ultra-compact strip when connected!
        if (isConnected) {
            LiquidGlassCard(
                accentRimColor = TibanColors.AccentMint,
                contentPadding = PaddingValues(12.dp)
            ) {
                // Ultra-compact Connected Strip
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { expandHostListWhenConnected = !expandHostListWhenConnected }
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(TibanColors.AccentMint)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "เชื่อมต่ออยู่: ${bgState.consoleName}",
                                fontFamily = TibanPromptFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "ทำงานเบื้องหลังได้ (พับแอป / ล็อกหน้าจอได้)",
                                fontFamily = TibanPromptFontFamily,
                                fontSize = 11.sp,
                                color = TibanColors.AccentMint
                            )
                        }
                        Icon(
                            imageVector = if (expandHostListWhenConnected) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0x44FF4D6D))
                            .border(1.dp, Color(0xAAFF7A95), CircleShape)
                            .clickable { onDisconnectPs() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, tint = Color(0xFFFFB3C1), modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "ตัดการเชื่อมต่อ",
                                fontFamily = TibanPromptFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                color = Color.White
                            )
                        }
                    }
                }

                // Clear Live Status Chips Row (PS / TV / Game Audio / Sub / Pause)
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    LiveStatusChip(
                        label = if (ov.connectedTvName != null) "TV: ${ov.connectedTvName}" else "TV: รอเชื่อม (${ov.localIp})",
                        active = ov.connectedTvName != null,
                        activeColor = TibanColors.AccentCyan,
                        icon = { Icon(Icons.Rounded.Tv, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp)) }
                    )
                    LiveStatusChip(
                        label = if (bgState.isGameAudioMuted) "เสียงเกม: ปิด" else "เสียงเกม: เปิด",
                        active = !bgState.isGameAudioMuted,
                        activeColor = TibanColors.AccentGold,
                        onClick = {
                            val nextMuted = !bgState.isGameAudioMuted
                            onUpdateSettings(settings.copy(gameAudioMuted = nextMuted))
                            PsBackgroundService.setGameAudioMuted(nextMuted)
                        },
                        icon = {
                            Icon(
                                if (bgState.isGameAudioMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    )
                    LiveStatusChip(
                        label = if (settings.subOverlayEnabled) "ซับ: เปิด" else "ซับ: ปิด",
                        active = settings.subOverlayEnabled,
                        activeColor = TibanColors.AccentMint,
                        onClick = {
                            onUpdateSettings(settings.copy(subOverlayEnabled = !settings.subOverlayEnabled))
                        },
                        icon = {
                            Icon(
                                if (settings.subOverlayEnabled) Icons.Rounded.Subtitles else Icons.Rounded.SubtitlesOff,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    )
                    LiveStatusChip(
                        label = if (settings.ttsVoiceEnabled) "พากย์: เปิด" else "พากย์: ปิด",
                        active = settings.ttsVoiceEnabled,
                        activeColor = TibanColors.AccentPink,
                        onClick = {
                            onUpdateSettings(settings.copy(ttsVoiceEnabled = !settings.ttsVoiceEnabled))
                        }
                    )
                }

                // Live Subtitle Monitor Line
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x88080416))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    val latestSub = ov.subtitles.firstOrNull()
                    if (ov.isTranslatingPaused) {
                        Text(
                            text = "หยุดแปลทั้งหมดชั่วคราว (กด 'เริ่มแปลต่อ' เพื่อทำงานต่อ)",
                            fontFamily = TibanPromptFontFamily,
                            fontSize = 12.sp,
                            color = TibanColors.AccentGold
                        )
                    } else if (latestSub != null) {
                        Column {
                            Text(
                                text = latestSub.thai,
                                fontFamily = TibanPromptFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp,
                                color = Color(0xFF00FF88),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (latestSub.english.isNotBlank() && latestSub.english != "Preview") {
                                Text(
                                    text = latestSub.english,
                                    fontFamily = TibanPromptFontFamily,
                                    fontSize = 11.sp,
                                    color = TibanColors.TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "กำลังดักอ่านซับจาก PS เบื้องหลัง... (พร้อมซิงก์ขึ้นทีวีทันที)",
                            fontFamily = TibanPromptFontFamily,
                            fontSize = 12.sp,
                            color = TibanColors.TextSecondary
                        )
                    }
                }

                // Primary Actions: Open Remote Stream Screen + Stop/Pause All Translation
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    LiquidGlassButton(
                        text = "เปิดจอรีโมท / ปรับกรอบ",
                        compact = true,
                        leadingContent = {
                            Icon(Icons.Rounded.VideogameAsset, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        },
                        onClick = onOpenRemoteMonitor,
                        modifier = Modifier.weight(1.25f)
                    )
                    LiquidGlassButton(
                        text = if (ov.isTranslatingPaused) "เริ่มแปลต่อ" else "หยุดแปลทั้งหมด",
                        primaryGlow = false,
                        compact = true,
                        leadingContent = {
                            Icon(
                                if (ov.isTranslatingPaused) Icons.Rounded.PlayArrow else Icons.Rounded.PauseCircle,
                                contentDescription = null,
                                tint = if (ov.isTranslatingPaused) TibanColors.AccentMint else TibanColors.AccentGold,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = { onTogglePauseAll(!ov.isTranslatingPaused) },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Optional expanded console switcher
                if (expandHostListWhenConnected && displayHosts.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "สลับเครื่อง PlayStation:",
                        fontFamily = TibanPromptFontFamily,
                        fontSize = 12.sp,
                        color = TibanColors.TextMuted
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    PsHostListSection(
                        displayHosts = displayHosts,
                        onConnectPsHost = {
                            expandHostListWhenConnected = false
                            onConnectBackgroundHost(it)
                        },
                        onWakePsHost = onWakePsHost,
                        onDeleteManualHost = onDeleteManualHost
                    )
                }
            }
        } else if (isConnecting) {
            LiquidGlassCard(accentRimColor = TibanColors.AccentCyan) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        CircularProgressIndicator(
                            color = TibanColors.AccentCyan,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "กำลังเชื่อมต่อ ${bgState.consoleName}...",
                                fontFamily = TibanPromptFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp,
                                color = Color.White
                            )
                            Text(
                                text = "เชื่อมต่อแบบเบื้องหลังอัตโนมัติ (ปิดเสียงเกมบนมือถือให้แล้ว)",
                                fontFamily = TibanPromptFontFamily,
                                fontSize = 11.5.sp,
                                color = TibanColors.TextSecondary
                            )
                        }
                    }
                    LiquidGlassSelectablePill(
                        label = "ยกเลิก",
                        selected = false,
                        onClick = onDisconnectPs
                    )
                }
            }
        } else {
            // Disconnected / Error state: Show Console Picker & Quick Connect
            LiquidGlassCard(accentRimColor = TibanColors.AccentCyan) {
                Text(
                    text = "เลือกเครื่อง PlayStation เพื่อเชื่อมต่อเบื้องหลัง",
                    fontFamily = TibanPromptFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = Color.White
                )
                Text(
                    text = "เชื่อมต่อได้ทันทีโดยไม่ต้องเข้าหน้ารีโมท สามารถพับแอปไปเล่นแอปอื่นหรือล็อกหน้าจอได้",
                    fontFamily = TibanPromptFontFamily,
                    fontSize = 12.sp,
                    color = TibanColors.TextSecondary
                )

                if (!bgState.errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = bgState.errorMessage,
                        fontFamily = TibanPromptFontFamily,
                        fontSize = 12.5.sp,
                        color = TibanColors.ErrorSoft
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                if (displayHosts.isEmpty()) {
                    Text(
                        text = "กำลังค้นหาเครื่อง PS5 / PS4 ในวง Wi-Fi... หรือกด 'จับคู่ใหม่ (PIN)' ด้านล่าง",
                        fontFamily = TibanPromptFontFamily,
                        fontSize = 12.5.sp,
                        color = TibanColors.TextMuted
                    )
                } else {
                    PsHostListSection(
                        displayHosts = displayHosts,
                        onConnectPsHost = onConnectBackgroundHost,
                        onWakePsHost = onWakePsHost,
                        onDeleteManualHost = onDeleteManualHost
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    LiquidGlassSelectablePill(
                        label = "จับคู่ใหม่ (PIN)",
                        selected = false,
                        leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp)) },
                        onClick = { onOpenPsPairing(displayHosts.firstOrNull()?.host) },
                        modifier = Modifier.weight(1f)
                    )
                    LiquidGlassSelectablePill(
                        label = "เพิ่ม IP เอง",
                        selected = false,
                        leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp)) },
                        onClick = { showAddIpSheet = true },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Login PIN Prompt if PS5 requires user passcode
        if (isPinRequired) {
            LiquidGlassCard(accentRimColor = TibanColors.AccentGold) {
                Text(
                    text = if (bgState.pinIncorrect) "รหัส Login PIN ไม่ถูกต้อง กรุณากรอกใหม่" else "กรุณากรอกรหัส Login PIN ของเครื่อง PlayStation",
                    fontFamily = TibanPromptFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = TibanColors.AccentGold
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it },
                    label = { Text("Login PIN (4 หลัก)", fontFamily = TibanPromptFontFamily, color = Color.White) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = TibanColors.AccentGold,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                LiquidGlassButton(
                    text = "ยืนยัน PIN",
                    compact = true,
                    enabled = pinInput.isNotBlank(),
                    onClick = {
                        onSubmitLoginPin(pinInput.trim())
                        pinInput = ""
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 2. FULL 3-LINE (☰) SETTINGS INSIDE PS HUB — 4 Clean Sub-Tabs
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            listOf("ซับไตเติล", "เสียงพากย์", "AI & คลังซับ", "โหมด & ระบบ").forEachIndexed { idx, title ->
                LiquidGlassSelectablePill(
                    label = title,
                    selected = selectedSettingsTab == idx,
                    onClick = { selectedSettingsTab = idx }
                )
            }
        }

        when (selectedSettingsTab) {
            0 -> SubtitleLiveSettingsCard(
                settings = settings,
                onUpdate = onUpdateSettings,
                onOpenCustomZoneEditor = onOpenCustomZoneEditor
            )
            1 -> VoiceLiveSettingsCard(
                settings = settings,
                onUpdate = onUpdateSettings
            )
            2 -> AiAndCacheLiveSettingsCard(
                settings = settings,
                cacheSentenceCount = cacheSentenceCount,
                gameCategories = gameCategories,
                activeGameId = activeGameId,
                onUpdate = onUpdateSettings,
                onSelectActiveGame = onSelectActiveGame
            )
            else -> SystemAndBgSettingsCard(
                settings = settings,
                bgState = bgState,
                isIgnoringBatteryOpt = isIgnoringBatteryOpt,
                onUpdate = onUpdateSettings,
                onRequestIgnoreBatteryOpt = onRequestIgnoreBatteryOpt
            )
        }

        Spacer(modifier = Modifier.height(32.dp))
    }

    LiquidGlassBottomSheet(
        visible = showAddIpSheet,
        onDismiss = { showAddIpSheet = false },
        title = "เพิ่มเลข IP เครื่อง PS5 / PS4 ด้วยตัวเอง"
    ) {
        OutlinedTextField(
            value = manualIpInput,
            onValueChange = { manualIpInput = it },
            label = { Text("IP Address (เช่น 192.168.1.25)", fontFamily = TibanPromptFontFamily, color = Color.White) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = TibanColors.AccentCyan,
                unfocusedBorderColor = Color.White.copy(alpha = 0.35f)
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        LiquidGlassButton(
            text = "บันทึก IP เครื่อง",
            enabled = manualIpInput.isNotBlank(),
            onClick = {
                onAddManualHostIp(manualIpInput.trim())
                manualIpInput = ""
                showAddIpSheet = false
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun LiveStatusChip(
    label: String,
    active: Boolean,
    activeColor: Color,
    onClick: (() -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (active) activeColor.copy(alpha = 0.25f) else Color(0x55120A28))
            .border(
                1.dp,
                if (active) activeColor.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.25f),
                CircleShape
            )
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        if (icon != null) {
            icon()
            Spacer(modifier = Modifier.width(5.dp))
        }
        Text(
            text = label,
            fontFamily = TibanPromptFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.5.sp,
            color = Color.White
        )
    }
}

@Composable
private fun PsHostListSection(
    displayHosts: List<DisplayHost>,
    onConnectPsHost: (DisplayHost) -> Unit,
    onWakePsHost: (DisplayHost) -> Unit,
    onDeleteManualHost: (ManualDisplayHost) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        displayHosts.forEach { host ->
            val isStandby = (host as? DiscoveredDisplayHost)?.discoveredHost?.state == DiscoveryHost.State.STANDBY
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0x550C0620))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                    .clickable { onConnectPsHost(host) }
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${host.name ?: "PlayStation"} (${if (host.isPS5) "PS5" else "PS4"})",
                        fontFamily = TibanPromptFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = Color.White
                    )
                    Text(
                        text = "IP: ${host.host} | ${if (host.isRegistered) "จับคู่ถาวรแล้ว" else "ยังไม่จับคู่"}",
                        fontFamily = TibanPromptFontFamily,
                        fontSize = 11.5.sp,
                        color = TibanColors.TextMuted
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isStandby && host.isRegistered) {
                        LiquidGlassSelectablePill(label = "ปลุก", selected = false, onClick = { onWakePsHost(host) })
                    }
                    if (host is ManualDisplayHost) {
                        LiquidGlassSelectablePill(label = "ลบ", selected = false, onClick = { onDeleteManualHost(host) })
                    }
                    LiquidGlassSelectablePill(
                        label = if (host.isRegistered) "เชื่อมต่อ" else "จับคู่",
                        selected = true,
                        onClick = { onConnectPsHost(host) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SubtitleLiveSettingsCard(
    settings: PreSettingsSnapshot,
    onUpdate: (PreSettingsSnapshot) -> Unit,
    onOpenCustomZoneEditor: () -> Unit
) {
    LiquidGlassCard(accentRimColor = TibanColors.AccentCyan) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "ตั้งค่าซับไตเติล & การแปลทับ",
                fontFamily = TibanPromptFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = Color.White,
                modifier = Modifier.weight(1f)
            )
            SettingInfoIconButton(
                title = "การตั้งค่าซับไตเติลแบบเรียลไทม์",
                detail = "การปรับทุกอย่างในหน้านี้จะซิงก์ไปแสดงผลสดบนทั้งหน้าจอมือถือและแอป SUMSUB TV ทันทีโดยไม่ต้องรีสตาร์ตสตรีม"
            )
        }
        Spacer(modifier = Modifier.height(12.dp))

        // GROUP 1: Main Subtitle Size & Position
        LiquidGlassSettingGroup(
            title = "ซับหลัก — ขนาด & ตำแหน่ง",
            accentColor = TibanColors.AccentCyan,
            infoDetail = "ปรับเปิด-ปิดซับบทสนทนาหลัก ขนาดตัวอักษร และความสูงของกล่องซับหลักบนหน้าจอทีวีและมือถือ"
        ) {
            LiquidGlassToggleRow(
                title = "เปิดแสดงซับไตเติลหลัก",
                infoDetail = "เปิดหรือปิดการแสดงแถบซับไตเติลบทสนทนาหลักที่ด้านล่างของหน้าจอทีวีและมือถือ หากปิดไว้ ระบบจะยังคงเสียงพากย์หรือการแปลทับ HUD ได้ตามปกติ",
                checked = settings.subOverlayEnabled,
                onCheckedChange = { onUpdate(settings.copy(subOverlayEnabled = it)) }
            )

            LiquidGlassSectionDivider()

            SettingLabelWithInfo(
                text = "ขนาดฟอนต์ซับหลัก: ${settings.subFontSizeSp} sp",
                infoTitle = "ขนาดฟอนต์ซับหลัก",
                infoDetail = "ปรับขนาดตัวอักษรของซับบทสนทนาหลัก (10–80 sp) เลือกค่าด่วนหรือเลื่อนแถบได้ตามระยะการนั่งดูทีวี แนะนำ 26–34 sp สำหรับทีวี 55–65 นิ้ว"
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                listOf(20, 26, 34, 44).forEach { sz ->
                    LiquidGlassSelectablePill(
                        label = "${sz}sp",
                        selected = settings.subFontSizeSp == sz,
                        onClick = { onUpdate(settings.copy(subFontSizeSp = sz)) }
                    )
                }
            }
            Slider(
                value = settings.subFontSizeSp.toFloat(),
                onValueChange = { onUpdate(settings.copy(subFontSizeSp = it.roundToInt().coerceIn(10, 80))) },
                valueRange = 10f..80f,
                colors = SliderDefaults.colors(thumbColor = TibanColors.AccentPink, activeTrackColor = TibanColors.AccentCyan)
            )

            LiquidGlassSectionDivider()

            SettingLabelWithInfo(
                text = "ตำแหน่งความสูงซับหลัก: ${settings.subVerticalPercent}%",
                infoTitle = "ตำแหน่งความสูงซับหลัก (ขึ้น–ลง)",
                infoDetail = "เลื่อนแถบเพื่อขยับกล่องซับหลักขึ้นหรือลงให้พอดีกับตำแหน่งซับภาษาอังกฤษในเกม ขณะเลื่อนจะส่งกล่องตัวอย่างไปแสดงบนทีวีแบบสดๆ ให้จัดวางได้เป๊ะ",
                color = TibanColors.AccentCyan
            )
            Slider(
                value = settings.subVerticalPercent.toFloat(),
                onValueChange = { raw ->
                    val pct = raw.roundToInt().coerceIn(0, 100)
                    onUpdate(settings.copy(subVerticalPercent = pct))
                    PsBackgroundService.previewMainSubVertical(pct)
                },
                valueRange = 0f..100f,
                colors = SliderDefaults.colors(thumbColor = TibanColors.AccentCyan, activeTrackColor = TibanColors.AccentMint)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // GROUP 2: Subtitle Text Color & Character Name
        LiquidGlassSettingGroup(
            title = "สีซับ & ชื่อตัวละคร",
            accentColor = TibanColors.AccentGold,
            infoDetail = "กำหนดสีตัวอักษรซับหลัก เปิดหรือปิดการแสดงชื่อตัวละครหน้าประโยค และเลือกโหมดสีชื่อผู้พูด"
        ) {
            SettingLabelWithInfo(
                text = "สีข้อความซับหลัก",
                infoDetail = "เลือกสีตัวอักษรของบทพูดหลักให้ตัดกับฉากของเกมและอ่านสบายตาที่สุด",
                tint = TibanColors.AccentGold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                SUB_COLOR_OPTIONS.forEach { (hex, label) ->
                    LiquidGlassSelectablePill(
                        label = label,
                        selected = settings.subTextColorHex.equals(hex, ignoreCase = true),
                        onClick = { onUpdate(settings.copy(subTextColorHex = hex)) }
                    )
                }
            }

            LiquidGlassSectionDivider()

            LiquidGlassToggleRow(
                title = "แสดงชื่อตัวละครหน้าซับหลัก",
                infoDetail = "เปิดไว้เพื่อแสดงชื่อผู้พูดหน้าประโยค เช่น 'เจสัน: ...' หรือ 'ลูเซีย: ...' เพื่อให้ง่ายต่อการติดตามว่าใครกำลังพูด หากปิดจะซ่อนชื่อตัวละครออกให้เหลือเฉพาะบทพูดล้วนๆ (แยกอิสระจากการข้ามชื่อตัวละครตอนพากย์เสียง TTS)",
                checked = settings.showSpeakerNameInSub,
                onCheckedChange = { onUpdate(settings.copy(showSpeakerNameInSub = it)) }
            )

            if (settings.showSpeakerNameInSub) {
                Spacer(modifier = Modifier.height(6.dp))
                SettingLabelWithInfo(
                    text = "โหมดสีชื่อตัวละคร",
                    infoDetail = "สีเดียวกับซับ: ใช้สีเดียวกับบทพูด • กำหนดเอง: เลือกสีชื่อผู้พูดเองทุกตัวละคร • แยกสีอัตโนมัติ 0ms: ระบบสุ่มสีประจำตัวให้แต่ละตัวละครไม่ซ้ำกันอัตโนมัติ",
                    tint = TibanColors.AccentGold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    listOf("SAME" to "สีเดียวกับซับ", "CUSTOM" to "กำหนดเอง", "AUTO" to "แยกสีอัตโนมัติ 0ms").forEach { (mode, label) ->
                        LiquidGlassSelectablePill(
                            label = label,
                            selected = settings.subSpeakerColorMode == mode,
                            onClick = { onUpdate(settings.copy(subSpeakerColorMode = mode)) }
                        )
                    }
                }
                if (settings.subSpeakerColorMode == "CUSTOM") {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        SUB_COLOR_OPTIONS.forEach { (hex, label) ->
                            LiquidGlassSelectablePill(
                                label = label,
                                selected = settings.subSpeakerCustomColorHex.equals(hex, ignoreCase = true),
                                onClick = { onUpdate(settings.copy(subSpeakerCustomColorHex = hex)) }
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // GROUP 3: Background, History & Duration
        LiquidGlassSettingGroup(
            title = "พื้นหลัง & ระยะเวลาแสดงซับหลัก",
            accentColor = TibanColors.AccentMint,
            infoDetail = "ปรับความทึบของแถบพื้นหลังหลังตัวอักษร จำนวนบรรทัดย้อนหลัง และเวลาที่จะให้ซับหายไปอัตโนมัติ"
        ) {
            LiquidGlassToggleRow(
                title = "พื้นหลังซับไตเติล (${settings.subBgOpacity}%)",
                infoDetail = "เปิดแถบสีดำโปร่งแสงหลังข้อความซับหลักเพื่อบังซับอังกฤษเดิมและช่วยให้อ่านชัดในฉากสว่าง ปรับความทึบได้ตั้งแต่ 0% ถึง 100%",
                checked = settings.subBgEnabled,
                onCheckedChange = { onUpdate(settings.copy(subBgEnabled = it)) }
            )
            if (settings.subBgEnabled) {
                Slider(
                    value = settings.subBgOpacity.toFloat(),
                    onValueChange = { onUpdate(settings.copy(subBgOpacity = it.roundToInt().coerceIn(0, 100))) },
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(thumbColor = TibanColors.AccentPink, activeTrackColor = TibanColors.AccentCyan)
                )
            }

            LiquidGlassSectionDivider()

            SettingLabelWithInfo(
                text = "จำนวนบรรทัดซับย้อนหลัง: ${settings.subHistoryLimit} บรรทัด",
                infoTitle = "จำนวนบรรทัดซับย้อนหลัง",
                infoDetail = "เลือกว่าจะให้แสดงบทพูดย้อนหลังพร้อมกันกี่ประโยค (1 บรรทัด = สะอาดเหมือนหนัง, 2–3 บรรทัด = อ่านทวนประโยคก่อนหน้าได้ทันเวลาตัวละครพูดเร็ว)",
                tint = TibanColors.AccentMint
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1, 2, 3).forEach { lines ->
                    LiquidGlassSelectablePill(
                        label = "$lines บรรทัด",
                        selected = settings.subHistoryLimit == lines,
                        onClick = { onUpdate(settings.copy(subHistoryLimit = lines)) }
                    )
                }
            }

            LiquidGlassSectionDivider()

            SettingLabelWithInfo(
                text = "เวลาแสดงซับหลัก: ${if (settings.subHoldSeconds <= 0) "ค้างตลอด" else "${settings.subHoldSeconds} วินาที"}",
                infoTitle = "เวลาแสดงซับหลักบนจอ",
                infoDetail = "กำหนดระยะเวลาที่ซับหลักจะค้างอยู่บนหน้าจอก่อนจางหายไปเมื่อไม่มีบทพูดใหม่ หากเลือก 'ค้างตลอด' ซับจะอยู่จนกว่าจะมีประโยคใหม่เข้ามาแทนที่",
                tint = TibanColors.AccentMint
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf(3, 5, 8, 12, 0).forEach { sec ->
                    LiquidGlassSelectablePill(
                        label = if (sec == 0) "ค้างตลอด" else "$sec วิ",
                        selected = settings.subHoldSeconds == sec,
                        onClick = { onUpdate(settings.copy(subHoldSeconds = sec)) }
                    )
                }
            }
            Slider(
                value = settings.subHoldSeconds.toFloat(),
                onValueChange = { onUpdate(settings.copy(subHoldSeconds = it.roundToInt().coerceIn(0, 20))) },
                valueRange = 0f..20f,
                colors = SliderDefaults.colors(thumbColor = TibanColors.AccentPink, activeTrackColor = TibanColors.AccentCyan)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // GROUP 4: In-Place HUD / Custom 1-5 Zones
        LiquidGlassSettingGroup(
            title = "โหมดแปลทับ HUD (GTA 6 / กำหนดกรอบเอง)",
            accentColor = TibanColors.AccentPink,
            infoDetail = "เลือกสลับได้ตลอดระหว่าง 'โหมด GTA 6 (แปลทับอัตโนมัติ)' ที่ตรวจจับมือถือ คำแนะนำซ้าย แผนที่ และภารกิจให้อัตโนมัติ หรือ 'เกมทั่วไป (กำหนดกรอบ 1–5 กรอบ)' ที่คุณลากกรอบเองได้สูงสุด 5 จุดแล้วแปลทับลงบนข้อความจริงเหมือนโหมด GTA 6"
        ) {
            LiquidGlassToggleRow(
                title = "เปิดแปลทับ HUD / คำแนะนำ / มือถือในเกม",
                infoDetail = "เปิดระบบแปลทับลงบนข้อความ HUD, ข้อความมือถือ, การ์ดคำแนะนำ, หรือพื้นที่กรอบที่กำหนดเอง แยกจากการแปลซับบทสนทนาหลักด้านล่าง",
                checked = settings.popupZonesMode,
                onCheckedChange = { onUpdate(settings.copy(popupZonesMode = it)) }
            )

            LiquidGlassSectionDivider()

            SettingLabelWithInfo(
                text = "เลือกโหมดการแปลทับ",
                infoDetail = "• โหมด GTA 6 (แปลทับอัตโนมัติ): สแกนหามือถือที่ตัวละครถือ คำแนะนำมุมซ้าย การ์ดแผนที่ และภารกิจล่างอัตโนมัติ พร้อมกันปุ่มกดและร้านค้า\n• เกมทั่วไป (กำหนดกรอบ 1–5 กรอบ): ลากกำหนดจุดที่ต้องการแปลเองได้สูงสุด 5 กรอบในหน้ารีโมท แล้วระบบจะแปลทับเนียนๆ ดูดสีพื้นหลังและปรับขนาดฟอนต์ให้พอดีข้อความต้นฉบับอัตโนมัติ",
                tint = TibanColors.AccentPink
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                LiquidGlassSelectablePill(
                    label = "โหมด GTA 6 (อัตโนมัติ)",
                    selected = settings.popupDisplayMode == "IN_PLACE",
                    onClick = { onUpdate(settings.copy(popupDisplayMode = "IN_PLACE", popupZonesMode = true)) },
                    modifier = Modifier.weight(1f)
                )
                LiquidGlassSelectablePill(
                    label = "เกมทั่วไป (1–5 กรอบ)",
                    selected = settings.popupDisplayMode == "CARDS",
                    onClick = { onUpdate(settings.copy(popupDisplayMode = "CARDS", popupZonesMode = true)) },
                    modifier = Modifier.weight(1f)
                )
            }

            if (settings.popupDisplayMode == "IN_PLACE") {
                LiquidGlassSectionDivider()
                SettingLabelWithInfo(
                    text = "โซนอัตโนมัติในโหมด GTA 6",
                    infoTitle = "โหมด GTA 6 (แปลทับแบบ Google Lens)",
                    infoDetail = "ระบบจะแปลทับพอดีกรอบข้อความต้นฉบับ ดูดสีพื้นหลังจริงและเอียงตามจอมือถือที่ตัวละครถือ โดยแปลเฉพาะ มือถือที่ถือ / ข้อความขวาล่าง / คำแนะนำซ้าย / การ์ดแผนที่เมื่อชี้จุด และคัดปุ่มกดกับแถบเมนูร้านค้าออกให้อัตโนมัติ",
                    color = TibanColors.AccentCyan
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    LiquidGlassSelectablePill(
                        label = if (settings.popupLeftEnabled) "ซ้าย: เปิด" else "ซ้าย: ปิด",
                        selected = settings.popupLeftEnabled,
                        onClick = { onUpdate(settings.copy(popupLeftEnabled = !settings.popupLeftEnabled)) },
                        modifier = Modifier.weight(1f)
                    )
                    LiquidGlassSelectablePill(
                        label = if (settings.popupRightEnabled) "มือถือ: เปิด" else "มือถือ: ปิด",
                        selected = settings.popupRightEnabled,
                        onClick = { onUpdate(settings.copy(popupRightEnabled = !settings.popupRightEnabled)) },
                        modifier = Modifier.weight(1f)
                    )
                    LiquidGlassSelectablePill(
                        label = if (settings.autoHudMissionEnabled) "แผนที่/ภารกิจ: เปิด" else "แผนที่/ภารกิจ: ปิด",
                        selected = settings.autoHudMissionEnabled,
                        onClick = { onUpdate(settings.copy(autoHudMissionEnabled = !settings.autoHudMissionEnabled)) },
                        modifier = Modifier.weight(1f)
                    )
                }

                LiquidGlassSectionDivider()

                val holdSec = (settings.popupHoldDurationMs / 1000L).toInt().coerceIn(2, 15)
                SettingLabelWithInfo(
                    text = "เวลาโชว์คำแนะนำฝั่งซ้าย: $holdSec วินาที",
                    infoTitle = "เวลาโชว์คำแนะนำฝั่งซ้าย (โหมด GTA 6)",
                    infoDetail = "ปรับเวลาค้างของข้อความคำแนะนำมุมซ้ายบนได้ตั้งแต่ 2 ถึง 15 วินาที ส่วนข้อความอื่นที่แปลทับ (มือถือ, การ์ดแผนที่, ภารกิจล่าง) จะหายไปทันทีเมื่อไม่เจอข้อความนั้นบนหน้าจอแล้ว เพื่อไม่ให้บังเกม",
                    color = TibanColors.AccentCyan
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(3000L to "3 วิ", 5000L to "5 วิ", 8000L to "8 วิ", 12000L to "12 วิ").forEach { (ms, label) ->
                        LiquidGlassSelectablePill(
                            label = label,
                            selected = settings.popupHoldDurationMs == ms,
                            onClick = { onUpdate(settings.copy(popupHoldDurationMs = ms)) }
                        )
                    }
                }
                Slider(
                    value = holdSec.toFloat(),
                    onValueChange = { raw ->
                        val sec = raw.roundToInt().coerceIn(2, 15)
                        onUpdate(settings.copy(popupHoldDurationMs = sec * 1000L))
                    },
                    valueRange = 2f..15f,
                    steps = 12,
                    colors = SliderDefaults.colors(
                        thumbColor = TibanColors.AccentCyan,
                        activeTrackColor = TibanColors.AccentMint
                    )
                )

                Spacer(modifier = Modifier.height(4.dp))
                LiquidGlassSelectablePill(
                    label = "ทดสอบตัวอย่างโหมด GTA 6 บนทีวีสด",
                    selected = false,
                    onClick = { PsBackgroundService.previewInPlaceSample() },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LiquidGlassSectionDivider()

                // Custom 1..5 In-Place Frames Summary & Remote Editor Launcher
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x2A00E5FF))
                        .border(1.dp, TibanColors.AccentCyan.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "กรอบแปลทับที่ใช้งานอยู่",
                                fontFamily = TibanPromptFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = Color.White
                            )
                            SettingInfoIconButton(
                                title = "โหมดกำหนดกรอบแปลทับเอง (1–5 กรอบ)",
                                detail = "เพิ่มและวางกรอบได้ 1 ถึง 5 จุดบนหน้าจอเกมในหน้ารีโมท ระบบจะแปลทับลงบนข้อความต้นฉบับโดยตรง (คล้ายโหมด GTA 6) พร้อมดูดสีพื้นหลังจริงและปรับขนาดตัวอักษรให้พอดีกรอบต้นฉบับอัตโนมัติ โดยไม่เด้งเป็นกล่องซ้าย-ขวาแยกต่างหาก"
                            )
                        }
                        Text(
                            text = "แปลทับตรงตำแหน่งจริง • ดูดสีพื้นหลังและขนาดฟอนต์อัตโนมัติ",
                            fontFamily = TibanPromptFontFamily,
                            fontSize = 11.sp,
                            color = TibanColors.TextSecondary,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0x4400E5FF))
                            .border(1.dp, TibanColors.AccentCyan, CircleShape)
                            .padding(horizontal = 11.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "ใช้ไป ${settings.customZoneCount} / 5 กรอบ",
                            fontFamily = TibanPromptFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                            color = TibanColors.AccentCyan
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                LiquidGlassButton(
                    text = "ตั้งค่ากรอบในหน้ารีโมท (ใช้ไป ${settings.customZoneCount} / 5 กรอบ)",
                    primaryGlow = true,
                    compact = true,
                    onClick = onOpenCustomZoneEditor,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // GROUP 5: Smart Text Filters
        LiquidGlassSettingGroup(
            title = "ตัวกรองข้อความอัจฉริยะ",
            accentColor = TibanColors.AccentCyan,
            infoDetail = "คัดกรองคำสั้นๆ ปุ่มกด และป้ายฉาก 3D ออกเพื่อลดการแปลมั่วและประหยัดโควต้า AI"
        ) {
            LiquidGlassToggleRow(
                title = "กรองข้อความ UI สั้นๆ / ปุ่มกดในซับหลัก",
                infoDetail = "คัดกรองข้อความสั้นๆ ที่ไม่ใช่บทสนทนา เช่น ชื่อปุ่มกด ตัวเลข หรือไอคอนเมนู ออกจากกรอบอ่านซับหลัก เพื่อไม่ให้แปลมั่วเวลาเปิดเมนูเกม",
                checked = settings.filterShortUi,
                onCheckedChange = { onUpdate(settings.copy(filterShortUi = it)) }
            )
            LiquidGlassSectionDivider()
            LiquidGlassToggleRow(
                title = "กรองป้ายฉาก 3D และ HUD สั้นๆ (Anti-3D Sign)",
                infoDetail = "ตรวจสอบความนิ่งของพิกัดข้อความติดต่อกัน 2 เฟรมและเช็กแนวบรรทัด เพื่อป้องกันไม่ให้ระบบไปแปลป้ายถนน ป้ายร้านค้า หรือตัวอักษรตามฉาก 3D ขณะหมุนกล้อง",
                checked = settings.popupFilterHud,
                onCheckedChange = { onUpdate(settings.copy(popupFilterHud = it)) }
            )
        }
    }
}

@Composable
private fun VoiceLiveSettingsCard(
    settings: PreSettingsSnapshot,
    onUpdate: (PreSettingsSnapshot) -> Unit
) {
    LiquidGlassCard(accentRimColor = TibanColors.AccentPink) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "ตั้งค่าเสียงพากย์ไทย & เสียงเกม",
                fontFamily = TibanPromptFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = Color.White,
                modifier = Modifier.weight(1f)
            )
            SettingInfoIconButton(
                title = "ระบบพากย์ไทยอัตโนมัติ (TTS)",
                detail = "รองรับทั้งเสียงอ่านมาตรฐานบนเครื่อง Android และเสียง AI ธรรมชาติจาก Gemini TTS พร้อมโหมดแยกคิวเสียงไม่ให้บทพูดหลักและข้อความแจ้งเตือนทับกัน",
                tint = TibanColors.AccentPink
            )
        }
        Spacer(modifier = Modifier.height(12.dp))

        // GROUP 1: Main TTS & Game Audio
        LiquidGlassSettingGroup(
            title = "เสียงพากย์ซับหลัก & เสียงเกม",
            accentColor = TibanColors.AccentPink,
            infoDetail = "ควบคุมการเปิด-ปิดเสียงพากย์บทสนทนาหลัก การปิดเสียงเกมบนมือถือ และตัวเลือกเสียง AI ธรรมชาติ"
        ) {
            LiquidGlassToggleRow(
                title = "เปิดเสียงพากย์ไทยอัตโนมัติ (TTS)",
                infoDetail = "อ่านออกเสียงซับไทยบทสนทนาหลักอัตโนมัติทันทีที่แปลเสร็จ ช่วยให้ฟังเนื้อเรื่องได้โดยไม่ต้องละสายตาจากการเล่นเกม",
                checked = settings.ttsVoiceEnabled,
                onCheckedChange = { onUpdate(settings.copy(ttsVoiceEnabled = it)) }
            )
            LiquidGlassSectionDivider()
            LiquidGlassToggleRow(
                title = "ปิดเสียงเกมบนมือถือ",
                infoDetail = "แนะนำให้เปิดไว้เมื่อเล่นเกมบนทีวี เพื่อป้องกันเสียงเกมจากมือถือดังซ้อนกับเสียงทีวี โดยจะปล่อยให้ดังเฉพาะเสียงพากย์ไทยจากมือถือเท่านั้น",
                checked = settings.gameAudioMuted,
                onCheckedChange = { muted ->
                    onUpdate(settings.copy(gameAudioMuted = muted))
                    PsBackgroundService.setGameAudioMuted(muted)
                }
            )
            LiquidGlassSectionDivider()
            LiquidGlassToggleRow(
                title = "ใช้เสียง AI ธรรมชาติ (Gemini TTS)",
                infoDetail = "เมื่อใส่คีย์ Gemini API ระบบจะใช้เสียงพากย์ AI ที่ใสและมีอารมณ์สมจริงกว่าเสียงหุ่นยนต์ทั่วไป (หากไม่ได้ใส่คีย์หรือโควต้าหมดจะสลับไปใช้เสียงเครื่อง Android อัตโนมัติ)",
                checked = settings.geminiTtsEnabled,
                onCheckedChange = { onUpdate(settings.copy(geminiTtsEnabled = it)) }
            )
            LiquidGlassSectionDivider()
            LiquidGlassToggleRow(
                title = "ข้ามการอ่านชื่อตัวละครตอนพากย์",
                infoDetail = "เปิดไว้เพื่อให้เสียงพากย์อ่านเฉพาะบทพูดโดยไม่อ่านชื่อตัวละครนำหน้า เช่น ไม่อ่านคำว่า 'เจสัน:' ช่วยให้ฟังเป็นธรรมชาติเหมือนดูหนังพากย์ไทย (ไม่กระทบการแสดงชื่อตัวละครบนหน้าจอซับ)",
                checked = settings.skipSpeakerNameInTts,
                onCheckedChange = { onUpdate(settings.copy(skipSpeakerNameInTts = it)) }
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // GROUP 2: Gender, Speed & Queue
        LiquidGlassSettingGroup(
            title = "เพศเสียง ความเร็ว & คิวเสียงพูด",
            accentColor = TibanColors.AccentCyan,
            infoDetail = "ปรับบุคลิกเสียงพากย์ ความเร็วในการพูด และวิธีจัดการคิวเมื่อตัวละครพูดต่อกันเร็วๆ"
        ) {
            SettingLabelWithInfo(
                text = "เพศเสียงพากย์",
                infoDetail = "• อัตโนมัติ AI: เลือกเสียงชาย/หญิงตามชื่อตัวละครที่พูดให้อัตโนมัติ\n• หญิง / ชาย: ล็อกใช้เสียงเพศที่เลือกตลอดทั้งเกม"
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("AUTO_AI" to "อัตโนมัติ AI", "FEMALE" to "หญิง", "MALE" to "ชาย").forEach { (mode, label) ->
                    LiquidGlassSelectablePill(
                        label = label,
                        selected = settings.voiceGenderMode == mode,
                        onClick = { onUpdate(settings.copy(voiceGenderMode = mode)) }
                    )
                }
            }

            LiquidGlassSectionDivider()

            SettingLabelWithInfo(
                text = "ความเร็วเสียงพากย์",
                infoDetail = "ปรับความเร็วในการอ่านพากย์ไทย แนะนำ 1.25x เพื่อให้เสียงอ่านตามจังหวะบทพูดในเกมแอ็กชันได้ทัน"
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1.0f to "ปกติ 1.0x", 1.25f to "เร็ว 1.25x", 1.55f to "เร็วมาก 1.55x").forEach { (rate, label) ->
                    LiquidGlassSelectablePill(
                        label = label,
                        selected = kotlin.math.abs(settings.speechSpeedRate - rate) < 0.1f,
                        onClick = { onUpdate(settings.copy(speechSpeedRate = rate)) }
                    )
                }
            }

            LiquidGlassSectionDivider()

            SettingLabelWithInfo(
                text = "โหมดคิวเสียงพูด",
                infoDetail = "• อัจฉริยะ (แนะนำ): รอประโยคสั้นให้จบแต่ข้ามประโยคเก่าที่ค้างนานเกินไป\n• รอคิวทั้งหมด: อ่านทุกประโยคเรียงตามลำดับไม่ข้าม\n• ตัดแทรกทันที: หยุดประโยคเก่าทันทีแล้วอ่านประโยคใหม่สุด"
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf("SMART_QUEUE" to "อัจฉริยะ", "QUEUE_ALL" to "รอคิวทั้งหมด", "FLUSH_IMMEDIATE" to "ตัดแทรกทันที").forEach { (mode, label) ->
                    LiquidGlassSelectablePill(
                        label = label,
                        selected = settings.ttsQueueMode == mode,
                        onClick = { onUpdate(settings.copy(ttsQueueMode = mode)) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // GROUP 3: HUD / Overlay TTS
        LiquidGlassSettingGroup(
            title = "เสียงอ่านข้อความแปลทับ (HUD / กรอบ)",
            accentColor = TibanColors.AccentGold,
            infoDetail = "ปรับแต่งเสียงอ่านสำหรับข้อความคำแนะนำ มือถือในเกม หรือกรอบแปลทับ 1–5 กรอบ"
        ) {
            LiquidGlassToggleRow(
                title = "อ่านออกเสียงข้อความแปลทับ HUD",
                infoDetail = "เปิดเพื่อให้อ่านออกเสียงข้อความจากคำแนะนำ มือถือในเกม หรือกรอบแปลทับที่กำหนดเอง หากปิดไว้จะแสดงเฉพาะข้อความแปลทับบนหน้าจอ",
                checked = settings.popupTtsEnabled,
                onCheckedChange = { onUpdate(settings.copy(popupTtsEnabled = it)) }
            )
            LiquidGlassSectionDivider()
            LiquidGlassToggleRow(
                title = "เสียงกระดิ่งแจ้งเตือนก่อนอ่าน",
                infoDetail = "เล่นเสียงกระดิ่งเบาๆ ก่อนเริ่มอ่านข้อความแจ้งเตือนหรือข้อความมือถือ เพื่อแยกความต่างจากบทสนทนาหลัก",
                checked = settings.popupChime,
                onCheckedChange = { onUpdate(settings.copy(popupChime = it)) }
            )
            LiquidGlassSectionDivider()
            LiquidGlassToggleRow(
                title = "แยกเสียงซ้าย–ขวา (Stereo Pan)",
                infoDetail = "เมื่อใส่หูฟัง ระบบจะแพนเสียงคำแนะนำฝั่งซ้ายออกหูซ้าย และข้อความมือถือฝั่งขวาออกหูขวา",
                checked = settings.popupStereoPan,
                onCheckedChange = { onUpdate(settings.copy(popupStereoPan = it)) }
            )
            LiquidGlassSectionDivider()
            SettingLabelWithInfo(
                text = "โทนเสียงอ่าน HUD",
                infoDetail = "ปรับระดับความสูงต่ำของโทนเสียงอ่าน HUD ให้ฟังแยกจากเสียงพากย์ตัวละครหลักได้ง่ายขึ้น",
                tint = TibanColors.AccentGold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("BRIGHT" to "เสียงใส", "NORMAL" to "เสียงปกติ", "DEEP" to "เสียงทุ้ม").forEach { (tone, label) ->
                    LiquidGlassSelectablePill(
                        label = label,
                        selected = settings.popupVoiceTone == tone,
                        onClick = { onUpdate(settings.copy(popupVoiceTone = tone)) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AiAndCacheLiveSettingsCard(
    settings: PreSettingsSnapshot,
    cacheSentenceCount: Int,
    gameCategories: List<TranslationCacheDb.GameCategoryInfo>,
    activeGameId: String,
    onUpdate: (PreSettingsSnapshot) -> Unit,
    onSelectActiveGame: (String) -> Unit
) {
    LiquidGlassCard(accentRimColor = TibanColors.AccentCyan) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "ตั้งค่า AI แปลภาษา & คลังซับ 0ms",
                fontFamily = TibanPromptFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = Color.White,
                modifier = Modifier.weight(1f)
            )
            SettingInfoIconButton(
                title = "การทำงานร่วมกันระหว่างคลังซับ 0ms และ AI",
                detail = "ระบบจะค้นหาประโยคจากคลังซับออฟไลน์ในเครื่องก่อน (เร็ว 0ms ฟรี ไม่เสียโควต้า) หากเป็นประโยคใหม่ที่ยังไม่มีในคลังจึงจะส่งไปให้ค่าย AI ที่คุณเลือกแปลและบันทึกเก็บลงคลังอัตโนมัติ"
            )
        }
        Spacer(modifier = Modifier.height(12.dp))

        // GROUP 1: Offline Cache & Game Category
        LiquidGlassSettingGroup(
            title = "คลังซับออฟไลน์ 0ms & หมวดเกม",
            accentColor = TibanColors.AccentMint,
            infoDetail = "ฐานข้อมูลซับแปลล่วงหน้าในเครื่อง (รวม GTA 6 รีมาสเตอร์ AI กว่า 40,000 ประโยค) ช่วยให้ซับขึ้นทันที 0ms และแปลได้แม่นยำตรงเนื้อเรื่อง"
        ) {
            LiquidGlassToggleRow(
                title = "เปิดคลังซับออฟไลน์ 0ms (%,d ประโยค)".format(cacheSentenceCount),
                infoDetail = "ค้นหาคำแปลจากฐานข้อมูลในเครื่องก่อนส่งไปหา AI ช่วยให้ซับขึ้นทันทีแบบ 0ms แม่นยำเป็นธรรมชาติ และประหยัดโควต้า API Key ได้อย่างมาก",
                checked = settings.localCacheEnabled,
                onCheckedChange = { onUpdate(settings.copy(localCacheEnabled = it)) }
            )

            LiquidGlassSectionDivider()

            SettingLabelWithInfo(
                text = "หมวดเกมที่ใช้งาน",
                infoDetail = "เลือกหมวดเกมที่กำลังเล่นเพื่อให้ค้นหาซับจากคลังของเกมนั้นโดยเฉพาะ หรือเลือก 'ทุกเกม' เพื่อค้นหาจากทุกคลังพร้อมกัน",
                tint = TibanColors.AccentMint
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                LiquidGlassSelectablePill(
                    label = "ทุกเกม",
                    selected = activeGameId == TranslationCacheDb.ALL_GAMES_ID,
                    onClick = { onSelectActiveGame(TranslationCacheDb.ALL_GAMES_ID) }
                )
                gameCategories.forEach { cat ->
                    LiquidGlassSelectablePill(
                        label = cat.gameName,
                        selected = activeGameId == cat.gameId,
                        onClick = { onSelectActiveGame(cat.gameId) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // GROUP 2: AI Provider & API Key
        LiquidGlassSettingGroup(
            title = "ค่าย AI แปลภาษา & API Key",
            accentColor = TibanColors.AccentCyan,
            infoDetail = "เลือกค่าย AI สำหรับแปลประโยคใหม่ที่ยังไม่มีในคลัง: Google Free ใช้งานได้ทันทีไม่ต้องใส่คีย์ ส่วน Gemini / Groq / Cerebras / OpenAI / OpenRouter แปลเป็นธรรมชาติระดับหนังและเข้าใจคำสแลงเกมได้ดีกว่า"
        ) {
            SettingLabelWithInfo(
                text = "เลือกค่าย AI ที่ใช้งาน",
                infoDetail = "แตะเลือกค่าย AI ที่ต้องการ (รองรับ 7 ค่าย) สำหรับค่ายที่ต้องใช้ API Key ให้กรอกคีย์และชื่อโมเดลด้านล่าง ระบบจะบันทึกให้อัตโนมัติ"
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                StreamActivity.TranslationProvider.values().forEach { prov ->
                    LiquidGlassSelectablePill(
                        label = prov.displayName,
                        selected = settings.activeProvider == prov,
                        onClick = { onUpdate(settings.copy(activeProvider = prov)) }
                    )
                }
            }

            val selectedProv = settings.activeProvider
            if (selectedProv != StreamActivity.TranslationProvider.GOOGLE_FREE) {
                LiquidGlassSectionDivider()
                OutlinedTextField(
                    value = settings.providerKeys[selectedProv] ?: "",
                    onValueChange = { newKey ->
                        val next = settings.providerKeys.toMutableMap()
                        next[selectedProv] = newKey
                        onUpdate(settings.copy(providerKeys = next))
                    },
                    label = { Text(selectedProv.keyLabel, fontFamily = TibanPromptFontFamily, color = Color.White) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = TibanColors.AccentCyan,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = settings.providerModels[selectedProv] ?: selectedProv.defaultModel,
                    onValueChange = { newModel ->
                        val next = settings.providerModels.toMutableMap()
                        next[selectedProv] = newModel
                        onUpdate(settings.copy(providerModels = next))
                    },
                    label = { Text("ชื่อโมเดล AI", fontFamily = TibanPromptFontFamily, color = Color.White) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = TibanColors.AccentCyan,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun SystemAndBgSettingsCard(
    settings: PreSettingsSnapshot,
    bgState: BackgroundPsSnapshot,
    isIgnoringBatteryOpt: Boolean,
    onUpdate: (PreSettingsSnapshot) -> Unit,
    onRequestIgnoreBatteryOpt: () -> Unit
) {
    LiquidGlassCard(accentRimColor = TibanColors.AccentMint) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "โหมดเบื้องหลัง, ซิงก์ทีวี & คุณภาพสตรีม",
                fontFamily = TibanPromptFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = Color.White,
                modifier = Modifier.weight(1f)
            )
            SettingInfoIconButton(
                title = "โหมดเบื้องหลัง & การซิงก์ทีวี",
                detail = "จัดการการส่งซับลอยขึ้นทีวีผ่าน Wi-Fi วงเดียวกัน การทำงานเมื่อล็อกหน้าจอมือถือ และความละเอียดสตรีมจาก PlayStation",
                tint = TibanColors.AccentMint
            )
        }
        Spacer(modifier = Modifier.height(12.dp))

        // GROUP 1: TV Sync & Background Mode
        LiquidGlassSettingGroup(
            title = "ซิงก์ทีวี & การทำงานเบื้องหลัง",
            accentColor = TibanColors.AccentMint,
            infoDetail = "เชื่อมต่อกับแอป SUMSUB TV บน Samsung TV หรือ Android TV (พอร์ต 8791) และควบคุมเสียงเกมเมื่อพับหน้าจอ"
        ) {
            LiquidGlassToggleRow(
                title = "ส่งซับลอยขึ้นทีวีอัตโนมัติ (พอร์ต 8791)",
                subtitle = if (bgState.overlay.connectedTvName != null) {
                    "เชื่อมต่ออยู่: ${bgState.overlay.connectedTvName} (${bgState.overlay.localIp})"
                } else {
                    "IP มือถือ: ${bgState.overlay.localIp}"
                },
                infoDetail = "เปิดเซิร์ฟเวอร์ในวง Wi-Fi เดียวกันเพื่อให้แอป SUMSUB TV บนทีวี Samsung หรือ Android TV ดึงซับหลักและคำแปลทับไปลอยบนหน้าจอทีวีแบบเรียลไทม์",
                checked = settings.tvCastOverlayEnabled,
                onCheckedChange = { onUpdate(settings.copy(tvCastOverlayEnabled = it)) }
            )

            LiquidGlassSectionDivider()

            LiquidGlassToggleRow(
                title = "ปิดเสียงเกมอัตโนมัติเมื่อเชื่อมเบื้องหลัง",
                infoDetail = "ปิดเสียงเกมบนมือถือโดยอัตโนมัติเมื่อเชื่อมต่อแบบเบื้องหลัง เพื่อป้องกันเสียงเกมตีกับแอปอื่นเวลาพับหน้าจอไปเล่น LINE, YouTube หรือ TikTok",
                checked = settings.autoMuteBgGameAudio,
                onCheckedChange = { onUpdate(settings.copy(autoMuteBgGameAudio = it)) }
            )

            LiquidGlassSectionDivider()

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (isIgnoringBatteryOpt) Color(0x3328FFA5) else Color(0x33FFB86C))
                    .border(
                        1.dp,
                        if (isIgnoringBatteryOpt) TibanColors.AccentMint.copy(alpha = 0.6f) else TibanColors.AccentGold.copy(alpha = 0.7f),
                        RoundedCornerShape(14.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        Icons.Rounded.BatteryChargingFull,
                        contentDescription = null,
                        tint = if (isIgnoringBatteryOpt) TibanColors.AccentMint else TibanColors.AccentGold,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (isIgnoringBatteryOpt) "ปลดล็อกแบตเบื้องหลังแล้ว" else "ปลดล็อกแบตเบื้องหลัง",
                            fontFamily = TibanPromptFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = Color.White,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        SettingInfoIconButton(
                            title = "การปลดล็อกประหยัดพลังงานเบื้องหลัง",
                            detail = "แนะนำให้อนุญาตเพื่อป้องกันระบบ Android ตัดการเชื่อมต่อ Wi-Fi หรือหยุดการทำงานของซับแปลอัตโนมัติเมื่อล็อกหน้าจอมือถือวางไว้ข้างทีวีเป็นเวลานาน",
                            tint = if (isIgnoringBatteryOpt) TibanColors.AccentMint else TibanColors.AccentGold
                        )
                    }
                }
                if (!isIgnoringBatteryOpt) {
                    Spacer(modifier = Modifier.width(8.dp))
                    LiquidGlassSelectablePill(
                        label = "อนุญาต",
                        selected = true,
                        onClick = onRequestIgnoreBatteryOpt
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // GROUP 2: Performance Profile
        LiquidGlassSettingGroup(
            title = "โปรไฟล์ประสิทธิภาพเครื่อง",
            accentColor = TibanColors.AccentCyan,
            infoDetail = "• อัตโนมัติ: ปรับเป็นโหมดประหยัดเครื่องให้อัตโนมัติบนเครื่อง RAM ≤ 4GB\n• ประหยัดเครื่อง (A14): จับภาพ 720p ทุก 0.6 วิ ข้ามเฟรมนิ่ง และปิดอนิเมชันพื้นหลัง 60fps เพื่อลดความร้อนและอาการกระตุก\n• สมดุล: จับภาพ 720p ทุก 0.45 วิ\n• เร็วสุด (เรือธง): จับภาพ 1080p ทุก 0.35 วิ เหมาะกับชิปเรือธง"
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf(
                    "AUTO" to "อัตโนมัติ",
                    "LITE" to "ประหยัดเครื่อง (A14)",
                    "BALANCED" to "สมดุล",
                    "FLAGSHIP" to "เร็วสุด (เรือธง)"
                ).forEach { (prof, label) ->
                    LiquidGlassSelectablePill(
                        label = label,
                        selected = settings.performanceProfile == prof,
                        onClick = { onUpdate(settings.copy(performanceProfile = prof)) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // GROUP 3: PS Stream Quality
        LiquidGlassSettingGroup(
            title = "คุณภาพสตรีม PS5 / PS4",
            accentColor = TibanColors.AccentGold,
            infoDetail = "กำหนดความละเอียด เฟรมเรต และโคเดกของภาพที่ดึงมาจาก PlayStation เพื่อใช้อ่านซับ แนะนำ 720p @ 30 FPS (H.265) เพื่อประหยัดแบตและลดความร้อนในโหมดเบื้องหลัง"
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                Preferences.Resolution.values().forEach { res ->
                    LiquidGlassSelectablePill(
                        label = res.value,
                        selected = settings.resolution == res,
                        onClick = { onUpdate(settings.copy(resolution = res)) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                Preferences.FPS.values().forEach { fpsItem ->
                    LiquidGlassSelectablePill(
                        label = "${fpsItem.value} FPS",
                        selected = settings.fps == fpsItem,
                        onClick = { onUpdate(settings.copy(fps = fpsItem)) }
                    )
                }
                Preferences.Codec.values().forEach { cItem ->
                    LiquidGlassSelectablePill(
                        label = cItem.value.uppercase(),
                        selected = settings.codec == cItem,
                        onClick = { onUpdate(settings.copy(codec = cItem)) }
                    )
                }
            }
        }
    }
}
