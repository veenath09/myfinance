# MyFinance

A private, offline Android budget app built for Sri Lanka. It reads your bank SMS to log every
debit and credit, lets you confirm them, and helps you stick to daily, time-based and hard
spending limits. Everything stays on your phone: the app has **no internet permission at all**.

![MyFinance screens](docs/screenshots/overview.png)

> **Status:** phase 1, personal build (v0.5). Sideloaded, not on Google Play. The AI coach is
> planned for phase 2. Screenshots use made-up sample data.

## Vision

**Your finances, kept up to date by themselves.** Every bank SMS, and soon every payment notification,
becomes a transaction automatically, so you never have to type in what you spent. On top of that
complete picture, MyFinance holds you to the limits you set, including **hard limits** that actually
stop you, and shows exactly where your money goes. All of it private and on your phone.

| Goal | Today | Next |
|---|---|---|
| Capture everything automatically | Bank SMS (live + 90-day history), duplicates and transfers handled | Payment-app and banking-app **notifications** (see Roadmap) |
| Little or no manual work | Remembered merchants auto-confirm; one-tap Confirm from the notification | Optional auto-confirm for trusted banks |
| Limits that hold | Soft / firm / hard limits, time windows, app pausing, 24 h cooling-off | Limits report and streaks |
| Know your personal finances | Budget, income, accounts, savings, plans, analytics, places and groups | Spending habits, period comparisons, CSV export |

---

## Contents

- [Vision](#vision)
- [Features](#features)
- [Privacy and security](#privacy-and-security)
- [Install on your phone](#install-on-your-phone)
- [First-time setup](#first-time-setup)
- [Supported banks and SMS](#supported-banks-and-sms)
- [Build from source](#build-from-source)
- [Tests](#tests)
- [Releases](#releases)
- [Project layout](#project-layout)
- [Documentation](#documentation)
- [Roadmap](#roadmap)
- [Known gaps](#known-gaps)
- [License](#license)

---

## Features

**Automatic tracking from SMS**
- Imports the last 90 days of bank SMS on first run, then catches each new one as it arrives.
- New transactions show a notification with **Confirm** and **Not mine**. Unclear messages go to **Review**.
- Skips OTPs, payment-due reminders, declined and pending transactions.
- Spots duplicates (same reference, or same amount and account within 2 minutes) and transfers between your own accounts.
- Learns where you shop: file a merchant under a category once and it remembers.
- **Re-scan last 90 days** in Settings, safe to run any time (nothing is added twice).

**Home**
- **Safe to spend today**: what's left of your budget after bills and plans, spread over the remaining days, capped by your daily limit.
- Limits at a glance, transactions to confirm, top places this month, recent activity.
- LKR or USD display (USD at a rate you set). Black dark theme and white light theme.

**Limits**
- Daily, weekly or monthly caps on total spending, a category, or specific merchants.
- Time windows (for example "no food delivery 11 PM – 5 AM") and count caps ("8 delivery orders a month").
- Three strengths:
  - **Soft**: notifications at 50 / 80 / 100%.
  - **Firm**: you must type a reason to confirm a transaction that breaks it.
  - **Hard**: loosening or deleting waits a 24-hour cooling-off. Breaking it pauses the apps you choose (for example delivery apps) with a lock screen: countdown, a required reason, a 30-minute override, and an optional text to an accountability partner.

**Budget, income, accounts, savings and plans**
- Monthly budget per category (fixed, flexible, savings), copied forward each month. Income sources are matched to incoming SMS.
- **Finance months:** start your month on payday (Settings → Finance month, day 1–28). With the 25th, "December" runs 25 Nov – 24 Dec, and budgets, safe-to-spend, monthly limits, plans and analytics follow it.
- **Move an income** to the month before or after (Budget → Received → Move, or Counts toward when editing). Only incomes you move change.
- Accounts: banks, cards (limit, due day, usage), cash wallets and USD accounts, with net worth.
- Savings goals with "on track / behind" and how much per month to finish on time.
- Plans: upcoming bills and big purchases, with reminders. Money set aside for them is held back from safe-to-spend.

**Analytics**
- **Today you spent**, yesterday, your usual day, and what's left of your daily limit.
- The month's **income, expenses and what's left over**, savings rate, average per day, and the change from last month.
- Graphs: *Are you on pace?* (running total vs last month and budget), *Day by day* (bars with your daily limit), and *Income and expenses by month* (last 12 months).
- Tables of every day and every month, and categories ranked with ▲/▼ against last month.

**Where your money goes**
- Spending per place (PickMe, Uber, Keells…), with count and share.
- **Groups** you define, for example *Ride apps* = PickMe + Uber, with presets for ride apps, food delivery, supermarkets, fuel, online shopping and subscriptions.

| Home (light) | Analytics | Where your money goes | Limits |
|---|---|---|---|
| ![](docs/screenshots/home-light.png) | ![](docs/screenshots/analytics-full.png) | ![](docs/screenshots/spending.png) | ![](docs/screenshots/limits.png) |

---

## Privacy and security

MyFinance holds sensitive data (every bank transaction you make), so it is locked down by design:

| Protection | What it means |
|---|---|
| **No internet permission** | Blocked in the manifest, even if a library asks. No data can leave the phone and nothing can reach the app over the network. No analytics, no ads, no accounts. |
| **App lock** | Fingerprint, face or phone PIN on every launch and after 60 seconds in the background. It won't open on a phone with no screen lock. |
| **Encrypted database** | SQLCipher (AES-256). The key is random, wrapped by a non-exportable Android Keystore key. |
| **Screen protection** | No screenshots, screen recording, casting or remote screen-sharing (AnyDesk, TeamViewer); blank in Recents; taps ignored under overlays; on Android 14+, non-accessibility apps can't read the screen. |
| **Lock-screen privacy** | Notifications hide amounts on the lock screen. Confirm / Not mine need the phone unlocked (Android 12+). |
| **No backups** | Cloud backup and device-to-device transfer are disabled. |
| **Minimal surface** | Release builds are signed and not debuggable. Other apps can only reach the launcher screen (locked, known routes only) and system-only hooks. |
| **SMS text kept briefly** | Raw SMS text is cleared from the database after 30 days; only the parsed transaction stays. |

Permissions and why:

| Permission | Why |
|---|---|
| `READ_SMS`, `RECEIVE_SMS` | Read bank transaction messages. Only allow-listed bank senders are parsed; personal numbers are ignored. |
| `POST_NOTIFICATIONS` | Confirm transactions, limit alerts, bill reminders. |
| `RECEIVE_BOOT_COMPLETED` | Restart the background catch-up job after a reboot. |
| `QUERY_ALL_PACKAGES` | Let you pick which apps a hard limit pauses. |
| `USE_BIOMETRIC` | App lock. |
| Accessibility service (optional) | Hard limits: it only sees **which app** opens, never what's on screen (`canRetrieveWindowContent=false`). |

---

## Install on your phone

MyFinance isn't on Google Play (Play doesn't allow this kind of SMS access for budgeting apps), so you install the APK yourself.
Download the latest `myfinance-vX.Y.Z.apk` from this repo's **Releases** page. Optionally verify it (see [docs/RELEASING.md](docs/RELEASING.md#checking-a-release)).

1. **Uninstall any earlier build signed with a different key** (Android refuses updates across keys).
2. **Play Protect may block it** because it reads SMS. The most reliable route is USB:
   - On the phone: Settings → About phone → tap **Build number** 7 times, then Developer options → **USB debugging** on (and **Verify apps over USB** off if shown).
   - On a computer: install Google's *SDK Platform-Tools*, plug in the phone, accept the prompt, then run `adb install myfinance.apk`.
   - Or: Play Store → profile → **Play Protect** → ⚙ → turn off *Scan apps* while installing, then turn it back on.
3. **Android 13+ "Restricted setting"**: if SMS or Accessibility is greyed out, open Settings → Apps → MyFinance → ⋮ → **Allow restricted settings**, then turn them on.

## First-time setup

1. Unlock with your fingerprint, face or PIN.
2. Choose LKR or USD and the USD rate. Allow SMS, and it imports the last 90 days.
3. **My accounts**: add each bank account and card with its **last 4 digits**. That's how SMS are matched to accounts. Enter the current balance; older imported transactions won't change it.
4. **Budget**: add income, then give categories their monthly amounts.
5. **More → Limits**: set a daily limit. For hard limits that pause apps, turn on Settings → Accessibility → **MyFinance hard limits**.
6. Check **More → Review** for anything the parser couldn't read.

---

## Supported banks and SMS

Senders are matched against an allow-list (case and punctuation ignored, so `SAMPATHTXN` matches
`SAMPATH`): Commercial Bank, Sampath, HNB, BOC, People's, NSB, NDB, Seylan, DFCC, Pan Asia,
Amana, Cargills, NTB/Nations, Union, HSBC, Standard Chartered, FriMi, Genie, LOLC, CDB.

| Bank | Status |
|---|---|
| **Sampath** (`SAMPATHTXN`) | Verified against real message layouts: eCom debits, remittance credits, the "Do not share OTP" footer. |
| Others | Parsed with general rules modelled on common Sri Lankan formats. Not yet verified with real samples. |

Unparsed messages from bank senders land in **Review**, where you can turn them into transactions.
To add or fix a bank, see [COLLABORATION.md → Adding a bank format](COLLABORATION.md#adding-a-bank-format).
**Never commit real SMS.** Anonymise them first.

---

## Build from source

**Requirements:** JDK 17, Android SDK 35 (build-tools 35). Gradle comes with the wrapper.

```bash
git clone <this repo>
cd myfinance
echo "sdk.dir=/path/to/Android/sdk" > local.properties   # or set ANDROID_HOME
./gradlew assembleDebug        # debug APK: app/build/outputs/apk/debug/
```

**Release build** (signed, what you install day to day):

1. Create a key once and keep it safe and private. Updates must use the same key, or users have to uninstall and lose their data.
   ```bash
   mkdir -p signing
   keytool -genkeypair -keystore signing/release.jks -storetype PKCS12 -alias myfinance \
     -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=MyFinance"
   cp keystore.properties.example signing/keystore.properties   # then fill in the passwords
   ```
2. `./gradlew assembleRelease`, giving `app/build/outputs/apk/release/app-release.apk`.

`signing/` is git-ignored. Without it, the release build is produced unsigned.

| | |
|---|---|
| Language / UI | Kotlin 2.1, Jetpack Compose (Material 3, BOM 2025.05) |
| Storage | Room 2.7 + SQLCipher, DataStore |
| Background | WorkManager |
| Security | AndroidX Biometric, Android Keystore |
| SDK | min 26 (Android 8), target/compile 35 |
| Build | AGP 8.10, KSP, Gradle 8.14 |

## Tests

```bash
./gradlew testDebugUnitTest
```

78 JVM tests, no device needed:

| Suite | Covers |
|---|---|
| `SmsParserTest` | Bank formats, OTP/footer handling, merchants, amounts, accounts |
| `DomainTest` | Money formatting, limits engine (windows, rollover, strengths), budget maths, finance months, matching |
| `LedgerTest` (Robolectric) | Full ingest flow: pending/confirmed, duplicates, transfers, limits, balances, re-scan, moving income between months |
| `InsightsTest` / `MigrationTest` | Place and group totals; database upgrades v1 → v2 → v3 keep data |
| `ScreenshotTest` (Robolectric) | Renders every main screen with sample data to `app/build/screenshots/` |

Not yet covered: running on a real device or emulator (no instrumented tests yet).

## Releases

Releases go **feature branch → `main` → `live`**. Changes reach `main` by pull request (CI must pass).
`live` is the release branch and only accepts pull requests from `main`. Merging a version bump into
`live` builds, signs and publishes the APK to GitHub Releases after the maintainer approves. Nothing
else can publish a release. Full steps and the one-time GitHub setup:
[docs/RELEASING.md](docs/RELEASING.md). What changed in each version: [CHANGELOG.md](CHANGELOG.md).

---

## Project layout

```
app/src/main/java/lk/myfinance/
  domain/     Pure Kotlin rules: SMS parser, money, limits engine, budget maths, matching
  data/       Room entities + DAOs, Ledger (the core), settings, analytics and insights maths
  sms/        SMS receiver and history importer
  notify/     Notifications and their action buttons
  block/      Hard-limit app blocker (accessibility service + lock screen)
  security/   Database key, secure window
  work/       Periodic background job, boot receiver
  ui/         Compose screens, theme, charts
app/src/test/ Unit, integration and screenshot tests
app/schemas/  Exported Room schemas (needed for migrations)
docs/         Design spec, releasing guide, screenshots
scripts/      release.sh: build and verify a signed APK locally (never publishes)
.github/      CI (tests, main→live guard) and Release (publishes from live)
```

## Documentation

| File | For |
|---|---|
| [ARCHITECTURE.md](ARCHITECTURE.md) | How it works inside: layers, data flow, money rules, security model |
| [COLLABORATION.md](COLLABORATION.md) | How to contribute: workflow, privacy rules, adding banks, releases |
| [AGENTS.md](AGENTS.md) | Instructions for AI coding agents working on this repo |
| [CLAUDE.md](CLAUDE.md) | Claude Code entry point (imports AGENTS.md) |
| [docs/RELEASING.md](docs/RELEASING.md) | How releases go main → live, and the GitHub setup that enforces it |
| [CHANGELOG.md](CHANGELOG.md) | What changed in each version |
| [docs/design-spec.md](docs/design-spec.md) | The original product and design spec |

## Roadmap

- **Notification capture (next):** read payment notifications from banking and wallet apps (bank apps, FriMi, Genie, card apps), so transactions that never send an SMS are captured too; deduplicated against SMS.
- **Phase 1b:** spending habits (day × time), compare any two periods, limits report (streaks, overrides), CSV export.
- **Phase 2:** an AI coach that explains your spending and helps set limits, designed to keep data on-device or share only what you approve.
- More verified bank formats (send anonymised samples).

## Known gaps

- Only Sampath formats are verified with real messages.
- Not yet run in an automated device or emulator test.
- Settings (theme, currency, partner phone) are in app-private storage but not encrypted (no money data is stored there).
- No license chosen yet (see below).

## License

No license has been chosen yet, so all rights are reserved by the author until one is added.
If you want to reuse this code, open an issue to ask.
