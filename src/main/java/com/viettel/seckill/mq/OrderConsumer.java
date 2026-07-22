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

    // no catch here: exceptions propagate -> requeue=false -> DLX/DLQ for inspection
    @RabbitListener(queues = MqConfig.ORDER_QUEUE, concurrency = "10-30")
    public void onOrder(OrderMessage message) {
        seckillService.confirmOrder(message.productId(), message.userId());
    }
}
