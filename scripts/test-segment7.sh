#!/bin/bash
API=${API:-http://localhost:8080}
PASSWORD=${PASSWORD:-$(grep '^SEED_PASSWORD=' .env | cut -d= -f2-)}
SECRET=${SECRET:-$(grep '^PAYMENT_WEBHOOK_SECRET=' .env | cut -d= -f2-)}
JSON="Content-Type: application/json"
RUN="$(date +%s)-$RANDOM"

check() {
  if [ "$2" = "$3" ]; then echo "PASS  $1"; else echo "FAIL  $1 (expected $2, got $3)"; fi
}

post() { # token path body -> prints the JSON answer
  curl -s "$API$2" -H "$JSON" -H "Authorization: Bearer $1" -d "$3"
}

post_code() { # token path body -> prints the HTTP code
  curl -s -o /dev/null -w '%{http_code}' "$API$2" -H "$JSON" -H "Authorization: Bearer $1" -d "$3"
}

ready_order() { # name -> creates, pays, accepts and readies an order, prints its id
  local id body now sig
  id=$(curl -s "$API/api/orders" -H "$JSON" -H "Authorization: Bearer $CUST" -H "Idempotency-Key: $1-$RUN" \
    -d "{\"restaurant_id\":\"$REST\",\"items\":[{\"name\":\"Dosa\",\"quantity\":1,\"price\":100}]}" | jq -r '.id')
  body="{\"id\":\"evt-$1-$RUN\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"$id\",\"amount\":100}}"
  now=$(date +%s)
  sig=$(printf '%s' "$now.$body" | openssl dgst -sha256 -hmac "$SECRET" | sed 's/^.* //')
  curl -s -o /dev/null "$API/api/payments/webhook" -H "$JSON" -H "X-Signature: t=$now,v1=$sig" -d "$body"
  post "$REST_TOKEN" "/api/orders/$id/status" '{"status":"ACCEPTED"}' > /dev/null
  post "$REST_TOKEN" "/api/orders/$id/status" '{"status":"READY"}' > /dev/null
  echo "$id"
}

# Send a signed event that changes nothing, to check SECRET before the real tests.
PROBE="{\"id\":\"probe-$RUN\",\"type\":\"test.probe\"}"
NOW=$(date +%s)
SIG=$(printf '%s' "$NOW.$PROBE" | openssl dgst -sha256 -hmac "$SECRET" | sed 's/^.* //')
CODE=$(curl -s -o /dev/null -w '%{http_code}' "$API/api/payments/webhook" -H "$JSON" -H "X-Signature: t=$NOW,v1=$SIG" -d "$PROBE")
if [ "$CODE" != 200 ]; then
  echo "STOP  Payment signature refused at $API (HTTP $CODE). Check SECRET."; exit 1
fi

ADMIN=$(curl -s "$API/api/auth/login" -H "$JSON" \
  -d "{\"email\":\"admin@tomato.test\",\"password\":\"$PASSWORD\"}" | jq -r '.token')
if [ -z "$ADMIN" ] || [ "$ADMIN" = null ]; then
  echo "STOP  Admin login failed at $API. Check PASSWORD."; exit 1
fi

# An area with no riders, so the order stays READY.
ACTORS=$(curl -s "$API/api/eval/actors" -H "$JSON" \
  -d '{"riders":0,"restaurants":1,"customers":3,"near":{"lat":-40.0,"lng":-120.0}}')
field() { echo "$ACTORS" | jq -r "$1"; }
REST=$(field '.restaurants[0].id'); REST_TOKEN=$(field '.restaurants[0].token')
CUST=$(field '.customers[0].token'); OTHER=$(field '.customers[1].token'); BUSY=$(field '.customers[2].token')

ask() { # token question [order_id] -> prints the JSON answer
  local extra=""
  if [ -n "$3" ]; then extra=",\"order_id\":\"$3\""; fi
  post "$1" /api/support/ask "{\"question\":\"$2\"$extra}"
}

check "a customer with no orders gets a clear error" ORDER_NOT_FOUND "$(ask "$CUST" "Where is my order?" | jq -r '.error.code')"
ID=$(ready_order support)

ANSWER=$(ask "$CUST" "Where is my order?")
check "it finds the newest order by itself" "$ID" "$(echo "$ANSWER" | jq -r '.order_id')"
check "it used get_order_status" yes "$(echo "$ANSWER" | jq -r 'if .tools_used | index("get_order_status") then "yes" else . end')"
check "its status equals the database" "$(curl -s "$API/api/orders/$ID" -H "Authorization: Bearer $CUST" | jq -r '.status')" \
  "$(echo "$ANSWER" | jq -r '.status')"
echo "      $(echo "$ANSWER" | jq -r '"[\(.chosen_by)] \(.answer)"')"

ANSWER=$(ask "$CUST" "Why is my food so late?" "$ID")
check "it used get_delay_reason" yes "$(echo "$ANSWER" | jq -r 'if .tools_used | index("get_delay_reason") then "yes" else . end')"
check "it does not invent a delay" yes "$(echo "$ANSWER" | jq -r 'if .answer | contains("see a delay") then "yes" else . end')"

ANSWER=$(ask "$CUST" "What is the capital of France?")
check "it says I don't know" "I don't know" "$(echo "$ANSWER" | jq -r '.answer[0:12]')"
check "another customer cannot ask about it" FORBIDDEN "$(ask "$OTHER" "Where is it?" "$ID" | jq -r '.error.code')"
check "a restaurant cannot ask" FORBIDDEN "$(ask "$REST_TOKEN" "Where is it?" "$ID" | jq -r '.error.code')"
check "an empty question is rejected" VALIDATION_FAILED "$(ask "$CUST" "" | jq -r '.error.code')"

check "admin sees the delay report" number "$(curl -s "$API/api/ops/delays" -H "Authorization: Bearer $ADMIN" | jq -r '.count | type')"
check "customers cannot see it" 403 "$(curl -s -o /dev/null -w '%{http_code}' "$API/api/ops/delays" -H "Authorization: Bearer $CUST")"

for i in $(seq 1 10); do ask "$BUSY" "Where is my order?" > /dev/null; done
check "the 11th question in a minute is refused" RATE_LIMITED "$(ask "$BUSY" "Where is my order?" | jq -r '.error.code')"
post "$REST_TOKEN" "/api/orders/$ID/status" '{"status":"CANCELLED"}' > /dev/null
