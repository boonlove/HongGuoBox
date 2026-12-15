package io.github.boonlove.hongguobox.xposed

import io.github.boonlove.hongguobox.xposed.hongguo.BookNameCopyHook
import io.github.boonlove.hongguobox.xposed.hongguo.HighestResolutionHook
import io.github.boonlove.hongguobox.xposed.hongguo.MineDefaultTabHook
import io.github.boonlove.hongguobox.xposed.hongguo.MineGameEntryHideHook
import io.github.boonlove.hongguobox.xposed.hongguo.OrientationFixHook
import io.github.boonlove.hongguobox.xposed.hongguo.SeriesTitleCopyHook
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.reflect.Executable

/** ModuleMain 日志子 tag。 */
private const val SUB_TAG = "ModuleMain"

/**
 * 模块入口：按目标包名把 hook 分发给对应的 [HookEntry]。
 *
 * <p>自身只负责生命周期与分发，不包含任何具体 App 的 hook 逻辑。
 * 新增某个 App 的支持时，实现一个 [HookEntry]（单独写在 .kt 中）并在 [hookDispatch] 中登记包名即可。
 *
 * <p>在 [onPackageReady] 中拿到目标包的 ClassLoader 后再分发，便于各 hook 按类名加载 App 类。
 */
class ModuleMain : XposedModule() {
    /**
     * 包名 → 该包需要安装的 hook。包名分发只在这里集中维护。
     * 新增 App / 包名时在此登记；同一个 entry 可对应多个包名。
     */
    private val hookDispatch: Map<String, List<HookEntry>> = mapOf(
        // 红果免费短剧
        "com.phoenix.read" to listOf(
            OrientationFixHook
        ),

        // 红果短剧（国际版）
        "com.phoenix.read.oversea.gp" to listOf(
            BookNameCopyHook,
            SeriesTitleCopyHook,
            OrientationFixHook,
            MineGameEntryHideHook,
            MineDefaultTabHook,
            HighestResolutionHook
        )
    )

    /** 已安装的 hook，避免包生命周期多次回调时重复安装。 */
    private val installedEntries = mutableSetOf<HookEntry>()

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        logMessage(
            TAG,
            SUB_TAG,
            "onModuleLoaded: ${param.processName}, systemServer=${param.isSystemServer}, " +
                    "framework=$frameworkName($frameworkVersionCode) api=$apiVersion"
        )
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        logMessage(TAG, SUB_TAG, "onHotReloading")
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        logMessage(
            TAG,
            SUB_TAG,
            "onHotReloaded: ${param.processName}, ${param.oldHookHandles.size} old hooks"
        )
        // 热重载不会重放包生命周期，从旧 hook 句柄里反推应用 ClassLoader 后重新分发。
        val classLoader = findAppClassLoader(param.oldHookHandles.map { it.executable })
        param.oldHookHandles.forEach { it.unhook() }
        synchronized(this) { installedEntries.clear() }
        if (param.isSystemServer) return
        dispatch(param.processName.substringBefore(':'), classLoader)
    }

    override fun onPackageLoaded(param: PackageLoadedParam) {
        if (!param.isFirstPackage) return
        logMessage(TAG, SUB_TAG, "onPackageLoaded: ${param.packageName}", LogLevel.DEBUG)
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage) return
        logMessage(TAG, SUB_TAG, "onPackageReady: ${param.packageName}")
        dispatch(param.packageName, param.classLoader)
    }

    // ------------------------------------------------------------------
    // 按包名分发
    // ------------------------------------------------------------------

    /** 安装匹配 [packageName] 的所有 hook（同一进程内每个 entry 只装一次）。 */
    private fun dispatch(packageName: String, classLoader: ClassLoader) {
        val targets = hookDispatch[packageName] ?: return
        synchronized(this) {
            targets.forEach { entry ->
                if (!installedEntries.add(entry)) return@forEach
                try {
                    logMessage(TAG, SUB_TAG, "dispatch ${entry::class.simpleName} for $packageName")
                    entry.install(this, classLoader)
                } catch (t: Throwable) {
                    installedEntries.remove(entry)
                    logMessage(
                        TAG,
                        SUB_TAG,
                        "install FAIL ${entry::class.simpleName} -> $t",
                        LogLevel.WARN
                    )
                }
            }
        }
    }

    /** 从旧 hook 的可执行对象里挑出应用（非 framework）ClassLoader，供热重载复用。 */
    private fun findAppClassLoader(executables: List<Executable>): ClassLoader {
        for (ex in executables) {
            val declaring = ex.declaringClass ?: continue
            val loader = declaring.classLoader ?: continue
            val name = declaring.name
            if (name.startsWith("android.") || name.startsWith("java.") ||
                name.startsWith("kotlin.") || name.startsWith("io.github.libxposed")
            ) {
                continue
            }
            return loader
        }
        return Thread.currentThread().contextClassLoader ?: javaClass.classLoader
    }
}
