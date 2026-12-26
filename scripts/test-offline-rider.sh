#!/bin/bash
# A rider accepts an order and disappears. Another rider must get it after about 2 minutes.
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
  post "$B_TOKEN" "/api/riders/$B/location" "$FARTHER" > /dev/null
}
post "$A_TOKEN" "/api/riders/$A/location" "$PLACE" > /dev/null
stay_online

ONE=$(ready_order one)
OFFER_A=$(offer_for "$A_TOKEN" "$A" "$ONE")
check "rider A accepts the order" 200 "$(post_code "$A_TOKEN" "/api/riders/$A/offers/$OFFER_A/accept" '')"

echo "Rider A goes silent. Waiting up to 160 seconds..."
START=$(date +%s); OFFER_B=none
while [ "$OFFER_B" = none ] && [ $(($(date +%s) - START)) -lt 160 ]; do
  stay_online
  OFFER_B=$(offer_for "$B_TOKEN" "$B" "$ONE")
done
TOOK=$(($(date +%s) - START))
check "rider B gets the order instead" yes "$([ "$OFFER_B" != none ] && echo yes)"
check "but not before 2 minutes (it took $TOOK s)" yes "$([ $TOOK -ge 110 ] && echo yes)"
check "rider A cannot pick it up any more" 403 "$(post_code "$A_TOKEN" "/api/orders/$ONE/status" '{"status":"PICKED_UP"}')"
check "rider A's old offer has expired" OFFER_EXPIRED \
  "$(post "$A_TOKEN" "/api/riders/$A/offers/$OFFER_A/accept" '' | jq -r '.error.code')"
check "rider B accepts it" 200 "$(post_code "$B_TOKEN" "/api/riders/$B/offers/$OFFER_B/accept" '')"
check "rider B picks it up" 200 "$(post_code "$B_TOKEN" "/api/orders/$ONE/status" '{"status":"PICKED_UP"}')"
check "rider B delivers it" 200 "$(post_code "$B_TOKEN" "/api/orders/$ONE/status" '{"status":"DELIVERED"}')"
