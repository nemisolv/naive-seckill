package com.viettel.seckill.mq;

import java.io.Serializable;

/** seckill.order payload, published after Redis gate win — async DB write, decoupled from request path */
public record OrderMessage(Long productId, Long userId) implements Serializable {
}
