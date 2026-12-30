package com.josephlteif.pocketledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerSetupWizardTest {
    @Test
    fun shouldShowSetupOnlyWhenLedgerEmptyAndNotCompleted() {
        val empty = LedgerSnapshot(emptyList(), emptyList())
        assertTrue(LedgerSetupLogic.shouldShowSetupWizard(empty, setupCompleted = false))
        assertFalse(LedgerSetupLogic.shouldShowSetupWizard(empty, setupCompleted = true))

        val withAccount = LedgerSnapshot(listOf(LedgerAccount("a1", "Cash", "USD", 0L)), emptyList())
        assertFalse(LedgerSetupLogic.shouldShowSetupWizard(withAccount, setupCompleted = false))
    }

    @Test
    fun validateDraftRejectsBlankNameAndInvalidPrecision() {
        val (blankDraft, blankErr) = LedgerSetupLogic.validateDraft("   ", "cash", "USD", "0", true)
        assertNull(blankDraft)
        assertNotNull(blankErr)

        val (badLbpDraft, badLbpErr) = LedgerSetupLogic.validateDraft("Wallet", "cash", "LBP", "10.50", true)
        assertNull(badLbpDraft)
        assertNotNull(badLbpErr)

        val (validDraft, validErr) = LedgerSetupLogic.validateDraft(" Cash ", "cash", "USD", "125.50", true)
        assertNull(validErr)
        assertNotNull(validDraft)
        assertEquals("Cash", validDraft!!.name)
        assertEquals(12550L, validDraft.openingMinor)
        assertEquals(listOf("Food", "Bills", "Transport", "Shopping"), StarterCategoryNames)
    }
}
