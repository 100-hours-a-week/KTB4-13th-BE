-- KEYS: value, generation. ARGV: observed generation, value, remaining TTL (ms).
if redis.call('GET', KEYS[2]) ~= ARGV[1] then
    return 0
end

local stored = redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3], 'NX')
if stored then
    return 1
end
return 0
