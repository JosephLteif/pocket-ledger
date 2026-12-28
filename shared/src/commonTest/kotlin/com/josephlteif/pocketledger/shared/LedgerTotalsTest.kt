package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LedgerTotalsTest {
    @Test
    fun sumsSignedMinorUnitsExactly() {
        assertEquals(0L, LedgerTotals.sumMinorUnits(emptyList()))
        assertEquals(900L, LedgerTotals.sumMinorUnits(listOf(1250L, -350L)))
        assertEquals(-1L, LedgerTotals.sumMinorUnits(listOf(Long.MAX_VALUE, Long.MIN_VALUE)))
        assertEquals(9_007_199_254_740_993L, LedgerTotals.sumMinorUnits(listOf(9_007_199_254_740_992L, 1L)))
    }

    @Test
    fun rejectsOverflowInEitherDirection() {
        assertNull(LedgerTotals.sumMinorUnits(listOf(Long.MAX_VALUE, 1L)))
        assertNull(LedgerTotals.sumMinorUnits(listOf(Long.MIN_VALUE, -1L)))
    }
}
