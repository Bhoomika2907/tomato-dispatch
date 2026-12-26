#!/bin/bash
API=${API:-http://localhost:8080}
SECRET=${SECRET:-$(grep '^PAYMENT_WEBHOOK_SECRET=' .env | cut -d= -f2-)}
JSON="Content-Type: application/json"

check() {
  if [ "$2" = "$3" ]; then echo "PASS  $1"; else echo "FAIL  $1 (expected $2, got $3)"; fi
}

sign() { # timestamp body secret
  printf '%s' "$1.$2" | openssl dgst -sha256 -hmac "$3" | sed 's/^.* //'
}

webhook() { # body timestamp secret
  curl -s "$API/api/payments/webhook" -H "$JSON" -H "X-Signature: t=$2,v1=$(sign "$2" "$1" "$3")" -d "$1"
}

event() { # event_id order_id amount
  echo "{\"id\":\"$1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"$2\",\"amount\":$3}}"
}

move() { # token status -> prints HTTP code
  curl -s -o /dev/null -w '%{http_code}' "$API/api/orders/$ID/status" \
    -H "$JSON" -H "Authorization: Bearer $1" -d "{\"status\":\"$2\"}"
}

payment_status() {
  curl -s "$API/api/orders/$ID" -H "Authorization: Bearer $CUST" | jq -r '.payment_status'
}

ACTORS=$(curl -s "$API/api/eval/actors" -H "$JSON" \
  -d '{"riders":1,"restaurants":1,"customers":1,"near":{"lat":12.9716,"lng":77.5946}}')
RESTAURANT=$(echo "$ACTORS" | jq -r '.restaurants[0].id')
REST_TOKEN=$(echo "$ACTORS" | jq -r '.restaurants[0].token')
CUST=$(echo "$ACTORS" | jq -r '.customers[0].token')
NOW=$(date +%s)
ID=$(curl -s "$API/api/orders" -H "$JSON" -H "Authorization: Bearer $CUST" -H "Idempotency-Key: pay-$NOW" \
  -d "{\"restaurant_id\":\"$RESTAURANT\",\"items\":[{\"name\":\"Dosa\",\"quantity\":2,\"price\":80.50}]}" | jq -r '.id')

GOOD=$(event "evt-$NOW" "$ID" 161)

check "missing signature is rejected" INVALID_SIGNATURE \
  "$(curl -s "$API/api/payments/webhook" -H "$JSON" -d "$GOOD" | jq -r '.error.code')"
check "forged signature is rejected" INVALID_SIGNATURE "$(webhook "$GOOD" "$NOW" wrong-secret | jq -r '.error.code')"
check "old signed event is rejected" INVALID_SIGNATURE "$(webhook "$GOOD" "$((NOW - 3600))" "$SECRET" | jq -r '.error.code')"
check "wrong amount is rejected" AMOUNT_MISMATCH "$(webhook "$(event "evt-bad-$NOW" "$ID" 1)" "$NOW" "$SECRET" | jq -r '.error.code')"
check "order is still unpaid" PENDING "$(payment_status)"
check "restaurant cannot accept yet" 409 "$(move "$REST_TOKEN" ACCEPTED)"
check "valid payment is processed" processed "$(webhook "$GOOD" "$NOW" "$SECRET" | jq -r '.result')"
check "order is now paid" PAID "$(payment_status)"
check "same event again does nothing" duplicate "$(webhook "$GOOD" "$NOW" "$SECRET" | jq -r '.result')"
check "restaurant can accept now" 200 "$(move "$REST_TOKEN" ACCEPTED)"
check "restaurant can mark it ready" 200 "$(move "$REST_TOKEN" READY)"