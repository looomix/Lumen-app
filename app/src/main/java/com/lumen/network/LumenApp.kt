package com.lumen.network

import android.app.Application
import com.lumen.network.core.GoEngine

/**
 * 只做一件事：在进程启动时把 Go 引擎的 .so 从磁盘加载进来。
 *
 * loadLibrary 在冷启动要 100–300ms（三个 ABI 的 .so 都在 8MB 量级）。
 * 放在这里用后台线程预热，用户点连接时 [GoEngine.available] 已经就绪，
 * 不会出现「点了一下，界面先卡半秒」。
 */
class LumenApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Thread({ GoEngine.available }, "lumen-engine-preload").start()
    }
}
