-- KEYS: value, generation. ARGV: candidate generation, generation TTL, optional local TTL (ms).
local cached = redis.call('GET', KEYS[1])
if cached then
    if ARGV[3] then
        local remaining = redis.call('PTTL', KEYS[1])
        if remaining == -1 or remaining >= tonumber(ARGV[3]) then
            return 'L' .. cached
        end
    end
    return 'H' .. cached
end

local generation = redis.call('GET', KEYS[2])
if not generation then
    generation = ARGV[1]
    redis.call('SET', KEYS[2], generation, 'PX', ARGV[2])
end
return 'M' .. generation
