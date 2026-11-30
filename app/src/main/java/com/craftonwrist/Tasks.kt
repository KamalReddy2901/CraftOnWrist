package com.craftonwrist

import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

internal const val DOCUMENT_ID = "58E0504A-95C6-45DF-BA17-9FE62202444B"
internal const val PRIORITY_ID = "C4AD0BE9-EDD7-43ED-9719-AC1C9BA90318"
private const val DEADLINE_ID = "0156A3B4-3D70-4A4D-A919-F24A707F8BE0"
private val priorityHeading = Regex("""(?:\d+\s*/\s*)?priority(?:\s+rn)?""", RegexOption.IGNORE_CASE)
private val deadlineHeading = Regex("""(?:\d+\s*/\s*)?deadlines?""", RegexOption.IGNORE_CASE)
internal val craftZone = ZoneId.of("Asia/Kolkata")

internal data class Task(
    val id: String,
    val title: String,
    val state: String = "todo",
    val date: LocalDate? = null,
    val links: List<String> = emptyList(),
    val canReorder: Boolean = false,
) {
    val completed get() = state == "done"
    val canChangeCompletion get() = pending || completed
    val pending get() = state == "todo" || state == "inProgress"
}

internal data class Section(val id: String, val name: String, val color: String, val tasks: List<Task>) {
    val priority get() = id.equals(PRIORITY_ID, true) || priorityHeading.matches(name.trim())
    val deadline get() = id.equals(DEADLINE_ID, true) || deadlineHeading.matches(name.trim())
    val pending get() = tasks.filter(Task::pending)
}

internal data class TaskList(val sections: List<Section>) {
    val pendingCount get() = sections.sumOf { it.pending.size }
    val priority get() = sections.firstOrNull(Section::priority)
    fun upcoming(today: LocalDate) = sections.flatMap { it.pending }
        .filter { it.date != null && it.date >= today }
        .sortedBy { it.date }
    fun overdue(today: LocalDate) = sections.flatMap { it.pending }
        .filter { it.date != null && it.date < today }
        .sortedBy { it.date }
}

internal object CraftParser {
    private val link = Regex("""\[([^\]]+)]\(([^\s]+?)(?:\s+"[^"]*")?\)(?=\s|[.,!?;:]|$)""")
    private val bareLink = Regex("""https?://[^\s<>]+""")
    private val checklist = Regex("""^\s*[-*]\s+\[[ xX~\-]]\s*""")
    private val heading = Regex("""^\s*#{1,4}\s+""")
    private val craftTags = Regex("""</?(?:callout|caption|highlight|page|card)(?:\s+[^>]*)?>""")
    private val headingStyles = setOf("h1", "h2", "h3", "h4")

    fun parse(payload: JSONObject, expectedId: String = DOCUMENT_ID): TaskList {
        val root = payload.optJSONObject("block") ?: payload.optJSONObject("data")
            ?: payload.optJSONArray("data")?.optJSONObject(0) ?: payload
        require(root.optString("id").equals(expectedId, true)) { "Craft returned a different document." }
        require(root.optString("type") == "page") { "Craft returned an unsupported document." }

        val sections = mutableListOf<Section>()
        var id = "ungrouped"
        var title = "Ungrouped"
        var color = "#AAB5D0"
        val tasks = mutableListOf<Task>()
        val seen = mutableSetOf<String>()

        fun flush() {
            if (tasks.isNotEmpty() || id != "ungrouped") sections += Section(id, title, color, tasks.toList())
            tasks.clear()
        }

        fun readChildren(parent: JSONObject, isRoot: Boolean) {
            val children = parent.optJSONArray("content") ?: return
            for (index in 0 until children.length()) {
                val block = children.optJSONObject(index) ?: continue
                val blockId = block.optString("id")
                val markdown = block.optString("markdown").ifBlank {
                    block.optJSONObject("title")?.optString("markdown").orEmpty()
                }
                val style = block.optString("textStyle")
                val info = block.optJSONObject("taskInfo")
                if (info != null || block.optString("listStyle") == "task") {
                    if (blockId.isNotBlank() && seen.add(blockId.lowercase())) {
                        val links = link.findAll(markdown).map { it.groupValues[2] }.toList() +
                            bareLink.findAll(link.replace(markdown, "")).map { it.value.trimEnd('.', ',', ')', ']') }.toList() +
                            block.optString("url")
                        val fallbackState = if (Regex("""^\s*[-*]\s+\[[xX]]""").containsMatchIn(markdown)) "done" else "todo"
                        tasks += Task(
                            blockId,
                            plain(markdown).ifBlank { block.optString("title").takeUnless { it.startsWith("{") }.orEmpty() }
                                .ifBlank { "Untitled task" },
                            info?.optString("state", fallbackState) ?: fallbackState,
                            info?.optString("scheduleDate")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                            links.filter(String::isNotBlank).distinct(),
                            canReorder = isRoot && block.optInt("indentationLevel") == 0 &&
                                (children.optJSONObject(index + 1)?.optInt("indentationLevel") ?: 0) == 0,
                        )
                    }
                } else if (isRoot && blockId.isNotBlank() && (
                    style in headingStyles || blockId.equals(PRIORITY_ID, true) ||
                        (style == "caption" && priorityHeading.matches(plain(markdown)))
                    )
                ) {
                    flush()
                    id = blockId
                    title = plain(markdown).ifBlank { "Untitled section" }
                    color = block.optString("colorDark").ifBlank { block.optString("color", "#AAB5D0") }
                }
                readChildren(block, false)
            }
        }
        readChildren(root, true)
        flush()
        return TaskList(sections)
    }

    private fun plain(markdown: String): String {
        val withoutTags = craftTags.replace(markdown, "")
        val content = heading.replace(checklist.replace(withoutTags, ""), "")
        return link.replace(content) { it.groupValues[1] }
            .replace(Regex("""(\*\*|__|~~)(.+?)\1"""), "$2")
            .replace(Regex("""(?<!\w)(\*|_)([^\n]+?)\1(?!\w)"""), "$2")
            .replace("`", "")
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .trim()
    }
}

internal fun countdown(date: LocalDate, today: LocalDate): String = when (val days = date.toEpochDay() - today.toEpochDay()) {
    0L -> "Today"
    1L -> "Tomorrow"
    in 2L..Long.MAX_VALUE -> "In ${days}d"
    else -> "Overdue"
}

internal val sample = TaskList(
    listOf(
        Section(PRIORITY_ID, "PRIORITY RN", "#6155F5", listOf(Task("p", "Review today’s priorities"), Task("q", "Pack for tomorrow"))),
        Section("deadline", "01 / DEADLINE", "#FF3F69", listOf(
            Task("r", "Renew bike insurance", date = LocalDate.now(craftZone).minusDays(2)),
            Task("t", "Book dentist appointment", date = LocalDate.now(craftZone)),
            Task("d", "Submit project outline", date = LocalDate.now(craftZone).plusDays(1)),
            Task("e", "Send final slides", date = LocalDate.now(craftZone).plusDays(5)),
        )),
        Section("soon", "02 / SOON", "#0088FF", listOf(Task("s", "Plan next week"))),
        Section("later", "03 / LATER", "#00C3D0", listOf(Task("l", "Try an editing tutorial", links = listOf("https://www.blackmagicdesign.com/products/davinciresolve/training")))),
        Section("others", "04 / OTHERS", "#34C759", listOf(Task("o", "Organize reference notes"), Task("done", "File receipts", "done"))),
    ),
)
