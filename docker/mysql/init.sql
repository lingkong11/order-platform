CREATE DATABASE IF NOT EXISTS order_platform DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE order_platform;

-- ============================================================
-- 订单域
-- ============================================================
CREATE TABLE IF NOT EXISTS t_order (
  id           BIGINT       NOT NULL COMMENT '主键（雪花 ID）',
  order_no     VARCHAR(32)  NOT NULL COMMENT '订单号',
  user_id      BIGINT       NOT NULL COMMENT '用户 ID',
  total_amount BIGINT       NOT NULL COMMENT '应付金额（分）= 原价 - 优惠（即支付金额）',
  original_amount BIGINT    NOT NULL DEFAULT 0 COMMENT '原价总额（分，优惠前）',
  discount_amount BIGINT    NOT NULL DEFAULT 0 COMMENT '总优惠金额（分）',
  user_coupon_id  BIGINT             COMMENT '使用的用户券 ID',
  refunded_amount BIGINT    NOT NULL DEFAULT 0 COMMENT '已退款金额（分）',
  status       VARCHAR(20)  NOT NULL COMMENT 'CREATED / PENDING_PAYMENT / PAID / SHIPPED / COMPLETED / CANCELLED / REFUNDED',
  expire_at    DATETIME(3)  NOT NULL COMMENT '支付截止时间',
  created_at   DATETIME(3)  NOT NULL,
  updated_at   DATETIME(3)  NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_no (order_no),
  KEY idx_user_created (user_id, created_at DESC, id DESC),
  KEY idx_status_expire (status, expire_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '订单主表';

CREATE TABLE IF NOT EXISTS t_order_item (
  id        BIGINT       NOT NULL COMMENT '主键（雪花 ID）',
  order_no  VARCHAR(32)  NOT NULL,
  sku_id    BIGINT       NOT NULL,
  sku_name  VARCHAR(128) NOT NULL,
  price     BIGINT       NOT NULL COMMENT '单价（分）',
  qty       INT          NOT NULL,
  discount_amount BIGINT NOT NULL DEFAULT 0 COMMENT '分摊到本行的优惠（分）',
  PRIMARY KEY (id),
  KEY idx_order_no (order_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '订单明细';

-- 归档表（M7）：终态且超过保留期的订单由 OrderArchiveJob 从主表搬入，结构与主表一致 + archived_at
CREATE TABLE IF NOT EXISTS t_order_archive (
  id           BIGINT       NOT NULL,
  order_no     VARCHAR(32)  NOT NULL,
  user_id      BIGINT       NOT NULL,
  total_amount BIGINT       NOT NULL,
  original_amount BIGINT    NOT NULL DEFAULT 0,
  discount_amount BIGINT    NOT NULL DEFAULT 0,
  user_coupon_id  BIGINT,
  refunded_amount BIGINT    NOT NULL DEFAULT 0,
  status       VARCHAR(20)  NOT NULL,
  expire_at    DATETIME(3)  NOT NULL,
  created_at   DATETIME(3)  NOT NULL,
  updated_at   DATETIME(3)  NOT NULL,
  archived_at  DATETIME(3)  NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_archive_no (order_no),
  KEY idx_order_archive_user (user_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '订单归档表';

CREATE TABLE IF NOT EXISTS t_order_item_archive (
  id        BIGINT       NOT NULL,
  order_no  VARCHAR(32)  NOT NULL,
  sku_id    BIGINT       NOT NULL,
  sku_name  VARCHAR(128) NOT NULL,
  price     BIGINT       NOT NULL,
  qty       INT          NOT NULL,
  discount_amount BIGINT NOT NULL DEFAULT 0,
  archived_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_order_item_archive_no (order_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '订单明细归档表';


-- ============================================================
-- 库存域
-- ============================================================
CREATE TABLE IF NOT EXISTS t_stock (
  sku_id          BIGINT       NOT NULL,
  sku_name        VARCHAR(128) NOT NULL,
  total_stock     INT          NOT NULL COMMENT '总库存',
  available_stock INT          NOT NULL COMMENT '可用库存（单行模式；分桶模式下仅作初始总量，实际以 t_stock_bucket 之和为准）',
  bucket_count    INT          NOT NULL DEFAULT 0 COMMENT '分桶数：0=单行模式，>0=分桶模式',
  version         INT          NOT NULL DEFAULT 0,
  updated_at      DATETIME(3)  NOT NULL,
  PRIMARY KEY (sku_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '库存';

CREATE TABLE IF NOT EXISTS t_stock_reservation (
  id         BIGINT      NOT NULL COMMENT '主键（雪花 ID）',
  order_no   VARCHAR(32) NOT NULL,
  sku_id     BIGINT      NOT NULL,
  qty        INT         NOT NULL,
  bucket_no  INT                  COMMENT '命中的桶号（分桶模式）；单行模式为 NULL',
  status     VARCHAR(20) NOT NULL COMMENT 'RESERVED / CONFIRMED / RELEASED',
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_sku (order_no, sku_id),
  KEY idx_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '库存预扣流水';

CREATE TABLE IF NOT EXISTS t_stock_bucket (
  sku_id          BIGINT NOT NULL,
  bucket_no       INT    NOT NULL,
  available_stock INT    NOT NULL COMMENT '该桶可用库存',
  PRIMARY KEY (sku_id, bucket_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '热点库存分桶';

CREATE TABLE IF NOT EXISTS t_reconcile_diff (
  id         BIGINT      NOT NULL,
  biz_type   VARCHAR(32) NOT NULL COMMENT 'STOCK',
  biz_id     VARCHAR(64) NOT NULL COMMENT '业务键（如 sku_id）',
  expected   BIGINT      NOT NULL COMMENT '数据库（权威）值',
  actual     BIGINT      NOT NULL COMMENT '缓存/下游实际值',
  diff       BIGINT      NOT NULL COMMENT 'expected - actual',
  status     VARCHAR(16) NOT NULL COMMENT 'OPEN / RESOLVED',
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_type_biz (biz_type, biz_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '对账差异';

-- ============================================================
-- 支付域
-- ============================================================
CREATE TABLE IF NOT EXISTS t_payment (
  id         BIGINT      NOT NULL COMMENT '主键（雪花 ID）',
  pay_no     VARCHAR(32) NOT NULL COMMENT '支付单号',
  order_no   VARCHAR(32) NOT NULL,
  amount     BIGINT      NOT NULL COMMENT '金额（分）',
  status     VARCHAR(20) NOT NULL COMMENT 'INIT / SUCCESS / FAILED',
  refunded_amount BIGINT NOT NULL DEFAULT 0 COMMENT '已退款金额（分）',
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_pay_no (pay_no),
  KEY idx_order_no (order_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '支付单';

CREATE TABLE IF NOT EXISTS t_refund (
  id         BIGINT       NOT NULL,
  refund_no  VARCHAR(32)  NOT NULL COMMENT '退款单号',
  pay_no     VARCHAR(32)  NOT NULL,
  order_no   VARCHAR(32)  NOT NULL,
  amount     BIGINT       NOT NULL COMMENT '退款金额（分）',
  status     VARCHAR(20)  NOT NULL COMMENT 'INIT / SUCCESS / FAILED',
  idem_key   VARCHAR(64)  NOT NULL COMMENT '幂等键（Idempotency-Key，未传时为 refund_no）',
  reason     VARCHAR(255),
  created_at DATETIME(3)  NOT NULL,
  updated_at DATETIME(3)  NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_refund_no (refund_no),
  UNIQUE KEY uk_pay_idem (pay_no, idem_key),
  KEY idx_order_no (order_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '退款单';

-- ============================================================
-- 可靠性基础设施（outbox / 消费幂等 / 幂等键）
-- ============================================================
CREATE TABLE IF NOT EXISTS t_outbox (
  id            BIGINT      NOT NULL AUTO_INCREMENT,
  message_id    VARCHAR(64) NOT NULL,
  topic         VARCHAR(64) NOT NULL,
  payload       TEXT        NOT NULL,
  status        VARCHAR(20) NOT NULL COMMENT 'PENDING / SENT / DEAD',
  retry_count   INT         NOT NULL DEFAULT 0,
  next_retry_at DATETIME(3) NOT NULL,
  created_at    DATETIME(3) NOT NULL,
  updated_at    DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_message_id (message_id),
  KEY idx_status_next (status, next_retry_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '本地消息表';

CREATE TABLE IF NOT EXISTS t_consumed_message (
  message_id  VARCHAR(64) NOT NULL,
  topic       VARCHAR(64) NOT NULL,
  consumed_at DATETIME(3) NOT NULL,
  PRIMARY KEY (message_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '消费幂等表';

CREATE TABLE IF NOT EXISTS t_idempotent (
  idem_key   VARCHAR(64) NOT NULL COMMENT 'Idempotency-Key',
  biz_type   VARCHAR(32) NOT NULL,
  result_ref VARCHAR(64)          COMMENT '结果引用（如订单号）',
  created_at DATETIME(3) NOT NULL,
  PRIMARY KEY (idem_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '幂等记录表';

CREATE TABLE IF NOT EXISTS t_order_status_log (
  id          BIGINT      NOT NULL,
  order_no    VARCHAR(32) NOT NULL,
  from_status VARCHAR(24)          COMMENT '变更前状态；首次创建时为 NULL',
  to_status   VARCHAR(24) NOT NULL,
  reason      VARCHAR(32) NOT NULL COMMENT 'CREATE / PAYMENT / USER_CANCEL / TIMEOUT',
  created_at  DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_order_no_time (order_no, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '订单状态流水';

-- ============================================================
-- 优惠券
-- ============================================================
CREATE TABLE IF NOT EXISTS t_coupon (
  coupon_id  BIGINT      NOT NULL,
  name       VARCHAR(64) NOT NULL,
  amount     BIGINT      NOT NULL COMMENT '面额（分）',
  threshold  BIGINT      NOT NULL COMMENT '使用门槛（分）',
  created_at DATETIME(3) NOT NULL,
  PRIMARY KEY (coupon_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '优惠券模板';

CREATE TABLE IF NOT EXISTS t_user_coupon (
  id            BIGINT      NOT NULL,
  coupon_id     BIGINT      NOT NULL,
  user_id       BIGINT      NOT NULL,
  amount        BIGINT      NOT NULL COMMENT '面额（分）',
  threshold     BIGINT      NOT NULL COMMENT '使用门槛（分）',
  status        VARCHAR(16) NOT NULL COMMENT 'UNUSED / USED',
  used_order_no VARCHAR(32)          COMMENT '核销订单号',
  used_at       DATETIME(3),
  expire_at     DATETIME(3) NOT NULL,
  created_at    DATETIME(3) NOT NULL,
  updated_at    DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_user_status (user_id, status),
  KEY idx_used_order (used_order_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户优惠券';

-- ============================================================
-- 演示种子数据
-- ============================================================
INSERT IGNORE INTO t_stock (sku_id, sku_name, total_stock, available_stock, bucket_count, version, updated_at) VALUES
  (1001, 'iPhone 16 128G', 100, 100, 4, 0, NOW(3)),
  (1002, 'AirPods Pro 2', 200, 200, 0, 0, NOW(3)),
  (1003, 'MacBook Air M4', 50, 50, 0, 0, NOW(3));

INSERT IGNORE INTO t_coupon (coupon_id, name, amount, threshold, created_at) VALUES
  (2001, '满 200000 减 20000', 20000, 200000, NOW(3)),
  (2002, '满 100000 减 10000', 10000, 100000, NOW(3));

INSERT IGNORE INTO t_user_coupon (id, coupon_id, user_id, amount, threshold, status, expire_at, created_at, updated_at) VALUES
  (9001, 2001, 1001, 20000, 200000, 'UNUSED', DATE_ADD(NOW(3), INTERVAL 30 DAY), NOW(3), NOW(3)),
  (9002, 2002, 1001, 10000, 100000, 'UNUSED', DATE_ADD(NOW(3), INTERVAL 30 DAY), NOW(3), NOW(3));

-- SKU 1001 开启 4 桶：4 × 25 = 100（enable bucket: bucket_count>0 且每桶一行）
INSERT IGNORE INTO t_stock_bucket (sku_id, bucket_no, available_stock) VALUES
  (1001, 0, 25), (1001, 1, 25), (1001, 2, 25), (1001, 3, 25);