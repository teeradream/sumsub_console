package com.metallic.chiaki.tibansub.ui.theme

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import com.metallic.chiaki.tibansub.ui.presettings.PreSettingsRepository
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Option B: Leonida Twilight Dusk ambient gradient background
 * (Deep Indigo #090E2E -> Deep Plum #211046 -> Deep Neon Berry #661A5E -> Warm Sunset #B5425A -> Horizon Amber #D97A4A)
 * with soft breathing ambient light orbs for crisp Dark Liquid Glass contrast.
 */
@Composable
fun TibanSunsetBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val context = LocalContext.current
    val disableAnim = remember(context) {
        PreSettingsRepository.resolvePerformanceTier(context).disableAnimatedBg
    }

    val drift = if (disableAnim) {
        0.35f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "duskGlow")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 10000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "drift"
        ).value
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TibanColors.SunsetWallpaperBrush)
    ) {
        if (!disableAnim) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x3D8B3DFF), Color.Transparent),
                        center = Offset(w * (0.18f + 0.09f * drift), h * (0.36f + 0.05f * drift)),
                        radius = w * 0.72f
                    ),
                    radius = w * 0.72f,
                    center = Offset(w * (0.18f + 0.09f * drift), h * (0.36f + 0.05f * drift))
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x47FF9458), Color.Transparent),
                        center = Offset(w * (0.80f - 0.08f * drift), h * 0.88f),
                        radius = w * 0.68f
                    ),
                    radius = w * 0.68f,
                    center = Offset(w * (0.80f - 0.08f * drift), h * 0.88f)
                )
            }
        }
        content()
    }
}

/**
 * Vector PlayStation Logo Icon (upright P stem + 3D perspective S ribbon — crisp at every DPI).
 */
@Composable
fun PlayStationLogoIcon(
    modifier: Modifier = Modifier,
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sx = w / 32f
        val sy = h / 24f

        // Upright P pillar + curved loop
        val pPath = Path().apply {
            moveTo(12.2f * sx, 2.2f * sy)
            lineTo(12.2f * sx, 21.6f * sy)
            lineTo(16.0f * sx, 22.8f * sy)
            lineTo(16.0f * sx, 7.6f * sy)
            cubicTo(16.0f * sx, 6.2f * sy, 16.9f * sx, 5.7f * sy, 18.1f * sx, 6.1f * sy)
            cubicTo(19.3f * sx, 6.5f * sy, 19.8f * sx, 7.7f * sy, 19.8f * sx, 9.4f * sy)
            cubicTo(19.8f * sx, 11.4f * sy, 18.7f * sx, 12.2f * sy, 17.2f * sx, 11.8f * sy)
            lineTo(17.2f * sx, 15.2f * sy)
            cubicTo(20.9f * sx, 16.1f * sy, 23.6f * sx, 14.3f * sy, 23.6f * sx, 10.1f * sy)
            cubicTo(23.6f * sx, 6.2f * sy, 21.4f * sx, 4.1f * sy, 17.8f * sx, 3.2f * sy)
            lineTo(12.2f * sx, 2.2f * sy)
            close()
        }
        drawPath(pPath, color = tint)

        // Left perspective S wing
        val leftS = Path().apply {
            moveTo(10.8f * sx, 14.2f * sy)
            lineTo(3.4f * sx, 16.8f * sy)
            cubicTo(1.2f * sx, 17.6f * sy, 1.0f * sx, 19.6f * sy, 3.2f * sx, 20.5f * sy)
            cubicTo(5.2f * sx, 21.3f * sy, 7.9f * sx, 21.0f * sy, 10.8f * sx, 19.9f * sy)
            lineTo(10.8f * sx, 17.2f * sy)
            lineTo(6.9f * sx, 18.6f * sy)
            cubicTo(6.0f * sx, 18.9f * sy, 5.4f * sx, 18.5f * sy, 6.2f * sx, 18.1f * sy)
            lineTo(10.8f * sx, 16.5f * sy)
            close()
        }
        drawPath(leftS, color = tint)

        // Right perspective S wing
        val rightS = Path().apply {
            moveTo(17.5f * sx, 16.4f * sy)
            lineTo(17.5f * sx, 19.2f * sy)
            lineTo(22.4f * sx, 17.5f * sy)
            cubicTo(23.8f * sx, 17.0f * sy, 25.1f * sx, 17.3f * sy, 24.4f * sx, 17.8f * sy)
            lineTo(17.5f * sx, 20.3f * sy)
            lineTo(17.5f * sx, 22.9f * sy)
            lineTo(28.3f * sx, 19.0f * sy)
            cubicTo(30.8f * sx, 18.1f * sy, 30.8f * sx, 15.8f * sy, 28.0f * sx, 15.1f * sy)
            cubicTo(25.4f * sx, 14.5f * sy, 22.2f * sx, 14.8f * sy, 17.5f * sx, 16.4f * sy)
            close()
        }
        drawPath(rightS, color = tint)
    }
}

/**
 * Vector Xbox Sphere Logo Icon (clean outer ring + curved intersecting X ribbon arcs).
 */
@Composable
fun XboxLogoIcon(
    modifier: Modifier = Modifier,
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = (w * 0.085f).coerceAtLeast(1.8.dp.toPx())
        val radius = (minOf(w, h) * 0.44f)
        val cx = w / 2f
        val cy = h / 2f

        // Outer Xbox sphere ring
        drawCircle(
            color = tint,
            radius = radius,
            center = Offset(cx, cy),
            style = Stroke(width = strokeW)
        )

        // Curved intersecting X arcs
        val leftArc = Path().apply {
            moveTo(cx - radius * 0.62f, cy - radius * 0.66f)
            quadraticBezierTo(cx + radius * 0.04f, cy - radius * 0.14f, cx + radius * 0.64f, cy + radius * 0.68f)
        }
        val rightArc = Path().apply {
            moveTo(cx + radius * 0.62f, cy - radius * 0.66f)
            quadraticBezierTo(cx - radius * 0.04f, cy - radius * 0.14f, cx - radius * 0.64f, cy + radius * 0.68f)
        }
        val arcStroke = Stroke(
            width = (w * 0.115f).coerceAtLeast(2.2.dp.toPx()),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
        drawPath(leftArc, color = tint, style = arcStroke)
        drawPath(rightArc, color = tint, style = arcStroke)
    }
}

/**
 * High-Contrast Dark Liquid Glass Card with Specular Rim Border & Inner Top Highlight.
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    chamferedBottom: Boolean = false,
    accentRimColor: Color = Color.White,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (onClick != null && isPressed) 0.965f else 1f,
        animationSpec = spring(dampingRatio = 0.64f, stiffness = 520f),
        label = "cardScale"
    )

    val shape: Shape = if (chamferedBottom) {
        CutCornerShape(
            topStart = 24.dp,
            topEnd = 24.dp,
            bottomStart = 26.dp,
            bottomEnd = 26.dp
        )
    } else {
        RoundedCornerShape(cornerRadius)
    }

    val rimBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.65f),
            accentRimColor.copy(alpha = 0.45f),
            Color.White.copy(alpha = 0.16f),
            accentRimColor.copy(alpha = 0.52f)
        )
    )

    val fillBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0x9E190E38),
            Color(0xB8130A2B),
            Color(0xCC0D0720)
        )
    )

    val clickableMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = null
        ) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onClick()
        }
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(fillBrush)
            .border(BorderStroke(1.2.dp, rimBrush), shape)
            .drawWithContent {
                drawContent()
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.50f),
                            Color.Transparent
                        )
                    ),
                    start = Offset(size.width * 0.12f, 1.dp.toPx()),
                    end = Offset(size.width * 0.88f, 1.dp.toPx()),
                    strokeWidth = 1.2.dp.toPx()
                )
            }
            .then(clickableMod)
            .padding(contentPadding),
        content = content
    )
}

/**
 * Tactile Gel Capsule Button (whileTap scale = 0.94, spring stiffness 520, damping 24).
 */
@Composable
fun LiquidGlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primaryGlow: Boolean = true,
    enabled: Boolean = true,
    compact: Boolean = false,
    leadingContent: (@Composable () -> Unit)? = null
) {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (enabled && isPressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 520f),
        label = "btnScale"
    )

    val bgBrush = when {
        !enabled -> Brush.horizontalGradient(listOf(Color(0x33FFFFFF), Color(0x22FFFFFF)))
        primaryGlow -> Brush.horizontalGradient(
            listOf(
                Color(0xF5FFFFFF),
                Color(0xF0FFE5F7),
                Color(0xF5FFEBD0)
            )
        )
        else -> Brush.horizontalGradient(
            listOf(
                Color(0x36FFFFFF),
                Color(0x22FFFFFF)
            )
        )
    }

    val borderBrush = Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = if (primaryGlow) 0.95f else 0.52f),
            TibanColors.AccentCyan.copy(alpha = if (primaryGlow) 0.65f else 0.25f),
            Color.White.copy(alpha = 0.42f)
        )
    )

    Row(
        modifier = modifier
            .heightIn(min = if (compact) 38.dp else 44.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.50f
            }
            .clip(CircleShape)
            .background(bgBrush)
            .border(1.1.dp, borderBrush, CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null
            ) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
            .padding(
                horizontal = if (compact) 12.dp else 16.dp,
                vertical = if (compact) 7.dp else 10.dp
            ),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingContent != null) {
            leadingContent()
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            fontFamily = TibanPromptFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = if (compact) 12.5.sp else 13.5.sp,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            color = if (primaryGlow && enabled) Color(0xFF130A2B) else Color.White,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Tactile Selectable Glass Pill.
 */
@Composable
fun LiquidGlassSelectablePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = Color.White,
    leadingIcon: (@Composable () -> Unit)? = null
) {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 520f),
        label = "pillScale"
    )

    Row(
        modifier = modifier
            .heightIn(min = 32.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(
                if (selected) Color.White.copy(alpha = 0.92f)
                else Color(0x66130A2B)
            )
            .border(
                width = if (selected) 1.3.dp else 1.dp,
                color = if (selected) accentColor else Color.White.copy(alpha = 0.30f),
                shape = CircleShape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onClick()
            }
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(modifier = Modifier.width(5.dp))
        }
        Text(
            text = label,
            fontFamily = TibanPromptFontFamily,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            color = if (selected) Color(0xFF130A2B) else Color.White
        )
    }
}

/**
 * Circular Info Icon Button (i) that opens a clean Liquid Glass explanation dialog.
 */
@Composable
fun SettingInfoIconButton(
    title: String,
    detail: String,
    tint: Color = TibanColors.AccentCyan,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    var showDialog by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .size(20.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                showDialog = true
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = "คำอธิบาย: $title",
            tint = Color.White.copy(alpha = 0.34f),
            modifier = Modifier.size(13.dp)
        )
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = Color(0xF7140C2B),
            shape = RoundedCornerShape(22.dp),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = tint.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = title,
                        fontFamily = TibanPromptFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp,
                        color = Color.White
                    )
                }
            },
            text = {
                Text(
                    text = detail,
                    fontFamily = TibanPromptFontFamily,
                    fontSize = 13.5.sp,
                    lineHeight = 21.sp,
                    color = Color(0xFFE6ECF8)
                )
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text(
                        text = "เข้าใจแล้ว",
                        fontFamily = TibanPromptFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = TibanColors.AccentCyan
                    )
                }
            }
        )
    }
}

/**
 * Clean translucent hairline divider between setting rows.
 */
@Composable
fun LiquidGlassSectionDivider(
    modifier: Modifier = Modifier,
    color: Color = Color.White
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .height(1.dp)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        color.copy(alpha = 0.04f),
                        color.copy(alpha = 0.22f),
                        color.copy(alpha = 0.04f)
                    )
                )
            )
    )
}

/**
 * Framed sub-group container inside settings cards so every category is visually clear and never cramped.
 */
@Composable
fun LiquidGlassSettingGroup(
    title: String,
    accentColor: Color = TibanColors.AccentCyan,
    infoDetail: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x660B061E))
            .border(1.dp, accentColor.copy(alpha = 0.34f), RoundedCornerShape(16.dp))
            .padding(horizontal = 13.dp, vertical = 12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(15.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Text(
                text = title,
                fontFamily = TibanPromptFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = accentColor,
                modifier = Modifier.weight(1f)
            )
            if (!infoDetail.isNullOrBlank()) {
                SettingInfoIconButton(title = title, detail = infoDetail, tint = accentColor)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 10.dp)
                .height(1.dp)
                .background(accentColor.copy(alpha = 0.22f))
        )
        content()
    }
}

/**
 * Setting sub-label with an optional circular (i) info popup button.
 */
@Composable
fun SettingLabelWithInfo(
    text: String,
    infoTitle: String = text,
    infoDetail: String? = null,
    color: Color = TibanColors.TextSecondary,
    tint: Color = TibanColors.AccentCyan,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Text(
            text = text,
            fontFamily = TibanPromptFontFamily,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = color,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (!infoDetail.isNullOrBlank()) {
            SettingInfoIconButton(title = infoTitle, detail = infoDetail, tint = tint)
        }
    }
}

/**
 * Tactile Liquid Glass Toggle Switch with optional circular (i) info popup.
 */
@Composable
fun LiquidGlassToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    infoDetail: String? = null,
    infoTitle: String = title
) {
    val view = LocalView.current
    val thumbOffset by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.66f, stiffness = 480f),
        label = "switchThumb"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onCheckedChange(!checked)
            }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = title,
                    fontFamily = TibanPromptFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                    color = Color.White,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!infoDetail.isNullOrBlank()) {
                    SettingInfoIconButton(title = infoTitle, detail = infoDetail)
                }
            }
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    text = subtitle,
                    fontFamily = TibanPromptFontFamily,
                    fontSize = 11.5.sp,
                    color = TibanColors.TextMuted,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .width(50.dp)
                .height(28.dp)
                .clip(CircleShape)
                .background(
                    if (checked) Brush.horizontalGradient(
                        listOf(TibanColors.AccentCyan, TibanColors.AccentMint)
                    ) else Brush.horizontalGradient(
                        listOf(Color(0x660B061C), Color(0x660B061C))
                    )
                )
                .border(1.dp, Color.White.copy(alpha = if (checked) 0.85f else 0.30f), CircleShape)
                .padding(3.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = (22f * thumbOffset).dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
    }
}

/**
 * Glassy OTP V20 Digit Input Slots.
 */
@Composable
fun GlassyDigitSlotsInput(
    value: String,
    onValueChange: (String) -> Unit,
    digitCount: Int = 8,
    splitInTwoRowsForEight: Boolean = true,
    modifier: Modifier = Modifier
) {
    val focusRequester = remember { FocusRequester() }
    val infiniteTransition = rememberInfiniteTransition(label = "cursorBlink")
    val cursorAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.15f,
        animationSpec = infiniteRepeatable(tween(550), RepeatMode.Reverse),
        label = "cursorAlpha"
    )

    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BasicTextField(
            value = value,
            onValueChange = { raw ->
                val digitsOnly = raw.filter { it.isDigit() }.take(digitCount)
                onValueChange(digitsOnly)
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier
                .size(1.dp)
                .focusRequester(focusRequester)
        )

        if (digitCount == 8 && splitInTwoRowsForEight) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { focusRequester.requestFocus() }
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (idx in 0 until 4) {
                        GlassySingleDigitBox(
                            char = value.getOrNull(idx),
                            isActive = value.length == idx,
                            cursorAlpha = cursorAlpha,
                            boxWidth = 52.dp,
                            boxHeight = 58.dp
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (idx in 4 until 8) {
                        GlassySingleDigitBox(
                            char = value.getOrNull(idx),
                            isActive = value.length == idx,
                            cursorAlpha = cursorAlpha,
                            boxWidth = 52.dp,
                            boxHeight = 58.dp
                        )
                    }
                }
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { focusRequester.requestFocus() }
            ) {
                for (idx in 0 until digitCount) {
                    GlassySingleDigitBox(
                        char = value.getOrNull(idx),
                        isActive = value.length == idx,
                        cursorAlpha = cursorAlpha,
                        boxWidth = 42.dp,
                        boxHeight = 50.dp
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassySingleDigitBox(
    char: Char?,
    isActive: Boolean,
    cursorAlpha: Float,
    boxWidth: Dp,
    boxHeight: Dp
) {
    val popScale by animateFloatAsState(
        targetValue = if (char != null) 1.03f else if (isActive) 1.05f else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMediumLow),
        label = "digitPop"
    )

    val borderColor = when {
        isActive -> Color.White
        char != null -> TibanColors.AccentCyan.copy(alpha = 0.85f)
        else -> Color.White.copy(alpha = 0.32f)
    }

    Box(
        modifier = Modifier
            .graphicsLayer {
                scaleX = popScale
                scaleY = popScale
            }
            .width(boxWidth)
            .height(boxHeight)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isActive) Color.White.copy(alpha = 0.22f)
                else Color(0x66100826)
            )
            .border(
                width = if (isActive) 1.8.dp else 1.1.dp,
                color = borderColor,
                shape = RoundedCornerShape(14.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        if (char != null) {
            Text(
                text = char.toString(),
                fontFamily = TibanPromptFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                color = Color.White
            )
        } else if (isActive) {
            Box(
                modifier = Modifier
                    .width(14.dp)
                    .height(2.5.dp)
                    .graphicsLayer { alpha = cursorAlpha }
                    .background(Color.White, CircleShape)
            )
        }
    }
}

/**
 * Velocity-Aware Liquid Glass Bottom Sheet with Child Follow-Through Inertia Bounce.
 */
@Composable
fun LiquidGlassBottomSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val density = LocalDensity.current
    var rawDragPx by remember { mutableStateOf(0f) }

    val smoothDragPx by animateFloatAsState(
        targetValue = rawDragPx,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 350f),
        label = "sheetDrag"
    )
    val childFollowThroughPx = smoothDragPx * 0.12f

    LaunchedEffect(visible) {
        if (visible) rawDragPx = 0f
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)) + slideInVertically(
            animationSpec = spring(dampingRatio = 0.76f, stiffness = 420f),
            initialOffsetY = { it }
        ),
        exit = fadeOut(tween(180)) + slideOutVertically(
            animationSpec = tween(200),
            targetOffsetY = { it }
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x99060314))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            val dismissOffsetPx = with(density) { 120.dp.toPx() }
            val dismissVelocityPx = with(density) { 500.dp.toPx() }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .graphicsLayer { translationY = smoothDragPx }
                    .pointerInput(Unit) {
                        val velocityTracker = VelocityTracker()
                        detectVerticalDragGestures(
                            onDragEnd = {
                                val velocityY = velocityTracker.calculateVelocity().y
                                if (rawDragPx > dismissOffsetPx || velocityY > dismissVelocityPx) {
                                    rawDragPx = 0f
                                    onDismiss()
                                } else {
                                    rawDragPx = 0f
                                }
                            },
                            onDragCancel = { rawDragPx = 0f },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                val next = rawDragPx + dragAmount
                                rawDragPx = if (next < 0f) next * 0.18f else next
                            }
                        )
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                    .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xF5211046), Color(0xFA110828))
                        )
                    )
                    .border(
                        1.2.dp,
                        Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.65f), Color.White.copy(alpha = 0.15f))
                        ),
                        RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
                    )
                    .padding(horizontal = 22.dp, vertical = 16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 14.dp)
                        .width(46.dp)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.45f))
                )
                if (!title.isNullOrEmpty()) {
                    Text(
                        text = title,
                        fontFamily = TibanPromptFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp,
                        color = Color.White,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }
                Column(
                    modifier = Modifier.graphicsLayer { translationY = childFollowThroughPx },
                    content = content
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}
