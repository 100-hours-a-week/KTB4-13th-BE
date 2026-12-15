-- KEYS: value, generation, invalidators. ARGV: observed generation, value, optional remaining TTL (ms).
if redis.call('EXISTS', KEYS[3]) == 1 or redis.call('GET', KEYS[2]) ~= ARGV[1] then
    return 0
end

local stored
if ARGV[3] then
    stored = redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3], 'NX')
else
    stored = redis.call('SET', KEYS[1], ARGV[2], 'NX')
end
if stored then
    return 1
end
return 0
