package cn.lightroad.home;

import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Display-only, short-lived data. The route itself is drawn by AMap. */
final class Turn {
    final boolean simulated;
    final int icon;
    final String distance, action, road, remaining;
    final String currentRoad, destination, eta, then, leftDistance, duration;
    final float progress;
    private static final Pattern ARRIVAL = Pattern.compile(
            "(?:^|[^0-9])([01]?[0-9]|2[0-3])[:：]([0-5][0-9])(?:$|[^0-9])");
    private static final String[] LABELS = {
        "请看地图", "", "左转", "右转", "向左前方", "向右前方", "向左后方", "向右后方",
        "掉头", "直行", "途经点", "进入环岛", "驶出环岛", "服务区", "收费站", "目的地",
        "隧道", "进入环岛", "驶出环岛", "向右掉头", "顺行", "环岛左转", "环岛右转",
        "环岛直行", "环岛掉头", "环岛左转", "环岛右转", "环岛直行", "环岛掉头"
    };

    Turn(boolean simulation, int raw, int compat, int meters, String next, String current,
         int left, int total, int seconds, String displaySegment, String displayLeft, String displayTime) {
        this(simulation,raw,compat,meters,next,current,left,total,seconds,displaySegment,displayLeft,
                displayTime,null,null,-1,-1,null);
    }

    Turn(boolean simulation, int raw, int compat, int meters, String next, String current,
         int left, int total, int seconds, String displaySegment, String displayLeft, String displayTime,
         String arrival, String endName, int followingIcon, int followingMeters,
         String followingRoad) {
        simulated = simulation;
        int code = normalize(raw);
        icon = code == 0 ? normalize(compat) : code;
        action = LABELS[icon];
        distance = icon == 0 ? "导航中" : meters == 0 ? "当前" : formatDistance(meters,displaySegment);
        String name = clean(next);
        currentRoad = clean(current);
        road = !name.isEmpty() ? name : (currentRoad.isEmpty() ? "" : "当前 · "+currentRoad);
        destination = clean(endName);
        eta = arrivalTime(arrival,seconds,System.currentTimeMillis());
        // AMap 9.1 gives both distances from the car. Its "随后" starts at the
        // upcoming turn (e.g. the two raw distances 20 and 158 yield 138 m).
        int following = normalize(followingIcon);
        if (icon==0 || icon==15 || following==0 || meters<0 || followingMeters<=meters
                || (left>=0 && followingMeters>left)) {
            then = "";
        } else {
            String after = clean(followingRoad);
            String label = LABELS[following];
            if (following==10 || following==13 || following==14 || following==15) label = "到达"+label;
            if (following==16) label = "进入隧道";
            String segment = formatDistance(followingMeters-meters,null).replace(" ","");
            then = segment + "后" + label
                    + (after.isEmpty() || after.equals(name) || following==15 ? "" : " · "+after);
        }
        progress = total > 0 && left >= 0 && left <= total ? 1f-left/(float)total : -1;
        leftDistance = left >= 0 ? formatDistance(left,displayLeft) : "";
        String summary = leftDistance.isEmpty() ? "" : "剩余 "+leftDistance;
        // Prefer the car edition's own wording and rounding (e.g. 609 s is "10分钟").
        String time = clean(displayTime);
        if (time.length() > 16) time = "";
        if (time.isEmpty() && seconds > 0) {
            long minutes = (seconds+59L)/60;
            time = minutes >= 60 ? minutes/60+" 小时" : "";
            if (minutes%60 != 0) time += minutes%60+" 分钟";
        }
        duration = time;
        if (!duration.isEmpty()) summary += (summary.isEmpty() ? "" : "   ·   ")+duration;
        remaining = summary;
    }

    // AMap can include a prefix or “到达”. The dashboard supplies the label.
    // Estimate only on a fresh guide frame, never on a separate timer.
    static String arrivalTime(String display, int seconds, long now) {
        String value = clean(display);
        if (!value.isEmpty()) {
            Matcher time = ARRIVAL.matcher(value);
            if (time.find()) {
                String hour = time.group(1);
                return (hour.length()==1 ? "0"+hour : hour)+":"+time.group(2);
            }
        }
        if (seconds<=0 || seconds>=86400) return "";
        long when = now+seconds*1000L;
        int minutes = (int)(((when+TimeZone.getDefault().getOffset(when))/60000L)%1440);
        return (minutes<600 ? "0" : "")+minutes/60+(minutes%60<10 ? ":0" : ":")+minutes%60;
    }

    private static int normalize(int icon) {
        if (icon == 65) return 4;
        if (icon == 66) return 5;
        return icon >= 2 && icon < LABELS.length ? icon : 0;
    }

    static String clean(String value) {
        if (value == null || value.length() > 100) return "";
        for (int i=0; i<value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isISOControl(c) || Character.getType(c) == Character.FORMAT) return "";
        }
        value = value.trim();
        return "null".equalsIgnoreCase(value) ? "" : value;
    }

    private static String formatDistance(int meters, String display) {
        // The floating map displays 2379 m as 2.3 km. Preserve that precision.
        String label = clean(display);
        if (!label.isEmpty() && label.length() <= 14) return label;
        if (meters < 1000) return meters+" 米";
        int tenths = meters/100;
        return tenths/10 + (tenths%10 == 0 ? "" : "."+tenths%10) + " 公里";
    }

    boolean matches(Turn other) {
        return other != null && simulated == other.simulated && icon == other.icon
                && progress == other.progress && distance.equals(other.distance)
                && road.equals(other.road) && currentRoad.equals(other.currentRoad)
                && destination.equals(other.destination) && eta.equals(other.eta)
                && then.equals(other.then) && leftDistance.equals(other.leftDistance)
                && duration.equals(other.duration);
    }
}
