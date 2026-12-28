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
- [ ] Run the backup codec tests on the macOS host and `PocketLedgerTests/FinanceStorageTests` on an iOS simulator. Verify that unlocking and relaunching recovers from inaccessible storage without running setup or clearing reminders.
- [x] Before rewriting an older ledger payload, save its original bytes and receipts to a separate protected checkpoint. Verify each file by reading it back. Stop both app and Shortcut writes if verification fails.
- [x] Exercise interrupted checkpoint creation, retry after publication, changed bytes, missing receipts and blocked destinations in portable tests.
- [x] Check an older Swift model's encoded ledger against the current decoder, checkpoint and encoder.
- [ ] Run the SwiftData upgrade and rollback tests on Apple hardware or a simulator. Verify device file protection, low disk space, process termination during checkpoint creation and failed restore. Confirm that the original ledger and last-good snapshot remain usable.
- [ ] Run the sandbox rehearsal below using an actual prior build. Record build numbers and results here without private data.

### Checkpoint behavior and release gates

The production payload stays at version 1. Read-only KMP integration needs no conversion. A future payload version increase triggers the checkpoint on the first save or Shortcut append against an older record. This covers backward-readable JSON payloads only. An incompatible SwiftData schema change would require a separate migration before opening the container.

The checkpoint lives beside the database in `PocketLedger-before-upgrade-v<source version>`. It contains `ledger.json` and one file per receipt ID. A retry must match the original bytes. A missing receipt, including a placeholder from a partial import, blocks the upgrade. Preserve both copies if a retry disagrees. Use `readForRecovery()` in a compatible recovery build to restore into a separate empty ledger and compare before replacing anything. Never downgrade over newer data.

Before enabling a production version increase, provide checkpoint retention and deletion controls, resolve legacy missing receipts explicitly, and complete the device checks above. Keep the existing user recovery snapshot independent.

### Validation log

- 2026-12-28 · Linux Swift 6.4 · All three `LedgerMigrationCheckpointTests` passed. A separate 16 KiB process file-size limit interrupted a 1 MiB receipt write. No partial checkpoint was published and an unrestricted retry succeeded. This simulated a write failure, not an actual full iPhone.
- 2026-12-28 · A synthetic ledger encoded with the Swift models from `956dd69` passed recovery and re-encoding with the current models. Original payload bytes, account, transaction and receipt IDs, amount and receipt linkage matched. This did not exercise an installed IPA or SwiftData.
- 2026-12-28 · Swift syntax checks passed. Simulator execution is pending because this workstation lacks `xcrun`.

## Phase 2 — Connect the shared engine

- [x] Add Gradle modules for `shared` and `androidApp` alongside the existing iOS project. Keep platform APIs out of common code.
- [x] Wire the static LedgerShared framework into XcodeGen and add shared tests and Android APK builds to CI. Keep normal, sandbox and screenshot builds configured.
- [x] Pass single-currency amounts to a read-only Kotlin total. The Android sample uses synthetic amounts. Debug iOS builds compare the Kotlin result against the Swift available balance. Swift owns persistence and remains authoritative.
- [x] Run the JVM tests, build a debug APK and verify its signature, launcher and SDK levels locally.
- [x] Split host Swift and Kotlin tests from iOS integration tests. Check that all 115 original test methods are retained and add a simulator balance comparison.
- [ ] Compare cold and warm simulator compilation, boot and test durations after the workflow is published. Verify that a failed host or simulator job blocks packaging.
- [ ] Build this revision on macOS for simulator and device. Exercise the Swift/Kotlin comparison with the existing available balance tests. Verify the normal and sandbox IPAs and Android workflow artifact.
- [x] Launch the sample on Android 15 (API 35). Verified the foreground activity and on-screen total of 900 minor units on 2026-12-28. This checks the shared calculation only.

## Phase 3 — Prove equivalent results

- [ ] Capture synthetic Swift reference cases covering refunds, transfers, adjustments, mixed currencies, historical budgets, nested categories, partial loan settlements and recurring dates.
- [ ] Compare results in memory against Swift while Swift remains authoritative. Compare proposed edits before saving once. Keep financial values out of logs.
- [ ] Move one area at a time through arithmetic, balances, dashboard metrics, budgets, conversions, loans, schedules, editing and finally import/export. Require exact agreement or an explicitly reviewed correction for every difference.

## Phase 4 — Native Android

- [ ] Build accounts, manual entry and balances first. Add dashboard, budgets, loans, metrics, reminders and biometric lock.
- [ ] Support versioned iOS backups with receipts. Test import on a clean device and compare IDs, balances, histories and receipt bytes. Treat importing as a one-time copy.

## Phase 5 — Retire duplicate logic

- [ ] Remove a Swift implementation only after parity tests, sandbox upgrade and a stable release. Retain platform-specific features and the reference cases.
- [ ] Evaluate web separately with a read-only report prototype. Decide on optional synchronization, encryption and conflict resolution before sharing live data across devices.

## Sandbox upgrade rehearsal

1. Install the previous sandbox IPA and seed synthetic accounts, transactions, budget history, loan payments, schedules and receipts. Save a full backup outside the app and verify it restores in an independent installation.
2. Record IDs, balances by currency, financial history, settings and receipt hashes. Install the candidate over that same sandbox with matching signing and identifiers. Do not uninstall.
3. Compare all recorded values before editing. Exercise launch with protected files unavailable, then unlock and retry. Check Siri, Shortcuts, app lock, notifications and dashboard preferences.
4. Add an expense and receipt, relaunch and verify both. Export and restore independently. Compare ledger values and receipt bytes again.
5. On failure, stop release, preserve the affected container and reproduce on a copy. Verify a compatible recovery build before attempting rollback. Keep an independently verified personal backup before updating the primary device.
