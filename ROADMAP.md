# Splitwise — Roadmap & Backlog

_Status refreshed 2026-12-12 from the git log and working tree on `feature/phase1-pending-work`.
Sections dated earlier are kept as history; where they disagree with "Status (2026-12-12)", that section wins._

## Status (2026-12-12)

**All planned features from the 2026-10-29 list are built.** Build Order 1-12 and Planned features 1-6 are done; only live FX (13) is open.

**Added since 2026-12-09**
- **Join by link or QR code** (migration `V14`, `group_invites`): a member shares `/join/{token}` from the group page ("Invite link / QR"). The link lasts 7 days and can be replaced. Someone without an account signs up, confirms the emailed code, and lands back on the invitation to accept. Public preview at `GET /api/invites/{token}`; accepting needs a login.
- **Invitations in notifications** (migration `V15`, `GROUP_INVITE`): a logged-in person who opens the link but isn't a member gets the invitation kept in their bell until they accept. Tapping it opens the invitation.
- **Fix**: logged-out visitors were bounced to `/login` before the invite was remembered, so the invitation was lost after sign-up. The join page no longer redirects and saves the token first.
- **Phone polish** (Option 1, responsive web): 16px fields on phones (no iPhone zoom), 44px touch fields, a larger tap area on text-only buttons, browser theme colour. `crypto.randomUUID` replaced by `lib/draftId.ts` (it crashes over plain http).
- **Android app shell** (Capacitor, `frontend/android/`): wraps the web app in a WebView. Not built yet: no Android SDK on this machine. Native share sheet for the invite link. Setup is in the README.
- **`start-wifi.ps1`**: runs backend and site so phones on the same Wi-Fi can open `http://<PC IP>:3000`. Sets `AUTH_COOKIE_SECURE=false` and the CORS origin for that run only.
- Separate trip-calculation test (`ExpenseServiceTripExampleTest`): six people, seven expenses, balances and settlements checked.
- **Schema**: Flyway V1-V15. **Tests**: 208 backend, 57 frontend (all passing on 2026-12-11).

**Blocked / waiting**
- **Deploy.** Render asks for a card ($1 check, refunded). Chosen route: **Azure for Students** ($100 credit, no card), waiting on the university to fix student-email access. Render stays the fallback. Brevo (SMTP port 2525) is needed for sign-up emails on Render's free tier, since it blocks Gmail's port.
- **Until then**: only people on the same Wi-Fi can use it. Invite links open in the browser, not the app.

**Not done**
- Real-phone check of every screen (login, groups, group tabs, add expense, invite) and of the invitation notification with a second phone.
- PWA (manifest, icons, install prompt): best after deploy, since it needs https.
- Android APK: needs Android Studio, then the https site URL in `CAPACITOR_SERVER_URL`, then app links so a scanned QR opens the app.

**Next, in order**
1. Deploy online (Azure for Students, else Render).
2. **Shared-living modules** (idea from 2026-12-12; see "Planned features, round 2" below).
3. PWA, then Android build if wanted.
4. Frontend component tests; visual redesign.

## Current State

### Backend (Spring Boot)
- **Auth**: signup, login, refresh, logout, `GET /users/me`. JWT access tokens (15 min), plus refresh tokens (7 days) that are SHA-256 hashed at rest and rotated on every refresh. Both travel **only as httpOnly cookies**: access at `Path=/api`, `SameSite=Lax`; refresh at `Path=/api/auth`, `SameSite=Strict`. Response bodies carry no tokens. A daily job cleans up expired and revoked tokens.
- **Security**: stateless `JwtAuthFilter` (cookie only, no Bearer path), double-submit CSRF (`XSRF-TOKEN` cookie plus `X-XSRF-TOKEN` header; `/api/auth/**` exempt), membership-scoped 403s via `ValidationUtil.requireMembership`, JSON 401/403 bodies, CORS from `CORS_ALLOWED_ORIGINS`, and a per-IP fixed-window rate limit on `/api/auth/**` (HTTP 429) that trusts `X-Forwarded-For` only from configured proxies
- **Groups**: create (with a currency), list, detail, add member, leave (blocked for the creator and for anyone with a non-zero balance), delete (creator only, explicit child-row cleanup)
- **Expenses**: EQUAL, EXACT and PERCENTAGE splits; edit and delete (payer only); categories; per-category breakdown; month-over-month spending trend
- **Receipts**: one image per expense (JPEG/PNG/WebP/GIF, max 5 MB) stored as `BYTEA`. Any member can upload, replace, view or delete it.
- **Balances & settlements**: net balances, greedy debt-simplification suggestions (at most n-1 payments), record a settlement, history, payment reminders
- **Recurring expenses**: weekly or monthly templates; an hourly scheduler creates the due expenses and advances `nextRunAt`, one transaction per template, with notifications sent only after commit. Monthly runs are anchored to the creation day of the month.
- **Settle-up digest**: a daily cron (`SETTLE_UP_DIGEST_CRON`) nudges debtors in groups idle for `SETTLE_UP_DIGEST_STALE_AFTER_DAYS`, at most once per idle period
- **Notifications**: REST list, unread count and mark-read, plus SSE push (`GET /notifications/stream`)
- **Activity feed** per group, and user search for invites
- **Schema**: Flyway migrations (V1–V15 as of 2026-12-12), Hibernate `ddl-auto: validate`
- **Tests**: 71 tests, none needing a database: `ExpenseService` (20), `CookieAuthWebTest` (13, a `@WebMvcTest` slice for cookies and CSRF), `RecurringExpenseService` (12), `ExpenseReceiptService` (11), `RateLimitFilter` (11), `SettleUpDigestService` (4)

### Frontend (Next.js)
- Login and signup, a groups dashboard, and a group page with five tabs: Expenses, Balances, Settle, Recurring, Activity
- The group page is split up: `page.tsx` (233 lines) holds the data loading; each tab is its own component under `components/group/`
- Add/edit expense form with itemized line-item entry (integer-cent math → EXACT split), a receipt section, recurring expense form, and category breakdown chart
- Spending trend insights (`SpendingTrendInsights.tsx`), shown on the Expenses tab (`ExpensesTab.tsx`)
- Notification bell fed by SSE, with a slow fallback poll; per-group currency symbol in `Money.tsx`; CSV export of balances; dark mode
- Shared UI kit: `Card`, `Button`, `Field`, `Avatar`, `PageShell`, `EmptyState`, `ErrorBanner`, `ConfirmDialog`, `Skeleton`, `SegmentedControl`, `Money`
- **Same-origin API**: the browser calls `/api/*` on the Next app, and `next.config.mjs` proxies it to the backend. No token is ever stored or read by page scripts. `authedFetch` adds the CSRF header and refreshes on 401.
- **Tests**: Vitest (`npm test`), 32 unit tests for `itemizedSplit.ts` (12), `api.ts` (14) and `auth.ts` (6)

### Known gaps
- **No frontend component tests**: Vitest covers `lib/itemizedSplit.ts`, `lib/api.ts` and `lib/auth.ts` (32 tests), but no React component or page is tested. Adding them needs jsdom and React Testing Library.
- **PDF shaping for Sinhala and Tamil is approximate**: the glyphs render (embedded Noto fonts), but OpenPDF does no complex-script shaping, so some vowel signs and conjuncts are placed less precisely than in a browser.
- **No FX conversion**: one currency per group; there is no mixed-currency group.
- **Single-instance assumptions**: rate-limit windows and SSE emitters live in memory, so running more than one backend instance would split them.

### Done on 2026-11-10 (Phase 1)
- **PDF export** of a group summary (see Build Order 11).
- **Recurring templates pause themselves** after `RECURRING_MAX_CONSECUTIVE_FAILURES` (default 3) permanent failures in a row (the app rejected the expense, e.g. a participant left). The creator gets a `RECURRING_EXPENSE_PAUSED` notification and the Recurring tab shows why. Transient errors (DB timeouts) are retried without counting. Migration `V5`.
- **Refresh-token reuse detection**: each login starts a token family (`family_id`). Replaying a rotated token revokes the whole family. A replay within 10 seconds of rotation is treated as two tabs racing: it gets a 401 but the family and the browser's cookies are left alone. Logout revokes the family. Revoked tokens are kept until they expire so a late replay is still recognised.
- **Bug fix**: JWTs now carry a random `jti`. Before, a login and a refresh in the same second produced identical tokens and the refresh failed with a 500 (unique `token_hash`).
- **LKR** added as a currency (`Rs.`). LKR is now the default for new groups (existing INR groups stay INR).
- `show-sql` is now off by default (`JPA_SHOW_SQL`).

### Done on 2026-11-10 (Phase 2, deploy readiness)
- Dockerfiles for both apps (multi-stage, non-root, health checks) and `docker-compose.yml` for the full stack. Verified end to end: migrations on a fresh database, signup, expenses, PDF, SSE, security headers.
- Backend: `/actuator/health` (liveness/readiness), graceful shutdown, `PORT` support, small Hikari pool, startup check that `JWT_SECRET` is at least 32 bytes.
- **Per-visitor login rate limit behind the Next.js proxy**: `src/middleware.ts` passes the visitor IP plus `PROXY_SHARED_SECRET`; the API trusts the IP only with the right secret. Verified: one visitor is blocked after 10 attempts while another is not, and spoofed headers don't help.
- Security headers on every page (CSP, HSTS, `X-Frame-Options: DENY`, `nosniff`, Referrer-Policy, Permissions-Policy). Verified no CSP violations in the browser.
- GitHub Actions CI and a Render blueprint (`render.yaml`). Deployment guide in the README.
- **The `globals.css` type error is editor-only**: `npx tsc --noEmit` passes. `src/types/css.d.ts` (`declare module '*.css';`) was added so the editor's TypeScript stops flagging `import "./globals.css"`.

---

## Build Order

1. [x] **Flyway migrations**: V1 baseline through V4; `ddl-auto: validate`
2. [x] **Unit tests for `ExpenseService`**: 20 tests covering split math, remainders, balance netting and settlement suggestions
3. [x] **Split `groups/[groupId]/page.tsx`** into per-tab components under `components/group/`
4. [x] **Env-driven CORS + rate limiting on `/auth/**`**: `X-Forwarded-For` is honoured only from `AUTH_RATE_LIMIT_TRUSTED_PROXIES`, read right to left
5. [x] **Real-time notifications via SSE**, replacing the `setInterval` poll
6. [x] **Settle-up digest nudges**
7. [x] **Multi-currency support**: per-group currency; `Money.tsx` uses it
8. [x] **Itemized expense entry**
9. [x] **Expense receipts**: upload, view, replace, delete
10. [x] **Spending trend insights**: `/spending-trend` endpoint and `SpendingTrendInsights` on the Expenses tab
11. [x] **Export group summary as PDF**: `GET /groups/{id}/summary.pdf?tz=…` (OpenPDF, embedded Noto fonts with Sinhala and Tamil fallback), "Export PDF summary" on the Balances tab
12. [x] **Re-evaluate token storage**: moved to httpOnly cookies behind a same-origin `/api` proxy, with double-submit CSRF
13. [ ] **Live FX conversion**: not started, depends on mixed-currency groups

---

## Notifications — how it works

`NotificationService.notify` saves a `Notification` row and pushes it to every open `SseEmitter` for that user (one per tab or device, held in memory, 30-minute timeout, 20-second heartbeat).
The frontend (`lib/notifications.ts`) reads `/notifications/stream` with `authedFetch`, authenticated by the cookie, so an expired access token is refreshed before it reconnects. It reconnects on its own, and `NavBar` keeps a slow poll as a fallback. The stream sends `Cache-Control: no-transform`, because the Next.js proxy would otherwise gzip and buffer it.

---

### Security phase (2026-11-11)
Done:
- [x] Password rules: 8 to 72 bytes, common passwords and the email itself refused (`PasswordPolicy`)
- [x] Per-account sign-in lock, on top of the per-IP limit (`LoginAttemptService`); same behaviour and timing for unknown emails
- [x] Emails lowercased and matched case-insensitively
- [x] Receipt uploads: real type from the file's signature bytes; file names cleaned
- [x] Log out of all devices (account menu), migration `V6`
- [x] Fixed: a token for a deleted account caused a server error instead of "not logged in"

To do (needs email; decided: Gmail SMTP with an app password, Mailpit for local testing):
- [x] Sign-up verification with a one-time code (OTP) emailed on first sign-up only (migration `V7`, Mailpit in docker-compose)
- [x] Forgot password (emailed code), then sign out everywhere, plus a "password changed" email (migration `V8`: codes now have a purpose)
- [x] Change password while logged in (current password required), then sign out other devices (new Account page)

## Next up

1. **Deploy** (Azure for Students, else Render + Neon; README > Deploying). Waiting on student-email access.
2. **Shared-living modules**: see below.
3. **Phone**: real-device checks, then PWA, then the Android build.
4. **Frontend component tests** (jsdom + React Testing Library), starting with `AddExpenseForm` and `ItemizedExpenseEntry`
5. ~~**Step 0**~~: done (no rename, LKR default)

---

## Planned features (after "Next up")

Agreed 2026-10-29. Build in this order, and only after the current work is finished.

**Step 0 (done): no rename, LKR is the default.** The app keeps its name. New groups default to LKR (`Group.java`, `GroupService.java`, the dashboard create-group form). Existing INR groups stay INR. The `V2` column default is left as `INR`, since the entity always sets the currency.

| # | Feature | What it involves | Effort |
|---|---|---|---|
| 1 | ~~**Live bill-splitting at the table**~~ (built, needs a manual two-browser test; migration `V9`) | One person enters the bill; others open a link and tap the items they had; shares update live for everyone. Builds on itemized entry (`lib/itemizedSplit.ts`) and SSE. Needs a "draft bill" stored server-side and new SSE event types. | M |
| 2 | ~~**Income-fair splits**~~ (built: `WEIGHTED` split type, weights on `group_members`, migration `V10`) | A weight per member (e.g. 60/40), saved per group and applied as a split option. A new split type or a preset on top of `PERCENTAGE`. Needs a migration for the weights. | S |
| 3 | ~~**Who-owes-whom diagram**~~ (built: `DebtDiagram` on the Balances tab, `lib/debtGraph.ts`) | A graph of the group's debts before and after simplification, drawn from `/balances` and `/settlements/suggestions`. Frontend only. | S–M |
| 4 | ~~**Confirm or dispute an expense**~~ (built: per-share status on `expense_shares`, migration `V11`; disputed shares are excluded from balances) | Participants mark an expense "looks right" or "dispute". Disputed amounts show as pending and are excluded from (or flagged in) balances and settle-up suggestions. Touches `ExpenseService.computeBalances`; needs a migration and tests. | M |
| 5 | ~~**Edit history and undo**~~ (built: soft delete + `expense_history`, migration `V12`; restores deleted expenses, edits are logged but not reverted) | Record who changed what on each expense; restore deleted expenses. Needs an audit table (migration) and soft delete, and balances must ignore deleted rows. | M |
| 6 | ~~**Password reset**~~ | Done in the Security phase: emailed reset code, all sessions revoked on reset. | — |

---

## Planned features, round 2: shared living (agreed 2026-12-12)

Goal: answer "who owes what" **and** "whose turn is it", for any kind of group. Keep one app and one database; everything hangs off the group. Keep the name (no rename). No rebuild: the existing Spring Boot + Next.js app is the base.

**Already covered:** expense splitting and settlements, receipts, recurring bills, notifications, activity feed, spending charts, invitations.

**Build order** (after deploy):

| # | Feature | What it involves | Effort |
|---|---|---|---|
| 1 | **Group types** | `Household`, `Travel`, `Friends` (default; existing groups become Friends). The type decides which tabs show. Needs a column on `groups` (migration) and a type picker on create. Do this first: the next two depend on it. | S |
| 2 | **Shared shopping lists** | Items with quantity, who will buy, mark bought; "turn into expense" prefills the add-expense form. Household and Travel. | M |
| 3 | **Chores** | Assign, due date, repeat (daily/weekly), mark done, pending vs done per person, rotation. Household. Reuse the recurring scheduler. | M |
| 4 | **Dashboard** | "Needs attention" per group: pending chores, unpaid bills, open settlements. | S–M |
| 5 | **Travel extras** | Itinerary, packing list (optional). | S–M |

Tab matrix: Expenses, Settle and Activity for every type; Chores, Shopping and Recurring bills for Household; Shopping and Itinerary for Travel; none of the extras for Friends.
