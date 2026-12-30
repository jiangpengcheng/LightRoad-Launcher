package android.database;

import java.util.Arrays;

public final class Cursor {
    public String[] fields={"name","address","longitude","latitude","poiid",
            "navilongitude","navilatitude","poitype"};
    private final Object[][] rows;
    private int index=-1;
    public boolean closed;
    public Cursor(Object[]... rows) { this.rows=rows; }
    public int getColumnIndex(String key) { return Arrays.asList(fields).indexOf(key); }
    public boolean moveToNext() { return ++index<rows.length; }
    public double getDouble(int i) { return isNull(i)?0:((Number)rows[index][i]).doubleValue(); }
    public int getInt(int i) { return (int)getDouble(i); }
    public String getString(int i) { return (String)rows[index][i]; }
    public boolean isNull(int i) { return rows[index][i]==null; }
    public void close() { closed=true; }
}
