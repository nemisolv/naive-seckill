-- KEYS[1]=stock, KEYS[2]=purchased-users set | ARGV[1]=userId
-- returns: 1=win, 0=sold out, -1=already purchased, -2=not warmed up
if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then
  return -1
end
local stock = tonumber(redis.call('GET', KEYS[1]))
if stock == nil then
  return -2
end
if stock <= 0 then
  return 0
end
redis.call('DECR', KEYS[1])
redis.call('SADD', KEYS[2], ARGV[1])
return 1