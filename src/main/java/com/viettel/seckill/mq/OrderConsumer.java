package com.viettel.seckill.mq;

import com.viettel.seckill.config.MqConfig;
import com.viettel.seckill.service.SeckillService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class OrderConsumer {

    private final SeckillService seckillService;

    // Exceptions propagate -> retry with backoff -> terminal failure goes to DLX/DLQ
    @RabbitListener(queues = MqConfig.ORDER_QUEUE, concurrency = "10-30")
    public void onOrder(OrderMessage message) {
        try {
            seckillService.confirmOrder(message.productId(), message.userId());
        } catch (Exception e) {
            // Log and rethrow - retry mechanism will handle it, then DLQ after max attempts
            log.error("Order confirmation failed for productId={} userId={}, will retry or DLQ",
                     message.productId(), message.userId(), e);
            throw e;
        }
    }
}
