package com.demo.log.common;

import org.slf4j.MDC;

import java.util.Map;

/**
 * MDC 工具：所有日志框架通过 SLF4J 门面写入 MDC，
 * Logback 落到 LogbackMDCAdapter，Log4j2 通过 log4j-slf4j2-impl 映射到 ThreadContext。
 */
public final class MdcUtils {

    public static final String TRACE_ID = "traceId";
    public static final String USER_ID = "userId";

    private MdcUtils() {
    }

    public static void startTrace(String traceId) {
        MDC.put(TRACE_ID, traceId);
    }

    public static void put(String key, String value) {
        MDC.put(key, value);
    }

    public static String get(String key) {
        return MDC.get(key);
    }

    /** 快照当前上下文，跨线程传递时必须先 snapshot 再 restore。 */
    public static Map<String, String> snapshot() {
        return MDC.getCopyOfContextMap();
    }

    public static void restore(Map<String, String> context) {
        MDC.clear();
        if (context != null) {
            context.forEach(MDC::put);
        }
    }

    /** 请求结束时必须清理，否则线程池线程会串味（上一个请求的 traceId 泄漏到下一个请求）。 */
    public static void clear() {
        MDC.clear();
    }
}
