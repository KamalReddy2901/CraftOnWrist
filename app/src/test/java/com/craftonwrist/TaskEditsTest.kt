package com.craftonwrist

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TaskEditsTest {
    @Test
    fun completionWritesOnlyTaskStateAndIdentifiesTheAcknowledgedBlock() {
        val edit = TaskEdit.SetCompleted("TASK", completed = true)
        val block = edit.requestBody().getJSONArray("blocks").getJSONObject(0)
        assertEquals(setOf("id", "listStyle", "taskInfo"), block.keys().asSequence().toSet())
        assertEquals("done", block.getJSONObject("taskInfo").getString("state"))
        assertEquals(1, block.getJSONObject("taskInfo").length())
        assertTrue(edit.acknowledged(JSONObject("""{"items":[{"id":"task"}]}""")))
        assertFalse(edit.acknowledged(JSONObject("""{"items":[{"id":"another"}]}""")))
    }

    @Test
    fun dragPreviewMovesAcrossSeveralRowsAndKeepsOtherTasksInOrder() {
        val tasks = listOf("a", "b", "c", "d").map { Task(it, it) }
        val down = TaskEdit.Move("section", "a", "d", before = false)
        val up = TaskEdit.Move("section", "d", "b", before = true)
        assertEquals(listOf("b", "c", "d", "a"), down.previewOrder(tasks).map(Task::id))
        assertEquals(listOf("a", "d", "b", "c"), up.previewOrder(tasks).map(Task::id))
        assertEquals(tasks, down.copy(siblingId = "missing").previewOrder(tasks))
    }

    @Test
    fun movingUsesSiblingPositionAndRejectsCrossSectionOrNestedMoves() {
        val tasks = CraftParser.parse(JSONObject("""
            {"id":"$DOCUMENT_ID","type":"page","content":[
               {"id":"one","textStyle":"h2","markdown":"First"},
               {"id":"a","taskInfo":{"state":"todo"}},
               {"id":"b","taskInfo":{"state":"todo"}},
               {"id":"parent","taskInfo":{"state":"todo"}},
               {"id":"nested","indentationLevel":1,"taskInfo":{"state":"todo"}},
               {"id":"two","textStyle":"h2","markdown":"Second"},
               {"id":"c","taskInfo":{"state":"todo"}}
            ]}
        """))
        val edit = TaskEdit.Move("one", "a", "b", before = false)
        assertNull(edit.validate(tasks))
        assertEquals("after", edit.requestBody().getJSONObject("position").getString("position"))
        assertEquals("b", edit.requestBody().getJSONObject("position").getString("siblingId"))
        assertTrue(edit.acknowledged(JSONObject("""{"items":["a"]}""")))
        assertNotNull(edit.copy(siblingId = "c").validate(tasks))
        assertNotNull(edit.copy(siblingId = "nested").validate(tasks))
        assertNotNull(edit.copy(siblingId = "parent").validate(tasks))
    }
}
