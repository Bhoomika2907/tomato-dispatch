-- KEYS: 1 = rider positions, 2 = last seen times
-- ARGV: 1 = offline after seconds
-- Returns how many silent riders were removed.
local now = tonumber(redis.call('TIME')[1])
local silent = redis.call('ZRANGEBYSCORE', KEYS[2], '-inf', now - tonumber(ARGV[1]), 'LIMIT', 0, 500)
for _, rider in ipairs(silent) do
    redis.call('ZREM', KEYS[1], rider)
    redis.call('ZREM', KEYS[2], rider)
end
return #silent
