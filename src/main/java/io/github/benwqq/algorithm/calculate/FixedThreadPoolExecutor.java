package io.github.benwqq.algorithm.calculate;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 *
 */
public class FixedThreadPoolExecutor extends ThreadPoolExecutor {

    public FixedThreadPoolExecutor(int corePoolSize, int maximumPoolSize,
            long keepAliveSecond, String poolName) {
        super(corePoolSize, maximumPoolSize, keepAliveSecond, TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>(), createThreadFactory(poolName));
        // 空闲时回收核心线程，避免长期占用资源
        allowCoreThreadTimeOut(true);
    }

    public FixedThreadPoolExecutor(int corePoolSize, int maximumPoolSize,
            long keepAliveSecond) {
        this(corePoolSize, maximumPoolSize, keepAliveSecond, "algorithm-pool");
    }

    private static ThreadFactory createThreadFactory(final String poolName) {
        final AtomicInteger threadNumber = new AtomicInteger(1);
        return runnable -> {
            Thread thread = new Thread(runnable,
                    poolName + "-thread-" + threadNumber.getAndIncrement());
            // 守护线程，避免线程池导致 JVM 无法退出
            thread.setDaemon(true);
            return thread;
        };
    }
}
