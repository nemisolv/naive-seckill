package com.viettel.seckill.service;

import com.viettel.seckill.entity.Product;
import com.viettel.seckill.entity.SeckillOrder;
import com.viettel.seckill.repository.OrderRepository;

import com.viettel.seckill.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

@RequiredArgsConstructor
@Service
@Slf4j
public class SeckillService {
    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;


    @Transactional
    public boolean buy(Long productId, Long userId) {
        // B1: Read stock - a hundred thread read the same old value
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + productId));

        // B2: Check in Java heap -> race window lie on  Step 1 and 3
        if(product.getStock() <=0) {
            return false;
        }

        // B3: Minus stock  in java then UPDATE absolute value down to DB -> UPDATE product SET stock =99   ( lost update)
        product.setStock(product.getStock() - 1);
        productRepository.save(product);

        // B4: Create order
        SeckillOrder order = new SeckillOrder();
        order.setProductId(productId);
        order.setUserId(userId);
        orderRepository.save(order);
        return true;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> status(Long productId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + productId));
        long orders = orderRepository.countByProductId(productId);
        long oversold = Math.max(0, orders - product.getInitialStock());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("product", product.getName());
        result.put("initialStock", product.getInitialStock());
        result.put("currentStock", product.getStock());
        result.put("orderCreated", orders);
        result.put("oversold", oversold);
        result.put("verdict", oversold > 0
        ? "OVERSELL! Ban da lo " + oversold + " don. Neu la hang that, cong ty pha san."
                : "Chua oversell. Ban tai manh hon di");

        return result;
    }

    @Transactional
    public void reset(Long productId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + productId));
        product.setStock(product.getInitialStock());
        productRepository.save(product);
        orderRepository.deleteAllByProductId(productId);
    }

    
}
