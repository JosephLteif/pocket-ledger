import Foundation
import LedgerShared

enum LoanContactMutationError: LocalizedError, Equatable {
    case invalidName
    case duplicateID
    case duplicateName
    case notFound
    case saveFailed

    var errorDescription: String? {
        switch self {
        case .invalidName: "Enter a name for this loan contact."
        case .duplicateID: "A loan contact with this ID already exists."
        case .duplicateName: "A loan contact with this name already exists."
        case .notFound: "Loan contact not found."
        case .saveFailed: "The loan contact could not be saved."
        }
    }
}

enum LoanContactDataOperation {
    static func adding(_ contact: LoanContact, to data: FinanceData) throws -> FinanceData {
        return try applying(
            LedgerLoanOperations.shared.addContact(
                contact: sharedContact(contact),
                contacts: data.loanContacts.map(sharedContact),
                loans: data.loans.map(sharedLoan)
            ),
            to: data
        )
    }

    static func updating(_ contact: LoanContact, in data: FinanceData) throws -> FinanceData {
        return try applying(
            LedgerLoanOperations.shared.updateContact(
                contact: sharedContact(contact),
                contacts: data.loanContacts.map(sharedContact),
                loans: data.loans.map(sharedLoan)
            ),
            to: data
        )
    }

    static func deleting(id: UUID, from data: FinanceData) throws -> FinanceData {
        return try applying(
            LedgerLoanOperations.shared.deleteContact(
                id: id.uuidString,
                contacts: data.loanContacts.map(sharedContact),
                loans: data.loans.map(sharedLoan)
            ),
            to: data
        )
    }

    static func merging(_ sourceID: UUID, into targetID: UUID, in data: FinanceData) throws -> FinanceData {
        return try applying(
            LedgerLoanOperations.shared.mergeContacts(
                sourceId: sourceID.uuidString,
                targetId: targetID.uuidString,
                contacts: data.loanContacts.map(sharedContact),
                loans: data.loans.map(sharedLoan)
            ),
            to: data
        )
    }

    private static func sharedContact(_ contact: LoanContact) -> LedgerShared.LoanOperationContact {
        LedgerShared.LoanOperationContact(id: contact.id.uuidString, name: contact.name)
    }

    private static func sharedLoan(_ loan: Loan) -> LedgerShared.LoanMutationRecord {
        LedgerShared.LoanMutationRecord(
            id: loan.id.uuidString,
            counterparty: loan.counterparty,
            contactId: loan.counterpartyContactID?.uuidString,
            hiddenFromPeople: loan.hiddenFromPeople.map { KotlinBoolean(bool: $0) }
        )
    }

    private static func applying(
        _ result: LedgerShared.LoanContactMutationResult,
        to data: FinanceData
    ) throws -> FinanceData {
        if let error = result.error { throw mutationError(error) }
        guard result.loans.count == data.loans.count else { throw LoanContactMutationError.saveFailed }
        var updated = data
        updated.loanContacts = try result.contacts.map { contact in
            guard let id = UUID(uuidString: contact.id) else { throw LoanContactMutationError.saveFailed }
            return LoanContact(id: id, name: contact.name)
        }
        for (index, loan) in result.loans.enumerated() {
            guard let id = UUID(uuidString: loan.id), id == updated.loans[index].id else {
                throw LoanContactMutationError.saveFailed
            }
            updated.loans[index].counterparty = loan.counterparty
            updated.loans[index].counterpartyContactID = loan.contactId.flatMap { UUID(uuidString: $0) }
            updated.loans[index].hiddenFromPeople = loan.hiddenFromPeople?.boolValue
        }
        return updated
    }

    private static func mutationError(_ error: LedgerShared.LoanContactMutationCode) -> LoanContactMutationError {
        switch error {
        case .invalidName: .invalidName
        case .duplicateId: .duplicateID
        case .duplicateName: .duplicateName
        case .notFound: .notFound
        default: .notFound
        }
    }
}
