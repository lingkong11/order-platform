-- 原子预扣：存在且库存足够则扣减并返回 1；库存不足返回 0；key 不存在返回 -1（由调用方降级为纯 DB 校验）
local stock = tonumber(redis.call('get', KEYS[1]))
if stock == nil then
  return -1
end
local qty = tonumber(ARGV[1])
if stock < qty then
  return 0
end
redis.call('decrby', KEYS[1], qty)
return 1
