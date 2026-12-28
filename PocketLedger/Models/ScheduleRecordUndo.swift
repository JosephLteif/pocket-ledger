import Foundation

struct ScheduleRecordUndoReceipt {
    let transaction: LedgerTransaction
    let previousSchedule: ScheduledTransaction
    let recordedSchedule: ScheduledTransaction
}

func financeUndoScheduleRecord(
    _ receipt: ScheduleRecordUndoReceipt,
    in data: FinanceData
) -> FinanceData? {
    guard let scheduleIndex = data.scheduledTransactions.firstIndex(where: {
        $0.id == receipt.previousSchedule.id
    }), data.scheduledTransactions[scheduleIndex] == receipt.recordedSchedule,
          let transactionIndex = data.transactions.firstIndex(where: {
              $0.id == receipt.transaction.id
          }), data.transactions[transactionIndex] == receipt.transaction else {
        return nil
    }

    var restored = data
    restored.scheduledTransactions[scheduleIndex] = receipt.previousSchedule
    restored.transactions.remove(at: transactionIndex)
    return restored
}
