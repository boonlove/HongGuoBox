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

/** 日志级别。 */
enum class LogLevel {
    /** Hook 详细执行过程、调试信息。 */
    DEBUG,

    /** Hook 安装成功、模块初始化。 */
    INFO,

    /** Hook 失败但不影响其他功能。 */
    WARN,

    /** 异常、严重错误。 */
    ERROR
}

/**
 * 同时输出到 logcat 与 Xposed 框架日志，便于诊断。
 *
 * <p>日志 tag 为 {@code "$tag/$subTag"}（如 {@code HongguoBox/OrientationFixHook}）；
 * release 构建只输出 [LogLevel.INFO]、[LogLevel.WARN]、[LogLevel.ERROR]。
 *
 * @param tag 模块级 tag，一般传 [TAG]。
 * @param subTag 子 tag，由调用方传入 hook 名称。
 * @param msg 日志内容。
 * @param level 日志级别，默认 [LogLevel.INFO]。
 */
fun XposedModule.logMessage(
    tag: String,
    subTag: String,
    msg: String,
    level: LogLevel = LogLevel.INFO
) {
    if (!BuildConfig.IS_DEBUG && level == LogLevel.DEBUG) return
    val finalTag = if (subTag.isEmpty()) tag else "$tag/$subTag"
    val priority = when (level) {
        LogLevel.DEBUG -> Log.DEBUG
        LogLevel.INFO -> Log.INFO
        LogLevel.WARN -> Log.WARN
        LogLevel.ERROR -> Log.ERROR
    }
    when (level) {
        LogLevel.DEBUG -> Log.d(finalTag, msg)
        LogLevel.INFO -> Log.i(finalTag, msg)
        LogLevel.WARN -> Log.w(finalTag, msg)
        LogLevel.ERROR -> Log.e(finalTag, msg)
    }
    try {
        log(priority, finalTag, msg)
    } catch (_: Throwable) {
    }
}
