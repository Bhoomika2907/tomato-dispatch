-- KEYS: 1 = rider positions, 2 = last seen times
-- ARGV: 1 = rider id, 2 = seconds of silence before a rider is offline
-- Returns {lng, lat, last_seen} or an empty list if the rider is offline.
local now = tonumber(redis.call('TIME')[1])
local seen = redis.call('ZSCORE', KEYS[2], ARGV[1])
local position = redis.call('GEOPOS', KEYS[1], ARGV[1])[1]
if not seen or not position or now - tonumber(seen) >= tonumber(ARGV[2]) then
    return {}
end
return {position[1], position[2], seen}
