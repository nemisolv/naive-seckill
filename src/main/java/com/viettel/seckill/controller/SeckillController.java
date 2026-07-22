package com.viettel.seckill.controller;

import com.viettel.seckill.service.SeckillService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class SeckillController {

    private final SeckillService seckillService;

    public SeckillController(SeckillService seckillService) {
        this.seckillService = seckillService;
    }

    @PostMapping("/seckill/{productId}")
    public Map<String, Object> seckill(@PathVariable("productId") Long productId,
                                       @RequestParam("userId") Long userId,
                                       @RequestParam(value = "mode", defaultValue = "naive") String mode) {
        boolean success = switch (mode) {
            case "naive"  -> seckillService.buy(productId, userId);
            case "lock"   -> seckillService.buyWithPessimisticLock(productId, userId);
            case "atomic" -> seckillService.buyWithAtomicUpdate(productId, userId);
            case "mq" -> seckillService.buyWithMq(productId, userId);
            case "redis" -> {
                long gate = seckillService.tryRedisDeduct(productId, userId);
                if (gate == -2) throw new IllegalStateException("Chua warm-up: POST /api/warmup/" + productId);
                if (gate != 1) yield false;              // 0 = sold out, -1 = already purchased
                boolean confirmed = false;
                try {
                    confirmed = seckillService.buyWithAtomicUpdate(productId, userId);  // last line of defense
                } catch (RuntimeException e) {
                    seckillService.rollbackRedis(productId, userId);
                    throw e;
                }
                if (!confirmed) {
                    seckillService.rollbackRedis(productId, userId);
                }
                yield confirmed;
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported mode: " + mode);
        };
        if ("mq".equals(mode)) {
            return Map.of("success", success,
                    "message", success ? "Da ghi nhan, dang xu ly..." : "Het hang");
        }
        return Map.of("success", success,
                "message", success ? "Chuc mung!" : "Het hang");
    }

    @GetMapping("/status/{productId}")
    public Map<String, Object> status(@PathVariable("productId") Long productId) {
        return seckillService.status(productId);
    }


    @PostMapping("/warmup/{productId}")
    public Map<String, Object> warmup(@PathVariable("productId") Long productId) {
        seckillService.warmUp(productId);
        return Map.of("message", "Da nap ton kho vao Redis");
    }


    @PostMapping("/reset/{productId}")
    public Map<String, Object> reset(@PathVariable("productId") Long productId) {
        seckillService.reset(productId);
        return Map.of("message", "Da reset stock ve initial_stock va xoa toan bo order");
    }
}
