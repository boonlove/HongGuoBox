package io.github.boonlove.hongguobox.xposed

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import android.view.View
import android.widget.TextView
import android.widget.Toast
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface

/**
 * 红果短剧工具箱：点击书名复制。
 *
 * <p>目标控件：{@code com.phoenix.read.oversea.gp:id/tv_book_name}
 * （{@code android.widget.TextView}，资源 id {@code 0x7f0b31b4}）。
 * 点击该书名后，把它的 text 复制到剪贴板并 Toast 提示，同时照常执行 App 原有的点击逻辑。
 *
 * <p>实现方式：只 hook {@code View.performClick}。命中目标 TextView 时先复制，
 * 再 {@code chain.proceed()} 放行，原有 OnClickListener 完全不受影响，
 * 相当于在原有逻辑之前「顺带」复制一次，不改变 App 任何原生行为。
 *
 * <p>目标控件按资源条目名 {@code tv_book_name} 识别，跨 App 版本更稳，不写死数值 id。
 */
class ModuleMain : XposedModule() {

    companion object {
        const val TAG = "HongguoBox"

        /** 目标控件的资源条目名。 */
        private const val TARGET_ID_NAME = "tv_book_name"

        private const val HOOK_ID_PERFORM_CLICK = "tv_book_name_perform_click"
    }

    @Volatile
    private var hooksInstalled = false

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        info(
            "onModuleLoaded: ${param.processName}, systemServer=${param.isSystemServer}, " +
                    "framework=$frameworkName($frameworkVersionCode) api=$apiVersion"
        )
        if (param.isSystemServer) return
        installCopyHooks()
    }

    override fun onHotReloading(param: XposedModuleInterface.HotReloadingParam): Boolean {
        info("onHotReloading")
        return true
    }

    override fun onHotReloaded(param: XposedModuleInterface.HotReloadedParam) {
        info("onHotReloaded: ${param.processName}, ${param.oldHookHandles.size} old hooks")
        param.oldHookHandles.forEach { it.unhook() }
        hooksInstalled = false
        if (!param.isSystemServer) installCopyHooks()
    }

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        if (!param.isFirstPackage) return
        info("onPackageLoaded: ${param.packageName}")
        installCopyHooks()
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (!param.isFirstPackage) return
        info("onPackageReady: ${param.packageName}")
        installCopyHooks()
    }

    // ------------------------------------------------------------------
    // Hook 安装
    // ------------------------------------------------------------------

    private fun installCopyHooks() {
        if (hooksInstalled) return
        synchronized(this) {
            if (hooksInstalled) return
            hookPerformClick()
            hooksInstalled = true
        }
    }

    /**
     * 拦截 {@code View.performClick}：目标 TextView 被点击时先复制文本，
     * 然后照常 {@code chain.proceed()}，原有点击逻辑照常执行，不受影响。
     */
    private fun hookPerformClick() {
        try {
            val m = View::class.java.getDeclaredMethod("performClick")
            try {
                deoptimize(m)
            } catch (_: Throwable) {
            }
            hook(m)
                .setId(HOOK_ID_PERFORM_CLICK)
                .intercept { chain ->
                    val view = chain.thisObject
                    if (view is TextView && isBookNameView(view)) {
                        copyBookName(view)
                    }
                    chain.proceed()
                }
            info("hook OK: View.performClick")
        } catch (t: Throwable) {
            info("hook FAIL: View.performClick -> $t")
        }
    }

    // ------------------------------------------------------------------
    // 业务逻辑
    // ------------------------------------------------------------------

    /** 按资源条目名判断是否为书名 TextView（不写死数值 id，跨版本可用）。 */
    private fun isBookNameView(view: TextView): Boolean {
        val id = view.id
        if (id == View.NO_ID) return false
        return try {
            val res = view.resources
            res.getResourceTypeName(id) == "id" && res.getResourceEntryName(id) == TARGET_ID_NAME
        } catch (_: Throwable) {
            false
        }
    }

    /** 把书名复制到剪贴板并 Toast 提示。 */
    private fun copyBookName(view: TextView) {
        val text = view.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        try {
            val context = view.context
            val clipboard =
                context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("book_name", text))
            Toast.makeText(context, "已复制书名：$text", Toast.LENGTH_SHORT).show()
            info("copied: $text")
        } catch (t: Throwable) {
            info("copy FAIL: $t")
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /** 同时输出到 logcat 与 Xposed 框架日志，便于诊断。 */
    private fun info(msg: String) {
        Log.i(TAG, msg)
        try {
            log(Log.INFO, TAG, msg)
        } catch (_: Throwable) {
        }
    }
}