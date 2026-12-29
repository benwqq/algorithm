# Changelog

本项目遵循 [语义化版本](https://semver.org/lang/zh-CN/)。
1.0.0 之前（原 `pom.xml` 版本号为 `1.0`）未单独维护变更记录，`1.0.0` 为首次正式开源发布版本。

## [1.0.0] - 2026-12-29

### 新增

- **接入最短持续时间校验**：`NodeCalculate` 在输出每条报警前调用 `judgeRule.judgeTime` 校验 `AlarmLevel.getKeepTime()`（单位秒）；未达到最短持续时间的报警不输出，未结束的报警仍缓存以继续累计持续时间。
- 新增 API 契约说明（README）及单元测试，覆盖 `keepTime` 过滤与跨批次累计、回调返回 `null`/抛异常、未配置校验、有界线程池饱和拒绝等场景，全部测试 43 个通过。
- 新增 [Apache License 2.0](LICENSE) 许可证文件。
- 新增 GitHub Actions CI 工作流（push / pull request 在 JDK 8、17 上执行 `mvn test`）。
- `FixedThreadPoolExecutor` 新增可注入 `RejectedExecutionHandler` 的构造器。

### 变更

- **重构 `NodeCalculate` 状态机**：由原先依赖动态偏移上界的统一循环（`i < nodes.size() + maxTempI`）改为每个 `AlarmLevel` 独立推进的 `processLevel` 状态机，保留首尾相连/非首尾相连、跨批次恢复、`isLastNode` 等原有语义。
- **统一 API 契约**：
  - `syncBeginCalculate` 始终返回非 null 列表；非法输入、回调返回 `null`、计算或回调异常均返回空列表并记录日志。
  - `asyncBeginCalculate` 与 `sync` 一致校验输入，并统一捕获计算/回调异常。
  - 三/四参构造器及 `setJudgeRule` / `setOutputInterface` 对 `null` 参数快速失败；未配置时计算入口抛出 `IllegalStateException`。
  - 去掉类级 `@Setter`，仅暴露必要的 setter；`key` 改为 `final`，规则/回调等字段改为 `volatile`。
- **线程池改为有界队列**：`FixedThreadPoolExecutor` 由无界 `LinkedBlockingQueue` 改为有界 `ArrayBlockingQueue`（默认容量 1024），`maximumPoolSize` 真正生效；`NodeCalculate` 异步任务饱和时由调用线程执行作为背压，若当前线程正在执行计算/回调（持有终端锁）则直接拒绝并记录 ERROR，避免持锁重入导致死锁或无限递归。
- 同一批次多等级报警输出按 `AlarmLevel.getPriority()` 升序排列（原为 `HashMap` 桶序）。
- `NodeCalculate` 的 `PREALARM_MAP` 更新改为按未结束报警集合更新，与 `keepTime` 过滤解耦。
- 示例包 `example` 与 `JudgeTest` 从 `src/main/java` 移至 `src/test/java`，不再打入发布 jar；清理示例中的草稿代码、注释掉的调试输出与 `printStackTrace`。
- `pom.xml` 版本号 `1.0` → `1.0.0`，修正 `url` / `scm` 中 `aglorithm` 拼写为 `algorithm`。
- `release` 工作流移除 `-DskipTests`，发布前会执行测试。

### 修复

- 修复 `keepTime` 为 `null` 或 `<= 0` 时，无 `mid` 节点的报警（或 `start` 与 `mid` 时间相同）被误判未达标而丢失的问题：现表示不要求最短持续时间，只要存在 `start` 即视为满足。
- 修复自定义 `JudgeRule.judgeTime` 返回 `null` 时静默丢弃全部报警的问题：现按未达标处理，并在每次计算中记录一次 WARN。
- 修复非契约 `JudgeRule` 返回非 0 `status` 但未生成报警时的 `IndexOutOfBoundsException`。
- 修复示例 `GpsData.getTimeBase()` 判空字段用错导致的潜在 NPE，移除 `printStackTrace`。
- 修复线程池 `keepAlive` 为 0 时调用 `allowCoreThreadTimeOut(true)` 抛异常的边界问题。

### 升级注意事项（1.0 → 1.0.0）

- **`judgeTime` 已参与输出过滤**：自定义 `JudgeRule` 实现（非 `BaseJudgeRuleImpl`）必须按契约实现 `judgeTime`，返回 `null` 或 `isNode=false` 视为未达标。
- **`keepTime` 语义收紧**：`keepTime` 为 `null` 或 `<= 0` 表示不要求最短持续时间；为正数时要求 `start -> mid` 持续时间严格大于 `keepTime`，未达标报警不再输出。若此前依赖“报警启动即输出”，请将 `keepTime` 设为 0。
- `example` 包不再包含在发布 jar 中，直接引用这些示例类的下游需自行迁移或复制。
- 同一批次多等级报警输出顺序改为按 `priority` 升序排列。
- 饱和时在回调/计算线程内重入提交的异步任务会被拒绝并记录 ERROR 日志，业务侧应避免在 `OutPutInterface` 回调中重入调用 `asyncBeginCalculate`。

### 贡献者

- benwqq
