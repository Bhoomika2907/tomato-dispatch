#!/bin/bash
# Plays one order through the exact contract in the brief, using its field names and test secret.
API=${API:-http://localhost:8080}
SECRET=${SECRET:-whsec_aiopen_r2_test}
JSON="Content-Type: application/json"

check() {
  if [ "$2" = "$3" ]; then echo "PASS  $1"; else echo "FAIL  $1 (expected $2, got $3)"; fi
}

send() { # token path body
  curl -s "$API$2" -H "$JSON" -H "Authorization: Bearer $1" -d "$3"
}

webhook() { # body timestamp secret -> prints the HTTP code
  local sig
  sig=$(printf '%s' "$2.$1" | openssl dgst -sha256 -hmac "$3" | sed 's/^.* //')
  curl -s -o /dev/null -w '%{http_code}' "$API/api/payments/webhook" -H "$JSON" -H "X-Signature: t=$2,v1=$sig" -d "$1"
}

LAT=$((-40 + RANDOM % 20)); LNG=$((-30 + RANDOM % 25))
NEAR="{\"lat\":$LAT.5,\"lng\":$LNG.5}"
ACTORS=$(curl -s "$API/api/eval/actors" -H "$JSON" \
  -d "{\"riders\":2,\"restaurants\":1,\"customers\":1,\"near\":$NEAR,\"rider_capacity\":2}")
check "eval actors have the exact shape" \
  '{"customers":["id","token"],"restaurants":["id","token"],"riders":["capacity","id","token"]}' \
  "$(echo "$ACTORS" | jq -cS 'map_values(.[0] | keys)')"
field() { echo "$ACTORS" | jq -r "$1"; }
CUST=$(field '.customers[0].token'); REST=$(field '.restaurants[0].token')

ORDER=$(curl -s "$API/api/orders" -H "$JSON" -H "Authorization: Bearer $CUST" -H "Idempotency-Key: contract-$RANDOM" \
  -d "{\"restaurant_id\":\"$(field '.restaurants[0].id')\",\"items\":[{\"name\":\"Dosa\",\"quantity\":2,\"price\":80}]}")
check "order has id, status and total" "true PLACED 160" \
  "$(echo "$ORDER" | jq -r '"\(.id != null) \(.status) \(.total | floor)"')"
ID=$(echo "$ORDER" | jq -r '.id')

NOW=$(date +%s)
EVENT="{\"id\":\"evt-$ID\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"$ID\",\"amount\":160}}"
check "forged webhook is rejected" 401 "$(webhook "$EVENT" "$NOW" wrong)"
check "old webhook is rejected" 401 "$(webhook "$EVENT" "$((NOW - 900))" "$SECRET")"
check "webhook signed with the test secret works" 200 "$(webhook "$EVENT" "$NOW" "$SECRET")"
send "$REST" "/api/orders/$ID/status" '{"status":"ACCEPTED"}' > /dev/null
check "paid order becomes READY" READY "$(send "$REST" "/api/orders/$ID/status" '{"status":"READY"}' | jq -r '.status')"

for i in $(seq 1 25); do
  for r in 0 1; do
    OFFERS=$(curl -s "$API/api/riders/$(field ".riders[$r].id")/offers" -H "Authorization: Bearer $(field ".riders[$r].token")")
    OFFER=$(echo "$OFFERS" | jq -r --arg o "$ID" '.offers[]? | select(.order_id == $o) | .offer_id')
    if [ -n "$OFFER" ]; then break 2; fi
  done
  sleep 0.4
done
check "offers look like {offers: [{offer_id, order_id}]}" yes "$([ -n "$OFFER" ] && [ "$OFFER" != null ] && echo yes)"
RIDER=$(field ".riders[$r].id"); TOKEN=$(field ".riders[$r].token")

send "$TOKEN" "/api/riders/$RIDER/offers/$OFFER/accept" '' > /dev/null
check "accept gives the order to that rider" "$RIDER" \
  "$(curl -s "$API/api/orders/$ID" -H "Authorization: Bearer $CUST" | jq -r '.rider_id')"
send "$TOKEN" "/api/riders/$RIDER/location" "$NEAR" > /dev/null
check "tracking sends the status, rider and ETA" yes \
  "$(curl -sN -m 3 "$API/api/orders/$ID/track" -H "Authorization: Bearer $CUST" | grep '^data:' | head -1 | cut -c6- \
    | jq -r 'if .status == "READY" and .rider_location.lat != null and .eta_seconds > 0 then "yes" else . end')"
for step in PICKED_UP DELIVERED; do LAST=$(send "$TOKEN" "/api/orders/$ID/status" "{\"status\":\"$step\"}" | jq -r '.status'); done
check "rider delivers it" DELIVERED "$LAST"
check "support answers from the real status" DELIVERED "$(send "$CUST" /api/support/ask '{"question":"where is my order?"}' | jq -r '.status')"
