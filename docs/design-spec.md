# Budget Tracker App: Design Spec (Android)

**App name:** MyFinance
**Platform:** Android (native, Kotlin + Jetpack Compose)
**Status:** Draft v1
**Date:** 2026-12-03

---

## 1. Goals

1. Capture every debit and credit automatically by reading bank, card and wallet SMS messages.
6. Show money in **LKR by default, with a USD option** (switch on Home; amounts converted at a rate I set). Transactions keep their original currency.
2. Let me confirm, edit or reject each detected transaction, so the data stays accurate.
3. Track spending per day and over other periods (week, month, custom).
4. Set **daily limits**, **time-based expense limits** (per category, per period, per time of day) and **hard limits** I can't easily get around.
5. Include an **AI agent** that coaches me, answers questions about my money, and helps me set and stick to limits.

### Non-goals (v1)
- Moving money or paying anyone. The app only reads and records.
- Logging into bank accounts or using account-aggregator APIs (could come in v2).
- Multiple users or shared family budgets.
- An iOS version.

---

## 2. Key constraint: SMS access on Android

| Approach | How it works | Pros | Cons |
|---|---|---|---|
| **A. `READ_SMS` + `RECEIVE_SMS`** (recommended for personal use) | Reads the SMS inbox for history and gets new messages through a `BroadcastReceiver` | Complete history, real-time, works offline | **Google Play only allows these permissions for default SMS apps or approved exceptions.** Fine if you sideload the APK for yourself; hard to publish. |
| B. `NotificationListenerService` | Reads incoming SMS and bank-app notifications | Allowed on Play Store, also catches bank-app and wallet alerts (e.g. FriMi, Genie) | No history, misses anything sent while the service was off, notification text can be shortened |
| C. SMS User Consent API | Reads one message at a time after the user approves | Allowed on Play | Built for OTPs, so it doesn't work for ongoing tracking |

**Decision:** Build A for the personal sideloaded build, with B as an optional extra source. Put SMS ingestion behind a `TransactionSource` interface so a Play Store build can use only B.

---

## 3. Features

### 3.1 Transaction capture (SMS parser)
- **First run:** scan the inbox (choose how far back: 30, 90 or 365 days) and import past transactions.
- **Live:** an `SMS_RECEIVED` receiver parses each new message within a second or so.
- **Sender filter:** only bank and payment sender IDs (for example Commercial Bank, Sampath, HNB, BOC, People's Bank; real sender IDs to be collected from your inbox). Keep an editable allow/deny list.
- **Fields extracted:**
  - `type`: DEBIT / CREDIT / REFUND / ATM / BILL / EMI / UNKNOWN
  - `amount`, `currency`
  - `account_hint` (for example "A/c XX1234" or "Card XX5678")
  - `merchant` / payee (for example `PICKME FOOD`)
  - `reference` (bank ref / txn id), used to remove duplicates
  - `available_balance` (if present)
  - `timestamp` (from the SMS, or the message time as a fallback)
- **Parsing pipeline:**
  1. **Rule engine:** a regex template for each bank, kept in a versioned JSON rules file. Fast, offline and predictable.
  2. **On-device fallback:** a general-purpose regex for amount, debit/credit keyword and payee.
  3. **Optional LLM fallback:** only for messages that fail parsing and only with opt-in. The message is masked first: account numbers, names and balances are removed.
- **Ignore list:** OTPs, promotions, "payment due" reminders, failed or declined transactions, and pre-authorisation holds (configurable).
- **Duplicate removal:** the same reference number, or the same amount, account and time within 2 minutes. This catches cases where both the bank SMS and the card or wallet SMS arrive.
- **Self-transfers:** if a debit and a credit for the same amount and reference arrive within 10 minutes between my own accounts, mark them as a TRANSFER and leave them out of spending.

### 3.2 Confirmation inbox
- Every parsed transaction starts as **PENDING**.
- A notification appears right after each transaction: "LKR 1,350 debited at PickMe Food. Food? ✓ / ✎ / ✗"
  - ✓ Confirm, using the suggested category
  - ✎ Edit amount, category, note, or split
  - ✗ Not a transaction / ignore
- The in-app **Review queue** lets me confirm many at once (swipe right to confirm, left to reject).
- **Auto-confirm rules:** "Always confirm Netflix as Subscriptions". These are learned from my past confirmations and can be turned off.
- Limits count pending transactions **provisionally** so they react right away, and recalculate once I confirm.
- Cash and manual entries: a quick-add button, plus "I withdrew LKR 2000 cash" that creates a cash wallet I can draw from.

### 3.3 Categories and tagging
- Default categories: Food & Dining, Groceries, Transport, Shopping, Bills & Utilities, Rent, Subscriptions, Health, Entertainment, Travel, Education, EMI/Loans, Investments, Transfers, Income, Other.
- **Merchant → category memory:** a correction teaches the app.
- Tags (for example `#trip-goa`) and notes.
- **Needs vs wants** flag on each category, used by the agent and by limits.

### 3.4 Limits engine
Three strength levels:

| Level | What happens when I go over |
|---|---|
| **Soft** | Notification at 50/80/100% (thresholds configurable) |
| **Firm** | Full-screen warning, the dashboard turns red, and I have to type a reason to log the expense |
| **Hard** | The "lock" protocol in §3.5 |

Limit types:
- **Daily limit:** total spending per day. Optional **rollover**: money left unspent carries into the next day, up to a cap.
- **Period limit:** weekly, monthly or custom date range.
- **Category limit:** for example Food ≤ LKR 6,000/month, Shopping ≤ LKR 3,000/week.
- **Time-window limit:** for example "No food delivery after 11 PM", or "Weekend entertainment ≤ LKR 2,000".
- **Merchant limit:** for example "PickMe Food + Uber Eats ≤ 8 orders/month" (counts orders, not just amounts).
- **Single-transaction cap:** for example "Alert on any spend over LKR 5,000".
- **Savings floor:** "Keep at least LKR X in account XX1234". This uses the balance reported in the SMS.

**Safe-to-spend today** = (monthly budget − fixed bills still to come − savings goal − spent this month) ÷ days left. This number is the main figure on the home screen.

### 3.5 Hard limits (commitment mode)
The app **cannot block a bank or card payment**. Android doesn't allow that and the app holds no payment access. Hard limits work by **adding friction and making me commit in advance**:

1. **Pre-commitment:** a hard limit can't be loosened during its period. Any change takes effect **next period**, or after a **24-hour cooling-off delay**.
2. **App blocker (optional):** once a hard limit is breached, the app uses the Accessibility service or Usage Access to put a blocking screen over chosen apps (PickMe Food, Uber Eats, Daraz, Kapruka…) for the rest of the period. Getting past it needs:
   - a cooling-off countdown (for example 10 minutes), **and**
   - a typed justification, **and**
   - optionally, approval from an **accountability partner** (SMS/WhatsApp link to a friend).
3. **Breach log:** every override is recorded, and the agent reviews them with me.
4. **Streaks and stakes (optional):** days kept under the limit build a streak. Optionally I can pledge an amount to savings or charity when I break a hard limit. The app only reminds me; it never moves money.

> Note: Accessibility-based blocking also faces Play Store restrictions. Fine for a sideloaded personal build.

### 3.6 Dashboard and reports
- **Home:** safe-to-spend today, a ring showing today's spending against the daily limit, the pending-review count, and the last 5 transactions.
- **Calendar heat-map:** each day's colour shows spending against its limit.
- **Trends:** daily and weekly bars, category donut, month-over-month comparison, top merchants.
- **Cash flow:** income versus expenses, plus a forecast of the month-end balance.
- **Subscriptions:** recurring debits detected automatically, with the next due date.
- Export to CSV or PDF.

### 3.7 AI finance agent
A chat screen plus proactive nudges.

**What it can do (through tools/functions):**
| Tool | Purpose |
|---|---|
| `get_transactions(filters)` | Look up confirmed or pending transactions |
| `get_summary(period, group_by)` | Totals by category, merchant or day |
| `get_limits()` / `propose_limit(...)` | Read limits and **suggest** new ones |
| `get_budget_status()` | Safe-to-spend, how close each limit is |
| `categorize(txn_id, category)` | Suggest a category; I confirm it |
| `create_reminder(...)` | Bill or goal reminders |
| `get_breach_log()` | Review my overrides |

**Rules for the agent:**
- **It can't change hard limits on its own.** Any limit change is shown as a proposal card that I must approve, and hard-limit changes still follow the cooling-off rule.
- It can never initiate payments; it has no tools for that.
- It answers from my data using tool calls and doesn't guess numbers.

**Behaviours:**
- *Onboarding:* "Tell me your income, rent and goals." It then suggests a starting budget and daily limit based on my last 90 days.
- *Daily check-in (evening):* "You spent LKR 820 today (limit LKR 1,000). 3 transactions need review."
- *Pre-spend check:* "Can I afford a LKR 4,000 jacket?" It checks the weekly and monthly limits and the effect on savings goals.
- *Weekly review:* biggest leaks, unusual spends, subscription audit, and suggested limit changes.
- *When I breach a limit:* a supportive tone, no shaming. It asks what triggered the spend and offers to adjust or recommit.

**Implementation:**
- LLM: the Claude API with tool use, using `claude-sonnet-5-5` for chat and `claude-haiku-5-5` for cheap jobs like categorisation and nudges.
- Calls go **through a small backend proxy** (Cloud Run or Cloudflare Worker), so the API key never ships inside the APK.
- **Privacy:** only structured, masked data is sent: amounts, categories, merchant names, dates. Raw SMS text, full account numbers and balances are never sent unless I opt in.
- An offline mode for the agent turns off chat; limits and alerts still work fully on the device.

---

### 3.8 Monthly budget and income
- **Zero-based monthly budget:** expected income minus the amount assigned to each category leaves **"Left to assign"**. The goal is to bring it to 0.
- **Income sources:** salary, freelance, rent received, and so on. Each source has an expected amount, an expected date and the account it arrives in. When a credit SMS matches a source, that source is marked "received".
- Categories can be **Fixed** (rent, loan) or **Flexible**. Savings is a category of its own ("pay yourself first").
- **Pace warning:** a category turns amber when the share of its budget spent is ahead of the share of the month that has passed.
- Unused budget can roll into next month's category or into savings (a setting).
- Limits (§3.4) can be created straight from a budget line.

### 3.9 My accounts
- I create accounts myself: **Bank, Credit card, Wallet, Cash** (plus Fixed deposit or Investment as balance-only accounts).
- Fields: bank, nickname, last 4 digits (used to match SMS to the account), currency (LKR/USD), opening balance, "Track from SMS" and "Include in budget".
- Balances update from the "Avl Bal" figure in SMS when the bank includes it, and are otherwise calculated from confirmed transactions.
- Credit cards show amount owed, credit limit used and due date. Paying the card is treated as a transfer, not spending.
- **Net worth** = assets − amounts owed, shown in LKR, with USD accounts converted.

### 3.10 Savings goals
- Each goal has a name, target, deadline and optional linked account. The app shows the monthly amount needed to reach it and an **On track** or **Behind** status.
- Auto-save rule: a reminder on payday to move LKR X (the app doesn't move money itself).
- Savings rate = money saved ÷ income for the month.
- The agent warns when the goals together need more per month than the savings budget allows.

### 3.11 Plans
- **Bills:** recurring payments, entered by me or detected automatically from SMS (electricity, internet, card due dates). Reminders 3 days before and on the due date.
- **Big purchases and events:** a one-off planned spend with a date and amount, plus money set aside toward it each month ("sinking fund").
- The **"Still to pay this month"** total feeds into safe-to-spend.
- The agent suggests plans from past spending patterns (for example Avurudu or Christmas).

---

## 4. Architecture

```
┌──────────────────────────── Android App ────────────────────────────┐
│                                                                      │
│  UI (Jetpack Compose)                                                │
│   Home · Review Queue · Transactions · Limits · Reports · Agent Chat │
│        │                                                             │
│  ViewModels (MVVM) ── Kotlin Flows                                   │
│        │                                                             │
│  Domain layer                                                        │
│   ├─ TransactionService   (confirm/edit/dedupe/transfer-match)       │
│   ├─ LimitsEngine         (evaluate on every txn + hourly)           │
│   ├─ CategorizationService(rules + merchant memory)                  │
│   └─ AgentService         (chat, tool router)                        │
│        │                                                             │
│  Data layer                                                          │
│   ├─ Room DB (SQLCipher-encrypted)                                   │
│   ├─ DataStore (settings)                                            │
│   └─ Parser rules JSON (versioned, updatable)                        │
│                                                                      │
│  Ingestion                                                           │
│   ├─ SmsInboxScanner (first-run import, WorkManager)                 │
│   ├─ SmsReceiver (BroadcastReceiver: SMS_RECEIVED)                   │
│   └─ NotificationListener (optional)                                 │
│                                                                      │
│  Enforcement                                                         │
│   ├─ NotificationManager (alerts, confirm actions)                   │
│   └─ AppBlockerService (AccessibilityService, opt-in)                │
└──────────────────────────────────────────────────────────────────────┘
                 │ HTTPS (masked, structured data only)
                 ▼
        Agent proxy (serverless) ──► Claude API
```

**Tech stack:** Kotlin, Jetpack Compose, Hilt, Room + SQLCipher, WorkManager, DataStore, Vico (charts), BiometricPrompt, Ktor client.
**Minimum SDK:** 26 (Android 8.0). **Target SDK:** latest.

---

## 5. Data model

```kotlin
RawMessage(id, sender, body, receivedAt, source /*SMS|NOTIFICATION*/, parseStatus)

Transaction(
  id, rawMessageId?, type /*DEBIT|CREDIT|TRANSFER|REFUND*/,
  amount, currency, accountId?, merchant?, vpa?, reference?,
  categoryId?, tags: List<String>, note?,
  occurredAt, status /*PENDING|CONFIRMED|REJECTED*/,
  source /*SMS|NOTIF|MANUAL|CASH*/, confidence: Float,
  isNeed: Boolean?
)

Account(id, bank, mask /*XX1234*/, type /*SAVINGS|CREDIT_CARD|WALLET|CASH*/, lastKnownBalance?, balanceAt?)

Category(id, name, icon, isNeed, parentId?)

MerchantRule(pattern, categoryId, autoConfirm: Boolean)

Limit(
  id, name, scope /*TOTAL|CATEGORY|MERCHANT|SINGLE_TXN|BALANCE_FLOOR*/,
  scopeRef?, amount?, countCap?, period /*DAY|WEEK|MONTH|CUSTOM*/,
  timeWindow? /*e.g., 23:00-05:00, weekends*/, rollover: Boolean,
  strength /*SOFT|FIRM|HARD*/, alertThresholds: List<Int>,
  activeFrom, pendingChange? /*applies after cooling-off*/
)

LimitEvent(id, limitId, txnId?, kind /*THRESHOLD|BREACH|OVERRIDE*/, reason?, at)

AgentMessage(id, role, content, toolCalls?, at)

Account += (nickname, last4, currency /*LKR|USD*/, includeInBudget, trackSms, creditLimit?, dueDay?)

IncomeSource(id, name, expectedAmount, expectedDay, accountId, recurring)

MonthlyBudget(month, currency, expectedIncome)
BudgetLine(month, categoryId, assigned, kind /*FIXED|FLEXIBLE|SAVINGS*/, rollover)

SavingsGoal(id, name, target, saved, deadline, accountId?, monthlyNeeded)

Plan(id, kind /*BILL|PURCHASE|EVENT*/, name, amount, dueDate, recurrence?, categoryId, setAside, autoDetected)

Settings(defaultCurrency /*LKR*/, usdRate, theme /*DARK|LIGHT|SYSTEM*/)
```

---

## 6. Key flows

**New debit SMS**
1. `SmsReceiver` gets the message → check the sender filter → `Parser`.
2. Parsed → remove duplicates → save as a PENDING transaction with a suggested category.
3. `LimitsEngine.evaluate()` → work out any threshold or breach events.
4. Notification: confirm actions plus limit status ("LKR 180 left today").
5. If a HARD limit is breached → turn on the app blocker for the chosen apps.

**Changing a hard limit**
I request a change → it's saved as a `pendingChange` → a 24-hour timer runs → I get a notification to confirm again → the change applies. If I don't confirm, it's cancelled.

**Month start**
Reset period limits → apply rollovers → agent sends the monthly review → suggests budget changes → I approve.

---

## 7. Screens

1. **Onboarding:** permission explanations (SMS, notifications, optional accessibility), income, fixed bills, goals, agent-assisted first budget.
2. **Home:** safe-to-spend, daily ring, review badge, quick add.
3. **Review queue:** swipeable cards. (Bottom navigation bar: Home · Budget · Accounts · Plans · Agent.)
4. **Transactions:** search, filter, edit, split.
5. **Limits:** list with progress bars; create/edit with strength selector; cooling-off status.
6. **Reports:** calendar heat-map, trends, categories, subscriptions.
7. **Agent:** chat plus proposal cards (Approve / Decline).
8. **Monthly budget:** income, left to assign, spending plan per category.
9. **My accounts / Add account:** net worth, account list, create-account form.
10. **Savings goals** and **Plans** (bills, big purchases, events).
11. **Settings:** sender allow-list, parser rules, privacy controls, app-lock, export, accountability partner.

---

## 8. Security and privacy
- All data stays on the device and is encrypted (SQLCipher; key held in Android Keystore).
- Biometric or PIN app lock.
- Raw SMS bodies are kept only for the debugging window (default 30 days), then deleted. Parsed fields remain.
- Masking before anything leaves the device: account numbers become `XX••`, names are removed, balances are left out by default.
- No analytics SDKs. Backups go only to encrypted export files that I start myself.

---

## 9. Edge cases
- Several SMS for one transaction (bank SMS plus card or wallet SMS) → remove duplicates.
- Refunds and reversals → link to the original debit and reduce spending.
- Failed or declined transactions, and pre-authorisation holds → ignore, or keep pending until settled.
- Credit card spending versus paying the card bill → count the spending; treat the bill payment as a TRANSFER so it isn't counted twice.
- EMI, autopay and mandate debits → recognised as recurring and planned into the budget.
- Foreign-currency transactions → convert at the SMS rate if one is shown.
- A bank changes its SMS format → messages that fail to parse go to an "Unparsed" queue; I tag them once and the app proposes a new rule.
- Phone was off or the receiver was killed → re-scan the inbox regularly (every 6 hours through WorkManager).
- Dual SIM and messages from several banks.

---

## 10. Milestones

| Phase | Scope |
|---|---|
| **M1: Core (2–3 wks)** | SMS import and live receiver, parser for my banks, review queue, manual and cash entry, categories, basic home |
| **M2: Limits (2 wks)** | Daily, period and category limits, soft and firm alerts, safe-to-spend, calendar heat-map |
| **M3: Hard mode (1–2 wks)** | Cooling-off, app blocker, breach log, accountability partner |
| **M4: Agent (2 wks)** | Backend proxy, chat with tools, daily check-in, weekly review, limit proposals |
| **M5: Polish** | Reports, subscriptions, export, learning parser rules from my corrections |

---

## 11. Open questions
1. Which banks, cards and wallets do you use? This decides which parser templates to write first.
2. Sideloaded personal app, or planning to publish on Play Store? This decides SMS approach A or B and whether app blocking is possible.
3. Accountability partner: yes or no?
4. Should the agent run fully on the device instead (a small local model, weaker answers), or is the cloud proxy with masked data acceptable?
5. Which LKR→USD rate source: a manual rate, or a daily rate feed?
