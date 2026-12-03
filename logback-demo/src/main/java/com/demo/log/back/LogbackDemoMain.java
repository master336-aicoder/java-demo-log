package com.demo.log.back;

import com.demo.log.common.MdcAwareExecutor;
import com.demo.log.common.MdcUtils;
import com.demo.log.common.Order;
import com.demo.log.common.OrderService;
import com.demo.log.common.TraceIdGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.concurrent.TimeUnit;

/** 运行：java -cp ... com.demo.log.back.LogbackDemoMain */
public class LogbackDemoMain {

    private static final Logger log = LoggerFactory.getLogger(LogbackDemoMain.class);

    public static void main(String[] args) throws Exception {
        String traceId = TraceIdGenerator.next();
        MdcUtils.startTrace(traceId);
        MdcUtils.put(MdcUtils.USER_ID, "U-10086");
        log.info("=== Logback 演示开始, traceId={} ===", traceId);

        OrderService service = new OrderService();
        service.create(OrderService.sample());
        service.fail(new Order(1002L, "SKU-OUT", BigDecimal.ZERO));

        MdcAwareExecutor pool = MdcAwareExecutor.fixed(2, "logback-pool");
        pool.submit(() -> log.info("异步任务日志：traceId 通过 MDC 自动传递")).get(5, TimeUnit.SECONDS);
        pool.shutdown();

        log.info("=== Logback 演示结束 ===");
        MdcUtils.clear();
    }
}
