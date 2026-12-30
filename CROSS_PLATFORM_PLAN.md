# Pocket Ledger cross-platform plan

Keep SwiftUI on iOS and use Jetpack Compose on Android. Share financial rules through Kotlin Multiplatform (KMP). Each app owns its storage and platform integrations. Android starts with Room. Both apps work offline without an account.

## Release constraints

- Preserve the iOS bundle ID, signing entitlements, App Group, SwiftData schema, payload format, receipt paths and record IDs. Keep existing backups readable.
- Keep money in integer minor units. Specify rounding, exchange rates, calendar boundaries and time zones in shared examples.
- Keep Siri, Shortcuts, app lock, notifications, on-device intelligence and saved dashboard preferences working independently of Android.
- Only one implementation writes a change. Pause rollout on a mismatch, retain the Swift path and investigate. Never reset or reinstall to fix a failed upgrade.

## Phase 1 — Protect existing ledgers

- [x] Distinguish unavailable storage from a fresh install. Prevent redirection to a second ledger if the shared store fails.
- [x] Preserve the last good snapshot if a receipt cannot be read. Reject incomplete or duplicate receipt files in recovery snapshots and stop restores on file write failures. Retain explicit missing-file placeholders from older imports.
- [x] Add isolated tests for storage failures, receipt recovery and reopening a saved ledger.
- [x] Run the backup codec tests on the macOS host (`114` host tests) and `PocketLedgerTests/FinanceStorageTests` (`9` tests) on an iOS simulator.
- [ ] Verify on a physical iPhone that unlocking and relaunching recovers from inaccessible storage without running setup or clearing reminders.
- [x] Before rewriting an older ledger payload, save its original bytes and receipts to a separate protected checkpoint. Verify each file by reading it back. Stop both app and Shortcut writes if verification fails.
- [x] Exercise interrupted checkpoint creation, retry after publication, changed bytes, missing receipts and blocked destinations in portable tests.
- [x] Check an older Swift model's encoded ledger against the current decoder, checkpoint and encoder.
- [x] Run the SwiftData upgrade checkpoint, failed-restore, and rollback tests (`PocketLedgerTests/FinanceStorageTests`) on an iOS simulator and confirm the original ledger and last-good snapshot remain usable.
- [ ] Verify on a physical iPhone: device file protection, low disk space, and process termination during checkpoint creation.
- [ ] Run the sandbox rehearsal below using an actual prior build. Record build numbers and results here without private data.

### Checkpoint behavior and release gates

The production payload stays at version 1. Read-only KMP integration needs no conversion. A future payload version increase triggers the checkpoint on the first save or Shortcut append against an older record. This covers backward-readable JSON payloads only. An incompatible SwiftData schema change would require a separate migration before opening the container.

The checkpoint lives beside the database in `PocketLedger-before-upgrade-v<source version>`. It contains `ledger.json` and one file per receipt ID. A retry must match the original bytes. A missing receipt, including a placeholder from a partial import, blocks the upgrade. Preserve both copies if a retry disagrees. Use `readForRecovery()` in a compatible recovery build to restore into a separate empty ledger and compare before replacing anything. Never downgrade over newer data.

Before enabling a production version increase, provide checkpoint retention and deletion controls, resolve legacy missing receipts explicitly, and complete the device checks above. Keep the existing user recovery snapshot independent.

### Validation log

- 2026-12-28 · Linux Swift 6.4 · All three `LedgerMigrationCheckpointTests` passed. A separate 16 KiB process file-size limit interrupted a 1 MiB receipt write. No partial checkpoint was published and an unrestricted retry succeeded. This simulated a write failure, not an actual full iPhone.
- 2026-12-28 · A synthetic ledger encoded with the Swift models from `956dd69` passed recovery and re-encoding with the current models. Original payload bytes, account, transaction and receipt IDs, amount and receipt linkage matched. This did not exercise an installed IPA or SwiftData.
- 2026-12-28 · Swift syntax checks passed. Simulator execution is pending because this workstation lacks `xcrun`.
- 2026-12-29 · Linux Swift 6.4 (`80` host tests), Kotlin `:shared:jvmTest`, `:androidApp:testDebugUnitTest`, and `4` `:androidApp:connectedDebugAndroidTest` tests on Android 15 (API 35) passed. Verified Room v1→v6 migrations, interrupted restore rollback, receipt persistence, Keystore PIN migration/lockout, and synthetic Swift↔Android `.pocketledger` bundle round-trips.
- 2026-12-29 · GitHub Actions macOS Xcode 27.2 (`52500343929`, build `353`) passed all 5 jobs: `114` macOS Swift host tests (`1.16s`), Kotlin `:shared:jvmTest`, `18` iPhone 18 Pro simulator tests (`AppIntegrationTests`, `AppNavigationTests`, `FinanceStorageTests` — `1.50s` test execution), normal & sandbox IPAs (`PocketLedger-build-353`), and Android debug APK (`PocketLedger-Android-debug-353`). Cold vs. warm simulator timings: compile `5m32s` → `3m45s`, boot `1m24s` → `1m23s`, run `6m40s` → `3m52s`. Run `52491627974` confirmed a failed simulator job blocks IPA and APK packaging. Physical-device rehearsals remain pending.

## Phase 2 — Connect the shared engine

- [x] Add Gradle modules for `shared` and `androidApp` alongside the existing iOS project. Keep platform APIs out of common code.
- [x] Wire the static LedgerShared framework into XcodeGen and add shared tests and Android APK builds to CI. Keep normal, sandbox and screenshot builds configured.
- [x] Pass single-currency amounts to a read-only Kotlin total. The Android sample uses synthetic amounts. Debug iOS builds compare the Kotlin result against the Swift available balance. Swift owns persistence and remains authoritative.
- [x] Run the JVM tests, build a debug APK and verify its signature, launcher and SDK levels locally.
- [x] Split host Swift and Kotlin tests from iOS integration tests. Check that all 115 original test methods are retained and add a simulator balance comparison.
- [x] Compare cold and warm simulator compilation, boot and test durations after the workflow is published. Verify that a failed host or simulator job blocks packaging.
- [x] Build this revision on macOS for simulator and device. Exercise the Swift/Kotlin comparison with the existing available balance tests. Verify the normal and sandbox IPAs and Android workflow artifact.
- [x] Launch the sample on Android 15 (API 35). Verified the foreground activity and on-screen total of 900 minor units on 2026-12-28. This checks the shared calculation only.

## Phase 3 — Prove equivalent results

- [x] Implement checked currency precision changes and movement-based balances in Kotlin. Add debug iOS comparisons after Swift converts each movement into the account currency. Swift remains authoritative.
- [x] Implement shared KMP domain slices: `LedgerMoney`, `LedgerBalances`, `LedgerTotals`, `LedgerConversion`, `LedgerSummary`, `LedgerCategories`, `LedgerBudgets`, `LedgerLoans`, `LedgerSchedules`, `LedgerSavings`, and `LedgerBackupSchema`. Wire `#if DEBUG && os(iOS)` parity checks across `FinanceModel.swift`, `FinanceValidation.swift`, `LedgerAnalytics.swift`, `LedgerSnapshots.swift`, `LedgerStore.swift`, and `LedgerBackupCodec.swift` while Swift remains authoritative.
- [x] Capture synthetic Swift reference cases and cross-language parity test suites covering refunds, transfers, adjustments, mixed currencies, historical budgets, nested categories, partial loan settlements, savings goals, recurring dates, and backup schema (`114` macOS / `80` Linux Swift host tests + Kotlin JVM tests passing).
- [x] Run the new iOS bridge tests on an Apple simulator. Cover changes in precision separately from exchange-rate conversion. Android rejects excess decimal digits while Swift's localized parser rounds them.
- [x] Compare remaining results in memory against Swift on iOS simulator/device while Swift remains authoritative (including proposed edits before saving once). Keep financial values out of logs.

## Phase 4 — Native Android

- [x] Start the Compose and Room foundation alongside Phase 3. Verify account creation, income, expense, rejection of excess precision and persistence across relaunch on Android 15. The synthetic USD account retained 112.65 after installing an updated APK.
- [x] Build iOS-aligned Material 3 UI with 4 tabs, warm parchment & evergreen Light/Dark themes, iOS-style Transaction Editor `ModalBottomSheet`, Room v1→v6 non-destructive migrations, Categories, Budgets (with historical limits, rollover, and completed-month snapshots), Loans (with settlement history and linked transactions), Savings goals, Scheduled transactions, Templates, Exchange rates, Metrics, Receipt attachments, iOS-compatible Import & Backup, and App lock — verified with unit tests and Android 15 emulator integration tests.
- [x] Add reminder notifications (`WorkManager`) and biometric lock on top of the Android Keystore HMAC-SHA256 PIN lock with rate limiting, automatic `onStop` relock, and `FLAG_SECURE`.
- [ ] Test versioned iOS backup import with receipts on a clean device against a real iOS export and compare IDs, balances, histories and receipt bytes. Treat importing as a one-time copy. (Synthetic Swift↔Android bundle round-trips pass on Linux Swift and Android 15 emulator.)

## Phase 5 — Retire duplicate logic (Option A: Native SwiftUI + Compose, Shared KMP Engine)

- [x] Switch iOS Release & Debug builds (`#if canImport(LedgerShared)`) to execute `LedgerShared` authoritatively across money parsing/recast, currency conversion, account balances, totals, categories, budgets, loans, schedules, cash-flow summaries, savings, and backup schema validation. Keep SwiftData, app state, and iOS integrations native.
- [x] Consolidate bill/receipt parsing (`LedgerBillParser`) into `shared/` and wire both Android (`LedgerBillParser.kt`) and iOS (`BillScannerParser.swift`) to it.
- [x] Consolidate remaining pure duplicated engines into `shared/`: `AssetTracking` (+ trades & metal price parsing), full `FinanceValidation`, and CSV/XLSX `StatementImport`.
- [x] Consolidate backup envelope/integrity (`LedgerBackupCodec`), remaining analytics & snapshots (`LedgerAnalyticsEngine`, `LedgerSnapshotsEngine`, `LedgerPresentation`, `LedgerSearch`), and intent query logic (`LedgerIntentQueries`) into `shared/`.
- [x] Extract pure store mutation rules & loan operations (`LedgerStoreReducers`, `LedgerLoanOperations`) into `shared/` and delegate iOS `LedgerStore.swift` / `LoanContactDataOperation.swift` and Android `LedgerLoanLogic.kt` to them.
- [x] Move iOS-only tests (`LedgerMigrationCheckpointTests`, `DashboardPreferencesTests`) to `PocketLedgerTests/iOS`, remove the SwiftPM host test target and duplicate Swift logic tests, and retire `Package.swift`.
- [x] Remove the remaining Swift `#if canImport(LedgerShared) ... #else` fallback implementations from iOS source files.
- [ ] Evaluate web separately with a read-only report prototype. Decide on optional synchronization, encryption and conflict resolution before sharing live data across devices.

Option A consolidates money, balances, totals, conversion, categories, budgets, loans, loan operations, schedules, savings, cash-flow summaries, backup schema & envelope validation, bill parsing, asset valuation, metal quote parsing, finance validation, statement import, analytics, search, category picker/filtering, dashboard/metrics snapshots, intent queries, and store mutation rules in `shared/` (161 KMP JVM tests passing). SwiftPM and its duplicate host logic tests are retired; iOS UI, SwiftData storage, and Apple platform integrations remain native.

## Sandbox upgrade rehearsal

1. Install the previous sandbox IPA and seed synthetic accounts, transactions, budget history, loan payments, schedules and receipts. Save a full backup outside the app and verify it restores in an independent installation.
2. Record IDs, balances by currency, financial history, settings and receipt hashes. Install the candidate over that same sandbox with matching signing and identifiers. Do not uninstall.
3. Compare all recorded values before editing. Exercise launch with protected files unavailable, then unlock and retry. Check Siri, Shortcuts, app lock, notifications and dashboard preferences.
4. Add an expense and receipt, relaunch and verify both. Export and restore independently. Compare ledger values and receipt bytes again.
5. On failure, stop release, preserve the affected container and reproduce on a copy. Verify a compatible recovery build before attempting rollback. Keep an independently verified personal backup before updating the primary device.
