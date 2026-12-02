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
                onUpdate = onUpdateSettings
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
    onUpdate: (PreSettingsSnapshot) -> Unit
) {
    LiquidGlassCard(accentRimColor = TibanColors.AccentCyan) {
        Text(
            text = "ปรับแต่งซับไตเติล & ตำแหน่งกรอบ (ซิงก์สดขึ้นทีวี)",
            fontFamily = TibanPromptFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            color = Color.White
        )
        Spacer(modifier = Modifier.height(6.dp))

        LiquidGlassToggleRow(
            title = "เปิดแสดงซับไตเติลหลัก",
            checked = settings.subOverlayEnabled,
            onCheckedChange = { onUpdate(settings.copy(subOverlayEnabled = it)) }
        )

        // Font Size
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "ขนาดฟอนต์ซับหลัก: ${settings.subFontSizeSp} sp",
            fontFamily = TibanPromptFontFamily,
            fontSize = 13.sp,
            color = TibanColors.TextSecondary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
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

        // Main Subtitle Vertical Position (LIVE TV PREVIEW!)
        Text(
            text = "ตำแหน่งความสูงซับหลัก (ขึ้น–ลง): ${settings.subVerticalPercent}% (ขยับเห็นบนทีวีสด)",
            fontFamily = TibanPromptFontFamily,
            fontSize = 13.sp,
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

        // Subtitle Color
        Text(
            text = "สีข้อความซับหลัก:",
            fontFamily = TibanPromptFontFamily,
            fontSize = 13.sp,
            color = TibanColors.TextSecondary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            SUB_COLOR_OPTIONS.forEach { (hex, label) ->
                LiquidGlassSelectablePill(
                    label = label,
                    selected = settings.subTextColorHex.equals(hex, ignoreCase = true),
                    onClick = { onUpdate(settings.copy(subTextColorHex = hex)) }
                )
            }
        }

        // Speaker Name Color Mode
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "สีชื่อตัวละคร:",
            fontFamily = TibanPromptFontFamily,
            fontSize = 13.sp,
            color = TibanColors.TextSecondary
        )
        Spacer(modifier = Modifier.height(4.dp))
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

        // Background & Opacity
        Spacer(modifier = Modifier.height(8.dp))
        LiquidGlassToggleRow(
            title = "พื้นหลังซับไตเติล (ความโปร่งแสง ${settings.subBgOpacity}%)",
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

        // History Lines
        Text(
            text = "จำนวนบรรทัดซับย้อนหลัง: ${settings.subHistoryLimit} บรรทัด",
            fontFamily = TibanPromptFontFamily,
            fontSize = 13.sp,
            color = TibanColors.TextSecondary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1, 2, 3).forEach { lines ->
                LiquidGlassSelectablePill(
                    label = "$lines บรรทัด",
                    selected = settings.subHistoryLimit == lines,
                    onClick = { onUpdate(settings.copy(subHistoryLimit = lines)) }
                )
            }
        }

        // Main Subtitle Hold Duration (Seconds)
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "เวลาแสดงซับหลัก: ${if (settings.subHoldSeconds <= 0) "ค้างตลอด (จนกว่ามีประโยคใหม่)" else "${settings.subHoldSeconds} วินาที"}",
            fontFamily = TibanPromptFontFamily,
            fontSize = 13.sp,
            color = TibanColors.TextSecondary
        )
        Spacer(modifier = Modifier.height(4.dp))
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

        // GTA 6 Auto In-Place Overlay Mode vs General Games Manual Left/Right Cards
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "โหมดแปล HUD อัตโนมัติ (เฉพาะ GTA 6 / เกมทั่วไป)",
            fontFamily = TibanPromptFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            color = TibanColors.AccentPink
        )
        LiquidGlassToggleRow(
            title = "เปิดแปล HUD / คำแนะนำ / มือถือในเกม",
            subtitle = "เลือกสลับได้ตลอดระหว่าง โหมด GTA 6 (แปลทับประโยคจริง) หรือ เกมทั่วไป (การ์ดซ้าย–ขวา)",
            checked = settings.popupZonesMode,
            onCheckedChange = { onUpdate(settings.copy(popupZonesMode = it)) }
        )

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "เลือกโหมดเกม (สลับได้ทันที):",
            fontFamily = TibanPromptFontFamily,
            fontSize = 12.5.sp,
            color = TibanColors.TextSecondary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            LiquidGlassSelectablePill(
                label = "โหมด GTA 6 (แปลทับ)",
                selected = settings.popupDisplayMode == "IN_PLACE",
                onClick = { onUpdate(settings.copy(popupDisplayMode = "IN_PLACE", popupZonesMode = true)) },
                modifier = Modifier.weight(1f)
            )
            LiquidGlassSelectablePill(
                label = "เกมทั่วไป (การ์ดซ้าย–ขวา)",
                selected = settings.popupDisplayMode == "CARDS",
                onClick = { onUpdate(settings.copy(popupDisplayMode = "CARDS", popupZonesMode = true)) },
                modifier = Modifier.weight(1f)
            )
        }

        if (settings.popupDisplayMode == "IN_PLACE") {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "โหมด GTA 6 (แปลทับแบบ Google Lens): แปะทับพอดีกรอบ ดูดสีพื้นหลังจริงและเอียงตามจอมือถือ — แปลเฉพาะ มือถือที่ถือ / ข้อความขวาล่าง / คำแนะนำซ้าย / การ์ดแผนที่เมื่อชี้จุด (ไม่แปลปุ่มกดและแถบเมนู)",
                fontFamily = TibanPromptFontFamily,
                fontSize = 11.5.sp,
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
            Spacer(modifier = Modifier.height(8.dp))
            LiquidGlassSelectablePill(
                label = "ทดสอบตัวอย่างโหมด GTA 6 บนทีวีสด",
                selected = false,
                onClick = { PsBackgroundService.previewInPlaceSample() },
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 2.dp)) {
                LiquidGlassSelectablePill(
                    label = if (settings.popupLeftEnabled) "กล่องซ้าย: เปิด" else "กล่องซ้าย: ปิด",
                    selected = settings.popupLeftEnabled,
                    onClick = { onUpdate(settings.copy(popupLeftEnabled = !settings.popupLeftEnabled)) },
                    modifier = Modifier.weight(1f)
                )
                LiquidGlassSelectablePill(
                    label = if (settings.popupRightEnabled) "กล่องขวา: เปิด" else "กล่องขวา: ปิด",
                    selected = settings.popupRightEnabled,
                    onClick = { onUpdate(settings.copy(popupRightEnabled = !settings.popupRightEnabled)) },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "ขนาดฟอนต์กล่องซ้าย: ${settings.popupLeftFontSizeSp} sp",
                    fontFamily = TibanPromptFontFamily,
                    fontSize = 12.5.sp,
                    color = TibanColors.AccentCyan
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LiquidGlassSelectablePill(
                        label = "- ลด",
                        selected = false,
                        onClick = {
                            val sz = (settings.popupLeftFontSizeSp - 2).coerceIn(10, 48)
                            onUpdate(settings.copy(popupLeftFontSizeSp = sz))
                            PsBackgroundService.previewPopupStyle(StreamActivity.PopupSide.LEFT, fontSizeSp = sz)
                        }
                    )
                    LiquidGlassSelectablePill(
                        label = "+ เพิ่ม",
                        selected = false,
                        onClick = {
                            val sz = (settings.popupLeftFontSizeSp + 2).coerceIn(10, 48)
                            onUpdate(settings.copy(popupLeftFontSizeSp = sz))
                            PsBackgroundService.previewPopupStyle(StreamActivity.PopupSide.LEFT, fontSizeSp = sz)
                        }
                    )
                }
            }
            Slider(
                value = settings.popupLeftFontSizeSp.toFloat(),
                onValueChange = { raw ->
                    val sz = raw.roundToInt().coerceIn(10, 48)
                    onUpdate(settings.copy(popupLeftFontSizeSp = sz))
                    PsBackgroundService.previewPopupStyle(StreamActivity.PopupSide.LEFT, fontSizeSp = sz)
                },
                valueRange = 10f..48f,
                colors = SliderDefaults.colors(thumbColor = TibanColors.AccentCyan, activeTrackColor = TibanColors.AccentMint)
            )

            Text(
                text = "ตำแหน่งกล่องซ้าย (ขึ้น–ลง): ${settings.popupLeftVerticalPercent}% (โชว์ตัวอย่างบนทีวีขณะเลื่อน)",
                fontFamily = TibanPromptFontFamily,
                fontSize = 12.5.sp,
                color = TibanColors.AccentCyan
            )
            Slider(
                value = settings.popupLeftVerticalPercent.toFloat(),
                onValueChange = { raw ->
                    val pct = raw.roundToInt().coerceIn(0, 100)
                    onUpdate(settings.copy(popupLeftVerticalPercent = pct))
                    PsBackgroundService.previewPopupVertical(StreamActivity.PopupSide.LEFT, pct)
                },
                valueRange = 0f..100f,
                colors = SliderDefaults.colors(thumbColor = TibanColors.AccentCyan, activeTrackColor = TibanColors.AccentMint)
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "ขนาดฟอนต์กล่องขวา: ${settings.popupRightFontSizeSp} sp",
                    fontFamily = TibanPromptFontFamily,
                    fontSize = 12.5.sp,
                    color = TibanColors.AccentPink
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LiquidGlassSelectablePill(
                        label = "- ลด",
                        selected = false,
                        onClick = {
                            val sz = (settings.popupRightFontSizeSp - 2).coerceIn(10, 48)
                            onUpdate(settings.copy(popupRightFontSizeSp = sz))
                            PsBackgroundService.previewPopupStyle(StreamActivity.PopupSide.RIGHT, fontSizeSp = sz)
                        }
                    )
                    LiquidGlassSelectablePill(
                        label = "+ เพิ่ม",
                        selected = false,
                        onClick = {
                            val sz = (settings.popupRightFontSizeSp + 2).coerceIn(10, 48)
                            onUpdate(settings.copy(popupRightFontSizeSp = sz))
                            PsBackgroundService.previewPopupStyle(StreamActivity.PopupSide.RIGHT, fontSizeSp = sz)
                        }
                    )
                }
            }
            Slider(
                value = settings.popupRightFontSizeSp.toFloat(),
                onValueChange = { raw ->
                    val sz = raw.roundToInt().coerceIn(10, 48)
                    onUpdate(settings.copy(popupRightFontSizeSp = sz))
                    PsBackgroundService.previewPopupStyle(StreamActivity.PopupSide.RIGHT, fontSizeSp = sz)
                },
                valueRange = 10f..48f,
                colors = SliderDefaults.colors(thumbColor = TibanColors.AccentPink, activeTrackColor = TibanColors.AccentCyan)
            )

            Text(
                text = "ตำแหน่งกล่องขวา (ขึ้น–ลง): ${settings.popupRightVerticalPercent}% (โชว์ตัวอย่างบนทีวีขณะเลื่อน)",
                fontFamily = TibanPromptFontFamily,
                fontSize = 12.5.sp,
                color = TibanColors.AccentPink
            )
            Slider(
                value = settings.popupRightVerticalPercent.toFloat(),
                onValueChange = { raw ->
                    val pct = raw.roundToInt().coerceIn(0, 100)
                    onUpdate(settings.copy(popupRightVerticalPercent = pct))
                    PsBackgroundService.previewPopupVertical(StreamActivity.PopupSide.RIGHT, pct)
                },
                valueRange = 0f..100f,
                colors = SliderDefaults.colors(thumbColor = TibanColors.AccentPink, activeTrackColor = TibanColors.AccentCyan)
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        val isInPlaceMode = settings.popupDisplayMode == "IN_PLACE"
        val holdSec = (settings.popupHoldDurationMs / 1000L).toInt().coerceIn(2, 15)
        Text(
            text = if (isInPlaceMode) {
                "เวลาโชว์คำแนะนำฝั่งซ้าย (โหมด GTA 6): $holdSec วินาที"
            } else {
                "เวลาค้างกล่องป๊อปอัป: $holdSec วินาที"
            },
            fontFamily = TibanPromptFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 12.5.sp,
            color = if (isInPlaceMode) TibanColors.AccentCyan else TibanColors.TextSecondary
        )
        if (isInPlaceMode) {
            Text(
                text = "ส่วนอื่นที่แปลทับ (มือถือ / การ์ดแผนที่ / ภารกิจ) จะหายไปทันทีเมื่อไม่เจอข้อความนั้นแล้ว",
                fontFamily = TibanPromptFontFamily,
                fontSize = 11.sp,
                color = TibanColors.TextSecondary
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(3000L to "3 วิ", 5000L to "5 วิ", 8000L to "8 วิ", 12000L to "12 วิ").forEach { (ms, label) ->
                LiquidGlassSelectablePill(
                    label = label,
                    selected = settings.popupHoldDurationMs == ms,
                    onClick = { onUpdate(settings.copy(popupHoldDurationMs = ms)) }
                )
            }
        }
        if (isInPlaceMode) {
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
        }

        Spacer(modifier = Modifier.height(6.dp))
        LiquidGlassToggleRow(
            title = "กรองข้อความ UI สั้นๆ / ปุ่มกดในซับหลัก",
            checked = settings.filterShortUi,
            onCheckedChange = { onUpdate(settings.copy(filterShortUi = it)) }
        )
        LiquidGlassToggleRow(
            title = "กรองป้ายฉาก 3D และ HUD สั้นๆ (Anti-3D Sign)",
            subtitle = "เช็กพิกัดนิ่ง 2 เฟรมเพื่อกันไม่ให้แปลป้ายถนนหรือป้ายร้านในเกม",
            checked = settings.popupFilterHud,
            onCheckedChange = { onUpdate(settings.copy(popupFilterHud = it)) }
        )
    }
}

@Composable
private fun VoiceLiveSettingsCard(
    settings: PreSettingsSnapshot,
    onUpdate: (PreSettingsSnapshot) -> Unit
) {
    LiquidGlassCard(accentRimColor = TibanColors.AccentPink) {
        Text(
            text = "การออกเสียงพากย์ไทย & เสียงเกม",
            fontFamily = TibanPromptFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            color = Color.White
        )
        Spacer(modifier = Modifier.height(6.dp))

        LiquidGlassToggleRow(
            title = "เปิดเสียงพากย์ไทยอัตโนมัติ (TTS)",
            checked = settings.ttsVoiceEnabled,
            onCheckedChange = { onUpdate(settings.copy(ttsVoiceEnabled = it)) }
        )
        LiquidGlassToggleRow(
            title = "ปิดเสียงเกมบนมือถือ (แนะนำเมื่อเล่นบนทีวี)",
            checked = settings.gameAudioMuted,
            onCheckedChange = { muted ->
                onUpdate(settings.copy(gameAudioMuted = muted))
                PsBackgroundService.setGameAudioMuted(muted)
            }
        )
        LiquidGlassToggleRow(
            title = "ใช้เสียง AI ธรรมชาติ (Gemini TTS เมื่อใส่คีย์ Gemini)",
            checked = settings.geminiTtsEnabled,
            onCheckedChange = { onUpdate(settings.copy(geminiTtsEnabled = it)) }
        )
        LiquidGlassToggleRow(
            title = "ข้ามการอ่านชื่อตัวละครหน้าประโยค",
            checked = settings.skipSpeakerNameInTts,
            onCheckedChange = { onUpdate(settings.copy(skipSpeakerNameInTts = it)) }
        )

        Spacer(modifier = Modifier.height(8.dp))
        Text(text = "เพศเสียงพากย์:", fontFamily = TibanPromptFontFamily, fontSize = 13.sp, color = TibanColors.TextSecondary)
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("AUTO_AI" to "อัตโนมัติ AI", "FEMALE" to "หญิง", "MALE" to "ชาย").forEach { (mode, label) ->
                LiquidGlassSelectablePill(
                    label = label,
                    selected = settings.voiceGenderMode == mode,
                    onClick = { onUpdate(settings.copy(voiceGenderMode = mode)) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(text = "ความเร็วเสียงพากย์:", fontFamily = TibanPromptFontFamily, fontSize = 13.sp, color = TibanColors.TextSecondary)
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1.0f to "ปกติ 1.0x", 1.25f to "เร็ว 1.25x", 1.55f to "เร็วมาก 1.55x").forEach { (rate, label) ->
                LiquidGlassSelectablePill(
                    label = label,
                    selected = kotlin.math.abs(settings.speechSpeedRate - rate) < 0.1f,
                    onClick = { onUpdate(settings.copy(speechSpeedRate = rate)) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(text = "โหมดคิวเสียงพูด:", fontFamily = TibanPromptFontFamily, fontSize = 13.sp, color = TibanColors.TextSecondary)
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            listOf("SMART_QUEUE" to "อัจฉริยะ", "QUEUE_ALL" to "รอคิวทั้งหมด", "FLUSH_IMMEDIATE" to "ตัดแทรกทันที").forEach { (mode, label) ->
                LiquidGlassSelectablePill(
                    label = label,
                    selected = settings.ttsQueueMode == mode,
                    onClick = { onUpdate(settings.copy(ttsQueueMode = mode)) }
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(text = "เสียงอ่านกล่องป๊อปอัปซ้าย–ขวา:", fontFamily = TibanPromptFontFamily, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TibanColors.AccentCyan)
        LiquidGlassToggleRow(
            title = "อ่านออกเสียงป๊อปอัปซ้าย/ขวา",
            checked = settings.popupTtsEnabled,
            onCheckedChange = { onUpdate(settings.copy(popupTtsEnabled = it)) }
        )
        LiquidGlassToggleRow(
            title = "เสียงกระดิ่งแจ้งเตือนก่อนอ่านป๊อปอัป",
            checked = settings.popupChime,
            onCheckedChange = { onUpdate(settings.copy(popupChime = it)) }
        )
        LiquidGlassToggleRow(
            title = "แยกเสียงซ้าย–ขวา (Stereo Pan)",
            checked = settings.popupStereoPan,
            onCheckedChange = { onUpdate(settings.copy(popupStereoPan = it)) }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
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
        Text(
            text = "ค่าย AI แปลภาษา & คลังซับ 0ms",
            fontFamily = TibanPromptFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            color = Color.White
        )
        Spacer(modifier = Modifier.height(6.dp))

        LiquidGlassToggleRow(
            title = "เปิดคลังซับออฟไลน์ 0ms",
            subtitle = "พร้อมใช้ %,d ประโยคในเครื่อง".format(cacheSentenceCount),
            checked = settings.localCacheEnabled,
            onCheckedChange = { onUpdate(settings.copy(localCacheEnabled = it)) }
        )

        Spacer(modifier = Modifier.height(6.dp))
        Text(text = "หมวดเกมที่ใช้งาน:", fontFamily = TibanPromptFontFamily, fontSize = 13.sp, color = TibanColors.TextSecondary)
        Spacer(modifier = Modifier.height(4.dp))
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

        Spacer(modifier = Modifier.height(10.dp))
        Text(text = "ค่าย AI แปลภาษา:", fontFamily = TibanPromptFontFamily, fontSize = 13.sp, color = TibanColors.TextSecondary)
        Spacer(modifier = Modifier.height(4.dp))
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
            Spacer(modifier = Modifier.height(10.dp))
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

@Composable
private fun SystemAndBgSettingsCard(
    settings: PreSettingsSnapshot,
    bgState: BackgroundPsSnapshot,
    isIgnoringBatteryOpt: Boolean,
    onUpdate: (PreSettingsSnapshot) -> Unit,
    onRequestIgnoreBatteryOpt: () -> Unit
) {
    LiquidGlassCard(accentRimColor = TibanColors.AccentMint) {
        Text(
            text = "โหมดเบื้องหลัง, ซิงก์ทีวี & คุณภาพสตรีม PS",
            fontFamily = TibanPromptFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            color = Color.White
        )
        Spacer(modifier = Modifier.height(6.dp))

        LiquidGlassToggleRow(
            title = "ส่งซับลอยขึ้นทีวีอัตโนมัติ (พอร์ต 8791)",
            subtitle = if (bgState.overlay.connectedTvName != null) {
                "เชื่อมต่ออยู่: ${bgState.overlay.connectedTvName} (IP: ${bgState.overlay.localIp})"
            } else {
                "เปิดแอป SUMSUB TV บนทีวี Samsung / Android TV (IP: ${bgState.overlay.localIp})"
            },
            checked = settings.tvCastOverlayEnabled,
            onCheckedChange = { onUpdate(settings.copy(tvCastOverlayEnabled = it)) }
        )

        LiquidGlassToggleRow(
            title = "ปิดเสียงเกมบนมือถืออัตโนมัติเมื่อเชื่อมเบื้องหลัง",
            subtitle = "กันเสียงเกมตีกับแอปอื่นเวลาพับจอไปเล่น LINE / YouTube / TikTok",
            checked = settings.autoMuteBgGameAudio,
            onCheckedChange = { onUpdate(settings.copy(autoMuteBgGameAudio = it)) }
        )

        LiquidGlassToggleRow(
            title = "แสดงปุ่มจอยสัมผัสเมื่อเข้าหน้าสตรีมรีโมท",
            checked = settings.onScreenControls,
            onCheckedChange = { onUpdate(settings.copy(onScreenControls = it)) }
        )

        Spacer(modifier = Modifier.height(8.dp))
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
                Column {
                    Text(
                        text = if (isIgnoringBatteryOpt) "ปลดล็อกแบตเบื้องหลังแล้ว" else "แนะนำ: ปลดล็อกแบตเบื้องหลัง",
                        fontFamily = TibanPromptFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = Color.White
                    )
                    Text(
                        text = if (isIgnoringBatteryOpt) "ล็อกหน้าจอมือถือวางไว้ข้างทีวีได้ไม่หลุด" else "กดอนุญาตเพื่อกัน Android ตัดเน็ตเวลาล็อกจอนาน",
                        fontFamily = TibanPromptFontFamily,
                        fontSize = 11.sp,
                        color = TibanColors.TextSecondary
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

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "โปรไฟล์ประสิทธิภาพเครื่อง (แก้กระตุกสำหรับรุ่นเริ่มต้น เช่น Galaxy A14):",
            fontFamily = TibanPromptFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            color = TibanColors.AccentCyan
        )
        Spacer(modifier = Modifier.height(5.dp))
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
        Text(
            text = when (settings.performanceProfile) {
                "LITE" -> "ประหยัดเครื่อง: จับภาพ 720p ทุก 0.6 วิ • ข้ามเฟรมนิ่ง • ปิดอนิเมชันพื้นหลัง 60fps"
                "FLAGSHIP" -> "เร็วสุด: จับภาพ 1080p ทุก 0.35 วิ • เหมาะกับชิปเรือธง (S24/S25/S26)"
                "BALANCED" -> "สมดุล: จับภาพ 720p ทุก 0.45 วิ • ข้ามเฟรมนิ่งอัตโนมัติ"
                else -> "อัตโนมัติ: ปรับเป็นโหมดประหยัดเครื่องให้อัตโนมัติบนเครื่อง RAM ≤ 4GB"
            },
            fontFamily = TibanPromptFontFamily,
            fontSize = 11.sp,
            color = TibanColors.TextMuted,
            modifier = Modifier.padding(top = 4.dp)
        )

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "คุณภาพสตรีม PS5 / PS4 (แนะนำ 540p หรือ 720p @ 30 FPS เพื่อประหยัดแบต):",
            fontFamily = TibanPromptFontFamily,
            fontSize = 12.5.sp,
            color = TibanColors.TextSecondary
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Preferences.Resolution.values().forEach { res ->
                LiquidGlassSelectablePill(
                    label = res.value,
                    selected = settings.resolution == res,
                    onClick = { onUpdate(settings.copy(resolution = res)) }
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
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
