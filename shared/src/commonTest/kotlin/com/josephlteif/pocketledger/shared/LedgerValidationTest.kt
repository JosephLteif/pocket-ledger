package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LedgerValidationTest {
    @Test
    fun validatesEveryTransactionError() {
        assertTransactionError(TransactionValidationError.NO_MOVEMENTS, transaction())
        assertTransactionError(TransactionValidationError.MISSING_MOVEMENT_ACCOUNT, transaction(outflows = listOf(movement("missing"))))
        assertTransactionError(TransactionValidationError.ARCHIVED_MOVEMENT_ACCOUNT, transaction(outflows = listOf(movement())), ledger(accounts = listOf(account(archived = true))))
        val mismatched = transaction(outflows = listOf(movement(money = money("EUR", 100))), exchangeRate = rate("USD", "LBP"))
        assertTransactionError(TransactionValidationError.MOVEMENT_CURRENCY_MISMATCH, mismatched)
        assertTransactionError(TransactionValidationError.NON_POSITIVE_MOVEMENT, transaction(outflows = listOf(movement(money = money(units = 0)))))
        assertTransactionError(TransactionValidationError.MISSING_CATEGORY, transaction(outflows = listOf(movement(categoryId = "missing"))))
        val archivedCategory = transaction(outflows = listOf(movement(categoryId = "food")))
        assertTransactionError(TransactionValidationError.ARCHIVED_CATEGORY, archivedCategory, ledger(categories = listOf(category(archived = true))))
        assertTransactionError(TransactionValidationError.INVALID_AMOUNT_DUE, transaction(outflows = listOf(movement()), amountDue = money(units = 0)))
        val invalidChange = ValidationChangeAdjustment(money(units = -1), money(units = 0))
        assertTransactionError(TransactionValidationError.INVALID_CHANGE, transaction(outflows = listOf(movement()), changeAdjustment = invalidChange))
        assertTransactionError(TransactionValidationError.MISSING_ATTACHMENT, transaction(outflows = listOf(movement()), attachmentIds = listOf("receipt")))
        val sameAccount = transaction(kind = ValidationTransactionKind.TRANSFER, outflows = listOf(movement()), inflows = listOf(movement()))
        assertTransactionError(TransactionValidationError.SAME_TRANSFER_ACCOUNT, sameAccount, requireDistinct = true)
        val unbalanced = sameAccount.copy(inflows = listOf(movement(money = money(units = 99))))
        assertTransactionError(TransactionValidationError.UNBALANCED_TRANSFER, unbalanced)
        val crossCurrency = sameAccount.copy(inflows = listOf(movement(money = money("EUR", 100))))
        assertTransactionError(TransactionValidationError.MISSING_EXCHANGE_RATE, crossCurrency)
        val invalidLoan = transaction(outflows = listOf(movement()), loanId = "absent")
        assertTransactionError(TransactionValidationError.INVALID_LOAN_ACTIVITY, invalidLoan)
    }

    @Test
    fun acceptsExpenseIncomeAndArchivedReferencesWhenAllowed() {
        assertNull(LedgerValidation.validateTransaction(transaction(outflows = listOf(movement())), ledger()))
        val income = transaction(kind = ValidationTransactionKind.INCOME, inflows = listOf(movement()))
        assertNull(LedgerValidation.validateTransaction(income, ledger()))
        val archived = ledger(accounts = listOf(account(archived = true)), categories = listOf(category(archived = true)))
        val expense = transaction(outflows = listOf(movement(categoryId = "food")))
        assertEquals(TransactionValidationError.ARCHIVED_CATEGORY, LedgerValidation.validateTransaction(expense, archived))
        assertNull(LedgerValidation.validateTransaction(expense, archived, allowArchivedReferences = true))
    }

    @Test
    fun acceptsSameAndCrossCurrencyTransfersAndRejectsWrongCrossCurrencyTotals() {
        val same = transaction(kind = ValidationTransactionKind.TRANSFER, outflows = listOf(movement()), inflows = listOf(movement("savings")))
        assertNull(LedgerValidation.validateTransaction(same, ledger(accounts = listOf(account(), account("savings")))))
        val cross = same.copy(
            inflows = listOf(movement("savings", money("EUR", 100))),
            exchangeRate = rate("USD", "EUR", "1"),
        )
        val crossLedger = ledger(accounts = listOf(account(), account("savings", "EUR")))
        assertNull(LedgerValidation.validateTransaction(cross, crossLedger))
        assertEquals(TransactionValidationError.UNBALANCED_TRANSFER, LedgerValidation.validateTransaction(cross.copy(inflows = listOf(movement("savings", money("EUR", 101)))), crossLedger))
    }

    @Test
    fun validatesLoanFundingPaymentAndExpenseSplit() {
        val funding = loanTransaction()
        assertNull(LedgerValidation.validateTransaction(funding, ledger(loans = listOf(loan(fundingId = "txn")))))
        val payment = loanPaymentTransaction()
        assertNull(LedgerValidation.validateTransaction(payment, ledger(loans = listOf(loan(payments = listOf(paymentRecord("txn")))))))
        val split = expenseSplitTransaction()
        val splitLoan = loan(fundingId = "txn", principal = 2_000)
        assertNull(LedgerValidation.validateTransaction(split, ledger(loans = listOf(splitLoan))))
        assertEquals(TransactionValidationError.INVALID_LOAN_ACTIVITY, LedgerValidation.validateTransaction(split.copy(loanFundingAllocations = emptyList()), ledger(loans = listOf(splitLoan))))
    }

    @Test
    fun validatesFullLedgerAndEveryLedgerIssueFamily() {
        val valid = ledger(
            categories = listOf(category()),
            transactions = listOf(transaction(outflows = listOf(movement(categoryId = "food")))),
            scheduledTransactions = listOf(ValidationSchedule("schedule", 31, transaction(outflows = listOf(movement())))),
            templates = listOf(ValidationTemplate("template", transaction(outflows = listOf(movement())))),
            budgets = listOf(ValidationBudget("budget", "food", "USD", money(units = 100))),
            savingsGoals = listOf(ValidationSavingsGoal("goal", "Travel", money(units = 100), money(units = 0))),
            exchangeRates = listOf(rate("USD", "EUR")),
            attachmentIds = listOf("receipt"),
        )
        assertNull(LedgerValidation.validateLedger(valid))
        assertIssue(ValidationLedgerErrorCode.ACCOUNT_CURRENCY_MISMATCH, valid.copy(accounts = listOf(account(opening = money("EUR", 0)))))
        assertIssue(ValidationLedgerErrorCode.CATEGORY_PARENT_MISSING, valid.copy(categories = listOf(category(parentId = "absent"))))
        assertIssue(ValidationLedgerErrorCode.CATEGORY_CYCLE, valid.copy(categories = listOf(category("a", parentId = "b"), category("b", parentId = "a"))))
        assertIssue(ValidationLedgerErrorCode.INVALID_TRANSACTION, valid.copy(transactions = listOf(transaction())))
        assertIssue(ValidationLedgerErrorCode.INVALID_SCHEDULE_RULE, valid.copy(scheduledTransactions = listOf(ValidationSchedule("s", 0, transaction(outflows = listOf(movement()))))))
        assertIssue(ValidationLedgerErrorCode.INVALID_SCHEDULED_TRANSACTION, valid.copy(scheduledTransactions = listOf(ValidationSchedule("s", 1, transaction()))))
        assertIssue(ValidationLedgerErrorCode.INVALID_TEMPLATE, valid.copy(templates = listOf(ValidationTemplate("t", transaction()))))
        assertIssue(ValidationLedgerErrorCode.INVALID_BUDGET, valid.copy(budgets = listOf(ValidationBudget("b", "absent", "USD", money(units = 1)))))
        assertIssue(ValidationLedgerErrorCode.INVALID_SAVINGS_GOAL, valid.copy(savingsGoals = listOf(ValidationSavingsGoal("g", " ", money(units = 1), money(units = 0)))))
        assertIssue(ValidationLedgerErrorCode.INVALID_EXCHANGE_RATE, valid.copy(exchangeRates = listOf(rate("USD", "USD"))))
        assertIssue(ValidationLedgerErrorCode.INVALID_LOAN, valid.copy(loans = listOf(loan(startingUnits = 0))))
        val invalidTracking = account(type = ValidationAccountType.INVESTMENT).copy(
            tracking = ValidationAssetTracking(investmentEntries = listOf(ValidationInvestmentEntry("entry", money("EUR", 1)))),
        )
        assertIssue(ValidationLedgerErrorCode.INVALID_ASSET_TRACKING, valid.copy(accounts = listOf(invalidTracking)))
    }

    @Test
    fun detectsDuplicatesAcrossAllLedgerCollections() {
        val base = ledger()
        val duplicateLoan = loan(payments = listOf(paymentRecord("", "same")))
        val duplicateLoanTwo = loan(id = "loan2", payments = listOf(paymentRecord("", "same")))
        val cases = listOf(
            base.copy(accounts = listOf(account(), account())),
            base.copy(categories = listOf(category(), category())),
            base.copy(transactions = listOf(transaction(outflows = listOf(movement())), transaction(outflows = listOf(movement())))),
            base.copy(loans = listOf(loan(id = "same"), loan(id = "same"))),
            base.copy(loanContacts = listOf(ValidationLoanContact("same", "A"), ValidationLoanContact("same", "B"))),
            base.copy(loans = listOf(duplicateLoan, duplicateLoanTwo)),
            base.copy(scheduledTransactions = listOf(ValidationSchedule("same", 1, transaction()), ValidationSchedule("same", 2, transaction()))),
            base.copy(budgets = listOf(ValidationBudget("same", "food", "USD", money(units = 1)), ValidationBudget("same", "food", "USD", money(units = 1)))),
            base.copy(savingsGoals = listOf(ValidationSavingsGoal("same", "A", money(units = 1), money(units = 0)), ValidationSavingsGoal("same", "B", money(units = 1), money(units = 0)))),
            base.copy(templates = listOf(ValidationTemplate("same", transaction()), ValidationTemplate("same", transaction()))),
            base.copy(attachmentIds = listOf("same", "same")),
        )
        cases.forEach { assertIssue(ValidationLedgerErrorCode.DUPLICATE_IDS, it) }
    }

    private fun assertTransactionError(
        expected: TransactionValidationError,
        transaction: ValidationTransaction,
        snapshot: ValidationLedgerSnapshot = ledger(),
        requireDistinct: Boolean = false,
    ) = assertEquals(expected, LedgerValidation.validateTransaction(transaction, snapshot, requireDistinctTransferAccounts = requireDistinct))

    private fun assertIssue(expected: ValidationLedgerErrorCode, snapshot: ValidationLedgerSnapshot) =
        assertEquals(expected, LedgerValidation.validateLedger(snapshot)?.code)

    private fun ledger(
        accounts: List<ValidationAccount> = listOf(account()),
        categories: List<ValidationCategory> = emptyList(),
        transactions: List<ValidationTransaction> = emptyList(),
        loans: List<ValidationLoan> = emptyList(),
        loanContacts: List<ValidationLoanContact> = emptyList(),
        scheduledTransactions: List<ValidationSchedule> = emptyList(),
        budgets: List<ValidationBudget> = emptyList(),
        savingsGoals: List<ValidationSavingsGoal> = emptyList(),
        templates: List<ValidationTemplate> = emptyList(),
        exchangeRates: List<ExchangeRateSpec> = emptyList(),
        attachmentIds: List<String> = emptyList(),
    ) = ValidationLedgerSnapshot(
        accounts, categories, transactions, loans, loanContacts,
        scheduledTransactions = scheduledTransactions,
        budgets = budgets,
        savingsGoals = savingsGoals,
        templates = templates,
        exchangeRates = exchangeRates,
        attachmentIds = attachmentIds,
    )

    private fun account(
        id: String = "cash",
        currency: String = "USD",
        archived: Boolean = false,
        type: ValidationAccountType = ValidationAccountType.CASH,
        opening: ValidationMoney = money(currency, 0),
    ) = ValidationAccount(id, id, type, currency, opening, isArchived = archived)

    private fun category(id: String = "food", parentId: String? = null, archived: Boolean = false) =
        ValidationCategory(id, id, parentId, archived)

    private fun transaction(
        id: String = "txn",
        kind: ValidationTransactionKind = ValidationTransactionKind.EXPENSE,
        outflows: List<ValidationMovement> = emptyList(),
        inflows: List<ValidationMovement> = emptyList(),
        categoryId: String? = null,
        amountDue: ValidationMoney? = null,
        exchangeRate: ExchangeRateSpec? = null,
        changeAdjustment: ValidationChangeAdjustment? = null,
        attachmentIds: List<String> = emptyList(),
        loanId: String? = null,
    ) = ValidationTransaction(id, 1.0, kind, categoryId, amountDue, outflows, inflows, exchangeRate, changeAdjustment, attachmentIds, loanId)

    private fun movement(
        accountId: String = "cash",
        money: ValidationMoney = money(units = 100),
        categoryId: String? = null,
    ) = ValidationMovement(accountId, money, categoryId)

    private fun money(currency: String = "USD", units: Long) = ValidationMoney(currency, units)
    private fun rate(base: String, quote: String, amount: String = "2") = ExchangeRateSpec(base, quote, amount)

    private fun loan(
        id: String = "loan",
        fundingId: String? = null,
        principal: Long = 1_000,
        startingUnits: Long = principal,
        payments: List<ValidationLoanPayment> = emptyList(),
    ) = ValidationLoan(id, "Alex", direction = ValidationLoanDirection.LENT, currency = "USD", startingAmount = money(units = startingUnits), startedAtEpochSeconds = 1.0, settlementAccountId = "cash", fundingTransactionId = fundingId, payments = payments)

    private fun paymentRecord(transactionId: String, id: String = "payment") =
        ValidationLoanPayment(id, 2.0, money(units = 250), transactionId)

    private fun loanTransaction() = ValidationTransaction(
        "txn", 1.0, ValidationTransactionKind.TRANSFER,
        outflows = listOf(movement(money = money(units = 1_000))), loanId = "loan",
        loanActivity = ValidationLoanActivity.FUNDING, loanPrincipalAmount = money(units = 1_000),
    )

    private fun loanPaymentTransaction() = ValidationTransaction(
        "txn", 2.0, ValidationTransactionKind.TRANSFER,
        inflows = listOf(movement(money = money(units = 250))), loanId = "loan", loanPaymentId = "payment",
        loanActivity = ValidationLoanActivity.PAYMENT, loanPrincipalAmount = money(units = 250),
    )

    private fun expenseSplitTransaction() = ValidationTransaction(
        "txn", 1.0, ValidationTransactionKind.EXPENSE, outflows = listOf(movement(money = money(units = 10_000))),
        loanActivity = ValidationLoanActivity.FUNDING, loanFundingMethod = ValidationLoanFundingMethod.EXPENSE_SPLIT,
        loanFundingAllocations = listOf(ValidationLoanAllocation("loan", money(units = 2_000))),
    )

    @Test
    fun invalidTransactionsReportsAllFailingIndexesInSinglePass() {
        val valid = ValidationTransaction("ok", 1.0, ValidationTransactionKind.EXPENSE, outflows = listOf(movement()))
        val missingAccount = ValidationTransaction("bad-1", 2.0, ValidationTransactionKind.EXPENSE, outflows = listOf(movement(accountId = "missing")))
        val empty = ValidationTransaction("bad-2", 3.0, ValidationTransactionKind.EXPENSE)
        val snapshot = ValidationLedgerSnapshot(
            accounts = listOf(ValidationAccount("cash", "Cash", ValidationAccountType.CASH, "USD", money(units = 0))),
            categories = emptyList(),
            transactions = listOf(valid, missingAccount, empty),
        )

        val issues = LedgerValidation.invalidTransactions(snapshot)
        assertEquals(2, issues.size)
        assertEquals(1, issues[0].index)
        assertEquals(TransactionValidationError.MISSING_MOVEMENT_ACCOUNT, issues[0].transactionError)
        assertEquals(2, issues[1].index)
        assertEquals(TransactionValidationError.NO_MOVEMENTS, issues[1].transactionError)
    }
}
