local now = tonumber(redis.call('TIME')[1])
local window = redis.call('HMGET', KEYS[3], 'begin', 'end')
if not window[1] or now < tonumber(window[1]) or now >= tonumber(window[2]) then return 3 end
if redis.call('HEXISTS', KEYS[2], ARGV[1]) == 1 then return 2 end
if tonumber(redis.call('GET', KEYS[1]) or '0') <= 0 then return 1 end
redis.call('DECR', KEYS[1])
redis.call('HSET', KEYS[2], ARGV[1], ARGV[2])
redis.call('ZADD', KEYS[4], now, ARGV[3])
return 0
