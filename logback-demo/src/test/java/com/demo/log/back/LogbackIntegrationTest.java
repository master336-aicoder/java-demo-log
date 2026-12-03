package com.demo.log.back;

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

/** 真实落盘 + 读取日志文件断言，验证 Pattern、JSON、MDC、异常栈。 */
class LogbackIntegrationTest {

    private static final Logger log = LoggerFactory.getLogger(LogbackIntegrationTest.class);
    private static final Path PATTERN = Path.of("target/test-logs/logback-pattern.log");
    private static final Path JSON = Path.of("target/test-logs/logback-structured.json");

    @BeforeEach
    void clean() throws Exception {
        Files.createDirectories(PATTERN.getParent());
        Files.writeString(PATTERN, "");
        Files.writeString(JSON, "");
    }

    @Test
    void patternLayoutContainsMdcTraceId() {
        MdcUtils.startTrace("trace-logback-pattern");
        log.info("pattern test message, user={}", "张三");
        MdcUtils.clear();

        String content = read(PATTERN);
        assertThat(content).contains("trace-logback-pattern")
                .contains("pattern test message, user=张三")
                .contains("INFO");
    }

    @Test
    void jsonEncoderEmitsStructuredFields() {
        MdcUtils.startTrace("trace-logback-json");
        MdcUtils.put(MdcUtils.USER_ID, "U-JSON");
        log.warn("json structured message");
        MdcUtils.clear();

        String content = read(JSON);
        assertThat(content).contains("\"traceId\":\"trace-logback-json\"")
                .contains("\"userId\":\"U-JSON\"")
                .contains("\"level\":\"WARN\"")
                .contains("\"message\":\"json structured message\"")
                .contains("\"service\":\"logback-test\"");
    }

    @Test
    void mdcPropagatesToPoolAndDoesNotLeak() throws Exception {
        MdcAwareExecutor pool = MdcAwareExecutor.fixed(1, "mdc-test-pool");
        try {
            MdcUtils.startTrace("trace-in-pool");
            pool.submit(() -> log.info("task inside pool")).get(5, TimeUnit.SECONDS);
            assertThat(read(PATTERN)).contains("trace-in-pool").contains("task inside pool");

            // 提交线程清理后，同一工作线程不应残留上一个请求的 traceId
            MdcUtils.clear();
            pool.submit(() -> log.info("task after clear")).get(5, TimeUnit.SECONDS);
            String line = read(PATTERN).lines()
                    .filter(l -> l.contains("task after clear"))
                    .findFirst().orElseThrow();
            assertThat(line).doesNotContain("trace-in-pool").contains("[]");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void exceptionStackIsLogged() {
        MdcUtils.startTrace("trace-error");
        new OrderService().fail(new Order(9L, "SKU-X", BigDecimal.ONE));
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
