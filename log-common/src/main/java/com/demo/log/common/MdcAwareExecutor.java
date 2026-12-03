package com.demo.log.common;

import org.slf4j.MDC;

import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 支持 MDC 跨线程传递的线程池。
 *
 * <p>原理：submit/execute 时在提交线程 snapshot MDC，任务执行前 restore，
 * 执行后恢复工作线程原有上下文（或清空）。这是不引入 TransmittableThreadLocal
 * 时最轻量的做法；TTL 方案见博客第 7 章。</p>
 */
public class MdcAwareExecutor extends ThreadPoolExecutor implements ExecutorService {

    public MdcAwareExecutor(int corePoolSize, int maximumPoolSize, long keepAliveTime,
                            TimeUnit unit, BlockingQueue<Runnable> workQueue, ThreadFactory factory) {
        super(corePoolSize, maximumPoolSize, keepAliveTime, unit, workQueue, factory);
    }

    /** 固定大小线程池，队列有界，避免无界队列把请求堆到 OOM。 */
    public static MdcAwareExecutor fixed(int threads, String name) {
        AtomicInteger seq = new AtomicInteger(1);
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, name + "-" + seq.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
        return new MdcAwareExecutor(threads, threads, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(256), factory);
    }

    @Override
    public void execute(Runnable command) {
        Map<String, String> submitterContext = MDC.getCopyOfContextMap();
        super.execute(() -> {
            Map<String, String> workerContext = MDC.getCopyOfContextMap();
            if (submitterContext != null) {
                MDC.setContextMap(submitterContext);
            } else {
                MDC.clear();
            }
            try {
                command.run();
            } finally {
                if (workerContext != null) {
                    MDC.setContextMap(workerContext);
                } else {
                    MDC.clear();
                }
            }
        });
    }
}
