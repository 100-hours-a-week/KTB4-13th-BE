-- KEYS: value, generation. ARGV: observed generation, value, remaining TTL (ms).
if redis.call('GET', KEYS[2]) ~= ARGV[1] then
    return 0
end

local prefix = ARGV[1] .. '\n'
local existing = redis.call('GET', KEYS[1])
if existing and string.sub(existing, 1, #prefix) == prefix then
    return 0
end

redis.call('SET', KEYS[1], prefix .. ARGV[2], 'PX', ARGV[3])
return 1
