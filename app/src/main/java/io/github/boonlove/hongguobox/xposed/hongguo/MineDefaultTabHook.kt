package io.github.boonlove.hongguobox.xposed.hongguo

import io.github.boonlove.hongguobox.xposed.HookEntry
import io.github.boonlove.hongguobox.xposed.LogLevel
import io.github.boonlove.hongguobox.xposed.TAG
import io.github.boonlove.hongguobox.xposed.logMessage
import io.github.libxposed.api.XposedModule

/**
 * 红果短剧「我的」页 hook：首次打开时默认选中【收藏】而不是【历史】。
 *
 * <p>逆向依据（v7.4.3.32）：
 * 「我的」页内容区的 tab 由 {@code HongguoMineMainLayout}（TabLayout +
 * CustomScrollViewPager）承载，其 {@code p()}（refreshTabRecord）负责重建 tab 并计算
 * 默认选中项：
 * <ul>
 *   <li>构造参数 {@code qm3/c} 回调非空时，默认取
 *       {@code MineBookshelfTabType.Companion.c(1)} = {@code FollowedVideo}（收藏）；</li>
 *   <li>回调为空时，默认索引取 0，而 tab 配置第一项是 {@code History}（历史）。</li>
 * </ul>
 * App 通过 {@code HongguoMineFragmentProvider.create()} 创建页面时回调为空，因此首次打开
 * 落在历史。这里在 {@code p()} 执行完后，把选中项切到 {@code FollowedVideo}（收藏）：
 * 先 {@code ViewPager.setCurrentItem(index)}（TabLayout 已 setupWithViewPager，会同步选中），
 * 再调用 {@code o(index)} 同步内部状态与埋点。
 *
 * <p>只调整“默认选中项”，用户手动切换 tab 等其它行为不受影响。
 */
object MineDefaultTabHook : HookEntry {
    private const val SUB_TAG = "MineDefaultTabHook"

    /** 「我的」页 tab 容器。 */
    private const val LAYOUT_CLASS =
        "com.dragon.read.component.biz.impl.mine.widget.HongguoMineMainLayout"

    /** tab 类型枚举。 */
    private const val TAB_TYPE_CLASS =
        "com.dragon.read.component.shortvideo.constant.MineBookshelfTabType"

    /** 收藏 tab 对应的枚举成员（FollowedVideo）。 */
    private const val COLLECT_TAB_FIELD = "FollowedVideo"

    /** 已构建的 tab 类型列表。 */
    private const val TAB_TYPES_FIELD = "k"

    /** 当前选中索引。 */
    private const val CURRENT_INDEX_FIELD = "o"

    /** ViewPager。 */
    private const val VIEW_PAGER_FIELD = "h"

    /** 选中 tab 后的状态同步方法 o(int)。 */
    private const val ON_TAB_SELECTED_METHOD = "o"

    override fun install(module: XposedModule, classLoader: ClassLoader) {
        try {
            val cls = Class.forName(LAYOUT_CLASS, false, classLoader)
            val pMethod = cls.declaredMethods.firstOrNull {
                it.name == "p" && it.parameterTypes.isEmpty() && it.returnType == Void.TYPE
            }
            if (pMethod == null) {
                module.logMessage(
                    TAG, SUB_TAG,
                    "hook FAIL: $LAYOUT_CLASS.p not found", LogLevel.WARN
                )
                return
            }

            val collectTab = Class.forName(TAB_TYPE_CLASS, false, classLoader)
                .getField(COLLECT_TAB_FIELD)
                .get(null)

            val tabTypesField = cls.getDeclaredField(TAB_TYPES_FIELD).apply { isAccessible = true }
            val currentIndexField = cls.getDeclaredField(CURRENT_INDEX_FIELD).apply { isAccessible = true }
            val viewPagerField = cls.getDeclaredField(VIEW_PAGER_FIELD).apply { isAccessible = true }
            val onTabSelected = cls.getDeclaredMethod(
                ON_TAB_SELECTED_METHOD,
                Int::class.javaPrimitiveType
            ).apply { isAccessible = true }

            module.hook(pMethod)
                .setId("mine_default_collect_tab")
                .intercept { chain ->
                    val result = chain.proceed()
                    val layout = chain.thisObject
                    if (layout != null) {
                        try {
                            val tabTypes = tabTypesField.get(layout) as? List<*>
                            val index = tabTypes?.indexOf(collectTab) ?: -1
                            if (index >= 0 && currentIndexField.getInt(layout) != index) {
                                val pager = viewPagerField.get(layout)
                                if (pager != null) {
                                    try {
                                        pager.javaClass.getMethod(
                                            "setCurrentItem",
                                            Int::class.javaPrimitiveType,
                                            Boolean::class.javaPrimitiveType
                                        ).invoke(pager, index, false)
                                    } catch (_: Throwable) {
                                        // 反射失败时仍然同步内部状态
                                    }
                                }
                                onTabSelected.invoke(layout, index)
                                module.logMessage(
                                    TAG, SUB_TAG,
                                    "mine default tab -> $COLLECT_TAB_FIELD at $index",
                                    LogLevel.DEBUG
                                )
                            }
                        } catch (t: Throwable) {
                            module.logMessage(
                                TAG, SUB_TAG,
                                "switch mine default tab FAIL: $t", LogLevel.ERROR
                            )
                        }
                    }
                    result
                }
            module.logMessage(
                TAG, SUB_TAG,
                "hook OK: $LAYOUT_CLASS.p (default tab -> $COLLECT_TAB_FIELD)", LogLevel.INFO
            )
        } catch (t: Throwable) {
            module.logMessage(TAG, SUB_TAG, "hook FAIL: $LAYOUT_CLASS.p -> $t", LogLevel.WARN)
        }
    }
}
