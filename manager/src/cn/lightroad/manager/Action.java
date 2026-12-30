package cn.lightroad.manager;

/** Fixed operations only. No shell text is ever accepted from the UI or intents. */
final class Action {
    private Action() {}

    static boolean accepts(int uid, String pkg) {
        return uid>=10000 && acceptsPackage(uid,pkg);
    }

    static boolean acceptsPackage(int uid, String pkg) {
        return uid>=1000 && uid<100000 && pkg!=null
            && pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
            && !"com.android.systemui".equals(pkg) && !"com.android.settings".equals(pkg)
            && !"com.android.providers.settings".equals(pkg) && !"com.android.packageinstaller".equals(pkg)
            && !"cn.lightroad.manager".equals(pkg);
    }

    private static String session(long deadline) {
        if(deadline<=0) throw new IllegalArgumentException("invalid deadline");
        return "case \"$(/system/bin/id)\" in uid=0'('*) ;; *) exit 41 ;; esac; "
             + "read up rest < /proc/uptime || exit 42; "
             + "case \"$(( ${up%%.*} < "+deadline+" ))\" in 1) ;; *) exit 43 ;; esac; ";
    }

    static String packageState(int uid, String pkg, boolean enable, int sdk, long deadline) {
        if(!acceptsPackage(uid,pkg)) throw new IllegalArgumentException("invalid target");
        // Android 4.x PackageManager's dump contains one userId= field per package record.
        // Limit the query and change to the selected package. Never edit the APK itself.
        return session(deadline)
             + "owner=$(/system/bin/dumpsys package "+pkg+" | while read field rest; do "
             + "case \"$field\" in userId=*) echo \"${field#userId=}\"; break ;; esac; done); "
             + "case \"$owner\" in "+uid+") ;; *) exit 42 ;; esac; "
             + "/system/bin/pm "+(enable?"enable ":"disable ")+(sdk>=17?"--user 0 ":"")
             + pkg+" || exit 44; echo LR_DONE";
    }

    static String command(int pid, int uid, long start, String pkg, boolean app,
                          int sdk, long deadline) {
        if(pid<=1 || !accepts(uid,pkg) || start<=0)
            throw new IllegalArgumentException("invalid target");
        // Recheck after any su prompt. Field 22 is #20 following the final ") ".
        // Fail closed if procfs is unreadable, the task exited, or a PID was reused.
        String prefix="/proc/"+pid+"/";
        return session(deadline)
             + "who=; while read k u rest; do case \"$k\" in Uid:) who=$u; break ;; esac; done < "
             + prefix+"status; case \"$who\" in "+uid+") ;; *) exit 42 ;; esac; "
             + "s=$(/system/bin/cat "+prefix+"stat) || exit 42; "
             + "set -f; set -- ${s##*) }; case \"${20}\" in "+start+") ;; *) exit 42 ;; esac; "
             + (app ? "/system/bin/am force-stop "+(sdk>=17?"--user 0 ":"")+pkg
                    : "kill -9 "+pid)
             + " || exit 44; echo LR_DONE";
    }
}
