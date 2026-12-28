import Foundation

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
        guard !data.loanContacts.contains(where: { $0.id == contact.id }) else {
            throw LoanContactMutationError.duplicateID
        }

        var updated = data
        var contact = contact
        contact.name = try validatedName(contact.name, in: data.loanPeople)
        updated.loanContacts.append(contact)
        return updated
    }

    static func updating(_ contact: LoanContact, in data: FinanceData) throws -> FinanceData {
        var renamed = contact
        renamed.name = try validatedName(contact.name, in: data.loanPeople, excludingID: contact.id)
        return try replacing(contact.id, with: renamed, in: data)
    }

    static func deleting(id: UUID, from data: FinanceData) throws -> FinanceData {
        try replacing(id, with: nil, in: data)
    }

    static func merging(_ sourceID: UUID, into targetID: UUID, in data: FinanceData) throws -> FinanceData {
        guard sourceID != targetID, let target = data.loanPeople.first(where: { $0.id == targetID }) else {
            throw LoanContactMutationError.notFound
        }
        return try replacing(sourceID, with: target, in: data)
    }

    private static func replacing(_ id: UUID, with target: LoanContact?, in data: FinanceData) throws -> FinanceData {
        guard let source = data.loanPeople.first(where: { $0.id == id }) else {
            throw LoanContactMutationError.notFound
        }
        var updated = data
        updated.loanContacts.removeAll { $0.id == id }
        if let target, !updated.loanContacts.contains(where: { $0.id == target.id }) {
            updated.loanContacts.append(target)
        }
        let savedIDs = Set(data.loanContacts.map(\.id))
        for (index, loan) in data.loans.enumerated() {
            let matches: Bool
            if let linked = loan.counterpartyContactID, savedIDs.contains(linked) {
                matches = linked == id
            } else {
                let name = loan.counterparty.trimmingCharacters(in: .whitespacesAndNewlines)
                matches = name.localizedCaseInsensitiveCompare(source.name) == .orderedSame
                    || target.map { name.localizedCaseInsensitiveCompare($0.name) == .orderedSame } == true
            }
            guard matches else { continue }
            updated.loans[index].counterpartyContactID = target?.id
            updated.loans[index].hiddenFromPeople = target == nil ? true : nil
            if let target { updated.loans[index].counterparty = target.name }
        }
        return updated
    }

    private static func validatedName(
        _ rawName: String,
        in contacts: [LoanContact],
        excludingID: UUID? = nil
    ) throws -> String {
        let name = rawName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !name.isEmpty else { throw LoanContactMutationError.invalidName }
        guard !contacts.contains(where: {
            $0.id != excludingID
                && $0.name.trimmingCharacters(in: .whitespacesAndNewlines)
                    .localizedCaseInsensitiveCompare(name) == .orderedSame
        }) else {
            throw LoanContactMutationError.duplicateName
        }
        return name
    }
}
