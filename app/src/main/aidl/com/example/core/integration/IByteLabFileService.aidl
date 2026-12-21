package com.example.core.integration;

import android.os.ParcelFileDescriptor;

/**
 * Optional Shizuku UserService interface for read-only APK/artifact access on authorized devices.
 * ByteLab never requires root or Shizuku; SAF remains the default zero-permission path.
 */
interface IByteLabFileService {
    String getFileStatJson(String path);
    byte[] readFileChunk(String path, long offset, int maxBytes);
    ParcelFileDescriptor openReadOnlyFd(String path);
    void destroy();
}
