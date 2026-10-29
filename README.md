# Splitwise

Track shared expenses in a group, see who owes whom, and settle up in as few payments as possible.

**Tech stack**

- Backend: Java 17, Spring Boot 3.3, Spring Security, Spring Data JPA / Hibernate, Flyway, JJWT
- Database: PostgreSQL (developed against Neon)
- Frontend: Next.js 14 (App Router), React 18, TypeScript, Tailwind CSS, Recharts
- Tests: JUnit 5, Mockito, AssertJ (backend); Vitest (frontend)

## Features

**Auth**
- Sign up, log in, refresh, and log out (`/api/auth/**`)
- JWT access tokens (15 min) plus rotating refresh tokens (7 days), stored server-side as SHA-256 hashes
- Tokens travel only in httpOnly cookies, so page scripts never see them. State-changing requests need a CSRF token.
- A daily job removes expired and revoked refresh tokens

**Groups**
- Create a group with a currency, list your groups, and view one group
- Add members by searching users by name or email
- Leave a group. The creator can't leave, and nobody can leave with a non-zero balance.
- Delete a group (creator only). This removes its expenses, settlements, recurring templates and notifications.

**Expenses**
- Split types: `EQUAL`, `EXACT`, and `PERCENTAGE`. Any rounding remainder goes to the first participant.
- Itemized entry: enter a receipt's line items and tick who had each one. The frontend turns this into an `EXACT` split, doing the math in integer cents.
- Receipts: attach one image per expense (JPEG, PNG, WebP or GIF, up to 5 MB, stored in Postgres). Any group member can view, replace or delete it.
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
- Events: expense added, added to group, settlement recorded, payment reminder, member left, recurring expense created, settle-up nudge
- The frontend reads the stream with `fetch` (so it can send the `Authorization` header) and reconnects on its own. A slow poll covers the case where streaming is blocked.

**Other**
- Multi-currency: each group has one currency (INR, USD, EUR, GBP, JPY, AUD, CAD, SGD). There is no FX conversion.
- CSV export of balances
- Dark mode, saved in `localStorage` and applied before the page renders
- Per-group activity feed
- Rate limiting on `/api/auth/**`, per client IP. Over the limit returns HTTP 429. `X-Forwarded-For` is used only when the request comes from a configured trusted proxy (`AUTH_RATE_LIMIT_TRUSTED_PROXIES`). The filter reads the header right to left, so client-supplied entries can't spoof the address.

## Architecture

```
splitwise-app/
├── backend/                     Spring Boot API
│   └── src/main/java/com/splitwise/
│       ├── config/              SecurityConfig (filter chain, CORS, JSON 401/403)
│       ├── controller/          REST controllers (auth, groups, expenses, recurring, activity, notifications, users)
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
│       └── db/migration/        Flyway migrations V1..V4
└── frontend/                    Next.js app
    └── src/
        ├── app/                 Routes: / (groups dashboard), /login, /signup, /groups/[groupId]
        ├── components/          Shared UI kit and forms (Card, Button, Field, NavBar, AddExpenseForm, ...)
        │   └── group/           Group page tabs: Expenses, Balances, Settle, Recurring (+ header, expense item, receipts)
        └── lib/                 API client and per-area modules (api, auth, expenses, groups, notifications, csv, ...)
```

The group page (`app/groups/[groupId]/page.tsx`) has five tabs: Expenses, Balances, Settle, Recurring and Activity. Each tab lives in its own component under `components/group/`, except Activity, which uses `components/ActivityFeed.tsx`.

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

**Deploying:** keep the frontend and API on one origin. Either keep the Next.js `/api` proxy, or route `/api` to the backend at your host's reverse proxy or load balancer. The second is better for rate limiting. The Next.js proxy doesn't add the real client IP to `X-Forwarded-For`, and it passes a client-supplied value through unchanged. So never list the Next server in `AUTH_RATE_LIMIT_TRUSTED_PROXIES`, and expect all login traffic through it to share one rate-limit bucket. A real reverse proxy that sets `X-Forwarded-For` correctly can be trusted there.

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
| `AUTH_COOKIE_SECURE` | No | `true` | Mark the auth and CSRF cookies `Secure`. Chrome, Edge and Firefox accept them on `http://localhost`. Set `false` only if your browser drops them in local dev. |
| `JWT_ACCESS_TOKEN_EXPIRATION_MS` | No | `900000` | Access token lifetime (15 min). Shorten it, e.g. to `60000`, to watch the refresh flow. |
| `JWT_REFRESH_TOKEN_EXPIRATION_MS` | No | `604800000` | Refresh token lifetime (7 days) |
| `SETTLE_UP_DIGEST_CRON` | No | `0 0 9 * * *` | Spring cron for the settle-up digest job (daily at 09:00) |
| `SETTLE_UP_DIGEST_STALE_AFTER_DAYS` | No | `3` | Days without group activity before debtors get a nudge |

Frontend:

| Name | Required | Default | Description |
|---|---|---|---|
| `BACKEND_URL` | No | `http://localhost:8080` | Where the Next server proxies `/api/*`. Server-side only. |
| `NEXT_PUBLIC_API_BASE_URL` | No | `/api` | Base URL the browser uses for API calls. Leave unset so calls stay same-origin, which the auth cookies need. |

The 5 MB upload limit is fixed in `application.yml`. It is not an environment variable.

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

Test files live next to the module they test as `*.test.ts`. There are no component tests yet.

## API overview

All paths are under `/api`. Everything except `/api/auth/**` needs the `access_token` cookie. POST, PUT, PATCH and DELETE outside `/api/auth/**` also need the `X-XSRF-TOKEN` header, matching the `XSRF-TOKEN` cookie.

| Method | Path | Purpose |
|---|---|---|
| POST | `/auth/signup` | Create an account; sets the auth cookies |
| POST | `/auth/login` | Log in; sets the auth cookies |
| POST | `/auth/refresh` | Use the refresh cookie to get a new cookie pair (rotation) |
| POST | `/auth/logout` | Revoke the refresh token and clear the auth cookies |
| GET | `/users/me` | The logged-in user (`401` if not logged in) |
| GET | `/users/search` | Search users to add to a group |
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
- Current migrations: `V1__baseline.sql`, `V2__add_group_currency.sql`, `V3__add_expense_receipts.sql`, `V4__drop_expense_share_settled.sql`.

To change the schema, add the next numbered file, e.g. `V5__add_expense_notes.sql`, with plain Postgres DDL. Update the matching entity in the same change, then restart the backend. Never edit a migration that has already been applied: Flyway checks each applied file against its stored checksum and refuses to start if one has changed.

## Project status and roadmap

The core flows are complete. See [ROADMAP.md](ROADMAP.md) for what's done, known gaps, and what's next.

## Screenshots

<!-- TODO: add docs/screenshots/login.png -->
<!-- TODO: add docs/screenshots/groups.png -->
<!-- TODO: add docs/screenshots/group-expenses.png -->
<!-- TODO: add docs/screenshots/group-balances.png -->
<!-- TODO: add docs/screenshots/settle-up.png -->
<!-- TODO: add docs/screenshots/dark-mode.png -->
