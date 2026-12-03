# Collaborating on MyFinance

Thanks for helping. This guide covers how we work, the privacy rules (please read those even if you skip the rest),
and how releases happen. For how the code fits together, see [ARCHITECTURE.md](ARCHITECTURE.md). AI agents also follow
[AGENTS.md](AGENTS.md).

## Ground rules

1. **Privacy first.** This app reads people's bank messages. Nothing in this repo may identify a real person or account.
2. **Offline stays offline.** No network permission, analytics, crash reporting or ad SDKs. Propose network features in an issue first.
3. **Small, tested changes.** One topic per pull request, with tests.
4. **Be kind and specific** in reviews and issues.

## Privacy rules for SMS samples

Real bank SMS are the most useful thing you can contribute and the most dangerous thing to get wrong.

**Before sharing or committing any message, change:**

| Replace | With |
|---|---|
| Account / card digits (`**6789`, `XX6789`) | `**1234` (or `4321`, `5678`) |
| Reference, remittance, terminal IDs | Same shape, fake digits: `10000001`, `IR00USD000000` |
| Amounts and balances | Different but realistic values |
| People's names | `NAME` |
| Your phone number / email | Remove |
| Unusual merchants that could identify you | A generic shop name of similar length (`FASHIONHUB`) |

**Keep exactly as-is:** sender ID (`SAMPATHTXN`), wording, line breaks, punctuation, date/time *format*, currency codes,
public bank hotline numbers, and footers like "Do not share OTP". Those are what the parser needs.

Never attach screenshots of your real SMS app, real exports, or database files. `private/`, `*.db` and `*.csv` are
git-ignored for local experiments; keep it that way.

If you spot personal data in the repo or a PR, don't quote it in a comment. Tell the maintainer privately so it
can be removed from history.

## Adding a bank format

1. Open an issue "Support <Bank> SMS" with 3–6 **anonymised** samples: one per kind (card purchase, online payment,
   transfer out, money in, ATM, card repayment).
2. Add them as failing tests in `app/src/test/java/lk/myfinance/SmsParserTest.kt`.
3. Change `domain/SmsParser.kt` minimally until they pass. Run **all** tests; other banks must not regress.
4. Update the "Supported banks" table in the README.

## Workflow

- **Branches:** `main` is always releasable. Work on `feat/<topic>`, `fix/<topic>` or `docs/<topic>`.
- **Commits:** imperative, explaining the why, e.g. `Ignore bank OTP footers before OTP detection`. Keep personal data out of messages too.
- **Pull requests** should say what changed and why, how it was tested (test names, screenshots for UI in dark and light),
  and anything not verified (for example "not run on a device").

**PR checklist**

- [ ] `./gradlew testDebugUnitTest` passes
- [ ] New behaviour has tests; parser changes have one test per message shape
- [ ] UI changes include dark and light screenshots from `ScreenshotTest`
- [ ] Database changes include a migration, the new schema JSON, and a `MigrationTest` case
- [ ] No personal data in code, tests, screenshots or commit messages
- [ ] README / ARCHITECTURE updated if behaviour changed
- [ ] No new permissions, or they're justified in the PR and the README permissions table

## Code style

- Kotlin official style. Money is `Long` minor units. `domain/` has no Android imports. Only `Ledger` writes data.
- Compose: reuse the components in `ui/Theme.kt` and `ui/Common.kt`; colours from the theme, never hard-coded.
- Text the user sees: plain, short, sentence case. Write "LKR 1,350", not "Rs.1350.00".
- Charts follow the rules in ARCHITECTURE.md → UI (one axis, no pies, legend and table, accessible summary).

## Reviews

- At least one approving review before merging to `main`.
- Reviewers check privacy first, then correctness (money maths, duplicates, balances), then UX.
- Prefer suggestions with a reason over bare "change this".

## Releases and signing

- Only the **maintainer** holds the release key. It never goes into the repo, CI, issues or chat.
- Contributors build debug APKs for testing. A debug build can't update a release install (different key), so use a separate phone or uninstall first. Uninstalling deletes local data.
- To release: bump `versionCode` and `versionName` in `app/build.gradle.kts`, run the tests, `./gradlew assembleRelease`, check with `apksigner verify`, and tag `vX.Y.Z`.
- Versioning: `0.MINOR.PATCH` until 1.0. MINOR for features, PATCH for fixes. A database version bump is always at least MINOR.

## Issues

- **Bug:** what you did, what you expected, what happened, Android version and phone model, app version (Android Settings → Apps → MyFinance). Anonymise any SMS.
- **Feature:** the problem you want solved before the solution, and whether it needs any new permission.

## Licence

No licence has been chosen yet, so all rights are reserved by the maintainer. Contributions are welcome, but until a
licence is added, please ask before reusing the code elsewhere.
