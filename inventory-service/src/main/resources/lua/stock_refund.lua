-- 释放预扣：key 存在则回补，返回回补后的库存；key 不存在返回 -1
if redis.call('exists', KEYS[1]) == 1 then
  return redis.call('incrby', KEYS[1], tonumber(ARGV[1]))
end
return -1
