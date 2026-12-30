package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LedgerSearchTest {
    @Test
    fun foldsCaseAndCommonLatinDiacritics() {
        assertEquals("cafe resume strasse ae oe sao", LedgerSearch.fold("Café résumé Straße Æ Œ São"))
        assertEquals("soren", LedgerSearch.fold("Søren"))
        assertEquals("cafe", LedgerSearch.fold("cafe\u0301"))
    }

    @Test
    fun tokenizesUnicodeWordsAndDropsPunctuation() {
        assertEquals(listOf("cafe", "123", "rent"), LedgerSearch.tokens("Café, 123. rent!"))
        assertEquals(emptyList(), LedgerSearch.tokens(" — … "))
    }

    @Test
    fun matchesPartialTermsAcrossDifferentFields() {
        assertTrue(LedgerSearch.matches("cafe cash", listOf("Café on Main", "Cash account")))
        assertFalse(LedgerSearch.matches("cafe savings", listOf("Café on Main", "Cash account")))
    }

    @Test
    fun emptyQueryMatchesAndEmptyFieldsDoNot() {
        assertTrue(LedgerSearch.matches("  ", emptyList()))
        assertFalse(LedgerSearch.matches("—", listOf("—")))
        assertFalse(LedgerSearch.matches("coffee", listOf("", "Tea")))
    }

    @Test
    fun foldsUnicodeCaseWithoutChangingNonLatinLetters() {
        assertTrue(LedgerSearch.matches("МОСКВА", listOf("Mосква", "МОСКВА")))
        assertTrue(LedgerSearch.matches("東京", listOf("京都 / 東京")))
    }
}
