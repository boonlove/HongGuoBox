package io.github.boonlove.hongguobox.xposed.hongguo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.View
import android.widget.TextView
import android.widget.Toast
import io.github.boonlove.hongguobox.xposed.HookEntry
import io.github.boonlove.hongguobox.xposed.LogLevel
import io.github.boonlove.hongguobox.xposed.TAG
import io.github.boonlove.hongguobox.xposed.logMessage
import io.github.libxposed.api.XposedModule

/**
 * 红果短剧 hook：点击书名复制。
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
object BookNameCopyHook : HookEntry {
    private const val SUB_TAG = "BookNameCopyHook"

    /** 目标控件的资源条目名。 */
    private const val TARGET_ID_NAME = "tv_book_name"

    private const val HOOK_ID_PERFORM_CLICK = "tv_book_name_perform_click"

    override fun install(module: XposedModule, classLoader: ClassLoader) {
        module.logMessage(TAG, SUB_TAG, "BookNameCopyHook install", LogLevel.INFO)
        hookPerformClick(module)
    }

    /**
     * 拦截 {@code View.performClick}：目标 TextView 被点击时先复制文本，
     * 然后照常 {@code chain.proceed()}，原有点击逻辑照常执行，不受影响。
     */
    private fun hookPerformClick(module: XposedModule) {
        try {
            val m = View::class.java.getDeclaredMethod("performClick")
            try {
                module.deoptimize(m)
            } catch (_: Throwable) {
            }
            module.hook(m)
                .setId(HOOK_ID_PERFORM_CLICK)
                .intercept { chain ->
                    val view = chain.thisObject
                    if (view is TextView && isBookNameView(view)) {
                        copyBookName(module, view)
                    }
                    chain.proceed()
                }
            module.logMessage(TAG, SUB_TAG, "hook OK: View.performClick", LogLevel.INFO)
        } catch (t: Throwable) {
            module.logMessage(TAG, SUB_TAG, "hook FAIL: View.performClick -> $t", LogLevel.WARN)
        }
    }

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
    private fun copyBookName(module: XposedModule, view: TextView) {
        val text = view.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        try {
            val context = view.context
            val clipboard =
                context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("book_name", text))
            Toast.makeText(context, "已复制书名：$text", Toast.LENGTH_SHORT).show()
            module.logMessage(TAG, SUB_TAG, "copied: $text", LogLevel.DEBUG)
        } catch (t: Throwable) {
            module.logMessage(TAG, SUB_TAG, "copy FAIL: $t", LogLevel.ERROR)
        }
    }
}
