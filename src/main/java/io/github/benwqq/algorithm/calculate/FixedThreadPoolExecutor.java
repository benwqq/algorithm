package io.github.benwqq.algorithm.calculate;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 固定/有界线程池：
 * 使用有界队列，队列满后才会继续扩充到 maximumPoolSize，仍满时由调用线程执行（CallerRunsPolicy），
 * 避免无界队列导致 maximumPoolSize 失效及任务无限堆积。
 */
public class FixedThreadPoolExecutor extends ThreadPoolExecutor {

    private static final int DEFAULT_QUEUE_CAPACITY = 1024;

    public FixedThreadPoolExecutor(int corePoolSize, int maximumPoolSize,
            long keepAliveSecond, String poolName) {
        this(corePoolSize, maximumPoolSize, keepAliveSecond, poolName, DEFAULT_QUEUE_CAPACITY);
    }

    public FixedThreadPoolExecutor(int corePoolSize, int maximumPoolSize,
            long keepAliveSecond, String poolName, int queueCapacity) {
        this(corePoolSize, maximumPoolSize, keepAliveSecond, poolName, queueCapacity,
                new CallerRunsPolicy());
    }

    public FixedThreadPoolExecutor(int corePoolSize, int maximumPoolSize,
            long keepAliveSecond, String poolName, int queueCapacity,
            RejectedExecutionHandler rejectionHandler) {
        super(corePoolSize, maximumPoolSize, keepAliveSecond, TimeUnit.SECONDS,
                new ArrayBlockingQueue<Runnable>(queueCapacity), createThreadFactory(poolName),
                rejectionHandler);
        // 空闲时回收核心线程，避免长期占用资源（keepAlive 为 0 时不允许回收核心线程）
        if (keepAliveSecond > 0) {
            allowCoreThreadTimeOut(true);
        }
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
