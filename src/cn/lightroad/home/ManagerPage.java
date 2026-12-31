package cn.lightroad.home;

import android.graphics.Point;

public final class ManagerPage extends cn.lightroad.manager.Monitor {
    @Override protected int contentWidth(Point screen) { return screen.x-ModuleHost.width(screen); }
    @Override protected boolean lightTheme() {
        return getParent() instanceof Home && Home.light(((Home)getParent()).prefs);
    }
}
