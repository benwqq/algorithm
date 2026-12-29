package io.github.benwqq.algorithm.test;

import io.github.benwqq.algorithm.calculate.JudgeRule;
import io.github.benwqq.algorithm.calculate.NodeCalculate;
import io.github.benwqq.algorithm.example.OutPutInterfaceImpl;
import io.github.benwqq.algorithm.example.Temp;
import io.github.benwqq.algorithm.example.TempJudgeImpl;
import io.github.benwqq.algorithm.example.TempUp28;
import io.github.benwqq.algorithm.example.TempUp30;
import io.github.benwqq.algorithm.data.Node;
import io.github.benwqq.algorithm.data.TripleAlarm;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 示例入口：温度持续超过阈值 30 分钟后回落，输出报警（演示用，不是单元测试）
 */
public class JudgeTest {

    public static void main(String[] args) {
        JudgeRule judgeRule = new TempJudgeImpl();
        judgeRule.setAlarmLevels(Arrays.asList(new TempUp28(), new TempUp30()));

        NodeCalculate calculate = new NodeCalculate("demo", judgeRule, new OutPutInterfaceImpl());
        try {
            // 每 10 分钟一个采样点：温度从 10:00 起持续高于 28/30℃，11:00 回落到 25℃
            List<Node> nodes = series("12345", LocalDateTime.of(2024, 1, 1, 10, 0), 10,
                    29, 30, 32, 33, 34, 35, 25);
            List<TripleAlarm> alarms = calculate.syncBeginCalculate(nodes, "12345");
            System.out.println("alarm count: " + alarms.size());
        } finally {
            calculate.unregister();
        }
    }

    private static List<Node> series(String termId, LocalDateTime start, int stepMinutes, int... values) {
        List<Node> nodes = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            Temp temp = new Temp();
            temp.setTimeBase(start.plusMinutes((long) i * stepMinutes));
            temp.setT(values[i]);
            Node node = new Node();
            node.setTermId(termId);
            node.setData(temp);
            nodes.add(node);
        }
        return nodes;
    }
}
