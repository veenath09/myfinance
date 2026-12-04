# Changelog

All notable changes to MyFinance. Format: [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
Versions: `0.MINOR.PATCH` until 1.0 (see [RELEASING.md](docs/RELEASING.md)).

The release workflow copies the section for a version into its GitHub Release notes, so write
entries for people using the app, not for developers.

## [Unreleased]

## [0.6.0] - 2026-12-04

### Added
- **Finance months**: Settings → Finance month lets your month start on any day from 1 to 28, e.g. payday. With the 25th, "December" is 25 Nov – 24 Dec. Budgets, safe-to-spend, monthly limits, plans, Spending and Analytics all follow it. The default (day 1) changes nothing.
- **Move an income to another month**: Budget lists each payment received, with *Move*. Editing money in also has *Counts toward* (month before, its own month, month after). Only incomes you move change; moved ones say "moved from Nov".
- **SMS check** in Settings: shows whether SMS and notification permissions are on, when the last bank SMS was seen as it arrived and what happened to it (added, skipped, couldn't read). Also has a *Check for missed messages* button. The message text isn't stored.
- Release process: releases go feature branch → `main` → `live`. CI tests every pull request, and `live` only accepts `main`. Merging a version bump into `live` publishes a signed APK with a checksum to GitHub Releases after the maintainer approves.

### Changed
- Database version 3 (an income can count toward another month). Upgrades keep all existing data.

### Fixed
- Messages the app missed while closed are now picked up when you open and unlock it. Before, the check ran before the fingerprint prompt and was skipped.


## [0.5.0] - 2026-12-03

### Added
- **Analytics** tab: today you spent (with yesterday, your usual day, and what's left of the daily limit); the month's income, expenses and what's left over; *Are you on pace?*, *Day by day* and *Income and expenses by month* graphs; tables of every day and every month; categories compared with last month.

### Changed
- Bottom bar is now Home · Budget · Analytics · Accounts · More. Plans moved into Budget (and More).

## [0.4.0] - 2026-12-03

### Added
- **Where your money goes**: spending per place, per group of places (e.g. Ride apps = PickMe + Uber, with presets) and per category.
- "Where it went" card on Home. Merchant names shown in normal case ("Pickme Food").

### Changed
- Database version 2 (adds merchant groups). Upgrades keep all existing data.

## [0.3.0] - 2026-12-03

### Fixed
- Sampath SMS were skipped because their "Do not share OTP" footer looked like an OTP message. Bank footers are now removed before checking.
- Merchant names no longer include terminal IDs or the "eCom" prefix.
- Re-scanning history no longer changes a balance you've already entered.

## [0.2.0] - 2026-12-03

### Added
- Fingerprint / face / PIN app lock, encrypted database (SQLCipher + Keystore), screen-capture and remote-viewing protection, private lock-screen notifications.

### Changed
- Renamed to MyFinance. Release builds are signed and not debuggable; the internet permission is blocked outright.

## [0.1.0] - 2026-12-03

### Added
- First build: SMS import and confirmation, budgets, income, accounts, savings goals, plans, soft/firm/hard limits with app pausing, LKR/USD, dark and light themes.

[Unreleased]: ../../compare/v0.6.0...HEAD
[0.6.0]: ../../releases/tag/v0.6.0
[0.5.0]: ../../releases/tag/v0.5.0
[0.4.0]: ../../releases/tag/v0.4.0
[0.3.0]: ../../releases/tag/v0.3.0
[0.2.0]: ../../releases/tag/v0.2.0
[0.1.0]: ../../releases/tag/v0.1.0
