package com.demo.log.log4j2;

import com.demo.log.common.MdcAwareExecutor;
import com.demo.log.common.MdcUtils;
import com.demo.log.common.Order;
import com.demo.log.common.OrderService;
import com.demo.log.common.TraceIdGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.concurrent.TimeUnit;

/** 运行：java -cp ... com.demo.log.log4j2.Log4j2DemoMain */
public class Log4j2DemoMain {

    private static final Logger log = LoggerFactory.getLogger(Log4j2DemoMain.class);

    public static void main(String[] args) throws Exception {
        String traceId = TraceIdGenerator.next();
        MdcUtils.startTrace(traceId);          // SLF4J MDC -> Log4j2 ThreadContext
        MdcUtils.put(MdcUtils.USER_ID, "U-10086");
        log.info("=== Log4j2 演示开始, traceId={} ===", traceId);

        OrderService service = new OrderService();
        service.create(OrderService.sample());
        service.fail(new Order(1002L, "SKU-OUT", BigDecimal.ZERO));

        MdcAwareExecutor pool = MdcAwareExecutor.fixed(2, "log4j2-pool");
        pool.submit(() -> log.info("异步任务日志：ThreadContext 通过 MDC 自动传递")).get(5, TimeUnit.SECONDS);
        pool.shutdown();

        log.info("=== Log4j2 演示结束 ===");
        MdcUtils.clear();
    }
}
