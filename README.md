# Pocket Ledger

Pocket Ledger is a local-first personal finance ledger for iPhone, built with SwiftUI. Keep accounts, transactions, budgets, receipts, and reports together without linking a bank account.

[Public site](https://josephlteif.github.io/pocket-ledger/) · [Privacy](https://josephlteif.github.io/pocket-ledger/privacy/) · [Support](https://josephlteif.github.io/pocket-ledger/support/) · [Email](mailto:josephmllteif@icloud.com,josephmllteif@gmail.com)

## What it does

- Tracks balances separately by account currency, including USD and LBP.
- Records purchases split across accounts and currencies, transfers, exchange rates, and change returned in another currency.
- Supports editable transaction history, budgets, scheduled entries, templates, and reports.
- Imports CSV, TSV, JSON, Excel, and supported SQLite exports. Full `.pocketledger` backups can include receipt attachments.
- Scans receipts on device and offers optional on-device writing assistance when Apple’s Foundation Models are available.
- Includes authenticated Siri and Shortcuts actions.

## Privacy and data

Ledger data and attachments are stored locally on the user’s device. The app does not connect to financial institutions or send ledger data to a developer-operated server, advertising network, analytics service, or third-party AI service. Exports are shared only when the user chooses a destination.

Read the full [privacy policy](https://josephlteif.github.io/pocket-ledger/privacy/). For support or privacy questions, email [josephmllteif@icloud.com](mailto:josephmllteif@icloud.com) or [josephmllteif@gmail.com](mailto:josephmllteif@gmail.com). Please do not email account numbers, balances, receipts, backups, or other private financial information.

## Platforms

Pocket Ledger targets iOS 26 with SwiftUI. The Android module currently shows a read-only example using the same Kotlin Multiplatform calculation. It has no access to your iOS ledger. See [the cross-platform plan](CROSS_PLATFORM_PLAN.md) for release gates.

## Run the shared calculation

Use JDK 21 and the checked-in Gradle wrapper. On Windows, replace `sh ./gradlew` with `.\gradlew.bat`.

- Run `sh ./gradlew :shared:jvmTest` to test signed minor-unit totals and overflow handling.
- With Android SDK 35 and Build Tools 35.0.0 installed, set `ANDROID_HOME` and run `sh ./gradlew :androidApp:assembleDebug`. The APK is in `androidApp/build/outputs/apk/debug/`. The sample adds 1,250 and −350 minor units and should show 900.
- On macOS, run `xcodegen generate --spec project.yml` and build the PocketLedger scheme in Xcode. The app build phase invokes Gradle for the selected device or simulator SDK. Debug builds compare available balances against Kotlin after Swift filters accounts and values assets. Swift remains authoritative.

## Test without a simulator

Run **Ledger logic tests** in Actions for the routine checks. Swift runs on macOS and Kotlin runs on Linux in parallel. Neither job boots a simulator or packages an app.

- Run `swift test` on macOS to cover the Swift models, imports, backup codecs, dashboard preferences and checkpoint files. Linux runs the portable subset without Apple's frameworks. Use `--scratch-path` to keep build files outside the repository.
- Run `sh ./gradlew :shared:jvmTest` for shared arithmetic.
- Put new host tests in `PocketLedgerTests/`. Reserve `PocketLedgerTests/iOS/` for behavior that needs the app, including SwiftData, registered file types, PDF generation, navigation and the Kotlin framework bridge.

For a tested IPA, enable `run_simulator_tests` in **Build unsigned iOS IPAs**. Both logic jobs run alongside the simulator job. Packaging waits for all three to pass. Leaving the option off preserves the build-only path.

The simulator job caches Xcode compilation results by architecture, Xcode version, simulator SDK and project configuration. Xcode checks compilation inputs before reusing each result. Compare the compile step's build timing summary, simulator boot time and test duration separately on cold and warm runs.

## Build an unsigned iOS artifact

The **Build unsigned iOS IPAs** workflow selects Xcode 27.2 on the hosted `xcode-27` macOS runner. XcodeGen creates the project from `project.yml`. The workflow builds without Apple signing credentials and uploads a short-lived IPA artifact.

1. Open the project’s Actions page.
2. Select **Build unsigned iOS IPAs** and choose **Run workflow**.
3. Download the artifact from the completed run.

The unsigned artifact is for development and sideloading; it is not an App Store distribution build. Apple signing, App Store metadata, and on-device behavior require separate Apple-side setup and review.

## Build an isolated sandbox sideload

Enable `include_sandbox` in **Build unsigned iOS IPAs** to create a second installable app with bundle ID `com.josephlteif.pocketledger.sandbox` and app group `group.com.josephlteif.pocketledger.sandbox`. It uses a separate storage container and can sit beside the normal `com.josephlteif.pocketledger` app, so test transactions do not mix with the ledger you use every day.

## Project layout

- `PocketLedger/App`: SwiftUI screens, ledger state, import/export, and app intents.
- `PocketLedger/Models`: ledger, finance, and reporting models.
- `PocketLedger/Services`: storage, security, receipt processing, and local notifications.
- `PocketLedger/Shared`: App Intents and shared finance actions.
- `PocketLedger/Config`: app entitlements and privacy manifest.
- `docs/`: public product, privacy, and support pages deployed with the Pages workflow.
- `.github/workflows/`: unsigned app build and public site deployment workflows.

## Security notes

The optional app lock protects the main app surface. App Intent actions that change ledger data require authentication. File imports, exports, and backups are user initiated. See the in-app privacy policy and the public [privacy page](https://josephlteif.github.io/pocket-ledger/privacy/) for storage and deletion details.
