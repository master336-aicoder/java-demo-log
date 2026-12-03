package com.demo.log.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;

/** 模拟真实业务：展示了参数占位符、WARN、以及带异常栈的 ERROR。 */
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    public void create(Order order) {
        log.info("创建订单开始, orderId={}, amount={}", order.id(), order.amount());
        log.debug("订单明细, sku={}, amount={}", order.sku(), order.amount());
        log.info("库存扣减成功, sku={}, orderId={}", order.sku(), order.id());
        log.warn("支付渠道响应慢, orderId={}, costMs={}", order.id(), 1200);
    }

    public void fail(Order order) {
        try {
            throw new IllegalStateException("库存不足: " + order.sku());
        } catch (RuntimeException e) {
            log.error("创建订单失败, orderId={}", order.id(), e);
        }
    }

    public static Order sample() {
        return new Order(1001L, "SKU-2026-DEMO", new BigDecimal("299.00"));
    }
}
