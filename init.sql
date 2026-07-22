CREATE TABLE IF NOT EXISTS product (
    id            BIGINT PRIMARY KEY AUTO_INCREMENT,
    name          VARCHAR(100) NOT NULL,
    stock         INT NOT NULL,
    initial_stock INT NOT NULL
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS seckill_order (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    product_id  BIGINT NOT NULL,
    user_id     BIGINT NOT NULL,
    create_time DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_product_id (product_id),
    UNIQUE KEY uk_user_product (user_id, product_id) -- DB-level duplicate-purchase guard
) ENGINE = InnoDB;

-- flash sale stock: 100 units
INSERT INTO product (id, name, stock, initial_stock)
VALUES (1, 'iPhone 17 Pro - Flash Sale 0d', 100, 100);

-- Migration: resolve duplicates and ensure unique index exists (idempotent)
-- Step 1: deduplicate existing rows, keeping earliest (lowest id) per (user_id, product_id)
DELETE o1 FROM seckill_order o1
INNER JOIN seckill_order o2
  ON o1.user_id = o2.user_id
  AND o1.product_id = o2.product_id
  AND o1.id > o2.id;

-- Step 2: ensure unique index exists (CREATE IF NOT EXISTS for indexes not supported, check via procedure)
SET @index_exists = (
  SELECT COUNT(*)
  FROM information_schema.STATISTICS
  WHERE table_schema = DATABASE()
    AND table_name = 'seckill_order'
    AND index_name = 'uk_user_product'
);

SET @sql = IF(@index_exists = 0,
  'ALTER TABLE seckill_order ADD UNIQUE KEY uk_user_product (user_id, product_id)',
  'SELECT "Index uk_user_product already exists" AS Info');

PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;