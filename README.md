# Tomato: food delivery dispatch

A customer orders and pays, the restaurant cooks, and the system finds the nearest free rider in
about a second. The rider has 30 seconds to accept, or the next rider is asked. The customer watches
the rider move on a live feed with an arrival time.

The hard part is concurrency: **an order must never go to two riders**, even when many servers and
riders act at the same moment. [ARCHITECTURE.md](ARCHITECTURE.md) explains how that is guaranteed.

- **Live API docs:** https://tomato-dispatch-gc6w.onrender.com/docs
- **Built with:** Java 21, Spring Boot 4.1, PostgreSQL, Redis, Flyway. Hosted on Render, with Neon for Postgres.

The free server sleeps when unused, so the first request can take about a minute.

## Setup

You need Java 21, PostgreSQL (tested with 19) and Redis (tested with 8). Docker is not needed.
For the test scripts you also need `jq`, `openssl` and Python 3.

```bash
# 1. Get the code
git clone https://github.com/Bhoomika2907/tomato-dispatch.git
cd tomato-dispatch

# 2. Create the database (Postgres and Redis must be running)
psql postgres -c "CREATE USER tomato WITH PASSWORD 'tomato'"
psql postgres -c "CREATE DATABASE tomato OWNER tomato"

# 3. Create your settings file, then change the values in it
cp .env.example .env

# 4. Start the app. On a Mac with several Java versions, first run:
#    export JAVA_HOME=$(/usr/libexec/java_home -v 21)
./mvnw spring-boot:run
```

Open http://localhost:8080/docs. Flyway creates the tables on the first start.

### Settings (.env)

[.env.example](.env.example) lists what you need. The real `.env` is never committed.

| Name | Needed | Meaning |
|---|---|---|
| `JWT_SECRET` | yes | Signs login tokens. At least 32 characters. |
| `PAYMENT_WEBHOOK_SECRET` | yes | Shared with the payment provider, to check signatures. The brief's test secret is `whsec_aiopen_r2_test`. |
| `SEED_PASSWORD` | no | Password of the test logins below. Empty means they are not created. |
| `EVAL_ENABLED` | no | `true` turns on `POST /api/eval/actors`. Off by default. |
| `ANTHROPIC_API_KEY` | no | Lets Claude choose the support tools. Without it, keyword rules do. |
| `SUPPORT_MODEL` | no | The Claude model. Default `claude-opus-5-6`. |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | no | Default: `tomato` on `localhost:5432` |
| `REDIS_URL` | no | Default: `redis://localhost:6379` |
| `PORT` | no | Default: 8080 |

## Test logins

These accounts are created on startup when `SEED_PASSWORD` is set. All four use that password.

| Role | Email |
|---|---|
| Customer | `customer@tomato.test` |
| Restaurant | `restaurant@tomato.test` |
| Rider | `rider@tomato.test` |
| Admin | `admin@tomato.test` |

On your machine, the password is the one in your `.env`. The password for the live link is given with
the submission, not in this public repository.

To use one: call `POST /api/auth/login` on `/docs`, copy the `token`, press **Authorize** and paste it.

For automated tests, `POST /api/eval/actors` creates riders, restaurants and customers with tokens:

```bash
curl -s localhost:8080/api/eval/actors -H 'Content-Type: application/json' \
  -d '{"riders":2,"restaurants":1,"customers":1,"near":{"lat":12.97,"lng":77.59}}'
```

## API

| Method and path | Who |
|---|---|
| `POST /api/auth/register`, `POST /api/auth/login` | Anyone |
| `GET /api/auth/me` | Any login |
| `POST /api/orders` (needs an `Idempotency-Key` header) | Customer |
| `GET /api/orders/{id}` | People in the order, admin |
| `POST /api/orders/{id}/status` | Depends on the move |
| `GET /api/orders/{id}/track` (live feed, SSE) | People in the order, admin |
| `POST /api/payments/webhook` | Payment provider, checked by signature |
| `POST /api/riders/{id}/location` | That rider |
| `GET /api/riders/{id}/offers` returns `{"offers": [{"offer_id", "order_id", ...}]}` | That rider |
| `POST /api/riders/{id}/offers/{offerId}/accept` | That rider |
| `POST /api/support/ask` | Customer, own orders only |
| `GET /api/ops/delays` | Admin |
| `POST /api/eval/actors` | Tests, only when `EVAL_ENABLED=true` |
| `GET /api/riders/{id}/location`, `GET /api/riders/nearby` | Extras: that rider or admin, and admin |

Support tools: `get_order_status` and `get_delay_reason`.

Every error has the same shape: `{"error": {"code": "...", "message": "...", "details": []}}`

**Webhook signature:** `X-Signature: t=<unix seconds>,v1=<hex>`, where `<hex>` is the HMAC-SHA256 of
`<t>.<raw body>` with the shared secret. Requests older than 5 minutes are refused.

**Watch an order live:**

```bash
curl -N localhost:8080/api/orders/ORDER_ID/track -H "Authorization: Bearer TOKEN"
```

## Feature status

| Feature | Status | Checked by |
|---|---|---|
| Login, roles, one error format, `/docs` | Done | used by every script |
| Orders, state machine, idempotency | Done | `scripts/test-segment2.sh` |
| Payment webhook with signature and replay protection | Done | `scripts/test-segment3.sh` |
| Rider locations, nearest rider, offline after 60 s | Done | `scripts/test-segment4.sh` |
| Dispatch with offers, 30 s timeout, no double assignment | Done | `scripts/test-segment5.sh`, `DispatchRaceTest`, `scripts/simulate.py` |
| A rider who goes offline before pickup loses the order after about 2 minutes, and it goes to someone else | Done | `scripts/test-offline-rider.sh`, `OfflineRiderWatcherTest` |
| Live tracking and arrival time | Done | `scripts/test-segment6.sh`, `EtaCalculatorTest` |
| AI support and delay reasons | Done. Not yet tested with a real Claude key, only with a fake server. | `scripts/test-segment7.sh`, `DelayRulesTest` |
| Bonus: rate limiting | Done | `scripts/test-segment7.sh` |
| Bonus: batching nearby orders | Not built. A rider can carry several orders, but they are not grouped by route. | |
| Bonus: surge pricing | Not built | |

### Run the tests

```bash
./mvnw test                       # Java tests. Needs Postgres, Redis and .env
bash scripts/test-contract.sh     # one order through the exact contract in the brief
bash scripts/test-offline-rider.sh # a rider disappears. Takes about 2 minutes
bash scripts/test-segment5.sh     # needs the running app. Also 2, 3, 4, 6 and 7
python3 scripts/simulate.py       # 300 orders, 100 riders, 2 minutes
```

### Simulator results

300 orders and 100 riders in 2 minutes. Some riders ignore offers, some tap accept twice, and 5% of
the orders are cancelled.

| | My Mac | Live, free plan (0.1 CPU) |
|---|---|---|
| Orders with two riders | **0** | **0** |
| Riders over capacity | 0 | 0 |
| Server errors | 0 | 0 |
| Half of the offers seen within | 0.8 s | 133 s |
| Not finished in time | 0 | 153 |

### Known limits

- **The free server is too small for the full simulation.** It stays correct but becomes slow, because
  a tenth of a processor cannot serve 100 riders at once.
- If a rider goes offline **after** pickup, the order stays with them, because they have the food.
  An operator would have to step in.
- Item prices come from the customer's request, because there is no menu API.
- The arrival time uses straight-line distance x 1.3 at 25 km/h. It does not know about traffic.
- A browser's `EventSource` cannot send the login header. Use `fetch` or `curl` for the live feed.
- Refunds are only marked `REFUND_PENDING`. No money is sent back.

## AI usage log

AI tools were used openly in this project. The full log, with what broke and how it was fixed, is in
[AI_LOG.md](AI_LOG.md). In short:

| Segments | Tool | What it did | What I did |
|---|---|---|---|
| 1 to 3: login, orders, payments | Claude chat | Planned, wrote code, helped debug | Created the project, added and ran the code, tested and deployed it |
| 4 to 8: locations, dispatch, tracking, support, race tests | Claude Code | Wrote the code and tests, and ran them on my Mac | Chose the direction, approved each commit, ran the segment 4 and 5 scripts and the simulator on the live link |
| 9: documents | Claude Code | Wrote this README and ARCHITECTURE.md | Set the contents |

Inside the product, AI has one small job: Claude reads a support question and chooses a tool. It never
sees order data and never writes the answer, so it cannot invent an order status.
