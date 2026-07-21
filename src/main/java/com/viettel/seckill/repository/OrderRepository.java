package com.viettel.seckill.repository;

import com.viettel.seckill.entity.SeckillOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<SeckillOrder, Long> {


    long countByProductId(Long productId);

    @Modifying
    @Query("DELETE FROM SeckillOrder o WHERE o.productId = :productId")
    void deleteAllByProductId(@Param("productId") Long productId);
}
