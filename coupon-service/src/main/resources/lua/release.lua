redis.call('ZREM', KEYS[3], ARGV[3])
if redis.call('HGET', KEYS[2], ARGV[2]) ~= ARGV[1] then return 0 end
redis.call('HDEL', KEYS[2], ARGV[2])
redis.call('INCR', KEYS[1])
return 1
