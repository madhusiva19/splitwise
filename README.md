# Splitwise

Track shared expenses in a group, see who owes whom, and settle up in as few payments as possible.

**Tech stack**

- Backend: Java 17, Spring Boot 3.3, Spring Security, Spring Data JPA / Hibernate, Flyway, JJWT
- Database: PostgreSQL (developed against Neon)
- Frontend: Next.js 14 (App Router), React 18, TypeScript, Tailwind CSS, Recharts
- Tests: JUnit 5, Mockito, AssertJ (backend); Vitest (frontend)

## Screenshots

Taken from a local build with sample data.

<p>
  <img src="docs/screenshots/home-mobile.png" alt="Home: overall balance and your groups" width="260">
  <img src="docs/screenshots/overview-mobile.png" alt="Group overview: balance and what needs attention" width="260">
  <img src="docs/screenshots/balances-mobile.png" alt="Balances: who pays whom, simplified to the fewest payments" width="260">
</p>

<img src="docs/screenshots/home-desktop-dark.png" alt="Home on a wide screen, dark mode" width="640">

## Features

**Auth**
- Sign up, log in, refresh, and log out (`/api/auth/**`)
- JWT access tokens (15 min) plus rotating refresh tokens (7 days), stored server-side as SHA-256 hashes
- Tokens travel only in httpOnly cookies, so page scripts never see them. State-changing requests need a CSRF token.
- Each login starts a token family. Replaying a rotated refresh token revokes the whole family. A replay within 10 seconds is treated as two tabs refreshing at once and leaves the session alone.
- Passwords: 8 to 72 bytes (BCrypt's limit, so nothing is silently cut off), not a common password, not the email address
- Per-account sign-in lock: 5 wrong passwords in 15 minutes lock that email for 15 minutes (HTTP 429). It applies to unknown emails too, and unknown emails cost the same BCrypt work, so neither the lock nor the response time reveals who has an account.
- Emails are stored lowercase and matched case-insensitively
- "Log out of all devices" (`POST /api/users/me/logout-all`): revokes every refresh token and stops all earlier access tokens at once (`users.sessions_revoked_at`)
- Forgot password: an emailed 6-digit code (same limits as the sign-up code, stored as a hash) sets a new password, then every session is ended on every device, the sign-in lock is lifted, and a "your password was changed" email is sent. The request answers the same whether or not the email has an account.
- Change password while signed in (Account page, `POST /api/users/me/password`): needs the current password (wrong guesses count towards the sign-in lock), signs out every other device, keeps this one signed in, and sends a "password changed" email
- A daily job removes expired refresh tokens (revoked ones are kept until they expire, so a late replay is still detected)

**Groups and invitations**
- Three group types, chosen when the group is created: Friends, Household and Travel. The type decides which tabs the group shows.
- Join by link or QR code: the creator shares a link (`/join/<token>`, random token, valid 7 days, can be reset). Someone who isn't signed up yet signs up first, and the invitation waits for them. They then accept it and land in the group. Invitations also show up in the notification bell.
- Home page: an overall "you owe / you are owed" card per currency (currencies are never added together), and a card per group with your balance, member avatars and a colour for the group type.

**Shared living**
- Group overview (the default tab): your balance, what needs your attention (expenses to confirm, disputed shares, overdue chores, items to buy), spending this month, and recent activity.
- Shopping list (Household and Travel groups): add items, assign them, tick them off, and turn a bought item into an expense.
- Chores (Household groups): one-off, daily or weekly chores, assigned to a person or rotating between members in join order. Completing a repeating chore moves it to its next due date.

**Groups**
- Create a group with a currency and a type, list your groups, and view one group
- Add members by searching users by name or email
- Leave a group. The creator can't leave, and nobody can leave with a non-zero balance.
- Delete a group (creator only). This removes its expenses, settlements, recurring templates and notifications.

**Expenses**
- Split types: `EQUAL`, `EXACT`, and `PERCENTAGE`. Any rounding remainder goes to the first participant.
- Itemized entry: enter a receipt's line items and tick who had each one. The frontend turns this into an `EXACT` split, doing the math in integer cents.
- Receipts: attach one image per expense (JPEG, PNG, WebP or GIF, up to 5 MB, stored in Postgres). Any group member can view, replace or delete it. The file's real type is read from its first bytes, so a non-image labelled `image/png` is refused, and file names are cleaned.
- Categories: each expense has a category, with a per-category spending breakdown chart and month-over-month trend insights
- Recurring expenses: weekly or monthly templates. An hourly job creates the due expenses, each template in its own transaction, so one failing template is retried next run without blocking the rest. Monthly templates keep their original day of the month (a template created on the 31st runs on the last day of shorter months, then back on the 31st). Only the template's creator can deactivate it.
- Only the payer can edit or delete an expense

**Balances and settlements**
- Net balance per member, plus a history of recorded settlements
- Suggested settlements from greedy debt simplification, which needs at most n-1 payments for n members
- Record a payment (by the payer), or send a payment reminder (by the creditor)
- Settle-up digest: a daily job nudges people who owe money in groups with no activity for N days (default 3). Each person gets at most one nudge per quiet period.

**Real-time**
- Server-Sent Events at `GET /api/notifications/stream`, with a 20-second heartbeat. Several tabs or devices per user are supported.
- Events: expense added, added to group, settlement recorded, payment reminder, member left, recurring expense created, recurring expense paused, settle-up nudge
- The frontend reads the stream with `fetch` (so it can send the `Authorization` header) and reconnects on its own. A slow poll covers the case where streaming is blocked.

**Other**
- Multi-currency: each group has one currency (INR, LKR, USD, EUR, GBP, JPY, AUD, CAD, SGD). There is no FX conversion.
- CSV export of balances
- Dark mode, saved in `localStorage` and applied before the page renders
- Per-group activity feed
- Rate limiting on `/api/auth/**`, per visitor IP. Over the limit returns HTTP 429. Behind the Next.js proxy, the frontend's middleware (`src/middleware.ts`) passes the visitor's IP in `X-Client-IP` together with a shared secret, and the API trusts that header only when the secret matches. Anything a visitor sends in those headers is dropped first. Without the proxy, `X-Forwarded-For` is used only from configured trusted proxies, read right to left so client-supplied entries can't spoof the address.
- PDF export of a group summary (balances, suggested payments, categories, expenses, settlements), with Sinhala and Tamil text supported
- Recurring expenses pause themselves after repeated permanent failures, and the creator is notified
- Refresh-token reuse detection: replaying an already-rotated refresh token signs out every session from that login
- Production setup: Docker images, `docker-compose.yml`, health check at `/actuator/health`, graceful shutdown, security headers (CSP, HSTS, frame denial), and GitHub Actions CI

## Architecture

```
splitwise-app/
├── backend/                     Spring Boot API
│   └── src/main/java/com/splitwise/
│       ├── config/              SecurityConfig (filter chain, CORS, JSON 401/403)
│       ├── controller/          REST controllers (auth, groups, invites, expenses, recurring, chores, shopping, activity, notifications, users)
│       ├── dto/                 Request/response records, grouped per area (*Dtos.java)
│       ├── entity/              JPA entities and enums
│       ├── exception/           Typed exceptions + GlobalExceptionHandler
│       ├── repository/          Spring Data JPA repositories
│       ├── scheduler/           Recurring-expense (hourly) and settle-up digest (cron) jobs
│       ├── security/            JwtUtil, JwtAuthFilter, RateLimitFilter, user details
│       ├── service/             Business logic
│       └── util/                ValidationUtil (group membership check)
│   └── src/main/resources/
│       ├── application.yml
│       └── db/migration/        Flyway migrations V1..V18
└── frontend/                    Next.js app
    └── src/
        ├── app/                 Routes: / (home), /login, /signup, /join/[token], /account, /groups/[groupId]
        ├── components/          Shared UI kit and forms (Card, Button, Field, NavBar, AddExpenseForm, ...)
        │   └── group/           Group page tabs: Overview, Expenses, Balances, Settle, Recurring, Chores, Shopping (+ header, expense item, receipts)
        └── lib/                 API client and per-area modules (api, auth, expenses, groups, notifications, csv, ...)
```

The group page (`app/groups/[groupId]/page.tsx`) opens on Overview and has these tabs: Expenses, Balances, Settle, Recurring and Activity for every group, plus Chores (Household) and Shopping (Household and Travel). Each tab lives in its own component under `components/group/`, except Activity, which uses `components/ActivityFeed.tsx`.

**How auth works**
- **Same origin.** The browser only talks to the Next.js app. `next.config.mjs` proxies `/api/*` to the backend (`BACKEND_URL`), so the auth cookies are first-party.
- **Cookies, not response bodies.** Login and signup set two httpOnly cookies (`security/AuthCookies.java`), and the response body is only `{userId, name, email}`:

  | Cookie | Path | SameSite | Lifetime |
  |---|---|---|---|
  | `access_token` | `/api` | Lax | 15 min |
  | `refresh_token` | `/api/auth` | Strict | 7 days |

  Both are `Secure` unless `AUTH_COOKIE_SECURE=false`. The server stores only a SHA-256 hash of each refresh token. `/api/auth/refresh` revokes the old token, issues a new pair (rotation), and clears both cookies if the refresh token is invalid. `/api/auth/logout` revokes the token and clears the cookies.
- **Stateless filter.** `JwtAuthFilter` reads the `access_token` cookie, accepts only tokens of type `ACCESS`, and sets the security context. There is no `Authorization: Bearer` path. Everything except `/api/auth/**` requires authentication, and `GET /api/users/me` tells the frontend who is logged in.
- **CSRF (double-submit).** The backend sets a readable `XSRF-TOKEN` cookie, and the frontend copies it into an `X-XSRF-TOKEN` header on POST, PUT, PATCH and DELETE. A mismatch returns 403. `/api/auth/**` is exempt: the refresh cookie is `SameSite=Strict`, and a forged login gains an attacker nothing. See `SecurityConfig` and `SpaCsrfTokenRequestHandler`.
- **Membership-scoped data.** Every group-scoped service method calls `ValidationUtil.requireMembership`, which throws `ForbiddenException` (HTTP 403) if the caller isn't a member.
- **Frontend refresh.** `authedFetch` in `src/lib/api.ts` handles a 401 by calling `/auth/refresh` and retrying once. Concurrent requests share a single refresh. It retries even if its own refresh lost a race with another tab, and sends you to `/login` only if the retry still fails. `apiFetch`, receipts and the SSE stream all go through it.

## Settlement algorithm

`ExpenseService.getGroupBalances` computes each member's net balance:

```
net = paid − owed − settlementsReceived + settlementsPaid
```

- `paid`: the sum of expense amounts the member paid
- `owed`: the sum of the member's shares across all expenses
- `settlementsPaid` / `settlementsReceived`: recorded settlements where the member was the payer or the recipient

A positive `net` means the group owes the member money (creditor). A negative `net` means the member owes money (debtor).

`ExpenseService.suggestSettlements` sorts members into two max-heaps: creditors by balance and debtors by the size of their debt. Balances under 0.01 are ignored. At each step it takes the largest creditor and the largest debtor and suggests a payment of the smaller of the two amounts. That payment clears at least one of them, and any leftover balance goes back on its heap. Every payment removes at least one person, so the group settles in at most n-1 payments. This is a greedy heuristic. It doesn't always find the fewest possible payments, but it is simple and predictable.

## Prerequisites

- JDK 17+
- Maven 3.9+
- Node.js 20+ and npm (Vitest 4 needs Node 20; the app itself runs on 18+)
- A PostgreSQL database (the Neon free tier works)

## Setup

```bash
git clone <repo-url> splitwise-app
cd splitwise-app

# Backend
cp backend/.env.example backend/.env    # then fill in DB_URL, DB_USERNAME, DB_PASSWORD, JWT_SECRET
cd backend
mvn spring-boot:run                      # http://localhost:8080 (API under /api)

# Frontend (in a second terminal)
cd frontend
cp .env.local.example .env.local         # optional; only needed if the backend isn't on localhost:8080
npm install
npm run dev                              # http://localhost:3000 (open this one; /api is proxied to :8080)
```

Use the app through http://localhost:3000. The auth cookies are scoped to that origin, so calling `localhost:8080` directly from the browser won't be logged in.

### Run everything with Docker

No local Java, Node or database needed, only Docker:

```bash
docker compose up --build        # then open http://localhost:3000
docker compose down              # stop; add -v to delete the database too
```

This starts Postgres, the API and the frontend, built the same way as in production. If port 3000 is taken (for example by `npm run dev`), run `WEB_PORT=3100 docker compose up --build` and open http://localhost:3100. The compose file uses local-only secrets by default; copy `.env.example` to `.env` to set your own.

`backend/.env` is loaded by `spring-dotenv` when you run from `backend/`. You can also set the same variables in your shell. Flyway runs all pending migrations automatically when the app starts, so you don't need to set up a schema by hand.

## Environment variables

Backend (read by `backend/src/main/resources/application.yml`):

| Name | Required | Default | Description |
|---|---|---|---|
| `DB_URL` | Yes | none | JDBC URL, e.g. `jdbc:postgresql://<neon-pooler-host>/<db>?sslmode=require` |
| `DB_USERNAME` | Yes | none | Database user |
| `DB_PASSWORD` | Yes | none | Database password |
| `JWT_SECRET` | Yes | none | HMAC-SHA key for signing JWTs. Must be at least 32 bytes. |
| `CORS_ALLOWED_ORIGINS` | No | `http://localhost:3000` | Comma-separated origins allowed to call the API |
| `AUTH_RATE_LIMIT_MAX_REQUESTS` | No | `10` | Requests per window per IP on `/api/auth/**` |
| `AUTH_RATE_LIMIT_WINDOW_SECONDS` | No | `60` | Length of the rate-limit window in seconds |
| `AUTH_RATE_LIMIT_TRUSTED_PROXIES` | No | empty | Comma-separated IPs or CIDR ranges of reverse proxies allowed to set `X-Forwarded-For`. Empty means the header is ignored. Never include the Next.js server. |
| `PROXY_SHARED_SECRET` | In production | empty | Shared with the frontend. When a request carries it, the visitor IP the frontend passes on is used for rate limiting. At least 16 characters. Empty disables this. |
| `PORT` | No | `8080` | Port to listen on. Hosts such as Render set it for you. |
| `DB_POOL_SIZE` | No | `5` | Maximum database connections. Kept small for free Postgres tiers. |
| `RECURRING_MAX_CONSECUTIVE_FAILURES` | No | `3` | Failed runs in a row before a recurring expense is paused |
| `JPA_SHOW_SQL` | No | `false` | Log every SQL statement (local debugging only) |
| `AUTH_LOCKOUT_MAX_FAILURES` | No | `5` | Wrong passwords before an email is locked |
| `AUTH_LOCKOUT_WINDOW_MINUTES` | No | `15` | Window those failures must fall in |
| `AUTH_LOCKOUT_LOCK_MINUTES` | No | `15` | How long the lock lasts |
| `MAIL_HOST` | In production | empty | SMTP server, e.g. `smtp.gmail.com`. Empty prints emails to the log (local development only). |
| `MAIL_PORT` | No | `587` | SMTP port |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | With Gmail | empty | Gmail address and app password |
| `MAIL_SMTP_AUTH` / `MAIL_STARTTLS` | No | `true` / `true` | Set both `false` for Mailpit |
| `MAIL_FROM` / `MAIL_FROM_NAME` | No | `MAIL_USERNAME` / `Splitwise` | Sender address and name |
| `VERIFICATION_CODE_TTL_MINUTES` | No | `10` | How long a sign-up code works |
| `VERIFICATION_MAX_ATTEMPTS` | No | `5` | Wrong tries before a code stops working |
| `VERIFICATION_RESEND_COOLDOWN_SECONDS` | No | `60` | Wait before another code can be sent |
| `VERIFICATION_MAX_SENDS_PER_HOUR` | No | `5` | Codes per account per hour |
| `UNVERIFIED_ACCOUNT_DAYS` | No | `7` | Days before an unverified sign-up is deleted |
| `AUTH_COOKIE_SECURE` | No | `true` | Mark the auth and CSRF cookies `Secure`. Chrome, Edge and Firefox accept them on `http://localhost`. Set `false` only if your browser drops them in local dev. |
| `JWT_ACCESS_TOKEN_EXPIRATION_MS` | No | `900000` | Access token lifetime (15 min). Shorten it, e.g. to `60000`, to watch the refresh flow. |
| `JWT_REFRESH_TOKEN_EXPIRATION_MS` | No | `604800000` | Refresh token lifetime (7 days) |
| `SETTLE_UP_DIGEST_CRON` | No | `0 0 9 * * *` | Spring cron for the settle-up digest job (daily at 09:00) |
| `SETTLE_UP_DIGEST_STALE_AFTER_DAYS` | No | `3` | Days without group activity before debtors get a nudge |

Frontend:

| Name | Required | Default | Description |
|---|---|---|---|
| `BACKEND_URL` | No | `http://localhost:8080` | Where the Next server proxies `/api/*`. Server-side only. Read at **build** time, so changing it needs a rebuild. |
| `PROXY_SHARED_SECRET` | In production | empty | Same value as the backend's. Read at runtime. |
| `TRUSTED_PROXY_HOPS` | In production | `0` | How many proxies the host puts in front of the app (Render: `1`). Used to find the visitor's IP in `X-Forwarded-For`. |
| `NEXT_PUBLIC_API_BASE_URL` | No | `/api` | Base URL the browser uses for API calls. Leave unset so calls stay same-origin, which the auth cookies need. |

The 5 MB upload limit is fixed in `application.yml`. It is not an environment variable.

## Email (sign-up codes)

New accounts confirm their email with a 6-digit code before they can sign in. The code is emailed, expires after 10 minutes, allows 5 wrong tries, can be re-sent after 60 seconds (at most 5 times an hour), and is stored only as a hash. Accounts that existed before this change are already treated as verified. Sign-ups never verified are deleted after 7 days.

| Where | How emails go out |
|---|---|
| `mvn spring-boot:run` with no `MAIL_HOST` | Printed to the backend log (look for `[email not sent: MAIL_HOST unset]`). Local development only. |
| `docker compose up` | Caught by **Mailpit**. Open http://localhost:8025 to read them. Nothing reaches real inboxes. |
| Production | Real SMTP. The steps below use Gmail. |

**Sending through Gmail**
1. Turn on 2-Step Verification for the Google account: Google Account → Security → 2-Step Verification.
2. Create an app password: Google Account → Security → 2-Step Verification → **App passwords**. Name it e.g. "Splitwise" and copy the 16-character password. This is not your normal Gmail password; you can revoke it any time.
3. Set these on the backend (in `backend/.env` locally, or in your host's settings):

   ```
   MAIL_HOST=smtp.gmail.com
   MAIL_PORT=587
   MAIL_USERNAME=you@gmail.com
   MAIL_PASSWORD=<the 16-character app password, without spaces>
   ```

   Emails come from `MAIL_USERNAME`; Gmail rewrites any other sender address. Gmail allows about 500 emails a day, plenty for this app.
4. Sign up with a real address and check the inbox (and spam folder the first time).

## Deploying

The app is two containers (`backend/Dockerfile`, `frontend/Dockerfile`) plus a Postgres database. The browser only ever talks to the frontend; its `/api` proxy forwards to the API, so the auth cookies stay first-party. The steps below use **Render** (free tier) with **Neon** for the database. `render.yaml` describes both services.

```
browser ──HTTPS──▶ splitwise-web (Next.js) ──/api/*──▶ splitwise-api (Spring Boot) ──▶ Neon Postgres
                   adds X-Client-IP +                  rate-limits per visitor,
                   X-Proxy-Secret                      runs Flyway migrations on start
```

1. **Database.** Use your Neon project (or create one). Copy the *pooled* connection details. The JDBC URL looks like `jdbc:postgresql://<pooler-host>/<db>?sslmode=require`.
2. **Secrets.** Generate a proxy secret, e.g. `openssl rand -hex 24`. Render generates `JWT_SECRET` for you.
3. **Create the services.** In Render, choose *New → Blueprint* and pick this repository. Render reads `render.yaml` and creates `splitwise-api` and `splitwise-web`, then asks for the values marked `sync: false`.
4. **API values** (`splitwise-api`):
   - `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`: from step 1
   - `PROXY_SHARED_SECRET`: from step 2
   - `CORS_ALLOWED_ORIGINS`: the web service's URL, e.g. `https://splitwise-web.onrender.com`
   - `MAIL_USERNAME`, `MAIL_PASSWORD`: your Gmail address and a Google app password (see [Email](#email-sign-up-codes))
5. **Web values** (`splitwise-web`):
   - `BACKEND_URL`: the API service's URL, e.g. `https://splitwise-api.onrender.com`
   - `PROXY_SHARED_SECRET`: the same value as the API's
6. **Deploy.** The API runs the Flyway migrations on its first start. Open the web service's URL and sign up.

**Check after deploying**
- `https://<api>/actuator/health` returns `{"status":"UP",...}`.
- Sign up and log in on the web URL. A `403` with `Invalid CORS request` means `CORS_ALLOWED_ORIGINS` doesn't exactly match the web URL (scheme included, no trailing slash).
- Changing `BACKEND_URL` needs a redeploy of the web service, because Next.js reads it when it builds.

**Good to know**
- **Free-tier sleep.** Render's free services sleep after about 15 minutes without traffic, so the first request after that takes 30 to 60 seconds. A paid instance, or any always-on host, avoids it.
- **One API instance.** The rate-limit counters and the live-notification connections live in memory, so run exactly one API instance. Scaling out would need Redis for both.
- **Other hosts.** Any host that runs Docker images works (Railway, Fly.io, a VPS with `docker compose`). Set `TRUSTED_PROXY_HOPS` to the number of proxies in front of the web container (`1` behind a single load balancer, `0` if browsers connect to it directly).
- **Disclaimer.** This is a portfolio project. Say so on the site and in the repository description, as it is not affiliated with Splitwise Inc.

## CI

`.github/workflows/ci.yml` runs on every push and pull request:
- backend: `mvn verify` (all tests, no database needed)
- frontend: `npm ci`, type-check, `npm test`, `npm run build`
- both Docker images are built (not pushed)

## Running tests

```bash
cd backend
mvn test

cd frontend
npm test            # one run; `npm run test:watch` to re-run on save
```

Backend tests don't need a database or any environment variables. Most are Mockito unit tests. `CookieAuthWebTest` is a `@WebMvcTest` slice: the real security config and filters, with mocked services. It checks the cookie flags, that Bearer headers are rejected, and the CSRF rules.

Frontend tests use Vitest in plain Node (no browser, no running backend). They cover:
- `src/lib/itemizedSplit.ts`: cent-exact itemized split math
- `src/lib/api.ts`: cookies, the CSRF header, error handling, and refresh-on-401-then-retry, including one shared refresh and the multi-tab race
- `src/lib/auth.ts`: `getCurrentUser`, logout, and clearing the old `localStorage` tokens

Test files live next to the module they test as `*.test.ts`. There are no component tests yet. At the time of writing there are about 230 backend and 84 frontend tests, including a worked six-person trip example (`ExpenseServiceTripExampleTest`).

## API overview

All paths are under `/api`. Everything except `/api/auth/**` needs the `access_token` cookie. POST, PUT, PATCH and DELETE outside `/api/auth/**` also need the `X-XSRF-TOKEN` header, matching the `XSRF-TOKEN` cookie.

| Method | Path | Purpose |
|---|---|---|
| POST | `/auth/signup` | Create an unverified account and email a 6-digit code (`202`, no cookies yet) |
| POST | `/auth/verify-email` | Check the code; on success sets the auth cookies |
| POST | `/auth/resend-code` | Email a new code (same `202` answer whether or not the email has a pending sign-up) |
| POST | `/auth/forgot-password` | Email a password reset code (same `202` answer whether or not the email has an account) |
| POST | `/auth/reset-password` | Check the reset code and set the new password (`204`); signs the account out everywhere |
| POST | `/auth/login` | Log in; sets the auth cookies |
| POST | `/auth/refresh` | Use the refresh cookie to get a new cookie pair (rotation) |
| POST | `/auth/logout` | Revoke the refresh token and clear the auth cookies |
| GET | `/users/me` | The logged-in user (`401` if not logged in) |
| GET | `/users/search` | Search users to add to a group |
| POST | `/users/me/password` | Change password (`currentPassword`, `newPassword`); signs out other devices and sets fresh cookies here |
| POST | `/users/me/logout-all` | Log out of all devices |
| POST | `/groups` | Create a group |
| GET | `/groups` | List the caller's groups |
| GET | `/groups/{groupId}` | Group detail with members |
| POST | `/groups/{groupId}/members` | Add a member |
| DELETE | `/groups/{groupId}/members/me` | Leave a group |
| DELETE | `/groups/{groupId}` | Delete a group (creator only) |
| POST | `/groups/{groupId}/expenses` | Create an expense |
| GET | `/groups/{groupId}/expenses` | List expenses |
| PUT | `/groups/{groupId}/expenses/{expenseId}` | Edit an expense (payer only) |
| DELETE | `/groups/{groupId}/expenses/{expenseId}` | Delete an expense (payer only) |
| POST | `/groups/{groupId}/expenses/{expenseId}/receipt` | Upload or replace a receipt (multipart) |
| GET | `/groups/{groupId}/expenses/{expenseId}/receipt` | Download a receipt image |
| DELETE | `/groups/{groupId}/expenses/{expenseId}/receipt` | Remove a receipt |
| GET | `/groups/{groupId}/balances` | Net balance per member |
| GET | `/groups/{groupId}/settlements/suggestions` | Simplified settle-up suggestions |
| POST | `/groups/{groupId}/settlements` | Record a payment from the caller |
| GET | `/groups/{groupId}/settlements` | Settlement history |
| POST | `/groups/{groupId}/settlements/remind` | Send a payment reminder |
| GET | `/groups/{groupId}/categories/breakdown` | Spend by category |
| GET | `/groups/{groupId}/spending-trend` | Monthly spend and category trends |
| GET | `/groups/{groupId}/activity` | Activity feed |
| POST | `/groups/{groupId}/recurring-expenses` | Create a recurring template |
| GET | `/groups/{groupId}/recurring-expenses` | List recurring templates |
| DELETE | `/groups/{groupId}/recurring-expenses/{templateId}` | Deactivate a template (creator only) |
| GET | `/notifications` | List the caller's notifications |
| GET | `/notifications/stream` | SSE stream of new notifications |
| GET | `/notifications/unread-count` | Unread notification count |
| PATCH | `/notifications/{notificationId}/read` | Mark one notification read |
| PATCH | `/notifications/read-all` | Mark all notifications read |

## Database migrations

- Flyway owns the schema. Migrations live in `backend/src/main/resources/db/migration/` and run on startup.
- Hibernate runs with `ddl-auto: validate`, so it checks the entities against the schema and never changes it. If an entity doesn't match the tables, the app fails to start.
- `baseline-on-migrate: true` with baseline version 1 lets an existing database (created before Flyway was added) adopt the migration history.
- Current migrations: `V1__baseline.sql`, `V2__add_group_currency.sql`, `V3__add_expense_receipts.sql`, `V4__drop_expense_share_settled.sql`, `V5__recurring_failures_and_token_families.sql`, `V6__user_sessions_revoked_at.sql`, `V7__email_verification.sql`, `V8__password_reset_codes.sql`.

To change the schema, add the next numbered file, e.g. `V8__add_expense_notes.sql`, with plain Postgres DDL. Update the matching entity in the same change, then restart the backend. Never edit a migration that has already been applied: Flyway checks each applied file against its stored checksum and refuses to start if one has changed.

## Project status and roadmap

The core flows are complete. See [ROADMAP.md](ROADMAP.md) for what's done, known gaps, and what's next.

## Android app (Capacitor)

> **Status: set up, not built yet.** The Android project is in place and the web build passes, but
> no APK has been built or run on a device yet (it needs Android Studio). The steps below are how
> to do that. Until the site is deployed over https, the app only works on a local network.

`frontend/android/` is a native Android shell around the web app (it loads the site in a WebView,
so all screens, login cookies and the `/api` proxy work unchanged).

1. Install [Android Studio](https://developer.android.com/studio) (it brings the Android SDK).
2. Start the stack (backend + `npm run dev` in `frontend/`).
   For local testing over plain http, start the backend with `AUTH_COOKIE_SECURE=false`; otherwise the WebView drops the login cookies and you can't stay signed in. (Not needed once the site is on https.)
3. `cd frontend && npm run android:sync && npm run android:open`, then press Run in Android Studio.
   - Emulator: works as is (`http://10.0.2.2:3000` reaches this computer).
   - Real phone on the same Wi-Fi: set `CAPACITOR_SERVER_URL=http://<this PC's LAN IP>:3000` before `android:sync`.
   - Released app: set `CAPACITOR_SERVER_URL` to the deployed https site, then sync and build a signed APK/AAB.

## License

[MIT](LICENSE)
