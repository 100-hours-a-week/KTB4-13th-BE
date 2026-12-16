-- KEYS[1] = 상품 상세 키 (Hash: value, fetchedAtMs), KEYS[2] = 세대 키
-- ARGV: observedGeneration, value, fetchedAtMs, remainingTtlMs
if redis.call('GET', KEYS[2]) ~= ARGV[1] then
    return 0
end

redis.call('HSET', KEYS[1], 'value', ARGV[2], 'fetchedAtMs', ARGV[3])
redis.call('PEXPIRE', KEYS[1], ARGV[4])
return 1
