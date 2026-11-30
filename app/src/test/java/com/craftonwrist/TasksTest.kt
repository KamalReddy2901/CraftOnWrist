package com.craftonwrist

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class TasksTest {
    @Test
    fun connectorShapePreservesDocumentOrderAndRenamedSection() {
        val list = CraftParser.parse(JSONObject("""
            {"data": [{"id":"$DOCUMENT_ID","type":"page","content":[
                {"id":"$PRIORITY_ID","textStyle":"caption","color":"#6155F5","markdown":"<caption>Focus</caption>"},
                {"id":"a","listStyle":"task","taskInfo":{"state":"todo"},"markdown":"- [ ] Alpha"},
                {"id":"later","textStyle":"h2","color":"#00C3D0","colorDark":"#50E3DD",
                    "markdown":"<callout>## 03 / LATER</callout>"},
                {"id":"c","listStyle":"task","taskInfo":{"state":"done"},"markdown":"- [x] Done"},
                {"id":"d","listStyle":"task","taskInfo":{"state":"canceled"},"markdown":"- [-] Cancelled"},
                {"id":"e","type":"richUrl","listStyle":"task","taskInfo":{"state":"todo"},
                    "markdown":"- [ ] [Read the guide](https://example.org/guide)",
                    "url":"https://example.org/guide"},
                {"id":"soon","textStyle":"h2","markdown":"## Read next"},
                {"id":"b","type":"page","title":{"markdown":"Nested tasks"},"content":[
                    {"id":"f","listStyle":"task","markdown":"- [ ] Visit https://example.org/work."}
                ]}
            ]}]}
        """))
        assertEquals(listOf("Focus", "03 / LATER", "Read next"), list.sections.map { it.name })
        assertEquals(PRIORITY_ID, list.priority?.id)
        assertEquals("#50E3DD", list.sections[1].color)
        assertEquals(listOf("c", "d", "e"), list.sections[1].tasks.map { it.id })
        assertEquals(listOf("e"), list.sections[1].pending.map { it.id })
        assertEquals("Read the guide", list.sections[1].pending.single().title)
        assertEquals(listOf("https://example.org/guide"), list.sections[1].pending.single().links)
        assertEquals(listOf("https://example.org/work"), list.sections[2].pending.single().links)
        assertEquals(3, list.pendingCount)
    }

    @Test
    fun usesScheduleDateWithoutTimezoneShiftAndSortsPendingDeadlines() {
        val list = CraftParser.parse(JSONObject("""
            {"id":"$DOCUMENT_ID","type":"page","content":[
                {"id":"later","listStyle":"task","taskInfo":{"state":"todo","scheduleDate":"2026-12-31"}},
                {"id":"today","listStyle":"task","taskInfo":{"state":"todo","scheduleDate":"2026-12-03","deadlineDate":"2030-04-05"}},
                {"id":"before","listStyle":"task","taskInfo":{"state":"todo","scheduleDate":"2026-12-02"}},
                {"id":"invalid","listStyle":"task","taskInfo":{"state":"todo","scheduleDate":"2026-02-31"}},
                {"id":"done","listStyle":"task","taskInfo":{"state":"done","scheduleDate":"2026-12-04"}},
                {"id":"other-date","listStyle":"task","taskInfo":{"state":"todo","deadlineDate":"2026-12-04"}}
            ]}
        """))
        val today = LocalDate.parse("2026-12-03")
        assertEquals(listOf("today", "later"), list.upcoming(today).map { it.id })
        assertEquals(today, list.upcoming(today).first().date)
        assertEquals(listOf("before"), list.overdue(today).map { it.id })
        assertEquals("Today", countdown(today, today))
        assertEquals("Tomorrow", countdown(today.plusDays(1), today))
        assertEquals("Overdue", countdown(today.minusDays(1), today))
    }

    @Test
    fun supportsEmptyDocumentsAndRejectsUnrelatedPayloads() {
        val list = CraftParser.parse(JSONObject("""{"id":"$DOCUMENT_ID","type":"page","content":[]}"""))
        assertEquals(0, list.pendingCount)
        assertThrows(IllegalArgumentException::class.java) {
            CraftParser.parse(JSONObject("""{"id":"other","type":"page","content":[]}"""))
        }
    }

    @Test
    fun eachRefreshUsesFreshDocumentGroupingAndStatus() {
        fun parse(children: String) = CraftParser.parse(JSONObject("""{"id":"$DOCUMENT_ID","type":"page","content":[$children]}"""))
        val old = parse("""
            {"id":"h","textStyle":"h2","markdown":"## First"},
            {"id":"t","listStyle":"task","markdown":"- [ ] Open"},
            {"id":"d","listStyle":"task","markdown":"- [ ] Removed"}
        """)
        val updated = parse("""
            {"id":"new","textStyle":"h2","markdown":"## New"},
            {"id":"n","listStyle":"task","markdown":"- [ ] Added"},
            {"id":"h","textStyle":"h2","markdown":"## Renamed"},
            {"id":"t","listStyle":"task","markdown":"- [x] Finished"}
        """)
        assertEquals(2, old.pendingCount)
        assertEquals(1, updated.pendingCount)
        assertEquals(listOf("New", "Renamed"), updated.sections.map(Section::name))
        assertEquals("Finished", updated.sections[1].tasks.single().title)
    }
}
