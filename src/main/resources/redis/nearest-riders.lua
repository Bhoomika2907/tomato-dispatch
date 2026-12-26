-- KEYS: 1 = rider positions, 2 = last seen times
-- ARGV: 1 = lng, 2 = lat, 3 = radius in km, 4 = max riders, 5 = offline after seconds
-- Returns {rider id, distance km, rider id, distance km, ...}, nearest first.
local now = tonumber(redis.call('TIME')[1])
local found = redis.call('GEOSEARCH', KEYS[1], 'FROMLONLAT', ARGV[1], ARGV[2],
    'BYRADIUS', ARGV[3], 'km', 'ASC', 'COUNT', ARGV[4], 'WITHDIST')
local online = {}
for _, rider in ipairs(found) do
    local seen = redis.call('ZSCORE', KEYS[2], rider[1])
    if seen and now - tonumber(seen) < tonumber(ARGV[5]) then
        table.insert(online, rider[1])
        table.insert(online, rider[2])
    end
end
return online
