package com.craftonwrist

import android.graphics.Color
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

private val ink = 0xFFF8FAFC.toInt()
private val muted = 0xFFAAB5D0.toInt()
private val night = 0xFF070B14.toInt()
private val panel = 0xFF11182A.toInt()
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
            kind == SurfaceKind.DEADLINE -> deadlines(list.upcoming(today), today)
            else -> overview(list)
        }
        return Layout.Box.Builder()
            .setWidth(expand()).setHeight(expand())
            .setHorizontalAlignment(Layout.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(Layout.VERTICAL_ALIGN_CENTER)
            .setModifiers(Modifiers.Modifiers.Builder()
                .setBackground(background(night, 0f))
                .setClickable(Modifiers.Clickable.Builder().setId(kind.screen).setOnClick(launch).build())
                .build())
            .addContent(content)
            .build()
    }

    private fun priority(tasks: List<Task>): Layout.LayoutElement {
        if (tasks.isEmpty()) return message("Priority", "All clear", "No pending priorities")
        val shown = tasks.take(2)
        return column(body)
            .addContent(kicker("Priority"))
            .addContent(metric(tasks.size.toString(), "pending"))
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
        .setModifiers(surface(mix(panel, accent, 0.09f), 15f, sidePadding = 10f))
        .addContent(marker(accent, 5f, 13f))
        .addContent(hSpace(8f))
        .addContent(labelBox(title, body - 40f, ink, if (wide) 14f else 12f, lines = 2))
        .build()

    private fun deadlines(tasks: List<Task>, today: LocalDate): Layout.LayoutElement {
        val next = tasks.firstOrNull() ?: return message("Deadlines", "All clear", "No upcoming deadlines")
        val date = requireNotNull(next.date)
        val days = date.toEpochDay() - today.toEpochDay()
        val value = if (days == 0L) "Today" else "${days}d"
        return column(body)
            .addContent(kicker("Next deadline"))
            .addContent(metric(value, date.format(shortDate)))
            .addContent(vSpace(7f))
            .addContent(Layout.Box.Builder().setWidth(dp(body)).setHeight(dp(if (wide) 44f else 40f))
                .setModifiers(surface(mix(panel, accent, 0.13f), 16f, sidePadding = 12f))
                .addContent(text(next.title, ink, if (wide) 15f else 14f, lines = 2, center = true, bold = true))
                .build())
            .apply {
                tasks.getOrNull(1)?.let { following ->
                    addContent(vSpace(5f))
                    addContent(row(body, 24f)
                        .setModifiers(surface(panel, 12f, sidePadding = 9f))
                        .addContent(labelBox(following.title, body - 62f, muted, 11f, bold = false))
                        .addContent(labelBox(requireNotNull(following.date).format(shortDate), 43f, accent, 11f, end = true))
                        .build())
                }
            }.build()
    }

    private fun overview(list: TaskList): Layout.LayoutElement {
        if (list.sections.isEmpty()) return message("Overview", "All clear", "No tasks in Craft")
        val shown = list.sections.take(5)
        val cardWidth = width * 0.76f
        return column(body)
            .addContent(kicker("Craft overview"))
            .addContent(metric(list.pendingCount.toString(), "pending"))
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
        val base = runCatching { Color.parseColor(section.color) }.getOrDefault(accent)
        val tone = mix(base, ink, 0.34f)
        return row(cardWidth, if (wide) 18f else 16f)
            .setModifiers(Modifiers.Modifiers.Builder().setPadding(padding(side = 10f)).build())
            .addContent(marker(tone, 6f, 6f))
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

    private fun metric(value: String, label: String): Layout.LayoutElement = Layout.Row.Builder()
        .setVerticalAlignment(Layout.VERTICAL_ALIGN_CENTER)
        .addContent(text(value, ink, if (wide) 38f else 33f, bold = true))
        .addContent(hSpace(7f))
        .addContent(text(label, accent, 12f, bold = true))
        .build()

    private fun kicker(label: String): Layout.LayoutElement =
        text(label.uppercase(Locale.ENGLISH), accent, 11f, center = true, bold = true, tracking = 0.12f)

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

private fun mix(base: Int, accent: Int, amount: Float): Int {
    fun channel(low: Int, high: Int) = (low + (high - low) * amount).toInt()
    return Color.rgb(
        channel(Color.red(base), Color.red(accent)),
        channel(Color.green(base), Color.green(accent)),
        channel(Color.blue(base), Color.blue(accent)),
    )
}
