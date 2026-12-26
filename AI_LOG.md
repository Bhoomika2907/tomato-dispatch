# AI usage log

I used Claude for planning, writing code and debugging. For segments 1 to 3 I
created the project, added and ran the code, tested it and deployed it myself.
From Segment 4 I used Claude Code, which edits and tests inside the project.
Claude also drafted this log from our work, and I checked it.

## Segment 1: setup and auth
- **AI helped with:** the project plan, JWT login, roles and the error format.
- **I checked:** registering a user returns 201 with a token.
- **What broke:** I don't have Docker, so the planned database setup did not work.
- **Fix:** I used Postgres and Redis installed on my Mac, and changed the
  database port from 5433 to 5432.
- **What broke:** an extra quote in a curl command left the terminal waiting.
- **Fix:** I pressed Ctrl + C, and we moved the later tests into script files.

## Segment 2: orders
- **AI helped with:** the order state machine, idempotent order creation, the
  eval actors endpoint and the test script.
- **I checked:** `scripts/test-segment2.sh`, which includes 20 identical
  requests sent in parallel that must create only one order.
- **What broke:** the script was in the wrong folder, then gave "permission denied".
- **Fix:** I moved it into `scripts/` and ran it with `bash`.
- **Known limit:** item prices come from the customer, because the brief has no
  menu API. A real product would read them from the restaurant's menu.

## Segment 3: payment webhook and deployment
- **AI helped with:** signature checking, duplicate event handling, the
  Dockerfile and the deployment steps.
- **I checked:** `scripts/test-segment3.sh`, and that the live docs page opens
  in an incognito window.
- **What broke:** every live test failed with empty answers and 404s.
- **Fix:** the script was using a placeholder address. I used my real Render URL.
- **Decision:** Neon for Postgres instead of Render's free database, which
  expires after 30 days, before the 31 January requirement.

## Change of tool from Segment 4
For segments 1 to 3 I copied code from a Claude chat and ran it myself. From
Segment 4 I used Claude Code, which works inside the project. It edited the
files and ran the tests, and I approved each commit.

## Segment 4: rider locations
- **AI helped with:** the Redis scripts, the location endpoints, the 60 second
  offline rule and the test script.
- **Checked by Claude Code:** `scripts/test-segment4.sh`, 11 of 11 passed on my
  Mac. The scripts for segments 2 and 3 still passed.
- **I checked:** the same script against the live Render link, 11 of 11 passed.
- **What broke:** my first live run failed, because I ran the command with the
  placeholder password still in it.
- **Fix:** I used the real value. The test scripts for segments 4 and 5 now stop
  with a clear message if the password or secret is wrong.
- **What nearly went wrong:** `git add .` would have put my planning PDF in the
  public repo.
- **Fix:** I had `*.pdf` added to `.gitignore`.
- **Decision:** locations live only in Redis, because only the latest position
  matters and riders ping every 5 seconds.
- **Known limit:** the search takes the nearest riders first and then drops
  offline ones, so a rider who just went silent can use up a place for up to
  about 10 seconds.

## Segment 5: dispatch
- **AI helped with:** the Redis queue, the background worker, the offer and
  accept logic, the `offers` table and the test script.
- **Checked by Claude Code:** `scripts/test-segment5.sh`, 16 of 16 passed on
  three servers sharing one database. A separate race test with 110 orders, 60
  riders and 2 servers gave 100 accepted, 10 cancelled and no double
  assignments. An offer usually came 0.7 seconds after READY.
- **I checked:** the same script against the live Render link, 16 of 16 passed.
- **What broke:** the test counted 16 successful accepts instead of 20.
- **Fix:** the bug was in the test script. Two loops wrote to the same file and
  their lines ran together. Each result is now written in one step.
- **Changed from the plan:** the plan tried several riders in one transaction,
  which could cause a deadlock. Now each transaction locks the order first and
  then at most one rider.
- **Decision:** the rider's slot is reserved when the offer is made, so an
  accept cannot fail because the rider became full.
- **Known limit:** when no riders are online the worker rests, to save database
  hours. An expired offer is then cleaned up when a rider comes online, but
  accepting it late is still refused.

## Segment 6: live tracking and arrival time
- **AI helped with:** the `/track` stream (SSE), the Redis Pub/Sub messages, the
  arrival time formula, its unit tests and the test script.
- **Checked by Claude Code:** `scripts/test-segment6.sh`, 10 of 10 passed on my
  Mac, also with the customer and the rider connected to different servers. The
  scripts for segments 2 to 5 still passed.
- **What broke:** when a customer closed the page, the app logged it as an
  "Unexpected error", 40 times for 40 closed pages.
- **Fix:** the error handler now treats "the client left" as normal.
- **Decision:** a rider's ping reads only Redis. Postgres is read when the order
  changes, and every 15 seconds in case a Pub/Sub message was lost.
- **Known limit:** the arrival time is an estimate from straight-line distance,
  1.3 times longer for roads, at 25 km/h. It does not know about traffic.

## Segment 7: AI support, delay reasons and rate limiting
- **AI helped with:** the support endpoint, the delay rules, the delay report for
  admins, the rate limits, unit tests and the test script.
- **How AI is used in the product:** Claude reads the customer's question and
  chooses a tool, `get_order_status` or `get_delay_reason`. Java runs the tool on
  the database and writes the answer. Claude never sees order data and never
  writes facts, so it cannot invent a status.
- **Checked by Claude Code:** `scripts/test-segment7.sh`, 13 of 13 passed on my
  Mac, with the keyword rules and with a fake Claude server. The scripts for
  segments 2 to 6 still passed. It has not been tested with the real Claude API.
- **What broke:** with the Claude library and heavy load, the app used 523 MB of
  memory. Render's free plan stops an app at 512 MB.
- **Fix:** a smaller Java heap and a lighter compiler mode in the `Dockerfile`.
  The same load then used 400 MB, and dispatch was as fast as before.
- **Decision:** without an API key, or if Claude fails, simple keyword rules
  choose the tool, so support always answers.
- **Known limit:** the rate limit counts per clock window, so a user can send up
  to twice the limit around the moment the window restarts.

## Segment 8: race tests and simulator
- **AI helped with:** `DispatchRaceTest`, which runs up to 20 threads at the same
  instant against the real Postgres and Redis, and `scripts/simulate.py`.
- **Checked by Claude Code:** the full simulation on my Mac with Render's memory
  settings: 300 orders and 100 riders in 2 minutes. 285 delivered, 15 cancelled,
  no double assignments, no rider over capacity, 394 MB of memory. All 17 Java
  tests passed.
- **Do the tests really catch bugs?** We removed the row lock in a copy of the
  project. The race test failed, and the unique index in Postgres still refused
  the second offer. So both safety layers work.
- **What broke:** the first version of the simulator could count a cancelled
  order as still carried, and report a rider over capacity by mistake.
- **Fix:** it now ignores orders that are being cancelled.
- **Decision:** everything now runs on Java 21, the same version as on Render.
  Before this my Mac used Java 27.
- **I checked:** the simulator against the live Render link. With 40 orders and
  20 riders, all 5 checks passed. With 300 orders and 100 riders there were no
  double assignments and no server errors, but offers took about 2 minutes and
  88 orders were not finished in time.
- **Why:** Render's free plan gives a tenth of a processor. We measured the cost
  of each request: 100 riders asking for offers and sending locations use about
  all of that by themselves. On my Mac the same load gives an offer in about a
  second.
- **Fix:** the logic was right, so the full load needs a bigger server. We also
  made orders older than an hour retry only every 10 minutes, and the simulator
  now cancels what it leaves behind.

## Segment 9: documents
- **AI helped with:** writing `README.md` and `ARCHITECTURE.md` from the code.
- **Checked by Claude Code:** the README setup steps on a fresh clone with an
  empty database and an unchanged `.env.example`. The app started, all four test
  logins worked, and the scripts for segments 2 to 7 and all 17 Java tests passed.
- **What broke:** we compared the finished app with the full brief and found a
  contract mistake. `GET /api/riders/:id/offers` returned a plain list with `id`,
  but the brief asks for `{"offers": [{"offer_id", "order_id"}]}`. Our own tests
  passed, because they were written for our version.
- **Fix:** the endpoint now matches the brief, and `scripts/test-contract.sh`
  plays one order through the brief's exact field names and test secret.

## After the review
- **What the review found:** an order was stuck forever if its rider accepted and
  then went offline, and support said "I don't know" to simple questions such as
  "is the rider nearby?".
- **AI helped with:** `OfflineRiderWatcher`, which gives the order to another rider
  after about 2 minutes, more everyday words for the support rules, and new tests.
- **What broke:** in the first version two waiting times ran one after the other,
  so it would have taken over 3 minutes. The unit tests passed, but
  `scripts/test-offline-rider.sh`, which plays the whole story, failed.
- **Fix:** both times now run together. The order moved after 129 seconds.
- **What broke:** the simulator crashed at the end of a slow live run, because
  rider threads were still changing a list while the final check read it.
- **Fix:** it now takes a copy under a lock first. We tested it with runs that were
  cut short on purpose, with about 70 unfinished orders each.
- **Live result after the fix:** 300 orders and 100 riders gave no double
  assignments and no server errors, but 153 orders were not finished in time.
  The live server is still too slow for the full load.
