package io.github.benwqq.algorithm.test;

import io.github.benwqq.algorithm.calculate.JudgeRule;
import io.github.benwqq.algorithm.calculate.NodeCalculate;
import io.github.benwqq.algorithm.data.AlarmLevel;
import io.github.benwqq.algorithm.data.Node;
import io.github.benwqq.algorithm.data.TripleAlarm;
import io.github.benwqq.algorithm.example.*;
import io.github.benwqq.algorithm.calculate.OutPutInterface;

import java.util.ArrayList;
import java.util.List;

public class JudgeTest {
    public static void main(String[] args) {
        JudgeRule subJudgeRule = new TempJudgeImpl();
        List<AlarmLevel> alarmLevelList = new ArrayList<>();
        TempUp28 tempUp28 = new TempUp28();
        TempUp30 tempUp30 = new TempUp30();
        alarmLevelList.add(tempUp28);
        alarmLevelList.add(tempUp30);
        subJudgeRule.setAlarmLevels(alarmLevelList);
        OutPutInterface outputInterface = new OutPutInterfaceImpl();
        List<Node> nodes = new ArrayList<>();
        Node node1 = new Node();
        node1.setTermId("12345");
        Temp temp1 = new Temp();
        temp1.setT(29);
        node1.setData(temp1);
        nodes.add(node1);
        Node node2 = new Node();
        node2.setTermId("12345");
        Temp temp2 = new Temp();
        temp2.setT(30);
        node2.setData(temp2);
        nodes.add(node2);
        Node node3 = new Node();
        node3.setTermId("12345");
        Temp temp3 = new Temp();
        temp3.setT(32);
        node3.setData(temp3);
        nodes.add(node3);
        Node node4 = new Node();
        node4.setTermId("12345");
        Temp temp4 = new Temp();
        temp4.setT(25);
        node4.setData(temp4);
        nodes.add(node4);
        Node node5 = new Node();
        node5.setTermId("12345");
        Temp temp5 = new Temp();
        temp5.setT(24);
        node5.setData(temp5);
        nodes.add(node5);
        Node node6 = new Node();
        node6.setTermId("12345");
        Temp temp6 = new Temp();
        temp6.setT(24);
        node6.setData(temp6);
        nodes.add(node6);
        Node node7 = new Node();
        node7.setTermId("12345");
        Temp temp7 = new Temp();
        temp7.setT(28);
        node7.setData(temp7);
        nodes.add(node7);
        Node node8 = new Node();
        node8.setTermId("12345");
        Temp temp8 = new Temp();
        temp8.setT(29);
        node8.setData(temp8);
        nodes.add(node8);
        Node node9 = new Node();
        node9.setTermId("12345");
        Temp temp9 = new Temp();
        temp9.setT(30);
        node9.setData(temp9);
        nodes.add(node9);
        Node node10 = new Node();
        node10.setTermId("12345");
        Temp temp10 = new Temp();
        temp10.setT(31);
        node10.setData(temp10);
        nodes.add(node10);
//		List<TripleAlarm> tas = judgeNodes(nodes,"12345");
//		for(TripleAlarm temp:tas){
//			System.out.println(temp.getStart().getTemp().getSpeed()+","+temp.getMid().getTemp().getSpeed()+","+temp.getEnd().getTemp().getSpeed());
//		}
        //异步会调用回调方法，同步直接返回结果
        NodeCalculate nc2 = new NodeCalculate("1", subJudgeRule, outputInterface);
//        nc2.asyncBeginCalculate(nodes, "12345");
//        List<TripleAlarm> tripleAlarms = nc2.syncBeginCalculate(nodes, "12345");
        List<TripleAlarm> tripleAlarms = nc2.syncBeginCalculate(nodes, "12345");
        nc2.asyncBeginCalculate(nodes, "12345");
        nc2.asyncBeginCalculate(nodes, "12345");
        nc2.asyncBeginCalculate(nodes, "12345");
        nc2.asyncBeginCalculate(nodes, "12345");
        nc2.asyncBeginCalculate(nodes, "12345");
        nc2.asyncBeginCalculate(nodes, "12345");
        System.out.println(Thread.currentThread().getName());
    }
}
