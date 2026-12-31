package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.LedgerBackupCodec
import com.josephlteif.pocketledger.shared.LedgerConversion
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.UUID

private fun money(currency: String, minor: Long) = JSONObject().put("currency", currency).put("minorUnits", minor)
private fun month(key: Int) = JSONObject().put("era", 1)
    .put("year", LedgerBackupCodec.monthKeyYear(key)).put("month", LedgerBackupCodec.monthKeyMonth(key))
private fun LocalDate.timestamp() = atStartOfDay(ZoneId.systemDefault()).toInstant().toString()
private fun Long.timestamp() = Instant.ofEpochMilli(this).truncatedTo(ChronoUnit.SECONDS).toString()
private fun JSONObject.byId(key: String) = rows(key).associateBy { it.getString("id") }
private fun Map<String, JSONObject>.record(id: String) = get(id) ?: JSONObject().put("id", id)

fun exportSnapshotAsV1Json(snapshot: LedgerSnapshot): String {
    val now = System.currentTimeMillis().timestamp()
    val data = snapshot.archive?.let { JSONObject(it.json) } ?: JSONObject()
    val accounts = snapshot.accounts.associateBy { it.id }
    val originals = data.byId("accounts")
    val purchasesByAcc = snapshot.metalPurchases.groupBy { it.accountId }
    val salesByPurchase = snapshot.metalSales.groupBy { it.purchaseId }
    val pricesByAcc = snapshot.metalPrices.groupBy { it.accountId }
    val investByAcc = snapshot.investmentEntries.groupBy { it.accountId }
    data.put("accounts", JSONArray(snapshot.accounts.map { a ->
        val accJson = originals.record(a.id).put("name", a.name).put("currency", a.currency).put("type", a.type)
            .put("openingBalance", money(a.currency, a.openingMinor)).put("includeInTotals", a.includeInTotals)
            .put("isArchived", a.isArchived).put("metalType", a.metalType).put("metalUnit", a.metalUnit)
            .put("metalQuantity", a.metalQuantity).put("metalSpotMinor", a.metalSpotMinor)
        val pList = purchasesByAcc[a.id].orEmpty()
        val prList = pricesByAcc[a.id].orEmpty()
        val iList = investByAcc[a.id].orEmpty()
        if (a.physicalAssetSubtype != null || pList.isNotEmpty() || prList.isNotEmpty() || iList.isNotEmpty()) {
            val tracking = accJson.optJSONObject("tracking") ?: JSONObject()
            if (a.physicalAssetSubtype != null) tracking.put("physicalAssetSubtype", a.physicalAssetSubtype)
            tracking.put("metalPurchases", JSONArray(pList.map { p ->
                val sales = salesByPurchase[p.id].orEmpty().map { s ->
                    JSONObject().put("id", s.id).put("date", s.date.timestamp())
                        .put("enteredAt", (if (s.enteredAt > 0L) s.enteredAt else s.date).timestamp())
                        .put("weightGrams", s.weightGrams.toBigDecimal())
                        .put("proceeds", money(s.currency, s.proceedsMinor))
                        .put("cost", money(s.currency, s.costMinor))
                        .put("transactionIDs", JSONArray(s.txIdsJson))
                }
                JSONObject().put("id", p.id).put("metal", p.metal).put("description", p.description)
                    .put("date", p.date.timestamp())
                    .put("enteredAt", (if (p.enteredAt > 0L) p.enteredAt else p.date).timestamp())
                    .put("quantity", p.quantity.toBigDecimal())
                    .put("weightPerItem", p.weightPerItem.toBigDecimal())
                    .put("unit", p.unit)
                    .put("purity", p.purity.toBigDecimal())
                    .put("totalCost", money(p.currency, p.totalCostMinor))
                    .put("sales", JSONArray(sales))
                    .put("transactionIDs", if (p.fundingTxId != null) JSONArray().put(p.fundingTxId) else JSONArray())
            }))
            tracking.put("metalPricing", JSONArray(prList.map { mp ->
                JSONObject().put("metal", mp.metal).put("mode", mp.mode)
                    .apply {
                        if (mp.manualPricePerGram != null) put("manualPricePerGram", mp.manualPricePerGram.toBigDecimal())
                        if (mp.asOf != null) put("asOf", mp.asOf.timestamp())
                        if (mp.autoConsent) put("automaticPricingConsent", true)
                    }
            }))
            tracking.put("investmentEntries", JSONArray(iList.map { ie ->
                JSONObject().put("id", ie.id).put("date", ie.date.timestamp())
                    .put("enteredAt", (if (ie.enteredAt > 0L) ie.enteredAt else ie.date).timestamp())
                    .put("kind", ie.kind)
                    .put("amount", money(ie.currency, ie.amountMinor))
                    .put("previousUnrealizedMinorUnits", ie.previousUnrealizedMinor)
                    .put("transactionIDs", JSONArray(ie.txIdsJson))
                    .apply {
                        if (ie.unrealizedReductionMinor != null) put("unrealizedReductionMinorUnits", ie.unrealizedReductionMinor)
                        if (ie.saleCostBasisMinor != null) put("saleCostBasis", money(ie.currency, ie.saleCostBasisMinor))
                        if (ie.saleProceedsMinor != null) put("saleProceeds", money(ie.currency, ie.saleProceedsMinor))
                        if (ie.saleDestAccountId != null) put("saleDestinationAccountID", ie.saleDestAccountId)
                    }
            }))
            accJson.put("tracking", tracking)
        }
        accJson
    }))
    val categories = data.byId("categories")
    data.put("categories", JSONArray(snapshot.categories.map { c ->
        val category = categories.record(c.id)
        category.put("name", c.name).put("parentID", c.parentId)
            .put("systemImage", c.systemImage.ifBlank { category.optString("systemImage", "tag") })
            .put("includeInTotals", c.includeInTotals).put("isArchived", c.isArchived)
    }))

    val transactions = data.byId("transactions")
    val loanById = snapshot.loans.associateBy { it.id }
    val receiptIds = snapshot.receipts.groupBy { it.entryId }
    val loanPaymentsByTx = snapshot.loanPayments.filter { it.transactionId != null }.associateBy { it.transactionId }
    val grouped = snapshot.entries.groupBy { it.transactionId ?: it.id }
    val exported = grouped.map { (id, legs) ->
        val first = legs.first()
        val t = transactions.record(id)
        val kind = when {
            legs.size > 1 && first.isTransfer || first.loanId != null -> "transfer"
            first.isExpense -> "expense"
            else -> "income"
        }
        val oldLegs = t.byId("outflows") + t.byId("inflows")
        val date = first.createdAt.timestamp()
        fun movements(expense: Boolean) = JSONArray(legs.filter { it.isExpense == expense }.map { entry ->
            val movement = oldLegs.record(entry.id)
            val currency = accounts.getValue(entry.accountId).currency
            val previous = movement.optJSONObject("money")
            // Retain the original foreign-currency amount alongside its transaction rate.
            if (previous == null || previous.getString("currency") == currency ||
                LedgerConversion.convertMinorUnits(previous.getLong("minorUnits"), previous.getString("currency"),
                    currency, t.optJSONObject("exchangeRate")?.rate()) != entry.amountMinor) {
                movement.put("money", money(currency, entry.amountMinor))
            }
            movement.put("accountID", entry.accountId).put("categoryID", entry.categoryId)
                .put("androidNote", entry.note).put("androidCreatedAt", entry.createdAt)
                .put("androidReceiptIDs", JSONArray(receiptIds[entry.id].orEmpty().map { it.id }))
        })
        if (first.loanId != null && !t.has("loanActivity")) {
            val loanRecord = loanById.getValue(first.loanId)
            val payRecord = loanPaymentsByTx[id]
            val funding = payRecord == null && loanRecord.isLent == first.isExpense
            t.put("loanID", first.loanId).put("loanActivity", if (funding) "funding" else "payment")
                .put("loanPrincipalAmount", money(loanRecord.currency, payRecord?.amountMinor ?: if (funding) loanRecord.principalMinor else first.amountMinor))
            if (funding) t.put("loanFundingMethod", loanRecord.fundingMode)
            else t.put("loanPaymentID", payRecord?.id ?: first.id)
        }
        if (legs.size == 1 && !first.isTransfer) t.put("categoryID", first.categoryId)
        t.put("kind", if (t.has("kind") && legs.size > 1) t.getString("kind") else kind)
            .put("note", first.note).put("date", date)
            .put("outflows", movements(true)).put("inflows", movements(false))
            .put("savingsGoalId", first.savingsGoalId).put("assetTradeId", first.assetTradeId)
            .put("androidTransfer", first.isTransfer)
            .put("attachmentIDs", JSONArray(legs.flatMap { receiptIds[it.id].orEmpty() }.map { it.id }))
    }
    val exportedIds = grouped.keys.toMutableSet()
    val nonCashFunding = transactions.values.filter {
        it.optString("loanFundingMethod") == "expensePaidForBorrower" && it.getString("id") !in exportedIds
    }.toMutableList()
    nonCashFunding.forEach { exportedIds.add(it.getString("id")) }
    snapshot.loans.filter { it.fundingMode == "expensePaidForBorrower" && it.fundingTransactionId != null && it.fundingTransactionId !in exportedIds }.forEach { l ->
        val txId = l.fundingTransactionId!!
        val date = if (l.startedAt > 0L) l.startedAt.timestamp() else now
        nonCashFunding.add(JSONObject().put("id", txId).put("kind", "transfer").put("note", l.note.orEmpty())
            .put("date", date).put("outflows", JSONArray()).put("inflows", JSONArray())
            .put("loanID", l.id).put("loanActivity", "funding").put("loanFundingMethod", "expensePaidForBorrower")
            .put("loanPrincipalAmount", money(l.currency, l.principalMinor)))
        exportedIds.add(txId)
    }
    data.put("transactions", JSONArray(exported + nonCashFunding))

    val budgets = data.byId("budgets") + data.byId("androidArchivedBudgets")
    val changes = snapshot.budgetLimits.groupBy { it.budgetId }
    val (active, archived) = snapshot.budgets.map { b ->
        val budget = budgets.record(b.id)
        if (b.startMonth > 0 && budget.isNull("startedAt")) {
            budget.put("startedAt", LocalDate.of(b.startMonth / 100, b.startMonth % 100, 1).timestamp())
        }
        budget.put("categoryID", b.categoryId).put("currency", b.currency).put("rollover", b.rollover)
            .put("monthlyLimit", money(b.currency, b.limitMinor)).put("endMonth", b.endMonth)
            .put("limitChanges", JSONArray(changes[b.id].orEmpty().sortedBy { it.month }.map {
                JSONObject().put("month", month(it.month))
                    .put("minorUnits", it.limitMinor)
            }))
    }.partition { it.isNull("endMonth") }
    data.put("budgets", JSONArray(active))
    data.put("androidArchivedBudgets", JSONArray(archived))
    data.put("budgetHistory", JSONArray(snapshot.budgetHistory.map { h ->
        JSONObject().put("budgetID", h.budgetId).put("month", month(h.month)).put("categoryPath", h.categoryPath)
            .put("spent", money(h.currency, h.spentMinor)).put("allowance", money(h.currency, h.allowanceMinor))
            .put("monthlyLimit", h.limitMinor?.let { money(h.currency, it) })
    }))
    val loans = data.byId("loans")
    val payments = snapshot.entries.filter { it.loanId != null }.groupBy { it.loanId }
    val roomPaymentsByLoan = snapshot.loanPayments.groupBy { it.loanId }
    val managed = data.optJSONArray("managedLegacyLoanAccountIDs") ?: JSONArray()
    val managedIds = (0 until managed.length()).map { managed.getString(it) }.filter { it in accounts }.toMutableSet()
    data.put("loans", JSONArray(snapshot.loans.map { l ->
        val loan = loans.record(l.id)
        val roomPayments = roomPaymentsByLoan[l.id].orEmpty()
        val history = if (roomPayments.isNotEmpty()) {
            roomPayments.sortedBy { it.date }.map { p ->
                JSONObject().put("id", p.id).put("date", p.date.timestamp())
                    .put("amount", money(l.currency, p.amountMinor))
                    .apply {
                        if (p.transactionId != null) put("transactionID", p.transactionId)
                        if (p.settlementId != null) put("settlementID", p.settlementId)
                    }
            }.toMutableList()
        } else {
            loan.rows("payments").toMutableList()
        }
        val existing = history.mapNotNull { if (it.isNull("transactionID")) null else it.getString("transactionID") }.toSet()
        val linked = payments[l.id].orEmpty()
        val funding = linked.singleOrNull { it.isExpense == l.isLent }
        if (funding != null) {
            loan.put("fundingTransactionID", funding.transactionId ?: funding.id)
                .put("startedAt", if (l.startedAt > 0L) l.startedAt.timestamp() else funding.createdAt.timestamp())
                .put("settlementAccountID", l.fundingAccountId ?: funding.accountId)
        } else if (l.fundingTransactionId != null) {
            loan.put("fundingTransactionID", l.fundingTransactionId)
                .put("startedAt", if (l.startedAt > 0L) l.startedAt.timestamp() else loan.optString("startedAt", now))
            if (l.fundingAccountId != null) loan.put("settlementAccountID", l.fundingAccountId)
        } else if (loan.isNull("fundingTransactionID") && loan.optString("legacyAccountID") !in accounts) {
            // Older Android loans began as a balance without a cash movement. Swift models
            // these with a hidden, zero-balance legacy account, never a fabricated debit.
            val legacyId = l.legacyAccountId ?: UUID.nameUUIDFromBytes("legacy-loan-${l.id}".toByteArray()).toString()
            require(legacyId !in accounts)
            data.getJSONArray("accounts").put(JSONObject().put("id", legacyId).put("name", l.personName)
                .put("type", "loan").put("currency", l.currency).put("openingBalance", money(l.currency, 0))
                .put("isArchived", true).put("includeInTotals", false).put("androidLegacyPlaceholder", true))
            managedIds.add(legacyId)
            loan.put("legacyAccountID", legacyId)
        }
        linked.filter { it.isExpense != l.isLent }.forEach { entry ->
            val transactionId = entry.transactionId ?: entry.id
            if (transactionId !in existing) history.add(JSONObject().put("id", entry.id)
                .put("transactionID", transactionId).put("date", entry.createdAt.timestamp())
                .put("amount", money(l.currency, entry.amountMinor)))
        }
        if (l.resolvedAt != null) loan.put("resolvedAt", l.resolvedAt.timestamp()) else loan.remove("resolvedAt")
        val historicPaid = if (loan.isNull("fundingTransactionID") && loan.isNull("resolvedAt"))
            l.settledMinor - history.sumOf { it.getJSONObject("amount").getLong("minorUnits") } else 0L
        val opening = if (historicPaid == l.principalMinor) {
            loan.put("resolvedAt", now)
            l.principalMinor
        } else l.principalMinor - historicPaid
        loan.put("androidHistoricPaid", historicPaid)
        loan.put("counterparty", l.personName).put("currency", l.currency)
            .put("direction", if (l.isLent) "lent" else "borrowed")
            .put("startingAmount", money(l.currency, opening))
            .put("startedAt", if (l.startedAt > 0L) l.startedAt.timestamp() else loan.optString("startedAt", now))
            .put("payments", JSONArray(history))
        if (l.contactId != null) loan.put("counterpartyContactID", l.contactId) else loan.remove("counterpartyContactID")
        if (l.hiddenFromPeople) loan.put("hiddenFromPeople", true) else loan.remove("hiddenFromPeople")
        if (!l.note.isNullOrBlank()) loan.put("description", l.note) else loan.remove("description")
        if (l.dueDate != null) loan.put("dueDate", l.dueDate.timestamp()) else loan.remove("dueDate")
        loan
    }))
    data.put("managedLegacyLoanAccountIDs", JSONArray(managedIds.toList()))
    data.put("loanContacts", JSONArray(snapshot.loanContacts.map { JSONObject().put("id", it.id).put("name", it.name) }))
    data.put("exchangeRates", JSONArray(snapshot.exchangeRates.map {
        JSONObject().put("baseCurrency", it.baseCurrency).put("quoteCurrency", it.quoteCurrency)
            .put("quoteUnitsPerBaseUnit", it.rateText.toBigDecimal()).put("rateText", it.rateText)
    }))
    data.put("metalQuotes", JSONArray(snapshot.metalQuotes.map {
        JSONObject().put("metal", it.metal).put("usdPricePerTroyOunce", it.usdPricePerTroyOunce.toBigDecimal())
            .put("fetchedAt", it.fetchedAt.timestamp()).put("sourceName", it.sourceName)
    }))
    val goals = data.byId("savingsGoals")
    data.put("savingsGoals", JSONArray(snapshot.savingsGoals.map { g ->
        goals.record(g.id).put("name", g.name).put("targetAmount", money(g.currency, g.targetMinor))
            .put("currentAmount", money(g.currency, g.savedMinor))
            .apply { if (g.targetDate != null) put("targetDate", g.targetDate.timestamp()) else remove("targetDate") }
    }))

    fun reconcileForeignAmount(
        newMinor: Long,
        accountCurrency: String,
        foreignCurrency: String,
        rateJson: JSONObject?,
    ): Long? {
        val rate = rateJson?.rate() ?: return null
        val converted = LedgerConversion.convertMinorUnits(newMinor, accountCurrency, foreignCurrency, rate) ?: return null
        val roundTrip = LedgerConversion.convertMinorUnits(converted, foreignCurrency, accountCurrency, rate)
        return converted.takeIf { roundTrip == newMinor }
    }

    fun updateDraftMovement(
        movement: JSONObject,
        accountId: String,
        minor: Long,
        categoryId: String?,
        rateJson: JSONObject?,
    ): Boolean {
        val currency = accounts.getValue(accountId).currency
        val old = movement.optJSONObject("money")
        val sameAccount = movement.optString("accountID") == accountId
        val oldMatches = old != null && sameAccount &&
            LedgerConversion.convertMinorUnits(old.getLong("minorUnits"), old.getString("currency"), currency, rateJson?.rate()) == minor
        movement.put("accountID", accountId).put("categoryID", categoryId)
        if (oldMatches) return false
        val foreignCur = old?.optString("currency")?.takeIf { it.isNotEmpty() && it != currency }
        val reconciled = if (sameAccount && foreignCur != null) reconcileForeignAmount(minor, currency, foreignCur, rateJson) else null
        if (reconciled != null && foreignCur != null) {
            movement.put("money", money(foreignCur, reconciled))
        } else {
            movement.put("money", money(currency, minor))
        }
        return true
    }

    fun cleanupDraftMetadata(t: JSONObject, kindChanged: Boolean, anyLegChanged: Boolean, singleForeignTotal: JSONObject?) {
        val rateJson = t.optJSONObject("exchangeRate")
        val allMovements = t.rows("outflows") + t.rows("inflows")
        val hasForeignMovement = allMovements.any { m ->
            val accCur = accounts[m.optString("accountID")]?.currency
            val mCur = m.optJSONObject("money")?.optString("currency")
            accCur != null && mCur != null && accCur != mCur
        }
        val transferCrossCurrency = t.optString("kind") == "transfer" &&
            allMovements.mapNotNull { it.optJSONObject("money")?.optString("currency") }.toSet().size > 1
        if (rateJson != null && !hasForeignMovement && !transferCrossCurrency) {
            t.remove("exchangeRate")
        }
        if (kindChanged) {
            t.remove("amountDue")
            t.remove("changeAdjustment")
        } else if (anyLegChanged) {
            val due = t.optJSONObject("amountDue")
            if (due != null && singleForeignTotal != null && due.optString("currency") == singleForeignTotal.optString("currency")) {
                t.put("amountDue", singleForeignTotal)
            } else if (due != null && !hasForeignMovement) {
                t.remove("amountDue")
                t.remove("changeAdjustment")
            }
        }
    }

    fun draft(t: JSONObject, accountId: String, minor: Long, expense: Boolean, note: String, categoryId: String?, json: String?): JSONObject {
        val rateJson = t.optJSONObject("exchangeRate")
        if (json != null) {
            val extra = json.extraMovements()
            val transfer = extra.first().transfer
            val all = listOf(DraftMovement(accountId, minor, expense, categoryId, transfer)) + extra
            val kind = if (transfer) "transfer" else if (expense) "expense" else "income"
            val kindChanged = t.has("kind") && t.optString("kind") != kind
            var anyLegChanged = false
            for ((side, outgoing) in listOf("outflows" to true, "inflows" to false)) {
                val previous = t.rows(side)
                val legs = all.filter { it.isExpense == outgoing }
                if (legs.size != previous.size) anyLegChanged = true
                val result = JSONArray()
                for ((index, leg) in legs.withIndex()) {
                    val movement = previous.getOrNull(index) ?: JSONObject().put("id", UUID.randomUUID().toString())
                    if (updateDraftMovement(movement, leg.accountId, leg.amountMinor, leg.categoryId, rateJson)) {
                        anyLegChanged = true
                    }
                    result.put(movement)
                }
                t.put(side, result)
            }
            t.put("note", note).put("kind", kind).put("categoryID", categoryId)
            cleanupDraftMetadata(t, kindChanged, anyLegChanged, null)
            return t
        }
        val movement = (t.rows("outflows") + t.rows("inflows")).singleOrNull()
            ?: JSONObject().put("id", UUID.randomUUID().toString())
        val kind = if (expense) "expense" else "income"
        val kindChanged = t.has("kind") && t.optString("kind") != kind
        val legChanged = updateDraftMovement(movement, accountId, minor, categoryId, rateJson)
        t.put("note", note).put("kind", kind).put("categoryID", categoryId)
            .put("outflows", if (expense) JSONArray().put(movement) else JSONArray())
            .put("inflows", if (expense) JSONArray() else JSONArray().put(movement))
        val singleMoney = movement.optJSONObject("money")
        cleanupDraftMetadata(t, kindChanged, legChanged, singleMoney)
        return t
    }
    val schedules = data.byId("scheduledTransactions")
    data.put("scheduledTransactions", JSONArray(snapshot.schedules.map { s ->
        val t = draft(schedules.record(s.id), s.accountId, s.amountMinor, s.isExpense, s.note, s.categoryId, s.movementsJson)
        t.put("nextRunDate", s.nextRunInstant().toString())
        if (s.reminderTiming == null) t.remove("reminderTiming") else t.put("reminderTiming", s.reminderTiming)
        t.put("recurrenceDay", s.monthlyDay ?: s.nextDay)
            .put("monthlyRule", s.monthlyRule ?: "dayOfMonth")
            .put("frequency", s.frequency.lowercase()).put("isEnabled", s.isEnabled)
            .apply {
                if (s.lastRunDate != null) put("lastRunDate", s.lastRunDate.timestamp()) else remove("lastRunDate")
                if (s.lastSkippedDate != null) put("lastSkippedDate", s.lastSkippedDate.timestamp()) else remove("lastSkippedDate")
            }
    }))
    val templates = data.byId("templates")
    data.put("templates", JSONArray(snapshot.templates.map {
        draft(templates.record(it.id), it.accountId, it.amountMinor, it.isExpense, it.note, it.categoryId, it.movementsJson).put("name", it.name)
    }))
    val attachments = data.byId("attachments")
    data.put("attachments", JSONArray(snapshot.receipts.map { r ->
        val meta = attachments.record(r.id)
        meta.put("fileName", r.fileName).put("contentType", r.mimeType).put("relativePath", r.id)
            .put("createdAt", meta.optString("createdAt", now))
            .put("receiptItems", meta.optJSONArray("receiptItems") ?: JSONArray())
    }))
    require(data.toString().toByteArray().size <= LedgerBackupCodec.MAX_RECEIPT_BYTES)
    val attachmentIds = snapshot.receipts.map { it.id }
    require(attachmentIds.all { LedgerBackupCodec.isValidUuid(it) })
    require(snapshot.receipts.sumOf { it.bytes.size.toLong() } <= LedgerBackupCodec.MAX_BACKUP_BYTES * 3 / 4)
    val json = JSONObject().put("format", LedgerBackupCodec.BUNDLE_FORMAT)
        .put("version", LedgerBackupCodec.CURRENT_VERSION)
        .put("exportedAt", now).put("data", data)
        .put("attachments", JSONArray(snapshot.receipts.map {
            JSONObject().put("id", it.id).put("data", Base64.getEncoder().encodeToString(it.bytes))
        })).toString()
    require(json.toByteArray().size <= LedgerBackupCodec.MAX_BACKUP_BYTES)
    require(LedgerBackupCodec.validateBundleEnvelope(
        LedgerBackupCodec.BUNDLE_FORMAT,
        LedgerBackupCodec.CURRENT_VERSION,
        json,
        attachmentIds,
        data.rows("attachments").map { it.getString("id") },
    ))
    return json
}
