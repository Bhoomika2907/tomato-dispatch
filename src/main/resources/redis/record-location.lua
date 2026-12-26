-- KEYS: 1 = rider positions (GEO), 2 = last seen times (sorted set)
-- ARGV: 1 = rider id, 2 = lng, 3 = lat
local now = tonumber(redis.call('TIME')[1])
redis.call('GEOADD', KEYS[1], ARGV[2], ARGV[3], ARGV[1])
redis.call('ZADD', KEYS[2], now, ARGV[1])
-- Tell every server that this rider moved, for live tracking.
redis.call('PUBLISH', 'tracking', 'RIDER:' .. ARGV[1])
return now
