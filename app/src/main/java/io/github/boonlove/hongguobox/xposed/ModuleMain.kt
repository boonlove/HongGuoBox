package io.github.boonlove.hongguobox.xposed

import io.github.boonlove.hongguobox.xposed.hongguo.BookNameCopyHook
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

/**
 * 模块入口：按目标包名把 hook 分发给对应的 [HookEntry]。
 *
 * <p>自身只负责生命周期与分发，不包含任何具体 App 的 hook 逻辑。
 * 新增某个 App 的支持时，实现一个 [HookEntry]（单独写在 .kt 中）并在 [hookDispatch] 中登记包名即可。
 */
class ModuleMain : XposedModule() {

    /**
     * 包名 → 该包需要安装的 hook。包名分发只在这里集中维护。
     * 新增 App / 包名时在此登记；同一个 entry 可对应多个包名。
     */
    private val hookDispatch: Map<String, List<HookEntry>> = mapOf(
        "com.phoenix.read" to listOf(BookNameCopyHook),            // 红果免费短剧
        "com.phoenix.read.oversea.gp" to listOf(BookNameCopyHook)  // 红果短剧（国际版）
    )

    /** 已安装的 hook，避免包生命周期多次回调时重复安装。 */
    private val installedEntries = mutableSetOf<HookEntry>()

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        logInfo(
            TAG,
            "onModuleLoaded: ${param.processName}, systemServer=${param.isSystemServer}, " +
                    "framework=$frameworkName($frameworkVersionCode) api=$apiVersion"
        )
        if (param.isSystemServer) return
        // 此时还没有包生命周期，先按进程名（主进程名即包名）尝试分发，
        // 精确的包分发仍由 onPackageLoaded / onPackageReady 兜底。
        dispatch(param.processName.substringBefore(':'))
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        logInfo(TAG, "onHotReloading")
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        logInfo(
            TAG,
            "onHotReloaded: ${param.processName}, ${param.oldHookHandles.size} old hooks"
        )
        param.oldHookHandles.forEach { it.unhook() }
        synchronized(this) { installedEntries.clear() }
        if (param.isSystemServer) return
        // 热重载不会重放包生命周期，按进程名重新分发。
        dispatch(param.processName.substringBefore(':'))
    }

    override fun onPackageLoaded(param: PackageLoadedParam) {
        if (!param.isFirstPackage) return
        logInfo(TAG, "onPackageLoaded: ${param.packageName}")
        dispatch(param.packageName)
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage) return
        logInfo(TAG, "onPackageReady: ${param.packageName}")
        dispatch(param.packageName)
    }

    // ------------------------------------------------------------------
    // 按包名分发
    // ------------------------------------------------------------------

    /** 安装匹配 [packageName] 的所有 hook（同一进程内每个 entry 只装一次）。 */
    private fun dispatch(packageName: String) {
        val targets = hookDispatch[packageName] ?: return
        synchronized(this) {
            targets.forEach { entry ->
                if (!installedEntries.add(entry)) return@forEach
                try {
                    logInfo(TAG, "dispatch ${entry::class.simpleName} for $packageName")
                    entry.install(this)
                } catch (t: Throwable) {
                    installedEntries.remove(entry)
                    logInfo(TAG, "install FAIL ${entry::class.simpleName} -> $t")
                }
            }
        }
    }
}
