-- KEYS: 1 = dispatch queue
-- ARGV: 1 = order id, 2 = run after this many ms, 3 = 'NX' (only add if missing) or 'XX' (only move if present)
local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)
return redis.call('ZADD', KEYS[1], ARGV[3], now + ARGV[2], ARGV[1])
