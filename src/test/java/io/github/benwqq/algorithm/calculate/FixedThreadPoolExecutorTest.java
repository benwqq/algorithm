package io.github.benwqq.algorithm.calculate;

import org.junit.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * FixedThreadPoolExecutor 线程工厂与线程属性测试
 */
public class FixedThreadPoolExecutorTest {

    /**
     * 验证工作线程为守护线程（不阻塞 JVM 退出）且按统一命名规则命名
     */
    @Test
    public void workerThreadsAreDaemonAndNamed() throws Exception {
        // minsize=1、coreSize=2、keepAlive=30s、线程名前缀 test-pool
        FixedThreadPoolExecutor executor = new FixedThreadPoolExecutor(1, 2, 30, "test-pool");
        try {
            final List<Thread> holders = new CopyOnWriteArrayList<>();
            final CountDownLatch latch = new CountDownLatch(1);
            Future<?> future = executor.submit(() -> {
                // 在工作线程内记录当前线程实例
                holders.add(Thread.currentThread());
                latch.countDown();
            });
            assertTrue(latch.await(5, TimeUnit.SECONDS));
            future.get(5, TimeUnit.SECONDS);

            assertEquals(1, holders.size());
            Thread worker = holders.get(0);
            // 守护属性 + 命名前缀
            assertTrue("worker thread must be daemon to avoid blocking JVM exit", worker.isDaemon());
            assertTrue(worker.getName().startsWith("test-pool-thread-"));
        } finally {
            executor.shutdownNow();
        }
    }
}
