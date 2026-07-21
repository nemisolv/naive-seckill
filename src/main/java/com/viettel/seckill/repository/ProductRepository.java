package com.viettel.seckill.repository;

import com.viettel.seckill.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductRepository extends JpaRepository<Product, Long> {
}
