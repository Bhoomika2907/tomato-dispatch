-- KEYS: 1 = dispatch queue (sorted set: order id, score = when to run it, in ms)
-- ARGV: 1 = max jobs, 2 = hide claimed jobs for this many ms
-- A claimed job is hidden, not deleted. If the worker crashes, the job comes back.
local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)
local jobs = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', now, 'LIMIT', 0, ARGV[1])
for _, job in ipairs(jobs) do
    redis.call('ZADD', KEYS[1], now + ARGV[2], job)
end
return jobs
