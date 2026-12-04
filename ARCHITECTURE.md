# Architecture

How MyFinance works inside. Read this before changing anything in `data/` or `domain/`.

## Principles

1. **Offline and private.** No `INTERNET` permission (stripped in the manifest with `tools:node="remove"`). Nothing leaves the device. Any feature that needs the network is a design discussion first, not a dependency bump.
2. **Rules are pure Kotlin.** Parsing, money, limits, budget maths and matching live in `domain/` with no Android imports, so they're fast to test and easy to reason about.
3. **One place changes data.** `Ledger` is the only writer. Screens read `StateFlow`s and call `Ledger` methods; they never write through DAOs.
4. **Money is `Long` minor units.** Never `Double` for amounts. LKR is the home currency; USD converts at the user's rate only for display and totals.
5. **The user confirms.** Live SMS become `PENDING` until confirmed. The app suggests and never silently decides spending categories for new merchants.

## Layers

```mermaid
flowchart TB
    subgraph Android["Android entry points"]
        SMS[SmsReceiver<br/>SMS_RECEIVED]
        Worker[PeriodicWorker<br/>every 3 h]
        Boot[BootReceiver]
        Notif[NotificationActionReceiver<br/>Confirm / Not mine]
        Blocker[BlockerService<br/>accessibility]
        Main[MainActivity<br/>app lock + Compose]
    end
    subgraph UI["ui/ (Compose)"]
        Screens[Screens + Charts]
        Snap[Snapshot: MonthSnapshot]
    end
    subgraph Core["data/"]
        Ledger[Ledger<br/>the single writer]
        Settings[SettingsRepo<br/>DataStore]
        DB[(Room + SQLCipher<br/>AppDatabase)]
        Insights[Analytics / Insights<br/>pure aggregation]
    end
    subgraph Domain["domain/ (pure Kotlin)"]
        Parser[SmsParser]
        Limits[LimitsEngine]
        Budget[BudgetMath]
        Match[Matching + Categorizer]
        Money[Money]
    end
    SMS --> Ledger
    Worker --> Ledger
    Boot --> Worker
    Notif --> Ledger
    Main --> Screens
    Screens --> Snap --> Ledger
    Screens --> Insights
    Ledger --> DB
    Ledger --> Settings
    Ledger --> Parser & Limits & Budget & Match & Money
    Ledger -- LedgerEvents --> Notifier[notify/Notifier]
    Ledger -- blocks --> Settings
    Blocker -- reads blocks --> Settings
    Blocker --> Lock[LockActivity]
```

| Package | Responsibility | Android? |
|---|---|---|
| `domain/` | `SmsParser`, `Money`, `LimitsEngine`, `BudgetMath`, `Matching`/`Categorizer` | No: pure Kotlin |
| `data/` | Room entities and DAOs (`Database.kt`, `Entities.kt`), `Ledger`, `SettingsRepo`, `Analytics`, `Insights` | Room / DataStore |
| `sms/` | `SmsReceiver` (live, multipart joined, `goAsync`), `SmsImporter` (history and catch-up scans) | Yes |
| `notify/` | Channels, transaction / limit / plan notifications, action receiver | Yes |
| `block/` | `BlockerService` (sees only which app is in front) and `LockActivity` (pause screen) | Yes |
| `security/` | `DbKey` (Keystore-wrapped SQLCipher passphrase), `secureWindow()` | Yes |
| `work/` | `PeriodicWorker` (catch-up scan, housekeeping, plan reminders), `BootReceiver` | Yes |
| `ui/` | Theme, shared components, charts, one file per screen area, `Snapshot` | Compose |

`MyFinanceApp` wires it together: it opens the database (`openDatabase()`, overridable in tests), builds `Ledger` and `Notifier`, seeds categories and schedules the worker.

## Data model

```mermaid
erDiagram
    Account ||--o{ Txn : "accountId"
    Category ||--o{ Txn : "categoryId"
    Category ||--o{ BudgetLine : "categoryId"
    IncomeSource ||--o{ Txn : "incomeSourceId"
    SpendLimit ||--o{ LimitEvent : "limitId"
    SpendLimit ||--o{ PendingLimitChange : "limitId"
    Category ||--o{ MerchantRule : "categoryId"
    Category ||--o{ Plan : "categoryId"
```

| Entity | Notes |
|---|---|
| `Txn` | `type` DEBIT/CREDIT/TRANSFER, `amountMinor` + `currency`, `merchant` + `merchantKey` (normalised), `status` PENDING/CONFIRMED/REJECTED, `source` SMS/MANUAL, `smsBody` (cleared after 30 days), `reference`, `transferPairId`, `balanceAfterMinor`, `financeMonth` (yyyyMM; set only on an income the user moved to another month, else null) |
| `Account` | BANK, CARD, WALLET, CASH or DEPOSIT; `last4` matches SMS; `balanceMinor` + `balanceUpdatedAt`; `includeInBudget`, `trackSms`; cards have `creditLimitMinor`, `dueDay` |
| `Category` | Seeded defaults; flags `isNeed`, `isIncome`, `isTransfer`; `defaultKind` |
| `BudgetLine` | Primary key `(month yyyyMM, categoryId)`; `kind` FIXED / FLEXIBLE / SAVINGS |
| `SpendLimit` | Scope TOTAL / CATEGORY / MERCHANT, period DAY/WEEK/MONTH, optional time window, money and/or count cap, strength SOFT/FIRM/HARD, rollover, `blockedPackages` |
| `PendingLimitChange` | A loosening or deletion of a HARD limit waiting out the 24-hour cooling-off |
| `LimitEvent` | Threshold crossings, breaches, reasons, overrides (an audit trail) |
| `MerchantRule` | Remembered merchant → category (auto-confirms future SMS from that merchant) |
| `IncomeSource`, `SavingsGoal`, `Plan`, `UnparsedSms`, `MerchantGroup` | As named. `MerchantGroup.members` is merchant keys joined with `|` |

Settings that aren't money data (currency, theme, rate, month start day, senders allow-list, partner phone, active blocks) live in DataStore (`SettingsRepo`).

### Finance months

`domain/FinanceMonth` turns a start day (1–28, `Settings.monthStartDay`) into month ranges. A month starting on the 16th or later is
named after the month it ends in (start 25 → "December" = 25 Nov – 24 Dec); otherwise after the month it starts in. Day 1 is the calendar month.

- `Ledger.financeMonthOf(t)` = `t.financeMonth` if the user moved it, else the finance month of its date.
- `Ledger.txnsInMonth(m)` reads a window two months either side and keeps transactions whose `financeMonthOf` is `m`, so a moved income shows up in its new month and not its old one.
- `Ledger.setFinanceMonth(id, m)` moves one transaction; moving it back to its own month clears the field. Nothing else is rewritten.
- `BudgetMath` (pace, safe-to-spend days left), `LimitsEngine` (MONTH period), `Snapshot`, Budget, Plans, Spending and Analytics all take the start day. Analytics pins a moved income to the first or last day of its new month in the day-by-day view.
- `BudgetLine.month` keys stay `yyyyMM` and mean the finance month of that name.

### Migrations

- Schemas are exported to `app/schemas/` and **must be committed**.
- Every version bump needs a `Migration` in `Database.kt` (see `MIGRATION_1_2`, `MIGRATION_2_3`), registered in `AppDatabase.build`, and a test in `MigrationTest` using `MigrationTestHelper`.
- Never use `fallbackToDestructiveMigration`: it would delete a user's history.

## The SMS pipeline

```mermaid
sequenceDiagram
    participant OS as Android
    participant R as SmsReceiver / SmsImporter
    participant L as Ledger.ingestSms
    participant P as SmsParser
    participant N as Notifier
    OS->>R: SMS (sender, body, time)
    R->>L: ingestSms(sender, body, at, live)
    L->>P: parse(sender, body, allowList)
    alt NotFinancial / Ignored
        P-->>L: drop
    else Unparsed (bank sender, unreadable)
        P-->>L: save UnparsedSms → Review screen
    else Parsed
        P-->>L: type, amount, currency, last4, merchant, ref, balance
        L->>L: duplicate? transfer pair? merchant rule? income match? ATM → cash
        L->>L: insert Txn (live → PENDING, history → CONFIRMED)
        L->>L: applyBalance, checkLimits
        L-->>N: onNewTransaction / onLimitCrossed (live only)
    end
```

**Parser steps** (`SmsParser.parse`):
1. Personal numbers (digits only) → `NotFinancial`.
2. Strip bank boilerplate ("Do not share OTP", "To Inq Call 011…") **before** anything else, otherwise a safety footer makes a real transaction look like an OTP.
3. No amount → `NotFinancial`, or `Unparsed` if it's from a bank and mentions debit/credit.
4. Ignore OTPs, due-date reminders, declined, pre-auth, promos.
5. Direction: "payment … received" is a credit; "credit card" says nothing about direction; otherwise the earliest debit/credit word wins.
6. Account: masked digits (`**1234`, `XX1234`), "ending 1234", or "A/C 1234".
7. Amount: the first currency amount that isn't the balance.
8. Merchant: after at/to/for (debits) or from/at/for (credits); channel prefixes (`eCom`, `POS`) and trailing terminal IDs are removed; stored upper-case, shown title-case (`Insights.pretty`).

**Ledger rules after parsing** (`Ledger.addParsed`):
- **Duplicates:** same reference, or same amount and account within 2 minutes.
- **Transfers:** a debit and credit of the same amount between two of the user's accounts within 10 minutes are paired and filed as Transfers (not spending).
- A credit into a **card** account is a repayment (Transfers), not income.
- **ATM** withdrawals move money into the cash wallet.
- **Balances:** an SMS balance is used directly for bank accounts. Otherwise the amount is added or subtracted, but **only if the transaction is newer than `balanceUpdatedAt`**. That makes 90-day re-scans safe after you've typed a balance.

## Money, budget and limits

- `Money`: parse, format (`LKR 1,350`, `$12.40`, real minus sign), convert LKR⇄USD at `lkrPerUsd`.
- **Spending** (`Ledger.isSpend`): confirmed or pending DEBITs, not rejected, not in an account excluded from the budget, not in a Transfer or Income category.
- **Income** (`Ledger.isIncome`): CREDITs in an Income category (or uncategorised).
- **Safe to spend today** (`BudgetMath.safeToSpendToday`): (spendable budget − spent before today − upcoming plans this month) ÷ days left, minus today's spending, capped by the daily-limit status. Shown as 0 with "Over by …" when negative.
- **Limits** (`LimitsEngine`): computes a `LimitStatus` per rule for its period (weeks start Monday; months are finance months). Windows can wrap midnight. A daily rollover carries yesterday's unused amount. `crossing` reports newly crossed thresholds (50/80/100% by default).
  - SOFT: notify.
  - FIRM: confirming a breaking transaction needs a typed reason (`reasonNeeded`), so the notification's Confirm opens the app.
  - HARD: `Ledger.saveLimit` applies tightening immediately; loosening or deleting creates a `PendingLimitChange` applied after 24 hours. A breach writes **blocks** (package + until) to settings, which `BlockerService` enforces by showing `LockActivity` over those apps. Overrides last 30 minutes and are logged.

## UI

- Single activity (`MainActivity`, a `FragmentActivity` for `BiometricPrompt`), Navigation Compose with string routes. Bottom bar: Home, Budget, Analytics, Accounts, More.
- Routes other apps may request through `EXTRA_ROUTE` are checked against an allow-list.
- `rememberSnapshot(month)` builds a `MonthSnapshot` (spend by category, income, budget lines, safe-to-spend, limit statuses) shared by Home and Budget.
- `Analytics` and `Insights` are pure aggregation over `Txn` lists (per day, per month, per place, per group). Screens pass in `isSpend`/`isIncome`/`toLkr`.
- **Theme:** true black dark scheme and white light scheme. Extra colours live in `MaterialTheme.ext`. Fonts: Space Grotesk (numbers and headings) and Inter (text), both bundled under OFL.
- **Charts** (`ui/Charts.kt`): drawn on a `Canvas`, no chart library. One y-axis per chart, 2dp lines, bars with 4dp rounded tops, dashed reference lines (budget, daily limit), direct end labels, legends for two series, and a spoken `contentDescription` summary. Chart colours (`chartIncome`, `chartExpense`) were validated for colour-blind separation and contrast in both themes. Every chart has a table next to it.

## Security model

| Threat | Mitigation |
|---|---|
| Data leaving the device | No `INTERNET`; no backup or device transfer; no analytics SDKs |
| Someone picks up the unlocked phone | `BiometricPrompt` (biometric or device credential) on launch and after 60 s in the background |
| Files copied off the device (root, forensic) | SQLCipher database; passphrase wrapped by a non-exportable AES-GCM Keystore key (`DbKey`) |
| Screen capture and remote-control apps | `FLAG_SECURE`, Recents screenshot off, `filterTouchesWhenObscured`, `accessibilityDataSensitive` (API 34+) |
| Lock-screen snooping | `VISIBILITY_PRIVATE` with a generic public version; actions need unlock (`setAuthenticationRequired`) |
| Other apps poking components | Only the launcher activity is exported (route allow-list). SMS receiver requires `BROADCAST_SMS`. Everything else is not exported or system-permission-guarded. `PendingIntent`s are immutable |
| Spoofed bank SMS | Sender allow-list, plus live transactions stay PENDING until confirmed |
| Tampered updates | Release APK signed with the owner's key; Android rejects updates signed with another key |

Settings in DataStore are app-private but not encrypted. They hold no transaction data.

## Background work

- `SmsReceiver` handles live SMS immediately (`goAsync`, joined multipart).
- `PeriodicWorker` (every 3 h): catch-up SMS scan since `lastSmsScanAt`, housekeeping (apply due limit changes, roll overdue plans, clear old SMS bodies), plan reminders (3 days before and on the day).
- `MainActivity` runs housekeeping and `SmsImporter.catchUp` on resume when unlocked **and** right after unlocking (onResume fires before the biometric prompt finishes).
- `Ledger.ingestSms` records the time and outcome (never the text) of the last live SMS from a bank sender in settings, shown by the *SMS check* in Settings.

## Testing strategy

- `domain/` is covered by plain JUnit (`SmsParserTest`, `DomainTest`).
- `Ledger` is covered end to end with Robolectric and an in-memory Room database (`LedgerTest`).
- Database upgrades: `MigrationTest` builds real v1 and v2 databases from the exported schemas.
- UI: `ScreenshotTest` renders each screen with seeded sample data (a `TestApp` swaps in an in-memory, unencrypted database, because SQLCipher's native code doesn't load on the JVM). Look at the PNGs; they're how layout bugs get caught.
- Robolectric runs offline against an `android-all` jar fetched by Gradle (see `app/build.gradle.kts`).

## Decisions and trade-offs

| Decision | Why |
|---|---|
| Sideloaded, not Play Store | Play restricts `READ_SMS` to default SMS apps. A personal tool doesn't need it |
| Rule-based parser, not ML | Deterministic, testable, offline; banks use a handful of templates |
| No chart library | Smaller APK, full control of accessibility and theming, no transitive network code |
| Long minor units | No floating-point rounding errors in money |
| Accessibility service for hard limits | The only way to react when a chosen app opens. Configured to see package names only |
| Single `Ledger` writer | Keeps duplicates, balances, limits and notifications consistent |
