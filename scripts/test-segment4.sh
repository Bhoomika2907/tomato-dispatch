#!/bin/bash
API=${API:-http://localhost:8080}
PASSWORD=${PASSWORD:-$(grep '^SEED_PASSWORD=' .env | cut -d= -f2-)}
JSON="Content-Type: application/json"

check() {
  if [ "$2" = "$3" ]; then echo "PASS  $1"; else echo "FAIL  $1 (expected $2, got $3)"; fi
}

ping_code() { # token rider_id lat lng -> prints HTTP code
  curl -s -o /dev/null -w '%{http_code}' "$API/api/riders/$2/location" \
    -H "$JSON" -H "Authorization: Bearer $1" -d "{\"lat\":$3,\"lng\":$4}"
}

nearby() { # radius_km
  curl -s "$API/api/riders/nearby?lat=$LAT.0&lng=$LNG.0&radius_km=$1" -H "Authorization: Bearer $ADMIN"
}

# A random empty area, so riders from other tests do not interfere.
LAT=$((10 + RANDOM % 20))
LNG=$((70 + RANDOM % 15))

ACTORS=$(curl -s "$API/api/eval/actors" -H "$JSON" \
  -d "{\"riders\":3,\"restaurants\":0,\"customers\":0,\"near\":{\"lat\":$LAT.0,\"lng\":$LNG.0}}")
A=$(echo "$ACTORS" | jq -r '.riders[0].id'); A_TOKEN=$(echo "$ACTORS" | jq -r '.riders[0].token')
B=$(echo "$ACTORS" | jq -r '.riders[1].id'); B_TOKEN=$(echo "$ACTORS" | jq -r '.riders[1].token')
C=$(echo "$ACTORS" | jq -r '.riders[2].id'); C_TOKEN=$(echo "$ACTORS" | jq -r '.riders[2].token')
ADMIN=$(curl -s "$API/api/auth/login" -H "$JSON" \
  -d "{\"email\":\"admin@tomato.test\",\"password\":\"$PASSWORD\"}" | jq -r '.token')
if [ -z "$ADMIN" ] || [ "$ADMIN" = null ]; then
  echo "STOP  Admin login failed at $API. Check PASSWORD."; exit 1
fi

check "new eval riders start online" 3 "$(nearby 5 | jq 'length')"

# 0.01 degrees of latitude is about 1.1 km
check "rider A pings 3.3 km away" 200 "$(ping_code "$A_TOKEN" "$A" "$LAT.03" "$LNG.0")"
check "rider B pings 1.1 km away" 200 "$(ping_code "$B_TOKEN" "$B" "$LAT.01" "$LNG.0")"
check "rider C pings 22 km away" 200 "$(ping_code "$C_TOKEN" "$C" "$LAT.20" "$LNG.0")"
check "nearest rider comes first" "$B" "$(nearby 5 | jq -r '.[0].rider_id')"
check "far rider is outside the radius" 2 "$(nearby 5 | jq 'length')"
check "a rider cannot move another rider" 403 "$(ping_code "$A_TOKEN" "$B" "$LAT.01" "$LNG.0")"
check "impossible latitude is rejected" 400 "$(ping_code "$A_TOKEN" "$A" 200 "$LNG.0")"
check "riders cannot see the admin view" 403 \
  "$(curl -s -o /dev/null -w '%{http_code}' "$API/api/riders/nearby?lat=$LAT.0&lng=$LNG.0" -H "Authorization: Bearer $A_TOKEN")"

echo "Waiting 62 seconds. Rider A keeps pinging, rider B stays silent..."
for i in 1 2 3 4; do sleep 15; ping_code "$A_TOKEN" "$A" "$LAT.03" "$LNG.0" > /dev/null; done
sleep 2
check "only the rider who kept pinging is online" "$A" "$(nearby 5 | jq -r 'map(.rider_id) | join(",")')"
check "silent rider shows as offline" RIDER_OFFLINE \
  "$(curl -s "$API/api/riders/$B/location" -H "Authorization: Bearer $B_TOKEN" | jq -r '.error.code')"
