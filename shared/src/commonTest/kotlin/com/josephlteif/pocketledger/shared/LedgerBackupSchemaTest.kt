package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LedgerBackupSchemaTest {
    @Test
    fun validatesIosEnvelopesAndRejectsAmbiguousVersions() {
        val data = """{"accounts":[],"transactions":[],"categories":[]}"""
        val backup = """{"format":"pocket-ledger-backup","version":1,"data":$data}"""
        val bundle = """{"format":"pocket-ledger-backup-bundle","version":1,"data":$data,"attachments":[]}"""
        assertNull(LedgerBackupSchema.inspectPayloadJson(backup).error)
        assertNull(LedgerBackupSchema.inspectPayloadJson(bundle).error)
        assertEquals(BackupValidationError.UNSUPPORTED_FUTURE_VERSION,
            LedgerBackupSchema.inspectPayloadJson(backup.replace(":1,", ":2,")).error)
        assertEquals(BackupValidationError.INVALID_JSON_OBJECT,
            LedgerBackupSchema.inspectPayloadJson(backup.replace(":1,", """:1,"version":1,""")).error)
        assertEquals(BackupValidationError.MISSING_REQUIRED_SECTION,
            LedgerBackupSchema.inspectPayloadJson(backup.replace("transactions", "missing")).error)
    }

    @Test
    fun acceptsValidV1Payload() {
        val payload = """
            {
              "payloadVersion": 1,
              "accounts": [{"id": "acc-1", "name": "Cash"}],
              "transactions": [],
              "categories": [{"id": "cat-1", "name": "Food"}]
            }
        """.trimIndent()

        val result = LedgerBackupSchema.inspectPayloadJson(payload)
        assertEquals(CURRENT_PAYLOAD_VERSION, result.payloadVersion)
        assertNull(result.error)
    }

    @Test
    fun rejectsEmptyAndWhitespacePayloads() {
        assertEquals(
            BackupInspection(null, BackupValidationError.EMPTY_PAYLOAD),
            LedgerBackupSchema.inspectPayloadJson(""),
        )
        assertEquals(
            BackupInspection(null, BackupValidationError.EMPTY_PAYLOAD),
            LedgerBackupSchema.inspectPayloadJson("   \n\t  "),
        )
    }

    @Test
    fun rejectsNonObjectOrMalformedJson() {
        val invalidPayloads = listOf(
            "[]",
            "\"hello\"",
            "123",
            "{\"payloadVersion\": 1",
            "{\"payloadVersion\": 1} trailing",
        )

        for (payload in invalidPayloads) {
            assertEquals(
                BackupInspection(null, BackupValidationError.INVALID_JSON_OBJECT),
                LedgerBackupSchema.inspectPayloadJson(payload),
            )
        }
    }

    @Test
    fun rejectsMissingAndInvalidPayloadVersions() {
        val missingVersion = """{"accounts": [], "transactions": [], "categories": []}"""
        assertEquals(
            BackupInspection(null, BackupValidationError.MISSING_PAYLOAD_VERSION),
            LedgerBackupSchema.inspectPayloadJson(missingVersion),
        )

        val nestedOnlyVersion = """
            {
              "meta": {"payloadVersion": 1},
              "accounts": [],
              "transactions": [],
              "categories": []
            }
        """.trimIndent()
        assertEquals(
            BackupInspection(null, BackupValidationError.MISSING_PAYLOAD_VERSION),
            LedgerBackupSchema.inspectPayloadJson(nestedOnlyVersion),
        )

        val zeroVersion = """{"payloadVersion": 0, "accounts": [], "transactions": [], "categories": []}"""
        assertEquals(
            BackupInspection(0, BackupValidationError.INVALID_PAYLOAD_VERSION),
            LedgerBackupSchema.inspectPayloadJson(zeroVersion),
        )

        val negativeVersion = """{"payloadVersion": -1, "accounts": [], "transactions": [], "categories": []}"""
        assertEquals(
            BackupInspection(-1, BackupValidationError.INVALID_PAYLOAD_VERSION),
            LedgerBackupSchema.inspectPayloadJson(negativeVersion),
        )

        val stringVersion = """{"payloadVersion": "1", "accounts": [], "transactions": [], "categories": []}"""
        assertEquals(
            BackupInspection(null, BackupValidationError.INVALID_PAYLOAD_VERSION),
            LedgerBackupSchema.inspectPayloadJson(stringVersion),
        )
    }

    @Test
    fun rejectsFutureV2PayloadWithoutDowngrading() {
        val futurePayload = """
            {
              "payloadVersion": 2,
              "accounts": [],
              "transactions": [],
              "categories": []
            }
        """.trimIndent()

        assertEquals(
            BackupInspection(2, BackupValidationError.UNSUPPORTED_FUTURE_VERSION),
            LedgerBackupSchema.inspectPayloadJson(futurePayload),
        )
    }

    @Test
    fun rejectsPayloadsMissingRequiredSections() {
        val missingCategories = """{"payloadVersion": 1, "accounts": [], "transactions": []}"""
        assertEquals(
            BackupInspection(1, BackupValidationError.MISSING_REQUIRED_SECTION),
            LedgerBackupSchema.inspectPayloadJson(missingCategories),
        )

        val missingTransactions = """{"payloadVersion": 1, "accounts": [], "categories": []}"""
        assertEquals(
            BackupInspection(1, BackupValidationError.MISSING_REQUIRED_SECTION),
            LedgerBackupSchema.inspectPayloadJson(missingTransactions),
        )

        val nullAccounts = """{"payloadVersion": 1, "accounts": null, "transactions": [], "categories": []}"""
        assertEquals(
            BackupInspection(1, BackupValidationError.MISSING_REQUIRED_SECTION),
            LedgerBackupSchema.inspectPayloadJson(nullAccounts),
        )
    }
}
