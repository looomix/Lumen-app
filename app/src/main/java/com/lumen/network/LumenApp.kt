package com.lumen.network

import android.app.Application

/**
 * 进程入口。
 *
 * 这里**不预热 Go 引擎**：liblumenengine.so 体积 9 MB 左右，加载本身要几十毫秒，
 * 而只有真正开启隧道时才需要它；提前加载只会拖慢冷启动，也会让只浏览界面的
 * 进程无谓地背上一套 Go 运行时。
 *
 * 引擎在 LumenVpnService 的 IO 协程里按需加载（GoEngine.available 是 lazy 的），
 * 失败会走「三条通道均不可用」的明确报错，不会在 JNI 调用点直接崩。
 */
class LumenApp : Application()
