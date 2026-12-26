#!/bin/bash
API=${API:-http://localhost:8080}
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

open_offers() { # token rider_id
  curl -s "$API/api/riders/$2/offers" -H "Authorization: Bearer $1" | jq '.offers | length'
}

# Send a signed event that changes nothing, to check SECRET before the real tests.
PROBE="{\"id\":\"probe-$RUN\",\"type\":\"test.probe\"}"
NOW=$(date +%s)
SIG=$(printf '%s' "$NOW.$PROBE" | openssl dgst -sha256 -hmac "$SECRET" | sed 's/^.* //')
CODE=$(curl -s -o /dev/null -w '%{http_code}' "$API/api/payments/webhook" -H "$JSON" -H "X-Signature: t=$NOW,v1=$SIG" -d "$PROBE")
if [ "$CODE" != 200 ]; then
  echo "STOP  Payment signature refused at $API (HTTP $CODE). Check SECRET."; exit 1
fi

# A random empty area with 2 riders who can carry 1 order each.
LAT=$((10 + RANDOM % 20)); LNG=$((40 + RANDOM % 25))
ACTORS=$(curl -s "$API/api/eval/actors" -H "$JSON" \
  -d "{\"riders\":2,\"restaurants\":1,\"customers\":1,\"rider_capacity\":1,\"near\":{\"lat\":$LAT.0,\"lng\":$LNG.0}}")
field() { echo "$ACTORS" | jq -r "$1"; }
A=$(field '.riders[0].id'); A_TOKEN=$(field '.riders[0].token')
B=$(field '.riders[1].id'); B_TOKEN=$(field '.riders[1].token')
REST=$(field '.restaurants[0].id'); REST_TOKEN=$(field '.restaurants[0].token')
CUST=$(field '.customers[0].token')

# Put rider A at the restaurant (from an unpaid order) and rider B about 2 km away.
PLACE=$(curl -s "$API/api/orders" -H "$JSON" -H "Authorization: Bearer $CUST" -H "Idempotency-Key: place-$RUN" \
  -d "{\"restaurant_id\":\"$REST\",\"items\":[{\"name\":\"Tea\",\"quantity\":1,\"price\":10}]}" | jq -c '.pickup')
FARTHER=$(echo "$PLACE" | jq -c '.lat += 0.018')
stay_online() {
  post "$A_TOKEN" "/api/riders/$A/location" "$PLACE" > /dev/null
  post "$B_TOKEN" "/api/riders/$B/location" "$FARTHER" > /dev/null
}
stay_online

ONE=$(ready_order one)
OFFER_A=$(offer_for "$A_TOKEN" "$A" "$ONE")
check "nearest rider gets the offer" yes "$([ "$OFFER_A" != none ] && echo yes)"
check "farther rider gets nothing yet" 0 "$(open_offers "$B_TOKEN" "$B")"
check "a rider cannot read another rider's offers" 403 \
  "$(curl -s -o /dev/null -w '%{http_code}' "$API/api/riders/$A/offers" -H "Authorization: Bearer $B_TOKEN")"
check "a rider cannot accept another rider's offer" 404 "$(post_code "$B_TOKEN" "/api/riders/$B/offers/$OFFER_A/accept" '')"

TWO=$(ready_order two)
OFFER_TWO=$(offer_for "$B_TOKEN" "$B" "$TWO")
check "rider A is full, so order 2 goes to rider B" yes "$([ "$OFFER_TWO" != none ] && echo yes)"
check "customer cannot cancel a READY order" 403 "$(post_code "$CUST" "/api/orders/$TWO/status" '{"status":"CANCELLED"}')"
check "restaurant cancels order 2" 200 "$(post_code "$REST_TOKEN" "/api/orders/$TWO/status" '{"status":"CANCELLED"}')"
check "the cancelled offer cannot be accepted" OFFER_CANCELLED \
  "$(post "$B_TOKEN" "/api/riders/$B/offers/$OFFER_TWO/accept" '' | jq -r '.error.code')"

echo "Waiting 31 seconds. Rider A ignores the offer..."
sleep 15; stay_online; sleep 16
check "late accept is refused" OFFER_EXPIRED \
  "$(post "$A_TOKEN" "/api/riders/$A/offers/$OFFER_A/accept" '' | jq -r '.error.code')"
OFFER_B=$(offer_for "$B_TOKEN" "$B" "$ONE")
check "the next rider gets the offer" yes "$([ "$OFFER_B" != none ] && echo yes)"

TMP=$(mktemp)
for i in $(seq 1 10); do echo "$(post_code "$B_TOKEN" "/api/riders/$B/offers/$OFFER_B/accept" '')" >> "$TMP"; done &
for i in $(seq 1 10); do echo "$(post_code "$B_TOKEN" "/api/riders/$B/offers/$OFFER_B/accept" '')" >> "$TMP"; done &
wait
check "tapping accept 20 times is safe" 20 "$(grep -c '^200' "$TMP")"
rm "$TMP"
check "the order belongs to rider B" "$B" \
  "$(curl -s "$API/api/orders/$ONE" -H "Authorization: Bearer $CUST" | jq -r '.rider_id')"
check "rider A cannot pick it up" 403 "$(post_code "$A_TOKEN" "/api/orders/$ONE/status" '{"status":"PICKED_UP"}')"
check "rider B picks it up" 200 "$(post_code "$B_TOKEN" "/api/orders/$ONE/status" '{"status":"PICKED_UP"}')"
check "rider B delivers it" 200 "$(post_code "$B_TOKEN" "/api/orders/$ONE/status" '{"status":"DELIVERED"}')"

THREE=$(ready_order three); FOUR=$(ready_order four); sleep 3
check "both riders are free again, one offer each" "1 1" "$(open_offers "$A_TOKEN" "$A") $(open_offers "$B_TOKEN" "$B")"
for id in "$THREE" "$FOUR"; do post "$REST_TOKEN" "/api/orders/$id/status" '{"status":"CANCELLED"}' > /dev/null; done
