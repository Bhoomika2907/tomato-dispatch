#!/bin/bash
API=${API:-http://localhost:8080}
JSON="Content-Type: application/json"

check() {
  if [ "$2" = "$3" ]; then echo "PASS  $1"; else echo "FAIL  $1 (expected $2, got $3)"; fi
}

new_order() { # token key body
  curl -s "$API/api/orders" -H "$JSON" -H "Authorization: Bearer $1" -H "Idempotency-Key: $2" -d "$3"
}

move() { # token order_id status -> prints HTTP code
  curl -s -o /dev/null -w '%{http_code}' "$API/api/orders/$2/status" \
    -H "$JSON" -H "Authorization: Bearer $1" -d "{\"status\":\"$3\"}"
}

ACTORS=$(curl -s "$API/api/eval/actors" -H "$JSON" \
  -d '{"riders":2,"restaurants":1,"customers":2,"near":{"lat":12.9716,"lng":77.5946},"rider_capacity":2}')
RESTAURANT=$(echo "$ACTORS" | jq -r '.restaurants[0].id')
REST_TOKEN=$(echo "$ACTORS" | jq -r '.restaurants[0].token')
CUST=$(echo "$ACTORS" | jq -r '.customers[0].token')
OTHER=$(echo "$ACTORS" | jq -r '.customers[1].token')
check "eval actors created" 2 "$(echo "$ACTORS" | jq '.riders | length')"

BODY="{\"restaurant_id\":\"$RESTAURANT\",\"items\":[{\"name\":\"Dosa\",\"quantity\":2,\"price\":80.50}],\"delivery\":{\"lat\":12.98,\"lng\":77.60}}"
BODY2="{\"restaurant_id\":\"$RESTAURANT\",\"items\":[{\"name\":\"Idli\",\"quantity\":1,\"price\":40}]}"
KEY="key-$(date +%s)"

FIRST=$(new_order "$CUST" "$KEY" "$BODY")
ID=$(echo "$FIRST" | jq -r '.id')
check "order starts as PLACED" PLACED "$(echo "$FIRST" | jq -r '.status')"
check "total is calculated by the server" 161 "$(echo "$FIRST" | jq -r '.total | floor')"
check "same key returns the same order" "$ID" "$(new_order "$CUST" "$KEY" "$BODY" | jq -r '.id')"
check "same key, different body is refused" IDEMPOTENCY_KEY_REUSED "$(new_order "$CUST" "$KEY" "$BODY2" | jq -r '.error.code')"
check "restaurant cannot create orders" FORBIDDEN "$(new_order "$REST_TOKEN" "$KEY" "$BODY" | jq -r '.error.code')"

TMP=$(mktemp)
for i in $(seq 1 20); do new_order "$CUST" "race-$KEY" "$BODY" | jq -r '.id' >> "$TMP" & done
wait
check "20 parallel requests all answered" 20 "$(grep -vc null "$TMP" | tr -d ' ')"
check "20 parallel requests make 1 order" 1 "$(sort -u "$TMP" | wc -l | tr -d ' ')"
rm "$TMP"

check "another customer cannot read it" 403 "$(curl -s -o /dev/null -w '%{http_code}' "$API/api/orders/$ID" -H "Authorization: Bearer $OTHER")"
check "PLACED to DELIVERED is illegal" 409 "$(move "$REST_TOKEN" "$ID" DELIVERED)"
check "accept before payment is refused" 409 "$(move "$REST_TOKEN" "$ID" ACCEPTED)"
check "customer cannot accept" 403 "$(move "$CUST" "$ID" ACCEPTED)"
check "customer can cancel" 200 "$(move "$CUST" "$ID" CANCELLED)"
check "a cancelled order is final" 409 "$(move "$CUST" "$ID" CANCELLED)"