package com.craftonwrist

import org.json.JSONArray
import org.json.JSONObject

internal sealed interface TaskEdit {
    val taskId: String
    val endpoint: String
    fun requestBody(): JSONObject
    fun validate(tasks: TaskList): String?

    data class SetCompleted(override val taskId: String, val completed: Boolean) : TaskEdit {
        override val endpoint = "/blocks"

        override fun requestBody(): JSONObject {
            val block = JSONObject().put("id", taskId).put("listStyle", "task")
                .put("taskInfo", JSONObject().put("state", if (completed) "done" else "todo"))
            return JSONObject().put("blocks", JSONArray().put(block))
        }

        override fun validate(tasks: TaskList): String? {
            val task = tasks.sections.asSequence().flatMap { it.tasks.asSequence() }.firstOrNull { it.id == taskId }
            return when {
                task == null -> "This task is no longer in the Craft document."
                !task.canChangeCompletion -> "Craft no longer allows this task to be checked off."
                task.pending != completed -> "Craft already has the requested task state."
                else -> null
            }
        }
    }

    data class Move(
        val sectionId: String,
        override val taskId: String,
        val siblingId: String,
        val before: Boolean,
    ) : TaskEdit {
        override val endpoint = "/blocks/move"

        override fun requestBody(): JSONObject = JSONObject()
            .put("blockIds", JSONArray().put(taskId))
            .put("position", JSONObject().put("position", if (before) "before" else "after").put("siblingId", siblingId))

        fun previewOrder(tasks: List<Task>): List<Task> {
            val source = tasks.firstOrNull { it.id == taskId } ?: return tasks
            if (taskId == siblingId || tasks.none { it.id == siblingId }) return tasks
            return tasks.toMutableList().apply {
                remove(source)
                val siblingIndex = indexOfFirst { it.id == siblingId }
                add(if (before) siblingIndex else siblingIndex + 1, source)
            }
        }

        override fun validate(tasks: TaskList): String? {
            val section = tasks.sections.firstOrNull { it.id == sectionId }
            val siblings = section?.tasks.orEmpty().filter(Task::canReorder)
            if (taskId == siblingId || siblings.none { it.id == taskId } || siblings.none { it.id == siblingId }) {
                return "The task order changed in Craft. Choose the task again."
            }
            return null
        }
    }

    fun acknowledged(response: JSONObject): Boolean {
        val items = response.optJSONArray("items") ?: return false
        return (0 until items.length()).any { index ->
            val id = items.optJSONObject(index)?.optString("id") ?: items.optString(index)
            id.equals(taskId, ignoreCase = true)
        }
    }
}
