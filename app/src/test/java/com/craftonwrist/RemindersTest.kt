package com.craftonwrist

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZonedDateTime

class RemindersTest {
    private val date = LocalDate.parse("2026-12-03")
    private val tasks = TaskList(listOf(Section(
        PRIORITY_ID, "Focus", "#6155F5",
        listOf(Task("a", "Due now", date = date), Task("b", "Due tomorrow", date = date.plusDays(1)),
            Task("c", "Done", state = "done", date = date)),
    )))
    private val settings = ReminderSettings(briefing = true, priority = true)

    @Test
    fun schedulesDateOnlyRemindersUsingIndiaLocalTime() {
        val tooEarly = ZonedDateTime.parse("2026-12-03T02:29:00Z")
        assertTrue(dueReminders(tasks, tooEarly, settings).isEmpty())
        val due = dueReminders(tasks, tooEarly.plusMinutes(1), settings)
        assertEquals(setOf("briefing", "same-day", "day-before", "priority"), due.map { it.kind }.toSet())
        assertTrue(due.all { it.day == date })
        assertEquals("Due now", due.first { it.kind == "same-day" }.body)
    }

    @Test
    fun deadlineRemindersOpenTheirOwnTask() {
        val now = ZonedDateTime.parse("2026-12-03T08:00:00+05:30[Asia/Kolkata]")
        val due = dueReminders(tasks, now, settings)
        assertEquals("task/a", due.single { it.kind == "same-day" }.screen)
        assertEquals("task/b", due.single { it.kind == "day-before" }.screen)
        assertEquals("priority", due.single { it.kind == "priority" }.screen)
    }

    @Test
    fun briefingPreviewLeadsWithPendingDeadlineCounts() {
        val now = ZonedDateTime.parse("2026-12-03T08:00:00+05:30[Asia/Kolkata]")
        val briefing = dueReminders(tasks, now, settings).single { it.kind == "briefing" }
        assertEquals("1 due today · 1 due tomorrow", briefing.body.lineSequence().first())
        assertEquals("2 priority · 2 pending", briefing.body.lineSequence().last())

        val tomorrowBriefing = dueReminders(tasks, now.plusDays(1), settings).single { it.kind == "briefing" }
        assertEquals("1 due today · 0 due tomorrow", tomorrowBriefing.body.lineSequence().first())
    }

    @Test
    fun alignsDailyWorkToIstBeforeAndAfterTheTargetMinute() {
        val before = ZonedDateTime.parse("2026-12-03T02:29:59Z")
        val today = ZonedDateTime.parse("2026-12-03T08:00:00+05:30[Asia/Kolkata]")
        assertEquals(today, nextReminderTime(before, settings))
        assertEquals(today.plusDays(1), nextReminderTime(before.plusSeconds(1), settings))
        assertEquals(today.plusDays(1), nextReminderTime(before.plusHours(12), settings))
    }

    @Test
    fun repeatedChecksDeduplicateRemindersAndNextDayGetsNewKeys() {
        val now = ZonedDateTime.parse("2026-12-03T08:00:00+05:30[Asia/Kolkata]")
        val due = dueReminders(tasks, now, settings)
        val sent = unseenReminders(due + due, emptySet())
        assertEquals(due.size, sent.size)
        val delivered = sent.map(Reminder::key).toSet()
        assertTrue(unseenReminders(dueReminders(tasks, now.plusMinutes(40), settings), delivered).isEmpty())
        val nextDay = unseenReminders(dueReminders(tasks, now.plusDays(1), settings), delivered)
        assertEquals("Due tomorrow", nextDay.first { it.kind == "same-day" }.body)
    }


    @Test
    fun aNewlyScheduledTaskStillGetsItsOwnReminder() {
        val now = ZonedDateTime.parse("2026-12-03T08:00:00+05:30[Asia/Kolkata]")
        val sent = dueReminders(tasks, now, settings).map(Reminder::key).toSet()
        val section = tasks.sections.single()
        val updated = TaskList(listOf(section.copy(tasks = section.tasks + Task("new", "Added", date = date))))
        val due = unseenReminders(dueReminders(updated, now, settings), sent)
        assertEquals(listOf("new"), due.map { it.taskId })
    }

    @Test
    fun respectsDisabledReminders() {
        val now = ZonedDateTime.parse("2026-12-03T08:00:00+05:30[Asia/Kolkata]")
        assertTrue(dueReminders(tasks, now, ReminderSettings(dayBefore = false, sameDay = false)).isEmpty())
    }
}
