package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LedgerBackupCodecTest {
    @Test
    fun validatesBackupEnvelope() {
        assertTrue(LedgerBackupCodec.validateBackupEnvelope(BACKUP_FORMAT, 1, BACKUP_JSON))
    }

    @Test
    fun validatesBundleEnvelope() {
        assertTrue(LedgerBackupCodec.validateBundleEnvelope(
            BUNDLE_FORMAT, 1, BUNDLE_JSON, listOf(RECEIPT_ID), listOf(RECEIPT_ID),
        ))
    }

    @Test
    fun rejectsUnsupportedFormatsAndVersions() {
        assertFalse(LedgerBackupCodec.validateBackupEnvelope("other", 1, BACKUP_JSON))
        assertFalse(LedgerBackupCodec.validateBackupEnvelope(BACKUP_FORMAT, 0, BACKUP_JSON))
        assertFalse(LedgerBackupCodec.validateBackupEnvelope(BACKUP_FORMAT, 2, BACKUP_JSON))
        assertFalse(LedgerBackupCodec.validateBundleEnvelope("other", 1, BUNDLE_JSON, emptyList(), emptyList()))
        assertFalse(LedgerBackupCodec.validateBundleEnvelope(BUNDLE_FORMAT, 2, BUNDLE_JSON, emptyList(), emptyList()))
    }

    @Test
    fun rejectsDuplicateReceiptIds() {
        assertFalse(LedgerBackupCodec.validateBundleEnvelope(
            BUNDLE_FORMAT, 1, BUNDLE_JSON, listOf(RECEIPT_ID, RECEIPT_ID), listOf(RECEIPT_ID),
        ))
        assertFalse(LedgerBackupCodec.validateBundleEnvelope(
            BUNDLE_FORMAT, 1, BUNDLE_JSON, listOf(RECEIPT_ID), listOf(RECEIPT_ID, RECEIPT_ID),
        ))
    }

    @Test
    fun rejectsUnrecognizedReceiptIds() {
        assertFalse(LedgerBackupCodec.validateBundleEnvelope(
            BUNDLE_FORMAT, 1, BUNDLE_JSON, listOf(RECEIPT_ID), emptyList(),
        ))
    }

    @Test
    fun rejectsInvalidSchemaJson() {
        assertFalse(LedgerBackupCodec.validateBackupEnvelope(BACKUP_FORMAT, 1, "not json"))
        assertFalse(LedgerBackupCodec.validateBackupEnvelope(
            BACKUP_FORMAT, 1, BACKUP_JSON.replace("\"transactions\":[]", "\"transactions\":null"),
        ))
        assertFalse(LedgerBackupCodec.validateBundleEnvelope(
            BUNDLE_FORMAT, 1, BUNDLE_JSON.replace("\"categories\":[]", "\"categories\":null"), emptyList(), emptyList(),
        ))
    }

    @Test
    fun validatesCanonicalUuidStrings() {
        assertTrue(LedgerBackupCodec.isValidUuid(RECEIPT_ID))
        assertTrue(LedgerBackupCodec.isValidUuid(RECEIPT_ID.uppercase()))
        assertFalse(LedgerBackupCodec.isValidUuid("12345678-1234-1234-1234-12345678901g"))
        assertFalse(LedgerBackupCodec.isValidUuid("123456781234-1234-1234-123456789012"))
    }

    @Test
    fun convertsMonthKeys() {
        val key = LedgerBackupCodec.makeMonthKey(2026, 12)
        assertEquals(202612, key)
        assertEquals(2026, LedgerBackupCodec.monthKeyYear(key))
        assertEquals(12, LedgerBackupCodec.monthKeyMonth(key))
    }

    private companion object {
        const val BACKUP_FORMAT = "pocket-ledger-backup"
        const val BUNDLE_FORMAT = "pocket-ledger-backup-bundle"
        const val RECEIPT_ID = "550e8400-e29b-41d4-a716-446655440000"
        const val BACKUP_JSON = """{"format":"pocket-ledger-backup","version":1,"data":{"accounts":[],"transactions":[],"categories":[]}}"""
        const val BUNDLE_JSON = """{"format":"pocket-ledger-backup-bundle","version":1,"data":{"accounts":[],"transactions":[],"categories":[],"attachments":[{"id":"550e8400-e29b-41d4-a716-446655440000"}]},"attachments":[{"id":"550e8400-e29b-41d4-a716-446655440000","data":"AQ=="}]}"""
    }
}
