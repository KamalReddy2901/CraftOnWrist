package com.craftonwrist

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Nothing OS 5.0 tokens, shared with StructuredOnWrist. Pure black, #1B1B1B surfaces, white text at
 * 100 / 50 / 18 %, and red used 0–2 times per screen for overdue items only. "On" and "done" invert to
 * white with black content; nothing is ever coloured to look active.
 */
internal object Tone {
    val black = Color(0xFF000000)
    val surface = Color(0xFF1B1B1B)
    val surfaceHigh = Color(0xFF2A2A2A)
    val hairline = Color(0x1FFFFFFF)
    val ink = Color(0xFFFFFFFF)
    val muted = Color(0x80FFFFFF)
    val faint = Color(0x2EFFFFFF)
    val dotOff = Color(0x24FFFFFF)
    val signal = Color(0xFFD71921)
}

/** 100 ms for presses and toggles, 200 ms for component changes, 300 ms for screens. One decelerating curve. */
internal object Motion {
    val ease = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    const val MICRO = 100
    const val STANDARD = 200
    const val SCREEN = 300
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
internal object Type {
    /** Dot-matrix numerals, used for the one hero number on a screen. */
    val dots = FontFamily(
        Font(R.font.doto, FontWeight.Bold, variationSettings = FontVariation.Settings(
            FontVariation.weight(700), FontVariation.Setting("ROND", 100f),
        )),
    )
    private fun geist(resource: Int, weight: Int) =
        Font(resource, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    val sans = FontFamily(listOf(400, 500, 600, 700).map { geist(R.font.geist, it) })
    val mono = FontFamily(listOf(400, 500, 600).map { geist(R.font.geistmono, it) })
}

private val sectionIndex = Regex("""^\s*(\d+)\s*/\s*""")

/** Splits Craft headings such as "01 / DEADLINE" into an index and the name. */
internal fun splitSectionName(name: String): Pair<String?, String> {
    val match = sectionIndex.find(name) ?: return null to name.trim()
    return match.groupValues[1] to name.substring(match.range.last + 1).trim().ifBlank { name.trim() }
}

/** The only uppercase text in the app: small tracked labels at 50 %. */
@Composable
internal fun Kicker(text: String, color: Color = Tone.muted, modifier: Modifier = Modifier) = Text(
    text.uppercase(Locale.ENGLISH), modifier = modifier, color = color, fontFamily = Type.sans,
    fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.10.em,
    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
)

@Composable
internal fun Title(text: String, color: Color = Tone.ink) = Text(
    text, color = color, fontFamily = Type.sans, fontWeight = FontWeight.SemiBold,
    fontSize = 16.sp, lineHeight = 20.sp, letterSpacing = (-0.01).em, textAlign = TextAlign.Center,
    maxLines = 2, overflow = TextOverflow.Ellipsis,
)

/** The screen's single dot-matrix hero numeral. */
@Composable
internal fun Figure(text: String, color: Color = Tone.ink, size: Int = 48) = Text(
    text, color = color, fontFamily = Type.dots, fontWeight = FontWeight.Bold,
    fontSize = size.sp, lineHeight = (size * 1.05f).sp, textAlign = TextAlign.Center, maxLines = 1,
)

@Composable
internal fun Note(text: String, color: Color = Tone.muted) = Text(
    text, color = color, fontFamily = Type.sans, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center,
)

/** A full-width row. [index] is a quiet prefix such as a section number; [value] sits at the end in Geist Mono. */
@Composable
internal fun ListRow(
    text: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    index: String? = null,
    subtitle: String? = null,
    valueColor: Color = Tone.muted,
    enabled: Boolean = true,
    meter: (@Composable () -> Unit)? = null,
    click: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Tone.surface)
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(enabled = enabled, role = Role.Button, onClick = click)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) {
            Text(index, color = Tone.muted, fontFamily = Type.mono, fontSize = 12.sp)
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(text, color = Tone.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, fontFamily = Type.sans,
                fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 17.sp)
            subtitle?.let {
                Text(it, color = Tone.muted, fontFamily = Type.sans, fontSize = 12.sp, lineHeight = 15.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            meter?.let {
                Spacer(Modifier.size(5.dp))
                it()
            }
        }
        if (value != null) {
            Spacer(Modifier.width(8.dp))
            Text(value, color = valueColor, fontFamily = Type.mono, fontWeight = FontWeight.Medium, fontSize = 14.sp)
        }
    }
}

/** A settings row ending in a switch. On is a white track with a black knob. */
@Composable
internal fun SwitchRow(text: String, on: Boolean, toggle: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val track by animateColorAsState(if (on) Tone.ink else Tone.surfaceHigh, tween(Motion.MICRO, easing = Motion.ease), label = "track")
    val knob by animateColorAsState(if (on) Tone.black else Tone.muted, tween(Motion.MICRO, easing = Motion.ease), label = "knob")
    val position = remember { Animatable(if (on) 1f else 0f) }
    LaunchedEffect(on) { position.animateTo(if (on) 1f else 0f, tween(Motion.STANDARD, easing = Motion.ease)) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Tone.surface)
            .toggleable(value = on, role = Role.Switch) {
                haptics.performHapticFeedback(HapticFeedbackType.ToggleOn.takeIf { !on } ?: HapticFeedbackType.ToggleOff)
                toggle()
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), color = Tone.ink, fontFamily = Type.sans, fontWeight = FontWeight.Medium,
            fontSize = 14.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(8.dp))
        Canvas(Modifier.size(width = 32.dp, height = 20.dp)) {
            val radius = size.height / 2
            drawRoundRect(track, cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius))
            val knobRadius = radius - 4.dp.toPx()
            val x = radius + (size.width - 2 * radius) * position.value
            drawCircle(knob, knobRadius, Offset(x, radius))
        }
    }
}

/** Primary buttons are white with black text; secondary ones are ghost pills with a hairline. Never red. */
@Composable
internal fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    click: () -> Unit,
) {
    val shape = CircleShape
    Box(
        modifier.heightIn(min = 48.dp).clip(shape)
            .then(if (primary) Modifier.background(Tone.ink) else Modifier.border(BorderStroke(1.dp, Tone.hairline), shape))
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(enabled = enabled, role = Role.Button, onClick = click)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (primary) {
            Text(text, color = Tone.black, fontFamily = Type.sans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                maxLines = 1, textAlign = TextAlign.Center)
        } else {
            Text(text.uppercase(Locale.ENGLISH), color = Tone.ink, fontFamily = Type.sans, fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp, letterSpacing = 0.10.em, maxLines = 1, textAlign = TextAlign.Center)
        }
    }
}

/** Unchecked is a hairline circle; checked inverts to a white disc with a black tick. */
@Composable
internal fun CheckMark(checked: Boolean, modifier: Modifier = Modifier) {
    val fill = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked) { fill.animateTo(if (checked) 1f else 0f, tween(Motion.MICRO, easing = Motion.ease)) }
    Canvas(modifier.size(22.dp)) {
        val stroke = 1.5.dp.toPx()
        val radius = size.minDimension / 2
        drawCircle(lerp(Tone.muted, Tone.ink, fill.value), radius - stroke / 2, style = Stroke(stroke))
        if (fill.value > 0f) {
            drawCircle(Tone.ink, radius * fill.value)
            val path = Path().apply {
                moveTo(size.width * 0.29f, size.height * 0.52f)
                lineTo(size.width * 0.44f, size.height * 0.66f)
                lineTo(size.width * 0.72f, size.height * 0.36f)
            }
            drawPath(path, Tone.black.copy(alpha = fill.value),
                style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun TaskRow(
    task: Task,
    metadata: String?,
    editable: Boolean,
    editingEnabled: Boolean,
    modifier: Modifier = Modifier,
    overdue: Boolean = false,
    checked: Boolean = !task.pending,
    lifted: Boolean = false,
    showGrip: Boolean = false,
    accessibilityMoves: List<CustomAccessibilityAction> = emptyList(),
    onToggle: () -> Unit,
    click: () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    val done = !task.pending || checked
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape)
            .background(if (lifted) Tone.surfaceHigh else Tone.surface)
            .then(if (lifted) Modifier.border(1.dp, Tone.hairline, shape) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val hasCheckbox = editable && task.canChangeCompletion
        if (hasCheckbox) {
            Box(
                Modifier.size(48.dp)
                    .semantics { contentDescription = if (checked) "Reopen ${task.title}" else "Complete ${task.title}" }
                    .toggleable(value = checked, enabled = editingEnabled, role = Role.Checkbox) { onToggle() },
                contentAlignment = Alignment.Center,
            ) { CheckMark(checked) }
        }
        Column(
            Modifier.weight(1f).heightIn(min = 52.dp)
                .semantics { customActions = accessibilityMoves }
                .clickable(enabled = !lifted, role = Role.Button, onClick = click)
                .padding(start = if (hasCheckbox) 0.dp else 16.dp, end = if (showGrip) 4.dp else 16.dp,
                    top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(task.title, color = if (done) Tone.muted else Tone.ink, fontFamily = Type.sans,
                fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (task.completed) TextDecoration.LineThrough else null)
            val subtitle = when {
                task.completed -> "Done"
                !task.pending -> "Cancelled"
                else -> metadata
            }
            subtitle?.let {
                Text(it, color = if (overdue && task.pending) Tone.signal else Tone.muted,
                    fontFamily = Type.mono, fontSize = 11.sp, lineHeight = 14.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (showGrip) {
            Canvas(Modifier.padding(end = 14.dp).size(width = 8.dp, height = 14.dp)) {
                for (column in 0..1) for (row in 0..2) {
                    drawCircle(if (lifted) Tone.ink else Tone.faint, 1.2.dp.toPx(),
                        Offset(size.width * (0.2f + column * 0.6f), size.height * (0.15f + row * 0.35f)))
                }
            }
        }
    }
}

@Composable
internal fun ConnectionField(label: String, text: String, update: (String) -> Unit) {
    BasicTextField(
        value = text, onValueChange = update, singleLine = true,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Tone.surface),
        textStyle = TextStyle(color = Tone.ink, fontSize = 14.sp, fontFamily = Type.mono),
        cursorBrush = SolidColor(Tone.ink),
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
        decorationBox = { field ->
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) Text(label, color = Tone.muted, fontFamily = Type.sans, fontSize = 14.sp)
                field()
            }
        },
    )
}

/**
 * The Glyph ring: 48 dots along the bezel, lit white for the share of tasks done and white at 14 % otherwise.
 * The leading dot is red only when something is overdue. When [flash] changes, the whole ring lights briefly,
 * which is the completion moment. A gap at twelve o'clock leaves room for the system clock.
 */
@Composable
internal fun GlyphRing(
    progress: Float,
    overdue: Boolean,
    modifier: Modifier = Modifier,
    flash: Int = 0,
    dots: Int = 48,
    gap: Double = 64.0,
) {
    val fill = remember { Animatable(0f) }
    LaunchedEffect(progress) { fill.animateTo(progress.coerceIn(0f, 1f), tween(Motion.SCREEN * 2, easing = Motion.ease)) }
    val glow = remember { Animatable(0f) }
    LaunchedEffect(flash) {
        if (flash == 0) return@LaunchedEffect
        glow.snapTo(1f)
        glow.animateTo(0f, tween(Motion.SCREEN * 2, delayMillis = Motion.STANDARD, easing = Motion.ease))
    }
    Canvas(modifier.fillMaxSize()) {
        val radius = size.minDimension / 2 - 5.dp.toPx()
        val dot = 1.6.dp.toPx()
        val lit = (fill.value * dots).roundToInt()
        for (index in 0 until dots) {
            val angle = Math.toRadians(-90.0 + gap / 2 + index * (360.0 - gap) / (dots - 1))
            val center = Offset(size.width / 2 + radius * cos(angle).toFloat(), size.height / 2 + radius * sin(angle).toFloat())
            val base = when {
                overdue && index == lit.coerceAtMost(dots - 1) -> Tone.signal
                index < lit -> Tone.ink
                else -> Tone.dotOff
            }
            drawCircle(lerp(base, Tone.ink, glow.value), dot, center)
        }
    }
}

/** One dot per task: white while open, 14 % once done, red for overdue ones. */
@Composable
internal fun DotMeter(open: Int, done: Int, overdue: Int = 0, modifier: Modifier = Modifier, max: Int = 12) {
    val total = (open + done).coerceAtMost(max)
    if (total == 0) return
    Canvas(modifier.size(width = (total * 6).dp, height = 6.dp)) {
        val r = 1.6.dp.toPx()
        for (index in 0 until total) {
            val color = when {
                index < overdue.coerceAtMost(open) -> Tone.signal
                index < open -> Tone.ink
                else -> Tone.dotOff
            }
            drawCircle(color, r, Offset(3.dp.toPx() + index * 6.dp.toPx(), size.height / 2))
        }
    }
}

/** A 9×7 dot-matrix status icon drawn from rows of '#' and '.'. */
@Composable
internal fun DotGlyph(rows: List<String>, color: Color = Tone.ink, cell: Int = 5, modifier: Modifier = Modifier) {
    val width = rows.maxOf { it.length }
    Canvas(modifier.size(width = (width * cell).dp, height = (rows.size * cell).dp)) {
        val step = cell.dp.toPx()
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, char ->
                val on = char == '#'
                drawCircle(if (on) color else Tone.dotOff, step * (if (on) 0.3f else 0.14f),
                    Offset(step * (x + 0.5f), step * (y + 0.5f)))
            }
        }
    }
}

internal val checkGlyph = listOf(
    ".........",
    ".......#.",
    "......##.",
    ".#...##..",
    ".##.##...",
    "..###....",
    "...#.....",
)

internal val emptyGlyph = listOf(
    "..#####..",
    ".#.....#.",
    "#.......#",
    "#.......#",
    "#.......#",
    ".#.....#.",
    "..#####..",
)

/** A single breathing dot beside a label, for syncing and saving. */
@Composable
internal fun Working(text: String, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "breathing")
    val level by transition.animateFloat(0.14f, 1f,
        infiniteRepeatable(tween(800, easing = Motion.ease), RepeatMode.Reverse), label = "level")
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Canvas(Modifier.size(6.dp)) { drawCircle(Tone.ink.copy(alpha = level)) }
        Spacer(Modifier.width(6.dp))
        Kicker(text)
    }
}
