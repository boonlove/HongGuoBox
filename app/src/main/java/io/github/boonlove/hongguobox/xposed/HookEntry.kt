package io.github.boonlove.hongguobox.xposed

import android.util.Log
import io.github.boonlove.hongguobox.BuildConfig
import io.github.libxposed.api.XposedModule

/** 模块日志 tag。 */
const val TAG = "HongguoBox"

/**
 * 一个可按包名分发的 hook 集合。
 *
 * <p>每个目标 App 一个实现，各自单独写在 .kt 中。具体命中哪些包由 [ModuleMain]
 * 统一维护的「包名 → hook」映射决定，本接口只负责在匹配到的进程里安装 hook。
 * 新增一个 App 的支持时，新增一个实现并在 [ModuleMain] 的映射表中登记即可。
 */
interface HookEntry {
    /**
     * 安装 hook。
     * @param module 提供 hook / log / deoptimize 等 Xposed 能力。
     * @param classLoader 目标包的应用 ClassLoader，用于按类名加载 App 类。
     */
    fun install(module: XposedModule, classLoader: ClassLoader)
}

/** 同时输出到 logcat 与 Xposed 框架日志，便于诊断；release 构建下不打印。 */
fun XposedModule.logInfo(tag: String, msg: String) {
    if (!BuildConfig.IS_DEBUG) return
    Log.i(tag, msg)
    try {
        log(Log.INFO, tag, msg)
    } catch (_: Throwable) {
    }
}
