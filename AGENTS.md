# AGENTS.md

Instructions for AI coding agents (Claude Code, Codex, Copilot, Cursor and others) working on MyFinance.
Humans: see [COLLABORATION.md](COLLABORATION.md). Both should read [ARCHITECTURE.md](ARCHITECTURE.md).

## What this is

An offline, privacy-first Android budget app (Kotlin, Jetpack Compose) for Sri Lanka. It parses bank SMS
into transactions, enforces spending limits (including hard limits that pause apps), and shows
budgets, analytics and savings. LKR is the home currency; USD is optional.

## Commands

```bash
./gradlew testDebugUnitTest          # all tests (JVM + Robolectric), about 1–2 minutes
./gradlew testDebugUnitTest --tests 'lk.myfinance.SmsParserTest'   # one suite
./gradlew assembleDebug              # debug APK
./gradlew assembleRelease            # signed APK; needs signing/keystore.properties (not in git)
```

Screenshots from `ScreenshotTest` land in `app/build/screenshots/*.png`. **Open and look at them**
after any UI change. Passing tests don't catch invisible text, overflow or clipped labels.

## Map

| Change | Where |
|---|---|
| How an SMS is read | `domain/SmsParser.kt` + `SmsParserTest` |
| What happens to a parsed SMS (duplicates, transfers, balances, limits) | `data/Ledger.kt` (`addParsed`, `applyBalance`, `checkLimits`) + `LedgerTest` |
| Limit maths | `domain/LimitsEngine.kt` + `DomainTest` |
| Budget / safe-to-spend / goals | `domain/BudgetMath.kt`, `ui/Snapshot.kt` |
| Finance months (month start day, moved incomes) | `domain/FinanceMonth.kt`, `Ledger.financeMonthOf` / `txnsInMonth` / `setFinanceMonth` + `FinanceMonthTest`, `LedgerTest` |
| Analytics and place/group totals | `data/Analytics.kt`, `data/Insights.kt` + `InsightsTest` |
| Database tables | `data/Entities.kt`, `data/Database.kt` (+ migration + `MigrationTest`) |
| Screens | `ui/*Screen*.kt`; shared pieces in `ui/Common.kt`, `ui/Theme.kt`, `ui/Charts.kt` |
| Navigation and app lock | `MainActivity.kt` |
| Security | `security/Security.kt`, `AndroidManifest.xml` |

## Hard rules

1. **No network.** Never add `INTERNET` or a library that needs it. The manifest strips `INTERNET` and `ACCESS_NETWORK_STATE`; don't remove those lines. A feature that needs the network is a design question for the maintainer.
2. **No personal data, ever.** Never commit real SMS text, account numbers, names, phone numbers, reference IDs or real balances, in code, tests, fixtures, screenshots or commit messages. Test SMS must be anonymised (see COLLABORATION.md → Privacy rules). If a user pastes real messages to you, anonymise them before writing them anywhere.
3. **Money is `Long` minor units** (cents). Never `Double`/`Float` for stored or summed amounts. Convert with `Ledger.toLkr`, format with `Ledger.fmt` / `Money.format`.
4. **Only `Ledger` writes data.** UI and receivers call `Ledger` methods; they don't call DAO write methods.
5. **`domain/` stays pure Kotlin.** No `android.*` imports there.
6. **Database changes need a migration.** Bump `version`, add `Migration(n, n+1)` in `Database.kt`, register it in `AppDatabase.build`, commit the new `app/schemas/.../N.json`, and extend `MigrationTest`. Never use destructive migration.
7. **Keep security in place:** `secureWindow()`, the biometric gate, SQLCipher, the route allow-list, private notifications, `allowBackup=false`. Don't weaken them to make something easier.
8. **Don't touch signing.** Never generate, move, print or commit keys or `keystore.properties`.
9. **Live SMS are PENDING.** Only history imports and remembered merchants auto-confirm. Don't make the app silently confirm new spending.
10. **Releases only go feature branch → `main` → `live`.** Open PRs into `main`. Never push to `live`, open PRs into `live` (except a `main` → `live` release PR when asked), create or push `v*` tags, publish GitHub Releases, or add another publishing path. Don't edit `.github/workflows/release.yml` or `docs/RELEASING.md` unless asked. Don't bump `versionCode`/`versionName` unless asked to prepare a release.

## Conventions

- Kotlin official style, 4-space indent, ~140-char lines. Small focused functions; comments explain *why*.
- Compose: screens read `StateFlow`s with `collectAsStateWithLifecycle`; reuse `KCard`, `Amount`, `PrimaryButton`/`SecondaryButton`, `ScreenList`, `ChoiceChips`, `Bar`, `Dot`, `TxnRow`.
- Colours come from `MaterialTheme.colorScheme` and `MaterialTheme.ext`. No hard-coded colours in screens. Text never uses a chart-series colour.
- Charts: one y-axis, no pies/donuts (use ranked bars), legend for 2+ series, `contentDescription` summary, a table alongside.
- User-facing text: short, plain English, sentence case, amounts as `LKR 1,350`. Avoid jargon ("transaction" is fine; "ledger entity" isn't).
- Merchant names are stored upper-case; display with `Insights.pretty`.
- Tests: add or extend a test for every behaviour change. Parser changes need a test per new message shape, including an "ignored" case if relevant.

## Adding a bank SMS format

1. Get real samples **anonymised** (digits → `1234`, IDs → `10000001`, balances and amounts changed, names → `NAME`; keep wording, layout and punctuation).
2. Add them to `SmsParserTest` first and watch them fail.
3. Make the smallest parser change that passes. Prefer extending existing patterns (`boilerplate`, `channelPrefix`, `trailingId`, debit/credit words) over bank-specific branches.
4. Add the sender to `DEFAULT_SENDERS` if needed.
5. If it affects balances or transfers, add a `LedgerTest` case.
6. Run the whole suite. Parser changes can break other banks.

## Before you say you're done

- [ ] `./gradlew testDebugUnitTest` passes (report the real counts; don't round up).
- [ ] UI changes: screenshots regenerated and actually looked at, dark **and** light.
- [ ] No personal data added (`git diff` reviewed).
- [ ] Docs updated if behaviour changed (README features, ARCHITECTURE flows).
- [ ] User-facing change? Add a line under `## [Unreleased]` in `CHANGELOG.md`.
- [ ] Say plainly what wasn't verified (for example "not run on a device").
