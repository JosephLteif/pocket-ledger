package com.josephlteif.pocketledger

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ReminderTest {
    @Test fun scheduleHonorsMinuteAcrossRunsAndOverridesDefaultLeadTime() {
        val item = LedgerScheduleEntity("s", "a", 250, true, "Rent", "MONTHLY", 2028, 1, 31,
            monthlyDay = 31, minuteOfDay = 14 * 60 + 35)
        val due = LocalDate.of(2028, 1, 31).atTime(14, 35).atZone(java.time.ZoneId.systemDefault()).toInstant()
        assertTrue(dueScheduleRecords(listOf(item), due.toEpochMilli() - 1).isEmpty())
        val record = dueScheduleRecords(listOf(item), due.toEpochMilli()).single()
        assertEquals(due.toEpochMilli(), record.entry.createdAt)
        assertEquals(LocalDate.of(2028, 2, 29).atTime(14, 35).atZone(java.time.ZoneId.systemDefault()).toInstant(), record.after.nextRunInstant())
        assertEquals(due, item.remindAt("atDue"))
        assertEquals(due.minusSeconds(86400), item.remindAt("oneDayBefore"))
        assertEquals(due.minusSeconds(3600), item.copy(reminderTiming = "oneHourBefore").remindAt("none"))
        assertEquals(due.minusSeconds(259200), item.copy(reminderTiming = "threeDaysBefore").remindAt("atDue"))
        assertEquals(due.minusSeconds(604800), item.remindAt("oneWeekBefore"))
        assertNull(item.copy(reminderTiming = "none").remindAt("atDue"))
        assertNull(item.copy(isEnabled = false).remindAt("atDue"))
    }

    @Test fun recordsAllMissedDatesAndDoesNotRepeatThem() {
        val schedule = LedgerScheduleEntity("s", "a", 250, true, "Rent", "MONTHLY", 2028, 1, 31, monthlyDay = 31)
        val now = localDateToEpochMillis(LocalDate.of(2028, 3, 31))
        val records = dueScheduleRecords(listOf(schedule, schedule.copy(isEnabled = false)), now)
        assertEquals(listOf(31, 29, 31), records.map { epochMillisToLocalDate(it.entry.createdAt).dayOfMonth })
        assertEquals(3, records.map { it.entry.id }.distinct().size)
        assertTrue(dueScheduleRecords(listOf(records.last().after), now).isEmpty())
    }

    @Test fun recordingOneTimeEarlyPreservesOriginalForUndoAndPreventsDuplicate() {
        val item = LedgerScheduleEntity("s", "a", 250, true, "", "ONCE", 2028, 2, 29)
        val due = localDateToEpochMillis(LocalDate.of(2028, 2, 29))
        assertFalse(item.recordOccurrence(due - 1).after.isEnabled)
        val record = item.recordOccurrence(due)
        assertEquals(item, record.before)
        assertFalse(record.after.isEnabled)
        assertEquals(due, record.after.lastRunDate)
    }

    @Test fun onlyOutstandingLoansOnTheirDueDayTrigger() {
        val today = LocalDate.of(2028, 2, 29)
        val loan = LedgerLoanEntity("id", "Person", "USD", true, 100, 50, dueDate = localDateToEpochMillis(today))
        assertTrue(loan.needsReminder(today))
        assertFalse(loan.needsReminder(today.minusDays(1)))
        assertFalse(loan.copy(settledMinor = 100).needsReminder(today))
        assertFalse(loan.copy(resolvedAt = 1L).needsReminder(today))
    }

    @Test fun onlyEnabledDueOrOverdueSchedulesTrigger() {
        val item = LedgerScheduleEntity("s", "a", 250, true, "", "MONTHLY", 2028, 2, 29)
        assertFalse(item.isDue(LocalDate.of(2028, 2, 28)))
        assertTrue(item.isDue(LocalDate.of(2028, 2, 29)))
        assertTrue(item.isDue(LocalDate.of(2028, 3, 1)))
        assertFalse(item.copy(isEnabled = false).isDue(LocalDate.of(2028, 3, 1)))
    }
}
