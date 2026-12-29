package io.github.benwqq.algorithm.calculate;

import io.github.benwqq.algorithm.data.*;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.*;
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
 * 未结束的报警按终端号缓存在内存中：长时间未参与计算的终端会按
 * {@link #setPreAlarmExpireMillis(long)} 过期清理，缓存终端数量超过
 * {@link #setMaxPreAlarmTerms(int)} 时淘汰最久未使用的终端。
 *
 * @author be
 */
@Slf4j
@Setter
public class NodeCalculate {
    private static final Executor messageExecutor = new FixedThreadPoolExecutor(5, 80, 30);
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

    // 未结束报警的过期时间（毫秒），超过该时间未再参与计算的终端会被清理
    private volatile long preAlarmExpireMillis = TimeUnit.HOURS.toMillis(1);
    // 缓存终端数量上限，超出后淘汰最久未使用的终端
    private volatile int maxPreAlarmTerms = 10000;
    //key用于在全局区分nodeCalculate
    private String key;
    private JudgeRule judgeRule;
    private OutPutInterface outputInterface;
    //结束节点是否回退复用（首尾相连）
    private boolean linkedEndNode = true;

    {
        for (int i = 0; i < TERM_LOCK_STRIPES; i++) {
            TERM_LOCKS[i] = new Object();
        }
    }

    public NodeCalculate(String key) {
        this.key = key;
        CalculateMap.putNodeCalculate(key, this);
    }

    public NodeCalculate(String key, JudgeRule judgeRule, OutPutInterface outputInterface) {
        this(key, judgeRule, outputInterface, true);
    }

    public NodeCalculate(String key, JudgeRule judgeRule, OutPutInterface outputInterface, boolean linkedEndNode) {
        this.key = key;
        this.judgeRule = judgeRule;
        this.outputInterface = outputInterface;
        this.linkedEndNode = linkedEndNode;
        CalculateMap.putNodeCalculate(key, this);
    }

    public List<TripleAlarm> syncBeginCalculate(List<Node> nodes, String termId) {
        if (nodes == null || nodes.isEmpty() || termId == null || termId.isEmpty()) {
            log.debug("没有数据，不做计算");
            return null;
        }
        maybeCleanupExpired();
        NodeCalculateThread ncThread = new NodeCalculateThread(judgeRule, outputInterface, nodes, termId);
        synchronized (getTermLock(termId)) {
            CalculateResult calculateResult = ncThread.judgeNodes(nodes, termId);
            return outputInterface.outputAlarms(calculateResult.getTripleAlarms(), judgeRule);
        }
    }

    public void asyncBeginCalculate(List<Node> nodes, String termId) {
        if (nodes != null && !nodes.isEmpty()) {
            maybeCleanupExpired();
            NodeCalculateThread ncThread = new NodeCalculateThread(judgeRule, outputInterface, nodes, termId);
            messageExecutor.execute(ncThread);
        } else {
            log.debug("没有数据，不做计算");
        }
    }

    /**
     * 从全局注册表 {@link CalculateMap} 注销当前计算器（仅当注册的正是当前实例时移除）
     */
    public void unregister() {
        CalculateMap.removeNodeCalculate(key, this);
    }

    public void setPreAlarmExpireMillis(long preAlarmExpireMillis) {
        this.preAlarmExpireMillis = Math.max(0L, preAlarmExpireMillis);
    }

    public void setMaxPreAlarmTerms(int maxPreAlarmTerms) {
        this.maxPreAlarmTerms = Math.max(1, maxPreAlarmTerms);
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

        public NodeCalculateThread(JudgeRule subJudgeRule, OutPutInterface outputInterface, List<Node> nodes, String termId) {
            this.subJudgeRule = subJudgeRule;
            List<AlarmLevel> levels = subJudgeRule.getAlarmLevels();
            this.alarmLevels = levels == null ? new ArrayList<>() : new ArrayList<>(levels);
            this.alarmLevels.sort(Comparator.comparing(AlarmLevel::getPriority));
            this.subOutputInterface = outputInterface;
            this.nodes = nodes;
            this.termId = termId;
            this.reuseEndNode = NodeCalculate.this.linkedEndNode;
        }

        public void run() {
            log.debug("{}startCalculate!", nodes.size());
            if (!check(nodes, termId)) return;
            maybeCleanupExpired();
            synchronized (getTermLock(termId)) {
                try {
                    List<TripleAlarm> tripleAlarms = judgeNodes(nodes, termId).getTripleAlarms();
                    if (tripleAlarms == null) return;
                    this.subOutputInterface.outputAlarms(tripleAlarms, this.subJudgeRule);
                } catch (Exception e) {
                    log.error("calculate error, termId=" + termId, e);
                }
            }
            //添加报警保存代码
        }

        private boolean check(List<Node> nodes, String termId) {
            if (termId == null || termId.isEmpty()) return false;
            if (nodes == null || nodes.isEmpty()) return false;
            return true;
        }

        public CalculateResult judgeNodes(List<Node> nodes, String termId) {
            PreAlarmEntry preEntry = PREALARM_MAP.get(termId);
            List<TripleAlarm> pTripleAlarms = preEntry == null ? null : preEntry.alarms;
            //留存报警状态map
            //0默认值,1已存在start,2已存在mid,3end
            //key alarmLevelId val state
            Map<Integer, Integer> stateMap = new HashMap<>();
            Map<Integer, TripleAlarm> preAlarmMap = new HashMap<>();
            if (pTripleAlarms != null && !pTripleAlarms.isEmpty()) {
                for (TripleAlarm pTripleAlarm : pTripleAlarms) {
                    preAlarmMap.put(pTripleAlarm.getAlarmLevel().getId(), pTripleAlarm);
                    if (pTripleAlarm.getMid() != null) {                                        //存在mid点
                        stateMap.put(pTripleAlarm.getAlarmLevel().getId(), 2);
                    } else {
                        if (pTripleAlarm.getStart() != null) {                                //不存在mid点,存在start点
                            stateMap.put(pTripleAlarm.getAlarmLevel().getId(), 1);
                        }
                    }
                }
            }
            //初始化结果数据
            Map<Integer, List<TripleAlarm>> integerListMap = new HashMap<>();
            for (AlarmLevel alarmLevel : alarmLevels) {
                Integer alarmLevelId = alarmLevel.getId();
                List<TripleAlarm> calcList = new ArrayList<>();
                if (preAlarmMap.containsKey(alarmLevelId)) {
                    calcList.add(preAlarmMap.get(alarmLevelId));
                }
                integerListMap.put(alarmLevel.getId(), calcList);
            }
            log.debug(termId + " prevAlarmMap contains:" + integerListMap);
            //减i
            Map<Integer, Integer> tempIMap = new HashMap<>();
            for (AlarmLevel alarmLevel : alarmLevels) {
                tempIMap.put(alarmLevel.getId(), 0);
            }
            int maxTempI = 0;
            for (int i = 0; i < nodes.size() + maxTempI; i++) {
                for (AlarmLevel alarmLevel : alarmLevels) {
                    Integer alarmLevelId = alarmLevel.getId();
                    int tempI = reuseEndNode ? tempIMap.get(alarmLevelId) : 0;
                    int offsetI = i - tempI;
                    if (offsetI < 0 || offsetI > nodes.size() - 1) continue;
                    Node temp = nodes.get(offsetI);
                    if (!termId.equals(temp.getTermId())) continue;
                    TripleAlarm lastTripleAlarm = new TripleAlarm();
                    lastTripleAlarm.setAlarmLevel(alarmLevel);

                    if (integerListMap.containsKey(alarmLevelId)) {
                        List<TripleAlarm> tripleAlarms = integerListMap.get(alarmLevelId);
                        if (!tripleAlarms.isEmpty()) {
                            lastTripleAlarm = tripleAlarms.get(tripleAlarms.size() - 1);
                        }
                    }

                    int status = 0;
                    if (stateMap.containsKey(alarmLevelId)) {
                        status = stateMap.get(alarmLevelId);
                    }
                    switch (status) {
                        case 0:
                            TripleAlarm newTripleAlarm = new TripleAlarm();
                            newTripleAlarm.setAlarmLevel(alarmLevel);
                            ResultNode resultNode0 = subJudgeRule.judgeStart(newTripleAlarm, alarmLevel, temp);
                            if (resultNode0.isNode()) {
                                newTripleAlarm.setTermId(temp.getTermId());
                                newTripleAlarm.setStart(temp);
                                integerListMap.get(alarmLevelId).add(newTripleAlarm);
                            }
                            log.debug(resultNode0.getMessage());
                            status = resultNode0.getStatus();
                            break;
                        case 1:
                        case 2:
                            ResultNode resultNode1 = subJudgeRule.judgeMid(lastTripleAlarm, alarmLevel, temp, offsetI == nodes.size() - 1);
                            if (resultNode1.isNode()) {
                                lastTripleAlarm.setMid(temp);
                            } else {
                                lastTripleAlarm.setEnd(temp);
                                if (reuseEndNode) {
                                    tempI++;
                                    maxTempI = Math.max(tempI, maxTempI);
                                    tempIMap.put(alarmLevelId, tempI);
                                }
                            }
                            log.debug(resultNode1.getMessage());
                            status = resultNode1.getStatus();
                            break;
                    }
                    stateMap.put(alarmLevelId, status);
                }
            }
            List<TripleAlarm> unfinishList = new ArrayList<>();
            List<TripleAlarm> resultList = new ArrayList<>();
            for (Integer alarmLevelId : integerListMap.keySet()) {
                List<TripleAlarm> tripleAlarms = integerListMap.get(alarmLevelId);
                if (tripleAlarms != null && !tripleAlarms.isEmpty()) {
                    TripleAlarm tripleAlarm = tripleAlarms.get(tripleAlarms.size() - 1);
                    if (tripleAlarm.getEnd() == null) {
                        unfinishList.add(tripleAlarm);
                    }
                    resultList.addAll(tripleAlarms);
                }
            }
            if (!resultList.isEmpty()) {
                if (unfinishList.isEmpty()) {
                    // 报警已全部结束，不再保留该终端的状态，避免缓存长期占用内存
                    PREALARM_MAP.remove(termId);
                } else {
                    PREALARM_MAP.put(termId, new PreAlarmEntry(unfinishList, currentTimeMillis()));
                    log.debug(termId + " prevAlarmMap put:" + unfinishList);
                }
            }

            CalculateResult calculateResult = new CalculateResult();
            calculateResult.setTripleAlarms(resultList);
            calculateResult.setResult("success");
            return calculateResult;
        }
    }
}
