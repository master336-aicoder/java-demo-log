package com.demo.log.log4j2;

import com.demo.log.common.MdcAwareExecutor;
import com.demo.log.common.MdcUtils;
import com.demo.log.common.Order;
import com.demo.log.common.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 验证 SLF4J MDC 映射到 Log4j2 ThreadContext、JsonTemplateLayout 字段与异常栈。 */
class Log4j2IntegrationTest {

    private static final Logger log = LoggerFactory.getLogger(Log4j2IntegrationTest.class);
    private static final Path PATTERN = Path.of("target/test-logs/log4j2-pattern.log");
    private static final Path JSON = Path.of("target/test-logs/log4j2-structured.json");

    @BeforeEach
    void clean() throws Exception {
        Files.createDirectories(PATTERN.getParent());
        Files.writeString(PATTERN, "");
        Files.writeString(JSON, "");
    }

    @Test
    void slf4jMdcMapsToThreadContext() {
        MdcUtils.startTrace("trace-log4j2-pattern");
        log.info("pattern test message, user={}", "李四");
        MdcUtils.clear();

        String content = read(PATTERN);
        assertThat(content).contains("trace-log4j2-pattern")
                .contains("pattern test message, user=李四")
                .contains("INFO");
    }

    @Test
    void jsonTemplateLayoutEmitsStructuredFields() {
        MdcUtils.startTrace("trace-log4j2-json");
        MdcUtils.put(MdcUtils.USER_ID, "U-JSON");
        log.warn("json structured message");
        MdcUtils.clear();

        String content = read(JSON);
        assertThat(content).contains("\"traceId\":\"trace-log4j2-json\"")
                .contains("\"userId\":\"U-JSON\"")
                .contains("\"level\":\"WARN\"")
                .contains("\"message\":\"json structured message\"")
                .contains("\"service\":\"log4j2-demo\"");
    }

    @Test
    void threadContextPropagatesToPool() throws Exception {
        MdcAwareExecutor pool = MdcAwareExecutor.fixed(1, "mdc-log4j2-pool");
        try {
            MdcUtils.startTrace("trace-log4j2-pool");
            pool.submit(() -> log.info("task inside pool")).get(5, TimeUnit.SECONDS);
            assertThat(read(PATTERN)).contains("trace-log4j2-pool").contains("task inside pool");

            MdcUtils.clear();
            pool.submit(() -> log.info("task after clear")).get(5, TimeUnit.SECONDS);
            String line = read(PATTERN).lines()
                    .filter(l -> l.contains("task after clear"))
                    .findFirst().orElseThrow();
            assertThat(line).doesNotContain("trace-log4j2-pool");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void exceptionStackIsLogged() {
        MdcUtils.startTrace("trace-log4j2-error");
        new OrderService().fail(new Order(10L, "SKU-Y", BigDecimal.ONE));
        MdcUtils.clear();

        String content = read(PATTERN);
        assertThat(content).contains("创建订单失败")
                .contains("java.lang.IllegalStateException");
    }

    private static String read(Path path) {
        try {
            return Files.readString(path);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
