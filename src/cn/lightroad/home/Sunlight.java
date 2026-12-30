package cn.lightroad.home;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.TimeZone;

/** NOAA solar position estimate. https://gml.noaa.gov/grad/solcalc/solareqns.PDF */
final class Sunlight {
    private static final double HORIZON = Math.cos(Math.toRadians(90.833));

    private Sunlight() {}

    /** Epoch milliseconds and degrees, positive north and east. */
    static boolean day(long epochMillis, double latitude, double longitude) {
        GregorianCalendar utc = new GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.US);
        utc.setTimeInMillis(epochMillis);
        double minutes = utc.get(Calendar.HOUR_OF_DAY) * 60 + utc.get(Calendar.MINUTE)
                + utc.get(Calendar.SECOND) / 60.0 + utc.get(Calendar.MILLISECOND) / 60000.0;
        int days = utc.isLeapYear(utc.get(Calendar.YEAR)) ? 366 : 365;
        double g = (2 * Math.PI / days) * (utc.get(Calendar.DAY_OF_YEAR) - 1.5 + minutes / 1440);
        double c = Math.cos(g), s = Math.sin(g), c2 = Math.cos(2 * g), s2 = Math.sin(2 * g);
        double equation = 229.18 * (0.000075 + 0.001868 * c - 0.032077 * s
                - 0.014615 * c2 - 0.040849 * s2);
        double declination = 0.006918 - 0.399912 * c + 0.070257 * s
                - 0.006758 * c2 + 0.000907 * s2
                - 0.002697 * Math.cos(3 * g) + 0.001480 * Math.sin(3 * g);
        double hourAngle = Math.toRadians((minutes + equation) / 4 + longitude - 180);
        double lat = Math.toRadians(latitude);
        // Compare altitude directly. This works even where the sun never crosses the horizon.
        double elevationSin = Math.sin(lat) * Math.sin(declination)
                + Math.cos(lat) * Math.cos(declination) * Math.cos(hourAngle);
        return elevationSin >= HORIZON;
    }
}
