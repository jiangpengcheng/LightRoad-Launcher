package cn.lightroad.home;

import java.util.TimeZone;

/** Plain JVM tests for the display model. No Android classes or map data. */
public final class TurnTest {
    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    public static void main(String[] args) {
        Turn left = new Turn(false,2,3,66,"孝女路","学士路",2500,2500,609,null,null,"10分钟");
        check(left.icon == 2 && "左转".equals(left.action), "prefer NEW_ICON");
        check("66 米".equals(left.distance) && "孝女路".equals(left.road), "turn text");
        check("剩余 2.5 公里   ·   10分钟".equals(left.remaining), "match AMap time");
        check("学士路".equals(left.currentRoad) && "2.5 公里".equals(left.leftDistance)
                && "10分钟".equals(left.duration), "separate route details");
        check(left.progress == 0f, "route start");
        Turn precise = new Turn(false,3,3,180,"庆春路","孝女路",2379,2546,540,"180米","2.3公里","9分钟");
        check("180米".equals(precise.distance) && "剩余 2.3公里   ·   9分钟".equals(precise.remaining), "match car display");
        Turn right = new Turn(true,-1,3,320,null,"学士路",8300,14500,1080,null,null,null);
        check(right.simulated && right.icon == 3 && "右转".equals(right.action), "ICON fallback");
        check("当前 · 学士路".equals(right.road) && right.remaining.endsWith("18 分钟"), "fallback text");
        check(!left.matches(right) && right.matches(right), "change detection");
        Turn unknown = new Turn(false,999,999,0,"a\nb","\u202ex",101,100,-1,null,null,"null");
        check("请看地图".equals(unknown.action) && unknown.road.isEmpty(), "unsupported and invalid data");
        check(unknown.progress < 0 && "剩余 101 米".equals(unknown.remaining), "invalid progress");
        check(unknown.currentRoad.isEmpty() && unknown.destination.isEmpty() && unknown.duration.isEmpty()
                && unknown.eta.isEmpty() && unknown.then.isEmpty(), "missing detail fields");
        Turn detail = new Turn(false,3,3,24,"宏泰西街","广泽西街",9200,10000,1260,"24米","9.2公里","21分钟",
                "预计23:45到达"," 测试目的地 ",3,208,"宏泰东街");
        check("23:45".equals(detail.eta) && "测试目的地".equals(detail.destination), "arrival and destination");
        check("184米后右转 · 宏泰东街".equals(detail.then), "distance from first turn");
        check("9.2公里".equals(detail.leftDistance) && "21分钟".equals(detail.duration), "no extra units");
        Turn noDetail = new Turn(false,3,3,24,"宏泰西街","广泽西街",-1,-1,-1,null,null,null,
                "25:73"," null ",999,184,"宏泰东街");
        check(noDetail.eta.isEmpty() && noDetail.destination.isEmpty() && noDetail.then.isEmpty()
                && noDetail.leftDistance.isEmpty(), "invalid optional fields");
        Turn fork = new Turn(false,3,3,24,"宏泰西街","广泽西街",2300,2400,0,null,null,null,
                "9：04","测试目的地",66,208,"宏泰西街");
        check("09:04".equals(fork.eta) && "184米后向右前方".equals(fork.then), "second fork and repeat road");
        Turn observed = new Turn(false,3,3,20,"红军营东路","无名道路",6700,6700,1260,"20米","6.7公里","21分钟",
                "19:38","测试终点",3,158,"北苑小街");
        check("138米后右转 · 北苑小街".equals(observed.then), "same distance as portrait AMap guidance");
        TimeZone zone = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("GMT+08:00"));
            check("00:01".equals(Turn.arrivalTime(null,120,15*3600000L+59*60000L)), "clock crosses midnight");
            check("08:02".equals(Turn.arrivalTime("无",120,0)), "use valid seconds");
            check(Turn.arrivalTime("?",Integer.MAX_VALUE,0).isEmpty(), "ignore implausible time");
        } finally { TimeZone.setDefault(zone); }
        check(new Turn(false,65,-1,0,null,null,0,1,0,null,null,null).icon == 4, "left fork");
        check(new Turn(false,66,-1,0,null,null,0,1,0,null,null,null).icon == 5, "right fork");
        System.out.println("PASS TurnTest");
    }
}
