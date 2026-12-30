package cn.lightroad.home;

import java.time.Instant;
import java.util.TimeZone;

/** Deterministic desktop JVM test. No location or network input. */
public final class SunlightTest {
    private static void expect(boolean day, String utc, double lat, double lon) {
        long t = Instant.parse(utc).toEpochMilli();
        if (Sunlight.day(t, lat, lon) != day)
            throw new AssertionError(utc + " at " + lat + "," + lon + " expected day=" + day);
    }

    public static void main(String[] args) {
        TimeZone saved = TimeZone.getDefault();
        try {
            for (String zone : new String[]{"Asia/Shanghai", "America/Los_Angeles", "UTC"}) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone));
                // Same Beijing local hour, opposite seasons. Same UTC instant, different cities.
                expect(true,  "2024-06-20T21:30:00Z", 39.9, 116.4);
                expect(false, "2024-12-20T21:30:00Z", 39.9, 116.4);
                expect(true,  "2024-06-21T11:10:00Z", 39.9, 116.4);
                expect(false, "2024-12-21T11:10:00Z", 39.9, 116.4);
                expect(false, "2024-12-21T10:00:00Z", 39.9, 116.4);
                expect(true,  "2024-12-21T10:00:00Z", 43.8, 87.6);
                // Equatorial sunrise and sunset, including the apparent horizon correction.
                expect(false, "2024-03-20T06:03:00Z", 0, 0);
                expect(true,  "2024-03-20T06:06:00Z", 0, 0);
                expect(true,  "2024-03-20T18:09:00Z", 0, 0);
                expect(false, "2024-03-20T18:13:00Z", 0, 0);
                expect(true,  "2024-02-29T00:00:00Z", 0, 180);
                expect(true,  "2024-02-29T00:00:00Z", 0, -180);
                expect(false, "2024-02-29T00:00:00Z", 0, 0);
                expect(true,  "2025-03-01T18:00:00Z", 0, -90);
                expect(false, "2025-03-01T18:00:00Z", 0, 90);
                for (int hour = 0; hour < 24; hour++) {
                    String at = "T" + (hour < 10 ? "0" : "") + hour + ":00:00Z";
                    for (double lat : new double[]{70, 90, -70, -90}) {
                        expect(lat > 0, "2025-06-21" + at, lat, 0);
                        expect(lat < 0, "2025-12-21" + at, lat, 0);
                    }
                }
            }
        } finally {
            TimeZone.setDefault(saved);
        }
        System.out.println("PASS SunlightTest");
    }
}
