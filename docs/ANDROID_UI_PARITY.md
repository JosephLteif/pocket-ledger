# Android UI & Feature Parity Tracker

This document tracks visual, functional, and UX parity between the iOS SwiftUI app (`PocketLedger`) and the Android Jetpack Compose app (`androidApp`), while keeping Android idiomatic to **Material 3**.

## Design Direction (Android-Native Material 3)

- **Shared Brand Identity**: Warm **Clay** color palette (espresso dark `#1B1714` / `#29211C`, warm parchment light `#F6EFE5` / `#FFFBF6`, terracotta/peach accent `#E49A78` / `#A35438`, sky blue income, sage positive, coral expense, warm amber warning).
- **Native Android Chrome** (no iOS glass-pill replication):
  - Standard edge-to-edge Material 3 `NavigationBar` with tonal active pill indicator and subtle top hairline divider.
  - Native Material 3 `TopAppBar` with clean action `IconButton`s and standard `ArrowBack` navigation icon.
  - Native Material 3 `ModalBottomSheet` with drag handle, `FilterChip`s, `SegmentedButton`s, and `Switch`es.

---

## Completed Screens & Features

- [x] **Clay Theme & Design Tokens** (`LedgerTheme.kt`, `LedgerUiComponents.kt`)
- [x] **Home / Dashboard** (`LedgerScreen.kt`)
  - Included balances card with primary currency highlight, asset gain/loss, and expandable "What's included?"
  - Collapsible "Needs attention" card
  - "This month" cash flow card + side-by-side Transactions & Most used expense category stat cards
  - Recent activity with circular type icons, Loans card with "Add a loan", Upcoming schedules with relative dates, Next 30 days projected cash flow, Budget pulse, Physical asset gain/loss
- [x] **Transactions** (`LedgerScreen.kt`, `LedgerDetailScreens.kt`)
  - Inline period & type dropdowns, filter sheet trigger, multi-select mode
  - Borderless spent/received summary header and external date section headers
- [x] **Accounts** (`LedgerScreen.kt`)
  - Collapsible Account overview ("Account totals by type" + tappable "Net worth by currency" breakdown)
  - External type headers with tinted square account icons and chevrons
- [x] **Account Detail — Physical Asset & Investment** (`LedgerDetailScreens.kt`, `LedgerAssetScreens.kt`)
  - Hero card with estimated value, recorded balance, total gain/loss, adjust balance CTA, include toggle, and 3-tile activity metrics
- [x] **Budgets** (`LedgerPlanningScreens.kt`)
  - Month switcher, summary progress bar, parent-category grouping, and "View transactions" deep filter
- [x] **Scheduled & Subscriptions** (`LedgerScheduledScreen.kt`)
- [x] **Metrics** (`LedgerMetricsScreen.kt`)
  - Month/Year/Custom + currency selector + Refine dialog, category progress bars, dotted Activity mix, PDF export
- [x] **Templates** (`LedgerMoreFeatureScreens.kt`)
- [x] **Transactions Privacy Gate & Investment Purchase 2-Step Flow** (`LedgerTransactionSheet.kt`, `LedgerInvestmentPurchaseSheet.kt`)
- [x] **More Tab, Customize Dashboard, Settings, Categories Grid, Exchange Rates, Loans Overview, Savings Goals Empty/Card, Pro Sheet**

---

## Completed in This Pass (Android-Native Material 3)

- [x] **Native Material 3 Chrome** (`LedgerScreen.kt`, `LedgerUiComponents.kt`)
  - Edge-to-edge Material 3 `NavigationBar` with tonal active indicator and top divider (replacing floating iOS glass pill)
  - Standard Material 3 `TopAppBar` actions & `ArrowBack` navigation icon (replacing iOS glass toolbar pill & circle back button)
- [x] **Grouped `+` Quick-Actions Menu** (`LedgerScreen.kt`)
  - Sections for `Add transaction` (Expense, Income, Transfer, Scan bill) and `More entries` (Loan, Physical asset purchase, Investment purchase, Scheduled, Templates) with icons
- [x] **More Tab `"Setup guide"` Row** (`LedgerScreen.kt`, `MainActivity.kt`)
- [x] **Standard Account Detail Responsive Metrics & Activity Header** (`LedgerDetailScreens.kt`)
  - Stacks Transactions / Money In / Money Out cleanly when currency amounts are wide (e.g., LBP) so values never truncate
  - External `"Account activity · All time"` section header
- [x] **Search Results Polish** (`LedgerSearchAndCustomize.kt`)
  - External section headers with right-aligned counts and circular tinted icons per result row
- [x] **Loans Person Detail Polish** (`LedgerLoanScreens.kt`)
  - External `"Net balance"` (including `"No outstanding balance."` state) & `"Loans"` section headers and directional arrow badges (Borrowed / Lent)
- [x] **New Savings Goal Bottom Sheet** (`LedgerMoreFeatureScreens.kt`)
  - Converted from `AlertDialog` to full Material 3 `ModalBottomSheet`
- [x] **Scan Bill Sheet Polish** (`LedgerBillScannerSheet.kt`)
  - Material 3 `FilledTonalButton` photo actions, `"View full screen"` preview action, `"+ Add item manually"`, expandable `"Recognized text"` card

---

## Completed Production & Polish Pass

- [x] **System Bars & Light/Dark Edge-to-Edge Contrast** (`LedgerTheme.kt`, `values/themes.xml`, `values-night/themes.xml`)
- [x] **Biometric / Device-Credential Reveal Gate** (`LedgerLock.kt`, `MainActivity.kt`)
- [x] **Android Swipe-to-Go-Back (`BackHandler`)** (`LedgerScreen.kt`, `LedgerLoanScreens.kt`, `LedgerCategoriesScreen.kt`, `MainActivity.kt`)
- [x] **Full-Height Sheets with Deliberate Drag-Down Threshold (`180.dp`)** (`LedgerUiComponents.kt`)
- [x] **Initial "Saved so far" on New Savings Goal** (`LedgerMoreFeatureScreens.kt`, `MainActivity.kt`)
- [x] **Recent Templates in `+` Menu** (`LedgerScreen.kt`)
- [x] **Cross-Currency Implied Exchange Rate Subtext on Account Activity** (`LedgerDetailScreens.kt`)
- [x] **Attach PDF Option in Bill Scanner** (`LedgerBillScannerSheet.kt`)
- [x] **Import & Backup + Setup Wizard Material 3 Polish** (`LedgerBackupScreens.kt`, `LedgerSetupWizard.kt`)
- [x] **Clay Adaptive Launcher Icon & R8 ProGuard Rules** (`res/mipmap-anydpi-v26/`, `proguard-rules.pro`, `build.gradle.kts`)
