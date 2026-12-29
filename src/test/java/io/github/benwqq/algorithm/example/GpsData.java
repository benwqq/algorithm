package io.github.benwqq.algorithm.example;

import io.github.benwqq.algorithm.data.BaseData;
import lombok.Getter;
import lombok.Setter;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;

@Setter
@Getter
public class GpsData implements BaseData {
    //SIM卡id
    private String sim;
    //经度
    private Double gps_x;
    //维度
    private Double gps_y;
    //读书
    private Integer speed;
    //方向
    private Double direction;
    //是否精确定位
    private Integer isLocated;
    //定位时间
    private String locateTime;
    private Date readlocateTime;
    //里程
    private Float mileage;
    //车辆状态
    private String vehicleStatus;
    //油量数据
    private Float oilData;
    //倒桶的重量数据
    private Float weighData;
    //RFID数据
    private String rfids;
    //工作状态
    private Integer com1;
    private Integer com2;
    private Integer com3;
    private Integer com4;
    private Integer com5;
    //通信服务器时间
    private String sysTime;
    private Date realSystemTime;

    public void setLocateTime(String locateTime) {
        this.locateTime = locateTime;
        this.readlocateTime = toDate(locateTime, "yyyy-MM-dd HH:mm:ss");
    }

    public void setSysTime(String sysTime) {
        this.sysTime = sysTime;
        this.realSystemTime = toDate(sysTime, "yyyy-MM-dd HH:mm:ss");
    }

    public void setRealSystemTime(Date realSystemTime) {
        this.realSystemTime = realSystemTime;
    }

    public static Date toDate(String date, String reg) {
        if (date == null || reg == null) return null;
        try {
            return new SimpleDateFormat(reg).parse(date);
        } catch (ParseException e) {
            return null;
        }
    }

    @Override
    public LocalDateTime getTimeBase() {
        if (readlocateTime == null) return null;
        ZoneId zoneId = ZoneId.systemDefault();
        return LocalDateTime.ofInstant(readlocateTime.toInstant(), zoneId);
    }

    @Override
    public String getTimeBaseStr() {
        String timeStr = "";
        if (getTimeBase() != null) {
            timeStr = getTimeBase().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        }
        return timeStr;
    }

    @Override
    public Object getMatchObj() {
        return speed;
    }
}