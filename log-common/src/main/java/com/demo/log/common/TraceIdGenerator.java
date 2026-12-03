package com.demo.log.common;

import java.util.UUID;

/** 演示用 traceId 生成器：真实项目应接入 OpenTelemetry / SkyWalking 的上下文。 */
public final class TraceIdGenerator {

    private TraceIdGenerator() {
    }

    public static String next() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }
}
