package io.github.boonlove.hongguobox.xposed.hongguo

import io.github.boonlove.hongguobox.xposed.HookEntry
import io.github.boonlove.hongguobox.xposed.LogLevel
import io.github.boonlove.hongguobox.xposed.TAG
import io.github.boonlove.hongguobox.xposed.logMessage
import io.github.libxposed.api.XposedModule

/**
 * 红果短剧「我的」页 hook：屏蔽游戏入口。
 *
 * <p>逆向依据（v7.4.3.32 / 红果短剧国际版）：
 * <ol>
 *   <li><b>开关归一</b>：游戏工具单例 {@code tf4.n}（实现 {@code fo3.p}，由
 *       {@code NsgameApi.IMPL.getGameUtils()} 返回）的 {@code b()} 就是 AB 开关
 *       {@code mini_game_revert.myTab}。App 自己在「我的」页构建功能宫格时用它决定
 *       是否创建游戏项。xref 显示它的 6 处调用点全部落在「我的」页逻辑：
 *       {@code HongguoMineFragmentV2#eh/gh/jh/onSwapSidebarGameTab}、
 *       {@code HongguoMineFunctionFragment#onCreateContent}、
 *       {@code kmp.p#b(int)}（KMP 版游戏项的可见性同样是 {@code !b()}）。
 *       因此把它固定为 {@code true}，等价于服务端下发「游戏迁移」开关，游戏入口不再生成；</li>
 *   <li><b>原生宫格兜底</b>：原生页在 {@code preferJgShowListConfig()} 为 true 时会无视上面的
 *       开关、仍然创建游戏项数据 {@code com.dragon.read.component.biz.impl.mine.model.j}，
 *       所以额外 hook 功能宫格列表构建方法 {@code HongguoMineFragmentV2#eh(Z)} /
 *       {@code gh(Z)}，从返回列表里剔除该数据类实例。</li>
 * </ol>
 *
 * <p>除上述两处外不改动 App 任何逻辑：其余功能项、排序、点击行为均保持原样。
 */
object MineGameEntryHideHook : HookEntry {
    private const val SUB_TAG = "MineGameEntryHideHook"

    /** 游戏工具单例（实现 fo3.p）。 */
    private const val GAME_UTILS_CLASS = "tf4.n"

    /** 读取 AB {@code mini_game_revert.myTab} 的方法（boolean b()）。 */
    private const val GAME_UTILS_MY_TAB_METHOD = "b"

    /** 原生「我的」页 Fragment。 */
    private const val NATIVE_MINE_FRAGMENT =
        "com.dragon.read.component.biz.impl.mine.HongguoMineFragmentV2"

    /** 原生功能宫格列表构建方法（eh(Z) 与 gh(Z)）。 */
    private const val NATIVE_LIST_METHOD = "eh"
    private const val NATIVE_LIST_METHOD_FALLBACK = "gh"

    /** 原生宫格里的游戏项数据类（model.j）。 */
    private const val NATIVE_GAME_ITEM_CLASS =
        "com.dragon.read.component.biz.impl.mine.model.j"

    override fun install(module: XposedModule, classLoader: ClassLoader) {
        hookGameUtils(module, classLoader)
        // hookNativeFunctionList(module, classLoader, NATIVE_LIST_METHOD, "mine_list_$NATIVE_LIST_METHOD")
        // hookNativeFunctionList(module, classLoader, NATIVE_LIST_METHOD_FALLBACK, "mine_list_$NATIVE_LIST_METHOD_FALLBACK")
    }

    // ------------------------------------------------------------------
    // Hook 1：游戏工具开关（AB mini_game_revert.myTab）固定为 true
    // ------------------------------------------------------------------

    private fun hookGameUtils(module: XposedModule, classLoader: ClassLoader) {
        try {
            val cls = Class.forName(GAME_UTILS_CLASS, false, classLoader)
            val m = cls.getDeclaredMethod(GAME_UTILS_MY_TAB_METHOD)
            try {
                module.deoptimize(m)
            } catch (_: Throwable) {
            }
            module.hook(m)
                .setId("mine_game_utils_my_tab")
                .intercept { chain ->
                    chain.proceed()
                    true
                }
            module.logMessage(
                TAG, SUB_TAG,
                "hook OK: ${cls.name}.$GAME_UTILS_MY_TAB_METHOD -> true", LogLevel.INFO
            )
            deoptimizeCallers(module, classLoader)
        } catch (t: Throwable) {
            module.logMessage(
                TAG, SUB_TAG,
                "hook FAIL: $GAME_UTILS_CLASS.$GAME_UTILS_MY_TAB_METHOD -> $t", LogLevel.WARN
            )
        }
    }

    /**
     * 去优化所有调用 {@code b()} 的方法，避免短方法被内联导致 hook 不触发。
     * 调用点由 xref 得出，全部位于「我的」页逻辑。
     */
    private fun deoptimizeCallers(module: XposedModule, classLoader: ClassLoader) {
        deoptimize(module, classLoader, NATIVE_MINE_FRAGMENT, "eh", "gh", "jh", "Gh", "ih", "onCreateContent")
        deoptimize(module, classLoader, "$NATIVE_MINE_FRAGMENT\$b", "onSwapSidebarGameTab")
        deoptimize(
            module,
            classLoader,
            "com.dragon.read.component.biz.impl.mine.functionpage.HongguoMineFunctionFragment",
            "onCreateContent"
        )
        deoptimize(module, classLoader, "com.dragon.read.component.biz.impl.mine.kmp.p", "b")
    }

    private fun deoptimize(
        module: XposedModule,
        classLoader: ClassLoader,
        className: String,
        vararg methodNames: String
    ) {
        val cls = try {
            Class.forName(className, false, classLoader)
        } catch (t: Throwable) {
            module.logMessage(
                TAG, SUB_TAG,
                "deoptimize skip, class not found: $className", LogLevel.DEBUG
            )
            return
        }
        cls.declaredMethods.forEach { m ->
            if (m.name !in methodNames) return@forEach
            try {
                module.deoptimize(m)
            } catch (_: Throwable) {
            }
        }
    }

    // ------------------------------------------------------------------
    // Hook 2：原生功能宫格列表剔除游戏项
    // ------------------------------------------------------------------

    private fun hookNativeFunctionList(
        module: XposedModule,
        classLoader: ClassLoader,
        methodName: String,
        hookId: String
    ) {
        try {
            val cls = Class.forName(NATIVE_MINE_FRAGMENT, false, classLoader)
            val m = cls.declaredMethods.firstOrNull {
                it.name == methodName &&
                    it.parameterTypes.size == 1 &&
                    it.parameterTypes[0] == java.lang.Boolean.TYPE
            }
            if (m == null) {
                module.logMessage(
                    TAG, SUB_TAG,
                    "hook FAIL: $NATIVE_MINE_FRAGMENT.$methodName not found", LogLevel.WARN
                )
                return
            }
            module.hook(m)
                .setId(hookId)
                .intercept { chain ->
                    filterGameItems(module, chain.proceed())
                }
            module.logMessage(
                TAG, SUB_TAG,
                "hook OK: ${cls.name}.$methodName (filter game item)", LogLevel.INFO
            )
        } catch (t: Throwable) {
            module.logMessage(
                TAG, SUB_TAG,
                "hook FAIL: $NATIVE_MINE_FRAGMENT.$methodName -> $t", LogLevel.WARN
            )
        }
    }

    /** 从宫格列表返回值中剔除游戏项（model.j）；原列表不可写时原样返回。 */
    private fun filterGameItems(module: XposedModule, result: Any?): Any? {
        val list = result as? MutableList<*> ?: return result
        return try {
            val removed = list.removeAll { item ->
                item != null && item.javaClass.name == NATIVE_GAME_ITEM_CLASS
            }
            if (removed) {
                module.logMessage(
                    TAG, SUB_TAG,
                    "removed native game entry from mine function list", LogLevel.DEBUG
                )
            }
            result
        } catch (t: Throwable) {
            module.logMessage(TAG, SUB_TAG, "filter mine function list FAIL: $t", LogLevel.ERROR)
            result
        }
    }
}
