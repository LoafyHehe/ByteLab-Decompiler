package android.app;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;

public class ActivityManager {
    public static class MemoryInfo {
        public long availMem = 0L;
        public long totalMem = 0L;
        public boolean lowMemory = false;
    }

    public void getMemoryInfo(MemoryInfo outInfo) {
        if (outInfo == null) return;
        Runtime rt = Runtime.getRuntime();
        long jvmFree = Math.max(0L, rt.maxMemory() - (rt.totalMemory() - rt.freeMemory()));
        long totalSys = 4096L * 1024L * 1024L;
        long freeSys = jvmFree + 1024L * 1024L * 1024L;
        try {
            Object osBean = ManagementFactory.getOperatingSystemMXBean();
            Method mTotal = osBean.getClass().getMethod("getTotalMemorySize");
            Method mFree = osBean.getClass().getMethod("getFreeMemorySize");
            mTotal.setAccessible(true);
            mFree.setAccessible(true);
            Object t = mTotal.invoke(osBean);
            Object f = mFree.invoke(osBean);
            if (t instanceof Number && ((Number) t).longValue() > 0L) {
                totalSys = ((Number) t).longValue();
            }
            if (f instanceof Number && ((Number) f).longValue() >= 0L) {
                freeSys = ((Number) f).longValue();
            }
        } catch (Throwable ignored) {
        }
        outInfo.totalMem = totalSys;
        outInfo.availMem = freeSys;
        outInfo.lowMemory = freeSys < 256L * 1024L * 1024L;
    }
}
