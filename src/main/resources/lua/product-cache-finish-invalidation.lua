-- KEYS: invalidators, generation, detail, stock. ARGV: invalidator token.
-- Revoke any values or permits created if Redis restarted during the database transaction.
redis.call('DEL', KEYS[2], KEYS[3], KEYS[4])
return redis.call('SREM', KEYS[1], ARGV[1])
