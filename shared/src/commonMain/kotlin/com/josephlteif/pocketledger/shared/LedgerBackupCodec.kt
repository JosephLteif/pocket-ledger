package com.josephlteif.pocketledger.shared

object LedgerBackupCodec {
    const val BACKUP_FORMAT = "pocket-ledger-backup"
    const val BUNDLE_FORMAT = "pocket-ledger-backup-bundle"
    const val CURRENT_VERSION = 1
    const val MAX_RECEIPT_BYTES = 1_572_864
    const val MAX_BACKUP_BYTES = 12 * 1024 * 1024

    fun validateBackupEnvelope(format: String, version: Int, payloadJson: String): Boolean {
        if (format != BACKUP_FORMAT || version !in 1..CURRENT_VERSION) return false
        return hasValidPayloadVersion(payloadJson, version)
    }

    fun validateBundleEnvelope(
        format: String,
        version: Int,
        payloadJson: String,
        attachmentIds: List<String>,
        referencedAttachmentIds: List<String>,
    ): Boolean {
        if (format != BUNDLE_FORMAT || version !in 1..CURRENT_VERSION) return false
        if (!hasUniqueValidIds(attachmentIds) || !hasUniqueValidIds(referencedAttachmentIds)) return false
        if (!referencedAttachmentIds.toSet().containsAll(attachmentIds)) return false
        return hasValidPayloadVersion(payloadJson, version)
    }

    fun isValidUuid(text: String): Boolean {
        if (text.length != 36) return false
        for (index in text.indices) {
            val character = text[index]
            if (index == 8 || index == 13 || index == 18 || index == 23) {
                if (character != '-') return false
            } else if (character !in '0'..'9' && character !in 'a'..'f' && character !in 'A'..'F') {
                return false
            }
        }
        return true
    }

    fun monthKeyYear(key: Int): Int = key / 100

    fun monthKeyMonth(key: Int): Int = key % 100

    fun makeMonthKey(year: Int, month: Int): Int = year * 100 + month

    private fun hasUniqueValidIds(ids: List<String>): Boolean =
        ids.size == ids.toSet().size && ids.all(::isValidUuid)

    private fun hasValidPayloadVersion(payloadJson: String, version: Int): Boolean {
        val inspection = LedgerBackupSchema.inspectPayloadJson(payloadJson)
        return inspection.error == null && inspection.payloadVersion == version
    }
}
