package com.starrynight.paperkite.shizuku;

interface IClipboardUserService {
    String getPrimaryClipText() = 1;
    boolean hasPrimaryClipText() = 2;
    void init(IBinder callerToken) = 5;
    boolean isClipboardServiceHealthy() = 8;
    void destroy() = 16777114;
}
