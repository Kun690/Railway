local status_event_id = redis.call('HGET', KEYS[3], 'eventId')
local status_activity_id = redis.call('HGET', KEYS[3], 'activityId')
local status_user_id = redis.call('HGET', KEYS[3], 'userId')

if not status_event_id or status_event_id ~= ARGV[1]
        or status_activity_id ~= ARGV[2] or status_user_id ~= ARGV[3] then
    return 1
end

if redis.call('HGET', KEYS[3], 'compensated') == '1' then
    return 2
end
if redis.call('HGET', KEYS[3], 'status') ~= 'PROCESSING' then
    return 1
end

if redis.call('SREM', KEYS[2], ARGV[3]) == 1 then
    redis.call('INCR', KEYS[1])
end
redis.call('HMSET', KEYS[3],
        'status', 'FAILED',
        'failReason', ARGV[4],
        'compensated', '1')
return 0
