package com.josephlteif.pocketledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalizedAmountTest {
    @Test fun localizedInputPreservesValueAndPrecision() {
        assertEquals(123456L, parseLocalizedMinor("١٬٢٣٤٫٥٦", "USD", '٫', '٬'))
        assertEquals(123456L, parseLocalizedMinor("1.234,56", "EUR", ',', '.'))
        assertEquals(123456L, parseLocalizedMinor("1234.56", "EUR", ',', '.'))
        assertEquals(1234L, parseLocalizedMinor("1,234", "LBP", '.', ','))
        assertNull(parseLocalizedMinor("1,23", "USD", '.', ','))
        assertNull(parseLocalizedMinor("12.345", "USD", '.', ','))
        assertNull(parseLocalizedMinor("1.2,345", "USD", '.', ','))
    }
}
