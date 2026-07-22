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
        // Route through atomic stock-decrement strategy instead of in-memory check
        int updated = productRepository.deductStock(productId);
        if (updated == 0) {
            return false;   // sold out - atomic decrement failed
        }
        // Create order only after successful atomic decrement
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

    private String saleStateKey(Long id) { return "seckill:{" + id + "}:state"; }

    public void warmUp(Long productId) {
        // Prevent warmup during active sales or when MQ/order processing is in flight
        String state = redis.opsForValue().get(saleStateKey(productId));
        if ("ACTIVE".equals(state)) {
            throw new IllegalStateException("Cannot warm-up during active sale. Stop the sale first or wait for it to complete.");
        }

        Product p = productRepository.findById(productId).orElseThrow();
        redis.delete(usersKey(productId));
        redis.opsForValue().set(stockKey(productId), String.valueOf(p.getStock()));
        redis.opsForValue().set(saleStateKey(productId), "READY");
    }

    /**
     * Internal Redis gate — not a standalone purchase entry point.
     * Must be followed by order creation/persistence. Intentionally not @Transactional:
     * no holding a DB connection while waiting on Redis.
     * Package-private to prevent direct external calls without order creation.
     */
    long tryRedisDeduct(Long productId, Long userId) {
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
     * win -> publish to RabbitMQ with broker confirmation, respond immediately; async DB write via consumer.
     * throughput ceiling: Redis + Tomcat + MQ publish, no more MySQL row-lock.
     */
    public boolean buyWithMq(Long productId, Long userId) {
        // Mark sale as ACTIVE on first purchase attempt
        redis.opsForValue().setIfAbsent(saleStateKey(productId), "ACTIVE");

        long gate = tryRedisDeduct(productId, userId);
        if (gate == -2) throw new IllegalStateException("Chua warm-up: POST /api/warmup/" + productId);
        if (gate != 1) return false;   // 0 = sold out, -1 = already purchased

        try {
            // Use invoke with CorrelationData for synchronous publisher confirmation
            rabbitTemplate.invoke(operations -> {
                operations.convertAndSend(MqConfig.ORDER_QUEUE, new OrderMessage(productId, userId));
                // Wait for broker ack (blocking until confirmed or nacked)
                boolean confirmed = operations.waitForConfirms(5000); // 5s timeout
                if (!confirmed) {
                    throw new RuntimeException("Broker nack or confirmation timeout");
                }
                return true;
            });
        } catch (Exception ex) {
            rollbackRedis(productId, userId);
            log.error("MQ publish failed or not confirmed, rolled back Redis. productId={} userId={}", productId, userId, ex);
            throw new RuntimeException("MQ publish failed", ex);
        }
        return true;
    }

    /** actual DB write, called by the consumer — off the client response path */
    @Transactional
    public void confirmOrder(Long productId, Long userId) {
        int updated = productRepository.deductStock(productId);
        if (updated == 0) {
            // Redis/DB mismatch — Redis win but DB out of stock: compensate by rolling back Redis
            log.error("MISMATCH: Redis cho qua nhung DB het hang. Compensating rollback. productId={} userId={}", productId, userId);
            rollbackRedis(productId, userId);
            throw new IllegalStateException("DB stock exhausted despite Redis acceptance - compensating transaction failed");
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

        // Clear Redis state atomically with DB reset
        redis.delete(stockKey(productId));
        redis.delete(usersKey(productId));
        redis.delete(saleStateKey(productId));
    }

    
}
