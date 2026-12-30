CREATE TABLE t_stock (
  sku_id BIGINT NOT NULL, sku_name VARCHAR(128) NOT NULL, total_stock INT NOT NULL, available_stock INT NOT NULL,
  version INT NOT NULL DEFAULT 0, updated_at TIMESTAMP(3) NOT NULL, PRIMARY KEY (sku_id)
);
CREATE TABLE t_stock_reservation (
  id BIGINT NOT NULL, order_no VARCHAR(32) NOT NULL, sku_id BIGINT NOT NULL, qty INT NOT NULL,
  status VARCHAR(20) NOT NULL, created_at TIMESTAMP(3) NOT NULL, updated_at TIMESTAMP(3) NOT NULL,
  PRIMARY KEY (id), CONSTRAINT uk_order_sku UNIQUE (order_no, sku_id)
);
