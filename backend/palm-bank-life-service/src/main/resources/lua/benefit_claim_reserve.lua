local meta_json = redis.call('GET', KEYS[3])
if not meta_json then
    return 1
end

local meta_ok, meta = pcall(cjson.decode, meta_json)
if not meta_ok or not meta['status'] or tonumber(meta['status']) ~= 1
        or not meta['beginTimeMillis'] or not meta['endTimeMillis'] then
    return 1
end

local now_millis = tonumber(ARGV[2])
if now_millis < tonumber(meta['beginTimeMillis']) then
    return 2
end
if now_millis >= tonumber(meta['endTimeMillis']) then
    return 3
end

if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then
    return 5
end

local stock = tonumber(redis.call('GET', KEYS[1]))
if not stock then
    return 1
end
if stock <= 0 then
    return 4
end

redis.call('DECR', KEYS[1])
redis.call('SADD', KEYS[2], ARGV[1])

local stock_ttl_millis = redis.call('PTTL', KEYS[1])
if stock_ttl_millis > 0 then
    redis.call('PEXPIRE', KEYS[2], stock_ttl_millis)
end

redis.call('HMSET', KEYS[4],
        'status', 'PROCESSING',
        'activityId', ARGV[4],
        'userId', ARGV[1],
        'eventId', ARGV[3],
        'requestedAtMillis', ARGV[2])
if ARGV[6] and ARGV[6] ~= '' then
    redis.call('HSET', KEYS[4], 'envelope', ARGV[6])
end
redis.call('EXPIRE', KEYS[4], tonumber(ARGV[5]))
redis.call('HSET', KEYS[5], ARGV[1], ARGV[3])
redis.call('EXPIRE', KEYS[5], tonumber(ARGV[5]))

return 0
