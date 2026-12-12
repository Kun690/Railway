redis.call('DEL', KEYS[1])
local ttl = tonumber(ARGV[1])
local count = 0
for index = 2, #ARGV, 2 do
    redis.call('ZADD', KEYS[1], tonumber(ARGV[index + 1]), ARGV[index])
    count = count + 1
end
if count > 0 then
    redis.call('EXPIRE', KEYS[1], ttl)
end
return count
