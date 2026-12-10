-- KEYS: invalidators, generation, detail, stock. ARGV: invalidator token.
redis.call('SADD', KEYS[1], ARGV[1])
redis.call('DEL', KEYS[2], KEYS[3], KEYS[4])
return 1
