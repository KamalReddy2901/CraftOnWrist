package com.craftonwrist

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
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

/*
 * Design tokens. OLED black, a grey ramp, and one accent that is reserved for what needs attention:
 * priority, due today, overdue, and switches that are on.
 */
internal object Tone {
    val black = Color(0xFF000000)
    val surface = Color(0xFF121212)
    val raised = Color(0xFF1C1C1C)
    val line = Color(0xFF2A2A2A)
    val ink = Color(0xFFF2F2F2)
    val muted = Color(0xFF9A9A9A)
    val dim = Color(0xFF5E5E5E)
    val accent = Color(0xFFFF4D2E)
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
internal object Type {
    /** Dot-matrix numerals for the few numbers that matter. */
    val dots = FontFamily(
        Font(R.font.doto, FontWeight.Black, variationSettings = FontVariation.Settings(
            FontVariation.weight(900), FontVariation.Setting("ROND", 100f),
        )),
    )
    val mono = FontFamily(
        Font(R.font.spacemono_regular, FontWeight.Normal),
        Font(R.font.spacemono_bold, FontWeight.Bold),
    )
    val sans = FontFamily(
        Font(R.font.spacegrotesk, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
        Font(R.font.spacegrotesk, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(R.font.spacegrotesk, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
        Font(R.font.spacegrotesk, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
    )
}

private val sectionIndex = Regex("""^\s*(\d+)\s*/\s*""")

/** Splits Craft headings such as "01 / DEADLINE" into a dim index and the name. */
internal fun splitSectionName(name: String): Pair<String?, String> {
    val match = sectionIndex.find(name) ?: return null to name.trim()
    return match.groupValues[1] to name.substring(match.range.last + 1).trim().ifBlank { name.trim() }
}

/** Small uppercase monospace label: screen kickers, group headers, statuses. */
@Composable
internal fun Kicker(text: String, color: Color = Tone.dim, modifier: Modifier = Modifier) = Text(
    text.uppercase(Locale.ENGLISH), modifier = modifier, color = color, fontFamily = Type.mono,
    fontWeight = FontWeight.Bold, fontSize = 10.sp, lineHeight = 13.sp, letterSpacing = 0.12.em,
    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
)

@Composable
internal fun Title(text: String, color: Color = Tone.ink) = Text(
    text, color = color, fontFamily = Type.sans, fontWeight = FontWeight.Medium,
    fontSize = 19.sp, lineHeight = 23.sp, textAlign = TextAlign.Center,
)

/** A large dot-matrix number. */
@Composable
internal fun Figure(text: String, color: Color = Tone.ink, size: Int = 58) = Text(
    text, color = color, fontFamily = Type.dots, fontWeight = FontWeight.Black,
    fontSize = size.sp, lineHeight = (size * 1.02f).sp, textAlign = TextAlign.Center, maxLines = 1,
)

@Composable
internal fun Note(text: String, color: Color = Tone.muted) = Text(
    text, color = color, fontFamily = Type.sans, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center,
)

/** A full-width list row. [index] is a dim prefix such as a section number; [value] sits at the end. */
@Composable
internal fun ListRow(
    text: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    index: String? = null,
    subtitle: String? = null,
    flag: Boolean = false,
    valueColor: Color = Tone.muted,
    enabled: Boolean = true,
    mono: Boolean = false,
    click: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Tone.surface)
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(enabled = enabled, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                click()
            }
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (flag) {
            Box(Modifier.size(6.dp).background(Tone.accent, CircleShape))
            Spacer(Modifier.width(8.dp))
        } else if (index != null) {
            Text(index, color = Tone.dim, fontFamily = Type.mono, fontSize = 11.sp)
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text, color = Tone.ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontFamily = if (mono) Type.mono else Type.sans,
                fontWeight = if (mono) FontWeight.Bold else FontWeight.Medium,
                fontSize = if (mono) 12.sp else 14.sp, lineHeight = 17.sp,
                letterSpacing = if (mono) 0.04.em else 0.em,
            )
            subtitle?.let {
                Text(it, color = Tone.muted, fontFamily = Type.mono, fontSize = 10.sp, lineHeight = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (value != null) {
            Spacer(Modifier.width(8.dp))
            Text(value, color = valueColor, fontFamily = Type.mono, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}

/** A settings row with a small switch at the end. */
@Composable
internal fun SwitchRow(text: String, on: Boolean, toggle: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Tone.surface)
            .toggleable(value = on, role = Role.Switch) {
                haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                toggle()
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), color = Tone.ink, fontFamily = Type.sans, fontWeight = FontWeight.Medium,
            fontSize = 14.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.size(width = 30.dp, height = 18.dp)
                .background(if (on) Tone.accent else Tone.raised, CircleShape)
                .border(1.dp, if (on) Tone.accent else Tone.line, CircleShape)
                .padding(3.dp),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(12.dp).background(if (on) Tone.black else Tone.dim, CircleShape))
        }
    }
}

/** A compact centred button. Primary buttons are white with black text. */
@Composable
internal fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    click: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Box(
        modifier.heightIn(min = 44.dp).clip(CircleShape)
            .background(if (primary) Tone.ink else Tone.surface)
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(enabled = enabled, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                click()
            }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text.uppercase(Locale.ENGLISH), color = if (primary) Tone.black else Tone.ink, fontFamily = Type.mono,
            fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 0.1.em, maxLines = 1,
            textAlign = TextAlign.Center)
    }
}

@Composable
internal fun CheckMark(checked: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.size(20.dp)) {
        val stroke = 1.5.dp.toPx()
        if (checked) {
            drawCircle(Tone.ink)
            val path = Path().apply {
                moveTo(size.width * 0.29f, size.height * 0.52f)
                lineTo(size.width * 0.44f, size.height * 0.66f)
                lineTo(size.width * 0.72f, size.height * 0.36f)
            }
            drawPath(path, Tone.black, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            drawCircle(Tone.muted, radius = size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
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
    urgent: Boolean = false,
    checked: Boolean = !task.pending,
    lifted: Boolean = false,
    showGrip: Boolean = false,
    accessibilityMoves: List<CustomAccessibilityAction> = emptyList(),
    onToggle: () -> Unit,
    click: () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    val haptics = LocalHapticFeedback.current
    val done = !task.pending || checked
    val elevation = if (lifted) Modifier.shadow(10.dp, shape) else Modifier
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).then(elevation).clip(shape)
            .background(if (lifted) Tone.raised else Tone.surface)
            .then(if (lifted) Modifier.border(1.dp, Tone.line, shape) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val hasCheckbox = editable && task.canChangeCompletion
        if (hasCheckbox) {
            Box(
                Modifier.size(48.dp)
                    .semantics { contentDescription = if (checked) "Reopen ${task.title}" else "Complete ${task.title}" }
                    .toggleable(value = checked, enabled = editingEnabled, role = Role.Checkbox) {
                        haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                        onToggle()
                    },
                contentAlignment = Alignment.Center,
            ) { CheckMark(checked) }
        }
        Column(
            Modifier.weight(1f).heightIn(min = 52.dp)
                .semantics { customActions = accessibilityMoves }
                .clickable(enabled = !lifted, role = Role.Button) {
                    haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    click()
                }
                .padding(start = if (hasCheckbox) 0.dp else 16.dp, end = if (showGrip) 4.dp else 16.dp,
                    top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(task.title, color = if (done) Tone.dim else Tone.ink, fontFamily = Type.sans,
                fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (task.completed) TextDecoration.LineThrough else null)
            val subtitle = when {
                task.completed -> "Done"
                !task.pending -> "Cancelled"
                else -> metadata
            }
            subtitle?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (urgent && task.pending) {
                        Box(Modifier.size(5.dp).background(Tone.accent, CircleShape))
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(it.uppercase(Locale.ENGLISH), color = if (urgent && task.pending) Tone.accent else Tone.muted,
                        fontFamily = Type.mono, fontSize = 10.sp, lineHeight = 13.sp, letterSpacing = 0.04.em,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (showGrip) {
            Canvas(Modifier.padding(end = 14.dp).size(width = 8.dp, height = 14.dp)) {
                for (column in 0..1) for (row in 0..2) {
                    drawCircle(if (lifted) Tone.ink else Tone.dim, 1.2.dp.toPx(),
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
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Tone.surface),
        textStyle = TextStyle(color = Tone.ink, fontSize = 14.sp, fontFamily = Type.mono),
        cursorBrush = SolidColor(Tone.accent),
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
        decorationBox = { field ->
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) Text(label.uppercase(Locale.ENGLISH), color = Tone.dim, fontFamily = Type.mono,
                    fontSize = 11.sp, letterSpacing = 0.1.em)
                field()
            }
        },
    )
}
