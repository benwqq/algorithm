# algorithm

基于三点（start / mid / end）模型的持续报警分析算法库。

面向时序点位数据（如温度、转速等），通过可配置的判定规则，识别“从开始满足条件、持续满足、到不再满足”的完整报警过程，支持同步与异步两种计算方式，并可按终端号（`termId`）在多次调用之间保留未结束的报警状态。

## 核心概念

| 概念 | 说明 |
| --- | --- |
| `BaseData` | 业务数据抽象：提供时间依据 `getTimeBase()`、格式化时间 `getTimeBaseStr()` 和用于判定的值 `getMatchObj()` |
| `Node` | 数据节点：一个 `BaseData` + 所属终端号 `termId` |
| `AlarmLevel` | 报警等级/规则：定义匹配条件 `isSatisfied(BaseData)`、优先级 `getPriority()`、最短持续时间 `getKeepTime()` |
| `JudgeRule` | 判定规则接口：`judgeStart` 判定起点、`judgeMid` 判定持续段、`judgeTime` 校验持续时间、维护报警等级列表 |
| `TripleAlarm` | 一次报警结果：记录 `start`、`mid`、`end` 三个节点及报警等级、终端号等 |
| `OutPutInterface` | 输出回调接口，在计算出报警结果后被调用 |
| `NodeCalculate` | 计算器：通过 `linkedEndNode` 开关支持首尾相连 / 非首尾相连两种模式 |
| `CalculateMap` | 全局注册表：以 `key` 区分不同的计算器实例 |

## 算法流程

对每个终端（`termId`）和每个 `AlarmLevel`，算法在数据序列上维护一个状态机：

1. **状态 0（未开始）**：调用 `judgeStart`，若当前节点满足条件，记录为 `start`，状态置为 1。
2. **状态 1 / 2（进行中）**：调用 `judgeMid`，若仍满足条件则更新为 `mid`（状态 2）；若不满足条件则记录为 `end`，本次报警结束。
3. **批次末尾**：`judgeMid` 会收到 `isLastNode` 标记；当最后一个节点仍满足条件时，报警保持进行中（不强制收尾），由下一批数据继续判定。
4. 未结束的报警（`end == null`）会按 `termId` 缓存在 `PREALARM_MAP` 中，下一次调用计算时会承接上一次的状态继续判定。

运行模式（`NodeCalculate` 的 `linkedEndNode` 参数）：

- `linkedEndNode = true`（默认）：首尾相连模式，一次报警的结束节点会回退复用作为下一段判定的起点。
- `linkedEndNode = false`：非首尾相连模式，结束节点不复用，按节点顺序推进。

## 缓存与生命周期

- 未结束的报警按 `termId` 缓存在 `NodeCalculate` 的 `PREALARM_MAP` 中；某终端报警全部结束时立即移除该终端缓存。
- **过期清理**：某终端在 `preAlarmExpireMillis`（默认 1 小时）内未再参与计算即视为过期。每次计算时按 1 分钟的最小间隔自动触发一次清理，也可手动调用 `cleanupExpired()`（返回被清理的终端数）。
- **容量上限**：缓存终端数超过 `maxPreAlarmTerms`（默认 10000）时，按最近计算时间淘汰最久未使用的终端。
- **注册表注销**：`new NodeCalculate(key, ...)` 会以 `key` 注册到全局 `CalculateMap`（`ConcurrentHashMap`，并发安全）；用完可调用 `calculate.unregister()` 或 `CalculateMap.removeNodeCalculate(key)` 注销，避免注册表持续持有引用。
- **并发**：同一计算器内按 `termId` 的哈希使用固定 64 段锁，锁数量不随终端数增长。

```java
calculate.setPreAlarmExpireMillis(30 * 60 * 1000L); // 30 分钟未参与计算则清理
calculate.setMaxPreAlarmTerms(5000);
calculate.cleanupExpired();                         // 也可以手动触发清理
calculate.unregister();                             // 从 CalculateMap 注销
```

## 快速开始

### Maven 依赖

```xml
<dependency>
    <groupId>io.github.benwqq</groupId>
    <artifactId>algorithm</artifactId>
    <version>1.0</version>
</dependency>
```

### 使用示例

以“冷却塔回水温度”报警为例，温度大于等于 28℃ 或 30℃ 时触发报警。

**1. 定义业务数据**

```java
public class Temp implements BaseData {
    private LocalDateTime timeBase;
    private int t;

    @Override
    public String getTimeBaseStr() {
        return timeBase == null ? ""
                : timeBase.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    @Override
    public Object getMatchObj() {
        return t;
    }
    // getter / setter 略
}
```

**2. 定义报警等级**

```java
public class TempUp28 implements AlarmLevel {
    @Override
    public Integer getId() { return 2; }

    @Override
    public String getName() { return "冷却塔回水温度大于28度"; }

    @Override
    public int getPriority() { return 0; }

    @Override
    public boolean isSatisfied(BaseData baseData) {
        return (Integer) baseData.getMatchObj() >= 28;
    }

    @Override
    public Long getKeepTime() { return 30 * 60L; } // 最短持续时间，单位秒
}
```

**3. 实现判定规则**

```java
public class TempJudgeImpl extends BaseJudgeRuleImpl {
    private List<AlarmLevel> alarmLevels;
    // getter / setter 略
}
```

**4. 实现输出回调**

```java
public class OutPutInterfaceImpl implements OutPutInterface {
    @Override
    public List<TripleAlarm> outputAlarms(List<TripleAlarm> tripleAlarms, JudgeRule judgeRule) {
        // 处理报警结果
        return tripleAlarms;
    }
}
```

**5. 组装并开始计算**

```java
JudgeRule judgeRule = new TempJudgeImpl();
judgeRule.setAlarmLevels(Arrays.asList(new TempUp28(), new TempUp30()));

// 默认首尾相连模式；传入第四个参数 false 可切换为非首尾相连模式
NodeCalculate calculate = new NodeCalculate("1", judgeRule, new OutPutInterfaceImpl());

List<Node> nodes = new ArrayList<>();
Node node = new Node();
node.setTermId("12345");
Temp temp = new Temp();
temp.setT(29);
node.setData(temp);
nodes.add(node);
// ... 继续添加数据节点

// 同步：直接返回报警结果
List<TripleAlarm> alarms = calculate.syncBeginCalculate(nodes, "12345");

// 异步：提交到线程池执行，完成后触发 OutPutInterface 回调
calculate.asyncBeginCalculate(nodes, "12345");
```

更多完整示例见 [`example`](src/main/java/io/github/benwqq/algorithm/example) 包与 [`JudgeTest`](src/main/java/io/github/benwqq/algorithm/test/JudgeTest.java)。

## 日志

项目使用 SLF4J 记录日志，`pom.xml` 中附带可选的 `logback-classic` 依赖与默认配置 [`logback.xml`](src/main/resources/logback.xml)（控制台输出，INFO 级别）。使用方也可以替换为自己的 SLF4J 日志实现。

## 项目结构

```
src/main/java/io/github/benwqq/algorithm
├── calculate                   # 计算核心
│   ├── CalculateMap.java        # 计算器全局注册表
│   ├── FixedThreadPoolExecutor.java # 线程池
│   ├── JudgeRule.java           # 判定规则接口
│   ├── BaseJudgeRuleImpl.java   # 默认判定规则实现
│   ├── NodeCalculate.java       # 三点报警计算器（支持首尾相连/非首尾相连）
│   └── OutPutInterface.java     # 输出回调接口
├── data                        # 数据模型
│   ├── BaseData.java            # 业务数据抽象
│   ├── Node.java                # 数据节点
│   ├── AlarmLevel.java          # 报警等级
│   ├── TripleAlarm.java         # 报警结果（起点/持续点/结束点）
│   ├── ResultNode.java          # 判定结果
│   └── CalculateResult.java     # 计算结果
├── example                     # 使用示例（温度报警）
│   ├── Temp.java
│   ├── TempUp28.java
│   ├── TempUp30.java
│   ├── TempJudgeImpl.java
│   └── OutPutInterfaceImpl.java
└── test
    └── JudgeTest.java           # 示例入口
src/main/resources/logback.xml  # 默认日志配置
src/test/java/...               # 单元测试
```

## 构建与测试

```bash
mvn clean test
mvn clean package
```

项目使用 Maven 构建，源码编码为 UTF-8。

## License

[Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)
