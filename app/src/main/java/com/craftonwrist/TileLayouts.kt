package com.craftonwrist

import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.em
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders as Layout
import androidx.wear.protolayout.ModifiersBuilders as Modifiers
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// Same tokens as the app: OLED black, greys, and one accent for what needs attention.
private val ink = 0xFFF2F2F2.toInt()
private val muted = 0xFF8E8E8E.toInt()
private val dim = 0xFF585858.toInt()
private val night = 0xFF000000.toInt()
private val panel = 0xFF141414.toInt()
private val unlit = 0xFF333333.toInt()
private val shortDate = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val sectionPrefix = Regex("""^\d+\s*/\s*""")

internal class CraftTileLayout(
    private val kind: SurfaceKind,
    screenWidthDp: Int,
    private val launch: ActionBuilders.LaunchAction,
) {
    private val width = (screenWidthDp.takeIf { it > 0 } ?: 192).toFloat()
    private val wide = width >= 225
    private val body = width * 0.80f
    private val accent = kind.accent

    fun render(list: TaskList?, today: LocalDate): Layout.LayoutElement {
        val content = when {
            list == null -> message(kind.title, "Sync your tasks", "Open Craft on Wrist")
            kind == SurfaceKind.PRIORITY -> priority(list.priority?.pending.orEmpty())
            kind == SurfaceKind.DEADLINE -> deadlines(list.overdue(today) + list.upcoming(today), today)
            else -> overview(list)
        }
        val ring = list?.let { tasks ->
            val sections = if (kind == SurfaceKind.PRIORITY) listOfNotNull(tasks.priority) else tasks.sections
            val done = sections.sumOf { section -> section.tasks.count(Task::completed) }
            val open = sections.sumOf { it.pending.size }
            val flag = tasks.overdue(today).isNotEmpty() || (tasks.priority?.pending?.isNotEmpty() == true)
            dotRing(if (done + open == 0) 0f else done.toFloat() / (done + open), flag)
        }
        return Layout.Box.Builder()
            .setWidth(expand()).setHeight(expand())
            .setHorizontalAlignment(Layout.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(Layout.VERTICAL_ALIGN_CENTER)
            .setModifiers(Modifiers.Modifiers.Builder()
                .setBackground(background(night, 0f))
                .setClickable(Modifiers.Clickable.Builder().setId(kind.screen).setOnClick(launch).build())
                .build())
            .apply { ring?.let { addContent(it) } }
            .addContent(content)
            .build()
    }

    /** The Glyph-style ring of dots along the bezel, matching the app's home screen. */
    private fun dotRing(progress: Float, flag: Boolean, dots: Int = 48): Layout.LayoutElement {
        val lit = (progress.coerceIn(0f, 1f) * dots).toInt()
        val step = 360f / dots
        val arc = Layout.Arc.Builder().setAnchorAngle(androidx.wear.protolayout.DimensionBuilders.degrees(-step / 2))
            .setAnchorType(Layout.ARC_ANCHOR_START)
        for (index in 0 until dots) {
            val color = when {
                flag && index == lit.coerceAtMost(dots - 1) -> accent
                index < lit -> ink
                else -> unlit
            }
            arc.addContent(Layout.ArcLine.Builder()
                .setLength(androidx.wear.protolayout.DimensionBuilders.degrees(0.6f))
                .setThickness(dp(if (color == unlit) 2.4f else 3.2f))
                .setColor(argb(color))
                .setStrokeCap(Layout.StrokeCapProp.Builder().setValue(Layout.STROKE_CAP_ROUND).build())
                .build())
            arc.addContent(Layout.ArcSpacer.Builder()
                .setLength(androidx.wear.protolayout.DimensionBuilders.degrees(step - 0.6f))
                .setThickness(dp(3.2f)).build())
        }
        return Layout.Box.Builder().setWidth(expand()).setHeight(expand())
            .setModifiers(Modifiers.Modifiers.Builder().setPadding(padding(3f, 3f)).build())
            .addContent(arc.build()).build()
    }

    private fun priority(tasks: List<Task>): Layout.LayoutElement {
        if (tasks.isEmpty()) return message("Priority", "All clear", "No pending priorities")
        val shown = tasks.take(2)
        return column(body)
            .addContent(kicker("Priority"))
            .addContent(metric(tasks.size.toString(), "open", accent))
            .addContent(vSpace(5f))
            .apply {
                shown.forEachIndexed { index, task ->
                    if (index > 0) addContent(vSpace(4f))
                    addContent(priorityRow(task.title))
                }
                if (tasks.size > shown.size) {
                    addContent(vSpace(6f))
                    addContent(text("+${tasks.size - shown.size} more", muted, 11f, center = true))
                }
            }.build()
    }

    private fun priorityRow(title: String): Layout.LayoutElement = row(body, if (wide) 37f else 32f)
        .setModifiers(surface(panel, 15f, sidePadding = 10f))
        .addContent(marker(muted, 5f, 5f))
        .addContent(hSpace(8f))
        .addContent(labelBox(title, body - 40f, ink, if (wide) 14f else 12f, lines = 2))
        .build()

    private fun deadlines(tasks: List<Task>, today: LocalDate): Layout.LayoutElement {
        val next = tasks.firstOrNull() ?: return message("Deadlines", "All clear", "No upcoming deadlines")
        val date = requireNotNull(next.date)
        val days = date.toEpochDay() - today.toEpochDay()
        val (value, label) = when {
            days == 0L -> "Today" to date.format(shortDate)
            days < 0L -> "${-days}d" to "late"
            else -> "${days}d" to date.format(shortDate)
        }
        return column(body)
            .addContent(kicker(if (days < 0) "Overdue" else "Next up"))
            .addContent(metric(value, label, if (days <= 0) accent else ink))
            .addContent(vSpace(7f))
            .addContent(Layout.Box.Builder().setWidth(dp(body)).setHeight(dp(if (wide) 44f else 40f))
                .setModifiers(surface(panel, 16f, sidePadding = 12f))
                .addContent(text(next.title, ink, if (wide) 15f else 14f, lines = 2, center = true, bold = true))
                .build())
            .apply {
                tasks.getOrNull(1)?.let { following ->
                    addContent(vSpace(5f))
                    addContent(row(body, 24f)
                        .setModifiers(surface(panel, 12f, sidePadding = 9f))
                        .addContent(labelBox(following.title, body - 62f, muted, 11f, bold = false))
                        .addContent(labelBox(requireNotNull(following.date).format(shortDate), 43f, muted, 11f, end = true))
                        .build())
                }
            }.build()
    }

    private fun overview(list: TaskList): Layout.LayoutElement {
        if (list.sections.isEmpty()) return message("Overview", "All clear", "No tasks in Craft")
        val shown = list.sections.take(5)
        val cardWidth = width * 0.76f
        return column(body)
            .addContent(kicker("Things to do"))
            .addContent(metric(list.pendingCount.toString(), "open"))
            .addContent(vSpace(4f))
            .addContent(column(cardWidth)
                .setModifiers(surface(panel, 16f, verticalPadding = 4f))
                .apply { shown.forEach { addContent(overviewRow(it, cardWidth)) } }.build())
            .apply {
                if (list.sections.size > shown.size) {
                    addContent(vSpace(4f))
                    addContent(text("+${list.sections.size - shown.size} sections", muted, 10f, center = true))
                }
                addContent(vSpace(6f))
            }.build()
    }

    private fun overviewRow(section: Section, cardWidth: Float): Layout.LayoutElement {
        val flagged = section.priority && section.pending.isNotEmpty()
        val tone = if (flagged) accent else if (section.pending.isEmpty()) dim else muted
        return row(cardWidth, if (wide) 18f else 16f)
            .setModifiers(Modifiers.Modifiers.Builder().setPadding(padding(side = 10f)).build())
            .addContent(marker(if (flagged) accent else dim, 5f, 5f))
            .addContent(hSpace(7f))
            .addContent(labelBox(section.name.replace(sectionPrefix, ""), cardWidth - 62f, ink, if (wide) 12f else 11f))
            .addContent(labelBox(section.pending.size.toString(), 27f, tone, 12f, end = true))
            .build()
    }

    private fun message(label: String, headline: String, detail: String): Layout.LayoutElement = column(body)
        .addContent(kicker(label))
        .addContent(vSpace(6f))
        .addContent(text(headline, ink, 25f, lines = 2, center = true, bold = true))
        .addContent(vSpace(5f))
        .addContent(text(detail, muted, 12f, lines = 2, center = true))
        .build()

    private fun metric(value: String, label: String, color: Int = ink): Layout.LayoutElement = Layout.Row.Builder()
        .setVerticalAlignment(Layout.VERTICAL_ALIGN_CENTER)
        .addContent(text(value, color, if (wide) 38f else 33f, bold = true))
        .addContent(hSpace(7f))
        .addContent(text(label.uppercase(Locale.ENGLISH), muted, 11f, bold = true, tracking = 0.1f))
        .build()

    private fun kicker(label: String): Layout.LayoutElement =
        text(label.uppercase(Locale.ENGLISH), muted, 10f, center = true, bold = true, tracking = 0.14f)

    private fun column(width: Float) = Layout.Column.Builder()
        .setWidth(dp(width)).setHorizontalAlignment(Layout.HORIZONTAL_ALIGN_CENTER)

    private fun row(width: Float, height: Float) = Layout.Row.Builder()
        .setWidth(dp(width)).setHeight(dp(height)).setVerticalAlignment(Layout.VERTICAL_ALIGN_CENTER)

    private fun labelBox(
        text: String,
        width: Float,
        color: Int,
        size: Float,
        lines: Int = 1,
        end: Boolean = false,
        bold: Boolean = true,
    ): Layout.LayoutElement = Layout.Box.Builder()
        .setWidth(dp(width))
        .setHorizontalAlignment(if (end) Layout.HORIZONTAL_ALIGN_END else Layout.HORIZONTAL_ALIGN_START)
        .addContent(text(text, color, size, lines = lines, bold = bold))
        .build()

    private fun text(
        label: String,
        color: Int,
        size: Float,
        lines: Int = 1,
        center: Boolean = false,
        bold: Boolean = false,
        tracking: Float = 0f,
    ): Layout.LayoutElement = Layout.Text.Builder()
        .setText(label).setMaxLines(lines)
        .setMultilineAlignment(if (center) Layout.TEXT_ALIGN_CENTER else Layout.TEXT_ALIGN_START)
        .setOverflow(Layout.TEXT_OVERFLOW_ELLIPSIZE)
        .setFontStyle(Layout.FontStyle.Builder().setSize(sp(size)).setColor(argb(color))
            .setWeight(if (bold) Layout.FONT_WEIGHT_BOLD else Layout.FONT_WEIGHT_NORMAL)
            .setLetterSpacing(em(tracking)).build())
        .build()

    private fun marker(color: Int, width: Float, height: Float): Layout.LayoutElement = Layout.Box.Builder()
        .setWidth(dp(width)).setHeight(dp(height))
        .setModifiers(surface(color, width / 2)).build()

    private fun surface(color: Int, radius: Float, sidePadding: Float = 0f, verticalPadding: Float = 0f) =
        Modifiers.Modifiers.Builder().setBackground(background(color, radius))
            .setPadding(padding(sidePadding, verticalPadding)).build()

    private fun padding(side: Float, vertical: Float = 0f) = Modifiers.Padding.Builder()
        .setStart(dp(side)).setEnd(dp(side)).setTop(dp(vertical)).setBottom(dp(vertical)).build()

    private fun background(color: Int, radius: Float) = Modifiers.Background.Builder()
        .setColor(argb(color)).setCorner(Modifiers.Corner.Builder().setRadius(dp(radius)).build()).build()

    private fun vSpace(size: Float) = Layout.Spacer.Builder().setHeight(dp(size)).build()
    private fun hSpace(size: Float) = Layout.Spacer.Builder().setWidth(dp(size)).build()
}
