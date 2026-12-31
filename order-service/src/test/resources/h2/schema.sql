CREATE TABLE t_order (
  id BIGINT NOT NULL, order_no VARCHAR(32) NOT NULL, user_id BIGINT NOT NULL, total_amount BIGINT NOT NULL, original_amount BIGINT NOT NULL DEFAULT 0, discount_amount BIGINT NOT NULL DEFAULT 0, user_coupon_id BIGINT, refunded_amount BIGINT NOT NULL DEFAULT 0,
  status VARCHAR(24) NOT NULL, expire_at TIMESTAMP(3) NOT NULL, created_at TIMESTAMP(3) NOT NULL, updated_at TIMESTAMP(3) NOT NULL,
  PRIMARY KEY (id), CONSTRAINT uk_order_no UNIQUE (order_no)
);
CREATE INDEX idx_order_user_created ON t_order (user_id, created_at, id);
CREATE TABLE t_order_item (
  id BIGINT NOT NULL, order_no VARCHAR(32) NOT NULL, sku_id BIGINT NOT NULL, sku_name VARCHAR(128) NOT NULL,
  price BIGINT NOT NULL, qty INT NOT NULL, discount_amount BIGINT NOT NULL DEFAULT 0, PRIMARY KEY (id)
);
CREATE TABLE t_order_status_log (
  id BIGINT NOT NULL, order_no VARCHAR(32) NOT NULL, from_status VARCHAR(24), to_status VARCHAR(24) NOT NULL,
  reason VARCHAR(32) NOT NULL, created_at TIMESTAMP(3) NOT NULL, PRIMARY KEY (id)
);
CREATE TABLE t_idempotent (
  idem_key VARCHAR(64) NOT NULL, biz_type VARCHAR(32) NOT NULL, result_ref VARCHAR(64), created_at TIMESTAMP(3) NOT NULL,
  PRIMARY KEY (idem_key)
);
CREATE TABLE t_outbox (
  id BIGINT AUTO_INCREMENT NOT NULL, message_id VARCHAR(64) NOT NULL, topic VARCHAR(64) NOT NULL, payload CLOB NOT NULL,
  status VARCHAR(20) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP(3) NOT NULL,
  created_at TIMESTAMP(3) NOT NULL, updated_at TIMESTAMP(3) NOT NULL, PRIMARY KEY (id), CONSTRAINT uk_message_id UNIQUE (message_id)
);
CREATE TABLE t_user_coupon (
  id BIGINT NOT NULL, coupon_id BIGINT NOT NULL, user_id BIGINT NOT NULL, amount BIGINT NOT NULL, threshold BIGINT NOT NULL,
  status VARCHAR(16) NOT NULL, used_order_no VARCHAR(32), used_at TIMESTAMP(3), expire_at TIMESTAMP(3) NOT NULL,
  created_at TIMESTAMP(3) NOT NULL, updated_at TIMESTAMP(3) NOT NULL, PRIMARY KEY (id)
);
CREATE TABLE t_consumed_message (
  message_id VARCHAR(64) NOT NULL, topic VARCHAR(64) NOT NULL, consumed_at TIMESTAMP(3) NOT NULL, PRIMARY KEY (message_id)
);
CREATE TABLE t_order_archive (
  id BIGINT NOT NULL, order_no VARCHAR(32) NOT NULL, user_id BIGINT NOT NULL, total_amount BIGINT NOT NULL,
  original_amount BIGINT NOT NULL DEFAULT 0, discount_amount BIGINT NOT NULL DEFAULT 0, user_coupon_id BIGINT,
  refunded_amount BIGINT NOT NULL DEFAULT 0, status VARCHAR(24) NOT NULL, expire_at TIMESTAMP(3) NOT NULL,
  created_at TIMESTAMP(3) NOT NULL, updated_at TIMESTAMP(3) NOT NULL, archived_at TIMESTAMP(3) NOT NULL,
  PRIMARY KEY (id), CONSTRAINT uk_order_archive_no UNIQUE (order_no)
);
CREATE TABLE t_order_item_archive (
  id BIGINT NOT NULL, order_no VARCHAR(32) NOT NULL, sku_id BIGINT NOT NULL, sku_name VARCHAR(128) NOT NULL,
  price BIGINT NOT NULL, qty INT NOT NULL, discount_amount BIGINT NOT NULL DEFAULT 0, archived_at TIMESTAMP(3) NOT NULL,
  PRIMARY KEY (id)
);
