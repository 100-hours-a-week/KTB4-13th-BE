-- KEYS: value, generation. ARGV: candidate generation, generation TTL (ms).
local cached = redis.call('GET', KEYS[1])
if cached then
    return 'H' .. cached
end

local generation = redis.call('GET', KEYS[2])
if not generation then
    generation = ARGV[1]
    redis.call('SET', KEYS[2], generation, 'PX', ARGV[2])
end
return 'M' .. generation
