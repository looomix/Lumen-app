package com.lumen.network

import android.app.Application

/**
 * 进程入口。
 *
 * 这里**故意不预热 Go 引擎**：liblumenengine.so 和 libwg-go.so 各带一套 Go 运行时，
 * 若先把 lumenengine 载入、随后在 VpnService 里构造 GoBackend 再载入 libwg-go，
 * 实测会在这台机器上稳定地 signal 11（native 段错误）——两套运行时的信号处理/地址空间
 * 初始化顺序反了。v1.4.4 的顺序是 wg-go → lumenengine，一直正常。
 *
 * 所以预热挪到 [com.lumen.network.core.LumenVpnService] 里，在 GoBackend 构造完成之后再做，
 * 既保住「第二次连接不再卡半秒」，也不碰这条死亡顺序。
 */
class LumenApp : Application()
