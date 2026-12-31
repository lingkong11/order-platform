## ADDED Requirements

### Requirement: 用户订单游标分页

系统 SHALL 提供按用户查询订单的游标分页：按 `created_at` 倒序、同一时间按 `id` 倒序返回；响应 SHALL 包含本页订单、下一页游标与是否还有更多；游标 SHALL 不透明（客户端只回传不解析）；`size` 超过 100 SHALL 被截断为 100；非法游标 SHALL 返回参数错误（400）。

#### Scenario: 翻完所有页不重复不遗漏

- GIVEN 某用户有 25 笔订单
- WHEN 用 `size=10` 依次调用游标分页直到 `hasMore=false`
- THEN 共返回 3 页（10 / 10 / 5）
- AND 25 笔订单全部出现且各出现一次，顺序与 `(created_at DESC, id DESC)` 一致

#### Scenario: 首页（无游标）

- GIVEN 请求不带 `cursor`
- WHEN 调用游标分页
- THEN 返回最新的一页订单
- AND `nextCursor` 非空（还有更多时）

#### Scenario: 非法游标

- GIVEN `cursor` 为任意不可解析的字符串
- WHEN 调用游标分页
- THEN 返回参数错误（400）

#### Scenario: 超过最大页大小

- GIVEN `size=1000`
- WHEN 调用游标分页
- THEN 本页最多返回 100 条

#### Scenario: 没有更多数据

- GIVEN 已经是最后一页
- WHEN 调用游标分页
- THEN `hasMore=false` 且 `nextCursor` 为空
