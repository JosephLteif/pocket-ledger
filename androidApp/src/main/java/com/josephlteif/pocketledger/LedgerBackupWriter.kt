package com.josephlteif.pocketledger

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
private fun month(key: Int) = JSONObject().put("era", 1).put("year", key / 100).put("month", key % 100)
private fun LocalDate.timestamp() = atStartOfDay(ZoneId.systemDefault()).toInstant().toString()
private fun Long.timestamp() = Instant.ofEpochMilli(this).truncatedTo(ChronoUnit.SECONDS).toString()
private fun JSONObject.byId(key: String) = rows(key).associateBy { it.getString("id") }
private fun Map<String, JSONObject>.record(id: String) = get(id) ?: JSONObject().put("id", id)

fun exportSnapshotAsV1Json(snapshot: LedgerSnapshot): String {
    val now = System.currentTimeMillis().timestamp()
    val data = snapshot.archive?.let { JSONObject(it.json) } ?: JSONObject()
    val accounts = snapshot.accounts.associateBy { it.id }
    val originals = data.byId("accounts")
    data.put("accounts", JSONArray(snapshot.accounts.map { a ->
        originals.record(a.id).put("name", a.name).put("currency", a.currency).put("type", a.type)
            .put("openingBalance", money(a.currency, a.openingMinor)).put("includeInTotals", a.includeInTotals)
            .put("isArchived", a.isArchived).put("metalType", a.metalType).put("metalUnit", a.metalUnit)
            .put("metalQuantity", a.metalQuantity).put("metalSpotMinor", a.metalSpotMinor)
    }))
    val categories = data.byId("categories")
    data.put("categories", JSONArray(snapshot.categories.map { c ->
        val category = categories.record(c.id)
        category.put("name", c.name).put("parentID", c.parentId)
            .put("systemImage", category.optString("systemImage", "tag"))
            .put("includeInTotals", c.includeInTotals).put("isArchived", c.isArchived)
    }))

    val transactions = data.byId("transactions")
    val loanById = snapshot.loans.associateBy { it.id }
    val receiptIds = snapshot.receipts.groupBy { it.entryId }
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
            val funding = loanById.getValue(first.loanId).isLent == first.isExpense
            t.put("loanID", first.loanId).put("loanActivity", if (funding) "funding" else "payment")
                .put("loanPrincipalAmount", money(accounts.getValue(first.accountId).currency, first.amountMinor))
            if (funding) t.put("loanFundingMethod", "cashMovement") else t.put("loanPaymentID", first.id)
        }
        if (legs.size == 1 && !first.isTransfer) t.put("categoryID", first.categoryId)
        t.put("kind", if (t.has("kind") && legs.size > 1) t.getString("kind") else kind)
            .put("note", first.note).put("date", date)
            .put("outflows", movements(true)).put("inflows", movements(false))
            .put("savingsGoalId", first.savingsGoalId).put("assetTradeId", first.assetTradeId)
            .put("androidTransfer", first.isTransfer)
            .put("attachmentIDs", JSONArray(legs.flatMap { receiptIds[it.id].orEmpty() }.map { it.id }))
    }
    val nonCashFunding = transactions.values.filter {
        it.optString("loanFundingMethod") == "expensePaidForBorrower" && it.getString("id") !in grouped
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
    val managed = data.optJSONArray("managedLegacyLoanAccountIDs") ?: JSONArray()
    val managedIds = (0 until managed.length()).map { managed.getString(it) }.filter { it in accounts }.toMutableSet()
    data.put("loans", JSONArray(snapshot.loans.map { l ->
        val loan = loans.record(l.id)
        val history = loan.rows("payments").toMutableList()
        val existing = history.mapNotNull { if (it.isNull("transactionID")) null else it.getString("transactionID") }.toSet()
        val linked = payments[l.id].orEmpty()
        val funding = linked.singleOrNull { it.isExpense == l.isLent }
        if (funding != null) {
            loan.put("fundingTransactionID", funding.transactionId ?: funding.id)
                .put("startedAt", funding.createdAt.timestamp()).put("settlementAccountID", funding.accountId)
        } else if (loan.isNull("fundingTransactionID") && loan.optString("legacyAccountID") !in accounts) {
            // Older Android loans began as a balance without a cash movement. Swift models
            // these with a hidden, zero-balance legacy account, never a fabricated debit.
            val legacyId = UUID.nameUUIDFromBytes("legacy-loan-${l.id}".toByteArray()).toString()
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
            .put("startedAt", loan.optString("startedAt", now)).put("payments", JSONArray(history))
    }))
    data.put("managedLegacyLoanAccountIDs", JSONArray(managedIds.toList()))
    data.put("loanContacts", JSONArray(snapshot.loanContacts.map { JSONObject().put("id", it.id).put("name", it.name) }))
    data.put("exchangeRates", JSONArray(snapshot.exchangeRates.map {
        JSONObject().put("baseCurrency", it.baseCurrency).put("quoteCurrency", it.quoteCurrency)
            .put("quoteUnitsPerBaseUnit", it.rateText.toBigDecimal()).put("rateText", it.rateText)
    }))
    val goals = data.byId("savingsGoals")
    data.put("savingsGoals", JSONArray(snapshot.savingsGoals.map { g ->
        goals.record(g.id).put("name", g.name).put("targetAmount", money(g.currency, g.targetMinor))
            .put("currentAmount", money(g.currency, g.savedMinor))
    }))

    fun draft(t: JSONObject, accountId: String, minor: Long, expense: Boolean, note: String): JSONObject {
        val movement = (t.rows("outflows") + t.rows("inflows")).singleOrNull()
            ?: JSONObject().put("id", UUID.randomUUID().toString())
        val currency = accounts.getValue(accountId).currency
        val previous = movement.optJSONObject("money")
        val kind = if (expense) "expense" else "income"
        if (previous == null || movement.optString("accountID") != accountId || t.optString("kind") != kind ||
            LedgerConversion.convertMinorUnits(previous.getLong("minorUnits"), previous.getString("currency"),
                currency, t.optJSONObject("exchangeRate")?.rate()) != minor) {
            movement.put("accountID", accountId).put("money", money(currency, minor))
            t.remove("amountDue")
            t.remove("changeAdjustment")
            t.remove("exchangeRate")
        }
        return t.put("note", note).put("kind", kind)
            .put("outflows", if (expense) JSONArray().put(movement) else JSONArray())
            .put("inflows", if (expense) JSONArray() else JSONArray().put(movement))
    }
    val schedules = data.byId("scheduledTransactions")
    data.put("scheduledTransactions", JSONArray(snapshot.schedules.map { s ->
        val t = draft(schedules.record(s.id), s.accountId, s.amountMinor, s.isExpense, s.note)
        val date = LocalDate.of(s.nextYear, s.nextMonth, s.nextDay)
        val previous = if (t.isNull("nextRunDate")) null else
            Instant.parse(t.getString("nextRunDate")).atZone(ZoneId.systemDefault())
        if (previous?.toLocalDate() != date || t.optString("frequency") != s.frequency.lowercase()) {
            val shifted = previous?.with(date)?.toInstant()?.toString() ?: date.timestamp()
            t.put("nextRunDate", shifted).put("recurrenceDay", s.nextDay).put("monthlyRule", "dayOfMonth")
        }
        t.put("frequency", s.frequency.lowercase()).put("isEnabled", s.isEnabled)
    }))
    val templates = data.byId("templates")
    data.put("templates", JSONArray(snapshot.templates.map {
        draft(templates.record(it.id), it.accountId, it.amountMinor, it.isExpense, it.note).put("name", it.name)
    }))
    val attachments = data.byId("attachments")
    data.put("attachments", JSONArray(snapshot.receipts.map { r ->
        val meta = attachments.record(r.id)
        meta.put("fileName", r.fileName).put("contentType", r.mimeType).put("relativePath", r.id)
            .put("createdAt", meta.optString("createdAt", now))
            .put("receiptItems", meta.optJSONArray("receiptItems") ?: JSONArray())
    }))
    require(data.toString().toByteArray().size <= MAX_RECEIPT_BYTES)
    require(snapshot.receipts.sumOf { it.bytes.size.toLong() } <= MAX_BACKUP_BYTES * 3 / 4)
    return JSONObject().put("format", "pocket-ledger-backup-bundle").put("version", 1)
        .put("exportedAt", now).put("data", data)
        .put("attachments", JSONArray(snapshot.receipts.map {
            JSONObject().put("id", it.id).put("data", Base64.getEncoder().encodeToString(it.bytes))
        })).toString()
}
