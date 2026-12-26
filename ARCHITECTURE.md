# Architecture

One rule drives the design: **Postgres decides, Redis suggests.** Redis says which riders look nearest.
Postgres decides, inside a transaction, who gets the order. If Redis loses its data, the system is
slower for up to a minute, but never wrong.

## Diagram

```mermaid
flowchart LR
    customer([Customer])
    restaurant([Restaurant])
    rider([Rider])
    payment([Payment provider])
    claude([Claude API])

    subgraph app[One Spring Boot application]
        api[Orders, auth, webhook]
        location[Rider locations]
        worker[Dispatch worker]
        tracking[Live tracking]
        support[AI support]
    end

    pg[(PostgreSQL<br/>source of truth)]
    redis[(Redis<br/>fast, can be rebuilt)]

    customer --> api
    restaurant --> api
    payment -->|signed webhook| api
    rider -->|location every 5 s| location
    rider -->|accept offer| api
    customer --> support
    tracking -->|SSE| customer

    api --> pg
    api -->|order is READY| redis
    location --> redis
    redis -->|due jobs, nearest riders| worker
    worker -->|lock, reserve, offer| pg
    redis -->|Pub/Sub: something changed| tracking
    tracking --> pg
    support --> pg
    support -->|question only| claude
```

Every normal request takes the same road: controller, service, repository, database.

| Package | Job |
|---|---|
| `controller` | Receives HTTP, returns JSON |
| `service` | Business rules for orders, payments and locations |
| `dispatch` | Queue, worker and offers |
| `realtime` | Live feed and arrival time |
| `support` | AI support and delay rules |
| `security` | Login tokens, webhook signature, rate limits |
| `repository`, `entity`, `dto` | Database queries, tables as classes, request and response shapes |

## Life of an order

```mermaid
stateDiagram-v2
    [*] --> PLACED: customer orders
    PLACED --> ACCEPTED: restaurant, only if paid
    ACCEPTED --> READY: restaurant, starts dispatch
    READY --> PICKED_UP: assigned rider
    PICKED_UP --> DELIVERED: assigned rider
    PLACED --> CANCELLED
    ACCEPTED --> CANCELLED
    READY --> CANCELLED
    DELIVERED --> [*]
    CANCELLED --> [*]
```

Any other move returns `409 ILLEGAL_TRANSITION`. "Rider assigned" is a separate field, not a status.
A customer can cancel until the order is READY. The restaurant and admin can cancel until pickup.

## Dispatch without double assignment

```mermaid
sequenceDiagram
    participant R as Restaurant
    participant P as Postgres
    participant Q as Redis
    participant W as Worker
    participant D as Rider

    R->>P: order is READY (commit)
    P-->>Q: after the commit, add order id to the queue
    W->>Q: claim due jobs (hidden for 15 s, not deleted)
    W->>Q: nearest online riders within 3, 5, then 8 km
    W->>P: lock order, reserve a slot, save a PENDING offer
    W->>Q: look again in 30 s
    alt rider accepts in time
        D->>P: lock order, check the time, accept
    else 30 s pass
        W->>P: lock order, expire the offer, free the slot
        W->>P: offer to the next rider
    end
```

Three layers protect the rule "one order, one rider":

1. **Row lock.** Every offer, accept, expiry and cancel first locks the order row
   (`SELECT ... FOR UPDATE`), so only one of them decides at a time.
2. **Conditional update.** A rider's slot is reserved with
   `UPDATE riders SET active_load = active_load + 1 WHERE active_load < capacity`. No row changed means
   the rider is full. A `CHECK` in the table guards the same limit.
3. **Unique indexes.** Postgres allows one PENDING and one ACCEPTED offer per order, even if the Java
   code has a bug. We tested this by removing the row lock: the race test failed, and the index still
   refused the second offer.

**No deadlocks:** each transaction locks one order first and then touches at most one rider.

**Late accepts:** the check uses the database clock after taking the lock, so all servers agree. A late
rider gets `409 OFFER_EXPIRED`.

**A rider disappears after accepting:** every 10 seconds a watcher looks at the orders waiting for pickup.
If the rider has been silent for about 2 minutes, it locks the order, frees the slot and puts the order back
in the queue. If the rider picks it up at the same moment, only one of the two wins the lock. The second
minute is counted in the app's memory, so losing the Redis data does not take orders away from riders.

**Crashes:** a claimed job is hidden, not deleted, so it returns after 15 seconds. Every 30 seconds the
worker also puts READY orders without a rider back in the queue, in case Redis lost them.

## Data model

```mermaid
erDiagram
    users ||--o| restaurants : "is a"
    users ||--o| riders : "is a"
    users ||--o{ orders : places
    restaurants ||--o{ orders : receives
    riders |o--o{ orders : delivers
    orders ||--|{ order_items : contains
    orders ||--o{ order_events : "has history"
    orders ||--o{ payment_events : "paid by"
    orders ||--o{ offers : "offered in"
    riders ||--o{ offers : gets

    users {
        uuid id PK
        varchar email UK
        varchar password_hash
        varchar role
    }
    restaurants {
        uuid user_id PK
        double lat
        double lng
    }
    riders {
        uuid user_id PK
        int capacity
        int active_load
    }
    orders {
        uuid id PK
        uuid customer_id FK
        uuid restaurant_id FK
        uuid rider_id FK
        varchar status
        varchar payment_status
        numeric total
        varchar idempotency_key
    }
    offers {
        uuid id PK
        uuid order_id FK
        uuid rider_id FK
        varchar status
        timestamptz expires_at
    }
    payment_events {
        varchar event_id PK
        uuid order_id FK
        numeric amount
    }
```

Important rules inside the database:

| Rule | What it prevents |
|---|---|
| Unique `(customer_id, idempotency_key)` on `orders` | A double tap creating two orders |
| Primary key `event_id` on `payment_events` | The same payment event counting twice |
| `CHECK (active_load BETWEEN 0 AND capacity)` on `riders` | An overloaded rider |
| Unique index on `offers(order_id)` where PENDING, and where ACCEPTED | Two riders for one order |

What Redis holds:

| Key | Type | Purpose |
|---|---|---|
| `riders:positions` | GEO | Latest position of each rider |
| `riders:last_seen` | Sorted set | Silent for 60 s means offline |
| `dispatch:queue` | Sorted set | Order id, with the time to work on it |
| `rate:...` | Counter | Requests per minute |
| `tracking` | Pub/Sub channel | Tells every server that an order or rider changed |

## Live tracking

A rider's ping or an order change is announced on Redis Pub/Sub. Each server refreshes the customers
connected to it, so the rider and the customer can be on different servers. A ping reads only Redis.
Pub/Sub messages can be lost, so every open feed is also refreshed every 15 seconds.

## AI support

Claude reads the question and chooses `get_order_status`, `get_delay_reason`, both or neither. The server
picks the order, checks who owns it, runs the tool on the database and writes the answer. Claude never
sees order data. So a wrong choice can give an unhelpful answer, but not a false status or another
customer's order. If Claude is not set up or fails, keyword rules choose the tool.

A delay reason comes from fixed time limits per stage, for example 20 minutes of cooking.

## Trade-offs

| Decision | Why | What it costs |
|---|---|---|
| Locations only in Redis | 100 riders make 20 writes a second, and only the latest matters | No location history |
| Redis sorted set as the queue, not Kafka | One tool for map, queue and Pub/Sub | We wrote claiming and recovery ourselves |
| Slot reserved at the offer, not at the accept | An accept can never fail because the rider became full | A slot is blocked for up to 30 s by a rider who ignores the offer |
| One transaction per rider tried | No deadlocks | More database trips when many riders are full |
| An order is taken back after 2 silent minutes | A short loss of signal should not cost a rider the order | The food waits up to about 2 minutes longer |
| One offer at a time, nearest first | Simple and fair to the customer | Each ignored offer costs 30 s |
| SSE, not WebSocket | Updates go one way, over normal HTTP | Browser `EventSource` cannot send our login header |
| Java writes the support answers, not Claude | Facts always come from the database | Answers sound less natural |
| Rate limit counts per one-minute window | One small Redis script | Up to twice the limit around the moment the window restarts |
| If Redis is down, rate limits are skipped | Customers are not blocked | No protection during that time |
| The worker rests when no rider is online | An idle app does not use up Neon's free hours | An expired offer is cleaned up only when a rider comes online. A late accept is still refused. |
| One application, not microservices | Easy to run, test and explain | API and worker share one processor |

## How it would grow

- **More servers:** they can already share Postgres and Redis. The race tests ran with two and three servers.
- **Busy API slowing down dispatch:** run the worker as its own service. This is the first change to make:
  on Render's free plan, 100 polling riders used nearly all of the processor.
- **Fewer rider requests:** send offers to riders over SSE instead of having them ask.
- **More cities:** split the Redis keys by city, because riders in one city never matter to another.
