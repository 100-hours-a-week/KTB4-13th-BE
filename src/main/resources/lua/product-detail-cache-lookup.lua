-- KEYS[1] = 상품 상세 키 (Hash: value, fetchedAtMs), KEYS[2] = 갱신 락 키, KEYS[3] = 세대 키
-- ARGV: nowMs, freshMs, lockToken, lockTtlMs, candidateGeneration, generationTtlMs
-- 반환: HIT (값 반환) | STALE_REFRESH (값 반환 + 백그라운드 갱신)
--        | LOAD (이 요청이 채움) | WAIT (다른 요청이 채우는 중) | BROKEN (형식 손상)

local keyType = redis.call('TYPE', KEYS[1]).ok
if keyType ~= 'none' and keyType ~= 'hash' then
    return {'BROKEN', ''}
end

local function ensureGeneration()
    local generation = redis.call('GET', KEYS[3])
    if not generation then
        generation = ARGV[5]
        redis.call('SET', KEYS[3], generation, 'PX', ARGV[6])
    end
    return generation
end

local data = redis.call('HMGET', KEYS[1], 'value', 'fetchedAtMs')
local value, fetchedAtStr = data[1], data[2]

if not value then
    local acquired = redis.call('SET', KEYS[2], ARGV[3], 'NX', 'PX', ARGV[4])
    if acquired then
        return {'LOAD', ensureGeneration()}
    end
    return {'WAIT', ''}
end

local fetchedAt = tonumber(fetchedAtStr)
if not fetchedAt then
    return {'BROKEN', ''}
end

local now = tonumber(ARGV[1])
if now - fetchedAt < tonumber(ARGV[2]) then
    return {'HIT', value}
end

local acquired = redis.call('SET', KEYS[2], ARGV[3], 'NX', 'PX', ARGV[4])
if acquired then
    return {'STALE_REFRESH', value, ensureGeneration()}
end
return {'HIT', value}
