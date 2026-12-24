package com.example.core.sandbox;

import android.os.ParcelFileDescriptor;

interface ISandboxInspector {
    String inspectReadOnlyFd(in ParcelFileDescriptor pfd, String fileName, int maxBytesLimit, int maxArchiveEntries, long timeoutMs);
    String runDisposableDryTrace(in ParcelFileDescriptor pfd, String fileName, boolean blockNetwork, int maxMemoryMb, long timeoutMs);
    String getProcessIsolationInfo();
}
