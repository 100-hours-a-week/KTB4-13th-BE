-- KEYS: value, generation. ARGV: candidate generation.
local generation = redis.call('GET', KEYS[2])
if not generation then
    generation = ARGV[1]
    redis.call('SET', KEYS[2], generation)
end

local cached = redis.call('GET', KEYS[1])
if cached then
    local sep = string.find(cached, '\n', 1, true)
    if sep and string.sub(cached, 1, sep - 1) == generation then
        return 'H' .. string.sub(cached, sep + 1)
    end
end

return 'M' .. generation
