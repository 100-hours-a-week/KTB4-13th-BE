-- KEYS: stock, sold_out, reservations / ARGV: userId
if redis.call('SISMEMBER', KEYS[3], ARGV[1]) == 1 then
    return -1
end
if redis.call('EXISTS', KEYS[2]) == 1 or tonumber(redis.call('GET', KEYS[1]) or '0') <= 0 then
    return 0
end
return 1
