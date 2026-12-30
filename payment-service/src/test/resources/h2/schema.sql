CREATE TABLE t_payment (
  id BIGINT NOT NULL, pay_no VARCHAR(32) NOT NULL, order_no VARCHAR(32) NOT NULL, amount BIGINT NOT NULL,
  status VARCHAR(20) NOT NULL, created_at TIMESTAMP(3) NOT NULL, updated_at TIMESTAMP(3) NOT NULL,
  PRIMARY KEY (id), CONSTRAINT uk_pay_no UNIQUE (pay_no)
);
CREATE TABLE t_outbox (
  id BIGINT AUTO_INCREMENT NOT NULL, message_id VARCHAR(64) NOT NULL, topic VARCHAR(64) NOT NULL, payload CLOB NOT NULL,
  status VARCHAR(20) NOT NULL, retry_count INT NOT NULL DEFAULT 0, next_retry_at TIMESTAMP(3) NOT NULL,
  created_at TIMESTAMP(3) NOT NULL, updated_at TIMESTAMP(3) NOT NULL, PRIMARY KEY (id), CONSTRAINT uk_message_id UNIQUE (message_id)
);
