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

    /**
     * 有界队列满后应继续扩容到 maximumPoolSize，队列容量受控而非无限堆积
     */
    @Test
    public void boundedQueue_allowsPoolToGrowToMaxPoolSize() throws Exception {
        FixedThreadPoolExecutor executor = new FixedThreadPoolExecutor(1, 2, 30, "bounded-pool", 1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch firstStarted = new CountDownLatch(1);
        try {
            Future<?> first = executor.submit(() -> {
                firstStarted.countDown();
                await(release);
            });
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS));
            // 第二个任务进入容量为 1 的队列
            Future<?> second = executor.submit(() -> await(release));
            // 队列已满，第三个任务应触发扩容到 maximumPoolSize(2)
            Future<?> third = executor.submit(() -> await(release));
            assertEquals(2, executor.getPoolSize());
            assertEquals(2, executor.getLargestPoolSize());
            assertTrue(executor.getQueue().size() <= 1);

            release.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
            third.get(5, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    /**
     * 自定义拒绝策略应生效：队列满且线程达上限时不再同步执行任务，而是交由拒绝策略处理
     */
    @Test
    public void customRejectionHandler_isInvokedWhenSaturated() throws Exception {
        List<Runnable> rejected = new CopyOnWriteArrayList<>();
        FixedThreadPoolExecutor executor = new FixedThreadPoolExecutor(1, 1, 30, "reject-pool", 1,
                (task, exec) -> rejected.add(task));
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch firstStarted = new CountDownLatch(1);
        try {
            executor.submit(() -> {
                firstStarted.countDown();
                await(release);
            });
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS));
            // 占用唯一队列位
            executor.submit(() -> await(release));
            // 队列满且线程已达 maximumPoolSize，任务被拒绝而不是在调用线程执行
            executor.submit(() -> { });
            assertEquals(1, rejected.size());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
