-- KEYS: value, generation, invalidators. ARGV: observed generation, value, remaining TTL (ms).
if redis.call('EXISTS', KEYS[3]) == 1 or redis.call('GET', KEYS[2]) ~= ARGV[1] then
    return 0
end

if redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3], 'NX') then
    return 1
end
return 0
