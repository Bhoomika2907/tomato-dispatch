-- KEYS: 1 = counter for one person and one kind of request
-- ARGV: 1 = window in seconds
-- Returns {requests in this window, seconds until the window ends}.
local count = redis.call('INCR', KEYS[1])
if count == 1 then
    redis.call('EXPIRE', KEYS[1], ARGV[1])
end
return {count, redis.call('TTL', KEYS[1])}
