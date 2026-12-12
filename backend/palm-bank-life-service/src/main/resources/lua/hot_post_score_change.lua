local member = ARGV[1]
local delta = tonumber(ARGV[2])

local function update_score(key, ttl)
    local score = tonumber(redis.call('ZINCRBY', key, delta, member))
    if score <= 0.000000001 then
        redis.call('ZREM', key, member)
    else
        redis.call('EXPIRE', key, ttl)
    end
end

update_score(KEYS[1], tonumber(ARGV[3]))
update_score(KEYS[2], tonumber(ARGV[4]))
return 1
