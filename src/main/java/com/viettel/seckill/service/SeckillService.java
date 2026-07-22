package com.viettel.seckill.service;

import com.viettel.seckill.config.MqConfig;
import com.viettel.seckill.entity.Product;
import com.viettel.seckill.entity.SeckillOrder;
import com.viettel.seckill.exception.SoldOutException;
import com.viettel.seckill.mq.OrderMessage;
import com.viettel.seckill.repository.OrderRepository;

import com.viettel.seckill.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RequiredArgsConstructor
@Service
@Slf4j
public class SeckillService {
    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> seckillScript;
    private final RabbitTemplate rabbitTemplate;


    @Transactional
    public boolean buy(Long productId, Long userId) {
        // B1: read stock — pool-size threads, same stale value
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + productId));

        // B2: check in Java heap -> race window between B1 and B3
        if(product.getStock() <=0) {
            return false;
        }

        // B3: decrement in Java, absolute UPDATE to DB -> lost update
        product.setStock(product.getStock() - 1);
        productRepository.save(product);

        // B4: create order
        createOrder(productId, userId);
        return true;
    }


    @Transactional
    public boolean buyWithPessimisticLock(Long productId, Long userId) {
        Product product = productRepository.findByIdForUpdate(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found"));
        if (product.getStock() <= 0) {
            return false;
        }
        product.setStock(product.getStock() - 1);
        createOrder(productId, userId);
        return true;
    }

    /** tier 2B: check-and-deduct merged into one UPDATE — atomic via DB constraint */
    @Transactional
    public boolean buyWithAtomicUpdate(Long productId, Long userId) {
        int updated = productRepository.deductStock(productId);
        if (updated == 0) {
            return false;   // sold out, no lock cost
        }
        createOrder(productId, userId);
        return true;
    }


    @Transactional
    public boolean buyAtomicV2(Long productId, Long userId) {
        createOrder(productId, userId);          // cold row, no contention
        int updated = productRepository.deductStock(productId);  // hot row, right before commit
        if (updated == 0) {
            throw new SoldOutException("Sold out");        // RuntimeException -> rollback includes the INSERT
        }
        return true;
    }









    private void createOrder(Long productId, Long userId) {
        SeckillOrder order = new SeckillOrder();
        order.setProductId(productId);
        order.setUserId(userId);
        orderRepository.save(order);
    }



    // Redis

    // hash tag {id}: both keys share a slot — Redis Cluster CROSSSLOT-safe
    private String stockKey(Long id) { return "seckill:{" + id + "}:stock"; }
    private String usersKey(Long id) { return "seckill:{" + id + "}:users"; }

    public void warmUp(Long productId) {
        Product p = productRepository.findById(productId).orElseThrow();
        redis.delete(usersKey(productId));
        redis.opsForValue().set(stockKey(productId), String.valueOf(p.getStock()));
    }

    /** Redis gate — intentionally not @Transactional: no holding a DB connection while waiting on Redis */
    public long tryRedisDeduct(Long productId, Long userId) {
        Long r = redis.execute(seckillScript,
                List.of(stockKey(productId), usersKey(productId)),
                String.valueOf(userId));
        return r == null ? -2 : r;
    }

    /** compensating rollback: DB failure after Redis decrement */
    public void rollbackRedis(Long productId, Long userId) {
        redis.opsForValue().increment(stockKey(productId));
        redis.opsForSet().remove(usersKey(productId), String.valueOf(userId));
    }

    /**
     * tier 3: Redis gate for win/lose, no DB access on the request path.
     * win -> publish to RabbitMQ, respond immediately; async DB write via consumer.
     * throughput ceiling: Redis + Tomcat + MQ publish, no more MySQL row-lock.
     */
    public boolean buyWithMq(Long productId, Long userId) {
        long gate = tryRedisDeduct(productId, userId);
        if (gate == -2) throw new IllegalStateException("Chua warm-up: POST /api/warmup/" + productId);
        if (gate != 1) return false;   // 0 = sold out, -1 = already purchased

        try {
            rabbitTemplate.convertAndSend(MqConfig.ORDER_QUEUE, new OrderMessage(productId, userId));
        } catch (RuntimeException ex) {
            rollbackRedis(productId, userId);
            log.error("MQ publish failed, rolled back Redis. productId={} userId={}", productId, userId, ex);
            throw ex;
        }
        return true;
    }

    /** actual DB write, called by the consumer — off the client response path */
    @Transactional
    public void confirmOrder(Long productId, Long userId) {
        int updated = productRepository.deductStock(productId);
        if (updated == 0) {
            // Redis/DB mismatch — Redis win but DB out of stock: check warm-up/rollback flow
            log.error("MISMATCH: Redis cho qua nhung DB het hang. productId={} userId={}", productId, userId);
            return;
        }
        createOrder(productId, userId);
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
