package android.os;

public final class Debug {
    public static class MemoryInfo {
        public int totalPss = 0;
        public int nativePss = 0;
        public int dalvikPss = 0;
    }

    public static void getMemoryInfo(MemoryInfo memoryInfo) {
        if (memoryInfo == null) return;
        Runtime rt = Runtime.getRuntime();
        int usedKb = (int) Math.max(1L, (rt.totalMemory() - rt.freeMemory()) / 1024L);
        memoryInfo.dalvikPss = usedKb;
        memoryInfo.totalPss = usedKb;
        memoryInfo.nativePss = 0;
    }
}
