package com.viettel.seckill.controller;

import com.viettel.seckill.service.SeckillService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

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
                                       @RequestParam("userId") Long userId) {
        boolean success = seckillService.buy(productId, userId);
        return Map.of(
                "success", success,
                "message", success ? "Chuc mung, ban da gianh duoc suat!" : "Het hang"
        );
    }

    @GetMapping("/status/{productId}")
    public Map<String, Object> status(@PathVariable("productId") Long productId) {
        return seckillService.status(productId);
    }

    @PostMapping("/reset/{productId}")
    public Map<String, Object> reset(@PathVariable("productId") Long productId) {
        seckillService.reset(productId);
        return Map.of("message", "Da reset stock ve initial_stock va xoa toan bo order");
    }
}
