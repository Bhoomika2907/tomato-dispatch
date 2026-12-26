#!/bin/bash
API=${API:-http://localhost:8080}
SECRET=${SECRET:-$(grep '^PAYMENT_WEBHOOK_SECRET=' .env | cut -d= -f2-)}
JSON="Content-Type: application/json"
# Where the customer connects. Set it to a second server to test that updates cross servers.
TRACK_API=${TRACK_API:-$API}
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
    -d "{\"restaurant_id\":\"$REST\",\"items\":[{\"name\":\"Dosa\",\"quantity\":1,\"price\":100}],\"delivery\":{\"lat\":$LAT.02,\"lng\":$LNG.0}}" | jq -r '.id')
  body="{\"id\":\"evt-$1-$RUN\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"$id\",\"amount\":100}}"
  now=$(date +%s)
  sig=$(printf '%s' "$now.$body" | openssl dgst -sha256 -hmac "$SECRET" | sed 's/^.* //')
  curl -s -o /dev/null "$API/api/payments/webhook" -H "$JSON" -H "X-Signature: t=$now,v1=$sig" -d "$body"
  post "$REST_TOKEN" "/api/orders/$id/status" '{"status":"ACCEPTED"}' > /dev/null
  post "$REST_TOKEN" "/api/orders/$id/status" '{"status":"READY"}' > /dev/null
  echo "$id"
}

offer_for() { # token rider_id order_id -> prints the offer id, waits up to 5 seconds
  local offer
  for i in $(seq 1 25); do
    offer=$(curl -s "$API/api/riders/$2/offers" -H "Authorization: Bearer $1" \
      | jq -r --arg o "$3" '.offers[] | select(.order_id == $o) | .offer_id')
    if [ -n "$offer" ]; then echo "$offer"; return; fi
    sleep 0.2
  done
  echo none
}

# Send a signed event that changes nothing, to check SECRET before the real tests.
PROBE="{\"id\":\"probe-$RUN\",\"type\":\"test.probe\"}"
NOW=$(date +%s)
SIG=$(printf '%s' "$NOW.$PROBE" | openssl dgst -sha256 -hmac "$SECRET" | sed 's/^.* //')
CODE=$(curl -s -o /dev/null -w '%{http_code}' "$API/api/payments/webhook" -H "$JSON" -H "X-Signature: t=$NOW,v1=$SIG" -d "$PROBE")
if [ "$CODE" != 200 ]; then
  echo "STOP  Payment signature refused at $API (HTTP $CODE). Check SECRET."; exit 1
fi

# A random empty area with one rider. The customer lives about 2 km north of its centre.
LAT=$((10 + RANDOM % 20)); LNG=$((-60 + RANDOM % 25))
ACTORS=$(curl -s "$API/api/eval/actors" -H "$JSON" \
  -d "{\"riders\":1,\"restaurants\":1,\"customers\":2,\"near\":{\"lat\":$LAT.0,\"lng\":$LNG.0}}")
field() { echo "$ACTORS" | jq -r "$1"; }
RIDER=$(field '.riders[0].id'); RIDER_TOKEN=$(field '.riders[0].token')
REST=$(field '.restaurants[0].id'); REST_TOKEN=$(field '.restaurants[0].token')
CUST=$(field '.customers[0].token'); OTHER=$(field '.customers[1].token')

LOG=$(mktemp)
trap 'kill $STREAM 2>/dev/null; rm -f "$LOG"' EXIT

last() { grep '^data:' "$LOG" | tail -1 | cut -c6- | jq -r "$1"; }

wait_for() { # jq condition -> prints yes when the newest update matches, waits up to 5 seconds
  for i in $(seq 1 25); do
    if [ "$(last "$1")" = true ]; then echo yes; return; fi
    sleep 0.2
  done
  echo "no, last update: $(last .)"
}

move_rider() { # lat
  post "$RIDER_TOKEN" "/api/riders/$RIDER/location" "{\"lat\":$1,\"lng\":$LNG.0}" > /dev/null
}

ID=$(ready_order track)
check "another customer cannot track it" "403 FORBIDDEN" \
  "$(curl -s -m 5 -w '%{http_code}' "$TRACK_API/api/orders/$ID/track" -H "Accept: text/event-stream" -H "Authorization: Bearer $OTHER" \
    | sed 's/^\(.*\)\(...\)$/\2 \1/' | sed 's/{.*"code":"\([A-Z_]*\)".*/\1/')"

curl -sN "$TRACK_API/api/orders/$ID/track" -H "Accept: text/event-stream" -H "Authorization: Bearer $CUST" > "$LOG" &
STREAM=$!
check "the first update comes at once" yes "$(wait_for '.status == "READY"')"
check "no rider or arrival time yet" yes "$(wait_for '.rider_id == null and .eta_seconds == null')"

OFFER=$(offer_for "$RIDER_TOKEN" "$RIDER" "$ID")
post "$RIDER_TOKEN" "/api/riders/$RIDER/offers/$OFFER/accept" '' > /dev/null
check "accepting shows the rider and an arrival time" yes "$(wait_for ".rider_id == \"$RIDER\" and .eta_seconds > 0")"

post "$RIDER_TOKEN" "/api/orders/$ID/status" '{"status":"PICKED_UP"}' > /dev/null
check "pickup is shown" yes "$(wait_for '.status == "PICKED_UP"')"

move_rider "$LAT.0"
check "the rider's move is shown" yes "$(wait_for "(.rider_location.lat - $LAT.0 | fabs) < 0.0001")"
FAR=$(last .eta_seconds)
move_rider "$LAT.015"
check "the next move is shown" yes "$(wait_for "(.rider_location.lat - $LAT.015 | fabs) < 0.0001")"
NEAR=$(last .eta_seconds)
check "closer means sooner ($FAR s, then $NEAR s)" yes "$([ "$NEAR" -lt "$FAR" ] && echo yes)"

post "$RIDER_TOKEN" "/api/orders/$ID/status" '{"status":"DELIVERED"}' > /dev/null
check "delivery is shown" yes "$(wait_for '.status == "DELIVERED"')"
sleep 1
check "the stream closes after delivery" closed "$(kill -0 $STREAM 2>/dev/null && echo open || echo closed)"
