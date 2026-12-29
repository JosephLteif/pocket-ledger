package com.josephlteif.pocketledger

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ReminderTest {
    @Test fun onlyEnabledDueOrOverdueSchedulesTrigger() {
        val item = LedgerScheduleEntity("s", "a", 250, true, "", "MONTHLY", 2028, 2, 29)
        assertFalse(item.isDue(LocalDate.of(2028, 2, 28)))
        assertTrue(item.isDue(LocalDate.of(2028, 2, 29)))
        assertTrue(item.isDue(LocalDate.of(2028, 3, 1)))
        assertFalse(item.copy(isEnabled = false).isDue(LocalDate.of(2028, 3, 1)))
    }
}
