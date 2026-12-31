package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.ExchangeRateSpec
import com.josephlteif.pocketledger.shared.LedgerBackupCodec
import com.josephlteif.pocketledger.shared.LedgerBackupSchema
import com.josephlteif.pocketledger.shared.LedgerBalances
import com.josephlteif.pocketledger.shared.LedgerConversion
import com.josephlteif.pocketledger.shared.TransferLeg
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Base64

// Keep individual Room values safely below the SQLite CursorWindow limit.
const val MAX_RECEIPT_BYTES = LedgerBackupCodec.MAX_RECEIPT_BYTES
internal const val MAX_BACKUP_BYTES = LedgerBackupCodec.MAX_BACKUP_BYTES

fun LedgerSnapshot.isEmptyForImport() = accounts.isEmpty() && categories.isEmpty() && entries.isEmpty() &&
    budgets.isEmpty() && budgetLimits.isEmpty() && budgetHistory.isEmpty() && loans.isEmpty() &&
    loanPayments.isEmpty() && loanContacts.isEmpty() && schedules.isEmpty() && templates.isEmpty() &&
    savingsGoals.isEmpty() && exchangeRates.isEmpty() && receipts.isEmpty() && archive == null &&
    metalPurchases.isEmpty() && metalSales.isEmpty() && metalPrices.isEmpty() && metalQuotes.isEmpty() &&
    investmentEntries.isEmpty()

/** The caller holds the Room transaction for all rows, including receipt contents. */
suspend fun LedgerDao.insertBackup(snapshot: LedgerSnapshot) {
    snapshot.accounts.forEach { insert(it) }
    snapshot.categories.forEach { insert(it) }
    insertAll(snapshot.entries)
    snapshot.budgets.forEach { insert(it) }
    snapshot.budgetLimits.forEach { insert(it) }
    snapshot.budgetHistory.forEach { insert(it) }
    snapshot.loans.forEach { insert(it) }
    snapshot.loanPayments.forEach { insert(it) }
    snapshot.loanContacts.forEach { insert(it) }
    snapshot.exchangeRates.forEach { upsert(it) }
    snapshot.savingsGoals.forEach { insert(it) }
    snapshot.schedules.forEach { insert(it) }
    snapshot.templates.forEach { insert(it) }
    snapshot.receipts.forEach { insert(it) }
    snapshot.metalPurchases.forEach { insert(it) }
    snapshot.metalSales.forEach { insert(it) }
    snapshot.metalPrices.forEach { upsert(it) }
    snapshot.metalQuotes.forEach { upsert(it) }
    snapshot.investmentEntries.forEach { insert(it) }
    snapshot.archive?.let { insert(it) }
}

suspend fun LedgerDao.clearAllData() {
    clearReceipts()
    clearMetalSales()
    clearMetalPurchases()
    clearMetalPrices()
    clearMetalQuotes()
    clearInvestmentEntries()
    clearLoanPayments()
    clearEntries()
    clearBudgets()
    clearBudgetLimits()
    clearBudgetHistory()
    clearLoans()
    clearLoanContacts()
    clearExchangeRates()
    clearSavingsGoals()
    clearSchedules()
    clearTemplates()
    clearCategories()
    clearAccounts()
    clearArchive()
}

internal fun JSONObject.rows(key: String): List<JSONObject> {
    if (!has(key)) return emptyList()
    val array = getJSONArray(key)
    return List(array.length()) { array.getJSONObject(it) }
}

private fun JSONObject.optional(key: String) = if (isNull(key)) null else get(key).toString()
private fun JSONObject.required(key: String) = (get(key) as String).also { require(it.isNotBlank()) }
private fun JSONObject.id() = required("id").also { require(LedgerBackupCodec.isValidUuid(it)) }
private fun JSONObject.metalQuote() = LedgerMetalQuoteEntity(
    metal = required("metal"),
    usdPricePerTroyOunce = get("usdPricePerTroyOunce").toString().toBigDecimal().stripTrailingZeros().toPlainString(),
    fetchedAt = Instant.parse(required("fetchedAt")).toEpochMilli(),
    sourceName = optional("sourceName") ?: "gold-api.com",
)
private fun JSONObject.units(key: String) = get(key).toString().toLong()
private fun JSONObject.money(key: String, currency: String): Long {
    val amount = getJSONObject(key)
    require(amount.required("currency") == currency)
    return amount.units("minorUnits")
}

internal fun JSONObject.rate() = ExchangeRateSpec(
    required("baseCurrency"), required("quoteCurrency"),
    get("quoteUnitsPerBaseUnit").toString().toBigDecimal().toPlainString(),
)

private fun JSONObject.date(key: String) = Instant.parse(required(key)).atZone(ZoneId.systemDefault()).toLocalDate()
private fun LocalDate.monthKey() = LedgerBackupCodec.makeMonthKey(year, monthValue)
private fun JSONObject.monthKey(): Int {
    val month = YearMonth.of(getInt("year"), getInt("month"))
    return LedgerBackupCodec.makeMonthKey(month.year, month.monthValue)
}

private fun List<JSONObject>.indexed() = associateBy { it.id() }.also { require(it.size == size) }

fun parseV1BackupJson(json: String): LedgerSnapshot? = try {
    require(json.toByteArray().size <= LedgerBackupCodec.MAX_BACKUP_BYTES)
    val root = JSONObject(json)
    val wrapped = root.has("format")
    val data = if (wrapped) root.getJSONObject("data") else root
    if (wrapped) {
        val format = root.getString("format")
        val version = root.get("version").toString().toInt()
        val isValidEnvelope = if (format == LedgerBackupCodec.BUNDLE_FORMAT) {
            LedgerBackupCodec.validateBundleEnvelope(
                format,
                version,
                json,
                root.rows("attachments").map { it.required("id") },
                data.rows("attachments").map { it.required("id") },
            )
        } else {
            LedgerBackupCodec.validateBackupEnvelope(format, version, json)
        }
        require(isValidEnvelope)
    } else {
        require(LedgerBackupSchema.inspectPayloadJson(json).error == null)
    }
    val placeholderAccountIds = mutableSetOf<String>()
    val metalPurchases = mutableListOf<LedgerMetalPurchaseEntity>()
    val metalSales = mutableListOf<LedgerMetalSaleEntity>()
    val metalPrices = mutableListOf<LedgerMetalPriceEntity>()
    val metalQuotes = data.rows("metalQuotes").map { it.metalQuote() }
    require(metalQuotes.distinctBy { it.metal }.size == metalQuotes.size)
    val investmentEntries = mutableListOf<LedgerInvestmentEntryEntity>()
    val accounts = data.rows("accounts").indexed().mapNotNull { (id, a) ->
        val currency = a.required("currency")
        require(currency in setOf("USD", "EUR", "LBP"))
        if (a.optBoolean("androidLegacyPlaceholder")) {
            require(a.getBoolean("isArchived") && !a.getBoolean("includeInTotals") &&
                a.required("type") == "loan" && a.money("openingBalance", currency) == 0L)
            placeholderAccountIds.add(id)
            return@mapNotNull null
        }
        val tracking = a.optJSONObject("tracking")
        if (tracking != null) {
            tracking.rows("metalPurchases").forEach { p ->
                val pid = p.id()
                val txIds = p.optJSONArray("transactionIDs")
                val fundingTx = if (txIds != null && txIds.length() > 0) txIds.getString(0) else null
                metalPurchases.add(
                    LedgerMetalPurchaseEntity(
                        id = pid,
                        accountId = id,
                        metal = p.required("metal"),
                        description = p.optString("description", ""),
                        date = Instant.parse(p.required("date")).toEpochMilli(),
                        enteredAt = if (!p.isNull("enteredAt")) Instant.parse(p.required("enteredAt")).toEpochMilli() else 0L,
                        quantity = p.get("quantity").toString(),
                        weightPerItem = p.get("weightPerItem").toString(),
                        unit = p.required("unit"),
                        purity = p.get("purity").toString(),
                        totalCostMinor = p.money("totalCost", currency),
                        currency = currency,
                        fundingTxId = fundingTx,
                    ),
                )
                p.rows("sales").forEach { s ->
                    metalSales.add(
                        LedgerMetalSaleEntity(
                            id = s.id(),
                            purchaseId = pid,
                            date = Instant.parse(s.required("date")).toEpochMilli(),
                            enteredAt = if (!s.isNull("enteredAt")) Instant.parse(s.required("enteredAt")).toEpochMilli() else 0L,
                            weightGrams = s.get("weightGrams").toString(),
                            proceedsMinor = s.money("proceeds", currency),
                            costMinor = s.money("cost", currency),
                            currency = currency,
                            txIdsJson = (s.optJSONArray("transactionIDs") ?: JSONArray()).toString(),
                        ),
                    )
                }
            }
            tracking.rows("metalPricing").forEach { mp ->
                metalPrices.add(
                    LedgerMetalPriceEntity(
                        accountId = id,
                        metal = mp.required("metal"),
                        mode = mp.optString("mode", "manual"),
                        manualPricePerGram = mp.optional("manualPricePerGram"),
                        asOf = if (!mp.isNull("asOf")) Instant.parse(mp.required("asOf")).toEpochMilli() else null,
                        autoConsent = mp.optBoolean("automaticPricingConsent"),
                    ),
                )
            }
            tracking.rows("investmentEntries").forEach { ie ->
                investmentEntries.add(
                    LedgerInvestmentEntryEntity(
                        id = ie.id(),
                        accountId = id,
                        date = Instant.parse(ie.required("date")).toEpochMilli(),
                        enteredAt = if (!ie.isNull("enteredAt")) Instant.parse(ie.required("enteredAt")).toEpochMilli() else 0L,
                        kind = ie.required("kind"),
                        amountMinor = ie.money("amount", currency),
                        currency = currency,
                        previousUnrealizedMinor = ie.units("previousUnrealizedMinorUnits"),
                        unrealizedReductionMinor = ie.optional("unrealizedReductionMinorUnits")?.toLong(),
                        saleCostBasisMinor = if (!ie.isNull("saleCostBasis")) ie.money("saleCostBasis", currency) else null,
                        saleProceedsMinor = if (!ie.isNull("saleProceeds")) ie.money("saleProceeds", currency) else null,
                        saleDestAccountId = ie.optional("saleDestinationAccountID"),
                        txIdsJson = (ie.optJSONArray("transactionIDs") ?: JSONArray()).toString(),
                    ),
                )
            }
        }
        LedgerAccount(id, a.required("name"), currency,
            if (a.has("openingBalance")) a.money("openingBalance", currency) else a.units("openingMinor"),
            a.optString("type", "cash"), a.optBoolean("includeInTotals", true), a.optBoolean("isArchived"),
            a.optional("metalType"), a.optional("metalUnit"), a.optional("metalQuantity"),
            a.optional("metalSpotMinor")?.toLong(),
            tracking?.optional("physicalAssetSubtype") ?: a.optional("physicalAssetSubtype"))
    }
    val accountById = accounts.associateBy { it.id }
    val categories = data.rows("categories").indexed().map { (id, c) ->
        LedgerCategoryEntity(id, c.required("name"), c.optional("parentID") ?: c.optional("parentId"),
            c.optBoolean("includeInTotals", true), c.optBoolean("isArchived"),
            c.optString("systemImage", "tag").ifBlank { "tag" })
    }
    val parents = categories.associate { it.id to it.parentId }
    val categoryIds = parents.keys
    val verified = mutableSetOf<String>()
    for (category in categories) {
        var id: String? = category.id
        val chain = mutableSetOf<String>()
        while (id != null && id !in verified) {
            require(chain.add(id))
            id = parents.getValue(id)
        }
        verified.addAll(chain)
    }

    fun movements(t: JSONObject): List<LedgerEntry> {
        val txId = t.id()
        val millis = if (t.has("date")) Instant.parse(t.required("date")).toEpochMilli() else 0L
        val rate = t.optJSONObject("exchangeRate")?.rate()
        val kind = t.required("kind")
        require(kind in listOf("income", "expense", "transfer"))
        return listOf("outflows", "inflows").flatMap { side ->
            t.rows(side).map { m ->
                val account = accountById.getValue(m.required("accountID"))
                val money = m.getJSONObject("money")
                val amount = requireNotNull(LedgerConversion.convertMinorUnits(
                    money.units("minorUnits"), money.required("currency"), account.currency, rate))
                require(amount > 0)
                val createdAt = m.optional("androidCreatedAt")?.toLong()?.takeIf { it / 1000 == millis / 1000 } ?: millis
                LedgerEntry(m.id(), account.id, amount, side == "outflows", m.optional("androidNote") ?: t.optString("note", ""),
                    createdAt, kind == "transfer" || t.optBoolean("androidTransfer"),
                    m.optional("categoryID") ?: t.optional("categoryID"), txId,
                    if (kind == "transfer") t.optional("loanID") else null,
                    t.optional("savingsGoalId"), t.optional("assetTradeId"))
            }
        }
    }

    val transactions = data.rows("transactions").indexed()
    val receiptOwners = mutableMapOf<String, String>()
    val entries = transactions.values.flatMap { t ->
        if (t.has("accountId")) {
            listOf(LedgerEntry(t.id(), t.required("accountId"), t.units("amountMinor"), t.getBoolean("isExpense"),
                t.optString("note", ""), t.units("createdAt"), t.optBoolean("isTransfer"), t.optional("categoryId")))
        } else {
            require(t.has("date"))
            val legs = movements(t)
            require(legs.isNotEmpty() || t.optional("loanFundingMethod") == "expensePaidForBorrower")
            when (t.required("kind")) {
                "expense" -> require(legs.any { it.isExpense })
                "income" -> require(legs.any { !it.isExpense })
                "transfer" -> if (t.isNull("loanID")) {
                    val (outflows, inflows) = legs.partition { it.isExpense }
                    require(outflows.isNotEmpty() && inflows.isNotEmpty())
                    if (legs.map { accountById.getValue(it.accountId).currency }.distinct().size == 1) {
                        require(LedgerBalances.sameCurrencyTransfer(
                            outflows.map { TransferLeg(it.accountId, it.amountMinor) },
                            inflows.map { TransferLeg(it.accountId, it.amountMinor) },
                        ).error == null)
                    }
                }
            }
            val ids = t.optJSONArray("attachmentIDs") ?: JSONArray()
            val owners = mutableMapOf<String, String>()
            (t.rows("outflows") + t.rows("inflows")).forEach { movement ->
                val linked = movement.optJSONArray("androidReceiptIDs") ?: JSONArray()
                repeat(linked.length()) { require(owners.put(linked.getString(it), movement.id()) == null) }
            }
            repeat(ids.length()) {
                val id = ids.getString(it)
                require(receiptOwners.put(id, owners[id] ?: legs.first().id) == null)
            }
            legs
        }
    }.sortedByDescending { it.createdAt }
    require(entries.distinctBy { it.id }.size == entries.size)
    require(entries.all { it.amountMinor > 0 && it.accountId in accountById && (it.categoryId == null || it.categoryId in categoryIds) })

    val metadata = data.rows("attachments").indexed()
    val files = root.rows("attachments").indexed()
    require(metadata.keys == files.keys && metadata.keys == receiptOwners.keys)
    val receipts = files.map { (id, f) ->
        val bytes = Base64.getDecoder().decode(f.required("data"))
        require(bytes.size in 1..LedgerBackupCodec.MAX_RECEIPT_BYTES)
        val meta = metadata.getValue(id)
        val name = meta.required("fileName")
        require(name.length <= 255 && '/' !in name && '\\' !in name)
        val type = meta.required("contentType")
        require(type.length <= 255)
        LedgerReceiptEntity(id, receiptOwners.getValue(id), name, type, bytes)
    }
    val limits = mutableListOf<LedgerBudgetLimitEntity>()
    val budgets = (data.rows("budgets") + data.rows("androidArchivedBudgets")).indexed().map { (id, b) ->
        val currency = b.required("currency")
        val category = b.optional("categoryID") ?: b.required("categoryId")
        require(category in categoryIds || !b.isNull("endMonth"))
        b.rows("limitChanges").forEach {
            limits.add(LedgerBudgetLimitEntity(id, it.getJSONObject("month").monthKey(), it.units("minorUnits")))
        }
        LedgerBudgetEntity(id, category, currency,
            if (b.has("monthlyLimit")) b.money("monthlyLimit", currency) else b.units("limitMinor"),
            b.optBoolean("rollover"), if (!b.isNull("startedAt")) b.date("startedAt").monthKey() else 0,
            b.optional("endMonth")?.toInt())
    }
    require(limits.distinctBy { it.budgetId to it.month }.size == limits.size)
    require(limits.all { it.limitMinor > 0 } && budgets.all { it.limitMinor > 0 })
    val history = data.rows("budgetHistory").map { h ->
        val currency = h.getJSONObject("spent").required("currency")
        LedgerBudgetMonthEntity(h.required("budgetID"), h.getJSONObject("month").monthKey(),
            h.getString("categoryPath"), currency, h.money("spent", currency), h.money("allowance", currency),
            if (h.isNull("monthlyLimit")) null else h.money("monthlyLimit", currency))
    }
    require(history.distinctBy { it.budgetId to it.month }.size == history.size)
    val paymentIds = mutableSetOf<String>()
    val loanPayments = mutableListOf<LedgerLoanPaymentEntity>()
    val loans = data.rows("loans").indexed().map { (id, loan) ->
        val currency = loan.required("currency")
        if (loan.has("principalMinor")) {
            LedgerLoanEntity(id, loan.required("personName"), currency, loan.getBoolean("isLent"),
                loan.units("principalMinor"), loan.units("settledMinor"))
        } else {
            val historicPaid = if (loan.isNull("resolvedAt")) loan.optLong("androidHistoricPaid") else 0L
            require(historicPaid >= 0L)
            val principal = Math.addExact(loan.money("startingAmount", currency), historicPaid)
            val paid = loan.rows("payments").indexed().values.fold(historicPaid) { sum, payment ->
                val payId = payment.id()
                require(paymentIds.add(payId))
                val txId = payment.optional("transactionID")
                txId?.let { transactionId ->
                    val transaction = transactions.getValue(transactionId)
                    require(transaction.required("loanID") == id && transaction.required("loanPaymentID") == payId)
                }
                val payMinor = payment.money("amount", currency).also { require(it > 0) }
                val payDate = if (!payment.isNull("date")) Instant.parse(payment.required("date")).toEpochMilli() else 0L
                loanPayments.add(LedgerLoanPaymentEntity(payId, id, payDate, payMinor, txId, payment.optional("settlementID")))
                Math.addExact(sum, payMinor)
            }
            require(loan.required("direction") in setOf("lent", "borrowed"))
            val fundingTxId = loan.optional("fundingTransactionID")
            val fundingTx = fundingTxId?.let { transactions[it] }
            val rawLegacyId = loan.optional("legacyAccountID")
            val realLegacyId = rawLegacyId?.takeUnless { it in placeholderAccountIds }
            val fundingMode = when {
                fundingTx?.optional("loanFundingMethod") != null -> fundingTx.required("loanFundingMethod")
                realLegacyId != null -> "legacy"
                else -> "cashMovement"
            }
            LedgerLoanEntity(
                id = id,
                personName = loan.required("counterparty"),
                currency = currency,
                isLent = loan.required("direction") == "lent",
                principalMinor = principal,
                settledMinor = if (loan.isNull("resolvedAt")) paid else principal,
                contactId = loan.optional("counterpartyContactID"),
                hiddenFromPeople = loan.optBoolean("hiddenFromPeople"),
                note = loan.optional("description"),
                startedAt = if (!loan.isNull("startedAt")) Instant.parse(loan.required("startedAt")).toEpochMilli() else 0L,
                dueDate = if (!loan.isNull("dueDate")) Instant.parse(loan.required("dueDate")).toEpochMilli() else null,
                fundingMode = fundingMode,
                fundingAccountId = loan.optional("settlementAccountID"),
                fundingTransactionId = fundingTxId,
                legacyAccountId = realLegacyId,
                resolvedAt = if (!loan.isNull("resolvedAt")) Instant.parse(loan.required("resolvedAt")).toEpochMilli() else null,
            )
        }
    }
    require(loans.all { it.principalMinor > 0 && it.settledMinor in 0..it.principalMinor })
    val loanIds = loans.map { it.id }.toSet()
    require(transactions.values.all { it.isNull("loanID") || it.required("loanID") in loanIds })
    val rates = data.rows("exchangeRates").map { r ->
        val base = r.required("baseCurrency")
        val quote = r.required("quoteCurrency")
        val rate = r.optional("rateText") ?: r.rate().quoteUnitsPerBaseUnit
        require(base != quote && rate.toBigDecimal().signum() > 0)
        LedgerExchangeRateEntity("$base-$quote", base, quote, rate)
    }
    require(rates.distinctBy { it.id }.size == rates.size)
    val goals = data.rows("savingsGoals").indexed().map { (id, goal) ->
        val currency = goal.getJSONObject("targetAmount").required("currency")
        val targetDate = if (!goal.isNull("targetDate")) Instant.parse(goal.required("targetDate")).toEpochMilli() else null
        LedgerSavingsGoalEntity(id, goal.required("name"), currency, goal.money("targetAmount", currency),
            goal.money("currentAmount", currency), targetDate)
    }
    val goalIds = goals.map { it.id }.toSet()
    require(goals.all { it.targetMinor > 0 && it.savedMinor >= 0 })
    require(entries.all { it.savingsGoalId == null || it.savingsGoalId in goalIds })
    val contacts = data.rows("loanContacts").indexed().map { (id, c) -> LedgerLoanContactEntity(id, c.required("name")) }
    val schedules = data.rows("scheduledTransactions").indexed().map { (id, t) ->
        val legs = movements(t)
        val movementsJson = legs.encodeExtraMovements()
        val entry = legs.first()
        require(t.required("frequency") in setOf("once", "daily", "weekly", "monthly", "yearly"))
        val recDay = t.optInt("recurrenceDay", 1).also { require(it in 1..31) }
        val next = Instant.parse(t.required("nextRunDate")).atZone(ZoneId.systemDefault())
        LedgerScheduleEntity(id, entry.accountId, entry.amountMinor, entry.isExpense, entry.note,
            t.required("frequency").uppercase(), next.year, next.monthValue, next.dayOfMonth, t.getBoolean("isEnabled"),
            entry.categoryId, recDay, t.optional("monthlyRule"),
            if (!t.isNull("lastRunDate")) Instant.parse(t.required("lastRunDate")).toEpochMilli() else null,
            if (!t.isNull("lastSkippedDate")) Instant.parse(t.required("lastSkippedDate")).toEpochMilli() else null,
            movementsJson = movementsJson, minuteOfDay = next.hour * 60 + next.minute,
            reminderTiming = t.optional("reminderTiming"))
    }
    val templates = data.rows("templates").indexed().map { (id, t) ->
        val legs = movements(t)
        val entry = legs.first()
        LedgerTemplateEntity(id, t.required("name"), entry.accountId, entry.amountMinor, entry.isExpense, entry.note, entry.categoryId, legs.encodeExtraMovements())
    }
    // Retain iOS-only history, metadata and movement details when re-exporting.
    val archive = if (wrapped) {
        val stored = data.toString()
        LedgerArchiveEntity(json = stored)
    } else null
    LedgerSnapshot(
        accounts = accounts, entries = entries, categories = categories, budgets = budgets, loans = loans,
        loanPayments = loanPayments, exchangeRates = rates, savingsGoals = goals, schedules = schedules,
        templates = templates, loanContacts = contacts, budgetLimits = limits, budgetHistory = history,
        receipts = receipts, archive = archive,
        metalPurchases = metalPurchases, metalSales = metalSales, metalPrices = metalPrices,
        metalQuotes = metalQuotes,
        investmentEntries = investmentEntries,
    ).also { require(it.balances != null) }
} catch (_: Exception) {
    null
}
