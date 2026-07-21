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
    KEY idx_product_id (product_id)
) ENGINE = InnoDB;

-- 100 suất hàng cho flash sale
INSERT INTO product (id, name, stock, initial_stock)
VALUES (1, 'iPhone 17 Pro - Flash Sale 0d', 100, 100);
