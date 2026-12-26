# AI usage log

I used Claude for planning, writing code and debugging. I created the project,
added and ran the code, tested it and deployed it myself. Claude also drafted
this log from our work, and I checked it.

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