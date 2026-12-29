package io.github.benwqq.algorithm.calculate;

import io.github.benwqq.algorithm.data.AlarmLevel;
import io.github.benwqq.algorithm.data.CalculateResult;
import io.github.benwqq.algorithm.data.Node;
import io.github.benwqq.algorithm.data.ResultNode;
import io.github.benwqq.algorithm.data.TripleAlarm;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 三点（start / mid / end）持续报警计算器。
 * <p>
 * linkedEndNode = true（默认）：首尾相连模式，一次报警的结束节点会回退复用作为下一段判定的起点；
 * linkedEndNode = false：非首尾相连模式，结束节点不复用，按节点顺序推进。
 * <p>
 * 每条报警在输出前都会通过 {@link JudgeRule#judgeTime(List)} 校验最短持续时间
 * （{@link AlarmLevel#getKeepTime()}，单位秒；为 null 或 <= 0 表示不要求最短持续时间）：
 * 未达到最短持续时间的报警不会出现在输出结果中，但未结束的报警状态仍会缓存，
 * 以便后续批次继续累计持续时间。同一批次输出按 {@link AlarmLevel#getPriority()} 升序排列。
 * <p>
 * API 契约：{@link #syncBeginCalculate(List, String)} 始终返回非 null 列表；
 * 输入非法或计算/回调异常时返回空列表并记录日志。
 * <p>
 * 未结束的报警按终端号缓存在内存中：长时间未参与计算的终端会按
 * {@link #setPreAlarmExpireMillis(long)} 过期清理，缓存终端数量超过
 * {@link #setMaxPreAlarmTerms(int)} 时淘汰最久未使用的终端。
 *
 * @author be
 */
@Slf4j
public class NodeCalculate {
    private static final int ASYNC_QUEUE_CAPACITY = 1024;
    // 记录当前线程是否正在执行计算/回调（持有终端分段锁），用于饱和时的拒绝策略判断
    private static final ThreadLocal<Integer> CALCULATION_DEPTH = new ThreadLocal<>();
    private static final Executor messageExecutor = new FixedThreadPoolExecutor(5, 80, 30, "algorithm-pool",
            ASYNC_QUEUE_CAPACITY, (task, executor) -> {
                if (isInsideCalculation()) {
                    // 回调执行期间当前线程持有终端锁，同步执行可能造成锁嵌套甚至死锁，直接拒绝并记录错误
                    log.error("异步计算队列已满，当前线程正在执行计算/回调，任务被拒绝");
                } else {
                    task.run();
                }
            });
    // 终端号锁分段数，固定长度避免锁对象随终端号无限增长
    private static final int TERM_LOCK_STRIPES = 64;
    // 自动清理的最小间隔，避免每次计算都全量扫描缓存
    private static final long CLEANUP_INTERVAL_MILLIS = TimeUnit.MINUTES.toMillis(1);
    // 访问序号，用于容量淘汰时确定最久未使用的终端
    private static final AtomicLong ACCESS_SEQUENCE = new AtomicLong();

    private final Object[] TERM_LOCKS = new Object[TERM_LOCK_STRIPES];
    // 按终端号缓存未结束的报警；并发容器，读写统一由 termId 对应的锁保护
    private final Map<String, PreAlarmEntry> PREALARM_MAP = new ConcurrentHashMap<>();
    // 最近一次自动清理的时间，用于限制清理频率
    private final AtomicLong lastCleanupTime = new AtomicLong(0);
    //全局注册表中用于区分计算器的唯一标识
    private final String key;

    // 未结束报警的过期时间（毫秒），超过该时间未再参与计算的终端会被清理
    private volatile long preAlarmExpireMillis = TimeUnit.HOURS.toMillis(1);
    // 缓存终端数量上限，超出后淘汰最久未使用的终端
    private volatile int maxPreAlarmTerms = 10000;
    private volatile JudgeRule judgeRule;
    private volatile OutPutInterface outputInterface;
    //结束节点是否回退复用（首尾相连）
    private volatile boolean linkedEndNode = true;

    {
        for (int i = 0; i < TERM_LOCK_STRIPES; i++) {
            TERM_LOCKS[i] = new Object();
        }
    }

    public NodeCalculate(String key) {
        this.key = Objects.requireNonNull(key, "key");
        CalculateMap.putNodeCalculate(key, this);
    }

    public NodeCalculate(String key, JudgeRule judgeRule, OutPutInterface outputInterface) {
        this(key, judgeRule, outputInterface, true);
    }

    public NodeCalculate(String key, JudgeRule judgeRule, OutPutInterface outputInterface, boolean linkedEndNode) {
        this.key = Objects.requireNonNull(key, "key");
        this.judgeRule = Objects.requireNonNull(judgeRule, "judgeRule");
        this.outputInterface = Objects.requireNonNull(outputInterface, "outputInterface");
        this.linkedEndNode = linkedEndNode;
        CalculateMap.putNodeCalculate(key, this);
    }

    /**
     * 同步计算并回调输出。
     *
     * @return 回调返回的报警列表；输入非法、回调返回 null 或计算/回调异常时返回空列表（不会返回 null）
     */
    public List<TripleAlarm> syncBeginCalculate(List<Node> nodes, String termId) {
        if (nodes == null || nodes.isEmpty() || termId == null || termId.isEmpty()) {
            log.debug("没有数据，不做计算");
            return Collections.emptyList();
        }
        ensureConfigured();
        maybeCleanupExpired();
        NodeCalculateThread ncThread = new NodeCalculateThread(judgeRule, outputInterface, nodes, termId);
        return ncThread.calculate();
    }

    /**
     * 异步提交计算，计算完成后触发 {@link OutPutInterface} 回调。
     * 输入非法时不做任何计算；计算及回调异常会被捕获并记录日志，不向调用方抛出。
     * 队列饱和时会拒绝或由调用线程执行任务作为背压；若当前线程正执行计算/回调（持有终端锁），
     * 为避免锁嵌套死锁会直接拒绝并记录错误日志。
     */
    public void asyncBeginCalculate(List<Node> nodes, String termId) {
        if (nodes == null || nodes.isEmpty() || termId == null || termId.isEmpty()) {
            log.debug("没有数据，不做计算");
            return;
        }
        ensureConfigured();
        maybeCleanupExpired();
        NodeCalculateThread ncThread = new NodeCalculateThread(judgeRule, outputInterface, nodes, termId);
        messageExecutor.execute(ncThread);
    }

    /**
     * 从全局注册表 {@link CalculateMap} 注销当前计算器（仅当注册的正是当前实例时移除）
     */
    public void unregister() {
        CalculateMap.removeNodeCalculate(key, this);
    }

    public void setJudgeRule(JudgeRule judgeRule) {
        this.judgeRule = Objects.requireNonNull(judgeRule, "judgeRule");
    }

    public void setOutputInterface(OutPutInterface outputInterface) {
        this.outputInterface = Objects.requireNonNull(outputInterface, "outputInterface");
    }

    public void setLinkedEndNode(boolean linkedEndNode) {
        this.linkedEndNode = linkedEndNode;
    }

    public void setPreAlarmExpireMillis(long preAlarmExpireMillis) {
        this.preAlarmExpireMillis = Math.max(0L, preAlarmExpireMillis);
    }

    public void setMaxPreAlarmTerms(int maxPreAlarmTerms) {
        this.maxPreAlarmTerms = Math.max(1, maxPreAlarmTerms);
    }

    private void ensureConfigured() {
        if (judgeRule == null || outputInterface == null) {
            throw new IllegalStateException("judgeRule 与 outputInterface 必须设置");
        }
    }

    private static void enterCalculation() {
        Integer depth = CALCULATION_DEPTH.get();
        CALCULATION_DEPTH.set(depth == null ? 1 : depth + 1);
    }

    private static void exitCalculation() {
        Integer depth = CALCULATION_DEPTH.get();
        if (depth == null || depth <= 1) {
            CALCULATION_DEPTH.remove();
        } else {
            CALCULATION_DEPTH.set(depth - 1);
        }
    }

    private static boolean isInsideCalculation() {
        return CALCULATION_DEPTH.get() != null;
    }

    private Object getTermLock(String termId) {
        int hash = termId.hashCode();
        hash ^= (hash >>> 16);
        return TERM_LOCKS[hash & (TERM_LOCK_STRIPES - 1)];
    }

    public List<TripleAlarm> getPreAlarmCopyByTermId(String termId) {
        if (termId == null) return null;
        synchronized (getTermLock(termId)) {
            PreAlarmEntry entry = PREALARM_MAP.get(termId);
            if (entry != null && !entry.alarms.isEmpty()) {
                List<TripleAlarm> copyList = new ArrayList<>(entry.alarms.size());
                for (TripleAlarm temp : entry.alarms)
                    copyList.add(temp.clone());
                return copyList;
            }
            return null;
        }
    }

    public void clearByTermId(String termId) {
        if (termId == null) return;
        synchronized (getTermLock(termId)) {
            PREALARM_MAP.remove(termId);
        }
    }

    public void clearAll() {
        PREALARM_MAP.clear();
    }

    /**
     * 清理已过期的未结束报警缓存，并处理超出容量上限的终端。
     *
     * @return 本次被清理的终端数量
     */
    public int cleanupExpired() {
        return cleanupExpired(currentTimeMillis());
    }

    /**
     * 以指定时间点清理过期缓存，包级可见以便测试控制时间推进
     */
    int cleanupExpired(long nowMillis) {
        int evicted = 0;
        long expireMillis = preAlarmExpireMillis;
        for (String termId : new ArrayList<>(PREALARM_MAP.keySet())) {
            PreAlarmEntry entry = PREALARM_MAP.get(termId);
            if (entry == null || nowMillis - entry.lastAccessTime <= expireMillis) continue;
            synchronized (getTermLock(termId)) {
                // 加锁后二次确认，避免清理期间刚被刷新的缓存被误删
                PreAlarmEntry current = PREALARM_MAP.get(termId);
                if (current != null && nowMillis - current.lastAccessTime > expireMillis) {
                    PREALARM_MAP.remove(termId, current);
                    evicted++;
                }
            }
        }
        evicted += evictOverflow();
        return evicted;
    }

    /**
     * 缓存终端超过上限时，依次淘汰最久未参与计算的终端
     */
    private int evictOverflow() {
        int evicted = 0;
        int max = maxPreAlarmTerms;
        int overflow = PREALARM_MAP.size() - max;
        if (overflow <= 0) return 0;
        int limit = overflow * 4 + 16;
        int attempts = 0;
        while (PREALARM_MAP.size() > max && attempts++ < limit) {
            String oldestKey = null;
            long oldestSeq = Long.MAX_VALUE;
            for (Map.Entry<String, PreAlarmEntry> entry : PREALARM_MAP.entrySet()) {
                long seq = entry.getValue().accessSequence;
                if (seq < oldestSeq) {
                    oldestSeq = seq;
                    oldestKey = entry.getKey();
                }
            }
            if (oldestKey == null) break;
            synchronized (getTermLock(oldestKey)) {
                PreAlarmEntry current = PREALARM_MAP.get(oldestKey);
                // 加锁后确认访问序号未变化，已被刷新的终端不淘汰
                if (current != null && current.accessSequence == oldestSeq) {
                    PREALARM_MAP.remove(oldestKey, current);
                    evicted++;
                }
            }
        }
        return evicted;
    }

    /**
     * 按固定最小间隔触发过期清理，两侧调用点都在获取终端锁之前，避免嵌套加锁
     */
    private void maybeCleanupExpired() {
        long now = currentTimeMillis();
        long last = lastCleanupTime.get();
        if (now - last >= 0 && now - last < CLEANUP_INTERVAL_MILLIS) return;
        if (!lastCleanupTime.compareAndSet(last, now)) return;
        cleanupExpired(now);
    }

    /**
     * 当前时间，包级可见以便测试模拟时间推进
     */
    long currentTimeMillis() {
        return System.currentTimeMillis();
    }

    /**
     * 某个终端未结束报警的缓存项，记录最近一次参与计算的时间与访问序号
     */
    private static final class PreAlarmEntry {
        private final List<TripleAlarm> alarms;
        private final long lastAccessTime;
        private final long accessSequence;

        private PreAlarmEntry(List<TripleAlarm> alarms, long accessTime) {
            this.alarms = alarms;
            this.lastAccessTime = accessTime;
            this.accessSequence = ACCESS_SEQUENCE.incrementAndGet();
        }
    }

    public class NodeCalculateThread implements Runnable {
        private final JudgeRule subJudgeRule;
        private final List<Node> nodes;
        private final String termId;
        private final OutPutInterface subOutputInterface;
        private final List<AlarmLevel> alarmLevels;
        private final boolean reuseEndNode;
        private boolean judgeTimeNullWarned;

        public NodeCalculateThread(JudgeRule subJudgeRule, OutPutInterface outputInterface, List<Node> nodes, String termId) {
            this.subJudgeRule = subJudgeRule;
            List<AlarmLevel> levels = subJudgeRule.getAlarmLevels();
            this.alarmLevels = levels == null ? new ArrayList<>() : new ArrayList<>(levels);
            this.alarmLevels.sort(Comparator.comparingInt(AlarmLevel::getPriority));
            this.subOutputInterface = outputInterface;
            this.nodes = nodes;
            this.termId = termId;
            this.reuseEndNode = NodeCalculate.this.linkedEndNode;
        }

        public void run() {
            log.debug("startCalculate, termId={}, nodeCount={}", termId, nodes.size());
            calculate();
        }

        /**
         * 在终端号对应的锁内完成判定与回调。
         * 计算或回调异常统一捕获并记录日志，返回空列表，保证 sync/async 两条路径行为一致。
         */
        List<TripleAlarm> calculate() {
            synchronized (getTermLock(termId)) {
                enterCalculation();
                try {
                    CalculateResult calculateResult = judgeNodes(nodes, termId);
                    List<TripleAlarm> tripleAlarms = calculateResult.getTripleAlarms();
                    if (tripleAlarms == null) {
                        tripleAlarms = Collections.emptyList();
                    }
                    List<TripleAlarm> output = subOutputInterface.outputAlarms(tripleAlarms, subJudgeRule);
                    return output == null ? Collections.emptyList() : output;
                } catch (Exception e) {
                    log.error("calculate error, termId={}", termId, e);
                    return Collections.emptyList();
                } finally {
                    exitCalculation();
                }
            }
        }

        /**
         * 对单个终端的数据执行判定：每个报警等级独立维护状态机（0 未开始 / 1 已开始 / 2 进行中），
         * 结束后经过最短持续时间校验再输出，未结束的报警缓存到 PREALARM_MAP。
         */
        public CalculateResult judgeNodes(List<Node> nodes, String termId) {
            PreAlarmEntry preEntry = PREALARM_MAP.get(termId);
            List<TripleAlarm> cachedAlarms = preEntry == null ? Collections.emptyList() : preEntry.alarms;
            Map<Integer, TripleAlarm> cachedByLevel = new HashMap<>();
            for (TripleAlarm cached : cachedAlarms) {
                if (cached.getAlarmLevel() != null) {
                    cachedByLevel.put(cached.getAlarmLevel().getId(), cached);
                }
            }

            List<TripleAlarm> resultList = new ArrayList<>();
            List<TripleAlarm> unfinishedList = new ArrayList<>();
            for (AlarmLevel alarmLevel : alarmLevels) {
                List<TripleAlarm> levelAlarms = new ArrayList<>();
                TripleAlarm cached = cachedByLevel.get(alarmLevel.getId());
                if (cached != null) {
                    levelAlarms.add(cached);
                }
                processLevel(alarmLevel, levelAlarms, nodes, termId);

                if (levelAlarms.isEmpty()) continue;
                for (TripleAlarm alarm : levelAlarms) {
                    if (qualifiesKeepTime(alarm)) {
                        resultList.add(alarm);
                    }
                }
                TripleAlarm last = levelAlarms.get(levelAlarms.size() - 1);
                if (last.getEnd() == null) {
                    unfinishedList.add(last);
                }
            }

            // 缓存只取决于是否存在未结束的报警，与 keepTime 过滤后的输出结果无关
            if (unfinishedList.isEmpty()) {
                PREALARM_MAP.remove(termId);
            } else {
                PREALARM_MAP.put(termId, new PreAlarmEntry(unfinishedList, currentTimeMillis()));
                log.debug("{} prevAlarmMap put:{}", termId, unfinishedList);
            }

            CalculateResult calculateResult = new CalculateResult();
            calculateResult.setTripleAlarms(resultList);
            calculateResult.setResult("success");
            return calculateResult;
        }

        /**
         * 单个报警等级在节点序列上的状态机。
         * <p>
         * 与旧实现中的统一循环不同，这里每个等级独立按节点顺序推进：状态为 0 时调用 judgeStart，
         * 状态为 1/2 时调用 judgeMid；首尾相连模式下报警结束时会回退到当前结束节点，
         * 以状态 0 再判定一次是否可作为新报警的起点。
         */
        private void processLevel(AlarmLevel alarmLevel, List<TripleAlarm> levelAlarms, List<Node> nodes, String termId) {
            int status = initialStatus(levelAlarms);
            int index = 0;
            boolean endNodeReused = false;
            while (index < nodes.size()) {
                Node node = nodes.get(index);
                if (!termId.equals(node.getTermId())) {
                    index++;
                    endNodeReused = false;
                    continue;
                }
                boolean isLastNode = index == nodes.size() - 1;
                boolean endedHere = false;
                if (status == 0 || levelAlarms.isEmpty()) {
                    // levelAlarms 为空但状态非 0 属于非契约 JudgeRule 的返回值，按状态 0 重新判定起点，避免越界
                    status = 0;
                    TripleAlarm newAlarm = new TripleAlarm();
                    newAlarm.setAlarmLevel(alarmLevel);
                    ResultNode resultNode = subJudgeRule.judgeStart(newAlarm, alarmLevel, node);
                    if (resultNode.isNode()) {
                        newAlarm.setTermId(node.getTermId());
                        newAlarm.setStart(node);
                        levelAlarms.add(newAlarm);
                    }
                    log.debug(resultNode.getMessage());
                    status = resultNode.getStatus();
                } else {
                    TripleAlarm current = levelAlarms.get(levelAlarms.size() - 1);
                    ResultNode resultNode = subJudgeRule.judgeMid(current, alarmLevel, node, isLastNode);
                    if (resultNode.isNode()) {
                        current.setMid(node);
                    } else {
                        current.setEnd(node);
                        endedHere = true;
                    }
                    log.debug(resultNode.getMessage());
                    status = resultNode.getStatus();
                }
                if (endedHere && reuseEndNode && status == 0 && !endNodeReused) {
                    // 首尾相连：结束节点回退复用，下一轮以状态 0 重新作为起点候选判定
                    endNodeReused = true;
                    continue;
                }
                endNodeReused = false;
                index++;
            }
        }

        /**
         * 由已有的最后一条报警恢复状态：存在 mid 为进行中(2)，仅有 start 为已开始(1)，否则未开始(0)
         */
        private int initialStatus(List<TripleAlarm> levelAlarms) {
            if (levelAlarms.isEmpty()) return 0;
            TripleAlarm last = levelAlarms.get(levelAlarms.size() - 1);
            if (last.getMid() != null) return 2;
            if (last.getStart() != null) return 1;
            return 0;
        }

        /**
         * 校验报警是否达到最短持续时间（AlarmLevel#getKeepTime，单位秒）；
         * judgeTime 返回 null 时按未达标处理，并在每次计算中仅告警一次避免刷屏
         */
        private boolean qualifiesKeepTime(TripleAlarm alarm) {
            ResultNode resultNode = subJudgeRule.judgeTime(Collections.singletonList(alarm));
            if (resultNode == null) {
                if (!judgeTimeNullWarned) {
                    judgeTimeNullWarned = true;
                    log.warn("judgeTime returned null, alarm treated as not qualified. termId={}, rule={}",
                            termId, subJudgeRule.getClass().getName());
                }
                return false;
            }
            return resultNode.isNode();
        }
    }
}
